package com.gpo.yoin.shared.wear

import kotlin.math.roundToInt

/**
 * The watch's rating mode works in tenths (0..100) so 0.1 steps never drift; [UNRATED] sits one step below
 * 0.0. From "not rated" the first step in either direction lands on [START] — the middle of the scale, not
 * fifty crown clicks up from 0.0. Going below 0.0 clears the rating again.
 */
object WearRatingSteps {
    const val UNRATED = -1
    const val MAX = 100
    const val START = 50

    fun tenthsOf(rating: Float?): Int = rating?.let { (it * 10f).roundToInt().coerceIn(0, MAX) } ?: UNRATED

    fun ratingOf(tenths: Int): Float? = if (tenths < 0) null else tenths.coerceAtMost(MAX) / 10f

    /** [tenths] moved by [steps] crown steps (positive = up). */
    fun step(tenths: Int, steps: Int): Int {
        if (steps == 0) return tenths
        if (tenths == UNRATED) return if (steps > 0) START + steps - 1 else START + steps + 1
        return (tenths + steps).coerceIn(UNRATED, MAX)
    }

    /** "8.6"; "–" when not rated. One decimal, the same reading as the phone's emblem. */
    fun label(tenths: Int): String = if (tenths < 0) "–" else "${tenths / 10}.${tenths % 10}"

    fun label(rating: Float?): String = label(tenthsOf(rating))
}

/** The watch runs the playback clock from the phone's last snapshot instead of asking for ticks. */
object WearClock {
    fun positionAt(nowPlaying: WearNowPlaying, nowMs: Long): Long {
        val base = nowPlaying.positionMs.coerceAtLeast(0L)
        val running = if (nowPlaying.playing && !nowPlaying.connecting) {
            (nowMs - nowPlaying.snapshotAtMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val position = base + running
        return if (nowPlaying.durationMs > 0L) position.coerceAtMost(nowPlaying.durationMs) else position
    }

    fun progressAt(nowPlaying: WearNowPlaying, nowMs: Long): Float =
        if (nowPlaying.durationMs <= 0L) 0f else positionAt(nowPlaying, nowMs).toFloat() / nowPlaying.durationMs

    /**
     * The phone republishes the position only when it jumps — a seek, a restart, Spotify catching up — not
     * as it runs: true when [reportedMs] is more than [toleranceMs] off where [last]'s clock says it is.
     */
    fun jumped(last: WearNowPlaying, reportedMs: Long, nowMs: Long, toleranceMs: Long = JUMP_TOLERANCE_MS): Boolean =
        kotlin.math.abs(positionAt(last, nowMs) - reportedMs) > toleranceMs

    const val JUMP_TOLERANCE_MS = 3_000L
}

/** The volume the watch shows: a percentage of the phone's media volume steps. */
object WearVolume {
    fun percent(volume: Int, maxVolume: Int): Int =
        if (maxVolume <= 0) 0 else (volume.coerceIn(0, maxVolume) * 100f / maxVolume).roundToInt()

    fun fraction(volume: Int, maxVolume: Int): Float =
        if (maxVolume <= 0) 0f else volume.coerceIn(0, maxVolume).toFloat() / maxVolume
}

/** How long ago a memory was last heard, bucketed like the Memory widget ("Today", "5 days ago", …). */
sealed interface WearAge {
    data object Today : WearAge

    data class Days(val count: Int) : WearAge

    data class Months(val count: Int) : WearAge

    data class Years(val count: Int) : WearAge

    companion object {
        private const val DAY_MS = 86_400_000L

        fun of(lastHeardAtMs: Long?, nowMs: Long): WearAge? {
            lastHeardAtMs ?: return null
            val days = ((nowMs - lastHeardAtMs).coerceAtLeast(0L) / DAY_MS).toInt()
            return when {
                days < 1 -> Today
                days < 31 -> Days(days)
                days < 365 -> Months((days / 30).coerceAtLeast(1))
                else -> Years(days / 365)
            }
        }
    }
}
