package com.gpo.yoin.data.memory

import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.AlbumMemoryTitle
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.LedgerAlbumFactRow
import com.gpo.yoin.data.local.LedgerSongNoteRow
import com.gpo.yoin.data.local.LedgerTrackRatingRow
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.memory.MemoryCopies
import com.gpo.yoin.shared.memory.MemoryCopyDirections
import com.gpo.yoin.shared.memory.MemoryCopyPair
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import kotlinx.coroutines.CancellationException

/*
 * The memory ledger (owner 2026-11-08): every memory the listener has kept, on one timeline, across all
 * their accounts. The pull-down Memories deck deals them one at a time; the ledger is the whole account
 * book: Home's Memories grid and the All Memories page read it. Local only. The entry model
 * (MemoryLedgerEntry, MemoryLedgerAlbum, MemoryLedgerKind) lives in :shared (com.gpo.yoin.shared.memory),
 * where search reads it; this file builds the entries from Room's rows.
 */

/** The album's id in its provider: what opens it. */
val MemoryLedgerAlbum.mediaId: MediaId get() = MediaId(provider, albumId)

data class MemoryLedgerStats(
    /** Albums with any memory. */
    val albums: Int,
    /** Notes and reviews (titles and scores aren't writing you'd count). */
    val writings: Int,
    /** Characters written in them; a CJK character counts as one, like everything else. */
    val characters: Int,
    /** Tracks with a score. */
    val ratedTracks: Int,
    /** The first memory's time; null without any. */
    val firstAt: Long?,
)

/**
 * [sameAlbum] names the album an entry's album counts as: a linked copy counts as its group's album (album links,
 * owner 2026-11-29: one release under two ids is one album), so it maps each album to its group's ledger key
 * ([linkedLedgerKeys]); by default every album is its own.
 */
fun memoryLedgerStats(
    entries: List<MemoryLedgerEntry>,
    sameAlbum: (MemoryLedgerAlbum) -> String = { it.key },
): MemoryLedgerStats {
    val writings = entries.filter {
        it.kind == MemoryLedgerKind.AlbumNote ||
            it.kind == MemoryLedgerKind.SongNote ||
            it.kind == MemoryLedgerKind.Review
    }
    return MemoryLedgerStats(
        albums = entries.mapNotNullTo(HashSet()) { entry -> entry.album?.let(sameAlbum) }.size,
        writings = writings.size,
        characters = writings.sumOf { entry -> entry.text?.let { it.codePointCount(0, it.length) } ?: 0 },
        ratedTracks = entries.count { it.kind == MemoryLedgerKind.TrackRating },
        firstAt = entries.minOfOrNull { it.at },
    )
}

/**
 * Each linked album's ledger key → its group's ([AlbumLinks.canonical]) key, from every account's live
 * [links]; albums in no group are absent. What [memoryLedgerStats]'s `sameAlbum` reads.
 */
fun linkedLedgerKeys(links: List<AlbumLink>): Map<String, String> =
    links.groupBy(AlbumLink::profileId).flatMap { (profileId, rows) ->
        AlbumLinks.canonicalMap(rows.mapNotNull(AlbumLink::toEdge)).map { (album, canonical) ->
            ledgerAlbumKey(profileId, album.provider, album.albumId) to
                ledgerAlbumKey(profileId, canonical.provider, canonical.albumId)
        }
    }.toMap()

/** The ledger's raw rows, as [com.gpo.yoin.data.local.MemoryLedgerDao] reads them. */
data class MemoryLedgerRows(
    val albumNotes: List<AlbumNote> = emptyList(),
    val songNotes: List<LedgerSongNoteRow> = emptyList(),
    val albumRatings: List<AlbumRating> = emptyList(),
    val trackRatings: List<LedgerTrackRatingRow> = emptyList(),
    val titles: List<AlbumMemoryTitle> = emptyList(),
    val albumFacts: List<LedgerAlbumFactRow> = emptyList(),
)

/**
 * A song as its service describes it (a single-track lookup): which album it is on, and its name. What a song
 * note or score needs when Yoin never played the song nor opened its album (a score pulled from the server, or
 * synced from another device).
 */
data class LedgerTrack(
    val title: String?,
    /** Raw album id in the song's provider; null or blank when the service doesn't say. */
    val albumId: String?,
    val albumName: String?,
    val artist: String?,
    val coverKey: String?,
)

/** Name, artist and cover for an album Yoin never played (its cached detail), or null. */
fun interface LedgerAlbumLookup {
    suspend fun find(profileId: String, provider: String, albumId: String): MemoryLedgerAlbum?
}

/** The ledger as read: [all] accounts' entries, newest first, and the [copies] a transfer made among them. */
class MemoryLedgerRead(val all: List<MemoryLedgerEntry>, val copies: List<MemoryCopyPair>) {
    /** What is shown where the accounts are shown together: an original whose copy stands for it is left out. */
    val together: List<MemoryLedgerEntry> = MemoryCopies.together(all, copies)
}

