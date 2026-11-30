package com.gpo.yoin.data.album

import com.gpo.yoin.data.local.AlbumAboutEntryDao
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumMemoryTitleDao
import com.gpo.yoin.data.local.AlbumNoteDao
import com.gpo.yoin.data.local.AlbumPlayStats
import com.gpo.yoin.data.local.LocalRatingDao
import com.gpo.yoin.data.local.MemoryCopyCache
import com.gpo.yoin.data.local.MemoryCopyCacheDao
import com.gpo.yoin.data.local.PlayHistoryDao
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.SongNoteDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.albumabout.AlbumAboutContent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/*
 * The album page's second page (the scrapbook) reads everything the listener left on an album: track
 * scores, track notes, the Ask / About rows from Now Playing, per-track play counts and the album's plays.
 * Scores, notes and plays are scoped to the active profile and the track's provider (two profiles on the
 * same server never mix); About rows are shared reference material keyed by normalized title / artist /
 * album, so they are read by album key and matched back to the tracks here.
 *
 * Album notes: an album holds any number again (owner 2026-11-22, notes revamp; it was one, 2026-10-05).
 * The scrapbook reads them all ([AlbumScrapbookData.albumNotes], profile- and provider-scoped like the
 * rest) and, until the stickies are drawn one per note, shows the latest row by updatedAt — the same row
 * the Memories diary shows ([latestAlbumNote]). They are written through YoinRepository.addAlbumNote /
 * editAlbumNoteById (ScrapEdit.NewAlbumNote / AlbumNoteText).
 */

/** What the scrapbook asks about: the album and its tracks in album order, and the copies linked to it. */
data class AlbumScrapbookQuery(
    val albumId: MediaId,
    val albumName: String,
    val tracks: List<AlbumScrapbookTrackKey>,
    /** Album links (owner 2026-11-29): other copies of this release whose records this page shows too. */
    val linked: List<AlbumScrapbookLinked> = emptyList(),
)

/**
 * A copy linked to the album (AlbumLinkStore): its id, name and tracks (the scrapbook reads its records like its
 * own) and [trackMap], which of this album's tracks each of its tracks is (:shared AlbumLinks.mapTracks). A track
 * the map doesn't place keeps its records on its own copy only.
 */
data class AlbumScrapbookLinked(
    val albumId: MediaId,
    val albumName: String,
    val tracks: List<AlbumScrapbookTrackKey>,
    val trackMap: Map<MediaId, MediaId>,
) {
    fun asQuery() = AlbumScrapbookQuery(albumId = albumId, albumName = albumName, tracks = tracks)
}

/** One track as the About table knows it: its id plus the display title / artist its rows were keyed by. */
data class AlbumScrapbookTrackKey(
    val id: MediaId,
    val title: String,
    val artist: String,
)

data class AlbumScrapbookData(
    /** Track scores 0–10, rated tracks only (a stored 0 is "not rated"). */
    val ratings: Map<MediaId, Float> = emptyMap(),
    /** Non-blank notes per track, in timeline order ([timelineOrder]). */
    val notes: Map<MediaId, List<AlbumScrapbookNote>> = emptyMap(),
    /** Ask / About rows matched back to the tracks. */
    val about: Map<MediaId, AlbumScrapbookAbout> = emptyMap(),
    /** Plays in Yoin per track; unplayed tracks are absent. */
    val playCounts: Map<MediaId, Int> = emptyMap(),
    val plays: AlbumScrapbookPlays = AlbumScrapbookPlays(),
    /** The Memories AI title, only when Memories already generated it (never generated from here). */
    val memoryTitle: String? = null,
    /** The user's own name for the album's Memory (album_memory_titles); beats [memoryTitle]. */
    val memoryTitleUser: String? = null,
    /** The album note the opening's sticky shows: the latest by updatedAt, if any. */
    val albumNote: AlbumScrapbookAlbumNote? = null,
    /** Every non-blank album note, oldest first (by createdAt). */
    val albumNotes: List<AlbumScrapbookAlbumNote> = emptyList(),
    /** The album's own About (credits line + editorial card), per album identity. */
    val albumAbout: AlbumAboutContent = AlbumAboutContent.None,
    /**
     * This album itself (before any linked copy) holds something of the listener's: a score, a note, an album
     * note, a question asked or a play. The link hint only asks on an album without.
     */
    val ownHasRecords: Boolean = false,
    /** The linked copies whose records are merged in ([mergeLinkedScrapbook]); empty when unlinked. */
    val linked: List<MediaId> = emptyList(),
) {
    companion object {
        val Empty = AlbumScrapbookData()
    }
}

