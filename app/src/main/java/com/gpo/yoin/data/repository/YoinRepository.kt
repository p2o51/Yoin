package com.gpo.yoin.data.repository

import com.gpo.yoin.data.remote.ai.AiProvider
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import androidx.room.withTransaction
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.toAboutGrounding
import com.gpo.yoin.data.local.AlbumAboutEntry
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumNoteDao
import com.gpo.yoin.data.local.AlbumNoteKey
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.settingsFor
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.local.LyricsCache
import com.gpo.yoin.data.cache.Cached
import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.local.LyricsCacheDao
import com.gpo.yoin.data.local.LyricsTranslationCache
import com.gpo.yoin.data.local.LyricsTranslationCacheDao
import com.gpo.yoin.data.local.MemoryCopyCache
import com.gpo.yoin.data.local.MemoryCopyCacheDao
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.HomeGridPoolCache
import com.gpo.yoin.data.local.toAlbum
import com.gpo.yoin.data.local.toGridPoolRow
import com.gpo.yoin.data.local.toPlaylist
import com.gpo.yoin.data.local.toTrack
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.TrackAlbumLink
import com.gpo.yoin.data.local.SongNoteDao
import com.gpo.yoin.data.local.SongNoteKey
import com.gpo.yoin.data.local.SpotifyHomeAlbumCache
import com.gpo.yoin.data.local.SpotifyHomeArtistCache
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryCandidateBuilder
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.data.lyrics.LrcParser
import com.gpo.yoin.data.lyrics.LyricPayload
import com.gpo.yoin.data.lyrics.LyricsCacheBudget
import com.gpo.yoin.data.lyrics.LyricsCachePolicy
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.lyrics.isChineseTargetLanguage
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LyricLine
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.remote.musicbrainz.MusicBrainzIsrcClient
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.FavoriteStatesIncompleteException
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.data.source.spotify.SpotifyActivityArtistArtwork
import com.gpo.yoin.data.source.spotify.SpotifyDevice
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.data.source.spotify.SpotifyPlayHistoryObject
import com.gpo.yoin.data.source.spotify.SpotifyPortraitPassEnd
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.data.source.spotify.toSpotifyLibraryArtistCache
import com.gpo.yoin.data.source.spotify.toSpotifyLibraryTrackCache
import com.gpo.yoin.data.source.spotify.toTrack
import com.gpo.yoin.perf.YoinPerf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Writes one detail's disk copy; the last argument is the write's guard, which
 * the store asks under its write lock (see `DetailCacheStore.write`).
 */
private typealias DetailDiskWrite<V> = suspend (profileId: String, value: V, stillCurrent: () -> Boolean) -> Unit

/**
 * A second key a loaded detail also answers to, known only once the value is:
 * an Apple Music library album opens as its catalog album, which Home's hero,
 * an Activities card or Memories later read by the catalog id. [keyOf] is that
 * key (null when it is the requested one); [diskWrite] stores the copy under it.
 */
private class DetailAlias<V>(val keyOf: (V) -> String?, val diskWrite: DetailDiskWrite<V>)

