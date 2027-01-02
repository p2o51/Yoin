package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.data.trackKey
import kotlin.random.Random

/**
 * One place in the queue. [id] is stable for the entry's life (the same song queued twice is two entries), so
 * a list can key rows through moves; [queued] marks what the user added with Play next / Add to queue
 * (Android's `userQueued`, Spotify's "Next in queue").
 */
data class QueueEntry(val id: Long, val track: DesktopTrack, val queued: Boolean = false)

/**
 * The queue as the JVM owns it (both players keep one; the native engines only get slices of it), in play order,
 * with Android's editing rules (`Media3QueueController`):
 *
 * - [insertionIndex]: Play next goes right after the current entry (several in a row: the last one added plays
 *   first); Add to queue goes after the run of user-added entries that follows the current one (Spotify's queue:
 *   after what you queued, before the rest of the album or playlist).
 * - [removeAt]: any entry but the current one.
 * - [move]: an upcoming entry to another upcoming place (Media3 `moveMediaItem(from, to)`: it ends at [to]).
 * - [queuedAfterCurrent]: what "Clear" in Next in queue removes.
 *
 * While shuffled, [entries] is the shuffled play order and [original] the order it was given in, to go back to;
 * entries added while shuffled join [original] right after the entry they follow in play order. Turning shuffle on
 * keeps the user-added entries still to play right after the current one ([shuffled]).
 */
data class PlayQueue(
    val entries: List<QueueEntry> = emptyList(),
    val index: Int = -1,
    val original: List<QueueEntry>? = null,
) {
    val current: QueueEntry? get() = entries.getOrNull(index)
    val tracks: List<DesktopTrack> get() = entries.map { it.track }
    val size: Int get() = entries.size

    /** Where new songs go: Play next ([next]) or Add to queue. */
    fun insertionIndex(next: Boolean): Int {
        if (index < 0) return entries.size
        var at = index + 1
        if (!next) while (at < entries.size && entries[at].queued) at++
        return at
    }

    /** [added] at [at] (0…size); the current entry keeps playing. */
    fun insert(at: Int, added: List<QueueEntry>): PlayQueue {
        require(at in 0..entries.size) { "insert at $at of ${entries.size}" }
        if (added.isEmpty()) return this
        val e = entries.toMutableList().apply { addAll(at, added) }
        val o = original?.let { orig ->
            val before = entries.getOrNull(at - 1)?.id
            val k = orig.indexOfFirst { it.id == before }.let { if (it < 0) 0 else it + 1 }
            orig.toMutableList().apply { addAll(k, added) }
        }
        return PlayQueue(e, if (index >= at) index + added.size else index, o)
    }

    fun canRemove(at: Int): Boolean = at in entries.indices && at != index

    fun removeAt(at: Int): PlayQueue {
        require(canRemove(at)) { "remove $at (current $index of ${entries.size})" }
        val gone = entries[at].id
        return PlayQueue(
            entries.toMutableList().apply { removeAt(at) },
            if (at < index) index - 1 else index,
            original?.filterNot { it.id == gone },
        )
    }

    /** Only upcoming entries move, and not while shuffled (Android: the list then isn't the order to edit). */
    fun canMove(from: Int, to: Int): Boolean =
        original == null && from != to && from > index && to > index && from in entries.indices && to in entries.indices

    fun move(from: Int, to: Int): PlayQueue {
        require(canMove(from, to)) { "move $from → $to (current $index of ${entries.size})" }
        val e = entries.toMutableList()
        e.add(to, e.removeAt(from))
        return copy(entries = e)
    }

    /** The queued songs with what they lack from [known], by [trackKey]; this very queue when they lack none of it. */
    fun fill(known: Map<String, DesktopTrack>): PlayQueue {
        fun full(e: QueueEntry) = known[trackKey(e.track)]?.let { e.copy(track = e.track.filled(it)) } ?: e
        val filled = entries.map(::full)
        return if (filled == entries) this else copy(entries = filled, original = original?.map(::full))
    }

    /** Indices of the user-added entries still to play, highest first (so removing them in turn keeps the rest). */
    fun queuedAfterCurrent(): List<Int> =
        ((index + 1) until entries.size).filter { entries[it].queued }.reversed()

    /**
     * Plays from [index] in a new order: it first, then what the user added with Play next / Add to queue that is
     * still to play ("Next in queue"), in its order, then the rest shuffled; [original] keeps the given order. Shuffle
     * never deals out a song the user asked to hear next (YOI-34; Spotify's queue works the same way).
     */
    fun shuffled(random: Random): PlayQueue {
        if (entries.isEmpty()) return this
        val start = index.coerceIn(entries.indices)
        val next = ((start + 1) until entries.size).filter { entries[it].queued }
        val rest = entries.indices.filter { it != start && it !in next }.shuffled(random)
        return PlayQueue((listOf(start) + next + rest).map { entries[it] }, 0, original ?: entries)
    }

    /** Back to the given order, at the current entry. */
    fun unshuffled(): PlayQueue {
        val o = original ?: return this
        val id = current?.id
        return PlayQueue(o, o.indexOfFirst { it.id == id }.coerceAtLeast(if (o.isEmpty()) -1 else 0), null)
    }

    companion object {
        /** A fresh queue of [tracks] at [start]; ids come from [nextId]. */
        fun of(tracks: List<DesktopTrack>, start: Int, queued: Boolean = false, nextId: () -> Long): PlayQueue =
            if (tracks.isEmpty()) PlayQueue() else PlayQueue(tracks.map { QueueEntry(nextId(), it, queued) }, start.coerceIn(tracks.indices))
    }
}
