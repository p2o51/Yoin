package com.gpo.yoin.player.applemusic

/**
 * How a song further down MusicKit's queue is replaced. MusicKit takes songs in at two places only, right after the
 * one playing and at the very end, and takes out only those still to come. So the next song has the new one added
 * before it and leaves; for any other, everything from it on leaves and comes back at the end, the new one first. The
 * song playing isn't touched either way.
 */
internal sealed interface MusicKitReplacement {
    /** The entries [from]..[to] go; the new ones are added after the current item. */
    data class AfterCurrent(val from: Int, val to: Int) : MusicKitReplacement

    /** The entries from [from] to the end go; the new ones are added at the end, then those from [rest] on. */
    data class Tail(val from: Int, val rest: Int) : MusicKitReplacement

    /** Played or playing: MusicKit keeps it as it is. */
    data object None : MusicKitReplacement

    companion object {
        /** For the entries [from] until [to] of [size], the one playing at [current]. */
        fun of(from: Int, to: Int, current: Int, size: Int): MusicKitReplacement = when {
            from <= current || from >= size -> None
            from == current + 1 -> AfterCurrent(from, to)
            else -> Tail(from, to)
        }
    }
}