/**
 * Provider-agnostic orchestrator over local Room + the currently active
 * [MusicSource]. Remote calls are dispatched through `activeSource`; local
 * persistence (ratings, history, activity, song info) stays in Room.
 *
 * Adding a new backend means implementing [MusicSource] — nothing in this
 * class should need to change.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class YoinRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    /**
     * ProfileManager.activeSourceSettled: true once the active profile's source
     * is built or known not to come (no profile, unreadable credentials).
     * Never settled by default — a wait for the source then runs to its timeout.
     */
    val activeSourceSettled: Flow<Boolean> = flowOf(false),
    /**
     * ProfileManager.activeNeedsReconnect: the account in use needs its owner
     * before it works (its credentials couldn't be read, or Spotify revoked
     * them) — the one signal Home's avatar dot reads. False by default.
     */
    val activeNeedsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    private val database: YoinDatabase,
    private val geminiService: GeminiService,
    private val songAboutEntryDao: SongAboutEntryDao,
    private val geminiConfigDao: GeminiConfigDao,
    private val lyricsCacheDao: LyricsCacheDao,
    private val lyricsTranslationCacheDao: LyricsTranslationCacheDao,
    private val songNoteDao: SongNoteDao,
    private val albumNoteDao: AlbumNoteDao,
    private val albumRatingDao: AlbumRatingDao,
    private val memoryCopyCacheDao: MemoryCopyCacheDao,
    private val neoDbSyncService: NeoDBSyncService,
    private val lyricsProviderRegistry: LyricsProviderRegistry = LyricsProviderRegistry(),
    private val spotifyLibrarySyncCoordinator: SpotifyLibrarySyncCoordinator? = null,
    private val spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    private val repositoryScope: CoroutineScope = CoroutineScope(SupervisorJob()),
    private val clock: () -> Long = System::currentTimeMillis,
    private val detailCacheStore: DetailCacheStore? = null,
    /** AI settings v2 choices; null = Gemini only (tests, previews). */
    private val aiProviderStore: AiProviderStore? = null,
    /** The names an ISRC was released under, for lyrics; see [fetchLyricUnderOtherNames]. */
    private val isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames? =
        MusicBrainzIsrcClient()::names,
) {
    /** The AI settings for a call, or null when the chosen service has no key yet. */
    private fun readyAi(config: GeminiConfig?): AiSettings? =
        aiProviderStore.settingsFor(config).takeIf { it.isReady }

    // ── In-memory detail cache ─────────────────────────────────────────
    // Album / artist / playlist detail responses are network round-trips on
    // Spotify; cache them in-process so repeat opens (and preloaded items) are
    // instant. Size-bounded LRU (entry counts below) + a 20-min freshness TTL;
    // stale entries still serve as an offline-ish fallback when a refetch
    // fails. All cleared on profile switch (a different account = different data).
    private val albumDetailCache =
        DetailMemoryCache<Album>(maxSize = 96, ttlMs = 20L * 60 * 1000, clock = clock)
    private val artistDetailCache =
        DetailMemoryCache<ArtistDetail>(maxSize = 64, ttlMs = 20L * 60 * 1000, clock = clock)
    private val playlistDetailCache =
        DetailMemoryCache<Playlist>(maxSize = 48, ttlMs = 20L * 60 * 1000, clock = clock)

    // Album/artist provider metadata is ~stable, so the persistent disk copy is
    // served without a network hit for a week (instant cold-start / offline);
    // playlists are mutable and always revalidate (see getPlaylist).
    private val detailDiskFreshMs = 7L * 24 * 60 * 60 * 1000

    // Stale-while-revalidate: a disk-served album/artist older than this triggers
    // a background refresh ([revalidateDetail]), so a like/follow toggled on
    // another device or the official app converges on the next open instead of
    // lingering for the full disk-fresh week. Short-enough to catch real
    // changes, long-enough not to refetch something just opened.
    private val detailRevalidateAfterMs = 2L * 60 * 60 * 1000

    // Those background refreshes run a few at a time: Home reads dozens of
    // albums from disk as it opens, and each past the revalidate age sent its
    // refresh at once (46 on an Apple Music hand-off, answered with 429s).
    private val revalidationPermits = Semaphore(DETAIL_REVALIDATE_PARALLELISM)

    // Per profile, until when background refreshes wait out a rate limit the
    // service answered one of them with. One skipped meanwhile keeps its stale
    // disk copy, and a later open asks again.
    private val revalidationPausedUntil = ConcurrentHashMap<String, Long>()

    // Playlists revalidate on every open, but the copy a tap's own prefetch
    // fetched a moment ago IS that open's revalidation: for this long after a
    // network fetch the page takes it from mem instead of fetching the playlist
    // twice (prefetchPlaylist). Only a fetched copy counts — an offline
    // fallback's old one never does. Long enough to cover an Activity start or
    // a column's open spring, short enough that a later open always goes back
    // online.
    private val detailHandoffMs = 5_000L

    // Portraits for Spotify's Activities artists (owner Q16).
    private val spotifyActivityArtwork by lazy {
        SpotifyActivityArtistArtwork(
            homeCache = database.spotifyHomeCacheDao(),
            libraryCache = database.spotifyLibraryCacheDao(),
            activityEvents = database.activityEventDao(),
            detailCache = detailCacheStore,
            rateLimitGate = spotifyRateLimitGate,
            clock = clock
        )
    }

    /** Size-bounded, TTL'd in-memory cache for one detail type. Thread-safe. */
    private class DetailMemoryCache<V : Any>(
        maxSize: Int,
        private val ttlMs: Long,
        private val clock: () -> Long,
    ) {
        /** [fetched]: the value came from the network, not from disk or a fallback. */
        private class Entry<V>(val value: V, val cachedAt: Long, val fetched: Boolean)

        private val lru = Collections.synchronizedMap(
            object : LinkedHashMap<String, Entry<V>>(maxSize, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<V>>?): Boolean =
                    size > maxSize
            },
        )

        /**
         * In-flight loads keyed by [memKey], so concurrent readers of one
         * entity coalesce onto a single fetch — see [loadCachedDetail]. Held
         * per cache instance so the three detail types stay fully typed and a
         * shared raw `provider:rawId` can never collide across them.
         */
        val inFlight = ConcurrentHashMap<String, Deferred<DetailLoad<V>>>()

        /**
         * Bumped by [invalidate]. A shared load snapshots the generation before
         * it starts and skips its cache write-back when the counter has moved,
         * so a fetch that took off before an edit can't re-persist stale data.
         */
        private val generations = ConcurrentHashMap<String, Long>()

        /**
         * Bumped by every [invalidate], whatever its key. A load's alias key
         * ([DetailAlias]) is only learnt when the value arrives, too late to
         * snapshot its generation: the alias copy is written only when no
         * invalidation at all landed while the load was out.
         */
        private val invalidations = AtomicLong()

        fun generationOf(key: String): Long = generations[key] ?: 0L

        fun invalidationCount(): Long = invalidations.get()

        /**
         * Drop the entry AND detach any in-flight load: a post-edit re-read
         * must start a fresh fetch instead of coalescing onto a pre-edit one,
         * and the detached flight must not write its result back.
         */
        fun invalidate(key: String) {
            generations.merge(key, 1L) { old, inc -> old + inc }
            invalidations.incrementAndGet()
            inFlight.remove(key)
            lru.remove(key)
        }

        fun getFresh(key: String): V? {
            val entry = lru[key] ?: return null
            return entry.value.takeIf { clock() - entry.cachedAt <= ttlMs }
        }

        /** The entry when the network handed it over at most [maxAgeMs] ago. */
        fun getFetchedWithin(key: String, maxAgeMs: Long): V? {
            val entry = lru[key]?.takeIf { it.fetched } ?: return null
            return entry.value.takeIf { clock() - entry.cachedAt <= maxAgeMs }
        }

        fun getStale(key: String): V? = lru[key]?.value

        fun put(key: String, value: V, fetched: Boolean) {
            lru[key] = Entry(value, clock(), fetched)
        }

        fun remove(key: String) {
            lru.remove(key)
        }

        fun clear() {
            lru.clear()
        }

        /** [invalidate] every entry and every load still out, so none of them writes back what it read. */
        fun invalidateAll() {
            val keys = inFlight.keys.toSet() + synchronized(lru) { lru.keys.toSet() }
            keys.forEach(::invalidate)
        }
    }

    /**
     * One shared detail load's result plus where it came from (mem is answered
     * before a flight exists): disk | net | stale (the fetch failed, a cached
     * copy served instead, [fetchError] says why). [src] only feeds the
     * debug-only `detail.load` mark.
     */
    private class DetailLoad<V>(val value: V?, val src: String, val fetchError: String? = null)

    /**
     * Favorite state learned beyond each track's own flag — the service's
     * answers and Yoin's own landed writes — per account. Read only through
     * [observeFavoriteStates]; declared before init, which clears it.
     */
    private val favoriteStateOverlay = FavoriteStateOverlay(clock)

    /**
     * The same overlay for albums saved to the library ([Capability.ALBUM_SAVE]),
     * keyed by album id: the service's answers and Yoin's own landed saves and
     * removals. Read only through [observeAlbumSaved]; declared before init.
     */
    private val albumSavedOverlay = FavoriteStateOverlay(clock)

    /** Album saves and removals whose write is still out: the page shows them at once ([setAlbumSaved]). */
    private val albumSavesInFlight = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())

    init {
        repositoryScope.launch {
            var lastProfileId: String? = activeProfileId.value
            activeProfileId.collect { profileId ->
                if (profileId != lastProfileId) {
                    _favoriteOverrides.value = emptyMap()
                    favoriteStateOverlay.clear()
                    albumSavedOverlay.clear()
                    albumSavesInFlight.value = emptyMap()
                    albumDetailCache.clear()
                    artistDetailCache.clear()
                    playlistDetailCache.clear()
                    lastProfileId = profileId
                }
            }
        }
        // One-time hygiene: age out long-untouched persistent detail entries.
        detailCacheStore?.let { store -> repositoryScope.launch { store.purgeExpired() } }
    }

    data class SpotifyHomeJumpBackInCacheSnapshot(
        val albums: List<Album>,
        val artists: List<com.gpo.yoin.data.model.Artist>,
    )

    sealed interface AboutLoadResult {
        /** Canonical rows were already present (or successfully fetched). */
        data object Success : AboutLoadResult
        data object ApiKeyMissing : AboutLoadResult
        data class Error(val message: String) : AboutLoadResult
    }

    sealed interface AskAboutResult {
        data class Success(val answer: String) : AskAboutResult
        data object ApiKeyMissing : AskAboutResult
        data class Error(val message: String) : AskAboutResult
    }

    sealed interface AskTitleResult {
        data class Success(val title: String) : AskTitleResult
        data object ApiKeyMissing : AskTitleResult
        data class Error(val message: String) : AskTitleResult
    }

    /** How "Regenerate with Gemini" on one About row went ([regenerateAboutEntry]). */
    sealed interface AboutRegenerateResult {
        /** Gemini wrote the row again; [beforeTitle] / [beforeAnswer] are what it said before (for Undo). */
        data class Success(val beforeTitle: String?, val beforeAnswer: String) : AboutRegenerateResult

        /** Gemini came back with nothing for this row: it was left as it was. */
        data object NothingNew : AboutRegenerateResult
        data object ApiKeyMissing : AboutRegenerateResult
        data class Error(val message: String) : AboutRegenerateResult
    }

    /** How "Regenerate" on an album's About went ([regenerateAlbumAbout]). */
    sealed interface AlbumAboutRegenerateResult {
        /** Written again; [before] is what was there (for Undo, [restoreAlbumAbout]). */
        data class Success(val before: List<AlbumAboutEntry>) : AlbumAboutRegenerateResult

        /** The AI came back with nothing: the old About stays. */
        data object NothingNew : AlbumAboutRegenerateResult
        data object ApiKeyMissing : AlbumAboutRegenerateResult
        data class Error(val message: String) : AlbumAboutRegenerateResult
    }

    sealed interface LyricsTranslationResult {
        data class Success(
            val translations: Map<Int, String>,
            val lyrics: Lyrics? = null,
            val providerName: String? = null,
            val providerSongId: String? = null,
        ) : LyricsTranslationResult

        data class ProviderSwitchAvailable(
            val offer: LyricsTranslationProviderSwitchOffer,
        ) : LyricsTranslationResult

        data class AlreadyTargetLanguage(val targetLanguage: String) : LyricsTranslationResult
        data object ApiKeyMissing : LyricsTranslationResult
        data class Error(val message: String) : LyricsTranslationResult
    }

    data class LyricsTranslationProviderSwitchOffer(
        val providerName: String,
        val providerSongId: String,
        val lyrics: Lyrics,
        val rawLrc: String,
        val translations: Map<Int, String>,
    )

    data class LyricsApplyResult(
        val lyrics: Lyrics,
        val providerName: String,
        val providerSongId: String?,
    )

    data class LoadedLyrics(
        val lyrics: Lyrics,
        val providerName: String?,
        val providerSongId: String?,
    )

    data class LyricsSearchCandidate(
        val providerName: String,
        val songId: String,
        val title: String,
        val artist: String,
    )

    data class LyricsSearchProviderSection(
        val providerName: String,
        val candidates: List<LyricsSearchCandidate>,
        val errorMessage: String?,
    )

    /** True when a configured profile is currently active. */
    val isConfigured: Boolean
        get() = activeSource.value != null

    private val _favoriteOverrides = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
    val favoriteOverrides: StateFlow<Map<MediaId, Boolean>> = _favoriteOverrides.asStateFlow()

    /** Striped per-track lock so rapid favorite taps on the same track serialize. */
    private val favoriteMutexes = Array(64) { Mutex() }
    private val albumSaveMutex = Mutex()

    private data class LibraryStateKey(val profileId: String, val trackId: MediaId)
    private val libraryStates = MutableStateFlow<Map<LibraryStateKey, LibraryMembership>>(emptyMap())
    private val libraryMutexes = Array(64) { Mutex() }
    private val libraryRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val libraryRevision: Flow<Long> = combine(activeProfileId, libraryRevisions) { profileId, revisions ->
        revisions[profileId] ?: 0L
    }.distinctUntilChanged()

    private val libraryAlbumsRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())

    /**
     * Bumps, per profile, each time [setAlbumSaved] saved or removed an album
     * on the bound account, once the saved-albums mirror took the write:
     * Library then re-reads its albums from that mirror, never the service.
     */
    val libraryAlbumsRevision: Flow<Long> = combine(activeProfileId, libraryAlbumsRevisions) { profileId, revisions ->
        revisions[profileId] ?: 0L
    }.distinctUntilChanged()

    /** Membership belongs to an account, even when two accounts share the same catalog ID. */
    val trackLibraryStates: Flow<Map<MediaId, LibraryMembership>> =
        combine(activeProfileId, libraryStates) { profileId, states ->
            states.filterKeys { it.profileId == profileId }.mapKeys { it.key.trackId }
        }.distinctUntilChanged()

    fun observeLibraryMembership(id: MediaId): Flow<LibraryMembership> =
        trackLibraryStates.map { it[id] ?: LibraryMembership.Unknown }.distinctUntilChanged()

    suspend fun refreshLibraryMembership(track: Track): Result<LibraryMembership> =
        updateLibraryMembership(track, add = false)

    suspend fun addToLibrary(track: Track): Result<LibraryMembership> =
        updateLibraryMembership(track, add = true)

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
            // A queued tap must never mutate the outgoing account after switching profiles.
            if (activeSource.value !== source || activeProfileId.value != profileId) {
                return@withLock Result.failure(IllegalStateException("The music account changed"))
            }
            val result = try {
                if (add) source.writeActions().addToLibrary(track.id)
                else source.writeActions().libraryMembership(track.id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            if (activeSource.value === source && activeProfileId.value == profileId) {
                result.onSuccess { membership ->
                    val previous = libraryStates.value[key]
                    libraryStates.update { it + (key to membership) }
                    if (membership == LibraryMembership.Added && previous != LibraryMembership.Added &&
                        (add || previous == LibraryMembership.Pending)
                    ) {
                        libraryRevisions.update { it + (profileId to ((it[profileId] ?: 0L) + 1L)) }
                        track.albumId?.let(::invalidateAlbumDetail)
                    }
                }
            }
            result
        }
    }

    /**
     * Capability set of the currently active [MusicSource], or empty when no
     * profile is active. Single source of truth for UI gating — feature
     * composables should collect this (e.g. via `stateIn` in a ViewModel)
     * rather than reaching for `AppContainer.profileManager.activeSource`.
     */
    val capabilities: Flow<Set<Capability>> =
        activeSource.map { source -> source?.capabilities ?: emptySet() }

    /** Snapshot of [capabilities] for synchronous reads (e.g. click handlers). */
    fun currentCapabilities(): Set<Capability> =
        activeSource.value?.capabilities ?: emptySet()

    /**
     * Provider id of the currently active source (e.g. `"subsonic"` /
     * `"spotify"`), or `null` when no profile is active. Exposed as a flow
     * so backend-specific code (e.g. PlaybackManager) can react to
     * profile switches without peeking inside ProfileManager.
     */
    val activeProviderId: Flow<String?> =
        activeSource.map { source -> source?.id }

    /** Synchronous snapshot of [activeProviderId]. */
    fun currentProviderId(): String? = activeSource.value?.id

    /**
     * The active source as an opaque identity: it changes on every rebuild —
     * a rebuild for the same account too (its credentials were edited), which
     * the provider and profile ids don't show. Compare it; never call through it.
     */
    fun activeSourceIdentity(): Any? = activeSource.value

    /**
     * The active source, waiting up to [timeoutMs] for the first one. The
     * profile id is restored synchronously at launch, but ProfileManager
     * builds its source asynchronously, so for a beat every remote read would
     * fail with "No profile configured" (a cold start, a widget tap that opens
     * a detail page). Returns at once when a source is already active; null
     * when none comes — ProfileManager settled without one (no profile,
     * unreadable credentials), which ends the wait early, or the time ran out.
     * Callers then carry on exactly as they would have without waiting.
     */
    suspend fun awaitActiveSource(timeoutMs: Long): MusicSource? {
        activeSource.value?.let { source -> return source }
        withTimeoutOrNull(timeoutMs) {
            combine(activeSource, activeSourceSettled) { source, settled -> source != null || settled }
                .first { done -> done }
        }
        // Re-read: ProfileManager sets the source before it settles.
        return activeSource.value
    }

    /** Synchronous snapshot of the active profile id. */
    fun currentProfileId(): String? = activeProfileId.value
    val currentProfileIdFlow: Flow<String?> = activeProfileId

    private fun requireSource(): MusicSource = activeSource.value
        ?: throw SubsonicException(
            code = -1,
            message = "No profile configured. Open Settings to add one.",
        )

    private fun spotifyCoordinator(): SpotifyLibrarySyncCoordinator =
        spotifyLibrarySyncCoordinator
            ?: error("Spotify library sync is not configured")

    private fun isSpotifyActive(): Boolean =
        currentProviderId() == MediaId.PROVIDER_SPOTIFY && spotifyLibrarySyncCoordinator != null

    private fun requireProfileId(): String =
        currentProfileId()
            ?: throw SubsonicException(code = -1, message = "No active profile")

    private fun requireSpotifySource(): SpotifyMusicSource =
        requireSource() as? SpotifyMusicSource
            ?: error("Active source is not Spotify")

    private fun spotifyProfileId(source: SpotifyMusicSource): String =
        source.profileId ?: requireProfileId()

    private suspend fun ensureSpotifyLibraryFresh(
        source: SpotifyMusicSource,
        force: Boolean = false,
    ): Result<Unit> =
        spotifyCoordinator().refreshLibrary(
            profileId = spotifyProfileId(source),
            source = source,
            force = force,
        )

    private suspend fun markSpotifyLibraryStaleIfNeeded() {
        val coordinator = spotifyLibrarySyncCoordinator ?: return
        val source = activeSource.value as? SpotifyMusicSource ?: return
        coordinator.markStale(spotifyProfileId(source))
    }

    private suspend fun setSpotifyFavorite(
        track: Track?,
        id: MediaId,
        favorite: Boolean,
    ): Result<Unit> {
        // Bind the source ONCE up front (before any suspension). A mid-flight
        // profile switch must not re-route this write to the wrong account or
        // blow up with a ClassCastException downstream.
        val source = requireSpotifySource()
        val profileId = spotifyProfileId(source)
        val rawId = id.rawId
        val dao = database.spotifyLibraryCacheDao()

        // Serialize rapid true/false/true taps per track so the last tap wins
        // instead of two writes racing the optimistic row + the network call.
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
                // A new like goes to the top of the saved-tracks list (it sorts
                // by addedAt, newest first), where Spotify files it too.
                addedAt = if (favorite && existing?.isSaved != true) {
                    spotifyAddedAt(now)
                } else {
                    existing?.addedAt
                }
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

            runCatching {
                // Spotify saves are eventually consistent — an immediate
                // contains-check returns false and would wrongly downgrade a
                // successful favorite, so we trust the mutation result alone.
                source.writeActions().setFavorite(id, favorite).getOrThrow()
            }.onSuccess {
                // The written state — an unlike too, as an explicit false — before
                // the in-flight override goes, so the heart never falls back to a
                // stale copy in between (a queue track still flagged liked).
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
                    // Un-favorite removes the row so no isSaved=false orphan
                    // lingers in the saved-tracks cache.
                    dao.deleteTrack(profileId, rawId)
                }
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }.onFailure { error ->
                if (existing == null) {
                    // The optimistic row was created by this call — drop it.
                    dao.deleteTrack(profileId, rawId)
                } else {
                    // Back as it was, its read time too: restamped now, the
                    // old state would outrank a newer answer from Spotify
                    // (App Remote, a contains check) in the favorite overlay.
                    dao.updateTrackFavoriteState(
                        profileId = profileId,
                        trackId = rawId,
                        isSaved = existing.isSaved,
                        pending = false,
                        lastSyncError = error.message,
                        cachedAt = existing.cachedAt,
                    )
                }
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }
        }
    }

    // ── Albums ─────────────────────────────────────────────────────────

    suspend fun getAlbumList(type: String, size: Int = 20, offset: Int = 0): List<Album> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            val profileId = spotifyProfileId(source)
            ensureSpotifyLibraryFresh(source).getOrThrow()
            val albums = spotifyCoordinator().readAlbums(profileId)
            val sorted = when (type) {
                "alphabeticalByName" -> albums.sortedBy { it.name.lowercase() }
                // Subsonic semantics: "newest" = recently ADDED, "recent" =
                // recently played. Spotify's library only has addedAt, so both
                // map to it — callers use "newest" for 最近添加 across providers.
                "newest", "recent" -> albums.sortedByDescending { it.addedAt.orEmpty() }
                "random" -> albums.shuffled()
                else -> albums
            }
            return sorted.drop(offset.coerceAtLeast(0)).take(size.coerceAtLeast(0))
        }
        return requireSource().library().getAlbumList(type, size, offset)
    }

    suspend fun getTrack(id: MediaId): Track? = activeSource.value?.library()?.getTrack(id)

    suspend fun getAlbum(id: MediaId): Album? = loadCachedDetail(
        kind = "album",
        mem = albumDetailCache,
        baseKey = id.toString(),
        diskFreshMs = detailDiskFreshMs,
        diskRead = { profileId ->
            detailCacheStore?.readAlbum(profileId, id.toString())?.let { cached ->
                // Apple Music albums cached before the catalog-album/membership
                // format (no library-checked marker) must be re-fetched, not served.
                if (id.provider == MediaId.PROVIDER_APPLE_MUSIC) {
                    Cached(cached.cachedAt) { cached.value()?.takeUnless(::isPreMembershipAppleAlbum) }
                } else {
                    cached
                }
            }
        },
        diskWrite = { profileId, value, stillCurrent ->
            detailCacheStore?.writeAlbum(profileId, id.toString(), value, stillCurrent)
        },
        fetch = { requireSource().library().getAlbum(id) },
        // An Apple Music library album resolves to its catalog album, and the visit, plays and Memories then
        // name it by the catalog id: keep the copy under that id too, or Home's hero reads it again from the
        // network a second after the page opens.
        alias = DetailAlias(
            keyOf = { album -> album.id.toString().takeIf { it != id.toString() } },
            diskWrite = { profileId, album, stillCurrent ->
                detailCacheStore?.writeAlbum(profileId, album.id.toString(), album, stillCurrent)
            }
        )
    )?.also { album ->
        seedLibraryMembership(album)
        linkAlbumTracks(album)
    }

    /** Albums whose tracks were linked in this process: an album read many times (Home, Memories) writes once. */
    private val linkedAlbums: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Records which album each of [album]'s tracks belongs to (track_album_links), so a track rated or noted on
     * this album without ever playing in Yoin still counts for it in Memories and Rediscover.
     */
    private suspend fun linkAlbumTracks(album: Album) {
        val profileId = activeProfileId.value ?: return
        if (album.tracks.isEmpty() || !linkedAlbums.add("$profileId|${album.id}")) return
        val now = clock()
        val rows = album.tracks.map { track ->
            TrackAlbumLink(profileId, track.id.provider, track.id.rawId, album.id.rawId, TrackAlbumLink.SOURCE_DETAIL, now)
        }
        runCatching { database.trackAlbumLinkDao().upsertAll(rows) }
    }

    private fun isPreMembershipAppleAlbum(album: Album): Boolean =
        album.tracks.isNotEmpty() && album.tracks.none { it.extras.containsKey("appleMusicLibraryChecked") }

    /**
     * An Apple Music album load already resolved the user's library copy, so its
     * tracks carry confirmed membership (see AppleMusicSong.EXTRA_LIBRARY_CHECKED).
     * Seed the shared membership state from it; a Pending write is never overridden.
     */
    private fun seedLibraryMembership(album: Album) {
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

    // ── Artists ────────────────────────────────────────────────────────

    /**
     * The Library's Artists. On Spotify only the followed ones, as in its own
     * library: the cache also holds the artists of saved albums and liked
     * songs, which the saved-library search still reads
     * ([getSpotifyLocalSearchSnapshot]).
     */
    suspend fun getArtists(): List<ArtistIndex> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return readSpotifyFollowedArtists(spotifyProfileId(source))
        }
        return requireSource().library().getArtists()
    }

    /**
     * Spotify's followed artists as the synced cache holds them now: no
     * freshness check, so never a request. A follow or unfollow files its row
     * before it publishes its override ([setArtistFollowed]), so a re-read on
     * that override sees it. Null off Spotify, whose Artists isn't a cached list.
     */
    suspend fun readCachedFollowedArtists(): List<ArtistIndex>? {
        if (!isSpotifyActive()) return null
        return readSpotifyFollowedArtists(spotifyProfileId(requireSpotifySource()))
    }

    private suspend fun readSpotifyFollowedArtists(profileId: String): List<ArtistIndex> =
        spotifyCoordinator().readArtists(profileId)
            // A cached artist's isStarred is its isFollowed column.
            .filter { artist -> artist.isStarred && artist.name.isNotBlank() }
            .sortedBy { artist -> artist.name.lowercase() }
            .groupBy { artist ->
                artist.name.firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter)?.toString() ?: "#"
            }
            .toSortedMap()
            .map { (name, grouped) -> ArtistIndex(name = name, artists = grouped) }

    suspend fun getArtist(id: MediaId): ArtistDetail? = loadCachedDetail(
        kind = "artist",
        mem = artistDetailCache,
        baseKey = id.toString(),
        diskFreshMs = detailDiskFreshMs,
        diskRead = { profileId -> detailCacheStore?.readArtist(profileId, id.toString()) },
        diskWrite = { profileId, value, stillCurrent ->
            detailCacheStore?.writeArtist(profileId, id.toString(), value, stillCurrent)
        },
        fetch = { requireSource().library().getArtist(id) },
    )

    // ── Search ─────────────────────────────────────────────────────────

    suspend fun search(query: String): SearchResults =
        requireSource().library().search(query)

    suspend fun searchMore(query: String, type: SearchResultType, offset: Int): SearchResults =
        requireSource().library().searchMore(query, type, offset)

    suspend fun searchCurrentLibrary(query: String): SearchResults =
        requireSource().library().searchLibrary(query)

    /**
     * The Library's Songs, [size] from [offset]. On Spotify the liked songs
     * from the synced cache — SpotifyMusicSource has no list of its own — in
     * Liked Songs' own order (newest like first, same-second likes as Spotify
     * lists them; the cache's read keeps it), so a row can start that
     * collection at itself.
     */
    suspend fun getLibrarySongs(size: Int = 100, offset: Int = 0): List<Track> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return readSpotifyLikedSongs(spotifyProfileId(source), size, offset)
        }
        return requireSource().library().getLibrarySongs(size, offset)
    }

    /**
     * [getLibrarySongs] on Spotify as the synced cache holds it now: no
     * freshness check, so never a request — a heart's re-read must not set
     * off a library sync. A like or unlike files its row before it publishes
     * its override, so a re-read on that override sees it. Null off Spotify,
     * whose Songs isn't a cached list.
     */
    suspend fun readCachedLikedSongs(size: Int = 100, offset: Int = 0): List<Track>? {
        if (!isSpotifyActive()) return null
        return readSpotifyLikedSongs(spotifyProfileId(requireSpotifySource()), size, offset)
    }

    private suspend fun readSpotifyLikedSongs(profileId: String, size: Int, offset: Int): List<Track> =
        spotifyCoordinator()
            .readTracks(profileId)
            .drop(offset.coerceAtLeast(0))
            .take(size.coerceAtLeast(0))

    // ── Favorites ──────────────────────────────────────────────────────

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
        // The cached album bakes in each track's isStarred at fetch time; drop it
        // so the next open re-derives the star instead of showing the pre-toggle
        // state once the transient favoriteOverrides entry is cleared.
        return result.onSuccess { track.albumId?.let { invalidateAlbumDetail(it) } }
    }

    /**
     * Follow / unfollow an artist — a distinct action from [setFavorite] (on
     * Spotify the follow endpoint, not the saved-tracks library). Optimistic via
     * [favoriteOverrides]; invalidates the cached artist detail on success so the
     * follow heart isn't served stale on re-open.
     *
     * On Spotify, Library's Artists are the followed ones, read from the synced
     * cache: the artist's row is filed there first, as a like files its track
     * (an artist not cached yet is filed from [artist]), and put back if the
     * write fails. No request beyond the follow itself.
     */
    suspend fun setArtistFollowed(id: MediaId, followed: Boolean, artist: ArtistDetail? = null): Result<Unit> {
        if (id.provider == MediaId.PROVIDER_SPOTIFY && isSpotifyActive()) {
            return setSpotifyArtistFollowed(id, followed, artist)
        }
        _favoriteOverrides.value = _favoriteOverrides.value + (id to followed)
        return requireSource().writeActions().setArtistFollowed(id, followed)
            .onSuccess {
                invalidateArtistDetail(id)
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }
            .onFailure {
                _favoriteOverrides.value = _favoriteOverrides.value - id
            }
    }

    private suspend fun setSpotifyArtistFollowed(id: MediaId, followed: Boolean, artist: ArtistDetail?): Result<Unit> {
        // Bound once, before any suspension, as setSpotifyFavorite does.
        val source = requireSpotifySource()
        val profileId = spotifyProfileId(source)
        val dao = database.spotifyLibraryCacheDao()
        val mutex = favoriteMutexes[(id.hashCode() and Int.MAX_VALUE) % favoriteMutexes.size]
        return mutex.withLock {
            val existing = dao.getArtist(profileId, id.rawId)
            val filed = existing?.copy(isFollowed = followed)
                ?: artist?.takeIf { followed }?.let { detail ->
                    com.gpo.yoin.data.model.Artist(
                        id = id,
                        name = detail.name,
                        albumCount = detail.albumCount,
                        coverArt = detail.coverArt,
                        isStarred = true
                    ).toSpotifyLibraryArtistCache(profileId, cachedAt = clock())
                }
            // Held over a library sync from now: one that read its lists
            // before this write would otherwise rewrite the row away.
            val ticket = spotifyLibrarySyncCoordinator
                ?.holdArtistFollow(profileId, id.rawId, followed, row = filed?.takeIf { followed })
            filed?.let { row -> dao.upsertArtist(row) }
            _favoriteOverrides.value = _favoriteOverrides.value + (id to followed)
            source.writeActions().setArtistFollowed(id, followed)
                .onSuccess { invalidateArtistDetail(id) }
                .onFailure {
                    ticket?.let { spotifyLibrarySyncCoordinator?.forgetArtistFollow(profileId, id.rawId, it) }
                    when {
                        existing != null -> dao.upsertArtist(existing)
                        filed != null -> dao.deleteArtist(profileId, id.rawId)
                    }
                }
                .also { _favoriteOverrides.value = _favoriteOverrides.value - id }
        }
    }

    suspend fun getStarred(): Starred {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            val profileId = spotifyProfileId(source)
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return spotifyCoordinator().readStarred(profileId)
        }
        return requireSource().library().getStarred()
    }


    // ── Random ─────────────────────────────────────────────────────────

    suspend fun getRandomSongs(size: Int = 20): List<Track> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            val profileId = spotifyProfileId(source)
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return spotifyCoordinator()
                .readTracks(profileId)
                .shuffled()
                .take(size.coerceAtLeast(0))
        }
        return requireSource().library().getRandomSongs(size)
    }

    // ── Spotify Home cache ────────────────────────────────────────────

    suspend fun getCachedSpotifyHomeJumpBackIn(
        profileId: String,
        maxAgeMs: Long,
    ): SpotifyHomeJumpBackInCacheSnapshot {
        val minCachedAt = System.currentTimeMillis() - maxAgeMs
        val dao = database.spotifyHomeCacheDao()
        return SpotifyHomeJumpBackInCacheSnapshot(
            albums = dao.getFreshAlbums(profileId, minCachedAt).map(SpotifyHomeAlbumCache::toAlbum),
            artists = dao.getFreshArtists(profileId, minCachedAt).map(SpotifyHomeArtistCache::toArtist),
        )
    }

    suspend fun replaceSpotifyHomeJumpBackInCache(
        profileId: String,
        albums: List<Album>,
        artists: List<com.gpo.yoin.data.model.Artist>,
        cachedAt: Long = System.currentTimeMillis(),
    ) {
        database.withTransaction {
            val dao = database.spotifyHomeCacheDao()
            dao.deleteAlbumsForProfile(profileId)
            dao.deleteArtistsForProfile(profileId)
            dao.insertAlbums(
                albums
                    .distinctBy { album -> album.id }
                    .mapIndexed { index, album ->
                        album.toSpotifyHomeAlbumCache(
                            profileId = profileId,
                            sortOrder = index,
                            cachedAt = cachedAt,
                        )
                    },
            )
            dao.insertArtists(
                artists
                    .distinctBy { artist -> artist.id }
                    .mapIndexed { index, artist ->
                        artist.toSpotifyHomeArtistCache(
                            profileId = profileId,
                            sortOrder = index,
                            cachedAt = cachedAt,
                        )
                    },
            )
        }
    }

    // ── Home grid pool cache ──────────────────────────────────────────

    data class HomeGridPoolSnapshot(
        val albums: List<Album>,
        val tracks: List<Track>,
        val playlists: List<Playlist>,
        val cachedAt: Long,
    )

    /**
     * The persisted Jump Back In candidate pools for the active
     * profile+provider, in their stored (pre-shuffled) order. Null when
     * nothing is cached, or when [maxAgeMs] is given and the pools are older —
     * pass null to accept any age (the instant pre-paint path).
     */
    suspend fun getCachedHomeGridPools(maxAgeMs: Long?): HomeGridPoolSnapshot? {
        val provider = activeSource.value?.id ?: return null
        val profileId = activeProfileId.value ?: return null
        val rows = database.homeGridPoolDao().getForProfile(profileId, provider)
        if (rows.isEmpty()) return null
        val cachedAt = rows.minOf(HomeGridPoolCache::cachedAt)
        if (maxAgeMs != null && cachedAt < System.currentTimeMillis() - maxAgeMs) return null
        return HomeGridPoolSnapshot(
            albums = rows.filter { it.itemType == HomeGridPoolCache.TYPE_ALBUM }
                .map(HomeGridPoolCache::toAlbum),
            tracks = rows.filter { it.itemType == HomeGridPoolCache.TYPE_TRACK }
                .map(HomeGridPoolCache::toTrack),
            playlists = rows.filter { it.itemType == HomeGridPoolCache.TYPE_PLAYLIST }
                .map(HomeGridPoolCache::toPlaylist),
            cachedAt = cachedAt,
        )
    }

    /** Replace the active profile+provider's pools atomically, in list order. */
    suspend fun replaceHomeGridPools(
        albums: List<Album>,
        tracks: List<Track>,
        playlists: List<Playlist>,
    ) {
        val provider = activeSource.value?.id ?: return
        val profileId = activeProfileId.value ?: return
        val cachedAt = clock()
        val rows = buildList {
            albums.filter { it.id.provider == provider }.mapIndexedTo(this) { index, album ->
                album.toGridPoolRow(profileId, index, cachedAt)
            }
            tracks.filter { it.id.provider == provider }.mapIndexedTo(this) { index, track ->
                track.toGridPoolRow(profileId, index, cachedAt)
            }
            playlists.filter { it.id.provider == provider }.mapIndexedTo(this) { index, playlist ->
                playlist.toGridPoolRow(profileId, index, cachedAt)
            }
        }
        database.withTransaction {
            database.homeGridPoolDao().deleteForProfile(profileId, provider)
            database.homeGridPoolDao().insertAll(rows)
        }
    }

    /** The provider's own recently played albums (see MusicLibrary.getRecentlyPlayedAlbums). */
    suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> =
        requireSource().library().getRecentlyPlayedAlbums(size)

    /** A public link to [id] for Share / "Open in …" (see MusicMetadata.webUrl); null without one. */
    suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? =
        try {
            requireSource().metadata().webUrl(kind, id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }

    /**
     * A share link made now for [id] (see MusicMetadata.createShareLink):
     * success(null) where the service makes none, failure when the server
     * refused or couldn't be reached.
     */
    suspend fun createShareLink(kind: WebLinkKind, id: MediaId, description: String?): Result<String?> =
        try {
            Result.success(requireSource().metadata().createShareLink(kind, id, description))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }

    /**
     * [track]'s album and artist: its own, or the ones its service names when asked (Apple Music's playlist,
     * library and search songs come without them; see MusicMetadata.songLinks). Either is null when there is
     * none to open.
     */
    suspend fun songLinks(track: Track): SongLinks {
        val own = SongLinks(track.albumId, track.artistId)
        if (own.albumId != null && own.artistId != null) return own
        val asked = try {
            val source = requireSource()
            if (source.id != track.id.provider) null else source.metadata().songLinks(track.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        return SongLinks(own.albumId ?: asked?.albumId, own.artistId ?: asked?.artistId)
    }

    // ── Playlists ──────────────────────────────────────────────────────

    suspend fun getPlaylists(): List<Playlist> {
        if (isSpotifyActive()) {
            val source = requireSpotifySource()
            val profileId = spotifyProfileId(source)
            ensureSpotifyLibraryFresh(source).getOrThrow()
            return spotifyCoordinator().readPlaylists(profileId)
        }
        return requireSource().library().getPlaylists()
    }

    suspend fun refreshSpotifyLibrary(force: Boolean = false): Result<Unit> {
        if (!isSpotifyActive()) return Result.success(Unit)
        val source = requireSpotifySource()
        return spotifyCoordinator().refreshLibrary(
            profileId = spotifyProfileId(source),
            source = source,
            force = force,
        )
    }

    /**
     * Bumps each time a Spotify library sync rewrites the active profile's
     * mirror. Reads take a stale mirror at once and its sync lands later
     * ([SpotifyLibrarySyncCoordinator.refreshLibrary]); this says when, so a
     * page on screen can take the fresh lists in place. Constant for other
     * services.
     */
    val spotifyLibrarySynced: Flow<Long> =
        (spotifyLibrarySyncCoordinator?.syncedRevisions ?: MutableStateFlow<Map<String, Long>>(emptyMap()))
            .let { revisions ->
                combine(activeProfileId, revisions) { profileId, synced -> synced[profileId] ?: 0L }
            }
            .distinctUntilChanged()

    /** True when the active Spotify profile has any cached library data. */
    suspend fun hasSpotifyCachedData(): Boolean {
        if (!isSpotifyActive()) return false
        val profileId = currentProfileId() ?: return false
        return spotifyCoordinator().hasAnyCachedData(profileId)
    }

    suspend fun getSpotifyLocalSearchSnapshot(): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot? {
        if (!isSpotifyActive()) return null
        val profileId = currentProfileId() ?: return null
        return spotifyCoordinator().readLocalSearchSnapshot(profileId)
    }

    suspend fun isSpotifyLibraryCacheFresh(): Boolean {
        if (!isSpotifyActive()) return false
        val profileId = currentProfileId() ?: return false
        return spotifyCoordinator().isCacheFresh(profileId)
    }

    suspend fun getPlaylist(id: MediaId): Playlist? = loadCachedDetail(
        kind = "playlist",
        mem = playlistDetailCache,
        baseKey = id.toString(),
        // Playlists are user-mutable → always revalidate online; disk is only an
        // offline fallback (and is overwritten by the next successful fetch).
        diskFreshMs = 0L,
        diskRead = { profileId -> detailCacheStore?.readPlaylist(profileId, id.toString()) },
        diskWrite = { profileId, value, stillCurrent ->
            detailCacheStore?.writePlaylist(profileId, id.toString(), value, stillCurrent)
        },
        fetch = { requireSource().library().getPlaylist(id) },
    )

    // ── Detail cache read-through + preload ────────────────────────────

    /**
     * In-memory cache key, profile-scoped so one account's detail can never be
     * served under another's (the disk layer is already keyed by profileId).
     * Neither a profile id nor a MediaId contains a space, so it's unambiguous.
     */
    private fun memKey(baseKey: String, profileId: String? = activeProfileId.value): String =
        if (profileId != null) "$profileId $baseKey" else baseKey

    /**
     * Layered read: in-memory fresh → disk-fresh (skip network) → network (write
     * both layers) → on error, any disk / in-memory copy (offline resilience).
     * Disk is profile-scoped + size-bounded ([DetailCacheStore]); mem is the hot
     * front keyed by [memKey] so accounts never cross. Concurrent loads of one
     * key are coalesced onto a single shared fetch (single-flight).
     *
     * `diskFreshMs == 0` (playlists) means "always revalidate online": neither
     * the mem nor the disk fresh fast-path is trusted, so external edits aren't
     * masked; the caches then serve only as an offline fallback — save for a
     * copy the network handed over within [detailHandoffMs] (a tap's own
     * prefetch). For trusted (album/artist) entries a disk hit older than
     * [detailRevalidateAfterMs] kicks off a background refresh
     * (stale-while-revalidate).
     *
     * Debug builds time every call as `detail.load` ([kind] is only that
     * mark's label; docs/perf/yoinperf-logging.md).
     */
    private suspend fun <V : Any> loadCachedDetail(
        kind: String,
        mem: DetailMemoryCache<V>,
        baseKey: String,
        diskFreshMs: Long,
        diskRead: suspend (profileId: String) -> Cached<V>?,
        diskWrite: DetailDiskWrite<V>,
        fetch: suspend () -> V?,
        alias: DetailAlias<V>? = null,
    ): V? {
        val perf = YoinPerf.begin("detail.load")
        val profileId = activeProfileId.value
        val key = memKey(baseKey, profileId)
        memHit(mem, key, diskFreshMs)?.let {
            if (perf != null) YoinPerf.end(perf, "kind" to kind, "id" to baseKey, "src" to "mem")
            return it
        }
        var startedFlight = false
        // Single-flight: racing loads of one key (a tap's prefetch + the page it
        // opens, a prefetch burst, a queue build) share one Deferred instead of
        // each paying the fetch. It runs on [repositoryScope] so a cancelled waiter
        // (e.g. an abandoned prefetch) can't abort the load for the rest, and a
        // failure propagates to every waiter. The entry is removed as the load
        // completes, so a failure never poisons its key.
        val shared = mem.inFlight.computeIfAbsent(key) {
            startedFlight = true
            repositoryScope.async {
                loadDetailFromDiskOrNetwork(mem, key, profileId, diskFreshMs, diskRead, diskWrite, fetch, alias)
            }.also { deferred ->
                // invokeOnCompletion, not try/finally: it fires even when the
                // scope is cancelled before the body runs, and the two-arg
                // remove can't evict a newer flight for the same key.
                deferred.invokeOnCompletion { mem.inFlight.remove(key, deferred) }
            }
        }
        if (perf == null) return shared.await().value
        val loaded = try {
            shared.await()
        } catch (e: Throwable) {
            YoinPerf.end(perf, "kind" to kind, "id" to baseKey, "src" to "err", "err" to e.javaClass.simpleName)
            throw e
        }
        YoinPerf.end(
            perf,
            "kind" to kind,
            "id" to baseKey,
            "src" to loaded.src,
            "provider" to baseKey.substringBefore(':').takeIf { loaded.src == "net" },
            // Coalesced onto a load already in flight (a prefetch, another reader).
            "joined" to (!startedFlight).takeIf { it },
            "err" to loaded.fetchError
        )
        return loaded.value
    }

    /**
     * The mem entry [loadCachedDetail] answers with: any within the cache's TTL,
     * or for playlists only a fetch within the hand-off ([detailHandoffMs]).
     */
    private fun <V : Any> memHit(mem: DetailMemoryCache<V>, key: String, diskFreshMs: Long): V? =
        if (diskFreshMs > 0L) mem.getFresh(key) else mem.getFetchedWithin(key, detailHandoffMs)

    /**
     * The shared (single-flight) part of [loadCachedDetail]: disk-fresh →
     * network → on error, any disk / in-memory copy. The raw disk row is read
     * up front only when its freshness can be trusted (album/artist);
     * playlists (`diskFreshMs == 0`) go straight to the network and consult
     * disk purely as an offline fallback. The JSON decode is deferred to
     * [Cached.value], so a row that is never served is never decoded. A fetched
     * value is returned as soon as it is in mem; its disk copy is written in
     * the background ([persistDetail]). A fetched value that also answers to
     * an [alias] key is kept under it as well ([putAlias]).
     */
    private suspend fun <V : Any> loadDetailFromDiskOrNetwork(
        mem: DetailMemoryCache<V>,
        key: String,
        profileId: String?,
        diskFreshMs: Long,
        diskRead: suspend (profileId: String) -> Cached<V>?,
        diskWrite: DetailDiskWrite<V>,
        fetch: suspend () -> V?,
        alias: DetailAlias<V>? = null,
    ): DetailLoad<V> {
        suspend fun diskRow(): Cached<V>? =
            profileId?.let { runCatching { diskRead(it) }.getOrNull() }

        // Snapshot the invalidation generation: an edit that lands while this
        // load is in flight bumps it, and every write-back below must then be
        // skipped or it would resurrect pre-edit data (7d fresh on disk).
        val generation = mem.generationOf(key)
        val invalidations = mem.invalidationCount()
        fun canWriteBack(): Boolean =
            activeProfileId.value == profileId && mem.generationOf(key) == generation

        // The alias key is unknown until the value is, so its guard is stricter:
        // no invalidation of any key since this load began.
        fun canWriteAlias(): Boolean = canWriteBack() && mem.invalidationCount() == invalidations

        val disk = if (diskFreshMs > 0L) diskRow() else null
        if (disk != null && clock() - disk.cachedAt <= diskFreshMs) {
            disk.value()?.let { value ->
                // No alias copy from here: the alias key may hold a fresher fetch of its own.
                if (canWriteBack()) mem.put(key, value, fetched = false)
                if (clock() - disk.cachedAt > detailRevalidateAfterMs) {
                    revalidateDetail(mem, key, profileId, diskWrite, fetch, alias)
                }
                return DetailLoad(value, src = "disk")
            }
        }
        return try {
            val fetched = fetch()?.also { value ->
                // TOCTOU: only persist if still on the profile we resolved under
                // and the key wasn't invalidated mid-flight — a stale write-back
                // must not poison another account or overwrite a fresher edit.
                if (canWriteBack()) {
                    mem.put(key, value, fetched = true)
                    persistDetail(profileId, value, diskWrite, ::canWriteBack)
                }
                putAlias(mem, key, profileId, value, alias, canWrite = ::canWriteAlias)
            }
            DetailLoad(fetched, src = "net")
        } catch (e: Exception) {
            // Not `fetched`: a playlist's hand-off must never pass this old copy
            // off as the open's revalidation.
            val fallback = (disk ?: diskRow())?.value()
                ?.also { if (canWriteBack()) mem.put(key, it, fetched = false) }
                ?: mem.getStale(key) ?: throw e
            DetailLoad(fallback, src = "stale", fetchError = e.javaClass.simpleName)
        }
    }

    /**
     * Write a fetched detail's disk copy on [repositoryScope], off the load's
     * path: the page has its value from mem already, so it must not wait on the
     * JSON encode, the upsert or a budget trim. [stillCurrent] is the load's
     * profile + generation guard; the store re-asks it under its write lock
     * right before the upsert, so an invalidation that lands while the write
     * waits still wins (see [DetailCacheStore]).
     */
    private fun <V : Any> persistDetail(
        profileId: String?,
        value: V,
        diskWrite: DetailDiskWrite<V>,
        stillCurrent: () -> Boolean
    ) {
        if (profileId == null) return
        repositoryScope.launch { runCatching { diskWrite(profileId, value, stillCurrent) } }
    }

    /**
     * Keep a fetched [value] under its [alias] key as well, in mem and (in the
     * background) on disk: a no-op without an alias, when the value answers to
     * [key] alone, or when [canWrite] (the load's alias guard) says no. Only a
     * fetch is copied, never a disk or fallback copy, so the alias key is
     * never set back to something older than what it may already hold.
     */
    private fun <V : Any> putAlias(
        mem: DetailMemoryCache<V>,
        key: String,
        profileId: String?,
        value: V,
        alias: DetailAlias<V>?,
        canWrite: () -> Boolean
    ) {
        val aliasKey = alias?.keyOf?.invoke(value)?.let { memKey(it, profileId) } ?: return
        if (aliasKey == key || !canWrite()) return
        mem.put(aliasKey, value, fetched = true)
        persistDetail(profileId, value, alias.diskWrite, canWrite)
    }

    /**
     * Background refresh of an already-served (slightly stale) disk entry, at
     * most [DETAIL_REVALIDATE_PARALLELISM] at a time ([revalidationPermits]).
     * One that waited its turn is dropped if the account changed or an edit
     * dropped its key meanwhile, and none is sent while the account's service
     * is rate-limiting them ([revalidationPausedUntil]).
     */
    private fun <V : Any> revalidateDetail(
        mem: DetailMemoryCache<V>,
        key: String,
        profileId: String?,
        diskWrite: DetailDiskWrite<V>,
        fetch: suspend () -> V?,
        alias: DetailAlias<V>? = null,
    ) {
        val generation = mem.generationOf(key)
        val invalidations = mem.invalidationCount()
        val pauseKey = profileId.orEmpty()
        fun paused() = clock() < (revalidationPausedUntil[pauseKey] ?: 0L)
        fun stillCurrent() = activeProfileId.value == profileId && mem.generationOf(key) == generation
        fun aliasStillCurrent() = stillCurrent() && mem.invalidationCount() == invalidations
        if (paused()) return
        repositoryScope.launch {
            revalidationPermits.withPermit {
                if (paused() || !stillCurrent()) return@withPermit
                val value = try {
                    fetch()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    error.rateLimitPauseMs()?.let { pauseMs ->
                        revalidationPausedUntil.merge(pauseKey, clock() + pauseMs) { a, b -> maxOf(a, b) }
                    }
                    null
                } ?: return@withPermit
                if (stillCurrent()) {
                    mem.put(key, value, fetched = true)
                    if (profileId != null) runCatching { diskWrite(profileId, value, ::stillCurrent) }
                }
                putAlias(mem, key, profileId, value, alias, canWrite = ::aliasStillCurrent)
            }
        }
    }

    /**
     * Forget every album, artist and playlist page kept for [profileId] (memory and disk), so each reads
     * afresh: after a setting that changes what the service answers, such as an Apple Music account's
     * name region.
     */
    suspend fun forgetDetails(profileId: String) {
        if (profileId == activeProfileId.value) {
            // Loads already out read under the old setting: detached, they can't write it back.
            albumDetailCache.invalidateAll()
            artistDetailCache.invalidateAll()
            playlistDetailCache.invalidateAll()
        }
        detailCacheStore?.removeProfile(profileId)
    }

    /** Drop the cached album detail (mem + disk) so its next read re-derives. */
    private fun invalidateAlbumDetail(id: MediaId) {
        val profileId = activeProfileId.value
        albumDetailCache.invalidate(memKey(id.toString(), profileId))
        profileId?.let { p -> repositoryScope.launch { detailCacheStore?.removeAlbum(p, id.toString()) } }
    }

    /** Drop the cached artist detail (mem + disk) — e.g. after a follow toggle. */
    private fun invalidateArtistDetail(id: MediaId) {
        val profileId = activeProfileId.value
        artistDetailCache.invalidate(memKey(id.toString(), profileId))
        profileId?.let { p -> repositoryScope.launch { detailCacheStore?.removeArtist(p, id.toString()) } }
    }

    /** Drop the cached playlist detail (mem + disk) after a playlist edit. */
    private suspend fun invalidatePlaylistDetail(id: MediaId) {
        val profileId = activeProfileId.value
        playlistDetailCache.invalidate(memKey(id.toString(), profileId))
        profileId?.let { detailCacheStore?.removePlaylist(it, id.toString()) }
    }

    /**
     * Warm the cache for something the user is likely to open next
     * (fire-and-forget on [repositoryScope]; no-op when the load would be
     * answered from mem anyway). e.g. the artist page preloads its album
     * carousel so each tap opens instantly, and every detail entry calls it the
     * moment the tap lands (ui/detail/DetailPrefetch.kt).
     *
     * A page that loads the same id meanwhile shares this load's single flight,
     * whichever of the two reaches it first: there is never a second request.
     */
    fun prefetchAlbum(id: MediaId) = prefetchDetail(albumDetailCache, id.toString(), detailDiskFreshMs) { getAlbum(id) }

    fun prefetchArtist(id: MediaId) =
        prefetchDetail(artistDetailCache, id.toString(), detailDiskFreshMs) { getArtist(id) }

    fun prefetchPlaylist(id: MediaId) =
        prefetchDetail(playlistDetailCache, id.toString(), diskFreshMs = 0L) { getPlaylist(id) }

    private fun <V : Any> prefetchDetail(
        cache: DetailMemoryCache<V>,
        baseKey: String,
        diskFreshMs: Long,
        load: suspend () -> V?,
    ) {
        if (memHit(cache, memKey(baseKey), diskFreshMs) != null) return
        repositoryScope.launch { runCatching { load() } }
    }

    suspend fun createPlaylist(name: String, description: String? = null): Result<Playlist> =
        requireSource().writeActions().createPlaylist(name = name, description = description)
            .onSuccess { markSpotifyLibraryStaleIfNeeded() }

    suspend fun renamePlaylist(
        id: MediaId,
        name: String,
        description: String? = null,
    ): Result<Unit> {
        // The account the rename is made on: the rows it renames are that account's.
        val profileId = activeProfileId.value
        return requireSource().writeActions().renamePlaylist(id = id, name = name, description = description)
            .onSuccess {
                markSpotifyLibraryStaleIfNeeded()
                invalidatePlaylistDetail(id)
                renameStoredPlaylist(profileId, id, name)
                _playlistRenames.tryEmit(PlaylistRename(profileId, id, name))
            }
    }

    /**
     * A playlist renamed on its page, as the service took it: Home's rows keep
     * a name of their own (the Activities' history rows, Jump Back In's pool),
     * so they take this one without reading Home again.
     */
    data class PlaylistRename(val profileId: String?, val id: MediaId, val name: String)

    private val _playlistRenames = MutableSharedFlow<PlaylistRename>(extraBufferCapacity = 16)
    val playlistRenames: SharedFlow<PlaylistRename> = _playlistRenames.asSharedFlow()

    /** The history rows and the pooled Jump Back In row of [id] on [profileId]'s account take [name]. */
    private suspend fun renameStoredPlaylist(profileId: String?, id: MediaId, name: String) {
        if (profileId.isNullOrBlank()) return
        try {
            database.activityEventDao().renamePlaylist(
                profileId = profileId,
                provider = id.provider,
                entityIds = listOf(id.rawId, id.toString()),
                title = name,
            )
            database.homeGridPoolDao().renamePlaylist(profileId, id.provider, id.rawId, name)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // The service has the name; the next read of Home brings it.
        }
    }

    suspend fun deletePlaylist(id: MediaId): Result<Unit> {
        // The account the deletion is made on: the rows it drops are that account's.
        val profileId = activeProfileId.value
        return deletePlaylistOn(profileId, requireSource(), id)
    }

    /**
     * Deletes on the account in use now, read here: its profile and its
     * source, taken together. Sent later, it goes to that source or nowhere —
     * a switch that commits in between fails it instead of sending it to the
     * next account, where the same id may be another playlist.
     */
    fun playlistDeleterForCurrentAccount(): suspend (MediaId) -> Result<Unit> {
        val profileId = activeProfileId.value
        val source = activeSource.value
        return { id ->
            if (source == null || activeSource.value !== source) {
                Result.failure(IllegalStateException("Account changed"))
            } else {
                deletePlaylistOn(profileId, source, id)
            }
        }
    }

    private suspend fun deletePlaylistOn(profileId: String?, source: MusicSource, id: MediaId): Result<Unit> =
        source.writeActions().deletePlaylist(id)
            .onSuccess {
                markSpotifyLibraryStaleIfNeeded()
                invalidatePlaylistDetail(id)
                forgetStoredPlaylist(profileId, id)
            }

    /**
     * A deleted playlist leaves the rows Home reads it from: [profileId]'s
     * history rows of it (the Activities) and its pooled Jump Back In row, so
     * the next read of Home doesn't bring it back.
     */
    private suspend fun forgetStoredPlaylist(profileId: String?, id: MediaId) {
        if (profileId.isNullOrBlank()) return
        try {
            database.activityEventDao().deletePlaylist(
                profileId = profileId,
                provider = id.provider,
                entityIds = listOf(id.rawId, id.toString()),
            )
            database.homeGridPoolDao().deletePlaylist(profileId, id.provider, id.rawId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // The service no longer has it; Home drops it from the feed up (HomeViewModel).
        }
    }

    suspend fun addTracksToPlaylist(
        playlistId: MediaId,
        tracks: List<MediaId>,
    ): Result<String?> =
        requireSource().writeActions().addTracksToPlaylist(playlistId = playlistId, tracks = tracks)
            .onSuccess {
                markSpotifyLibraryStaleIfNeeded()
                invalidatePlaylistDetail(playlistId)
            }

    suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String? = null,
    ): Result<String?> =
        requireSource().writeActions().removeTracksFromPlaylist(
            playlistId = playlistId,
            items = items,
            snapshotId = snapshotId,
        ).onSuccess {
            markSpotifyLibraryStaleIfNeeded()
            invalidatePlaylistDetail(playlistId)
        }

    // ── Rating (local-first, best-effort server sync) ──────────────────

    // Stores land in call order; provider pushes go out one at a time.
    private val ratingStores = Mutex()
    private val ratingPushes = Mutex()

    /** Per track and profile, the newest rating stored whose push hasn't run yet ([pushRating]). */
    private val newestRatings = ConcurrentHashMap<RatingKey, LocalRating>()

    /**
     * Rates [trackId] on [repositoryScope], not in the caller's: stored at
     * once (local-first, in call order), then pushed to the provider, so a
     * window that closes meanwhile drops neither. A store never waits on a
     * push still out; pushes go one at a time, and one that a newer rating
     * of the same track overtook while it waited is skipped. The job is the
     * whole write, push included.
     */
    fun setRating(trackId: MediaId, rating: Float): Job = writeRating(trackId, rating.coerceIn(0f, 10f))

    /**
     * Takes [trackId] back to "not rated" (null, never 0.0, which is a score).
     * The album scrapbook's track sheet and Now Playing's clear button (the bar
     * dragged onto it, or TalkBack's "Clear rating") offer this. The row is kept with
     * no score rather than deleted: track ratings don't sync deletes, so a
     * deleted row would come back from the cloud copy. The provider gets 0
     * (Subsonic: remove the rating), as it does for a 0.0.
     */
    fun clearRating(trackId: MediaId): Job = writeRating(trackId, null)

    private fun writeRating(trackId: MediaId, rating: Float?): Job =
        repositoryScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val pending = storeRating(trackId, rating) ?: return@launch
            pushRating(pending)
        }

    private suspend fun storeRating(trackId: MediaId, localRating: Float?): LocalRating? {
        val profileId = activeProfileId.value ?: return null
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
            // Overtaken while it waited: the newer rating's own push carries it.
            if (newestRatings[key] !== pending) return
            try {
                if (activeProfileId.value != pending.profileId) return
                val source = activeSource.value ?: return
                if (source.id != pending.provider) return
                val trackId = MediaId(pending.provider, pending.songId)
                source.writeActions().setRating(trackId, pending.serverRating).onSuccess {
                    // Not an upsert of this write's row: a newer rating stored while
                    // this call was out must not be rolled back to this one.
                    database.localRatingDao()
                        .markSynced(pending.songId, pending.provider, pending.profileId, pending.rating)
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

    // ── Favorite state (the heart) ─────────────────────────────────────

    /**
     * The one read of a track's heart — Now Playing and the album rows both
     * use it. The user's write in flight wins ([favoriteOverrides]); else the
     * newest of what was learned for the active account: Yoin's own landed
     * write (an unlike as an explicit false, held for
     * [FAVORITE_WRITE_GRACE_MS] while Spotify catches up), the service's
     * answer ([refreshFavoriteStates], [recordFavoriteState]) and Spotify's
     * saved-tracks mirror row; else the track's own flag. Spotify's mirror
     * holds only the newest 200 likes, so for an older one the answer is
     * what turns the heart on. See [resolveFavoriteState].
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
                        nowMs = nowMs
                    )
                }
            }
        }.distinctUntilChanged()
    }

    /** [observeFavoriteStates] for one track. */
    fun observeFavoriteState(track: Track): Flow<FavoriteState> = observeFavoriteStates(listOf(track))
        .map { states -> states[track.id] ?: FavoriteState(track.isStarred) }
        .distinctUntilChanged()

    /**
     * Asks the active service whether [tracks] are favorites now (Spotify:
     * the Web API's contains, 40 tracks a request, one request after
     * another). Each track at most once per [minIntervalMs], whoever asks —
     * an album page and Now Playing don't both spend a request on it. Does
     * nothing while Spotify's rate-limit gate is closed, nor for a service
     * that can't be asked; a failure is not retried — the tracks it left
     * unanswered stay asked for the interval — but the answers of the
     * requests before it are kept. An answer landing after an account switch
     * is dropped.
     *
     * [album]: the page's album, whose saved state ([observeAlbumSaved]) rides
     * the same requests, first in line — asked only where the service saves
     * albums, its saved-albums mirror (the newest 200) doesn't already hold
     * it and no save or removal of Yoin's is still out or inside its grace,
     * at most once per [minIntervalMs] too. It adds a request only where the
     * tracks leave it no room: they fill whole requests (40, 80 … asked), or
     * were all asked within the interval (Now Playing asked about the single
     * that's playing) — without that answer the page has no library row.
     */
    suspend fun refreshFavoriteStates(
        tracks: List<Track>,
        minIntervalMs: Long = FAVORITE_RECHECK_INTERVAL_MS,
        album: Album? = null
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
        val answer = try {
            source.writeActions().favoriteStates(asked, albums = listOfNotNull(askedAlbum))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
        val failure = answer.exceptionOrNull()
        // A service that can't be asked (Subsonic: its tracks carry the exact star) asked nothing.
        if (failure is UnsupportedOperationException) return
        // A read that stopped part way (a 429 on a later batch) keeps what its earlier requests learned.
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
            "ms" to clock() - startedAtMs
        )
        if (activeSource.value !== source || activeProfileId.value != profileId) return
        answered.forEach { (id, saved) ->
            val overlay = if (id == askedAlbum) albumSavedOverlay else favoriteStateOverlay
            overlay.recordRemote(FavoriteStateOverlay.Key(profileId, id), saved)
        }
    }

    /**
     * Whether [albumId]'s saved state should ride this check: the service
     * saves albums, its mirror doesn't already say saved (a 200-album mirror
     * says nothing about the albums beyond it), no save or removal of Yoin's
     * is still out or inside its grace — any answer Spotify gave now would
     * lose to it ([resolveLearnedFavoriteState]), so asking would spend a
     * request on nothing (a removal drops the mirror row, so without this the
     * next resume asked about the album alone) — and it wasn't asked within
     * [minIntervalMs]. Claimed as asked when it is due.
     */
    private suspend fun albumSaveAskDue(
        source: MusicSource,
        profileId: String,
        albumId: MediaId,
        minIntervalMs: Long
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

    // ── Album saved to the library (Spotify) ──────────────────────────

    /**
     * Whether [albumId] is in the active account's library, for the album
     * page's Save / Remove row. [AlbumSavedState.Unsupported] where the
     * active service can't save an album ([Capability.ALBUM_SAVE] — Subsonic,
     * Apple Music). Else the same resolution as a track's heart: a save or
     * removal in flight wins; else the newest of Yoin's landed write (held
     * for [FAVORITE_WRITE_GRACE_MS]), the service's answer
     * ([refreshFavoriteStates] with the album) and the saved-albums mirror
     * row. With none of those it is [AlbumSavedState.Unknown] — never "not
     * saved", since an album beyond the mirror's newest 200 may well be saved
     * — and the row stays out until one arrives.
     */
    fun observeAlbumSaved(albumId: MediaId): Flow<AlbumSavedState> =
        combine(activeSource, activeProfileId) { source, profileId -> source to profileId }
            .flatMapLatest { (source, profileId) ->
                val savesAlbums = source != null && Capability.ALBUM_SAVE in source.capabilities &&
                    source.id == albumId.provider
                if (!savesAlbums || profileId.isNullOrBlank()) {
                    return@flatMapLatest flowOf(AlbumSavedState.Unsupported)
                }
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
                        nowMs = clock()
                    )
                    when (known?.isStarred) {
                        true -> AlbumSavedState.Saved
                        false -> AlbumSavedState.NotSaved
                        null -> AlbumSavedState.Unknown
                    }
                }
            }
            .distinctUntilChanged()

    /**
     * Saves [album] to the active account's library or removes it. Shown at
     * once ([observeAlbumSaved]); a failure rolls the row back and is
     * returned for the page's snackbar. On success the write holds for the
     * grace and the saved-albums mirror takes it at once (a save files the
     * album at the top of Recently added), so nothing marks the library
     * stale; Library re-reads its albums from the mirror
     * ([libraryAlbumsRevision]). Writes run one at a time, so the last tap wins.
     */
    suspend fun setAlbumSaved(album: Album, saved: Boolean): Result<Unit> {
        // Bound once: a profile switch mid-write must not land it on another account.
        val source = activeSource.value
            ?: return Result.failure(IllegalStateException("No active source"))
        val profileId = activeProfileId.value
            ?: return Result.failure(IllegalStateException("No active profile"))
        if (Capability.ALBUM_SAVE !in source.capabilities || album.id.provider != source.id) {
            return Result.failure(UnsupportedOperationException("Saving albums is unavailable"))
        }
        return albumSaveMutex.withLock {
            albumSavesInFlight.update { it + (album.id to saved) }
            try {
                val result = try {
                    source.writeActions().setAlbumSaved(album, saved)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    Result.failure(error)
                }
                if (result.isSuccess) {
                    if (activeProfileId.value == profileId) {
                        // The written state before the in-flight one goes, so the row never flickers back.
                        albumSavedOverlay.recordWrite(FavoriteStateOverlay.Key(profileId, album.id), saved)
                    }
                    // Persist the bound account's success even if it is no longer the active one.
                    if (source.id == MediaId.PROVIDER_SPOTIFY) {
                        runCatching {
                            spotifyLibrarySyncCoordinator
                                ?.recordAlbumSaved(profileId, album, saved, addedAt = spotifyAddedAt(clock()))
                        }.onFailure { error -> if (error is CancellationException) throw error }
                    }
                    libraryAlbumsRevisions.update { it + (profileId to ((it[profileId] ?: 0L) + 1L)) }
                }
                result
            } finally {
                albumSavesInFlight.update { it - album.id }
            }
        }
    }

    /**
     * Records the service's answer for [trackId] on [profileId]'s account,
     * learned some other way than [refreshFavoriteStates] — Now Playing's App
     * Remote check, which PlaybackManager makes. Counts as an ask for the
     * throttle. Dropped when that account is no longer the active one.
     */
    fun recordFavoriteState(profileId: String, trackId: MediaId, saved: Boolean) {
        if (activeProfileId.value != profileId) return
        val key = FavoriteStateOverlay.Key(profileId, trackId)
        favoriteStateOverlay.markAsked(key)
        favoriteStateOverlay.recordRemote(key, saved)
    }

    /** [profileId] null = the active profile (Memories reads another account's rows by passing it). */
    suspend fun getRatings(trackIds: Collection<MediaId>, profileId: String? = null): Map<MediaId, LocalRating> {
        val profileId = profileId ?: activeProfileId.value ?: return emptyMap()
        if (trackIds.isEmpty()) return emptyMap()
        return trackIds.asSequence()
            .distinct()
            .groupBy { it.provider }
            .flatMap { (provider, ids) ->
                database.localRatingDao().getRatings(ids.map { it.rawId }, provider, profileId)
            }
            .associateBy { MediaId(it.provider, it.songId) }
    }

    private val ratingRetries = Mutex()

    /**
     * Sends again the ratings the active service hasn't taken: written offline, while its
     * server was down, or just before a switch away ([pushRating] leaves those marked
     * needsSync). Called when an account becomes active and when a network comes back
     * (AppContainer.retryPendingRatings).
     *
     * One at a time behind [ratingPushes], like a fresh rating's own push, and never over a
     * newer one: each row is read again right before it goes, and its flag is cleared by
     * [com.gpo.yoin.data.local.LocalRatingDao.markSynced], which leaves a rating changed
     * meanwhile alone.
     *
     * Ends early when nothing more will go through: the service keeps no ratings (Spotify and
     * Apple Music: they stay local), the account changed, or [RATING_RETRY_MAX_FAILURES] sends
     * in a row failed (still offline). One rating the server refuses for its own reasons (the
     * song is gone there) is passed over, so it never holds the others back.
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
                    // The account moved on: these ratings are another server's now.
                    if (activeProfileId.value != profileId || activeSource.value !== source) return@withLock false
                    // A rating written since has its own push on the way.
                    if (newestRatings.containsKey(RatingKey(waiting))) return@withLock true
                    val row = dao.getRatings(listOf(waiting.songId), waiting.provider, profileId).firstOrNull()
                    if (row == null || !row.needsSync) return@withLock true
                    val error = source.writeActions()
                        .setRating(MediaId(row.provider, row.songId), row.serverRating)
                        .onSuccess { dao.markSynced(row.songId, row.provider, row.profileId, row.rating) }
                        .exceptionOrNull()
                    when (error) {
                        null -> failuresInARow = 0
                        is CancellationException -> throw error
                        is UnsupportedOperationException -> return@withLock false
                        else -> failuresInARow++
                    }
                    failuresInARow < RATING_RETRY_MAX_FAILURES
                }
                if (!goOn) return
            }
        } finally {
            ratingRetries.unlock()
        }
    }

    // ── Notes ──────────────────────────────────────────────────────────

    fun observeNotes(trackId: MediaId): Flow<List<SongNote>> =
        activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                songNoteDao.observeForTrack(trackId.rawId, trackId.provider, profileId)
            }
        }

    fun observeCrossProviderNotes(
        trackId: MediaId,
        title: String,
        artist: String,
    ): Flow<List<SongNote>> {
        val normalizedTitle = title.trim()
        val normalizedArtist = artist.trim()
        if (normalizedTitle.isEmpty() || normalizedArtist.isEmpty()) {
            return flowOf(emptyList())
        }
        return activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                songNoteDao.observeCrossProvider(
                    title = normalizedTitle,
                    artist = normalizedArtist,
                    trackId = trackId.rawId,
                    provider = trackId.provider,
                    profileId = profileId,
                )
            }
        }
    }

    /**
     * Which of [trackIds] carry a note, asked [NOTE_KEYS_PER_QUERY] ids at a
     * time: a playlist has no ceiling, and SQLite before 3.32 (Android 11 and
     * older) binds at most 999 values to one query.
     */
    fun observeTracksWithNotes(trackIds: Collection<MediaId>): Flow<Set<MediaId>> {
        val distinctTrackIds = trackIds.distinct()
        if (distinctTrackIds.isEmpty()) {
            return flowOf(emptySet())
        }

        return activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(emptySet())
            }

            val groupedFlows = distinctTrackIds
                .groupBy(MediaId::provider)
                .flatMap { (provider, ids) ->
                    ids.chunked(NOTE_KEYS_PER_QUERY).map { chunk ->
                        songNoteDao.observeKeys(
                            trackIds = chunk.map(MediaId::rawId),
                            provider = provider,
                            profileId = profileId,
                        )
                    }
                }

            if (groupedFlows.size == 1) {
                groupedFlows.first().map { keys -> keys.toMediaIdSet() }
            } else {
                combine(groupedFlows) { groups ->
                    buildSet {
                        groups.forEach { keys ->
                            addAll(keys.toMediaIdSet())
                        }
                    }
                }
            }
        }
    }

    /** User tapped Save —— 为当前曲目追加一条新的笔记。content 空串会被忽略。 */
    suspend fun addNote(track: Track, content: String, positionMs: Long? = null): SongNote? {
        val profileId = activeProfileId.value ?: return null
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return null
        val now = clock()
        val note = SongNote(
            id = java.util.UUID.randomUUID().toString(),
            profileId = profileId,
            trackId = track.id.rawId,
            provider = track.id.provider,
            content = trimmed,
            createdAt = now,
            updatedAt = now,
            title = track.title.orEmpty(),
            artist = track.artist.orEmpty(),
            positionMs = positionMs,
        )
        songNoteDao.insert(note)
        return note
    }

    suspend fun updateNote(note: SongNote, content: String) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            songNoteDao.deleteById(note.id)
            return
        }
        songNoteDao.update(note.copy(content = trimmed, updatedAt = clock()))
    }

    /**
     * Deletes song note [id] on [repositoryScope], not in the caller's. Now Playing deletes a note when its
     * undo window closes, and when the screen goes away first (closed, its Activity finishing) — by then the
     * screen's ViewModel may already be cleared, and a delete launched in its scope never ran: the note stayed
     * in the database and came back (the Note page, Home's Jump Back In). The job is the delete.
     */
    fun deleteNoteById(id: String): Job =
        repositoryScope.launch(start = CoroutineStart.UNDISPATCHED) { songNoteDao.deleteById(id) }

    /**
     * New text for one note, by id (the album page's scrapbook); blank deletes it. Returns the note as it
     * was, so a delete can be undone with [restoreNote]; null when there is no such note.
     */
    suspend fun editNoteById(id: String, content: String): SongNote? {
        val note = songNoteDao.getById(id) ?: return null
        updateNote(note, content)
        return note
    }

    /** [editNoteById] that also files the note at [positionMs] (Now Playing's edit, whose stamp can re-align it). */
    suspend fun editNoteById(id: String, content: String, positionMs: Long?): SongNote? {
        val note = songNoteDao.getById(id) ?: return null
        updateNote(note.copy(positionMs = positionMs?.coerceAtLeast(0L) ?: note.positionMs), content)
        return note
    }

    /** Ticks or unticks the to-do on [lineIndex] of a song note (a tap on its box); the rest as written. */
    suspend fun toggleNoteChecklist(id: String, lineIndex: Int) {
        val note = songNoteDao.getById(id) ?: return
        val toggled = com.gpo.yoin.shared.notes.NoteMarkup.toggleChecklist(note.content, lineIndex)
        if (toggled != note.content) songNoteDao.update(note.copy(content = toggled, updatedAt = clock()))
    }

    /** [toggleNoteChecklist] for an album note. */
    suspend fun toggleAlbumNoteChecklist(id: String, lineIndex: Int) {
        val note = albumNoteDao.getById(id) ?: return
        val toggled = com.gpo.yoin.shared.notes.NoteMarkup.toggleChecklist(note.content, lineIndex)
        if (toggled != note.content) albumNoteDao.update(note.copy(content = toggled, updatedAt = clock()))
    }

    /**
     * Puts a deleted note back (Undo), same id and moment. Stamped now, so it outlives the delete that
     * cloud sync may already have sent.
     */
    suspend fun restoreNote(note: SongNote) {
        songNoteDao.insert(note.copy(updatedAt = maxOf(clock(), note.updatedAt + 1)))
    }

    /**
     * The album a song is on, for opening it from a note mention: what the service says, else what Yoin
     * learned locally (a play, a track→album link). Null when nothing knows.
     */
    suspend fun findTrackAlbum(trackId: MediaId): MediaId? {
        val fromService = try {
            activeSource.value?.library()?.getTrack(trackId)?.albumId
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        if (fromService != null) return fromService
        val profileId = activeProfileId.value ?: return null
        val linked = database.trackAlbumLinkDao().get(profileId, trackId.provider, trackId.rawId)?.albumId
            ?: database.playHistoryDao().getMostRecentPlay(trackId.rawId, trackId.provider, profileId)?.albumId
        return linked?.takeIf(String::isNotBlank)
            ?.let { MediaId(trackId.provider, MediaId.storedRawId(trackId.provider, it)) }
    }

    /**
     * What a note's mention shows before its name (notes 0.6.4): a song's cover (from Yoin's own plays first,
     * then the service), an album's cover, an artist's picture. Null when nothing has one.
     */
    suspend fun mentionArtworkUrl(kind: com.gpo.yoin.shared.notes.MentionKind, id: MediaId, size: Int): String? {
        val cover: CoverRef? = try {
            when (kind) {
                com.gpo.yoin.shared.notes.MentionKind.Track -> {
                    val profileId = activeProfileId.value
                    val played = profileId?.let {
                        database.playHistoryDao().getMostRecentPlay(id.rawId, id.provider, it)?.coverArtId
                    }
                    played?.takeIf(String::isNotBlank)?.let(CoverRef::fromStorageKey)
                        ?: activeSource.value?.library()?.getTrack(id)?.coverArt
                }
                com.gpo.yoin.shared.notes.MentionKind.Album -> getAlbum(id)?.coverArt
                com.gpo.yoin.shared.notes.MentionKind.Artist -> getArtist(id)?.coverArt
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        return resolveCoverUrl(cover, size)
    }

    // ── Album notes ────────────────────────────────────────────────────

    fun observeAlbumNotes(albumId: MediaId): Flow<List<AlbumNote>> =
        activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                albumNoteDao.observeForAlbum(albumId.rawId, albumId.provider, profileId)
            }
        }

    fun observeAlbumsWithNotes(albumIds: Collection<MediaId>): Flow<Set<MediaId>> {
        val distinct = albumIds.distinct()
        if (distinct.isEmpty()) return flowOf(emptySet())
        return activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(emptySet())
            }
            val grouped = distinct.groupBy(MediaId::provider)
                .map { (provider, ids) ->
                    albumNoteDao.observeKeys(ids.map(MediaId::rawId), provider, profileId)
                }
            if (grouped.size == 1) {
                grouped.first().map { keys -> keys.toAlbumMediaIdSet() }
            } else {
                combine(grouped) { groups ->
                    buildSet { groups.forEach { addAll(it.toAlbumMediaIdSet()) } }
                }
            }
        }
    }

    suspend fun addAlbumNote(album: Album, content: String): AlbumNote? {
        val profileId = activeProfileId.value ?: return null
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return null
        val now = clock()
        val note = AlbumNote(
            id = java.util.UUID.randomUUID().toString(),
            profileId = profileId,
            albumId = album.id.rawId,
            provider = album.id.provider,
            content = trimmed,
            createdAt = now,
            updatedAt = now,
            albumName = album.name,
            artist = album.artist.orEmpty(),
        )
        albumNoteDao.insert(note)
        return note
    }

    suspend fun updateAlbumNote(note: AlbumNote, content: String) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            albumNoteDao.deleteById(note.id)
            return
        }
        albumNoteDao.update(note.copy(content = trimmed, updatedAt = clock()))
    }

    suspend fun deleteAlbumNoteById(id: String) {
        albumNoteDao.deleteById(id)
    }

    /**
     * New text for one album note, by id (the scrapbook's sticky); blank deletes it. Returns the note as it
     * was, so a delete can be undone with [restoreAlbumNote]; null when there is no such note. An album
     * holds any number of notes (owner 2026-11-22); [addAlbumNote] appends one.
     */
    suspend fun editAlbumNoteById(id: String, content: String): AlbumNote? {
        val note = albumNoteDao.getById(id) ?: return null
        updateAlbumNote(note, content)
        return note
    }

    /** Puts a deleted album note back (Undo), same id and creation time, stamped now. */
    suspend fun restoreAlbumNote(note: AlbumNote) {
        albumNoteDao.insert(note.copy(updatedAt = maxOf(clock(), note.updatedAt + 1)))
    }

    /**
     * 把该专辑的单曲笔记原文按 (曲目序 → content) 拼起来 —— 只用于 AlbumDetail
     * 的默认聚合展示和 Review 草稿灵感。不推到 NeoDB。
     */
    suspend fun aggregateSongNotesForAlbum(album: Album): String {
        val profileId = activeProfileId.value ?: return ""
        if (album.tracks.isEmpty()) return ""
        val trackIds = album.tracks.map(Track::id)
        return trackIds.asSequence()
            .distinct()
            .groupBy(MediaId::provider)
            .flatMap { (provider, ids) ->
                songNoteDao.getForTracks(
                    trackIds = ids.map(MediaId::rawId),
                    provider = provider,
                    profileId = profileId,
                )
            }
            .sortedBy(SongNote::createdAt)
            .joinToString(separator = "\n\n") { note -> note.content }
    }

    // ── Album ratings / review ─────────────────────────────────────────

    fun observeAlbumRating(albumId: MediaId): Flow<AlbumRating?> =
        activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(null)
            } else {
                albumRatingDao.observe(albumId.rawId, albumId.provider, profileId)
            }
        }

    suspend fun setAlbumRating(album: Album, rating: Float) {
        val profileId = activeProfileId.value ?: return
        val existing = albumRatingDao.get(album.id.rawId, album.id.provider, profileId)
        val entry = (existing ?: AlbumRating(
            profileId = profileId,
            albumId = album.id.rawId,
            provider = album.id.provider,
            rating = 0f,
            review = null,
            neoDbReviewUuid = null,
        )).copy(
            rating = rating.coerceIn(0f, 10f),
            ratingNeedsSync = true,
            updatedAt = clock(),
        )
        albumRatingDao.upsert(entry)
    }

    suspend fun setAlbumReview(album: Album, review: String?) {
        val profileId = activeProfileId.value ?: return
        val normalized = review?.trim().takeUnless { it.isNullOrEmpty() }
        val existing = albumRatingDao.get(album.id.rawId, album.id.provider, profileId)
        val entry = (existing ?: AlbumRating(
            profileId = profileId,
            albumId = album.id.rawId,
            provider = album.id.provider,
            rating = 0f,
            review = null,
            neoDbReviewUuid = null,
        )).copy(
            review = normalized,
            reviewNeedsSync = true,
            updatedAt = clock(),
            // The written date moves only when the words do; cleared = no date.
            reviewUpdatedAt = when {
                normalized == null -> null
                normalized == existing?.review -> existing.reviewUpdatedAt ?: clock()
                else -> clock()
            },
        )
        albumRatingDao.upsert(entry)
    }

    suspend fun pushAlbumToNeoDB(album: Album): Result<Unit> =
        activeProfileId.value
            ?.let { profileId -> neoDbSyncService.pushAlbum(profileId, album) }
            ?: Result.failure(IllegalStateException("No active profile"))

    suspend fun pullAlbumFromNeoDB(album: Album): Result<AlbumRating?> =
        activeProfileId.value
            ?.let { profileId -> neoDbSyncService.pullAlbum(profileId, album) }
            ?: Result.failure(IllegalStateException("No active profile"))

    suspend fun isNeoDBConfigured(): Boolean = neoDbSyncService.isConfigured()

    // ── Album Memory candidates ───────────────────────────────────────

    /**
     * Memory-eligible album candidates. [includeIneligible] returns every
     * scanned candidate instead (Home's Rediscover pool); `memoryEligible(limit)`
     * on that list equals the default result.
     */
    suspend fun getAlbumMemoryCandidates(
        limit: Int = 48,
        includeIneligible: Boolean = false,
    ): List<AlbumMemoryCandidate> {
        val source = activeSource.value ?: return emptyList()
        val profileId = activeProfileId.value ?: return emptyList()
        return AlbumMemoryCandidateBuilder(
            profileId = profileId,
            provider = source.id,
            // Cached path (mem LRU + disk + single-flight) — the builder must
            // never hit source.library().getAlbum directly, or a 48-album scan
            // becomes a raw network fan-out.
            getAlbum = ::getAlbum,
            playHistoryDao = database.playHistoryDao(),
            activityEventDao = database.activityEventDao(),
            localRatingDao = database.localRatingDao(),
            albumRatingDao = albumRatingDao,
            albumNoteDao = albumNoteDao,
            songNoteDao = songNoteDao,
            songAboutEntryDao = songAboutEntryDao,
            resolveCoverUrl = { ref, size -> resolveCoverUrl(ref, size) },
        ).build(limit, includeIneligible).withoutLinkedCopies(profileId, source.id)
    }

    /**
     * Another account's Memory candidates ([profileId] on [provider], not the one in use), for the Memories
     * deck that shows every account's memories. Local only: its rows plus the album details Yoin cached for
     * that account on disk — that account's source isn't built, so nothing goes to the network. An album
     * without a cached detail still qualifies by its review / notes. [resolveCoverUrl] is that account's.
     */
    suspend fun getOtherProfileAlbumMemoryCandidates(
        profileId: String,
        provider: String,
        resolveCoverUrl: (CoverRef, Int) -> String?,
        limit: Int = 24,
    ): List<AlbumMemoryCandidate> = AlbumMemoryCandidateBuilder(
        profileId = profileId,
        provider = provider,
        getAlbum = { id -> getCachedAlbumFor(profileId, id) },
        playHistoryDao = database.playHistoryDao(),
        activityEventDao = database.activityEventDao(),
        localRatingDao = database.localRatingDao(),
        albumRatingDao = albumRatingDao,
        albumNoteDao = albumNoteDao,
        songNoteDao = songNoteDao,
        songAboutEntryDao = songAboutEntryDao,
        resolveCoverUrl = resolveCoverUrl,
    ).build(limit).withoutLinkedCopies(profileId, provider)

    /**
     * One candidate per linked group (album links, owner 2026-11-29: a release under two ids is one album in
     * Memories and Rediscover): the first, strongest, copy of each stays; the others' are dropped. A failed read
     * of the links leaves the list as it is.
     */
    private suspend fun List<AlbumMemoryCandidate>.withoutLinkedCopies(
        profileId: String,
        provider: String,
    ): List<AlbumMemoryCandidate> {
        val edges = try {
            database.albumLinkDao().forAccount(profileId, provider).mapNotNull(AlbumLink::toEdge)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
        if (edges.isEmpty()) return this
        return AlbumLinks.distinctByGroup(this, edges) { AlbumRef(provider, MediaId.storedRawId(provider, it.albumId)) }
    }

    /** [profileId]'s disk copy of album [id]'s detail, never the network; null when Yoin never cached it. */
    suspend fun getCachedAlbumFor(profileId: String, id: MediaId): Album? =
        runCatching { detailCacheStore?.readAlbum(profileId, id.toString())?.value() }.getOrNull()

    /**
     * A cover for [trackId] when its play history has none (a song noted or
     * rated without playing in Yoin): the album track_album_links ties it to,
     * from the disk cache; with [allowNetwork], read from the network when the
     * disk has no copy (which also caches it for the next disk read). Null when
     * no album is known.
     */
    suspend fun coverForTrack(trackId: MediaId, allowNetwork: Boolean = false): CoverRef? {
        val profileId = activeProfileId.value ?: return null
        val link = runCatching {
            database.trackAlbumLinkDao().get(profileId, trackId.provider, trackId.rawId)
        }.getOrNull() ?: return null
        val albumId = MediaId(trackId.provider, link.albumId)
        getCachedAlbumFor(profileId, albumId)?.coverArt?.let { return it }
        if (!allowNetwork) return null
        return runCatching { getAlbum(albumId) }.getOrNull()?.coverArt
    }

    suspend fun getTopAlbumMemoryCandidate(): AlbumMemoryCandidate? =
        getAlbumMemoryCandidates(limit = 1).firstOrNull()

    /**
     * The active profile's most recently touched song notes on the current
     * provider, newest first. Feeds the home widget grid's noted-track card.
     */
    suspend fun getRecentSongNotes(limit: Int = 8): List<SongNote> {
        val provider = activeSource.value?.id ?: return emptyList()
        val profileId = activeProfileId.value ?: return emptyList()
        return songNoteDao.getRecent(provider = provider, profileId = profileId, limit = limit)
    }

    /**
     * Total non-blank notes (song + album) for the active profile on the active
     * provider; null when unscoped (caller keeps its previous value).
     */
    suspend fun countNotes(): Int? {
        val provider = activeSource.value?.id ?: return null
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return null
        return songNoteDao.countNonBlankNotes(provider = provider, profileId = profileId)
    }

    /**
     * Re-emits whenever the active profile's memory signals change — a song
     * note, a track rating, or an album rating/review write on the current
     * provider. The home widget grid listens to this to keep its two
     * memory-flavoured cards live: those writes create no activity event, so
     * observing the tables directly is the only reliable trigger.
     */
    fun observeMemorySignalStamp(): Flow<Long> =
        combine(activeProfileId, activeSource) { profileId, source ->
            profileId to source?.id
        }
            .flatMapLatest { (profileId, provider) ->
                if (profileId.isNullOrBlank() || provider == null) {
                    flowOf(0L)
                } else {
                    combine(
                        songNoteDao.observeChangeStamp(provider, profileId),
                        database.localRatingDao().observeChangeStamp(provider, profileId),
                        albumRatingDao.observeChangeStamp(provider, profileId),
                    ) { notes, ratings, albums -> notes + ratings + albums }
                }
            }
            .distinctUntilChanged()

    // ── Memory copy cache (Gemini 感性文案) ─────────────────────────────

    /**
     * 读/生成 Memory 专辑卡片的 Gemini 短评。命中缓存直接返回；否则
     * 后台调用 Gemini 并落库。Key 为 (profileId, albumId, provider,
     * signal hash)；signal 变了会重算（如均分或覆盖数变化）。
     *
     * 返回 null 表示无 API key / 没开 BYOK / 没有活跃 profile ——
     * 调用方应默默降级，不弹错。
     */
    suspend fun getOrGenerateAlbumMemoryCopy(
        album: Album,
        averageRating: Float?,
        ratedSongCount: Int,
        totalSongCount: Int,
    ): String? {
        val profileId = activeProfileId.value ?: return null
        val signal = buildString {
            append(album.id.toString()).append('|')
            append(album.name).append('|')
            append(album.artist.orEmpty()).append('|')
            append(album.year ?: 0).append('|')
            append(averageRating ?: 0f).append('|')
            append(ratedSongCount).append('/').append(totalSongCount)
        }
        val hash = signal.hashCode().toString()

        val cached = memoryCopyCacheDao.get(
            profileId = profileId,
            provider = album.id.provider,
            entityType = MemoryCopyCache.ENTITY_ALBUM,
            entityId = album.id.rawId,
        )
        if (cached != null && cached.promptHash == hash) return cached.copy

        val ai = readyAi(geminiConfigDao.getConfig().first()) ?: return cached?.copy

        return runCatching {
            val generated = geminiService.generateAlbumMemoryCopy(
                ai = ai,
                albumName = album.name,
                artist = album.artist,
                year = album.year,
                averageRating = averageRating,
                ratedSongCount = ratedSongCount,
                totalSongCount = totalSongCount,
            )
            memoryCopyCacheDao.upsert(
                // 保住同行的拟题列：copy 和 title 各有各的 hash 失效节奏。
                (cached ?: MemoryCopyCache(
                    profileId = profileId,
                    provider = album.id.provider,
                    entityType = MemoryCopyCache.ENTITY_ALBUM,
                    entityId = album.id.rawId,
                    copy = "",
                    promptHash = "",
                )).copy(
                    copy = generated,
                    promptHash = hash,
                    generatedAt = clock(),
                ),
            )
            generated
        }.getOrElse { cached?.copy }
    }

    /**
     * Memory 卡的 AI 拟题。命中缓存（titlePromptHash 未变）直接返回；有
     * BYOK 且占用者文本在场时调用 Gemini 并落库。返回 null = 没有可用拟题
     * （无缓存且无 key / 无占用者文本）—— 调用方走 deterministic fallback。
     *
     * 这是 design.md「不上传 note/review 原文」的唯一豁免（拟题豁免，
     * 2026-07-26）：占用者原文进 prompt，仅此用途。
     */
    suspend fun getOrGenerateAlbumMemoryTitle(
        album: Album,
        writingKind: String?,
        writingText: String?,
    ): String? {
        val profileId = activeProfileId.value ?: return null
        val cached = memoryCopyCacheDao.get(
            profileId = profileId,
            provider = album.id.provider,
            entityType = MemoryCopyCache.ENTITY_ALBUM,
            entityId = album.id.rawId,
        )
        if (writingText.isNullOrBlank()) return cached?.title

        val signal = buildString {
            append(album.id.toString()).append('|')
            append(album.name).append('|')
            append(writingKind.orEmpty()).append('|')
            append(writingText)
        }
        val hash = signal.hashCode().toString()
        if (cached?.title != null && cached.titlePromptHash == hash) return cached.title

        val ai = readyAi(geminiConfigDao.getConfig().first()) ?: return cached?.title

        return runCatching {
            val generated = geminiService.generateAlbumMemoryTitle(
                ai = ai,
                albumName = album.name,
                artist = album.artist,
                year = album.year,
                writingKind = writingKind ?: "note",
                writingText = writingText,
            )
            memoryCopyCacheDao.upsert(
                (cached ?: MemoryCopyCache(
                    profileId = profileId,
                    provider = album.id.provider,
                    entityType = MemoryCopyCache.ENTITY_ALBUM,
                    entityId = album.id.rawId,
                    copy = "",
                    promptHash = "",
                    generatedAt = clock(),
                )).copy(
                    title = generated,
                    titlePromptHash = hash,
                ),
            )
            generated
        }.getOrElse { cached?.title }
    }

    /** 只读缓存拟题（首页 Jump Back In 用）—— 不触发生成，miss 返回 null。 */
    suspend fun getCachedAlbumMemoryTitle(albumId: MediaId, profileId: String? = null): String? {
        val profileId = profileId ?: activeProfileId.value ?: return null
        return memoryCopyCacheDao.get(
            profileId = profileId,
            provider = albumId.provider,
            entityType = MemoryCopyCache.ENTITY_ALBUM,
            entityId = albumId.rawId,
        )?.title
    }

    // ── Memory writings（Memories 卡 resolve 的一次性快照读取） ────────────

    // [profileId] null = the active profile; Memories passes another account's id to show its memories.

    suspend fun getAlbumRatingRow(albumId: MediaId, profileId: String? = null): AlbumRating? {
        val profileId = profileId ?: activeProfileId.value ?: return null
        return albumRatingDao.get(albumId.rawId, albumId.provider, profileId)
    }

    suspend fun getAlbumNotesOnce(albumId: MediaId, profileId: String? = null): List<AlbumNote> {
        val profileId = profileId ?: activeProfileId.value ?: return emptyList()
        return albumNoteDao.getForAlbum(albumId.rawId, albumId.provider, profileId)
    }

    suspend fun getSongNotesOnce(trackIds: List<MediaId>, profileId: String? = null): List<SongNote> {
        val profileId = profileId ?: activeProfileId.value ?: return emptyList()
        val provider = trackIds.firstOrNull()?.provider ?: return emptyList()
        val rawIds = trackIds.filter { id -> id.provider == provider }.map(MediaId::rawId)
        if (rawIds.isEmpty()) return emptyList()
        return songNoteDao.getForTracks(rawIds, provider, profileId)
    }

    // ── Devices ───────────────────────────────────────────────────────

    suspend fun listSpotifyDevices(): List<YoinDevice.SpotifyConnect> {
        val source = activeSource.value as? SpotifyMusicSource ?: return emptyList()
        val listed = source.listDevices()
        // A speaker Spotify plays on (Sonos, Cast) can be missing from /devices while
        // /me/player names it, often with no id; add it so the sheet shows where the music is.
        val playing = runCatching { source.playbackDevice() }.getOrNull()
            ?.takeIf { device -> listed.none { it.sameDevice(device) } }
        return (listed + listOfNotNull(playing?.copy(isActive = true)))
            .map { device ->
                // No id: Spotify won't take a transfer to it, but it is still where the music is.
                val id = device.id
                YoinDevice.SpotifyConnect(
                    id = id ?: YoinDevice.SpotifyConnect.noIdKey(device.name),
                    name = device.name,
                    isActive = device.isActive,
                    spotifyType = device.type,
                    statusText = if (device.isPrivateSession) "Private session" else null,
                    spotifyOnly = id == null || device.isRestricted,
                )
            }
            .sortedByDescending(YoinDevice.SpotifyConnect::isActive)
    }

    private fun SpotifyDevice.sameDevice(other: SpotifyDevice): Boolean =
        if (id != null && other.id != null) id == other.id else name.trim().equals(other.name.trim(), ignoreCase = true)

    suspend fun transferSpotifyPlayback(deviceId: String, play: Boolean = true) {
        val source = activeSource.value as? SpotifyMusicSource ?: return
        source.transferPlayback(deviceId = deviceId, play = play)
    }

    // ── Lyrics ─────────────────────────────────────────────────────────

    /** 整个歌词缓存按总大小封顶（自动行先走，再按最久没用淘汰用户选的行）。 */
    private val lyricsCacheBudget = LyricsCacheBudget(lyricsCacheDao)

    /**
     * 优先级：用户选的歌词（手写 / 搜索面板应用 / 接受的切换，见 [LyricsCachePolicy]）→
     * Subsonic 服务端歌词（`getLyricsBySongId.view`）→ [lyricsCacheDao] 里 30 天内的自动行 →
     * [LyricsProviderRegistry] 串行兜底（QQ → 网易云 → LRCLIB），把原始 LRC 落表。
     * Subsonic 没有用户选的行时只用服务端歌词，不走自动兜底。
     *
     * 自动兜底需要 [title] + [artist] 做搜索；任一为空就返回 null。[durationMs] 是这首的时长，
     * 用来在同名同艺人的几条录音里挑长度对得上的。按显示的名字没找到时，见 [fetchLyricUnderAlternateNames]。
     */
    suspend fun getLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
    ): Lyrics? = getLoadedLyrics(trackId, title, artist, durationMs)?.lyrics

    /**
     * [askAi]: when no names the service gives find anything, let the online AI name the song as released
     * ([resolveReleaseNamesWithAi]). Only for the song on screen: prefetches and background passes leave it off,
     * so a song without lyrics doesn't cost an AI call each time it's queued. [album] helps the AI tell the song.
     */
    suspend fun getLoadedLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
        album: String? = null,
        askAi: Boolean = false,
    ): LoadedLyrics? {
        val source = requireSource()
        val now = clock()
        val cached = lyricsCacheDao.get(trackId.provider, trackId.rawId)
        if (cached != null && LyricsCachePolicy.isUserChosen(cached)) {
            if (LyricsCachePolicy.needsRecencyRefresh(cached, now)) {
                lyricsCacheDao.markUsed(trackId.provider, trackId.rawId, usedAt = now)
            }
            return cached.toLoadedLyrics()
        }
        if (source.id == MediaId.PROVIDER_SUBSONIC) {
            return source.metadata().getLyrics(trackId)?.let { lyrics ->
                LoadedLyrics(
                    lyrics = lyrics,
                    providerName = MediaId.PROVIDER_SUBSONIC,
                    providerSongId = trackId.rawId,
                )
            }
        }
        if (cached != null && LyricsCachePolicy.isUsable(cached, now)) {
            return cached.toLoadedLyrics()
        }

        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        if (t.isEmpty() || a.isEmpty()) return null

        val hit = lyricsProviderRegistry.fetchLyric(t, a, durationMs)
            ?: fetchLyricUnderOtherNames(source, trackId, t, a, durationMs, album, askAi)
            ?: return null
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = false,
        )
        return LoadedLyrics(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    /**
     * The shown names found nothing: services name songs in the listener's language, and lyrics sources index
     * the names a song came out under. Searches again, each set of names once, stopping at the first hit:
     *
     * 1. The service's English names ([com.gpo.yoin.data.source.MusicMetadata.alternateNames]), when the shown
     *    names carry non-Latin letters: Apple Music's Japan storefront writes Kim Petras as キム・ペトラス. Only
     *    after the shown names: a Japanese song's English names are translations (晴る / ヨルシカ → Sunny /
     *    Yorushika) that sources don't have.
     * 2. The names in the languages the song is from
     *    ([com.gpo.yoin.data.source.MusicMetadata.nativeNames]): a Japanese Spotify app writes Hebe Tien as
     *    ヒビ・ティエン, and asked in Chinese, Spotify says 田馥甄.
     *
     * The next two only when there's a sign the names are localized (non-Latin letters shown, or the service
     * names the song differently in another language). Spotify calls 《摩天輪》 "Ferries wheel" in every language:
     *
     * 3. The names its ISRC was released under ([isrcReleaseNames], MusicBrainz): TWD950519106 is 摩天輪 / 田馥甄.
     * 4. With [askAi], the online AI's answer for the title and artist the song was released under. A lyrics
     *    source still has to find the answer, so a wrong guess finds nothing rather than other lyrics.
     */
    private suspend fun fetchLyricUnderOtherNames(
        source: MusicSource,
        trackId: MediaId,
        title: String,
        artist: String,
        durationMs: Long?,
        album: String?,
        askAi: Boolean,
    ): LyricsProviderRegistry.Hit? {
        if (trackId.provider != source.id) return null
        val shown = TrackNames(title, artist)
        val tried = mutableSetOf(shown)
        suspend fun tryNames(names: TrackNames): LyricsProviderRegistry.Hit? {
            if (names.title.isBlank() || names.artist.isBlank() || !tried.add(names)) return null
            return lyricsProviderRegistry.fetchLyric(names.title, names.artist, durationMs)
        }
        val metadata = source.metadata()
        val nonLatinShown = hasNonLatinLetter(title) || hasNonLatinLetter(artist)
        if (nonLatinShown) {
            orNullOnFailure { metadata.alternateNames(trackId) }?.let { names -> tryNames(names)?.let { return it } }
        }
        val native = orNullOnFailure { metadata.nativeNames(trackId) }.orEmpty().filter { it != shown }
        for (names in native) tryNames(names)?.let { return it }
        if (!nonLatinShown && native.isEmpty()) return null
        val isrc = orNullOnFailure { metadata.isrc(trackId) }
        val released = isrc?.let { code -> orNullOnFailure { isrcReleaseNames(code, durationMs) } }
        if (released != null) tryNames(released)?.let { return it }
        if (!askAi) return null
        val named = resolveReleaseNamesWithAi(trackId, shown, album, durationMs, native) ?: return null
        return tryNames(named)
    }

    /** Track → the names the AI said it was released under (null: it wasn't sure); asked once per track a run. */
    private val releaseNamesByTrack = object : LinkedHashMap<MediaId, TrackNames?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MediaId, TrackNames?>?): Boolean =
            size > RELEASE_NAMES_KEPT
    }

    /** See [fetchLyricUnderOtherNames] step 4. Null without a ready AI service, or when the call fails. */
    private suspend fun resolveReleaseNamesWithAi(
        trackId: MediaId,
        shown: TrackNames,
        album: String?,
        durationMs: Long?,
        otherNames: List<TrackNames>,
    ): TrackNames? {
        synchronized(releaseNamesByTrack) {
            if (trackId in releaseNamesByTrack) return releaseNamesByTrack[trackId]
        }
        val ai = readyAi(geminiConfigDao.getConfig().first()) ?: return null
        val answer = try {
            geminiService.resolveReleaseNames(
                ai = ai,
                title = shown.title,
                artist = shown.artist,
                album = album?.trim()?.takeIf(String::isNotEmpty),
                durationMs = durationMs,
                otherNames = otherNames.map { it.title to it.artist },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline, a bad key, a timeout: try again next time the song is on screen.
            return null
        }
        val names = answer?.let { (t, a) -> TrackNames(t, a) }
        synchronized(releaseNamesByTrack) { releaseNamesByTrack[trackId] = names }
        return names
    }

    private suspend fun <T> orNullOnFailure(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun hasNonLatinLetter(text: String): Boolean = text.codePoints().anyMatch { cp ->
        Character.isLetter(cp) && Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN
    }

    suspend fun searchAndApplyLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        durationMs: Long? = null,
        album: String? = null,
    ): Result<LyricsApplyResult> = runCatching {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        require(t.isNotEmpty() && a.isNotEmpty()) {
            "Need title and artist to search lyrics"
        }

        val hit = lyricsProviderRegistry.fetchLyric(t, a, durationMs)
            ?: fetchLyricUnderOtherNames(requireSource(), trackId, t, a, durationMs, album, askAi = true)
            ?: throw NoSuchElementException("No lyrics found")
        // 用户主动点了"搜索并应用"：结果算用户选的，不按天数过期。
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = true,
        )
        LyricsApplyResult(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    fun lyricsProviderNames(): List<String> = lyricsProviderRegistry.providerNames

    suspend fun searchLyricsProviderSections(
        query: String,
    ): Result<List<LyricsSearchProviderSection>> = runCatching {
        val q = query.trim()
        require(q.isNotEmpty()) { "Search query is empty" }

        lyricsProviderRegistry.searchByProvider(
            title = q,
            artist = "",
            limitPerProvider = 3,
        ).map { providerResult ->
            LyricsSearchProviderSection(
                providerName = providerResult.providerName,
                candidates = providerResult.matches.map { match ->
                    LyricsSearchCandidate(
                        providerName = providerResult.providerName,
                        songId = match.songId,
                        title = match.title,
                        artist = match.artist,
                    )
                },
                errorMessage = providerResult.errorMessage,
            )
        }
    }

    suspend fun applyLyricsSearchResult(
        trackId: MediaId,
        providerName: String,
        songId: String,
    ): Result<LyricsApplyResult> = runCatching {
        val hit = lyricsProviderRegistry.fetchSelectedLyric(providerName, songId)
            ?: throw NoSuchElementException("No lyrics found")
        // 从搜索面板应用的结果是用户选的：不过期，重新加载时压过自动歌词和 Subsonic 服务端歌词。
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = true,
        )
        LyricsApplyResult(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    suspend fun applyLyrics(
        trackId: MediaId,
        rawLrc: String,
    ): Result<LyricsApplyResult> = runCatching {
        val trimmed = rawLrc.trim()
        require(trimmed.isNotEmpty()) { "Lyrics are empty" }
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = LyricsCachePolicy.MANUAL_PROVIDER,
            lyricsProviderSongId = null,
            lrc = trimmed,
            userChosen = true,
        )
        LyricsApplyResult(
            lyrics = LrcParser.parse(trimmed),
            providerName = LyricsCachePolicy.MANUAL_PROVIDER,
            providerSongId = null,
        )
    }

    /** 写一行歌词缓存并记进大小预算。[userChosen] 的行不按天数过期，见 [LyricsCachePolicy]。 */
    private suspend fun writeLyricsCache(
        trackId: MediaId,
        lyricsProvider: String,
        lyricsProviderSongId: String?,
        lrc: String,
        userChosen: Boolean,
    ) {
        lyricsCacheDao.upsert(
            LyricsCachePolicy.entry(
                trackProvider = trackId.provider,
                trackRawId = trackId.rawId,
                lyricsProvider = lyricsProvider,
                lyricsProviderSongId = lyricsProviderSongId,
                lrc = lrc,
                cachedAt = clock(),
                userChosen = userChosen,
            ),
        )
        lyricsCacheBudget.onWrite(trackId.provider, trackId.rawId, LyricsCachePolicy.utf8Bytes(lrc))
    }

    private fun LyricsCache.toLoadedLyrics(): LoadedLyrics = LoadedLyrics(
        lyrics = LrcParser.parse(lrc),
        providerName = lyricsProvider,
        providerSongId = LyricsCachePolicy.providerSongId(this),
    )

    suspend fun translateLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        lines: List<String>,
        currentLyricsProviderName: String?,
        currentLyricsProviderSongId: String?,
    ): LyricsTranslationResult {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        val sourceLines = lines.map(String::trim).filter(String::isNotEmpty)
        if (sourceLines.isEmpty()) {
            return LyricsTranslationResult.Error("No lyrics to translate")
        }
        val config = geminiConfigDao.getConfig().first()
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        if (sourceLines.appearToAlreadyBeTargetLanguage(targetLanguage)) {
            return LyricsTranslationResult.AlreadyTargetLanguage(targetLanguage)
        }

        translateLyricsWithProvider(
            trackId = trackId,
            title = t,
            artist = a,
            sourceLines = sourceLines,
            targetLanguage = targetLanguage,
            currentLyricsProviderName = currentLyricsProviderName,
            currentLyricsProviderSongId = currentLyricsProviderSongId,
        )?.let { return it }

        val sourceHash = buildLyricsTranslationSourceHash(t, a, sourceLines)
        // Read once: the model whose cache is looked up is the one that translates and the one the
        // translation is saved under, even if the service is switched while this runs.
        val aiSettings = aiProviderStore.settingsFor(config)
        val translationModel = aiSettings.modelId
        val cached = lyricsTranslationCacheDao.get(
            trackProvider = trackId.provider,
            trackRawId = trackId.rawId,
            sourceHash = sourceHash,
            targetLanguage = targetLanguage,
            model = translationModel,
        )
        cached
            ?.toTranslations(expectedLineCount = sourceLines.size)
            ?.let { return LyricsTranslationResult.Success(it) }

        val ai = aiSettings.takeIf { it.isReady } ?: return LyricsTranslationResult.ApiKeyMissing
        return try {
            val translations = geminiService.translateLyricLines(
                ai = ai,
                title = t.ifEmpty { "Unknown song" },
                artist = a.ifEmpty { "Unknown artist" },
                lines = sourceLines,
                targetLanguage = targetLanguage,
            )
            val cleanedTranslations = translations.mapValues { (_, translation) ->
                GeminiService.cleanLineTranslation(translation)
            }
            lyricsTranslationCacheDao.upsert(
                LyricsTranslationCache(
                    trackProvider = trackId.provider,
                    trackRawId = trackId.rawId,
                    sourceHash = sourceHash,
                    targetLanguage = targetLanguage,
                    model = translationModel,
                    translationsJson = lyricTranslationCacheJson.encodeToString(
                        sourceLines.indices.map { index ->
                            cleanedTranslations[index].orEmpty()
                        },
                    ),
                    cachedAt = clock(),
                ),
            )
            LyricsTranslationResult.Success(cleanedTranslations)
        } catch (error: Exception) {
            LyricsTranslationResult.Error(error.message ?: "Failed to translate lyrics")
        }
    }

    suspend fun applyLyricsTranslationProviderSwitch(
        trackId: MediaId,
        offer: LyricsTranslationProviderSwitchOffer,
    ) {
        // 用户点了"切换"：这一套歌词是用户选的，不会在 30 天后被自动兜底换回去。
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = offer.providerName,
            lyricsProviderSongId = offer.providerSongId,
            lrc = offer.rawLrc,
            userChosen = true,
        )
    }

    /**
     * 歌词源自带的译文。当前歌词源（[currentLyricsProviderName]）自带能服务目标语言的译文
     * 时先用它，原文也换成它重新拉的那一份；这首歌它给不出，就按 registry 的优先级找
     * 下一个能给的源，**原文和译文整套**作为切换提议交给用户确认——两个源之间从不按行拼接。
     * 当前源不自带译文（LRCLIB、手写、Subsonic、不认识的名字）→ null，交给 Gemini。
     */
    private suspend fun translateLyricsWithProvider(
        trackId: MediaId,
        title: String,
        artist: String,
        sourceLines: List<String>,
        targetLanguage: String,
        currentLyricsProviderName: String?,
        currentLyricsProviderSongId: String?,
    ): LyricsTranslationResult? {
        val currentProvider = currentLyricsProviderName
            ?.takeIf { lyricsProviderRegistry.servesNativeTranslation(it, targetLanguage) }
            ?: return null
        val current = fetchProviderTranslation(
            providerName = currentProvider,
            providerSongId = currentLyricsProviderSongId,
            title = title,
            artist = artist,
            trackId = trackId,
            targetLanguage = targetLanguage,
            sourceLinesForFallbackCache = sourceLines,
            persistLyrics = true,
        )
        if (current != null) {
            return LyricsTranslationResult.Success(
                translations = current.translations,
                lyrics = current.lyrics,
                providerName = current.providerName,
                providerSongId = current.providerSongId,
            )
        }

        for (candidate in lyricsProviderRegistry.translationSwitchCandidates(currentProvider, targetLanguage)) {
            val offered = fetchProviderTranslation(
                providerName = candidate,
                providerSongId = null,
                title = title,
                artist = artist,
                trackId = trackId,
                targetLanguage = targetLanguage,
                sourceLinesForFallbackCache = sourceLines,
                persistLyrics = false,
            ) ?: continue
            return LyricsTranslationResult.ProviderSwitchAvailable(
                LyricsTranslationProviderSwitchOffer(
                    providerName = offered.providerName,
                    providerSongId = offered.providerSongId,
                    lyrics = offered.lyrics,
                    rawLrc = offered.rawLrc,
                    translations = offered.translations,
                ),
            )
        }
        return null
    }

    private suspend fun fetchProviderTranslation(
        providerName: String,
        providerSongId: String?,
        title: String,
        artist: String,
        trackId: MediaId,
        targetLanguage: String,
        sourceLinesForFallbackCache: List<String>,
        persistLyrics: Boolean,
    ): ProviderTranslation? {
        val hit = if (
            providerSongId != null &&
            lyricsProviderRegistry.canFetch(providerName, providerSongId)
        ) {
            lyricsProviderRegistry.fetchSelectedLyricWithTranslation(providerName, providerSongId)
        } else {
            lyricsProviderRegistry.searchAndFetchLyricWithTranslation(providerName, title, artist)
        } ?: return null
        val translatedLrc = hit.translatedLrc?.takeIf { it.isNotBlank() } ?: return null
        val lyrics = LrcParser.parse(hit.lrc)
        if (persistLyrics) {
            // 重新拉的是当前显示的那一家：用户选的行重拉后仍然算用户选的。
            val existing = lyricsCacheDao.get(trackId.provider, trackId.rawId)
            writeLyricsCache(
                trackId = trackId,
                lyricsProvider = hit.providerName,
                lyricsProviderSongId = hit.providerSongId,
                lrc = hit.lrc,
                userChosen = existing != null &&
                    existing.lyricsProvider == hit.providerName &&
                    LyricsCachePolicy.isUserChosen(existing),
            )
        }
        val providerSourceLines = lyrics.lineTexts().ifEmpty { sourceLinesForFallbackCache }
        val sourceHash = buildLyricsTranslationSourceHash(title, artist, providerSourceLines)
        val model = "provider:${hit.providerName}"
        lyricsTranslationCacheDao.get(
            trackProvider = trackId.provider,
            trackRawId = trackId.rawId,
            sourceHash = sourceHash,
            targetLanguage = targetLanguage,
            model = model,
        )?.toTranslations(expectedLineCount = providerSourceLines.size)?.let { translations ->
            return ProviderTranslation(
                providerName = hit.providerName,
                providerSongId = hit.providerSongId,
                lyrics = lyrics,
                rawLrc = hit.lrc,
                translations = translations,
            )
        }

        val translations = buildProviderTranslations(lyrics, translatedLrc)
        if (translations.isEmpty()) return null
        val translationsJson = lyricTranslationCacheJson.encodeToString(
            providerSourceLines.indices.map { index -> translations[index].orEmpty() },
        )
        lyricsTranslationCacheDao.upsert(
            LyricsTranslationCache(
                trackProvider = trackId.provider,
                trackRawId = trackId.rawId,
                sourceHash = sourceHash,
                targetLanguage = targetLanguage,
                model = model,
                translationsJson = translationsJson,
                cachedAt = clock(),
            ),
        )
        // 免费的自带译文跟着这首歌的歌词行计入大小预算、一起淘汰。
        lyricsCacheBudget.onWrite(trackId.provider, trackId.rawId, LyricsCachePolicy.utf8Bytes(translationsJson))
        return ProviderTranslation(
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
            lyrics = lyrics,
            rawLrc = hit.lrc,
            translations = translations,
        )
    }

    /**
     * Observe every About entry (canonical + ask) for the given song,
     * ordered canonical-first then ask by `updatedAt desc`. The same song
     * played from a different profile/provider will emit identical rows
     * because the key is derived from normalized `title + artist + album`.
     */
    fun observeAbout(
        title: String,
        artist: String,
        album: String,
    ): Flow<List<SongAboutEntry>> = songAboutEntryDao.observe(
        titleKey = SongAboutEntry.normalize(title),
        artistKey = SongAboutEntry.normalize(artist),
        albumKey = SongAboutEntry.normalize(album),
    ).map { rows ->
        // A blank answer is a row removed on the album page's scrapbook ([editAboutEntry]). Questions and
        // the listener's own entries keep the order they were first written in, so an edit or a
        // regenerate leaves the row where it was.
        val (canonical, rest) = rows
            .filterNot { it.kind != SongAboutEntry.KIND_CANONICAL && it.answerText.isBlank() }
            .partition { it.kind == SongAboutEntry.KIND_CANONICAL }
        canonical + rest.sortedWith(compareByDescending<SongAboutEntry> { it.createdAt }.thenByDescending { it.updatedAt })
    }

    /**
     * The listener's own edit of one About row from the album page's scrapbook: [answer] (and, on an
     * ask row, [title]) replace Gemini's text. A blank [answer] removes the row from every view; it
     * stays as a blank row rather than being deleted, because About deletes never sync and the
     * row would come back from Drive. Asking the same question again in Now Playing fills it in.
     */
    suspend fun editAboutEntry(ref: AlbumScrapbookAboutRef, title: String?, answer: String) {
        val row = songAboutEntryDao.get(ref.titleKey, ref.artistKey, ref.albumKey, ref.kind, ref.entryKey) ?: return
        val text = answer.trim()
        songAboutEntryDao.upsert(
            row.copy(
                titleText = when {
                    row.kind == SongAboutEntry.KIND_CANONICAL || text.isEmpty() -> row.titleText
                    // The listener's own entry always keeps a heading.
                    row.kind == SongAboutEntry.KIND_OWN -> title?.trim()?.takeIf(String::isNotEmpty) ?: row.titleText
                    else -> title?.trim()?.takeIf(String::isNotEmpty)
                },
                answerText = text,
                updatedAt = clock(),
            ),
        )
    }

    /**
     * The listener's own About entry for a song (the scrapbook's "Write", beside "Ask Gemini"): a
     * [heading] and their [text], filed under the song like Gemini's rows so Now Playing's About shows
     * it too. Writing the same heading again replaces the text. Blank input writes nothing.
     *
     * An entry's key is fixed when it is first written, while its heading can be renamed later
     * ([editAboutEntry]), so a heading is matched against the live entries' headings, not their keys:
     * a renamed entry is never overwritten by a new entry under its old heading.
     */
    suspend fun writeOwnAboutEntry(title: String, artist: String, album: String, heading: String, text: String) {
        val head = heading.trim()
        val body = text.trim()
        if (head.isEmpty() || body.isEmpty()) return
        val titleKey = SongAboutEntry.normalize(title)
        val artistKey = SongAboutEntry.normalize(artist)
        val albumKey = SongAboutEntry.normalize(album)
        val headKey = SongAboutEntry.normalize(head)
        val now = clock()
        val own = songAboutEntryDao.getOwn(titleKey, artistKey, albumKey)
        val live = own.filter { it.answerText.isNotBlank() }
        val existing = live.firstOrNull { SongAboutEntry.normalize(it.titleText.orEmpty()) == headKey }
        // A removed entry's key is free again; a live entry's key stays its own even after a rename.
        val entryKey = existing?.entryKey
            ?: generateSequence(1) { it + 1 }
                .map { n -> if (n == 1) headKey else "$headKey #$n" }
                .first { key -> live.none { it.entryKey == key } }
        songAboutEntryDao.upsert(
            SongAboutEntry(
                titleKey = titleKey,
                artistKey = artistKey,
                albumKey = albumKey,
                titleDisplay = title,
                artistDisplay = artist,
                albumDisplay = album,
                kind = SongAboutEntry.KIND_OWN,
                entryKey = entryKey,
                promptText = null,
                titleText = head,
                answerText = body,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
        )
    }

    /**
     * "Regenerate with Gemini" on one About row (owner 2026-10-29: what Gemini said can go out of
     * date). A question is asked again in its own words; a canonical field is fetched again with the
     * rest of the song's About, and only that field is written. The row keeps its place (createdAt);
     * the listener's own entries are never regenerated.
     */
    suspend fun regenerateAboutEntry(ref: AlbumScrapbookAboutRef): AboutRegenerateResult {
        val row = songAboutEntryDao.get(ref.titleKey, ref.artistKey, ref.albumKey, ref.kind, ref.entryKey)
            ?: return AboutRegenerateResult.NothingNew
        if (row.kind == SongAboutEntry.KIND_OWN) return AboutRegenerateResult.NothingNew
        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config) ?: return AboutRegenerateResult.ApiKeyMissing
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        return runCatching {
            val (title, answer) = if (row.kind == SongAboutEntry.KIND_ASK) {
                val reply = geminiService.askAboutSong(
                    ai = ai,
                    title = row.titleDisplay,
                    artist = row.artistDisplay,
                    album = row.albumDisplay,
                    question = row.promptText?.takeIf(String::isNotBlank) ?: row.entryKey,
                    targetLanguage = targetLanguage,
                )
                reply.title to reply.answer
            } else {
                val values = geminiService.generateCanonicalAbout(
                    ai = ai,
                    title = row.titleDisplay,
                    artist = row.artistDisplay,
                    album = row.albumDisplay,
                    targetLanguage = targetLanguage,
                )
                row.titleText to values.firstOrNull { it.entryKey == row.entryKey }?.answer.orEmpty()
            }
            if (answer.isBlank()) return@runCatching AboutRegenerateResult.NothingNew
            songAboutEntryDao.upsert(row.copy(titleText = title, answerText = answer.trim(), updatedAt = clock()))
            AboutRegenerateResult.Success(beforeTitle = row.titleText, beforeAnswer = row.answerText)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            AboutRegenerateResult.Error(error.message ?: "Failed to ask Gemini")
        }
    }

    /**
     * Ensure the 6 canonical About rows exist for this song. No-op when
     * canonical rows are already cached unless [retry] is true, in which
     * case the call re-fetches and overwrites.
     *
     * Called lazily on first About open (compact or fullscreen), not per
     * track change.
     */
    suspend fun ensureCanonicalAbout(
        title: String,
        artist: String,
        album: String,
        retry: Boolean = false,
    ): AboutLoadResult {
        val titleKey = SongAboutEntry.normalize(title)
        val artistKey = SongAboutEntry.normalize(artist)
        val albumKey = SongAboutEntry.normalize(album)

        val existing = if (!retry) {
            songAboutEntryDao.getCanonical(titleKey, artistKey, albumKey)
        } else {
            emptyList()
        }
        if (!retry) {
            val existingKeys = existing.mapTo(mutableSetOf()) { it.entryKey }
            if (existingKeys.containsAll(SongAboutEntry.CANONICAL_ORDER)) {
                return AboutLoadResult.Success
            }
        }

        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config)
        if (ai == null) {
            return if (existing.isNotEmpty()) {
                AboutLoadResult.Success
            } else {
                AboutLoadResult.ApiKeyMissing
            }
        }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)

        return runCatching {
            val values = geminiService.generateCanonicalAbout(
                ai = ai,
                title = title,
                artist = artist,
                album = album,
                targetLanguage = targetLanguage,
            )
            val valuesByKey = values.associate { it.entryKey to it.answer }
            val now = clock()
            val rows = SongAboutEntry.CANONICAL_ORDER.map { entryKey ->
                SongAboutEntry(
                    titleKey = titleKey,
                    artistKey = artistKey,
                    albumKey = albumKey,
                    titleDisplay = title,
                    artistDisplay = artist,
                    albumDisplay = album,
                    kind = SongAboutEntry.KIND_CANONICAL,
                    entryKey = entryKey,
                    promptText = null,
                    titleText = null,
                    answerText = valuesByKey[entryKey].orEmpty(),
                    createdAt = now,
                    updatedAt = now,
                )
            }
            songAboutEntryDao.upsertAll(rows)
            AboutLoadResult.Success
        }.getOrElse { error ->
            AboutLoadResult.Error(error.message ?: "Failed to load song about info")
        }
    }

    /**
     * Generate a short non-persisted heading for the in-flight Ask Gemini
     * state. The eventual answer path still owns the persisted title.
     */
    suspend fun generateAskTitle(
        title: String,
        artist: String,
        album: String,
        question: String,
    ): AskTitleResult {
        val trimmedQuestion = question.trim()
        if (trimmedQuestion.isEmpty()) {
            return AskTitleResult.Error("Question is empty")
        }

        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config) ?: return AskTitleResult.ApiKeyMissing
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)

        return runCatching {
            val heading = geminiService.generateAskTitle(
                ai = ai,
                title = title,
                artist = artist,
                album = album,
                question = trimmedQuestion,
                targetLanguage = targetLanguage,
            )
            AskTitleResult.Success(heading)
        }.getOrElse { error ->
            AskTitleResult.Error(error.message ?: "Failed to load Gemini title")
        }
    }

    /**
     * Ask Gemini a free-form question about the song. On success, upsert
     * an `ask` row keyed by the normalized question. Re-asking the same
     * normalized question updates the answer and `updatedAt` while
     * preserving the original `createdAt`.
     */
    suspend fun askAboutSong(
        title: String,
        artist: String,
        album: String,
        question: String,
    ): AskAboutResult {
        val trimmedQuestion = question.trim()
        if (trimmedQuestion.isEmpty()) {
            return AskAboutResult.Error("Question is empty")
        }

        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config) ?: return AskAboutResult.ApiKeyMissing
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)

        val titleKey = SongAboutEntry.normalize(title)
        val artistKey = SongAboutEntry.normalize(artist)
        val albumKey = SongAboutEntry.normalize(album)
        val questionKey = SongAboutEntry.normalize(trimmedQuestion)

        return runCatching {
            val reply = geminiService.askAboutSong(
                ai = ai,
                title = title,
                artist = artist,
                album = album,
                question = trimmedQuestion,
                targetLanguage = targetLanguage,
            )
            val now = clock()
            val existing = songAboutEntryDao.getAsk(titleKey, artistKey, albumKey, questionKey)
            val row = SongAboutEntry(
                titleKey = titleKey,
                artistKey = artistKey,
                albumKey = albumKey,
                titleDisplay = title,
                artistDisplay = artist,
                albumDisplay = album,
                kind = SongAboutEntry.KIND_ASK,
                entryKey = questionKey,
                promptText = trimmedQuestion,
                titleText = reply.title,
                answerText = reply.answer,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
            songAboutEntryDao.upsert(row)
            AskAboutResult.Success(reply.answer)
        }.getOrElse { error ->
            AskAboutResult.Error(error.message ?: "Failed to ask Gemini")
        }
    }

    // ── Album About (credits line + editorial card) ─────────────────────

    private val albumAboutDao get() = database.albumAboutEntryDao()

    /** The AI service chosen in Settings (whose name copy shows); Gemini without a store (tests, previews). */
    fun activeAiProvider(): AiProvider = aiProviderStore?.prefs?.value?.provider ?: AiProvider.Gemini

    /** Whether the chosen AI service has its key: without one the album page never shows a writing card. */
    suspend fun isAiReady(): Boolean = readyAi(geminiConfigDao.getConfig().first()) != null

    /** Every About row of one album (canonical first, then questions newest first), live. */
    fun observeAlbumAbout(albumId: MediaId): Flow<List<AlbumAboutEntry>> =
        albumAboutDao.observe(albumId.provider, albumId.rawId)

    /**
     * Ensure the album's credits and paragraph exist: one searched AI call when they don't (or when
     * [retry]), cached per album identity until regenerated or the AI language changes, like the song
     * About. An answer with nothing in it is still written, so the page doesn't ask again on every visit.
     */
    suspend fun ensureAlbumAbout(album: Album, retry: Boolean = false): AboutLoadResult {
        val existing = albumAboutDao.getCanonical(album.id.provider, album.id.rawId)
        if (!retry && existing.isNotEmpty()) return AboutLoadResult.Success
        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config) ?: return if (existing.isNotEmpty()) AboutLoadResult.Success else AboutLoadResult.ApiKeyMissing
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        return try {
            val run = geminiService.runAlbumAbout(ai, album.toAboutGrounding(), targetLanguage)
            writeAlbumAbout(album, run.credits, run.blurb)
            AboutLoadResult.Success
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AboutLoadResult.Error(error.message ?: "Failed to load album about info")
        }
    }

    /** "Regenerate" from the album's About sheet: asked again; an empty answer keeps what was there. */
    suspend fun regenerateAlbumAbout(album: Album): AlbumAboutRegenerateResult {
        val before = albumAboutDao.getCanonical(album.id.provider, album.id.rawId)
        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config) ?: return AlbumAboutRegenerateResult.ApiKeyMissing
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        return try {
            val run = geminiService.runAlbumAbout(ai, album.toAboutGrounding(), targetLanguage)
            if (run.blurb == null && run.credits.isEmpty) return AlbumAboutRegenerateResult.NothingNew
            writeAlbumAbout(album, run.credits, run.blurb, createdAt = before.minOfOrNull { it.createdAt })
            AlbumAboutRegenerateResult.Success(before)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AlbumAboutRegenerateResult.Error(error.message ?: "Failed to ask Gemini")
        }
    }

    /** Undo of [regenerateAlbumAbout]: the rows as they were, written back now (so they sync as the newest). */
    suspend fun restoreAlbumAbout(rows: List<AlbumAboutEntry>) {
        if (rows.isEmpty()) return
        val now = clock()
        albumAboutDao.upsertAll(rows.map { it.copy(updatedAt = now) })
    }

    private suspend fun writeAlbumAbout(album: Album, credits: AlbumAiCredits, blurb: String?, createdAt: Long? = null) {
        val now = clock()
        fun row(entryKey: String, answer: String) = AlbumAboutEntry(
            provider = album.id.provider,
            albumId = album.id.rawId,
            albumDisplay = album.name,
            artistDisplay = album.artist.orEmpty(),
            kind = AlbumAboutEntry.KIND_CANONICAL,
            entryKey = entryKey,
            promptText = null,
            titleText = null,
            answerText = answer,
            createdAt = createdAt ?: now,
            updatedAt = now,
        )
        albumAboutDao.upsertAll(
            listOf(
                row(AlbumAboutEntry.CANON_CREDITS, credits.encode()),
                row(AlbumAboutEntry.CANON_BLURB, blurb.orEmpty()),
            ),
        )
    }

    /**
     * Ask Gemini about the album (the About sheet's "Ask Gemini"): the answer is kept as an ask row keyed
     * by the normalized question; asking again refreshes it and keeps its place.
     */
    suspend fun askAboutAlbum(album: Album, question: String): AskAboutResult {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return AskAboutResult.Error("Question is empty")
        val config = geminiConfigDao.getConfig().first()
        val ai = readyAi(config) ?: return AskAboutResult.ApiKeyMissing
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        val key = YoinAlbumAbout.questionKey(trimmed)
        return try {
            val reply = geminiService.askAboutAlbum(ai, album.toAboutGrounding(), trimmed, targetLanguage)
            val now = clock()
            val existing = albumAboutDao.get(album.id.provider, album.id.rawId, AlbumAboutEntry.KIND_ASK, key)
            albumAboutDao.upsert(
                AlbumAboutEntry(
                    provider = album.id.provider,
                    albumId = album.id.rawId,
                    albumDisplay = album.name,
                    artistDisplay = album.artist.orEmpty(),
                    kind = AlbumAboutEntry.KIND_ASK,
                    entryKey = key,
                    promptText = trimmed,
                    titleText = reply.title,
                    answerText = reply.answer,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                ),
            )
            AskAboutResult.Success(reply.answer)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AskAboutResult.Error(error.message ?: "Failed to ask Gemini")
        }
    }

    // ── Play history / activity ────────────────────────────────────────

    /**
     * Files a play in the history and Activities. [playedAtMs] dates a play heard elsewhere (Yoin on the watch
     * streaming on its own, docs/wear.md); such a play is filed once even when delivered twice (same song, same
     * moment). Null = now.
     */
    suspend fun recordPlay(
        track: Track,
        durationMs: Long,
        completedPercent: Float,
        activityContext: ActivityContext = ActivityContext.None,
        playedAtMs: Long? = null,
    ) {
        val profileId = activeProfileId.value ?: return
        val playedAt = playedAtMs ?: System.currentTimeMillis()
        if (playedAtMs != null &&
            database.playHistoryDao().countAt(track.id.rawId, track.id.provider, profileId, playedAtMs) > 0
        ) {
            return
        }
        database.playHistoryDao().insert(
            PlayHistory(
                songId = track.id.rawId,
                profileId = profileId,
                provider = track.id.provider,
                title = track.title.orEmpty(),
                artist = track.artist.orEmpty(),
                album = track.album.orEmpty(),
                albumId = track.albumId?.rawId.orEmpty(),
                // Store URL for Spotify (CoverRef.Url) or raw id for Subsonic
                // (CoverRef.SourceRelative). Readers use CoverRef.fromStorageKey
                // to reconstitute, so both providers round-trip correctly.
                coverArtId = CoverRef.toStorageKey(track.coverArt),
                playedAt = playedAt,
                durationMs = durationMs,
                completedPercent = completedPercent,
            ),
        )
        database.activityEventDao().insert(
            buildPlaybackActivity(track, activityContext, profileId).copy(timestamp = playedAt),
        )
        track.albumId?.rawId?.takeIf { it.isNotBlank() }?.let { albumId ->
            database.trackAlbumLinkDao().upsert(
                TrackAlbumLink(profileId, track.id.provider, track.id.rawId, albumId, TrackAlbumLink.SOURCE_PLAY, clock()),
            )
        }
    }

    fun getRecentHistory(limit: Int = 50): Flow<List<PlayHistory>> =
        combine(activeSource, activeProfileId) { source, profileId ->
            source?.id to profileId
        }.flatMapLatest { (provider, profileId) ->
            if (provider == null || profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(emptyList())
            }
            database.playHistoryDao().getRecentHistory(profileId, provider, limit)
        }

    /**
     * Newest play row for the active scope; Home uses it to drop a Rediscover
     * card once its album plays. Deliberately NOT folded into
     * [observeMemorySignalStamp], which would rebuild every Memory candidate on
     * each track change.
     */
    fun observeMostRecentPlay(): Flow<PlayHistory?> =
        combine(activeSource, activeProfileId) { source, profileId ->
            source?.id to profileId
        }.flatMapLatest { (provider, profileId) ->
            if (provider == null || profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(null)
            }
            database.playHistoryDao().observeMostRecent(profileId, provider)
        }
            .distinctUntilChangedBy { play -> play?.id }

    fun getRecentActivities(limit: Int = 20): Flow<List<ActivityEvent>> =
        combine(activeSource, activeProfileId) { source, profileId ->
            source?.id to profileId
        }.flatMapLatest { (provider, profileId) ->
            if (provider == null || profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(emptyList())
            }
            database.activityEventDao().getRecentEvents(profileId, provider, limit * 8)
        }
            .map { events -> collapseToLatestUnique(events).take(limit) }

    /**
     * Spotify-only Activities source: the user's real recently-played history
     * (newest first), mapped into the same [ActivityEvent] shape the home feed
     * already consumes. Each play contributes an album, primary-artist and song
     * entry (deduped) so Activities can open the album, artist *and* song pages
     * — context the local visit/play recorder can't capture for Spotify.
     *
     * Throws on transport/auth failure (including 403 when the
     * `user-read-recently-played` scope is missing) so callers can fall back to
     * [getRecentActivities]. Returns empty — not an error — when the user simply
     * has no recent plays.
     */
    suspend fun getSpotifyRecentActivities(limit: Int = 20): List<ActivityEvent> {
        val source = activeSource.value as? SpotifyMusicSource ?: return emptyList()
        val profileId = spotifyProfileId(source)
        // Pull the full page (50, the endpoint max); one play fans out to
        // album/artist/song so the deduped feed still has plenty after take().
        val history = source.getRecentlyPlayed(limit = 50)
        val feed = mapSpotifyRecentlyPlayedToActivities(history, profileId).take(limit)
        // recently-played names artists without images: the portraits the
        // device has go in before the feed goes up (owner Q16).
        return spotifyActivityArtwork.withPortraits(profileId, feed)
    }

    /**
     * Ask Spotify for the portraits of the Activities artists [artistIds]
     * (raw ids, the ones Home shows) that the device has none for — one
     * GET /artists/{id} at a time, each after [awaitTurn], stopping at a
     * closed rate-limit gate or the first 429 (see
     * [SpotifyActivityArtistArtwork]). Each portrait goes to [onPortrait] as
     * it lands. Returns why the pass ended. Nothing to do off Spotify.
     */
    suspend fun fillSpotifyActivityArtistPortraits(
        artistIds: List<String>,
        awaitTurn: suspend () -> Unit,
        onPortrait: (artistId: String, url: String) -> Unit
    ): SpotifyPortraitPassEnd {
        val source = activeSource.value as? SpotifyMusicSource ?: return SpotifyPortraitPassEnd.Done
        return spotifyActivityArtwork.fetchMissing(
            profileId = spotifyProfileId(source),
            artistIds = artistIds,
            fetch = source::getArtistPortrait,
            awaitTurn = awaitTurn,
            onPortrait = onPortrait
        )
    }

    private fun mapSpotifyRecentlyPlayedToActivities(
        history: List<SpotifyPlayHistoryObject>,
        profileId: String,
    ): List<ActivityEvent> {
        // First (newest) occurrence of each entity wins, and LinkedHashMap
        // preserves insertion order — which, because `history` is already
        // Spotify's newest-first order and each play offers album → artist →
        // song, IS the desired feed order. Deliberately NOT re-sorted by parsed
        // timestamp: a null/unparseable played_at (stamped `clock()` by the
        // fallback) would otherwise jump ahead of genuinely newer plays.
        val byEntity = LinkedHashMap<String, ActivityEvent>()
        fun offer(event: ActivityEvent) {
            byEntity.getOrPut("${event.entityType}:${event.entityId}") { event }
        }
        history.forEach { play ->
            val track = play.track ?: return@forEach
            val playedAt = parseSpotifyPlayedAt(play.playedAt)
            val album = track.album
            val artist = track.artists.firstOrNull()
            if (album != null) {
                offer(
                    ActivityEvent(
                        entityType = ActivityEntityType.ALBUM.name,
                        actionType = ActivityActionType.PLAYED.name,
                        entityId = album.id,
                        profileId = profileId,
                        provider = MediaId.PROVIDER_SPOTIFY,
                        title = album.name,
                        subtitle = album.artists.firstOrNull()?.name ?: artist?.name.orEmpty(),
                        coverArtId = album.images.firstOrNull()?.url,
                        albumId = album.id,
                        artistId = album.artists.firstOrNull()?.id,
                        timestamp = playedAt,
                    ),
                )
            }
            if (artist != null) {
                offer(
                    ActivityEvent(
                        entityType = ActivityEntityType.ARTIST.name,
                        actionType = ActivityActionType.PLAYED.name,
                        entityId = artist.id,
                        profileId = profileId,
                        provider = MediaId.PROVIDER_SPOTIFY,
                        title = artist.name,
                        subtitle = "Artist",
                        // No portrait in recently-played: this play's album
                        // cover stands in, as on the artist page (Q16).
                        coverArtId = album?.images?.firstOrNull()?.url,
                        artistId = artist.id,
                        timestamp = playedAt,
                    ),
                )
            }
            val trackId = track.id
            if (trackId != null) {
                offer(
                    ActivityEvent(
                        entityType = ActivityEntityType.SONG.name,
                        actionType = ActivityActionType.PLAYED.name,
                        entityId = trackId,
                        profileId = profileId,
                        provider = MediaId.PROVIDER_SPOTIFY,
                        title = track.name,
                        subtitle = artist?.name.orEmpty(),
                        coverArtId = album?.images?.firstOrNull()?.url,
                        songId = trackId,
                        albumId = album?.id,
                        artistId = artist?.id,
                        timestamp = playedAt,
                    ),
                )
            }
        }
        return byEntity.values.toList()
    }

    private fun parseSpotifyPlayedAt(raw: String?): Long =
        raw?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: clock()

    /** [epochMs] in Spotify's `added_at` form ("2026-10-10T03:12:45Z"), which sorts as text. */
    private fun spotifyAddedAt(epochMs: Long): String = Instant.ofEpochSecond(epochMs.floorDiv(1_000L)).toString()

    suspend fun getRecentMemoryActivities(limit: Int = 48): List<ActivityEvent> {
        val provider = activeSource.value?.id ?: return emptyList()
        val profileId = activeProfileId.value ?: return emptyList()
        return database.activityEventDao()
            .getRecentEvents(profileId, provider, limit * 10)
            .first()
            .filter { it.actionType == ActivityActionType.PLAYED.name }
            .filter { it.entityType == ActivityEntityType.ALBUM.name }
            .let(::collapseToLatestUnique)
            .asSequence()
            .take(limit)
            .toList()
    }

    suspend fun getMostRecentPlay(trackId: MediaId): PlayHistory? =
        activeProfileId.value?.let { profileId ->
            database.playHistoryDao().getMostRecentPlay(trackId.rawId, trackId.provider, profileId)
        }

    /** Most-recent play across all of an album's tracks, as one grouped query. */
    suspend fun getAlbumLastPlayed(albumId: MediaId): Long? =
        activeProfileId.value?.let { profileId ->
            database.playHistoryDao().getAlbumLastPlayed(albumId.rawId, albumId.provider, profileId)
        }

    /**
     * This profile's own listening for an artist (local play history, so it
     * works for every provider): total plays and the most-played songs.
     * Plays match by the artist's release ids or their exact name.
     */
    suspend fun getArtistListening(
        artistId: MediaId,
        artistName: String,
        albumIds: List<MediaId>,
        topLimit: Int = 5,
    ): ArtistListening? {
        val profileId = activeProfileId.value ?: return null
        val dao = database.playHistoryDao()
        val rawAlbumIds = albumIds.filter { it.provider == artistId.provider }.map { it.rawId }
        val stats = dao.getArtistPlayStats(profileId, artistId.provider, rawAlbumIds, artistName)
        val top = if (stats.playCount > 0) {
            dao.getArtistTopSongs(profileId, artistId.provider, rawAlbumIds, artistName, topLimit)
        } else {
            emptyList()
        }
        return ArtistListening(stats.playCount, top)
    }

    /**
     * What this profile has done with each of [albumIds] in Yoin: plays of its songs and whether one of
     * them is rated. The artist page keeps, of an explicit release and its clean twin, the one the user
     * rated, else played more ([com.gpo.yoin.shared.release.ExplicitTwins]). Albums with neither are left
     * out; empty without an active profile.
     */
    suspend fun getAlbumEngagement(albumIds: List<MediaId>): Map<MediaId, AlbumEngagement> {
        val profileId = activeProfileId.value ?: return emptyMap()
        val out = mutableMapOf<MediaId, AlbumEngagement>()
        albumIds.distinct().groupBy { it.provider }.forEach { (provider, ids) ->
            // SQLite caps a statement's variables; the rated query binds the list twice.
            ids.map { it.rawId }.chunked(ENGAGEMENT_CHUNK).forEach { raw ->
                val plays = database.playHistoryDao().getAlbumPlayCounts(profileId, provider, raw)
                val rated = database.localRatingDao().getRatedAlbumIds(provider, profileId, raw).toSet()
                plays.forEach { row ->
                    out[MediaId(provider, row.albumId)] = AlbumEngagement(row.playCount, row.albumId in rated)
                }
                (rated - plays.map { it.albumId }.toSet()).forEach { id ->
                    out[MediaId(provider, id)] = AlbumEngagement(plays = 0, rated = true)
                }
            }
        }
        return out
    }

    suspend fun recordAlbumVisit(album: Album) {
        val profileId = activeProfileId.value ?: return
        // Fire-and-forget telemetry — a failed insert (disk full, locked DB) must
        // never bubble into the caller's load try/catch and mask a loaded page.
        runCatching {
        database.activityEventDao().insert(
            ActivityEvent(
                entityType = ActivityEntityType.ALBUM.name,
                actionType = ActivityActionType.VISITED.name,
                entityId = album.id.rawId,
                profileId = profileId,
                provider = album.id.provider,
                title = album.name,
                subtitle = album.artist.orEmpty(),
                // Storage key encodes both provider flavours — URL for Spotify,
                // raw id for Subsonic. Fallback to the album's raw id only when
                // a SourceRelative artwork ref was missing (legacy Subsonic
                // path where cover id == album id).
                coverArtId = CoverRef.toStorageKey(album.coverArt)
                    ?: album.id.rawId.takeIf { album.id.provider == MediaId.PROVIDER_SUBSONIC },
                albumId = album.id.rawId,
                artistId = album.artistId?.rawId,
            ),
        )
        }
    }

    suspend fun recordArtistVisit(artist: ArtistDetail) {
        val profileId = activeProfileId.value ?: return
        runCatching {
        database.activityEventDao().insert(
            ActivityEvent(
                entityType = ActivityEntityType.ARTIST.name,
                actionType = ActivityActionType.VISITED.name,
                entityId = artist.id.rawId,
                profileId = profileId,
                provider = artist.id.provider,
                title = artist.name,
                subtitle = "Artist",
                coverArtId = CoverRef.toStorageKey(artist.coverArt),
                artistId = artist.id.rawId,
            ),
        )
        }
    }

    // ── URLs (provider-agnostic) ───────────────────────────────────────

    /** The active source's short-lived read cache forgotten: an explicit user refresh ([MusicSource.invalidateReadCache]). */
    fun invalidateReadCache() {
        activeSource.value?.invalidateReadCache()
    }

    fun resolveCoverUrl(ref: CoverRef?, size: Int? = null): String? =
        ref?.let { activeSource.value?.resolveCoverUrl(it, size) }

    /** Convenience for legacy Subsonic cover-art-id callers that haven't
     *  migrated to [CoverRef] yet — wraps as [CoverRef.SourceRelative]. */
    fun resolveSubsonicCoverUrl(coverArtId: String?, size: Int? = null): String? =
        coverArtId?.let { resolveCoverUrl(CoverRef.SourceRelative(it), size) }

    // ── Server test ────────────────────────────────────────────────────

    suspend fun testConnection(): Boolean =
        requireSource().library().ping()

    // ── Internal helpers ───────────────────────────────────────────────

    private fun buildPlaybackActivity(
        track: Track,
        activityContext: ActivityContext,
        profileId: String,
    ): ActivityEvent {
        val trackProvider = track.id.provider
        return when (activityContext) {
            is ActivityContext.Album -> ActivityEvent(
                entityType = ActivityEntityType.ALBUM.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = activityContext.albumId,
                profileId = profileId,
                provider = trackProvider,
                title = activityContext.albumName,
                subtitle = activityContext.artistName.orEmpty()
                    .ifBlank { track.artist.orEmpty() },
                coverArtId = activityContext.coverArtId
                    ?: CoverRef.toStorageKey(track.coverArt)
                    ?: fallbackCoverKeyForSubsonic(trackProvider, track.albumId?.rawId),
                songId = track.id.rawId,
                albumId = activityContext.albumId,
                artistId = activityContext.artistId ?: track.artistId?.rawId,
            )

            is ActivityContext.Artist -> ActivityEvent(
                entityType = ActivityEntityType.ARTIST.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = activityContext.artistId,
                profileId = profileId,
                provider = trackProvider,
                title = activityContext.artistName,
                subtitle = "Artist",
                coverArtId = activityContext.coverArtId
                    ?: CoverRef.toStorageKey(track.coverArt),
                songId = track.id.rawId,
                albumId = track.albumId?.rawId,
                artistId = activityContext.artistId,
            )

            is ActivityContext.Playlist -> ActivityEvent(
                entityType = ActivityEntityType.PLAYLIST.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = activityContext.playlistId,
                profileId = profileId,
                provider = trackProvider,
                title = activityContext.playlistName,
                subtitle = activityContext.owner.orEmpty().ifBlank { "Playlist" },
                coverArtId = activityContext.coverArtId
                    ?: CoverRef.toStorageKey(track.coverArt)
                    ?: fallbackCoverKeyForSubsonic(trackProvider, track.albumId?.rawId),
                songId = track.id.rawId,
                albumId = track.albumId?.rawId,
                artistId = track.artistId?.rawId,
            )

            is ActivityContext.LikedSongs,
            ActivityContext.None -> ActivityEvent(
                entityType = ActivityEntityType.SONG.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = track.id.rawId,
                profileId = profileId,
                provider = trackProvider,
                title = track.title.orEmpty(),
                subtitle = track.artist.orEmpty(),
                coverArtId = CoverRef.toStorageKey(track.coverArt)
                    ?: fallbackCoverKeyForSubsonic(trackProvider, track.albumId?.rawId),
                songId = track.id.rawId,
                albumId = track.albumId?.rawId,
                artistId = track.artistId?.rawId,
            )
        }
    }

    /**
     * Last-resort fallback for activity rows whose track ships without any
     * cover-art ref. On Subsonic the album id is usable as a cover-art id
     * (they're the same namespace on most servers), but on Spotify the
     * album id is a bare Spotify id with no URL shape — using it would
     * poison the storage key, so we return null instead and let the UI
     * render a placeholder.
     */
    private fun fallbackCoverKeyForSubsonic(provider: String, albumRawId: String?): String? =
        albumRawId?.takeIf { provider == MediaId.PROVIDER_SUBSONIC }

