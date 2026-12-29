package com.gpo.yoin.player

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track

/**
 * What the queue sheet shows while Spotify plays: [queue] with the song now
 * playing at [currentIndex], the entries the user added ([userQueued]), and
 * [upcoming], the entries still to play in the order Spotify plays them.
 * [foreignIndex] is the song Spotify plays from outside the queue Yoin handed
 * it (one queued in the Spotify app, a Liked Songs song past Yoin's window),
 * shown where Spotify plays it; -1 when there is none.
 */
internal data class SpotifyQueueView(
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val userQueued: Set<Int> = emptySet(),
    val upcoming: List<Int> = emptyList(),
    val foreignIndex: Int = -1,
) {
    /** How to start the queue shown from [index] on; null when it has no such entry. */
    fun restartAt(index: Int): SpotifyRestart? {
        if (index !in queue.indices) return null
        if (index in userQueued || index == foreignIndex) return SpotifyRestart(queue, index, emptyList(), byUri = true)
        val context = queue.indices.filter { it !in userQueued && it != foreignIndex }
        return SpotifyRestart(
            tracks = context.map(queue::get),
            startIndex = context.indexOf(index),
            queued = upcoming.filter { it in userQueued }.map(queue::get),
        )
    }
}

/**
 * Local mirror of the queue handed to Spotify. App Remote reports only the
 * currently playing track rather than the full queue, so the mirror tracks
 * Spotify's queue semantics locally:
 *
 * - User-queued tracks ([add]) play immediately after the current track and
 *   ahead of the remaining context.
 * - Playback updates ([onPlaying]) resolve tracks nearest the last known
 *   position so repeated or queued copies do not jump the cursor.
 * - While shuffling, [SpotifyQueueView.upcoming] lists unplayed queued tracks
 *   first followed by all remaining unplayed context tracks.
 * - Foreign tracks playing outside the mirrored queue render inline right after
 *   the last played context track while preserving the remaining queue.
 */
internal class SpotifyQueueMirror {
    var tracks: List<Track> = emptyList()
        private set
    private var userQueued: Set<Int> = emptySet()
    private var played: Set<Int> = emptySet()

    /** The entry Spotify last played (or the start's, before it is heard). */
    private var position: Int = -1

    /** The entry Spotify plays now; -1 while it plays a song from outside the queue. */
    private var current: Int = -1

    /**
     * True while the copy is Spotify's own queue read back ([adopt]): playback
     * started outside Yoin, so there is no list Yoin handed Spotify.
     */
    var adopted: Boolean = false
        private set

    /** A start handed Spotify [queue] from [startIndex]; [queued] is still in Spotify's own queue, next. */
    fun reset(queue: List<Track>, startIndex: Int, queued: List<Track> = emptyList()) {
        adopted = false
        tracks = queue
        userQueued = emptySet()
        played = emptySet()
        position = startIndex
        current = startIndex
        queued.forEach(::insertQueued)
    }

    fun clear() = reset(emptyList(), -1)

    /**
     * Adopts external Spotify playback (started in the Spotify app or another
     * device) using [playing] and the upcoming tracks returned by
     * `GET /me/player/queue`. Re-fetched on each track change because Spotify
     * only returns a ~20-track lookahead without distinguishing user-queued items.
     */
    fun adopt(playing: Track, next: List<Track>) {
        reset(listOf(playing) + next, 0)
        adopted = true
    }

    /**
     * Add to queue: after the current song and whatever the user queued
     * there before, as Spotify plays it. With nothing mirrored (playback
     * adopted from the Spotify app), [playing] becomes the queue's first song.
     */
    fun add(track: Track, playing: Track?) {
        if (tracks.isEmpty() && playing != null) reset(listOf(playing), 0)
        insertQueued(track)
    }

    /**
     * [track] in the place of every [old] of the list Yoin handed over (not one the user queued, and never Spotify's
     * own queue read back). Returns whether there was one.
     */
    fun replace(old: MediaId, track: Track): Boolean {
        if (adopted) return false
        val places = tracks.indices.filter { it !in userQueued && tracks[it].id == old }
        if (places.isEmpty()) return false
        tracks = tracks.mapIndexed { index, entry -> if (index in places) track else entry }
        return true
    }

    private fun insertQueued(track: Track) {
        var at = (position + 1).coerceIn(0, tracks.size)
        while (at < tracks.size && at in userQueued && at !in played) at++
        tracks = tracks.take(at) + track + tracks.drop(at)
        userQueued = userQueued.shiftedFrom(at) + at
        played = played.shiftedFrom(at)
        if (position >= at) position++
        if (current >= at) current++
    }

