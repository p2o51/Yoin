package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.shared.albumlink.AlbumLinkCandidate
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.shared.albumlink.YoinAlbumLinks
import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.shared.release.ReleaseType

/**
 * One album the listener left records on in a service's account, as the album link hint and the Link to… list show it
 * (Android `AlbumLinkOption`): its Mac id (to open it), its pair id ([ref], Android's), names, and what is on it.
 */
data class AlbumLinkOption(
    val macId: String,
    val ref: AlbumRef,
    val name: String,
    val artist: String,
    val coverRef: String?,
    val notes: Int,
    val ratings: Int,
    val plays: Int,
    val candidate: AlbumLinkCandidate,
) {
    val isEmpty: Boolean get() = notes == 0 && ratings == 0 && plays == 0
}

/** A copy linked to an album, as [AlbumLinkData.view] reads it: where it is and its songs (empty when unread). */
data class LinkedCopy(val source: DesktopSource, val macId: String, val tracks: List<TrackItem>)

/**
 * Album links on the Mac (Android `AlbumLinkStore`): the pairs of a service's account ([StoreData.albumLinks],
 * synced as `album_link`), the albums that can be linked, and the writes. Pairs use Android's ids
 * ([androidAlbumId]), so a link made on the phone and one made here are the same row.
 */
object AlbumLinkData {
    /** The picker never reads more albums than this (Android `MAX_OPTIONS`). */
    const val MAX_OPTIONS = 600

    /** [source]'s account pairs (live, removed and dismissed), as the shared rules read them. */
    fun edges(d: StoreData, source: DesktopSource): List<AlbumLinkEdge> {
        val account = d.accountFor(source) ?: return emptyList()
        val provider = source.provider()
        return d.albumLinks.filter { it.accountId == account.id && it.provider == provider }.mapNotNull { it.toEdge() }
    }

    /**
     * The albums of [source]'s account with any record: plays (named from them), album notes, your album score or
     * review, and the notes and scores on songs whose album the Mac has seen played. An album nothing names is left
     * out (the list couldn't show it).
     */
    fun options(d: StoreData, source: DesktopSource): List<AlbumLinkOption> {
        val account = d.accountFor(source) ?: return emptyList()
        val provider = source.provider()
        val acc = LinkedHashMap<String, Acc>()
        fun acc(androidId: String?): Acc? = androidId?.takeIf(String::isNotBlank)?.let { acc.getOrPut(it) { Acc(it) } }

        // The song → album the Mac saw it played on (Android keeps track_album_links; the Mac reads its plays).
        val albumOfTrack = HashMap<String, Pair<String, String>>()
        d.plays.forEach { p ->
            if (p.track.source != source || (p.accountId != null && p.accountId != account.id)) return@forEach
            val albumId = p.track.albumId?.takeIf(String::isNotBlank) ?: return@forEach
            val id = androidAlbumId(source, albumId)
            albumOfTrack.putIfAbsent(trackKeyOf(source, p.track.id), id to p.track.title)
            acc(id)?.apply {
                plays += 1
                macId = macId ?: albumId
                name = name ?: p.track.album?.takeIf(String::isNotBlank)
                artist = artist ?: p.track.artist.takeIf(String::isNotBlank)
                coverRef = coverRef ?: p.track.coverRef
            }
        }
        d.albumNotes.forEach { (key, notes) ->
            val ref = NoteKeys.parseAlbum(key)?.takeIf { it.provider == provider } ?: return@forEach
            val mine = notes.filter { it.accountId == account.id && it.text.isNotBlank() }
            if (mine.isEmpty()) return@forEach
            acc(ref.id)?.apply {
                this.notes += mine.size
                name = name ?: mine.firstNotNullOfOrNull { it.title?.takeIf(String::isNotBlank) }
                artist = artist ?: mine.firstNotNullOfOrNull { it.artist?.takeIf(String::isNotBlank) }
            }
        }
        d.albumRatings.forEach { r ->
            if (r.accountId != account.id || r.provider != provider) return@forEach
            acc(r.albumId)?.apply {
                if (r.rating > 0f) ratings += 1
                if (!r.review.isNullOrBlank()) notes += 1
            }
        }
        d.notes.forEach { (key, notes) ->
            val (albumId, title) = albumOfTrack[key] ?: return@forEach
            val mine = notes.count { it.accountId == account.id && it.text.isNotBlank() }
            if (mine == 0) return@forEach
            acc(albumId)?.apply {
                this.notes += mine
                titles += title
            }
        }
        d.localRatings.forEach { r ->
            if (r.accountId != account.id || r.provider != provider || (r.rating ?: 0f) <= 0f) return@forEach
            val (albumId, title) = albumOfTrack[trackKeyOf(source, macTrackId(source, r.songId))] ?: return@forEach
            acc(albumId)?.apply {
                ratings += 1
                titles += title
            }
        }
        return acc.values.take(MAX_OPTIONS).mapNotNull { a ->
            val name = a.name ?: return@mapNotNull null
            val artist = a.artist.orEmpty()
            val records = a.notes + a.ratings + if (a.plays > 0) 1 else 0
            val ref = AlbumRef(provider, a.id)
            AlbumLinkOption(
                macId = a.macId ?: macAlbumId(source, a.id),
                ref = ref,
                name = name,
                artist = artist,
                coverRef = a.coverRef,
                notes = a.notes,
                ratings = a.ratings,
                plays = a.plays,
                candidate = YoinAlbumLinks.candidate(
                    ref, AlbumCopy(name, artist.ifBlank { null }, null, null, null, null, null), a.titles.distinct(), records,
                ),
            )
        }
    }