private fun collapseToLatestUnique(events: List<ActivityEvent>): List<ActivityEvent> {
        val seenKeys = mutableSetOf<String>()
        val collapsed = mutableListOf<ActivityEvent>()
        events.forEach { event ->
            val stableKey = "${event.actionType}:${event.entityType}:${event.entityId}:${event.provider}"
            if (seenKeys.add(stableKey)) {
                collapsed += event
            }
        }
        return collapsed
    }
}

private val lyricTranslationCacheJson = Json

/** A track rating's row key ([com.gpo.yoin.data.local.LocalRating]'s primary key). */
private data class RatingKey(val profileId: String, val provider: String, val songId: String) {
    constructor(rating: LocalRating) : this(rating.profileId, rating.provider, rating.songId)
}

private data class ProviderTranslation(
    val providerName: String,
    val providerSongId: String,
    val lyrics: Lyrics,
    val rawLrc: String,
    val translations: Map<Int, String>,
)

private fun LyricsTranslationCache.toTranslations(expectedLineCount: Int): Map<Int, String>? =
    runCatching {
        lyricTranslationCacheJson.decodeFromString<List<String>>(translationsJson)
    }.getOrNull()
        ?.takeIf { it.size == expectedLineCount }
        ?.mapIndexedNotNull { index, translation ->
            GeminiService.cleanLineTranslation(translation)
                .takeIf(String::isNotBlank)
                ?.let { index to it }
        }
        ?.toMap()