data class AlbumScrapbookNote(
    val id: String,
    val content: String,
    val positionMs: Long?,
    val createdAt: Long,
)

data class AlbumScrapbookAbout(
    /** Questions asked in Now Playing or on page 2, and the listener's own entries; newest first. */
    val asks: List<AlbumScrapbookAsk> = emptyList(),
    /** Non-blank canonical facts in [SongAboutEntry.CANONICAL_ORDER] (the "review" paragraph included). */
    val facts: List<AlbumScrapbookFact> = emptyList(),
)

/** One of the album's own notes (the opening's sticky). */
data class AlbumScrapbookAlbumNote(
    val id: String,
    /** Trimmed, never blank. */
    val content: String,
    val updatedAt: Long,
    val createdAt: Long = updatedAt,
)

data class AlbumScrapbookAsk(
    /** The listener's words: the question asked, or the heading of their own entry ([own]). */
    val question: String,
    /** Gemini's short heading for the answer; null on the listener's own entries. */
    val title: String?,
    val answer: String,
    /** The row it came from, for editing it on page 2; null in previews and tests. */
    val ref: AlbumScrapbookAboutRef? = null,
    /** Written by the listener (`SongAboutEntry.KIND_OWN`), not Gemini: nothing to regenerate. */
    val own: Boolean = false,
)

data class AlbumScrapbookFact(
    /** One of the `SongAboutEntry.CANON_*` keys. */
    val key: String,
    val value: String,
    val ref: AlbumScrapbookAboutRef? = null,
)

/**
 * The primary key of one `song_about_entries` row. Page 2 edits AI text in place and "deletes" it by
 * blanking the answer: deletes never sync (`SongAboutSyncAdapter`), a blank answer does, and every
 * reader already hides a blank row — so a removed answer stays removed on the other devices too.
 */
data class AlbumScrapbookAboutRef(
    val titleKey: String,
    val artistKey: String,
    val albumKey: String,
    val kind: String,
    val entryKey: String,
)

data class AlbumScrapbookPlays(
    val count: Int = 0,
    val firstPlayedAt: Long? = null,
    val lastPlayedAt: Long? = null,
)

