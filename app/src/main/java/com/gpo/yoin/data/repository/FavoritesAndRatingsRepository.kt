package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.FavoriteStatesIncompleteException
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.data.source.spotify.toSpotifyLibraryArtistCache
import com.gpo.yoin.data.source.spotify.toSpotifyLibraryTrackCache
import com.gpo.yoin.data.source.spotify.toTrack
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns track favorites, artist follow state, album save state, Apple Music library membership,
 * and local-first track ratings with serialized server push and pending-rating retry.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FavoritesAndRatingsRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    private val database: YoinDatabase,
    private val spotifyLibrarySyncCoordinator: SpotifyLibrarySyncCoordinator? = null,
    private val spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    private val repositoryScope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onInvalidateAlbumDetail: (MediaId) -> Unit,
    private val onInvalidateArtistDetail: (MediaId) -> Unit,
    private val profileSourceProvider: ProfileSourceProvider = ProfileSourceProvider.None,
) {
    private val favoriteStateOverlay = FavoriteStateOverlay(clock)
    private val albumSavedOverlay = FavoriteStateOverlay(clock)
    private val albumSavesInFlight = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())

    private val _favoriteOverrides = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
    val favoriteOverrides: StateFlow<Map<MediaId, Boolean>> = _favoriteOverrides.asStateFlow()

    /** Striped per-entity mutexes so rapid favorite/follow taps on one item serialize. */
    private val favoriteMutexes = Array(64) { Mutex() }
    private val albumSaveMutex = Mutex()

    private val libraryStates = MutableStateFlow<Map<LibraryStateKey, LibraryMembership>>(emptyMap())
    private val libraryMutexes = Array(64) { Mutex() }
    private val libraryRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())

    internal val crossAccount = CrossAccountTrackActions(
        activeProfileId = activeProfileId,
        profileSourceProvider = profileSourceProvider,
        favoriteStateOverlay = favoriteStateOverlay,
        activeFavoriteOverrides = _favoriteOverrides,
        favoriteMutexes = favoriteMutexes,
        libraryStates = libraryStates,
        libraryMutexes = libraryMutexes,
        libraryRevisions = libraryRevisions,
        clock = clock,
    )
    val libraryRevision: Flow<Long> = combine(activeProfileId, libraryRevisions) { profileId, revisions ->
        revisions[profileId] ?: 0L
    }.distinctUntilChanged()

    private val libraryAlbumsRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val confirmedAlbumSaves = ConfirmedAlbumSaves(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        scope = repositoryScope,
        clock = clock,
        songStates = libraryStates,
        libraryRevisions = libraryRevisions,
        onInvalidateAlbumDetail = onInvalidateAlbumDetail,
    )

    /** Increments per profile whenever [setAlbumSaved] lands so Library re-reads its albums mirror. */
    val libraryAlbumsRevision: Flow<Long> = combine(activeProfileId, libraryAlbumsRevisions) { profileId, revisions ->
        revisions[profileId] ?: 0L
    }.distinctUntilChanged()

    val trackLibraryStates: Flow<Map<MediaId, LibraryMembership>> =
        combine(activeProfileId, libraryStates) { profileId, states ->
            states.filterKeys { it.profileId == profileId }.mapKeys { it.key.trackId }
        }.distinctUntilChanged()

    private val ratingStores = Mutex()
    private val ratingPushes = Mutex()
    private val ratingRetries = Mutex()

    /** Per track and profile, the newest stored rating whose server push has not yet run. */
    private val newestRatings = ConcurrentHashMap<RatingKey, LocalRating>()

    /** Clears transient per-account overlays and in-flight maps on profile switch. */
    fun clearOnProfileSwitch() {
        _favoriteOverrides.value = emptyMap()
        favoriteStateOverlay.clear()
        albumSavedOverlay.clear()
        albumSavesInFlight.value = emptyMap()
    }

    fun observeLibraryMembership(id: MediaId): Flow<LibraryMembership> =
        trackLibraryStates.map { it[id] ?: LibraryMembership.Unknown }.distinctUntilChanged()

    suspend fun refreshLibraryMembership(track: Track): Result<LibraryMembership> =
        updateLibraryMembership(track, add = false)

    suspend fun addToLibrary(track: Track): Result<LibraryMembership> =
        updateLibraryMembership(track, add = true)

    /**
     * Seeds library membership state from a freshly loaded Apple Music album without overwriting
     * any in-flight [LibraryMembership.Pending] write.
     */
    fun seedLibraryMembership(album: Album) {
        if (album.id.provider != MediaId.PROVIDER_APPLE_MUSIC) return
        val profileId = activeProfileId.value ?: return
        val seeded = album.tracks.filter { it.extras["appleMusicLibraryChecked"] == "true" }
        if (seeded.isEmpty()) return
        libraryStates.update { states ->
            val next = states.toMutableMap()
            seeded.forEach { track ->
                val key = LibraryStateKey(profileId, track.id)
                if (next[key] == LibraryMembership.Pending) return@forEach
                next[key] = if (track.extras["appleMusicLibraryId"] != null) {
                    LibraryMembership.Added
                } else {
                    LibraryMembership.NotAdded
                }
            }
            next
        }
    }

    private suspend fun updateLibraryMembership(track: Track, add: Boolean): Result<LibraryMembership> {
        val source = activeSource.value
            ?: return Result.failure(IllegalStateException("No music account selected"))
        val profileId = activeProfileId.value
            ?: return Result.failure(IllegalStateException("No music account selected"))
        if (source.id != track.id.provider || Capability.LIBRARY_ADD !in source.capabilities) {
            return Result.failure(UnsupportedOperationException("This service cannot add this song to its library"))
        }
        val key = LibraryStateKey(profileId, track.id)
        return libraryMutexes[(key.hashCode() and Int.MAX_VALUE) % libraryMutexes.size].withLock {
            if (activeSource.value !== source || activeProfileId.value != profileId) {
                return@withLock Result.failure(IllegalStateException("The music account changed"))
            }
            val result = runSuspendCatching {
                if (add) {
                    source.writeActions().addToLibrary(track.id)
                } else {
                    source.writeActions().libraryMembership(track.id)
                }
            }.fold(
                onSuccess = { it },
                onFailure = { Result.failure(it) },
            )
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            if (activeSource.value === source && activeProfileId.value == profileId) {
                result.onSuccess { membership ->
                    val previous = libraryStates.value[key]
                    libraryStates.update { it + (key to membership) }
                    if (membership == LibraryMembership.Added && previous != LibraryMembership.Added &&
                        (add || previous == LibraryMembership.Pending)
                    ) {
                        libraryRevisions.update { it + (profileId to ((it[profileId] ?: 0L) + 1L)) }
                        track.albumId?.let(onInvalidateAlbumDetail)
                    }
                }
            }
            result
        }
    }

    suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> {
        if (id.provider == MediaId.PROVIDER_SPOTIFY && isSpotifyActive()) {
            return setSpotifyFavorite(track = null, id = id, favorite = favorite)
        }
        return requireSource().writeActions().setFavorite(id, favorite).onSuccess {
            _favoriteOverrides.value = _favoriteOverrides.value + (id to favorite)
        }
    }

    suspend fun setFavorite(track: Track, favorite: Boolean): Result<Unit> {
        val result = if (track.id.provider == MediaId.PROVIDER_SPOTIFY && isSpotifyActive()) {
            setSpotifyFavorite(track = track, id = track.id, favorite = favorite)
        } else {
            setFavorite(track.id, favorite)
        }
        return result.onSuccess { track.albumId?.let(onInvalidateAlbumDetail) }
    }

    /** Stars [album] or takes its star off ([Capability.ALBUM_FAVORITE]); its page is read anew the next time. */
    suspend fun setAlbumFavorite(album: Album, favorite: Boolean): Result<Unit> {
        val source = requireSource()
        if (Capability.ALBUM_FAVORITE !in source.capabilities || album.id.provider != source.id) {
            return Result.failure(UnsupportedOperationException("Favorite albums are unavailable"))
        }
        return source.writeActions().setAlbumFavorite(album.id, favorite).onSuccess { onInvalidateAlbumDetail(album.id) }
    }

    suspend fun setArtistFollowed(id: MediaId, followed: Boolean, artist: ArtistDetail? = null): Result<Unit> {
        if (id.provider == MediaId.PROVIDER_SPOTIFY && isSpotifyActive()) {
            return setSpotifyArtistFollowed(id, followed, artist)
        }
        _favoriteOverrides.value = _favoriteOverrides.value + (id to followed)
        return try {
            requireSource().writeActions().setArtistFollowed(id, followed)
                .onSuccess { onInvalidateArtistDetail(id) }
        } finally {
            _favoriteOverrides.value = _favoriteOverrides.value - id
        }
    }

    private suspend fun setSpotifyFavorite(
        track: Track?,
        id: MediaId,
        favorite: Boolean,
    ): Result<Unit> {
        val source = requireSpotifySource()
        val profileId = spotifyProfileId(source)
        val rawId = id.rawId
        val dao = database.spotifyLibraryCacheDao()

        val mutex = favoriteMutexes[(id.hashCode() and Int.MAX_VALUE) % favoriteMutexes.size]
        return mutex.withLock {
            val now = clock()
            val existing = dao.getTrack(profileId, rawId)
            val optimistic = (existing?.toTrack() ?: track ?: Track(
                id = id,
                title = null,
                artist = null,
                artistId = null,
                album = null,
                albumId = null,
                coverArt = null,
                durationSec = null,
                trackNumber = null,
                year = null,
                genre = null,
                userRating = null,
                isStarred = favorite,
            )).copy(
                isStarred = favorite,
                addedAt = if (favorite && existing?.isSaved != true) {
                    spotifyAddedAt(now)
                } else {
                    existing?.addedAt
                },
            )

            dao.upsertTrack(
                optimistic.toSpotifyLibraryTrackCache(
                    profileId = profileId,
                    cachedAt = now,
                    pendingFavoriteAction = true,
                    lastSyncError = null,
                ),
            )
            _favoriteOverrides.value = _favoriteOverrides.value + (id to favorite)

            suspend fun rollback(errorMessage: String?) {
                if (existing == null) {
                    dao.deleteTrack(profileId, rawId)
                } else {
                    dao.updateTrackFavoriteState(
                        profileId = profileId,
                        trackId = rawId,
                        isSaved = existing.isSaved,
                        pending = false,
                        lastSyncError = errorMessage,
                        cachedAt = existing.cachedAt,
                    )
                }
            }

            val result = try {
                Result.success(source.writeActions().setFavorite(id, favorite).getOrThrow())
            } catch (cancelled: CancellationException) {
                // Leaving mid-write keeps the optimistic, still-pending row: Spotify may already have the
                // like, and the next library sync settles it either way.
                _favoriteOverrides.value = _favoriteOverrides.value - id
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }

            result.onSuccess {
                if (activeProfileId.value == profileId) {
                    favoriteStateOverlay.recordWrite(FavoriteStateOverlay.Key(profileId, id), favorite)
                }
                if (favorite) {
                    dao.updateTrackFavoriteState(
                        profileId = profileId,
                        trackId = rawId,
                        isSaved = true,
                        pending = false,
                        lastSyncError = null,
                        cachedAt = clock(),
                    )
                } else {
                    dao.deleteTrack(profileId, rawId)
                }
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }.onFailure { error ->
                rollback(errorMessage = error.message)
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }
        }
    }

    private suspend fun setSpotifyArtistFollowed(
        id: MediaId,
        followed: Boolean,
        artist: ArtistDetail?,
    ): Result<Unit> {
        val source = requireSpotifySource()
        val profileId = spotifyProfileId(source)
        val dao = database.spotifyLibraryCacheDao()
        val coordinator = spotifyLibrarySyncCoordinator
        val mutex = favoriteMutexes[(id.hashCode() and Int.MAX_VALUE) % favoriteMutexes.size]
        return mutex.withLock {
            val existing = dao.getArtist(profileId, id.rawId)
            val filed = existing?.copy(isFollowed = followed)
                ?: artist?.takeIf { followed }?.let { detail ->
                    Artist(
                        id = id,
                        name = detail.name,
                        albumCount = detail.albumCount,
                        coverArt = detail.coverArt,
                        isStarred = true,
                    ).toSpotifyLibraryArtistCache(profileId, cachedAt = clock())
                }
            val ticket = coordinator
                ?.holdArtistFollow(profileId, id.rawId, followed, row = filed?.takeIf { followed })
            filed?.let { row -> dao.upsertArtist(row) }
            _favoriteOverrides.value = _favoriteOverrides.value + (id to followed)

            suspend fun rollback() {
                ticket?.let { coordinator.forgetArtistFollow(profileId, id.rawId, it) }
                when {
                    existing != null -> dao.upsertArtist(existing)
                    filed != null -> dao.deleteArtist(profileId, id.rawId)
                }
            }

            try {
                source.writeActions().setArtistFollowed(id, followed)
                    .onSuccess { onInvalidateArtistDetail(id) }
                    .onFailure { rollback() }
            } finally {
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }
        }
    }

    /**
     * Observes resolved favorite states across [tracks], combining in-flight overrides, learned
     * overlay entries, Spotify's saved-tracks mirror, and each track's baseline flag.
     */
    fun observeFavoriteStates(tracks: List<Track>): Flow<Map<MediaId, FavoriteState>> {
        val distinct = tracks.distinctBy(Track::id)
        if (distinct.isEmpty()) return flowOf(emptyMap())
        val mirroredIds = distinct.filter { it.id.provider == MediaId.PROVIDER_SPOTIFY }.map { it.id.rawId }
        return activeProfileId.flatMapLatest { profileId ->
            val mirror = if (profileId.isNullOrBlank() || mirroredIds.isEmpty()) {
                flowOf(emptyMap())
            } else {
                database.spotifyLibraryCacheDao().observeTracks(profileId, mirroredIds)
                    .map { rows -> rows.associateBy { it.trackId } }
            }
            combine(_favoriteOverrides, favoriteStateOverlay.entries, mirror) { overrides, learned, rows ->
                val nowMs = clock()
                distinct.associate { track ->
                    val row = rows[track.id.rawId]?.takeIf { track.id.provider == MediaId.PROVIDER_SPOTIFY }
                    track.id to resolveFavoriteState(
                        baseline = track.isStarred,
                        inFlight = overrides[track.id],
                        entry = profileId?.let { learned[FavoriteStateOverlay.Key(it, track.id)] },
                        mirrorSaved = row?.isSaved,
                        mirrorAtMs = row?.cachedAt ?: 0L,
                        nowMs = nowMs,
                    )
                }
            }
        }.distinctUntilChanged()
    }

    fun observeFavoriteState(track: Track): Flow<FavoriteState> = observeFavoriteStates(listOf(track))
        .map { states -> states[track.id] ?: FavoriteState(track.isStarred) }
        .distinctUntilChanged()

    /**
     * Queries the active provider for favorite status of [tracks] (and optionally [album] saved
     * status), throttled per item by [minIntervalMs] and skipped while Spotify's rate-limit gate is
     * closed. Partial answers from [FavoriteStatesIncompleteException] are preserved.
     */
    suspend fun refreshFavoriteStates(
        tracks: List<Track>,
        minIntervalMs: Long = FAVORITE_RECHECK_INTERVAL_MS,
        album: Album? = null,
    ) {
        val source = activeSource.value ?: return
        val profileId = activeProfileId.value ?: return
        if (Capability.FAVORITES !in source.capabilities) return
        if (source.id == MediaId.PROVIDER_SPOTIFY && spotifyRateLimitGate?.isBlocked(profileId) == true) return
        val candidates = tracks.filter { it.id.provider == source.id }.distinctBy(Track::id)
        val askedAlbum = album?.id?.takeIf { id -> albumSaveAskDue(source, profileId, id, minIntervalMs) }
        if (candidates.isEmpty() && askedAlbum == null) return
        val claimed = favoriteStateOverlay
            .claimAsks(candidates.map { FavoriteStateOverlay.Key(profileId, it.id) }, minIntervalMs)
            .mapTo(HashSet()) { it.trackId }
        val asked = candidates.filter { it.id in claimed }
        if (asked.isEmpty() && askedAlbum == null) return
        val startedAtMs = clock()
        val answer = runSuspendCatching {
            source.writeActions().favoriteStates(asked, albums = listOfNotNull(askedAlbum))
        }.fold(
            onSuccess = { it },
            onFailure = { Result.failure(it) },
        )
        val failure = answer.exceptionOrNull()
        if (failure is UnsupportedOperationException) return
        val incomplete = failure as? FavoriteStatesIncompleteException
        val answered = answer.getOrNull() ?: incomplete?.answered.orEmpty()
        YoinPerf.mark(
            "favorite.check",
            "src" to "contains",
            "n" to asked.size,
            "ok" to answer.isSuccess,
            "err" to (incomplete?.cause ?: failure)?.javaClass?.simpleName,
            "answered" to incomplete?.answered?.size,
            "album" to askedAlbum?.let { true },
            "ms" to clock() - startedAtMs,
        )
        if (activeSource.value !== source || activeProfileId.value != profileId) return
        answered.forEach { (id, saved) ->
            val overlay = if (id == askedAlbum) albumSavedOverlay else favoriteStateOverlay
            overlay.recordRemote(FavoriteStateOverlay.Key(profileId, id), saved)
        }
    }

    private suspend fun albumSaveAskDue(
        source: MusicSource,
        profileId: String,
        albumId: MediaId,
        minIntervalMs: Long,
    ): Boolean {
        if (Capability.ALBUM_SAVE !in source.capabilities || albumId.provider != source.id) return false
        val mirrored = source.id == MediaId.PROVIDER_SPOTIFY &&
            spotifyLibrarySyncCoordinator?.isAlbumCachedAsSaved(profileId, albumId.rawId) == true
        if (mirrored) return false
        if (albumId in albumSavesInFlight.value) return false
        val key = FavoriteStateOverlay.Key(profileId, albumId)
        val entry = albumSavedOverlay.entries.value[key]
        if (entry?.written != null && clock() < entry.writtenAtMs + FAVORITE_WRITE_GRACE_MS) return false
        return albumSavedOverlay.claimAsks(listOf(key), minIntervalMs).isNotEmpty()
    }

    fun observeAlbumSaved(albumId: MediaId): Flow<AlbumSavedState> =
        combine(activeSource, activeProfileId) { source, profileId -> source to profileId }
            .flatMapLatest { (source, profileId) ->
                val savesAlbums = source != null && Capability.ALBUM_SAVE in source.capabilities &&
                    source.id == albumId.provider
                if (!savesAlbums || profileId.isNullOrBlank()) {
                    return@flatMapLatest flowOf(AlbumSavedState.Unsupported)
                }
                if (source.confirmsAlbumSaves()) return@flatMapLatest confirmedAlbumSaves.observe(profileId, albumId)
                val mirror = spotifyLibrarySyncCoordinator
                    ?.takeIf { albumId.provider == MediaId.PROVIDER_SPOTIFY }
                    ?.observeAlbum(profileId, albumId.rawId)
                    ?: flowOf(null)
                combine(albumSavesInFlight, albumSavedOverlay.entries, mirror) { inFlight, learned, row ->
                    val known = resolveLearnedFavoriteState(
                        inFlight = inFlight[albumId],
                        entry = learned[FavoriteStateOverlay.Key(profileId, albumId)],
                        mirrorSaved = row?.isSaved,
                        mirrorAtMs = row?.cachedAt ?: 0L,
                        nowMs = clock(),
                    )
                    when (known?.isStarred) {
                        true -> AlbumSavedState.Saved
                        false -> AlbumSavedState.NotSaved
                        null -> AlbumSavedState.Unknown
                    }
                }
            }
            .distinctUntilChanged()

    /** See [ConfirmedAlbumSaves.refresh]; nothing for a service whose answers come with [refreshFavoriteStates]. */
    suspend fun refreshAlbumInLibrary(album: Album) = confirmedAlbumSaves.refresh(album)

    suspend fun setAlbumSaved(album: Album, saved: Boolean): Result<Unit> {
        val source = activeSource.value
            ?: return Result.failure(IllegalStateException("No active source"))
        val profileId = activeProfileId.value
            ?: return Result.failure(IllegalStateException("No active profile"))
        val needed = if (saved) Capability.ALBUM_SAVE else Capability.ALBUM_REMOVE
        if (needed !in source.capabilities || album.id.provider != source.id) {
            return Result.failure(UnsupportedOperationException("Saving or removing albums is unavailable"))
        }
        if (source.confirmsAlbumSaves()) return confirmedAlbumSaves.add(source, profileId, album)
        return albumSaveMutex.withLock {
            albumSavesInFlight.update { it + (album.id to saved) }
            try {
                val result = runSuspendCatching {
                    if (saved) source.writeActions().saveAlbum(album).map { } else source.writeActions().removeAlbum(album)
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
                if (result.isSuccess) {
                    if (activeProfileId.value == profileId) {
                        albumSavedOverlay.recordWrite(FavoriteStateOverlay.Key(profileId, album.id), saved)
                    }
                    if (source.id == MediaId.PROVIDER_SPOTIFY) {
                        runSuspendCatching {
                            spotifyLibrarySyncCoordinator
                                ?.recordAlbumSaved(profileId, album, saved, addedAt = spotifyAddedAt(clock()))
                        }
                    }
                    libraryAlbumsRevisions.update { it + (profileId to ((it[profileId] ?: 0L) + 1L)) }
                }
                result
            } finally {
                albumSavesInFlight.update { it - album.id }
            }
        }
    }

    /** Records an externally learned track favorite state (e.g. from Spotify App Remote). */
    fun recordFavoriteState(profileId: String, trackId: MediaId, saved: Boolean) {
        if (activeProfileId.value != profileId) return
        val key = FavoriteStateOverlay.Key(profileId, trackId)
        favoriteStateOverlay.markAsked(key)
        favoriteStateOverlay.recordRemote(key, saved)
    }

    /**
     * Persists a local-first rating on [repositoryScope] in call order, then pushes it to the
     * active provider one at a time, skipping pushes overtaken by newer writes for the same track.
     */
    fun setRating(trackId: MediaId, rating: Float): Job = writeRating(trackId, rating.coerceIn(0f, 10f), targetProfileId = null)

    /** Clears [trackId]'s rating back to null while retaining the row so cloud sync does not revive it. */
    fun clearRating(trackId: MediaId): Job = writeRating(trackId, null, targetProfileId = null)

    /** Persists and pushes a rating to [targetProfileId] without switching `activeProfileId`. */
    fun setRatingForProfile(trackId: MediaId, rating: Float, targetProfileId: String): Job =
        writeRating(trackId, rating.coerceIn(0f, 10f), targetProfileId = targetProfileId)

    /** Clears [trackId]'s rating on [targetProfileId] without switching `activeProfileId`. */
    fun clearRatingForProfile(trackId: MediaId, targetProfileId: String): Job =
        writeRating(trackId, null, targetProfileId = targetProfileId)

    private fun writeRating(trackId: MediaId, rating: Float?, targetProfileId: String?): Job =
        repositoryScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val pending = storeRating(trackId, rating, targetProfileId) ?: return@launch
            pushRating(pending)
        }

    private suspend fun storeRating(
        trackId: MediaId,
        localRating: Float?,
        targetProfileId: String?,
    ): LocalRating? {
        val profileId = targetProfileId ?: activeProfileId.value ?: return null
        val pending = LocalRating(
            profileId = profileId,
            songId = trackId.rawId,
            provider = trackId.provider,
            rating = localRating,
            serverRating = ((localRating ?: 0f) / 2f).roundToInt().coerceIn(0, 5),
            needsSync = true,
        )
        ratingStores.withLock {
            database.localRatingDao().upsert(pending)
            newestRatings[RatingKey(pending)] = pending
        }
        return pending
    }

    private suspend fun pushRating(pending: LocalRating) {
        ratingPushes.withLock {
            val key = RatingKey(pending)
            if (newestRatings[key] !== pending) return
            try {
                val trackId = MediaId(pending.provider, pending.songId)
                val active = activeSource.value
                if (activeProfileId.value == pending.profileId && active != null && active.id == pending.provider) {
                    active.writeActions().setScore(trackId, pending.rating, pending.serverRating).onSuccess {
                        database.localRatingDao()
                            .markSynced(pending.songId, pending.provider, pending.profileId, pending.rating)
                    }
                } else {
                    profileSourceProvider.withSourceFor(pending.profileId) { source ->
                        if (source.id != pending.provider) return@withSourceFor
                        source.writeActions().setScore(trackId, pending.rating, pending.serverRating).onSuccess {
                            database.localRatingDao()
                                .markSynced(pending.songId, pending.provider, pending.profileId, pending.rating)
                        }
                    }
                }
            } finally {
                newestRatings.remove(key, pending)
            }
        }
    }

    fun getRating(trackId: MediaId): Flow<LocalRating?> =
        activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(null)
            } else {
                database.localRatingDao().getRating(trackId.rawId, trackId.provider, profileId)
            }
        }

    fun getRatingForProfile(trackId: MediaId, targetProfileId: String?): Flow<LocalRating?> {
        if (targetProfileId.isNullOrBlank()) return getRating(trackId)
        return database.localRatingDao().getRating(trackId.rawId, trackId.provider, targetProfileId)
    }

    suspend fun getRatings(trackIds: Collection<MediaId>, profileId: String? = null): Map<MediaId, LocalRating> {
        val resolvedProfileId = profileId ?: activeProfileId.value ?: return emptyMap()
        if (trackIds.isEmpty()) return emptyMap()
        return trackIds.asSequence()
            .distinct()
            .groupBy { it.provider }
            .flatMap { (provider, ids) ->
                database.localRatingDao().getRatings(ids.map { it.rawId }, provider, resolvedProfileId)
            }
            .associateBy { MediaId(it.provider, it.songId) }
    }

    /**
     * Retries unsynced track ratings for the active profile one at a time, stopping early when the
     * provider does not support server ratings, the account switches, or consecutive failures hit
     * [RATING_RETRY_MAX_FAILURES].
     */
    suspend fun syncPendingRatings() {
        if (!ratingRetries.tryLock()) return
        try {
            val source = activeSource.value ?: return
            val profileId = activeProfileId.value ?: return
            val dao = database.localRatingDao()
            var failuresInARow = 0
            for (waiting in dao.getRatingsNeedingSync(source.id, profileId).first()) {
                val goOn = ratingPushes.withLock {
                    if (activeProfileId.value != profileId || activeSource.value !== source) return@withLock false
                    if (newestRatings.containsKey(RatingKey(waiting))) return@withLock true
                    val row = dao.getRatings(listOf(waiting.songId), waiting.provider, profileId).firstOrNull()
                    if (row == null || !row.needsSync) return@withLock true
                    val error = source.writeActions()
                        .setScore(MediaId(row.provider, row.songId), row.rating, row.serverRating)
                        .onSuccess { dao.markSynced(row.songId, row.provider, row.profileId, row.rating) }
                        .exceptionOrNull()
                    when (error) {
                        null -> failuresInARow = 0
                        is CancellationException -> throw error
                        is UnsupportedOperationException -> return@withLock false
                        else -> if ((error as? PlexException)?.isAboutTheItem != true) failuresInARow++
                    }
                    failuresInARow < RATING_RETRY_MAX_FAILURES
                }
                if (!goOn) return
            }
        } finally {
            ratingRetries.unlock()
        }
    }

    private fun isSpotifyActive(): Boolean =
        activeSource.value?.id == MediaId.PROVIDER_SPOTIFY && spotifyLibrarySyncCoordinator != null

    private fun requireSource(): MusicSource = activeSource.value
        ?: throw SubsonicException(
            code = -1,
            message = "No profile configured. Open Settings to add one.",
        )

    private fun requireSpotifySource(): SpotifyMusicSource =
        requireSource() as? SpotifyMusicSource
            ?: error("Active source is not Spotify")

    private fun spotifyProfileId(source: SpotifyMusicSource): String =
        source.profileId
            ?: activeProfileId.value
            ?: throw SubsonicException(code = -1, message = "No active profile")

    private fun spotifyAddedAt(epochMs: Long): String =
        Instant.ofEpochSecond(epochMs.floorDiv(1_000L)).toString()
}

private const val RATING_RETRY_MAX_FAILURES = 3

private data class RatingKey(val profileId: String, val provider: String, val songId: String) {
    constructor(rating: LocalRating) : this(rating.profileId, rating.provider, rating.songId)
}
