package com.gpo.yoin.wear.ui.nowplaying

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.timeTextCurvedText
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.wear.R
import kotlin.math.abs
import kotlinx.coroutines.delay

/** The player's progress as the ring and the top of the dial show it, run from the last snapshot ([WearClock]). */
object PlaybackProgress {
    /** "1:23 / 4:56" (current / total); just "1:23" while the length is unknown. */
    fun label(positionMs: Long, durationMs: Long): String =
        if (durationMs > 0L) "${time(positionMs.coerceAtMost(durationMs))} / ${time(durationMs)}" else time(positionMs)

    /** "4:05", or "1:02:03" past an hour. */
    fun time(ms: Long): String {
        val seconds = ms.coerceAtLeast(0L) / 1_000L
        val hours = seconds / 3_600L
        val minutes = seconds / 60L % 60L
        val rest = (seconds % 60L).toString().padStart(2, '0')
        return if (hours > 0L) "$hours:${minutes.toString().padStart(2, '0')}:$rest" else "$minutes:$rest"
    }

    /**
     * Whether [next] is a jump from [shown] rather than the same song running on: another song, or a position more
     * than [SNAP_TOLERANCE_MS] off where [shown]'s clock has it by [nowMs] (a seek, a restart). A jump is shown at
     * once; only the running clock is eased.
     */
    fun jumps(shown: WearNowPlaying?, next: WearNowPlaying, nowMs: Long): Boolean {
        shown ?: return false
        if (shown.trackId != next.trackId) return true
        return abs(WearClock.positionAt(shown, nowMs) - WearClock.positionAt(next, nowMs)) > SNAP_TOLERANCE_MS
    }

    /** How long until [positionMs] reaches its next whole second, a moment past it so the label has turned. */
    fun msToNextSecond(positionMs: Long): Long = TICK_MS - positionMs.coerceAtLeast(0L) % TICK_MS + TICK_SLACK_MS

    /** Counts the jumps among the snapshots shown one after another; the ring starts afresh on each. */
    class Course {
        private var shown: WearNowPlaying? = null
        private var count = 0

        fun follow(next: WearNowPlaying, nowMs: Long): Int {
            if (jumps(shown, next, nowMs)) count++
            shown = next
            return count
        }
    }

    const val SNAP_TOLERANCE_MS = 2_000L
    private const val TICK_MS = 1_000L
    private const val TICK_SLACK_MS = 15L
}

/**
 * The watch's clock for the player, shared by the ring and the time at the top so they turn together: once a second
 * on the song's second while [np] plays and the app is resumed (never in ambient or behind another app), at rest
 * otherwise. [fixedNowMs] pins it (screenshots).
 */
@Composable
fun rememberPlaybackNow(np: WearNowPlaying?, fixedNowMs: (() -> Long)? = null): State<Long> {
    val clock = fixedNowMs ?: System::currentTimeMillis
    val now = remember { mutableLongStateOf(clock()) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(np, lifecycle) {
        now.longValue = clock()
        if (np == null || !np.playing || np.connecting || fixedNowMs != null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now.longValue = clock()
                delay(PlaybackProgress.msToNextSecond(WearClock.positionAt(np, now.longValue)))
            }
        }
    }
    return now
}

/** The player's top line in place of the clock: where the song is and how long it runs, curved like [TimeText]. */
@Composable
fun PlaybackTimeText(np: WearNowPlaying, now: State<Long>) {
    val positionMs = WearClock.positionAt(np, now.value)
    val label = PlaybackProgress.label(positionMs, np.durationMs)
    val description = if (np.durationMs > 0L) {
        stringResource(
            R.string.wear_cd_progress,
            PlaybackProgress.time(positionMs),
            PlaybackProgress.time(np.durationMs)
        )
    } else {
        label
    }
    TimeText(modifier = Modifier.clearAndSetSemantics { contentDescription = description }) {
        timeTextCurvedText(label)
    }
}