    /** What the rules weigh of the album [c] shows (Android `Album.toAlbumCopy`). */
    fun copyOf(c: TrackCollection): AlbumCopy {
        val head = c.head
        val tracks = c.tracks
        return AlbumCopy(
            name = head.title,
            artist = head.subtitle?.takeIf(String::isNotBlank),
            releaseDate = c.releaseDate?.takeIf(String::isNotBlank) ?: head.year?.takeIf { it > 0 }?.toString(),
            trackCount = listOfNotNull(head.songCount, tracks.size.takeIf { it > 0 }).maxOrNull(),
            durationSec = head.durationSec?.takeIf { it > 0 }
                ?: tracks.takeIf { it.isNotEmpty() && it.all { t -> (t.track.durationMs ?: 0L) > 0L } }?.sumOf { ((it.track.durationMs ?: 0L) / 1000L).toInt() },
            rating = null,
            kind = ReleaseType.entries.firstOrNull { it.name.equals(head.releaseType, ignoreCase = true) },
        )
    }

    /** The album [c] shows as a pair id. */
    fun refOf(head: LibraryItem): AlbumRef = AlbumRef(head.source.provider(), androidAlbumId(head.source, head.id))

    /** Link [album] and [other] (the hint's Link them, a pick in Link to…), under [album]'s service's account. */
    fun link(d: StoreData, source: DesktopSource, album: AlbumRef, other: AlbumRef, now: Long): StoreData =
        write(d, source, listOfNotNull(YoinAlbumLinks.link(album.provider, album.albumId, other.albumId, now)?.takeIf { album.provider == other.provider }))

    /** The hint answered Not the same: never suggested again. */
    fun dismiss(d: StoreData, source: DesktopSource, album: AlbumRef, other: AlbumRef, now: Long): StoreData =
        write(d, source, listOfNotNull(YoinAlbumLinks.dismiss(album.provider, album.albumId, other.albumId, now)?.takeIf { album.provider == other.provider }))

    /** Unlink: every live link touching [album] becomes removed (the tombstone syncs the unlink). */
    fun unlink(d: StoreData, source: DesktopSource, album: AlbumRef, now: Long): StoreData =
        write(d, source, YoinAlbumLinks.unlink(edges(d, source), album, now))

    private fun write(d: StoreData, source: DesktopSource, edges: List<AlbumLinkEdge>): StoreData {
        val account = d.accountFor(source) ?: return d
        if (edges.isEmpty()) return d
        val records = edges.map { AlbumLinkRecord.of(account.id, it) }
        return d.copy(albumLinks = d.albumLinks.filterNot { old -> records.any { it.samePair(old) } } + records)
    }

    /** The albums [head] is linked to under its service's account (Android `linkedIds`); empty when unlinked. */
    fun linkedTo(d: StoreData, head: LibraryItem): List<AlbumRef> =
        if (head.kind != ItemKind.ALBUM) emptyList() else YoinAlbumLinks.linkedTo(edges(d, head.source), refOf(head))