/**
 * 把歌词源的译文 LRC 对到原文行号上，按时间戳对齐。同一时间戳下常有多行并排
 * （华为、QQ 的文件开头：标题、"词："、"曲："，有时还有第一句歌词）：
 * - 两边行数相等 → 组内按位置一一配对；
 * - 行数不等 → 沿用旧口径，整组都用该时间戳下最后一句译文。
 * 译文是 [LyricPayload.UNTRANSLATED_LINE] 占位的行算没有翻译。
 * 一个时间戳都对不上时退回按序号配对（旧口径不变）。
 */
internal fun buildProviderTranslations(
    lyrics: Lyrics,
    translatedLrc: String,
): Map<Int, String> {
    val translated = LrcParser.parse(translatedLrc)
    if (lyrics is Lyrics.Synced && translated is Lyrics.Synced) {
        // LrcParser 用稳定排序，组内顺序就是文件顺序。
        val offeredByStart = translated.lines.groupBy(LyricLine::startMs)
        val exact = mutableMapOf<Int, String>()
        lyrics.lines.withIndex().groupBy { it.value.startMs }.forEach { (startMs, originals) ->
            val offered = offeredByStart[startMs] ?: return@forEach
            if (offered.size == originals.size) {
                originals.zip(offered).forEach { (original, line) ->
                    line.text.toProviderLineTranslation()?.let { exact[original.index] = it }
                }
            } else {
                val shared = offered.lastOrNull { it.text.isNotBlank() }?.text?.toProviderLineTranslation()
                    ?: return@forEach
                originals.forEach { original -> exact[original.index] = shared }
            }
        }
        if (exact.isNotEmpty()) return exact
    }
    return lyrics.lineTexts()
        .zip(translated.lineTexts())
        .mapIndexedNotNull { index, pair ->
            pair.second.toProviderLineTranslation()?.let { index to it }
        }
        .toMap()
}

