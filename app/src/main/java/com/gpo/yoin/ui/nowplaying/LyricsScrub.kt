package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.gpo.yoin.ui.experience.YoinHaptics
import com.gpo.yoin.ui.nowplaying.focusink.focusScrubOnCancel
import kotlin.math.abs

/*
 * YOI-70 (51): the lyrics page's hold-and-drag, as Focus has it. Hold a line (the long-press timeout, unmoved: a
 * drag before it is the list's own scroll), then drag: the list follows the finger and the line at the reading seat
 * lights as the one a release jumps to; let go to seek there (the page then follows the song again from it), or on
 * the oval × above the hold to leave everything as it was (the page glides back to the line being sung).
 */

/** A hold-and-drag on the lyrics page in progress; snapshot state, read by the rows and the ×. */
@Stable
class LyricsScrubState {
    /** The list item lit as the release's target (−1: no scrub). */
    var item by mutableStateOf(-1)

    /** Where the hold landed (px, the list box's own space); NaN with no scrub. */
    var holdX by mutableStateOf(Float.NaN)
    var holdY by mutableStateOf(Float.NaN)

    /** The finger is on the ×. */
    var cancel by mutableStateOf(false)

    val active: Boolean get() = item >= 0
}

/**
 * The gesture on the box holding the list. [lineStartMs] gives a list item's line start (null for anything but a
 * timed line); [seat] the reading seat (0..1 of the box's height); [onStart] runs as the scrub takes over (the page
 * stops following); [onSeek] / [onCancel] at the end.
 */
internal fun Modifier.lyricsScrub(
    state: LyricsScrubState,
    listState: LazyListState,
    enabled: () -> Boolean,
    seat: () -> Float,
    lineStartMs: (item: Int) -> Long?,
    haptics: YoinHaptics,
    onStart: () -> Unit,
    onSeek: (Long) -> Unit,
    onCancel: () -> Unit,
): Modifier = pointerInput(state, listState) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled()) return@awaitEachGesture
        val p = down.position
        val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed || (ch.position - p).getDistance() > viewConfiguration.touchSlop) break
            }
            true
        }
        if (endedEarly != null) return@awaitEachGesture
        fun targetItem(): Int {
            val info = listState.layoutInfo
            val seatY = info.viewportStartOffset + (info.viewportEndOffset - info.viewportStartOffset) * seat()
            return info.visibleItemsInfo
                .filter { lineStartMs(it.index) != null }
                .minByOrNull { abs(it.offset + it.size / 2f - seatY) }
                ?.index ?: -1
        }
        if (targetItem() < 0) return@awaitEachGesture
        onStart()
        haptics.performLongPress()
        state.holdX = p.x
        state.holdY = p.y
        state.cancel = false
        state.item = targetItem()
        var lastY = p.y
        var released = false
        try {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                ch.consume()
                val onCancel = focusScrubOnCancel(ch.position.x / density, ch.position.y / density, p.x / density, p.y / density)
                if (onCancel != state.cancel) {
                    state.cancel = onCancel
                    haptics.performSegmentTick()
                }
                // the list follows the finger (up = on through the song), and the line at the seat lights
                val dy = ch.position.y - lastY
                lastY = ch.position.y
                if (dy != 0f) listState.dispatchRawDelta(-dy)
                val t = targetItem()
                if (t >= 0 && t != state.item) {
                    state.item = t
                    haptics.performSegmentTick()
                }
                if (!ch.pressed) {
                    released = true
                    break
                }
            }
        } finally {
            val item = state.item
            val cancelled = !released || state.cancel
            state.item = -1
            state.holdX = Float.NaN
            state.holdY = Float.NaN
            state.cancel = false
            val ms = lineStartMs(item)
            if (!cancelled && ms != null) onSeek(ms) else onCancel()
        }
    }
}

/** The × of a lyrics-page scrub, over the list box. */
internal fun Modifier.lyricsScrubCancelMark(state: LyricsScrubState, surface: Color, ink: Color, hot: Color, onHot: Color): Modifier =
    drawWithContent {
        drawContent()
        if (!state.active || state.holdX.isNaN()) return@drawWithContent
        drawScrubCancelMark(state.holdX, state.holdY, state.cancel, surface, ink, hot, onHot)
    }
