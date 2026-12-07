package com.gpo.yoin.wear.ongoing

import com.gpo.yoin.shared.wear.WearNowPlaying

/** What the watch does with its Yoin chip (docs/wear.md, "表盘上的 Yoin 入口"). */
sealed interface PhoneChipAction {
    /**
     * Post (or refresh) the chip for [title] / [artist]. [playing] false: the phone paused, the chip says so and
     * goes after the grace. The system takes it down by itself after [timeoutMs] (`setTimeoutAfter`), so a phone
     * that went quiet without a word can't leave it on the watch face for good.
     */
    data class Show(
        val title: String,
        val artist: String?,
        val playing: Boolean,
        val timeoutMs: Long,
    ) : PhoneChipAction

    data object Hide : PhoneChipAction
}

/**
 * When the watch shows its own Yoin chip (an Ongoing Activity whose tap opens Yoin's player) for what Yoin plays
 * on the phone. Pure, so the listener service, the app and the tests share it.
 */
object PhoneChipRules {
    /**
     * @param nowPlaying the phone's Now Playing item; null when there is none (deleted, never published).
     * @param phoneReachable a phone with Yoin can be reached (CapabilityClient).
     * @param watchPlaying the watch's own player holds a session: its media notification is the chip then.
     * @param systemOpensYoin Wear OS 7.1+ and the phone's Yoin session is bridged: the system's media chip
     *   already opens Yoin (`REMOTE_MEDIA_ACTIVITY`), a second chip would be a duplicate.
     * @param shown the chip is on the watch now (a pause keeps a shown chip a while; it never brings one back).
     * @param nowMs the watch's wall clock, against the item's [WearNowPlaying.snapshotAtMs].
     */
    fun decide(
        nowPlaying: WearNowPlaying?,
        phoneReachable: Boolean,
        watchPlaying: Boolean,
        systemOpensYoin: Boolean,
        shown: Boolean,
        nowMs: Long,
    ): PhoneChipAction {
        if (nowPlaying?.trackId == null || !phoneReachable || watchPlaying || systemOpensYoin) {
            return PhoneChipAction.Hide
        }
        val title = nowPlaying.title
        val artist = nowPlaying.artist?.takeIf { it.isNotBlank() }
        if (nowPlaying.playing) {
            return PhoneChipAction.Show(title, artist, playing = true, timeoutMs = playingTimeoutMs(nowPlaying, nowMs))
        }
        // Paused, or still connecting (Spotify, MusicKit: `playing` is false until it plays).
        return if (shown) {
            PhoneChipAction.Show(title, artist, playing = false, timeoutMs = PAUSE_GRACE_MS)
        } else {
            PhoneChipAction.Hide
        }
    }

    /**
     * How long a playing chip may stay without another word from the phone: the rest of the song plus
     * [END_SLACK_MS]. The phone publishes again at every song change, seek and pause, which posts the chip again
     * with a fresh timeout; a song of unknown length gets [UNKNOWN_LENGTH_TIMEOUT_MS].
     */
    fun playingTimeoutMs(nowPlaying: WearNowPlaying, nowMs: Long): Long {
        if (nowPlaying.durationMs <= 0L) return UNKNOWN_LENGTH_TIMEOUT_MS
        val elapsed = (nowMs - nowPlaying.snapshotAtMs).coerceAtLeast(0L)
        val left = (nowPlaying.durationMs - nowPlaying.positionMs - elapsed).coerceAtLeast(0L)
        return left + END_SLACK_MS
    }

    /** A paused phone keeps the chip this long (a tap still opens the player to resume), then it goes. */
    const val PAUSE_GRACE_MS = 2 * 60_000L

    /** Past the song's end before a silent phone's chip goes (clocks apart, a slow next song). */
    const val END_SLACK_MS = 2 * 60_000L

    const val UNKNOWN_LENGTH_TIMEOUT_MS = 30 * 60_000L
}
