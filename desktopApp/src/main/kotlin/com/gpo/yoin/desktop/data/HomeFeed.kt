package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import java.time.Instant

/** One Memories card: a song or album the listener left a mark on (or played lately), with its line. */
data class MemoryCard(
    val key: String,
    val title: String,
    val subtitle: String,
    val coverRef: String?,
    val source: DesktopSource,
    val albumId: String?,
    val score: Float?,
    val note: String?,
    val playedAt: Long,
)

/** An Activities card: something played lately, newest first, one per album / playlist / artist. */
data class Activity(val item: LibraryItem, val atMs: Long)

/** A Jump Back In cell: [wide] cells show the score, the day and a note beside the cover. */
data class JumpCell(val item: LibraryItem, val score: Float?, val note: String?, val atMs: Long?, val wide: Boolean)

/**
 * Home's blocks computed from what the account's server lists and what this Mac remembers (plays,
 * scores, notes). Pure, so the rules are unit-tested; the desktop has no Memories store yet, so the
 * Memories deck is computed from recent plays (owner 2026-12-03).
 */
object HomeFeed {
    fun parseIso(s: String?): Long? = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    /**
     * The deck: songs with a note or a score first (newest play first), then the latest plays, one card
     * per song, at most [max].
     */
    fun memories(
        plays: List<PlayRecord>,
        ratings: Map<String, Float>,
        notes: Map<String, List<Note>>,
        max: Int = 8,
    ): List<MemoryCard> {
        val latest = plays.distinctBy { "${it.track.source.short()}:${it.track.id}" }
        fun card(p: PlayRecord): MemoryCard {
            val key = "${p.track.source.short()}:${p.track.id}"
            return MemoryCard(
                key = key, title = p.track.title, subtitle = p.track.artist, coverRef = p.track.coverRef,
                source = p.track.source, albumId = p.track.albumId, score = ratings[key],
                note = notes[key]?.maxByOrNull { it.createdAt }?.text, playedAt = p.playedAt,
            )
        }
        val cards = latest.map(::card)
        val marked = cards.filter { it.score != null || it.note != null }
        return (marked + cards.filterNot { it in marked }).take(max)
    }

    /**
     * Activities: the local plays grouped by album (newest first), then the server's recently played
     * albums the local history doesn't cover; then playlists, so the bento has every kind.
     */
    fun activities(
        plays: List<PlayRecord>,
        serverRecent: List<LibraryItem>,
        playlists: List<LibraryItem>,
        coverUrl: (String?) -> String?,
        max: Int = 6,
    ): List<Activity> {
        val out = LinkedHashMap<String, Activity>()
        for (p in plays) {
            val id = p.track.albumId ?: continue
            val key = itemKey(p.track.source, ItemKind.ALBUM, id)
            if (key in out) continue
            out[key] = Activity(
                LibraryItem(
                    id = id, kind = ItemKind.ALBUM, source = p.track.source, title = p.track.album ?: p.track.title,
                    subtitle = p.track.artist, coverUrl = coverUrl(p.track.coverRef), coverRef = p.track.coverRef,
                    artistId = p.track.artistId,
                ),
                p.playedAt,
            )
        }
        for (a in serverRecent) {
            if (a.key !in out) out[a.key] = Activity(a, parseIso(a.playedAt) ?: 0L)
        }
        val albums = out.values.sortedByDescending { it.atMs }
        val pls = playlists.take(2).map { Activity(it, parseIso(it.addedAt) ?: 0L) }
        // Albums lead; a playlist takes the fifth seat when there is one (the bento's small right card).
        val merged = albums.take(4) + pls.take(1) + albums.drop(4) + pls.drop(1)
        return merged.take(max)
    }

    /** Jump Back In: frequent and recent albums; the ones with a score or note get the wide card. */
    fun jumpBackIn(
        frequent: List<LibraryItem>,
        recent: List<LibraryItem>,
        albumScores: Map<String, Float>,
        albumNotes: Map<String, List<Note>>,
        max: Int = 12,
        wideMax: Int = 4,
    ): List<JumpCell> {
        val items = (recent.take(6) + frequent).distinctBy { it.key }.take(max)
        var wides = 0
        return items.map { it ->
            val score = albumScores[it.key]
            val note = albumNotes[it.key]?.maxByOrNull { n -> n.createdAt }?.text
            val wide = (score != null || note != null || it.playCount != null && wides < 2) && wides < wideMax
            if (wide) wides++
            JumpCell(it, score, note, parseIso(it.playedAt), wide)
        }
    }

    /**
     * Recently Played (Android `HomeFeedLoader.spliceRecentlyPlayed`): the albums the service says the account played
     * lately (its own history, so a new device has them too), once each, without the ones Activities already pictures
     * as album cards.
     */
    fun recentlyPlayed(recent: List<LibraryItem>, activities: List<Activity>): List<LibraryItem> {
        val shown = activities.filter { it.item.kind == ItemKind.ALBUM }.mapTo(HashSet()) { it.item.id }
        return recent.filter { it.kind == ItemKind.ALBUM }.distinctBy { it.key }.filterNot { it.id in shown }
    }
}