/** The album page's read of the scrapbook data; live (re-emits when a score, note, question or play lands). */
fun interface AlbumScrapbookSource {
    fun observe(query: AlbumScrapbookQuery): Flow<AlbumScrapbookData>

    companion object {
        /** No data at all (previews, hosts without a database). */
        val None = AlbumScrapbookSource { flowOf(AlbumScrapbookData.Empty) }

        fun from(database: YoinDatabase, activeProfileId: Flow<String?>): AlbumScrapbookSource =
            RoomAlbumScrapbookSource(
                activeProfileId = activeProfileId,
                ratingDao = database.localRatingDao(),
                noteDao = database.songNoteDao(),
                aboutDao = database.songAboutEntryDao(),
                playHistoryDao = database.playHistoryDao(),
                memoryCopyCacheDao = database.memoryCopyCacheDao(),
                albumNoteDao = database.albumNoteDao(),
                memoryTitleDao = database.albumMemoryTitleDao(),
                albumAboutDao = database.albumAboutEntryDao(),
            )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RoomAlbumScrapbookSource(
    private val activeProfileId: Flow<String?>,
    private val ratingDao: LocalRatingDao,
    private val noteDao: SongNoteDao,
    private val aboutDao: SongAboutEntryDao,
    private val playHistoryDao: PlayHistoryDao,
    private val memoryCopyCacheDao: MemoryCopyCacheDao,
    private val albumNoteDao: AlbumNoteDao,
    private val memoryTitleDao: AlbumMemoryTitleDao? = null,
    private val albumAboutDao: AlbumAboutEntryDao? = null,
) : AlbumScrapbookSource {

    override fun observe(query: AlbumScrapbookQuery): Flow<AlbumScrapbookData> =
        activeProfileId
            .distinctUntilChanged()
            .flatMapLatest { profileId ->
                when {
                    profileId.isNullOrBlank() -> flowOf(AlbumScrapbookData.Empty)
                    query.linked.isEmpty() -> observeFor(profileId, query)
                    // Each linked copy is read like the album itself, then laid onto its tracks.
                    else -> combine(
                        listOf(observeFor(profileId, query)) + query.linked.map { observeFor(profileId, it.asQuery()) },
                    ) { reads -> mergeLinkedScrapbook(reads.first(), query.linked.zip(reads.drop(1))) }
                }
            }
            .distinctUntilChanged()

    private fun observeFor(profileId: String, query: AlbumScrapbookQuery): Flow<AlbumScrapbookData> {
        // One query per provider: a track's scores, notes and plays live under its own provider.
        val byProvider = query.tracks.map { it.id }.distinct().groupBy(MediaId::provider)
        val ratings = byProvider.flatCombine { provider, ids ->
            ratingDao.observeRatings(ids, provider, profileId).map { rows ->
                rows.mapNotNull { row -> row.rating?.let { MediaId(row.provider, row.songId) to it } }
            }
        }
        val notes = byProvider.flatCombine { provider, ids ->
            noteDao.observeForTracks(ids, provider, profileId).map { rows -> rows.mapNotNull { it.toKeyed() } }
        }
        val counts = byProvider.flatCombine { provider, ids ->
            playHistoryDao.observeSongPlayCounts(ids, provider, profileId).map { rows ->
                rows.map { MediaId(provider, it.songId) to it.playCount }
            }
        }
        val about = aboutDao.observeByAlbum(SongAboutEntry.normalize(query.albumName))
            .map { rows -> matchAboutToTracks(rows, query.tracks) }
        val plays = playHistoryDao
            .observeAlbumPlayStats(query.albumId.rawId, query.albumId.provider, profileId)
            .map(AlbumPlayStats::toPlays)
        val memoryTitle = flow {
            emit(
                runCatching {
                    memoryCopyCacheDao.get(
                        profileId = profileId,
                        provider = query.albumId.provider,
                        entityType = MemoryCopyCache.ENTITY_ALBUM,
                        entityId = query.albumId.rawId,
                    )?.title?.takeIf(String::isNotBlank)
                }.getOrNull(),
            )
        }
        val albumNotes = albumNoteDao
            .observeForAlbum(query.albumId.rawId, query.albumId.provider, profileId)
            .map { rows -> latestAlbumNote(rows) to albumNoteList(rows) }
        // Live: a rename on page 2 or in Memories shows at once.
        val userTitle = memoryTitleDao
            ?.observe(profileId, query.albumId.provider, query.albumId.rawId)
            ?.map { row -> row?.title?.takeIf(String::isNotBlank) }
            ?: flowOf(null)
        val titles = combine(memoryTitle, userTitle) { ai, user -> ai to user }
        val perTrack = combine(ratings, notes, counts) { r, n, c -> Triple(r, n, c) }
        // The album's own About is keyed by its identity, not the track metadata the song rows use.
        val albumAbout = albumAboutDao
            ?.observe(query.albumId.provider, query.albumId.rawId)
            ?.map(::albumAboutContent)
            ?: flowOf(AlbumAboutContent.None)
        val aboutBoth = combine(about, albumAbout) { byTrack, album -> byTrack to album }
        return combine(
            perTrack,
            aboutBoth,
            plays,
            titles,
            albumNotes,
        ) { (r, n, c), (byTrack, album), albumPlays, (title, user), (note, notes) ->
            AlbumScrapbookData(
                ratings = r.toMap(),
                notes = n.groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.timelineOrder() },
                about = byTrack,
                playCounts = c.toMap(),
                plays = albumPlays,
                memoryTitle = title,
                memoryTitleUser = user,
                albumNote = note,
                albumNotes = notes,
                albumAbout = album,
            ).let { own -> own.copy(ownHasRecords = own.hasListenerRecords()) }
        }
    }
}

/**
 * Anything of the listener's own here: a score, a note, an album note, a question asked (about a track or the
 * album) or a play. The AI's own About (credits, paragraph, a track's facts) is not the listener's.
 */
internal fun AlbumScrapbookData.hasListenerRecords(): Boolean =
    ratings.isNotEmpty() ||
        notes.values.any { it.isNotEmpty() } ||
        albumNotes.isNotEmpty() ||
        albumNote != null ||
        about.values.any { it.asks.isNotEmpty() } ||
        albumAbout.asks.isNotEmpty() ||
        plays.count > 0 ||
        playCounts.values.any { it > 0 }

/**
 * [own] with the linked copies' records laid on (album links, owner 2026-11-29): each copy's track scores, notes,
 * About and plays on this album's tracks through its [AlbumScrapbookLinked.trackMap] (a score or About this album
 * already has wins; notes and plays add up), its album notes beside this album's (oldest first), its plays in the
 * receipt, its album About and Memory titles where this album has none. Nothing is written: the merge is only
 * what the page shows. [AlbumScrapbookData.ownHasRecords] stays [own]'s.
 */
fun mergeLinkedScrapbook(
    own: AlbumScrapbookData,
    linked: List<Pair<AlbumScrapbookLinked, AlbumScrapbookData>>,
): AlbumScrapbookData {
    if (linked.isEmpty()) return own
    val ratings = own.ratings.toMutableMap()
    val notes = own.notes.mapValues { it.value.toMutableList() }.toMutableMap()
    val about = own.about.toMutableMap()
    val playCounts = own.playCounts.toMutableMap()
    val albumNotes = own.albumNotes.toMutableList()
    var plays = own.plays
    var albumAbout = own.albumAbout
    var memoryTitle = own.memoryTitle
    var memoryTitleUser = own.memoryTitleUser
    linked.forEach { (link, data) ->
        fun here(id: MediaId): MediaId? = link.trackMap[id]
        data.ratings.forEach { (id, score) -> here(id)?.let { ratings.putIfAbsent(it, score) } }
        data.notes.forEach { (id, list) ->
            val target = here(id) ?: return@forEach
            val into = notes.getOrPut(target) { mutableListOf() }
            list.forEach { note -> if (into.none { it.id == note.id }) into += note }
        }
        data.about.forEach { (id, entry) -> here(id)?.let { about.putIfAbsent(it, entry) } }
        data.playCounts.forEach { (id, count) -> here(id)?.let { playCounts[it] = (playCounts[it] ?: 0) + count } }
        data.albumNotes.forEach { note -> if (albumNotes.none { it.id == note.id }) albumNotes += note }
        plays = plays.plus(data.plays)
        if (albumAbout == AlbumAboutContent.None) albumAbout = data.albumAbout
        memoryTitle = memoryTitle ?: data.memoryTitle
        memoryTitleUser = memoryTitleUser ?: data.memoryTitleUser
    }
    val sortedNotes = albumNotes.sortedWith(compareBy({ it.createdAt }, { it.id }))
    return own.copy(
        ratings = ratings,
        notes = notes.mapValues { (_, list) -> list.timelineOrder() },
        about = about,
        playCounts = playCounts,
        plays = plays,
        albumNotes = sortedNotes,
        albumNote = sortedNotes.maxByOrNull { it.updatedAt } ?: own.albumNote,
        albumAbout = albumAbout,
        memoryTitle = memoryTitle,
        memoryTitleUser = memoryTitleUser,
        linked = linked.map { it.first.albumId },
    )
}

private fun AlbumScrapbookPlays.plus(other: AlbumScrapbookPlays): AlbumScrapbookPlays {
    if (other.count <= 0) return this
    if (count <= 0) return other
    return AlbumScrapbookPlays(
        count = count + other.count,
        firstPlayedAt = listOfNotNull(firstPlayedAt, other.firstPlayedAt).minOrNull(),
        lastPlayedAt = listOfNotNull(lastPlayedAt, other.lastPlayedAt).maxOrNull(),
    )
}

/** The album's non-blank notes, oldest first ([rows] come in the DAO's createdAt order). */
fun albumNoteList(rows: List<AlbumNote>): List<AlbumScrapbookAlbumNote> =
    rows.filter { it.content.isNotBlank() }.map { it.toScrapbookNote() }

private fun AlbumNote.toScrapbookNote() =
    AlbumScrapbookAlbumNote(id = id, content = content.trim(), updatedAt = updatedAt, createdAt = createdAt)

/**
 * The album note the sticky shows: the latest non-blank row by updatedAt. [rows] come in the DAO's createdAt
 * order, so a tie keeps the earlier-created row — the same pick as the Memories diary's `diaryAlbumNotes`.
 */
fun latestAlbumNote(rows: List<AlbumNote>): AlbumScrapbookAlbumNote? =
    rows
        .filter { it.content.isNotBlank() }
        .maxByOrNull(AlbumNote::updatedAt)
        ?.toScrapbookNote()

/** Notes as the scrapbook lists them: anchored ones along the song, then the unanchored by when they were written. */
fun List<AlbumScrapbookNote>.timelineOrder(): List<AlbumScrapbookNote> =
    sortedWith(compareBy<AlbumScrapbookNote>({ it.positionMs == null }, { it.positionMs ?: 0L }, { it.createdAt }))

/**
 * About rows (every row filed under the album's key) matched to [tracks] by normalized title + artist; a
 * row whose artist matches no track falls back to the one track with that title (a featured credit spelt
 * differently). Rows of same-named albums by other artists match nothing and are dropped.
 */
fun matchAboutToTracks(
    rows: List<SongAboutEntry>,
    tracks: List<AlbumScrapbookTrackKey>,
): Map<MediaId, AlbumScrapbookAbout> {
    if (rows.isEmpty() || tracks.isEmpty()) return emptyMap()
    val byTitleArtist = HashMap<Pair<String, String>, MediaId>()
    val byTitle = HashMap<String, MutableList<MediaId>>()
    tracks.forEach { track ->
        val title = SongAboutEntry.normalize(track.title)
        byTitleArtist.putIfAbsent(title to SongAboutEntry.normalize(track.artist), track.id)
        byTitle.getOrPut(title) { mutableListOf() }.add(track.id)
    }
    val matched = rows.mapNotNull { row ->
        val id = byTitleArtist[row.titleKey to row.artistKey]
            ?: byTitle[row.titleKey]?.distinct()?.singleOrNull()
            ?: return@mapNotNull null
        id to row
    }
    return matched.groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.toAbout() }
}

