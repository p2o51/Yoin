package com.gpo.yoin.ui.nowplaying

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost

/**
 * YOI-47 (51's pick): a double tap on the Focus cover only ever likes. A liked song stays liked — the heart
 * and its ring play again, nothing is toggled. The like itself is the ♡ button's own call; this gate keeps
 * a second double tap from reaching that toggle before the first like has landed in the state.
 */
internal class FocusLikeGate(private val holdMs: Long = FocusLikeHoldMs) {
    private var pendingSong: String? = null
    private var pendingAt = 0L

    /** Whether this double tap calls the like: only for a song not liked, and not while a like for it is on its way. */
    fun shouldLike(songId: String, starred: Boolean, nowMs: Long): Boolean {
        if (starred) return false
        if (pendingSong == songId && nowMs - pendingAt < holdMs) return false
        pendingSong = songId
        pendingAt = nowMs
        return true
    }
}

/** How long a like on its way holds back another (the state normally answers well within it). */
internal const val FocusLikeHoldMs = 3_000L

/**
 * The cover's double tap in Focus, or null where this service has no favourites (a single tap then exits
 * at once): like the song through [onToggleFavorite] (the ♡ button's own action) unless it is liked
 * already, and show the heart where the tap landed ([FocusInkHost.likeRequest], root px).
 */
@Composable
internal fun rememberFocusLike(
    state: NowPlayingUiState.Playing,
    onToggleFavorite: () -> Unit,
    host: FocusInkHost?,
): ((Offset) -> Unit)? {
    if (!state.serviceFeatures.supportsFavorites) return null
    val gate = remember { FocusLikeGate() }
    val haptics = rememberYoinHaptics()
    val now by rememberUpdatedState(state)
    val toggle by rememberUpdatedState(onToggleFavorite)
    return remember(gate, host, haptics) {
        { at: Offset ->
            val s = now
            if (gate.shouldLike(s.songId, s.isStarred, SystemClock.uptimeMillis())) toggle()
            haptics.performClick()
            host?.likeRequest = floatArrayOf(at.x, at.y)
        }
    }
}