private fun String.toProviderLineTranslation(): String? =
    takeUnless { it.trim() == LyricPayload.UNTRANSLATED_LINE }
        ?.let(GeminiService::cleanLineTranslation)
        ?.takeIf(String::isNotBlank)

private fun Lyrics.lineTexts(): List<String> = when (this) {
    is Lyrics.Synced -> lines.map(LyricLine::text)
    is Lyrics.Unsynced -> text.lineSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .toList()
}

private fun List<String>.appearToAlreadyBeTargetLanguage(targetLanguage: String): Boolean =
    targetLanguage.isChineseTargetLanguage() && appearsMostlyChinese()

private fun List<String>.appearsMostlyChinese(): Boolean {
    var han = 0
    var kana = 0
    var hangul = 0
    var latin = 0
    for (line in this) {
        for (char in line) {
            when {
                char.isHanIdeograph() -> han += 1
                char.isJapaneseKana() -> kana += 1
                char.isHangul() -> hangul += 1
                char.isLatinLetter() -> latin += 1
            }
        }
    }
    val meaningful = han + kana + hangul + latin
    if (han < 8 || meaningful < 12) return false
    if (kana > 0 || hangul > 0) return false
    val hanRatio = han.toFloat() / meaningful.toFloat()
    return hanRatio >= 0.72f || (han >= 20 && hanRatio >= 0.60f)
}