    /**
     * [d] as [head]'s page shows it with its [copies] laid on (Android `mergeLinkedScrapbook` and `linkedMarks`, owner
     * 2026-11-29): each copy's song scores and notes on this album's songs through [YoinAlbumLinks.mapTracks] (a score
     * this album already has wins; notes add up), its album notes beside this album's, its album About where this
     * album has none, and its album score and review where this album has none. Nothing is written: only the page
     * reads it; edits go to the copy a record lives on ([LocalStore]'s note edits find a note by its id).
     */
    fun view(d: StoreData, head: LibraryItem, tracks: List<TrackItem>, copies: List<LinkedCopy>): StoreData {
        if (copies.isEmpty() || head.kind != ItemKind.ALBUM) return d
        val source = head.source
        val account = d.accountFor(source) ?: return d
        val provider = source.provider()
        val albumId = androidAlbumId(source, head.id)
        val ratings = d.ratings
        val localRatings = d.localRatings.toMutableList()
        val notes = d.notes.toMutableMap()
        val albumNotes = d.albumNotes[head.key].orEmpty().toMutableList()
        val rated = HashSet<String>()
        val current = tracks.map { YoinAlbumLinks.track(it.key, it.track.title, it.number ?: 0, it.disc ?: 0) }
        val byKey = tracks.associateBy { it.key }
        var aboutFrom: String? = null
        copies.forEach { copy ->
            val other = copy.tracks.map { YoinAlbumLinks.track(it.key, it.track.title, it.number ?: 0, it.disc ?: 0) }
            YoinAlbumLinks.mapTracks(current, other).forEach { (otherKey, hereKey) ->
                val here = byKey[hereKey] ?: return@forEach
                val score = ratings[otherKey]
                if (score != null && ratings[hereKey] == null && rated.add(hereKey)) {
                    localRatings += LocalRating(account.id, provider, androidSongId(source, here.track.id), score, serverRating = 0)
                }
                val theirs = d.notes[otherKey].orEmpty()
                if (theirs.isNotEmpty()) {
                    val into = notes[hereKey].orEmpty()
                    notes[hereKey] = into + theirs.filter { n -> into.none { it.id == n.id } }
                }
            }
            d.albumNotes[itemKey(copy.source, ItemKind.ALBUM, copy.macId)].orEmpty().forEach { n ->
                if (albumNotes.none { it.id == n.id }) albumNotes += n
            }
            if (aboutFrom == null) aboutFrom = androidAlbumId(copy.source, copy.macId).takeIf { id -> d.albumAbouts.any { it.provider == provider && it.albumId == id } }
        }
        // The album's score and review: its own, else the first linked copy's that has each (Android `linkedMarks`).
        val own = d.albumRatingRow(account.id, provider, albumId)
        val linkedRows = copies.mapNotNull { d.albumRatingRow(account.id, provider, androidAlbumId(it.source, it.macId)) }
        val linkedScore = linkedRows.firstNotNullOfOrNull { it.score }
        val reviewed = linkedRows.firstOrNull { it.words != null }
        val albumRatings = if ((own?.score == null && linkedScore != null) || (own?.words == null && reviewed != null)) {
            val base = own ?: AlbumRatingRecord(account.id, provider, albumId, updatedAt = (reviewed ?: linkedRows.first()).updatedAt)
            val shown = base.copy(
                rating = own?.score ?: linkedScore ?: 0f,
                review = own?.words ?: reviewed?.review,
                reviewUpdatedAt = if (own?.words != null) own.reviewUpdatedAt else reviewed?.reviewUpdatedAt,
            )
            d.albumRatings.filterNot { it.sameAlbum(shown) } + shown
        } else {
            d.albumRatings
        }
        val ownAbout = d.albumAbouts.any { it.provider == provider && it.albumId == albumId }
        val albumAbouts = aboutFrom?.takeIf { !ownAbout }?.let { from ->
            d.albumAbouts + d.albumAbouts.filter { it.provider == provider && it.albumId == from }.map { it.copy(albumId = albumId) }
        } ?: d.albumAbouts
        return d.copy(
            localRatings = localRatings,
            notes = notes,
            albumNotes = if (albumNotes.isEmpty()) d.albumNotes else d.albumNotes + (head.key to albumNotes.sortedBy { it.createdAt }),
            albumRatings = albumRatings,
            albumAbouts = albumAbouts,
        )
    }

    private class Acc(val id: String) {
        var macId: String? = null
        var name: String? = null
        var artist: String? = null
        var coverRef: String? = null
        var notes = 0
        var ratings = 0
        var plays = 0
        val titles = ArrayList<String>()
    }
}