private fun List<SongAboutEntry>.toAbout(): AlbumScrapbookAbout {
    val asks = filter { it.kind != SongAboutEntry.KIND_CANONICAL && it.answerText.isNotBlank() }
        // By when it was first asked: an answer edited (or restored by Undo) on page 2 keeps its place.
        .sortedWith(compareByDescending<SongAboutEntry> { it.createdAt }.thenByDescending { it.updatedAt })
        .map { row ->
            if (row.kind == SongAboutEntry.KIND_OWN) {
                AlbumScrapbookAsk(
                    question = row.titleText?.takeIf(String::isNotBlank) ?: row.entryKey,
                    title = null,
                    answer = row.answerText.trim(),
                    ref = row.aboutRef(),
                    own = true,
                )
            } else {
                AlbumScrapbookAsk(
                    question = row.promptText?.takeIf(String::isNotBlank) ?: row.entryKey,
                    title = row.titleText?.takeIf(String::isNotBlank),
                    answer = row.answerText.trim(),
                    ref = row.aboutRef(),
                )
            }
        }
    val canonical = filter { it.kind == SongAboutEntry.KIND_CANONICAL && it.answerText.isNotBlank() }
        .associateBy { it.entryKey }
    val facts = SongAboutEntry.CANONICAL_ORDER.mapNotNull { key ->
        canonical[key]?.let { AlbumScrapbookFact(key = key, value = it.answerText.trim(), ref = it.aboutRef()) }
    }
    return AlbumScrapbookAbout(asks = asks, facts = facts)
}