// Classify by fixed Unicode code-point ranges rather than Character.UnicodeBlock:
// the Extension E–H block constants require API 34/36 and crash with
// NoSuchFieldError below minSdk (26). The ranges below are immutable Unicode block
// boundaries, so this is equivalent to the previous UnicodeBlock comparisons while
// staying API-safe. (A single UTF-16 Char never reaches the supplementary-plane
// blocks > U+FFFF, exactly as before — the caller iterates Char-by-Char.)
private fun Char.isHanIdeograph(): Boolean = when (code) {
    in 0x4E00..0x9FFF, // CJK Unified Ideographs
    in 0x3400..0x4DBF, // Extension A
    in 0x20000..0x2A6DF, // Extension B
    in 0x2A700..0x2B73F, // Extension C
    in 0x2B740..0x2B81F, // Extension D
    in 0x2B820..0x2CEAF, // Extension E
    in 0x2CEB0..0x2EBEF, // Extension F
    in 0x30000..0x3134F, // Extension G
    in 0x31350..0x323AF, // Extension H
    in 0xF900..0xFAFF, // CJK Compatibility Ideographs
    in 0x2F800..0x2FA1F, // CJK Compatibility Ideographs Supplement
    -> true

    else -> false
}

private fun Char.isJapaneseKana(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS
}