/**
 * [readMemoryLedger] for a page that shows every account together ([MemoryLedgerRead.together]).
 */
suspend fun buildMemoryLedger(
    rows: MemoryLedgerRows,
    profileIds: Set<String>?,
    trackTitle: suspend (album: MemoryLedgerAlbum, songId: String) -> String? = { _, _ -> null },
    lookup: LedgerAlbumLookup = LedgerAlbumLookup { _, _, _ -> null },
    knownTrack: (profileId: String, provider: String, songId: String) -> LedgerTrack? = { _, _, _ -> null },
    copied: MemoryCopyDirections? = null,
): List<MemoryLedgerEntry> = readMemoryLedger(rows, profileIds, trackTitle, lookup, knownTrack, copied).together

/** Which account was copied into which, from every note (for a ledger built from some of them only). */
fun memoryCopyDirections(albumNotes: List<AlbumNote>, songNotes: List<LedgerSongNoteRow>, profileIds: Set<String>): MemoryCopyDirections =
    MemoryCopies.directions(
        albumNotes.filter { it.profileId in profileIds }.map { note ->
            MemoryLedgerEntry(albumNoteEntryId(note.id), MemoryLedgerKind.AlbumNote, note.createdAt, note.profileId, null, text = note.content)
        } + songNotes.filter { it.note.profileId in profileIds }.map { row ->
            MemoryLedgerEntry(
                songNoteEntryId(row.note.id),
                MemoryLedgerKind.SongNote,
                row.note.createdAt,
                row.note.profileId,
                null,
                text = row.note.content,
            )
        },
    )

internal fun songNoteEntryId(noteId: String) = "song-note:$noteId"

internal fun albumNoteEntryId(noteId: String) = "album-note:$noteId"

internal fun reviewEntryId(profileId: String, provider: String, albumId: String) = "review:$profileId|$provider|$albumId"

/**
 * Turns [rows] into entries, newest first. Only accounts in [profileIds] count (a removed account's rows
 * don't); null counts every row. An album's name, artist and cover come from, in order: Yoin's own plays,
 * an album note (which carries the name), then [lookup] (which also fills a missing cover). A song note or track score whose album is
 * unknown keeps a null album; an album entry whose album can't be named at all is left out. [copied]: which account
 * was copied into which, when [rows] are only a part of what says so.
 */
