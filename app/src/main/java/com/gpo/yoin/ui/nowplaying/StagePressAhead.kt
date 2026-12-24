package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.collectLatest

/**
 * True from a finger resting on the lyrics until it lifts: time to compose what its tap opens while nothing moves
 * (YOI-160). A tap faster than [StagePressAheadDelayMs] opens as before, composing in the reshape's first frame.
 */
@Stable
internal class StagePressAhead {
    var ahead by mutableStateOf(false)
        private set
    internal var pressed by mutableStateOf(false)

    suspend fun run() {
        snapshotFlow { pressed }.collectLatest { now ->
            // Lifted: the tap's new stage takes a frame or two to arrive, and must find the page still there.
            if (!now) repeat(StagePressReleaseFrames) { withFrameNanos { } }
            ahead = now
        }
    }
}

/** Reports a still finger to [press]; watches only, so taps, swipes and drags go where they went. */
internal fun Modifier.stagePressAhead(press: StagePressAhead, enabled: Boolean): Modifier =
    if (!enabled) this else pointerInput(press) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // On its way somewhere (a swipe, a scroll): nothing to prepare.
            val left = withTimeoutOrNull(StagePressAheadDelayMs) { awaitLift(down, orMove = true) }
            if (left != null) return@awaitEachGesture
            try {
                press.pressed = true
                awaitLift(down, orMove = false)
            } finally {
                press.pressed = false
            }
        }
    }

private suspend fun AwaitPointerEventScope.awaitLift(down: PointerInputChange, orMove: Boolean) {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
        val moved = orMove && change != null &&
            (change.position - down.position).getDistance() > viewConfiguration.touchSlop / 2
        if (change == null || !change.pressed || moved) return
    }
}

internal const val StagePressAheadDelayMs = 40L
private const val StagePressReleaseFrames = 4