private fun Char.isHangul(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
        block == Character.UnicodeBlock.HANGUL_JAMO ||
        block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO ||
        block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_A ||
        block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_B
}

private fun Char.isLatinLetter(): Boolean =
    (this in 'A'..'Z') || (this in 'a'..'z')

private fun buildLyricsTranslationSourceHash(
    title: String,
    artist: String,
    lines: List<String>,
): String = sha256Hex(
    buildString {
        append(title).append('\u001F')
        append(artist).append('\u001F')
        lines.forEach { line ->
            append(line.length).append(':').append(line).append('\u001E')
        }
    },
)

private fun sha256Hex(text: String): String {
    val bytes = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
    return bytes.joinToString(separator = "") { byte ->
        ((byte.toInt() and 0xff) + 0x100).toString(16).substring(1)
    }
}

private fun List<SongNoteKey>.toMediaIdSet(): Set<MediaId> =
    mapTo(linkedSetOf()) { key -> MediaId(key.provider, key.trackId) }

/** Songs whose AI-given release names (see `resolveReleaseNamesWithAi`) are kept for the run. */
private const val RELEASE_NAMES_KEPT = 128

/** Well under SQLite's old 999-value limit, with room for the query's own values. */
private const val NOTE_KEYS_PER_QUERY = 500