suspend fun readMemoryLedger(
    rows: MemoryLedgerRows,
    profileIds: Set<String>?,
    // A scored song's name Yoin never saw played or noted: from its album's cached tracks.
    trackTitle: suspend (album: MemoryLedgerAlbum, songId: String) -> String? = { _, _ -> null },
    lookup: LedgerAlbumLookup = LedgerAlbumLookup { _, _, _ -> null },
    // A song looked up on its service already (profileId, provider, raw song id): read only, never fetched here.
    knownTrack: (profileId: String, provider: String, songId: String) -> LedgerTrack? = { _, _, _ -> null },
    copied: MemoryCopyDirections? = null,
): MemoryLedgerRead {
    fun counts(profileId: String) = profileIds == null || profileId in profileIds
    val albums = HashMap<String, MemoryLedgerAlbum?>()
    rows.albumFacts.forEach { fact ->
        val id = MediaId.storedRawId(fact.provider, fact.albumId)
        albums[ledgerAlbumKey(fact.profileId, fact.provider, id)] = MemoryLedgerAlbum(
            profileId = fact.profileId,
            provider = fact.provider,
            albumId = id,
            name = fact.albumName,
            artist = fact.artist,
            coverKey = fact.coverArtId?.takeIf { it.isNotBlank() },
        )
    }
    rows.albumNotes.forEach { note ->
        val id = MediaId.storedRawId(note.provider, note.albumId)
        val key = ledgerAlbumKey(note.profileId, note.provider, id)
        if (albums[key] == null && note.albumName.isNotBlank()) {
            albums[key] = MemoryLedgerAlbum(
                note.profileId,
                note.provider,
                id,
                note.albumName,
                note.artist,
                coverKey = null,
            )
        }
    }
    val asked = HashSet<String>()
    suspend fun album(profileId: String, provider: String, storedId: String?): MemoryLedgerAlbum? {
        if (storedId.isNullOrBlank()) return null
        val id = MediaId.storedRawId(provider, storedId)
        val key = ledgerAlbumKey(profileId, provider, id)
        val known = albums[key]
        if (known?.coverKey != null || !asked.add(key)) return known
        // Unknown, or known without a cover: the cached detail may have one (asked once per album).
        val found = try {
            lookup.find(profileId, provider, id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        val merged = when {
            known == null -> found
            found?.coverKey != null -> known.copy(coverKey = found.coverKey)
            else -> known
        }
        albums[key] = merged
        return merged
    }

    // A song's album when nothing local names it: the song's own lookup, its album then known like any other.
    suspend fun songAlbum(profileId: String, provider: String, storedAlbumId: String?, track: LedgerTrack?): MemoryLedgerAlbum? {
        album(profileId, provider, storedAlbumId)?.let { return it }
        val id = track?.albumId?.takeIf { it.isNotBlank() } ?: return null
        album(profileId, provider, id)?.let { return it }
        val name = track.albumName?.takeIf { it.isNotBlank() } ?: return null
        val made = MemoryLedgerAlbum(profileId, provider, id, name, track.artist.orEmpty(), track.coverKey)
        albums[ledgerAlbumKey(profileId, provider, id)] = made
        return made
    }

    val out = ArrayList<MemoryLedgerEntry>()
    // Songs first: a song's lookup may be the only thing that names its album, and the album's own note,
    // score, review and title below must find it named (the list is sorted at the end, so order is free).
    rows.songNotes.filter { counts(it.note.profileId) }.forEach { row ->
        val note = row.note
        val songId = MediaId.storedRawId(note.provider, note.trackId)
        val track = knownTrack(note.profileId, note.provider, songId)
        out += MemoryLedgerEntry(
            id = songNoteEntryId(note.id),
            kind = MemoryLedgerKind.SongNote,
            at = note.createdAt,
            profileId = note.profileId,
            album = songAlbum(note.profileId, note.provider, row.linkedAlbumId, track),
            text = note.content,
            trackTitle = note.title.takeIf { it.isNotBlank() } ?: track?.title?.takeIf { it.isNotBlank() },
            songId = MediaId.storedRawId(note.provider, note.trackId),
            songProvider = note.provider,
            positionMs = note.positionMs,
            editedAt = note.updatedAt,
        )
    }
    rows.trackRatings.filter { counts(it.profileId) }.forEach { row ->
        val score = row.rating ?: return@forEach
        val track = knownTrack(row.profileId, row.provider, MediaId.storedRawId(row.provider, row.songId))
        val album = songAlbum(row.profileId, row.provider, row.linkedAlbumId, track)
        // Which song was scored: two scores on one album must read apart.
        val title = row.title?.takeIf { it.isNotBlank() }
            ?: track?.title?.takeIf { it.isNotBlank() }
            ?: album?.let { known ->
                try {
                    trackTitle(known, MediaId.storedRawId(row.provider, row.songId))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    null
                }
            }?.takeIf { it.isNotBlank() }
        out += MemoryLedgerEntry(
            id = "track-rating:${row.profileId}|${row.provider}|${row.songId}",
            kind = MemoryLedgerKind.TrackRating,
            at = row.updatedAt,
            profileId = row.profileId,
            album = album,
            trackTitle = title,
            songId = MediaId.storedRawId(row.provider, row.songId),
            songProvider = row.provider,
            score = score,
        )
    }
    rows.albumNotes.filter { counts(it.profileId) }.forEach { note ->
        val album = album(note.profileId, note.provider, note.albumId) ?: return@forEach
        out += MemoryLedgerEntry(
            id = albumNoteEntryId(note.id),
            kind = MemoryLedgerKind.AlbumNote,
            at = note.createdAt,
            profileId = note.profileId,
            album = album,
            text = note.content,
            editedAt = note.updatedAt,
        )
    }
    rows.albumRatings.filter { counts(it.profileId) }.forEach { rating ->
        val album = album(rating.profileId, rating.provider, rating.albumId) ?: return@forEach
        val base = "${rating.profileId}|${rating.provider}|${album.albumId}"
        if (rating.rating > 0f) {
            out += MemoryLedgerEntry(
                id = "album-rating:$base",
                kind = MemoryLedgerKind.AlbumRating,
                at = rating.updatedAt,
                profileId = rating.profileId,
                album = album,
                score = rating.rating,
            )
        }
        val review = rating.review?.trim()
        if (!review.isNullOrEmpty()) {
            out += MemoryLedgerEntry(
                id = reviewEntryId(rating.profileId, rating.provider, album.albumId),
                kind = MemoryLedgerKind.Review,
                at = rating.reviewUpdatedAt ?: rating.updatedAt,
                profileId = rating.profileId,
                album = album,
                text = review,
            )
        }
    }
    rows.titles.filter { counts(it.profileId) }.forEach { title ->
        val album = album(title.profileId, title.provider, title.albumId) ?: return@forEach
        out += MemoryLedgerEntry(
            id = "title:${title.profileId}|${title.provider}|${album.albumId}",
            kind = MemoryLedgerKind.Title,
            at = title.updatedAt,
            profileId = title.profileId,
            album = album,
            text = title.title,
        )
    }
    val sorted = out.sortedWith(compareByDescending<MemoryLedgerEntry> { it.at }.thenBy { it.id })
    return MemoryLedgerRead(sorted, if (copied == null) MemoryCopies.pairs(sorted) else MemoryCopies.pairs(sorted, copied))
}
