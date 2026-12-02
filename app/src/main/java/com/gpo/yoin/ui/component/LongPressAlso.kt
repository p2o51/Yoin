package com.gpo.yoin.ui.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A long-press on a control that already has its tap (a Material button, a toggle in a button group): held past
 * the long-press timeout without moving, [onLongPress] runs and the rest of the gesture is consumed, so the
 * control's own tap never fires. A tap, a drag or a scroll is left to the control. TalkBack hears [label] as the
 * long-click action. (Long-press Share → Share elsewhere, docs/share-elsewhere.md.)
 *
 * Device bug 2026-12-02 (the track menu's Share fell through to its tap): the toggle buttons there widen while
 * pressed, so the finger "moved" in the button's own coordinates and the hold read as a drag. Movement is measured
 * in the window ([positionInRoot]), and the gesture reads the latest [onLongPress] (a control that recomposes
 * while pressed hands a new lambda each time; restarting the detector would drop the hold).
 */
@Composable
fun Modifier.alsoOnLongPress(label: String, onLongPress: (() -> Unit)?): Modifier {
    val current by rememberUpdatedState(onLongPress)
    val origin = remember { OriginHolder() }
    if (onLongPress == null) return this
    return this
        .onGloballyPositioned { origin.value = it.positionInRoot() }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val downAt = down.position + origin.value
                val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var gone = false
                    while (!gone) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        gone = change == null || !change.pressed || change.isConsumed ||
                            (change.position + origin.value - downAt).getDistance() > viewConfiguration.touchSlop
                    }
                    true
                }
                if (released != null) return@awaitEachGesture
                val hold = current ?: return@awaitEachGesture
                hold()
                // Ours from here: the control sees a cancelled press, not a tap.
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed }) break
                }
            }
        }
        .semantics {
            onLongClick(label = label) {
                current?.invoke()
                true
            }
        }
}

/** Where the control sits in the window, read by the gesture (not state: nothing redraws for it). */
private class OriginHolder {
    var value: Offset = Offset.Zero
}
