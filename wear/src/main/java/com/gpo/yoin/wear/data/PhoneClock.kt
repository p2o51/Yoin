package com.gpo.yoin.wear.data

import kotlin.math.abs

/**
 * How far the phone's wall clock runs ahead of the watch's (negative: behind), read off a command's round trip the
 * way NTP does: the phone stamped its answer ([com.gpo.yoin.shared.wear.WearCommandResult.phoneTimeMs]) about half
 * way through. Now Playing is stamped with the phone's clock ([com.gpo.yoin.shared.wear.WearNowPlaying.snapshotAtMs]),
 * so a watch clock off by seconds would run every song's progress off by as much.
 */
object PhoneClock {
    /**
     * The offset one round trip shows, or null when it shows nothing (a phone that doesn't stamp its answers, a
     * round trip too slow to trust). 0 when the clocks agree within what the round trip can't tell apart from its
     * own latency, plus [AGREEMENT_MS]: clocks in step are left alone rather than nudged by every answer's jitter.
     */
    fun offsetOf(sentAtMs: Long, phoneTimeMs: Long, receivedAtMs: Long): Long? {
        if (phoneTimeMs <= 0L) return null
        val roundTrip = receivedAtMs - sentAtMs
        if (roundTrip < 0L || roundTrip > MAX_ROUND_TRIP_MS) return null
        val offset = phoneTimeMs - (sentAtMs + roundTrip / 2)
        return if (abs(offset) <= roundTrip / 2 + AGREEMENT_MS) 0L else offset
    }

    /** [phoneMs], a moment on the phone's clock, on the watch's. */
    fun toWatch(phoneMs: Long, offsetMs: Long): Long = phoneMs - offsetMs

    const val MAX_ROUND_TRIP_MS = 2_000L

    /** Below a second the progress (shown to the second) can't tell. */
    const val AGREEMENT_MS = 1_000L
}
