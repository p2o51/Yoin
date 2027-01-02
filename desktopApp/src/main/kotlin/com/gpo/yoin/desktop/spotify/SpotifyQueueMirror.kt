package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.data.trackKey
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayContext
import com.gpo.yoin.desktop.player.filled

/**
 * Yoin's copy of what Spotify plays (after Android's `player/SpotifyQueueMirror.kt`): the list a start handed
 * Spotify, the songs added since (Spotify's own queue: after the current song and earlier additions, before
 * the rest), and where Spotify is in it. When Spotify plays something outside the copy (picked in the Spotify
 * app, or shuffled past what the copy knows) [adopt] rebuilds it from `GET /me/player/queue`.
 */
class SpotifyQueueMirror {
    data class Entry(val id: Long, val track: DesktopTrack, val queued: Boolean)

    var entries: List<Entry> = emptyList()
        private set
    var current: Int = -1
        private set

    /** What the start played from; null for a plain list or a queue read back from Spotify. */
    var context: PlayContext? = null
        private set

    /** The copy is Spotify's own queue read back (playback started outside Yoin). */
    var adopted: Boolean = false
        private set

    private var nextId = 1L

    val currentTrack: DesktopTrack? get() = entries.getOrNull(current)?.track

    fun reset(tracks: List<DesktopTrack>, start: Int, context: PlayContext?) {
        entries = tracks.map { Entry(nextId++, it, queued = false) }
        current = if (tracks.isEmpty()) -1 else start.coerceIn(0, tracks.lastIndex)
        this.context = context
        adopted = false
    }

    /** Songs added to Spotify's queue: after the current song and the additions still waiting before it. */
    fun addQueued(tracks: List<DesktopTrack>) {
        if (tracks.isEmpty()) return
        if (current < 0) {
            entries = entries + tracks.map { Entry(nextId++, it, queued = true) }
            current = entries.indexOfFirst { it.queued }
            return
        }
        var at = current + 1
        while (at < entries.size && entries[at].queued) at++
        entries = entries.subList(0, at) + tracks.map { Entry(nextId++, it, queued = true) } + entries.subList(at, entries.size)
    }

    /**
     * Spotify now plays [uri] ([title] / [artist] for a market-relinked copy): moves to that entry, nearest
     * after the current one first. False when the copy doesn't have it.
     */
    fun onPlaying(uri: String, title: String? = null, artist: String? = null): Boolean {
        if (current >= 0 && matches(entries[current].track, uri, title, artist)) return true
        val ahead = ((current + 1).coerceAtLeast(0) until entries.size).firstOrNull { matches(entries[it].track, uri, title, artist) }
        val found = ahead ?: (0 until current.coerceAtLeast(0)).lastOrNull { matches(entries[it].track, uri, null, null) }
        if (found != null) current = found
        return found != null
    }

    /**
     * Follows Spotify's own queue: what was played so far stays as history, then [playing] and [next] (the
     * user's queue first; entries matching songs Yoin added and hadn't played yet stay marked as added).
     */
    fun adopt(playing: DesktopTrack, next: List<DesktopTrack>) {
        val history = if (current >= 0) entries.subList(0, current) else emptyList()
        val waiting = if (current >= 0) entries.drop(current + 1).filter { it.queued }.map { it.track.id }.toMutableList() else mutableListOf()
        val rebuilt = (listOf(playing) + next).mapIndexed { i, t ->
            val stillQueued = i > 0 && waiting.remove(t.id)
            Entry(nextId++, t, queued = stillQueued)
        }
        entries = history + rebuilt
        current = history.size
        if (history.isEmpty()) {
            adopted = true
            context = null
        }
    }

    /** What the songs of the copy lack, from [known] by [trackKey]; true when one got something. */
    fun fill(known: Map<String, DesktopTrack>): Boolean {
        val filled = entries.map { e -> known[trackKey(e.track)]?.let { e.copy(track = e.track.filled(it)) } ?: e }
        if (filled == entries) return false
        entries = filled
        return true
    }

    fun clear() = reset(emptyList(), -1, null)

    private fun matches(t: DesktopTrack, uri: String, title: String?, artist: String?): Boolean =
        t.id == uri || (title != null && artist != null && t.title.equals(title, ignoreCase = true) && t.artist.equals(artist, ignoreCase = true))
}
