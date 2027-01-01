package com.gpo.yoin.data.repository

import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumNoteDao
import com.gpo.yoin.data.local.AlbumNoteKey
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.MemoryCopyCache
import com.gpo.yoin.data.local.MemoryCopyCacheDao
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.SongNoteDao
import com.gpo.yoin.data.local.SongNoteKey
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryCandidateBuilder
import com.gpo.yoin.data.memory.MemoryLedgerRows
import com.gpo.yoin.data.memory.readMemoryLedger
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.shared.memory.MemoryCopies
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.util.runSuspendCatching
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Owns song and album notes, checklist toggles, note mentions, album ratings/reviews, NeoDB
 * sync calls, album memory candidate assembly, and AI memory copy/title generation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NotesAndMemoriesRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    private val database: YoinDatabase,
    private val songNoteDao: SongNoteDao,
    private val albumNoteDao: AlbumNoteDao,
    private val albumRatingDao: AlbumRatingDao,
    private val songAboutEntryDao: SongAboutEntryDao,
    private val memoryCopyCacheDao: MemoryCopyCacheDao,
    private val neoDbSyncService: NeoDBSyncService,
    private val geminiService: GeminiService,
    private val aiSettings: AiSettingsResolver,
    private val repositoryScope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val getAlbum: suspend (MediaId) -> Album?,
    private val getArtist: suspend (MediaId) -> ArtistDetail?,
    private val getCachedAlbumFor: suspend (profileId: String, id: MediaId) -> Album?,
    private val resolveCoverUrl: (CoverRef?, Int?) -> String?,
) {
    fun observeNotes(trackId: MediaId): Flow<List<SongNote>> =
        activeProfileId.flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                songNoteDao.observeForTrack(trackId.rawId, trackId.provider, profileId)
            }
        }

    fun observeNotesForProfile(trackId: MediaId, targetProfileId: String?): Flow<List<SongNote>> {
        if (targetProfileId.isNullOrBlank()) return observeNotes(trackId)
        return songNoteDao.observeForTrack(trackId.rawId, trackId.provider, targetProfileId)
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
     * Observes which of [trackIds] have at least one note, chunking queries to stay well below
     * SQLite's legacy 999 bind-parameter limit.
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

    /** Appends a new note for [track]; blank content is ignored. */
    suspend fun addNote(track: Track, content: String, positionMs: Long? = null): SongNote? {
        val profileId = activeProfileId.value ?: return null
        return addNoteForProfile(track, content, profileId, positionMs)
    }

    /** Appends a new note for [track] scoped to [targetProfileId] without switching `activeProfileId`. */
    suspend fun addNoteForProfile(
        track: Track,
        content: String,
        targetProfileId: String,
        positionMs: Long? = null,
    ): SongNote? {
        if (targetProfileId.isBlank()) return null
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return null
        val now = clock()
        val note = SongNote(
            id = UUID.randomUUID().toString(),
            profileId = targetProfileId,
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
     * Deletes song note [id] on [repositoryScope] so pending undo-window expirations still complete
     * if the originating screen or ViewModel is cleared first.
     */
    fun deleteNoteById(id: String): Job =
        repositoryScope.launch(start = CoroutineStart.UNDISPATCHED) { songNoteDao.deleteById(id) }

    /** Updates song note [id] (deleting if blank) and returns the prior row for Undo. */
    suspend fun editNoteById(id: String, content: String): SongNote? {
        val note = songNoteDao.getById(id) ?: return null
        updateNote(note, content)
        return note
    }

    /** Updates song note [id] and optionally re-aligns its playback timestamp. */
    suspend fun editNoteById(id: String, content: String, positionMs: Long?): SongNote? {
        val note = songNoteDao.getById(id) ?: return null
        updateNote(note.copy(positionMs = positionMs?.coerceAtLeast(0L) ?: note.positionMs), content)
        return note
    }

    /** Toggles the checklist item at [lineIndex] of song note [id]. */
    suspend fun toggleNoteChecklist(id: String, lineIndex: Int) {
        val note = songNoteDao.getById(id) ?: return
        val toggled = NoteMarkup.toggleChecklist(note.content, lineIndex)
        if (toggled != note.content) songNoteDao.update(note.copy(content = toggled, updatedAt = clock()))
    }

    /** Toggles the checklist item at [lineIndex] of album note [id]. */
    suspend fun toggleAlbumNoteChecklist(id: String, lineIndex: Int) {
        val note = albumNoteDao.getById(id) ?: return
        val toggled = NoteMarkup.toggleChecklist(note.content, lineIndex)
        if (toggled != note.content) albumNoteDao.update(note.copy(content = toggled, updatedAt = clock()))
    }

    /** Restores a deleted song note stamped with a fresh timestamp so it wins over cloud deletes. */
    suspend fun restoreNote(note: SongNote) {
        songNoteDao.insert(note.copy(updatedAt = maxOf(clock(), note.updatedAt + 1)))
    }

    /** Resolves a track's album from the active source, falling back to local links and play history. */
    suspend fun findTrackAlbum(trackId: MediaId): MediaId? {
        val fromService = runSuspendCatching {
            activeSource.value?.library()?.getTrack(trackId)?.albumId
        }.getOrNull()
        if (fromService != null) return fromService
        val profileId = activeProfileId.value ?: return null
        val linked = database.trackAlbumLinkDao().get(profileId, trackId.provider, trackId.rawId)?.albumId
            ?: database.playHistoryDao().getMostRecentPlay(trackId.rawId, trackId.provider, profileId)?.albumId
        return linked?.takeIf(String::isNotBlank)
            ?.let { MediaId(trackId.provider, MediaId.storedRawId(trackId.provider, it)) }
    }

    /** Resolves artwork URL for an inline note mention (track, album, or artist). */
    suspend fun mentionArtworkUrl(kind: MentionKind, id: MediaId, size: Int): String? {
        val cover: CoverRef? = runSuspendCatching {
            when (kind) {
                MentionKind.Track -> {
                    val profileId = activeProfileId.value
                    val played = profileId?.let {
                        database.playHistoryDao().getMostRecentPlay(id.rawId, id.provider, it)?.coverArtId
                    }
                    played?.takeIf(String::isNotBlank)?.let(CoverRef::fromStorageKey)
                        ?: activeSource.value?.library()?.getTrack(id)?.coverArt
                }
                MentionKind.Album -> getAlbum(id)?.coverArt
                MentionKind.Artist -> getArtist(id)?.coverArt
            }
        }.getOrNull()
        return resolveCoverUrl(cover, size)
    }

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
            id = UUID.randomUUID().toString(),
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

    /** Updates album note [id] (deleting if blank) and returns the prior row for Undo. */
    suspend fun editAlbumNoteById(id: String, content: String): AlbumNote? {
        val note = albumNoteDao.getById(id) ?: return null
        updateAlbumNote(note, content)
        return note
    }

    /** Restores a deleted album note stamped with a fresh timestamp. */
    suspend fun restoreAlbumNote(note: AlbumNote) {
        albumNoteDao.insert(note.copy(updatedAt = maxOf(clock(), note.updatedAt + 1)))
    }

    /** Joins all song notes belonging to [album]'s tracks in creation order for local review drafting. */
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

    /**
     * Builds memory-eligible album candidates for the active profile, deduplicating linked album
     * copies so a release represented by multiple IDs appears once.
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
            getAlbum = getAlbum,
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
     * Builds local-only memory candidates for another account using persisted database rows and
     * disk-cached album details without touching the network.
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
     * [candidates] of several accounts as one pool: an album whose every memory is on another one's card too, as a
     * transfer's original or copy, is left out ([MemoryCopies.albumsLeftOut]). Local reads only.
     */
    suspend fun withoutTransferCopies(candidates: List<AlbumMemoryCandidate>): List<AlbumMemoryCandidate> {
        val profiles = candidates.mapTo(HashSet()) { it.profileId }
        if (profiles.size < 2) return candidates
        fun AlbumMemoryCandidate.key() = ledgerAlbumKey(profileId, provider, MediaId.storedRawId(provider, albumId))
        val dao = database.memoryLedgerDao()
        val names = candidates.associateBy { it.key() }
        val read = readMemoryLedger(
            MemoryLedgerRows(
                albumNotes = dao.albumNotes(),
                songNotes = dao.songNotes(),
                albumRatings = dao.albumRatings(),
                trackRatings = dao.trackRatings(),
                titles = dao.titles(),
                albumFacts = dao.albumFacts(),
            ),
            profiles,
            lookup = { profileId, provider, albumId ->
                names[ledgerAlbumKey(profileId, provider, albumId)]?.let {
                    MemoryLedgerAlbum(profileId, provider, albumId, it.albumName, it.artistName.orEmpty(), coverKey = null)
                }
            },
        )
        val leftOut = MemoryCopies.albumsLeftOut(read.all, read.copies, names.keys, activeProfileId.value)
        return candidates.filterNot { it.key() in leftOut }
    }

    private suspend fun List<AlbumMemoryCandidate>.withoutLinkedCopies(
        profileId: String,
        provider: String,
    ): List<AlbumMemoryCandidate> {
        val edges = runSuspendCatching {
            database.albumLinkDao().forAccount(profileId, provider).mapNotNull(AlbumLink::toEdge)
        }.getOrElse { emptyList() }
        if (edges.isEmpty()) return this
        return AlbumLinks.distinctByGroup(this, edges) { AlbumRef(provider, MediaId.storedRawId(provider, it.albumId)) }
    }

    /**
     * Resolves a track's cover via `track_album_links` from disk cache, optionally fetching the
     * album from the network when [allowNetwork] is true.
     */
    suspend fun coverForTrack(trackId: MediaId, allowNetwork: Boolean = false): CoverRef? {
        val profileId = activeProfileId.value ?: return null
        val link = runSuspendCatching {
            database.trackAlbumLinkDao().get(profileId, trackId.provider, trackId.rawId)
        }.getOrNull() ?: return null
        val albumId = MediaId(trackId.provider, link.albumId)
        getCachedAlbumFor(profileId, albumId)?.coverArt?.let { return it }
        if (!allowNetwork) return null
        return runSuspendCatching { getAlbum(albumId) }.getOrNull()?.coverArt
    }

    suspend fun getTopAlbumMemoryCandidate(): AlbumMemoryCandidate? =
        getAlbumMemoryCandidates(limit = 1).firstOrNull()

    suspend fun getRecentSongNotes(limit: Int = 8): List<SongNote> {
        val provider = activeSource.value?.id ?: return emptyList()
        val profileId = activeProfileId.value ?: return emptyList()
        return songNoteDao.getRecent(provider = provider, profileId = profileId, limit = limit)
    }

    suspend fun countNotes(): Int? {
        val provider = activeSource.value?.id ?: return null
        val profileId = activeProfileId.value?.takeIf { it.isNotBlank() } ?: return null
        return songNoteDao.countNonBlankNotes(provider = provider, profileId = profileId)
    }

    /**
     * Emits a monotonically changing stamp whenever song notes, track ratings, or album
     * ratings/reviews change for the active profile and provider.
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

    /**
     * Reads or generates cached AI short copy for an album memory card. Returns null silently when
     * no profile or ready AI key is configured.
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

        val ai = aiSettings.readyAi(byItself = true) ?: return cached?.copy

        return runSuspendCatching {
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
     * Reads or generates an AI headline for a Memory card derived from the user's own writing.
     * Falls back to cached title or null so callers can render a deterministic fallback.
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

        val ai = aiSettings.readyAi(byItself = true) ?: return cached?.title

        return runSuspendCatching {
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

    suspend fun getCachedAlbumMemoryTitle(albumId: MediaId, profileId: String? = null): String? {
        val resolvedProfileId = profileId ?: activeProfileId.value ?: return null
        return memoryCopyCacheDao.get(
            profileId = resolvedProfileId,
            provider = albumId.provider,
            entityType = MemoryCopyCache.ENTITY_ALBUM,
            entityId = albumId.rawId,
        )?.title
    }

    suspend fun getAlbumRatingRow(albumId: MediaId, profileId: String? = null): AlbumRating? {
        val resolvedProfileId = profileId ?: activeProfileId.value ?: return null
        return albumRatingDao.get(albumId.rawId, albumId.provider, resolvedProfileId)
    }

    suspend fun getAlbumNotesOnce(albumId: MediaId, profileId: String? = null): List<AlbumNote> {
        val resolvedProfileId = profileId ?: activeProfileId.value ?: return emptyList()
        return albumNoteDao.getForAlbum(albumId.rawId, albumId.provider, resolvedProfileId)
    }

    suspend fun getSongNotesOnce(trackIds: List<MediaId>, profileId: String? = null): List<SongNote> {
        val resolvedProfileId = profileId ?: activeProfileId.value ?: return emptyList()
        val provider = trackIds.firstOrNull()?.provider ?: return emptyList()
        val rawIds = trackIds.filter { id -> id.provider == provider }.map(MediaId::rawId)
        if (rawIds.isEmpty()) return emptyList()
        return songNoteDao.getForTracks(rawIds, provider, resolvedProfileId)
    }
}

private const val NOTE_KEYS_PER_QUERY = 500

private fun List<SongNoteKey>.toMediaIdSet(): Set<MediaId> =
    mapTo(linkedSetOf()) { key -> MediaId(key.provider, key.trackId) }

private fun List<AlbumNoteKey>.toAlbumMediaIdSet(): Set<MediaId> =
    mapTo(linkedSetOf()) { key -> MediaId(key.provider, key.albumId) }