/** Album ids per engagement query: the rated query binds them twice, under SQLite's old 999-value limit. */
private const val ENGAGEMENT_CHUNK = 400

/** Failed sends in a row after which a pass over the waiting ratings gives up (the server can't be reached). */
private const val RATING_RETRY_MAX_FAILURES = 3

/** Background detail refreshes in flight at once ([YoinRepository]'s revalidation). */
private const val DETAIL_REVALIDATE_PARALLELISM = 2

/** How long background detail refreshes wait after Apple Music rate-limits one (it names no retry time). */
private const val DETAIL_REVALIDATE_RATE_LIMIT_PAUSE_MS = 5L * 60 * 1000

/**
 * How long background refreshes wait after this failure, when it is the
 * service rate-limiting them: Spotify's Retry-After, or a fixed pause for
 * Apple Music. Null for any other failure.
 */
private fun Throwable.rateLimitPauseMs(): Long? = when {
    this is SpotifyRateLimitException -> retryAfterSeconds.coerceAtLeast(1L) * 1000
    this is AppleMusicApiException && failure == AppleMusicApiFailure.RateLimited ->
        DETAIL_REVALIDATE_RATE_LIMIT_PAUSE_MS
    else -> null
}

private fun List<AlbumNoteKey>.toAlbumMediaIdSet(): Set<MediaId> =
    mapTo(linkedSetOf()) { key -> MediaId(key.provider, key.albumId) }

private fun Album.toSpotifyHomeAlbumCache(
    profileId: String,
    sortOrder: Int,
    cachedAt: Long,
): SpotifyHomeAlbumCache = SpotifyHomeAlbumCache(
    profileId = profileId,
    albumId = id.toString(),
    name = name,
    artist = artist,
    artistId = artistId?.toString(),
    coverArtKey = CoverRef.toStorageKey(coverArt),
    songCount = songCount,
    year = year,
    sortOrder = sortOrder,
    cachedAt = cachedAt,
)

private fun SpotifyHomeAlbumCache.toAlbum(): Album = Album(
    id = MediaId.parse(albumId),
    name = name,
    artist = artist,
    artistId = artistId?.let(MediaId::parse),
    coverArt = CoverRef.fromStorageKey(coverArtKey),
    songCount = songCount,
    durationSec = null,
    year = year,
    genre = null,
    tracks = emptyList(),
)

private fun com.gpo.yoin.data.model.Artist.toSpotifyHomeArtistCache(
    profileId: String,
    sortOrder: Int,
    cachedAt: Long,
): SpotifyHomeArtistCache = SpotifyHomeArtistCache(
    profileId = profileId,
    artistId = id.toString(),
    name = name,
    coverArtKey = CoverRef.toStorageKey(coverArt),
    sortOrder = sortOrder,
    cachedAt = cachedAt,
)

private fun SpotifyHomeArtistCache.toArtist(): com.gpo.yoin.data.model.Artist =
    com.gpo.yoin.data.model.Artist(
        id = MediaId.parse(artistId),
        name = name,
        albumCount = null,
        coverArt = CoverRef.fromStorageKey(coverArtKey),
        isStarred = false,
    )