    /**
     * Reconciles pending user-queued items against `GET /me/player/queue` ([reported]).
     * Tracks queued externally before Yoin's start play ahead of anything Yoin adds;
     * since Spotify does not flag queued entries, the leading prefix before the first
     * context track is treated as the user queue (while keeping Yoin-queued tracks
     * matched even if they also belong to the context, and preserving unconfirmed
     * Yoin additions at the tail). Returns false if nothing changed or no queue is mirrored.
     */
    fun syncUserQueue(reported: List<Track>): Boolean {
        if (tracks.isEmpty()) return false
        val after = (position + 1).coerceIn(0, tracks.size)
        val pending = (after until tracks.size).filter { it in userQueued && it !in played }
        val unconfirmed = pending.map(tracks::get).toMutableList()
        val context = tracks.filterIndexed { index, _ -> index !in userQueued }
        val queued = mutableListOf<Track>()
        for (entry in reported) {
            val mine = unconfirmed.indexOfFirst { it.matches(entry) }
            when {
                mine >= 0 -> queued += unconfirmed.removeAt(mine)
                context.any { it.matches(entry) } -> break
                else -> queued += entry
            }
        }
        queued += unconfirmed
        if (queued.map(Track::id) == pending.map { tracks[it].id }) return false

        val pendingSet = pending.toSet()
        val rest = (after until tracks.size).filter { it !in pendingSet }
        val newIndex = HashMap<Int, Int>()
        for (old in 0 until after) newIndex[old] = old
        rest.forEachIndexed { i, old -> newIndex[old] = after + queued.size + i }
        tracks = tracks.take(after) + queued + rest.map(tracks::get)
        userQueued = userQueued.filter { it !in pendingSet }.mapTo(mutableSetOf()) { newIndex.getValue(it) } +
            (after until after + queued.size)
        played = played.filter { it !in pendingSet }.mapTo(mutableSetOf()) { newIndex.getValue(it) }
        position = newIndex[position] ?: position
        current = newIndex[current] ?: current
        return true
    }

    private fun Track.matches(other: Track): Boolean = id == other.id || isSameSongAs(other)

    /** Spotify plays [track]: its entry, or -1 when it isn't one of the queue's. */
    fun onPlaying(track: Track): Int {
        val index = indexOf(track)
        current = index
        if (index >= 0) {
            position = index
            // Spotify went round again (repeat all): the album or playlist is all to come
            // once more. The queued songs it played are gone from Spotify's queue.
            val context = tracks.indices.filter { it !in userQueued }
            if (index in played && context.all { it in played }) {
                played = played.filterTo(mutableSetOf()) { it in userQueued }
            }
            played = played + index
        }
        return index
    }

    /** The queue as the sheet shows it while Spotify plays [playing], [shuffle] on or off. */
    fun view(playing: Track?, shuffle: Boolean): SpotifyQueueView {
        if (tracks.isEmpty()) {
            return playing?.let { SpotifyQueueView(queue = listOf(it), currentIndex = 0) } ?: SpotifyQueueView()
        }
        if (current >= 0 || playing == null) {
            val now = if (current >= 0) current else position
            return SpotifyQueueView(
                queue = tracks,
                currentIndex = now,
                userQueued = userQueued,
                upcoming = upcoming(tracks.size, now, userQueued, played, shuffle),
            )
        }
        // A song from outside the queue: where Spotify plays it, after the last one it played.
        val at = (position + 1).coerceIn(0, tracks.size)
        val queued = userQueued.shiftedFrom(at)
        val playedNow = played.shiftedFrom(at) + at
        return SpotifyQueueView(
            queue = tracks.take(at) + playing + tracks.drop(at),
            currentIndex = at,
            userQueued = queued,
            upcoming = upcoming(tracks.size + 1, at, queued, playedNow, shuffle),
            foreignIndex = at,
        )
    }

    /**
     * The entry for [track], nearest the one Spotify last played: that one,
     * the next, the previous, then the first after it, then any. The same id
     * wins over a copy Spotify relinked ([isSameSongAs]).
     */
    private fun indexOf(track: Track): Int {
        val exact = tracks.indices.filter { tracks[it].id == track.id }
        val matches = exact.ifEmpty { tracks.indices.filter { tracks[it].isSameSongAs(track) } }
        if (matches.isEmpty()) return -1
        return listOf(position, position + 1, position - 1).firstOrNull { it in matches }
            ?: matches.firstOrNull { it > position }
            ?: matches.first()
    }
}

/**
 * Spotify's play order after [current]: the user's queue first, then the
 * rest of the list in order, or with [shuffle] on every entry not [played]
 * yet (Spotify's shuffled order is its own; the list order stands in for it).
 */
private fun upcoming(size: Int, current: Int, queued: Set<Int>, played: Set<Int>, shuffle: Boolean): List<Int> {
    if (current !in 0 until size) return emptyList()
    val after = (current + 1 until size).toList()
    if (!shuffle) return after
    val next = after.filter { it in queued && it !in played }
    val rest = (0 until size).filter { it != current && it !in queued && it !in played }
    return next + rest
}

private fun Set<Int>.shiftedFrom(at: Int): Set<Int> = mapTo(mutableSetOf()) { if (it >= at) it + 1 else it }