/** The row's address for an edit (the page's, Now Playing's long-press). */
fun SongAboutEntry.aboutRef() = AlbumScrapbookAboutRef(
    titleKey = titleKey,
    artistKey = artistKey,
    albumKey = albumKey,
    kind = kind,
    entryKey = entryKey,
)

private fun SongNote.toKeyed(): Pair<MediaId, AlbumScrapbookNote>? {
    val text = content.trim()
    if (text.isEmpty()) return null
    return MediaId(provider, trackId) to AlbumScrapbookNote(
        id = id,
        content = text,
        positionMs = positionMs,
        createdAt = createdAt,
    )
}

private fun AlbumPlayStats.toPlays(): AlbumScrapbookPlays =
    if (playCount <= 0) {
        AlbumScrapbookPlays()
    } else {
        AlbumScrapbookPlays(count = playCount, firstPlayedAt = firstPlayedAt, lastPlayedAt = lastPlayedAt)
    }

/** One flow per provider group, flattened; no groups → one empty emission. */
private fun <T> Map<String, List<MediaId>>.flatCombine(
    query: (provider: String, rawIds: List<String>) -> Flow<List<T>>,
): Flow<List<T>> {
    if (isEmpty()) return flowOf(emptyList())
    val flows = map { (provider, ids) -> query(provider, ids.map(MediaId::rawId)) }
    return if (flows.size == 1) flows.single() else combine(flows) { groups -> groups.flatMap { it } }
}
