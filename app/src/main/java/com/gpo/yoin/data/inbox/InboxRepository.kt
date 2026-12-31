package com.gpo.yoin.data.inbox

import androidx.room.withTransaction
import com.gpo.yoin.data.inbox.image.InboxPictures
import com.gpo.yoin.data.inbox.image.readAs
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.InboxCopiedRow
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.shared.inbox.InboxWords
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An entry found on this month-day [yearsAgo] years ago (回响 / Echoes: "N 年前的今天 · 你发现了"). */
data class InboxFind(val entry: InboxEntry, val yearsAgo: Int)

/**
 * The Inbox's store (Room, this device only). Every write that changes the list is one transaction:
 *
 * - [add] puts a draft on top. The same thing added again ([InboxDedupe]) is the same row brought to the top,
 *   not a second one. Past the cap ([InboxCapacity.limit]), the oldest listed entries roll off, quietly: the add
 *   itself never fails for room.
 * - [markInLibrary] takes an entry out of the list once it went to a library; [restore] puts it back (the
 *   library write failed).
 * - [undo] reverts one [add]: a new entry goes, a re-added one goes back to where it was, and whatever the add
 *   pushed off comes back.
 *
 * - [archive] takes an entry out by hand: kept under 已归档 on the unlimited Inbox, gone on the free one.
 *
 * Rows that leave the list are kept with their state, so 回响 can still say when something was found ([findsOn]).
 */
