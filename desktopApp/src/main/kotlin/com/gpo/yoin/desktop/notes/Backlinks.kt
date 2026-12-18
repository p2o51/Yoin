package com.gpo.yoin.desktop.notes

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.itemKey
import com.gpo.yoin.desktop.data.macAlbumId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.sourceOfProvider
import com.gpo.yoin.desktop.data.trackKeyOf
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.notes.NoteBacklinkHit
import com.gpo.yoin.shared.notes.NoteBacklinkKind
import com.gpo.yoin.shared.notes.NoteBacklinkTarget
import com.gpo.yoin.shared.notes.NoteBacklinkWriting
import com.gpo.yoin.shared.notes.NoteBacklinks

/*
 * 被提及 on the desktop (Android AlbumScrapbookNotes' BacklinksSection, NoteCompactEmpty's hint): the Mac's song notes,
 * album notes and reviews as :shared [NoteBacklinks] reads them, every account's (YOI-100: a note written in the
 * Navidrome account can name a Spotify album). The rules (by id, by name, a song's mention counts for its album, a
 * writing on the page itself left out, another account's only where it names this account's item) are :shared's.
 */

/** Where a 被提及 clipping was written, and what opening it needs, in the Mac's ids. */
data class BacklinkPlace(
    val source: DesktopSource,
    /** The song a note is on, the album an album note or review is on (the Mac's id). */
    val macId: String,
    /** A song note's album (the Mac's id), when this Mac knows it. */
    val albumMacId: String?,
    /** The song's or album's name, as the writing (or a play) kept it. */
    val title: String,
    val artist: String?,
    val positionMs: Long?,
    /** The account it was written in (null: one from before accounts were kept). */
    val accountId: String?,
    val coverRef: String? = null,
)

typealias DeskBacklink = NoteBacklinkHit<BacklinkPlace>

/** Names and albums the Mac knows for songs and albums (plays, library rows), to label and open a clipping. */
data class BacklinkLookup(
    /** Track key → (the song's album id on the Mac, its cover ref). */
    val songAlbums: Map<String, Pair<String?, String?>> = emptyMap(),
    /** Album item key → (title, artist, cover ref). */
    val albums: Map<String, Triple<String, String?, String?>> = emptyMap(),
) {
    companion object
}

/** The lookup from this store's plays ([StoreData.plays]): each song's album and cover, each album's name. */
fun BacklinkLookup.Companion.fromPlays(d: StoreData): BacklinkLookup {
    val songs = HashMap<String, Pair<String?, String?>>()
    val albums = HashMap<String, Triple<String, String?, String?>>()
    d.plays.forEach { p ->
        val t = p.track
        val key = trackKeyOf(t.source, t.id)
        if (key !in songs || songs[key]?.first == null) songs[key] = t.albumId to t.coverRef
        val albumId = t.albumId ?: return@forEach
        val name = t.album ?: return@forEach
        albums.putIfAbsent(itemKey(t.source, ItemKind.ALBUM, albumId), Triple(name, t.artist, t.coverRef))
    }
    return BacklinkLookup(songs, albums)
}

/**
 * Every writing on this Mac as the backlink list reads it: song notes ([StoreData.notes]), album notes
 * ([StoreData.albumNotes]) and reviews ([StoreData.albumRatings]). [hereAccountId]: the account the target belongs to; a
 * writing of another account is marked so ([NoteBacklinkWriting.elsewhere]). Ids are Android's, as mentions keep them.
 */
fun backlinkWritings(d: StoreData, hereAccountId: String?, lookup: BacklinkLookup): List<NoteBacklinkWriting<BacklinkPlace>> = buildList {
    fun elsewhere(accountId: String?) = accountId != null && hereAccountId != null && accountId != hereAccountId
    d.notes.forEach { (key, notes) ->
        val source = DesktopSource.entries.firstOrNull { key.startsWith(it.name.lowercase() + ":") } ?: return@forEach
        val macId = key.substringAfter(':')
        val (albumMacId, cover) = lookup.songAlbums[key] ?: (null to null)
        notes.forEach { n ->
            if (n.text.isBlank()) return@forEach
            add(
                NoteBacklinkWriting(
                    NoteBacklinkKind.SongNote, source.provider(), androidSongId(source, macId), albumMacId?.let { androidAlbumId(source, it) },
                    n.text, n.createdAt, elsewhere(n.accountId),
                    BacklinkPlace(source, macId, albumMacId, n.title ?: "", n.artist, n.atMs, n.accountId, cover),
                ),
            )
        }
    }
    d.albumNotes.forEach { (key, notes) ->
        val parts = key.split(':', limit = 3)
        if (parts.size < 3) return@forEach
        val source = DesktopSource.entries.firstOrNull { it.name.lowercase() == parts[0] } ?: return@forEach
        if (parts[1] != ItemKind.ALBUM.name.lowercase()) return@forEach
        val macId = parts[2]
        val known = lookup.albums[key]
        notes.forEach { n ->
            if (n.text.isBlank()) return@forEach
            add(
                NoteBacklinkWriting(
                    NoteBacklinkKind.AlbumNote, source.provider(), androidAlbumId(source, macId), null, n.text, n.createdAt, elsewhere(n.accountId),
                    BacklinkPlace(source, macId, null, n.title ?: known?.first ?: "", n.artist ?: known?.second, null, n.accountId, known?.third),
                ),
            )
        }
    }
    d.albumRatings.forEach { r ->
        val words = r.words ?: return@forEach
        val source = sourceOfProvider(r.provider) ?: return@forEach
        val macId = macAlbumId(source, r.albumId)
        val key = itemKey(source, ItemKind.ALBUM, macId)
        val known = lookup.albums[key] ?: d.albumNotes[key]?.firstOrNull { it.title != null }?.let { Triple(it.title!!, it.artist, null) }
        add(
            NoteBacklinkWriting(
                NoteBacklinkKind.Review, r.provider, r.albumId, null, words, r.reviewUpdatedAt ?: r.updatedAt, elsewhere(r.accountId),
                BacklinkPlace(source, macId, null, known?.first ?: "", known?.second, null, r.accountId, known?.third),
            ),
        )
    }
}

/** The 被提及 list for [target] (an item of [hereAccountId]'s, whose mention key is [accountKey]). */
fun findDeskBacklinks(d: StoreData, target: NoteBacklinkTarget, hereAccountId: String?, accountKey: String?, lookup: BacklinkLookup): List<DeskBacklink> =
    NoteBacklinks.find(backlinkWritings(d, hereAccountId, lookup), target, accountKey)