class InboxRepository(
    private val database: YoinDatabase,
    private val entitlement: InboxEntitlement = InboxEntitlement.Free,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val dao get() = database.inboxDao()
    private val wordsRefresh = Mutex()
    private var wordsRefreshed = false

    /** The cap in force now, or null for the unlimited Inbox. */
    fun limit(): Int? = InboxCapacity.limit(entitlement)

    /** The list, newest first, each entry with its matches. */
    val items: Flow<List<InboxItem>> = combine(
        dao.observeListed(),
        dao.observeListedMatches(),
        dao.observeListedPlaylistIds().distinctUntilChanged(),
    ) { rows, matchRows, withSongs ->
        val byEntry = matchRows.groupBy { it.entryId }
        rows.map { row ->
            InboxItem(
                entry = row.toEntry(songsKept = row.id in withSongs),
                matches = byEntry[row.id].orEmpty().associate { it.profileId to it.toMatch() },
            )
        }
    }.distinctUntilChanged()

    /** The unlimited Inbox's archive (newest archived first); always empty on the free Inbox. */
    val archived: Flow<List<InboxEntry>> = combine(dao.observeArchived(), entitlement.unlimitedChanges()) { rows, unlimited ->
        if (unlimited) rows.map { it.toEntry() } else emptyList()
    }.distinctUntilChanged()

    /** [limit] as it changes. */
    val limits: Flow<Int?> = entitlement.unlimitedChanges().map { if (it) null else InboxCapacity.FREE_LIMIT }

    fun changes(): Flow<Long> = dao.changes()

    /**
     * Takes [id] out of the list. On the unlimited Inbox it is kept under 已归档; on the free one it is gone for good
     * (the row stays only as 回响's date, never shown or searched again). Either way [undoArchive] puts it back.
     */
    suspend fun archive(id: String): InboxArchiveResult? = database.withTransaction {
        val row = dao.byId(id)?.takeIf { it.state == InboxEntryRow.STATE_INBOX } ?: return@withTransaction null
        val kept = entitlement.isUnlimited()
        dao.setState(id, if (kept) InboxEntryRow.STATE_ARCHIVED else InboxEntryRow.STATE_DISCARDED, clock())
        if (!kept) dao.deleteMatches(id)
        InboxArchiveResult(id, kept, row)
    }

    /** The archive undone: the entry back where it was in the list (the cap applied again). */
    suspend fun undoArchive(result: InboxArchiveResult) = database.withTransaction {
        // Listed again meanwhile (shared in once more, taken out of 已归档): as it is now.
        if (dao.byId(result.entryId)?.state == InboxEntryRow.STATE_INBOX) return@withTransaction
        dao.upsert(result.previous)
        evictOverflow(clock())
    }

    /**
     * Deletes [id]: off the list now, and gone with everything kept for it once [purge]d. Until then the row stands as
     * it was, for [undoDelete]. Null when it wasn't listed.
     */
    suspend fun delete(id: String): InboxDeleteResult? = database.withTransaction {
        val row = dao.byId(id)?.takeIf { it.state == InboxEntryRow.STATE_INBOX } ?: return@withTransaction null
        dao.setState(id, InboxEntryRow.STATE_DELETED, clock())
        InboxDeleteResult(id, row)
    }

    /** The delete undone: the entry back where it was in the list (the cap applied again). */
    suspend fun undoDelete(result: InboxDeleteResult) = database.withTransaction {
        if (dao.byId(result.entryId)?.state != InboxEntryRow.STATE_DELETED) return@withTransaction
        dao.upsert(result.previous)
        evictOverflow(clock())
    }

    /**
     * A deleted entry's rows go: what was found for it, its songs and it itself. Its picture's and its audio's own rows
     * name their files, so they go with those ([com.gpo.yoin.data.inbox.image.InboxImages.sweep],
     * [InboxAudioFiles.sweep]), at once now that the entry is gone. False when it isn't deleted (added again meanwhile).
     */
    suspend fun purge(id: String): Boolean = database.withTransaction {
        if (dao.byId(id)?.state != InboxEntryRow.STATE_DELETED) return@withTransaction false
        dao.deleteMatches(id)
        dao.deletePlaylist(id)
        dao.deletePlaylistMatches(id)
        dao.delete(id)
        true
    }

    /** The entries deleted and not [purge]d yet. */
    suspend fun deletedIds(): List<String> = dao.deletedIds()

    /** An archived entry back on top of the list (the unlimited Inbox's 已归档 and search). */
    suspend fun unarchive(id: String) = database.withTransaction {
        val row = dao.byId(id)?.takeIf { it.state == InboxEntryRow.STATE_ARCHIVED } ?: return@withTransaction
        val now = clock()
        dao.upsert(row.copy(state = InboxEntryRow.STATE_INBOX, listedAt = now, updatedAt = now))
        evictOverflow(now)
    }

    /** Archived entries whose title, artist or album hold every word of [query] (the unlimited Inbox only). */
    suspend fun searchArchived(query: String): List<InboxEntry> {
        if (!entitlement.isUnlimited() || query.isBlank()) return emptyList()
        return dao.archived()
            .filter { InboxDedupe.matches(query, it.title, it.artist, it.album) }
            .sortedByDescending { it.updatedAt }
            .map { it.toEntry() }
    }

    /**
     * The pictures whose words hold [query] (the Inbox's search, YOI-97), by entry, with the words read off them;
     * empty for a query with no words. Asked of the full-text index (`inbox_image_words`), brought up to date by the
     * first search after Yoin starts.
     */
    suspend fun searchImageWords(query: String): Map<String, String?> {
        val match = InboxWords.ftsMatch(query) ?: return emptyMap()
        wordsRefresh.withLock {
            if (!wordsRefreshed) dao.refreshImageWords()
            wordsRefreshed = true
        }
        return dao.searchImageWords(match).associate { it.entryId to it.text }
    }

    suspend fun entry(id: String): InboxEntry? = dao.byId(id)?.toEntry(songsKept = dao.hasPlaylist(id))

    /** Whether [kind] [title] by [artist] is listed now (the "+" sheet's 已在收件箱). */
    suspend fun isListed(kind: InboxKind, title: String, artist: String): Boolean =
        dao.byDedupeKey(InboxDedupe.key(kind, title, artist))?.state == InboxEntryRow.STATE_INBOX

    suspend fun listedKeys(): Set<String> = dao.listed().mapTo(HashSet()) { it.dedupeKey }

    suspend fun add(draft: InboxDraft): InboxAddResult = database.withTransaction {
        val now = clock()
        val key = InboxDedupe.key(draft.kind, draft.title, draft.artist)
        val existing = dao.byDedupeKey(key)
        val id = existing?.id ?: newId()
        val row = InboxEntryRow(
            id = id,
            kind = draft.kind.token,
            title = draft.title.trim(),
            artist = draft.artist.trim(),
            album = draft.album ?: existing?.album,
            artworkUrl = draft.artworkUrl ?: existing?.artworkUrl,
            coverKey = if (draft.coverKey != null) draft.coverKey else existing?.coverKey,
            coverProfileId = if (draft.coverKey != null) draft.coverProfileId else existing?.coverProfileId,
            isrc = draft.isrc ?: existing?.isrc,
            upc = draft.upc ?: existing?.upc,
            durationSec = draft.durationSec ?: existing?.durationSec,
            origin = draft.origin.token,
            originService = draft.originService,
            originProvider = draft.originProvider ?: existing?.originProvider,
            originId = draft.originId ?: existing?.originId,
            linkUrl = draft.linkUrl ?: existing?.linkUrl,
            dedupeKey = key,
            state = InboxEntryRow.STATE_INBOX,
            // First found stays first found: 回响's date.
            addedAt = existing?.addedAt ?: now,
            listedAt = now,
            updatedAt = now,
        )
        dao.upsert(row)
        draft.known?.let { known -> dao.upsertMatch(known.match.toRow(id, known.profileId, now)) }
        InboxAddResult(entryId = id, created = existing == null, previous = existing, evicted = evictOverflow(now))
    }

    // ── Shared links (YOI-46) ───────────────────────────────────────────────────────────────────────

    /**
     * Keeps a shared link at once, before anything about it is read: the entry it already is (by [url]) comes
     * back to the top, else a new one goes on top with no title yet ([InboxEntry.pending]) until [fillLink].
     * The cap applies as for any add.
     */
    suspend fun keepLink(
        url: String,
        kind: InboxKind,
        originService: String?,
    ): InboxLinkKept = database.withTransaction {
        val now = clock()
        val existing = dao.byLinkUrl(url)
        val row = existing?.copy(
            state = InboxEntryRow.STATE_INBOX,
            origin = InboxOrigin.Shared.token,
            originService = originService ?: existing.originService,
            listedAt = now,
            updatedAt = now,
        ) ?: InboxEntryRow(
            id = newId(),
            kind = kind.token,
            title = "",
            artist = "",
            album = null,
            artworkUrl = null,
            coverKey = null,
            coverProfileId = null,
            isrc = null,
            upc = null,
            durationSec = null,
            origin = InboxOrigin.Shared.token,
            originService = originService,
            originProvider = null,
            originId = null,
            dedupeKey = pendingKey(url),
            state = InboxEntryRow.STATE_INBOX,
            addedAt = now,
            listedAt = now,
            updatedAt = now,
            linkUrl = url,
        )
        dao.upsert(row)
        InboxLinkKept(
            entry = row.toEntry(),
            created = existing == null,
            wasListed = existing?.state == InboxEntryRow.STATE_INBOX,
            evicted = evictOverflow(now),
            previous = existing,
        )
    }

    /**
     * A short link followed to the item it names: [id] now keeps [url] (and its [kind]). When another entry
     * already holds that link, the two become one ([mergeInto]).
     */
    suspend fun relinkLink(id: String, url: String, kind: InboxKind): InboxLinkFilled? = database.withTransaction {
        val row = dao.byId(id) ?: return@withTransaction null
        if (row.linkUrl == url) return@withTransaction InboxLinkFilled(id, merged = false, alreadyListed = false)
        val other = dao.byLinkUrl(url)?.takeIf { it.id != id }
        if (other != null) return@withTransaction mergeInto(row, other)
        val now = clock()
        dao.upsert(
            row.copy(
                kind = kind.token,
                linkUrl = url,
                dedupeKey = if (row.title.isBlank()) pendingKey(url) else row.dedupeKey,
                updatedAt = now,
            ),
        )
        InboxLinkFilled(id, merged = false, alreadyListed = false)
    }

    /**
     * What a kept link names, read: [id] takes [draft]'s kind, title, artist, cover and the rest, and the dedupe
     * key they make. When that key is already another entry's (the same song searched before, or shared from
     * another service), the two become one ([mergeInto]) and no second row is left.
     */
    private fun isShortLink(url: String?): Boolean =
        url?.let(YoinMusicLinkParser::parse)?.kind == YoinMusicLinkKind.ShortLink

    suspend fun fillLink(id: String, draft: InboxDraft): InboxLinkFilled? = database.withTransaction {
        val row = dao.byId(id) ?: return@withTransaction null
        val key = InboxDedupe.key(draft.kind, draft.title, draft.artist)
        val other = dao.byDedupeKey(key)?.takeIf { it.id != id }
        if (other != null) return@withTransaction mergeInto(row, other)
        dao.upsert(
            row.copy(
                kind = draft.kind.token,
                title = draft.title.trim(),
                artist = draft.artist.trim(),
                album = draft.album ?: row.album,
                artworkUrl = draft.artworkUrl ?: row.artworkUrl,
                isrc = draft.isrc ?: row.isrc,
                durationSec = draft.durationSec ?: row.durationSec,
                // A short link (a NetEase / QQ Music share code) is kept as what it led to, so the entry knows it's a
                // playlist whose songs Yoin reads (keepsSongs) and opens that, not the short link again.
                linkUrl = if (isShortLink(row.linkUrl)) draft.linkUrl ?: row.linkUrl else row.linkUrl,
                dedupeKey = key,
                updatedAt = clock(),
            ),
        )
        InboxLinkFilled(id, merged = false, alreadyListed = false)
    }

    /**
     * [pending] turned out to be [other]: [pending] goes, and [other] keeps its link. If [pending] was listed,
     * [other] takes its place on top (back from wherever it was, the cap applied again); otherwise [other] stays
     * as it is.
     */
    private suspend fun mergeInto(pending: InboxEntryRow, other: InboxEntryRow): InboxLinkFilled {
        val now = clock()
        val otherListed = other.state == InboxEntryRow.STATE_INBOX
        dao.deleteMatches(pending.id)
        // Songs read with the pending entry go with it to [other], unless [other] has its own.
        dao.playlist(pending.id)?.let { songs ->
            if (dao.playlist(other.id) == null) dao.upsertPlaylist(songs.copy(entryId = other.id))
            dao.deletePlaylist(pending.id)
        }
        dao.playlistMatches(pending.id).forEach { match ->
            if (dao.playlistMatch(other.id, match.profileId) == null) {
                dao.upsertPlaylistMatch(match.copy(entryId = other.id))
            }
        }
        dao.deletePlaylistMatches(pending.id)
        // Audio of its own (a share read late) goes with it too, unless [other] has its own.
        dao.original(pending.id)?.let { original ->
            if (dao.original(other.id) == null) dao.upsertOriginal(original.copy(entryId = other.id))
            dao.deleteOriginal(pending.id)
        }
        dao.delete(pending.id)
        val listed = pending.state == InboxEntryRow.STATE_INBOX
        dao.upsert(
            other.copy(
                linkUrl = other.linkUrl ?: pending.linkUrl,
                state = if (listed) InboxEntryRow.STATE_INBOX else other.state,
                origin = if (listed) pending.origin else other.origin,
                originService = if (listed) pending.originService ?: other.originService else other.originService,
                listedAt = if (listed) maxOf(pending.listedAt, other.listedAt) else other.listedAt,
                updatedAt = now,
            ),
        )
        val evicted = if (listed) evictOverflow(now) else emptyList()
        return InboxLinkFilled(
            entryId = other.id,
            merged = true,
            alreadyListed = otherListed,
            joined = InboxAddResult(entryId = other.id, created = false, previous = other, evicted = evicted),
        )
    }

    /**
     * Entries a [keepLink] pushed off, back in the list where they were, as far as the cap allows: the link was
     * an entry already listed after all, so it took no room.
     */
    suspend fun restoreEvicted(rows: List<InboxEntryRow>) = database.withTransaction {
        if (rows.isEmpty()) return@withTransaction
        val now = clock()
        rows.forEach { row ->
            val current = dao.byId(row.id) ?: return@forEach
            if (current.state == InboxEntryRow.STATE_EVICTED) {
                dao.upsert(current.copy(state = InboxEntryRow.STATE_INBOX, updatedAt = now))
            }
        }
        evictOverflow(now)
    }

    // ── Shared playlists' songs (YOI-63) ────────────────────────────────────────────────────────────

    /** Keeps [playlist]'s songs with entry [entryId] (replacing what was kept); nothing when there's no such entry. */
    suspend fun savePlaylist(entryId: String, playlist: SharedPlaylist) = database.withTransaction {
        if (dao.byId(entryId) == null) return@withTransaction
        dao.upsertPlaylist(InboxPlaylistCodec.toRow(entryId, playlist, clock()))
    }

    /**
     * A song list split from text (#yoin:#120): a new playlist entry named [name] on top, its songs kept with it,
     * never merged into another entry (two lists can share a name: [dedupeKey] is the entry's own). [artistLine] is
     * the row's second line (the first artists of the list). The cap applies as for any add.
     */
    suspend fun keepTextPlaylist(
        name: String,
        artistLine: String,
        tracks: List<InboxPlaylistTrack>,
    ): InboxLinkKept = database.withTransaction {
        val now = clock()
        val id = newId()
        val row = InboxEntryRow(
            id = id,
            kind = InboxKind.Playlist.token,
            title = name.trim(),
            artist = artistLine.trim(),
            album = null,
            artworkUrl = null,
            coverKey = null,
            coverProfileId = null,
            isrc = null,
            upc = null,
            durationSec = null,
            origin = InboxOrigin.Text.token,
            originService = null,
            originProvider = null,
            originId = null,
            dedupeKey = "text|$id",
            state = InboxEntryRow.STATE_INBOX,
            addedAt = now,
            listedAt = now,
            updatedAt = now,
            linkUrl = null,
        )
        dao.upsert(row)
        dao.upsertPlaylist(InboxPlaylistCodec.textRow(id, tracks, now))
        InboxLinkKept(entry = row.toEntry(), created = true, wasListed = false, evicted = evictOverflow(now))
    }

    /** The songs kept with [entryId]; null when none are (not a NetEase / QQ Music playlist, or not read yet). */
    suspend fun playlist(entryId: String): InboxPlaylist? = dao.playlist(entryId)?.let(InboxPlaylistCodec::fromRow)

    fun observePlaylist(entryId: String): Flow<InboxPlaylist?> =
        dao.observePlaylist(entryId).map { row -> row?.let(InboxPlaylistCodec::fromRow) }.distinctUntilChanged()

    /** Per-entry, per-profile auto-match snapshots for listed shared playlists. */
    val listedPlaylistMatches: Flow<Map<String, Map<String, InboxPlaylistMatch>>> =
        dao.observeListedPlaylistMatches()
            .map { rows ->
                rows.mapNotNull(InboxPlaylistMatchCodec::fromRow)
                    .groupBy { it.entryId }
                    .mapValues { (_, list) -> list.associateBy { it.profileId } }
            }
            .distinctUntilChanged()

    fun observePlaylistMatches(entryId: String): Flow<Map<String, InboxPlaylistMatch>> =
        dao.observePlaylistMatches(entryId)
            .map { rows -> rows.mapNotNull(InboxPlaylistMatchCodec::fromRow).associateBy { it.profileId } }
            .distinctUntilChanged()

    suspend fun playlistMatch(entryId: String, profileId: String): InboxPlaylistMatch? =
        dao.playlistMatch(entryId, profileId)?.let(InboxPlaylistMatchCodec::fromRow)

    /**
     * Keeps what a run found, with the songs replaced or taken out by hand meanwhile as they are now. Returns it as
     * kept; null when there is no such entry any more.
     */
    suspend fun savePlaylistMatch(match: InboxPlaylistMatch): InboxPlaylistMatch? = database.withTransaction {
        if (dao.byId(match.entryId) == null) return@withTransaction null
        val byHand = playlistMatch(match.entryId, match.profileId)?.tracks.orEmpty()
            .filter { it.isRemoved || it.status == InboxPlaylistTrackMatch.STATUS_PICKED }
            .associateBy { it.position }
        val kept = match.copy(tracks = (match.tracks.associateBy { it.position } + byHand).values.sortedBy { it.position })
        dao.upsertPlaylistMatch(InboxPlaylistMatchCodec.toRow(kept))
        kept
    }

    /** Replaces the song at [position] for [profileId] with a manually searched [track]. */
    suspend fun replacePlaylistTrack(
        entryId: String,
        profileId: String,
        provider: String,
        position: Int,
        track: com.gpo.yoin.data.model.Track,
    ) = database.withTransaction {
        val playlist = dao.playlist(entryId)?.let(InboxPlaylistCodec::fromRow) ?: return@withTransaction
        val existing = dao.playlistMatch(entryId, profileId)?.let(InboxPlaylistMatchCodec::fromRow)
        val map = linkedMapOf<Int, InboxPlaylistTrackMatch>()
        existing?.tracks?.forEach { map[it.position] = it }
        map[position] = InboxPlaylistTrackMatch.fromTrack(position, track, InboxPlaylistTrackMatch.STATUS_PICKED)
        val total = existing?.totalTracks ?: playlist.tracks.size
        val checked = maxOf(existing?.checkedCount ?: 0, position + 1).coerceAtMost(total)
        val next = InboxPlaylistMatch(
            entryId = entryId,
            profileId = profileId,
            provider = existing?.provider ?: provider,
            checkedCount = checked,
            totalTracks = total,
            tracks = map.values.sortedBy { it.position },
            completed = existing?.completed ?: (checked >= total),
            updatedAt = clock(),
        )
        dao.upsertPlaylistMatch(InboxPlaylistMatchCodec.toRow(next))
    }

    /** Marks the song at [position] removed for [profileId] (e.g. an unmatched track dropped by the user). */
    suspend fun removePlaylistTrack(
        entryId: String,
        profileId: String,
        provider: String,
        position: Int,
    ) = database.withTransaction {
        val playlist = dao.playlist(entryId)?.let(InboxPlaylistCodec::fromRow) ?: return@withTransaction
        val existing = dao.playlistMatch(entryId, profileId)?.let(InboxPlaylistMatchCodec::fromRow)
        val map = linkedMapOf<Int, InboxPlaylistTrackMatch>()
        existing?.tracks?.forEach { map[it.position] = it }
        map[position] = InboxPlaylistTrackMatch(position = position, status = InboxPlaylistTrackMatch.STATUS_REMOVED)
        val total = existing?.totalTracks ?: playlist.tracks.size
        val checked = maxOf(existing?.checkedCount ?: 0, position + 1).coerceAtMost(total)
        val next = InboxPlaylistMatch(
            entryId = entryId,
            profileId = profileId,
            provider = existing?.provider ?: provider,
            checkedCount = checked,
            totalTracks = total,
            tracks = map.values.sortedBy { it.position },
            completed = existing?.completed ?: (checked >= total),
            updatedAt = clock(),
        )
        dao.upsertPlaylistMatch(InboxPlaylistMatchCodec.toRow(next))
    }

    // ── An entry's own audio (Inbox phase 2) ───────────────────────────────────────────────────────

    /** The listed entries' own audio, by entry id. */
    val originals: Flow<Map<String, InboxOriginal>> = dao.observeListedOriginals()
        .map { rows -> rows.mapNotNull(InboxOriginalCodec::fromRow).associateBy { it.entryId } }
        .distinctUntilChanged()

    suspend fun original(entryId: String): InboxOriginal? = dao.original(entryId)?.let(InboxOriginalCodec::fromRow)

    fun observeOriginal(entryId: String): Flow<InboxOriginal?> =
        dao.observeOriginal(entryId).map { row -> row?.let(InboxOriginalCodec::fromRow) }.distinctUntilChanged()

    /**
     * [draft] added as any add is ([add]: the same thing again is the same entry, brought to the top), carrying
     * [original] (built for the entry's id) and, for several tracks, [songs] kept as its playlist. One transaction.
     */
    suspend fun keepWithOriginal(
        draft: InboxDraft,
        original: (entryId: String, now: Long) -> InboxOriginal,
        songs: List<InboxPlaylistTrack>? = null,
    ): InboxAddResult = database.withTransaction {
        val result = add(draft)
        val now = clock()
        dao.upsertOriginal(InboxOriginalCodec.toRow(original(result.entryId, now)))
        songs?.let { replaceOriginalSongs(result.entryId, it, now) }
        result
    }

    /** A kept link read as a share at last ([fillLink]), carrying [original] and its [songs]. */
    suspend fun fillWithOriginal(
        id: String,
        draft: InboxDraft,
        original: (entryId: String, now: Long) -> InboxOriginal,
        songs: List<InboxPlaylistTrack>? = null,
    ): InboxLinkFilled? = database.withTransaction {
        val filled = fillLink(id, draft) ?: return@withTransaction null
        val now = clock()
        dao.upsertOriginal(InboxOriginalCodec.toRow(original(filled.entryId, now)))
        songs?.let { replaceOriginalSongs(filled.entryId, it, now) }
        filled
    }

    /**
     * Keeps [songs] as [entryId]'s playlist. When they differ from the songs it had (another share with the same
     * title and artist line joined this entry), each account's matches are dropped: they're by position, so the old
     * ones would play and save the previous share's songs, and matching (enqueued after) only fills what's unchecked.
     */
    private suspend fun replaceOriginalSongs(entryId: String, songs: List<InboxPlaylistTrack>, now: Long) {
        val before = dao.playlist(entryId)?.let(InboxPlaylistCodec::fromRow)?.tracks
        if (before != null && before != songs) dao.deletePlaylistMatches(entryId)
        dao.upsertPlaylist(InboxPlaylistCodec.originalRow(entryId, songs, now))
    }

    /** A share read again: its tracks (fresh tokens) and cover, and it plays again. */
    suspend fun refreshOriginal(original: InboxOriginal) = database.withTransaction {
        if (dao.byId(original.entryId) == null) return@withTransaction
        dao.upsertOriginal(InboxOriginalCodec.toRow(original.copy(expired = false)))
    }

    /** The share answered "not found" or "expired": its rows read 已失效 until it plays again. */
    suspend fun markOriginalExpired(entryId: String) = dao.setOriginalExpired(entryId, clock())

    suspend fun deleteOriginal(entryId: String) = dao.deleteOriginal(entryId)

    /** Every entry's own audio with its entry as it is now (null: the entry is gone), for the file sweep. */
    suspend fun originalsWithEntries(): List<Pair<InboxOriginal, InboxEntryRow?>> =
        dao.originals().mapNotNull { row -> InboxOriginalCodec.fromRow(row)?.let { it to dao.byId(row.entryId) } }

    /**
     * 改名: [id] now reads [title] by [artist] (a file shared in with no tags, or wrong ones). What its accounts had
     * found goes (it is looked for again under the new name). When another entry already has that name, this one
     * keeps a key of its own rather than merging.
     */
    suspend fun rename(id: String, title: String, artist: String): Boolean = database.withTransaction {
        val row = dao.byId(id) ?: return@withTransaction false
        val newTitle = title.trim().ifEmpty { return@withTransaction false }
        val newArtist = artist.trim()
        if (newTitle == row.title && newArtist == row.artist) return@withTransaction true
        val key = InboxDedupe.key(InboxKind.of(row.kind), newTitle, newArtist)
        val taken = dao.byDedupeKey(key)?.takeIf { it.id != id } != null
        dao.upsert(
            row.copy(
                title = newTitle,
                artist = newArtist,
                dedupeKey = if (taken) "$key|$id" else key,
                updatedAt = clock(),
            ),
        )
        dao.deleteMatches(id)
        dao.deletePlaylistMatches(id)
        true
    }

    // ── Screenshots and photos (YOI-97) ─────────────────────────────────────────────────────────────

    /** The listed entries' pictures, by entry id. */
    val images: Flow<Map<String, InboxPictures>> = dao.observeListedImages().byEntry()

    /** The archived entries' (YOI-226: an archived entry keeps its pictures, and comes back with them). */
    val archivedImages: Flow<Map<String, InboxPictures>> = dao.observeArchivedImages().byEntry()

    private fun Flow<List<InboxImageRow>>.byEntry(): Flow<Map<String, InboxPictures>> =
        map { rows -> rows.groupBy { it.entryId }.mapValues { (_, own) -> InboxPictures(own) } }.distinctUntilChanged()

    /** The picture [id]. */
    suspend fun image(id: String): InboxImageRow? = dao.image(id)

    /** [entryId]'s pictures; none when it has none. */
    suspend fun pictures(entryId: String): InboxPictures = InboxPictures(dao.imagesOf(entryId))

    fun observePictures(entryId: String): Flow<InboxPictures> =
        dao.observeImagesOf(entryId).map(::InboxPictures).distinctUntilChanged()

    /** One picture kept as an entry ([keepImages]). */
    suspend fun keepImage(
        hash: String,
        origin: InboxOrigin,
        appName: String?,
        image: (entryId: String) -> InboxImageRow,
        copyExists: (InboxImageRow) -> Boolean,
    ): InboxImageKept = keepImages(listOf(InboxNewPicture(hash, image)), origin, appName, copyExists)

    /**
     * Keeps [pictures], shared or picked together, as one image entry on top of the list, in their order, each of them
     * once. The same ones again are the same entry brought to the top, and so are some of one that is listed: it holds
     * them all already. When a copy is still there (its entry was listed, or left only lately) that copy and what was read
     * off it stay and the new row isn't used. Otherwise it is a new entry, whatever others hold of them: those stay as they
     * are, and what they have read isn't read again ([InboxImageRow.readAs]). The cap applies as for any add.
     */
    suspend fun keepImages(
        pictures: List<InboxNewPicture>,
        origin: InboxOrigin,
        appName: String?,
        copyExists: (InboxImageRow) -> Boolean,
    ): InboxImageKept = database.withTransaction {
        val now = clock()
        val hashes = pictures.map { it.hash }.distinct()
        val existing = dao.byDedupeKey(imageKey(hashes)) ?: listedWith(hashes)
        val id = existing?.id ?: newId()
        dao.upsert(
            existing?.copy(origin = origin.token, originService = appName, state = InboxEntryRow.STATE_INBOX, listedAt = now, updatedAt = now) ?: InboxEntryRow(
                id = id,
                kind = InboxKind.Image.token,
                title = "",
                artist = "",
                album = null,
                artworkUrl = null,
                coverKey = null,
                coverProfileId = null,
                isrc = null,
                upc = null,
                durationSec = null,
                origin = origin.token,
                originService = appName,
                originProvider = null,
                originId = null,
                dedupeKey = imageKey(hashes),
                state = InboxEntryRow.STATE_INBOX,
                addedAt = now,
                listedAt = now,
                updatedAt = now,
            ),
        )
        putImages(id, pictures, copyExists)
        InboxImageKept(
            result = InboxAddResult(entryId = id, created = existing == null, previous = existing, evicted = evictOverflow(now)),
            pictures = InboxPictures(dao.imagesOf(id)).shown.associateBy { it.contentHash },
        )
    }

    /** 添加图片: [pictures] after the ones [entryId] has; one it has already isn't there twice. Null when it isn't listed. */
    suspend fun addImages(
        entryId: String,
        pictures: List<InboxNewPicture>,
        copyExists: (InboxImageRow) -> Boolean,
    ): InboxImagesAdded? = database.withTransaction {
        if (dao.byId(entryId)?.state != InboxEntryRow.STATE_INBOX) return@withTransaction null
        val fresh = putImages(entryId, pictures, copyExists)
        rekeyImages(entryId)
        InboxImagesAdded(InboxPictures(dao.imagesOf(entryId)).shown.associateBy { it.contentHash }, fresh)
    }

    /** The hashes of the ones that weren't there. */
    private suspend fun putImages(entryId: String, pictures: List<InboxNewPicture>, copyExists: (InboxImageRow) -> Boolean): Set<String> {
        val before = dao.imagesOf(entryId)
        var end = before.maxOfOrNull { it.position } ?: -1
        val fresh = LinkedHashSet<String>()
        pictures.distinctBy { it.hash }.forEach { new ->
            val there = before.firstOrNull { it.contentHash == new.hash }
            when {
                there == null -> {
                    val read = dao.imagesByHash(new.hash).firstOrNull { it.readAt != null }
                    dao.upsertImage(new.row(entryId).copy(position = ++end).readAs(read))
                    fresh += new.hash
                }
                !copyExists(there) -> {
                    // Everything known of it holds for the new copy.
                    dao.upsertImage(there.withFileOf(new.row(entryId)))
                    if (there.takenOutAt != null) fresh += new.hash
                }
                there.takenOutAt != null -> {
                    dao.setImageTakenOut(there.id, null)
                    fresh += new.hash
                }
            }
        }
        return fresh
    }

    /** This picture, its copy gone, with the copy [other] brings: it shows, and is read now if it couldn't be without. */
    private fun InboxImageRow.withFileOf(other: InboxImageRow) = copy(
        filePath = other.filePath,
        mimeType = other.mimeType,
        width = other.width,
        height = other.height,
        sizeBytes = other.sizeBytes,
        textState = if (textState == InboxImageRow.TEXT_FAILED) InboxImageRow.TEXT_PENDING else textState,
        takenOutAt = null,
    )

    /** The listed entry that holds every one of [hashes], the newest of several. */
    private suspend fun listedWith(hashes: List<String>): InboxEntryRow? {
        val holding = hashes.map { hash -> dao.imagesByHash(hash).mapTo(HashSet()) { it.entryId } }.ifEmpty { return null }
        return holding.reduce { all, own -> all.apply { retainAll(own) } }
            .mapNotNull { dao.byId(it) }.filter { it.state == InboxEntryRow.STATE_INBOX }.maxByOrNull { it.listedAt }
    }

    /** What the same pictures are found by, in whatever order they come. */
    private fun imageKey(hashes: List<String>) = "${InboxKind.Image.token}|${hashes.sorted().joinToString("+")}"

    /** The entry's pictures are others now: it is found by these. Another entry with just the same ones keeps its key. */
    private suspend fun rekeyImages(entryId: String) {
        val row = dao.byId(entryId) ?: return
        val hashes = InboxPictures(dao.imagesOf(entryId)).shown.map { it.contentHash }.ifEmpty { return }
        val key = imageKey(hashes)
        val taken = dao.byDedupeKey(key)?.takeIf { it.id != entryId } != null
        dao.upsert(row.copy(dedupeKey = if (taken) "$key|$entryId" else key, updatedAt = clock()))
    }

    /**
     * The picture [id] taken out of its entry, or [back] in its place. Until its row goes ([deleteImage]) nothing of it is
     * lost: only it doesn't show, and neither do its songs, but for those put on the list by hand ([InboxPictures.songs]).
     */
    suspend fun takeOutImage(id: String, back: Boolean = false): Boolean = database.withTransaction {
        val image = dao.image(id) ?: return@withTransaction false
        if ((image.takenOutAt == null) == back) return@withTransaction false
        dao.setImageTakenOut(id, if (back) null else clock())
        rekeyImages(image.entryId)
        true
    }

    suspend fun imagesToWork(): List<InboxImageRow> = dao.listedImagesToWork()

    /** Reads that failed or waited for the text recognizers are tried again. */
    suspend fun retryFailedImages() = dao.retryFailedImages()

    /** Reads that waited for the text recognizers are tried again (more of them are here now). */
    suspend fun retryWaitingImages() = dao.retryWaitingImages()

    /** [entryId]'s pictures read again if their last read failed or waited; true when one will be. */
    suspend fun retryImages(entryId: String): Boolean = dao.retryImages(entryId) > 0

    /** [songsJson]: the songs that outlive a new reading. */
    suspend fun setImageText(id: String, state: String, text: String?, linesJson: String?, songsJson: String? = null) =
        dao.setImageText(id, state, text, linesJson, clock(), songsJson)

    suspend fun setImageSongs(id: String, songsJson: String?) =
        dao.setImageSongs(id, InboxImageRow.SONGS_CHECKED, songsJson, clock())

    /** The songs changed one by one: a look-up of all of them still to come stays to come. */
    suspend fun setImageSongsOnly(id: String, songsJson: String?) = dao.setImageSongsOnly(id, songsJson)

    /** The names picked out, not looked for: no account could be asked ([InboxImageRow.SONGS_UNREACHED]). */
    suspend fun setImageUnreached(id: String, songsJson: String?) =
        dao.setImageSongs(id, InboxImageRow.SONGS_UNREACHED, songsJson, clock())

    /**
     * The names picked out of the text and who did ([com.gpo.yoin.data.inbox.image.NamesBy.code]), kept so a look-up
     * that failed is tried again without asking a model again.
     */
    suspend fun setImageNames(id: String, namesBy: String?, namesJson: String?) = dao.setImageNames(id, namesBy, namesJson)

    /** Every look-up no account answered, tried again; true when there was one. */
    suspend fun retryUnreachedImages(): Boolean = dao.retryUnreachedImages() > 0

    /** [entryId]'s look-up, tried again if no account answered it; true when it was. */
    suspend fun retryUnreachedImages(entryId: String): Boolean = dao.retryUnreachedImages(entryId) > 0

    /** 再找一次: the names on [entryId]'s pictures looked for again; true when the words of one are read. */
    suspend fun lookAgainImages(entryId: String): Boolean = dao.lookAgainImages(entryId) > 0

    /** 清除识别结果: what was read and found goes but for [songsJson]; it is read again only when asked ([rereadImage]). */
    suspend fun clearImageReading(id: String, songsJson: String? = null) =
        dao.clearImageReading(id, InboxImageRow.TEXT_CLEARED, songsJson)

    /** Read again from the start (重新识别, or a read that failed); [songsJson] stays meanwhile. */
    suspend fun rereadImage(id: String, songsJson: String? = null) =
        dao.clearImageReading(id, InboxImageRow.TEXT_PENDING, songsJson)

    /** Every image with its entry as it is now (null: the entry is gone), for the file sweep. */
    suspend fun imagesWithEntries(): List<Pair<InboxImageRow, InboxEntryRow?>> =
        dao.images().map { it to dao.byId(it.entryId) }

    /** The picture [id]'s row goes. */
    suspend fun deleteImage(id: String) = dao.deleteImage(id)

    // ── What was copied in another app and brought back to the pictures (YOI-226) ───────────────────────

    /** The texts and links brought back to [entryId]'s pictures, the oldest first. */
    fun observeCopied(entryId: String): Flow<List<InboxCopiedRow>> = dao.observeCopied(entryId).distinctUntilChanged()

    suspend fun copiedOf(entryId: String): List<InboxCopiedRow> = dao.copiedOf(entryId)

    suspend fun copied(id: String): InboxCopiedRow? = dao.copied(id)

    suspend fun entriesWithCopiedLinks(): List<String> = dao.entriesWithCopied(InboxCopiedRow.LINK)

    /** Nothing when the entry's pictures have gone meanwhile. */
    suspend fun keepCopied(entryId: String, rows: List<InboxCopiedRow>) = database.withTransaction {
        if (rows.isNotEmpty() && dao.imagesOf(entryId).isNotEmpty()) dao.upsertCopied(rows)
    }

    suspend fun setCopiedContent(id: String, contentJson: String) = dao.setCopiedContent(id, contentJson)

    suspend fun deleteCopied(ids: List<String>) = dao.deleteCopied(ids)

    /** Listed entries kept from a link whose title isn't read yet, oldest first. */
    suspend fun pendingLinks(): List<InboxEntry> = dao.listedPendingLinks().map { it.toEntry() }

    private fun pendingKey(url: String) = "link|$url"

    /** Rolls the oldest listed entries off until the list fits the cap; returns them as they were. */
    private suspend fun evictOverflow(now: Long): List<InboxEntryRow> {
        val limit = limit() ?: return emptyList()
        val listed = dao.listedOldestFirst()
        var load = listed.sumOf { InboxCapacity.weightOf(InboxKind.of(it.kind)) }
        val evicted = ArrayList<InboxEntryRow>()
        for (row in listed) {
            if (load <= limit) break
            dao.setState(row.id, InboxEntryRow.STATE_EVICTED, now)
            evicted += row
            load -= InboxCapacity.weightOf(InboxKind.of(row.kind))
        }
        return evicted
    }

    suspend fun undo(result: InboxAddResult) = database.withTransaction {
        // Deleted just before it was added again: undone, it is deleted for good.
        if (result.created || result.previous?.state == InboxEntryRow.STATE_DELETED) {
            dao.deleteMatches(result.entryId)
            dao.deleteOriginal(result.entryId)
            dao.deleteImagesOf(result.entryId)
            dao.deletePlaylist(result.entryId)
            dao.deletePlaylistMatches(result.entryId)
            dao.delete(result.entryId)
        } else {
            result.previous?.let { dao.upsert(it.keepingWhatWasRead(dao.byId(it.id))) }
        }
        result.evicted.forEach { dao.upsert(it) }
    }

    /**
     * This row, put back by an Undo. A link not read yet when it was kept again and read since ([now]) keeps what it
     * names: only its place, and how it came in, go back.
     */
    private fun InboxEntryRow.keepingWhatWasRead(now: InboxEntryRow?): InboxEntryRow =
        if (title.isNotBlank() || now == null || now.title.isBlank()) {
            this
        } else {
            now.copy(state = state, origin = origin, originService = originService, listedAt = listedAt, updatedAt = updatedAt)
        }

    suspend fun markInLibrary(id: String) = dao.setState(id, InboxEntryRow.STATE_LIBRARY, clock())

    /** Back in the list where it was (a library write that failed). */
    suspend fun restore(id: String) = database.withTransaction {
        dao.setState(id, InboxEntryRow.STATE_INBOX, clock())
        evictOverflow(clock())
    }

    suspend fun saveMatch(entryId: String, profileId: String, match: InboxMatch) = database.withTransaction {
        if (dao.byId(entryId) == null) return@withTransaction
        dao.upsertMatch(match.toRow(entryId, profileId, clock()))
    }

    suspend fun matches(entryId: String): Map<String, InboxMatch> =
        dao.matches(entryId).associate { it.profileId to it.toMatch() }

    /** Fills a cover in when an entry had none it could show (a match found one). */
    suspend fun fillArtwork(entryId: String, artworkUrl: String) = database.withTransaction {
        val row = dao.byId(entryId) ?: return@withTransaction
        if (row.artworkUrl == null) dao.upsert(row.copy(artworkUrl = artworkUrl))
    }

    /** Drops what accounts since removed had matched. */
    suspend fun forgetProfilesExcept(profileIds: List<String>) {
        dao.deleteMatchesOfOtherProfiles(profileIds)
        dao.deletePlaylistMatchesOfOtherProfiles(profileIds)
    }

    /**
     * Entries first found on [date]'s month-day in an earlier year, in [zone] (Feb 29 finds show on a common
     * year's Feb 28), the most recent year first.
     */
    suspend fun findsOn(date: LocalDate, zone: ZoneId): List<InboxFind> {
        val leapFallback = date.monthValue == 2 && date.dayOfMonth == 28 && !date.isLeapYear
        return dao.all().filter { it.title.isNotBlank() && it.state != InboxEntryRow.STATE_DELETED }.mapNotNull { row ->
            val found = Instant.ofEpochMilli(row.addedAt).atZone(zone).toLocalDate()
            val sameDay = found.monthValue == date.monthValue &&
                (found.dayOfMonth == date.dayOfMonth || (leapFallback && found.dayOfMonth == 29))
            if (!sameDay || found.year >= date.year) null else InboxFind(row.toEntry(), date.year - found.year)
        }.sortedBy { it.yearsAgo }
    }
}
