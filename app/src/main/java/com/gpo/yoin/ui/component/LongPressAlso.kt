package com.gpo.yoin.ui.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A long-press on a control that already has its tap (a Material button, a toggle in a button group): held past
 * the long-press timeout without moving, [onLongPress] runs and the rest of the gesture is consumed, so the
 * control's own tap never fires. A tap, a drag or a scroll is left to the control. TalkBack hears [label] as the
 * long-click action. (Long-press Share → Share elsewhere, docs/share-elsewhere.md.)
 */
fun Modifier.alsoOnLongPress(label: String, onLongPress: (() -> Unit)?): Modifier {
    if (onLongPress == null) return this
    return this
        .pointerInput(onLongPress) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var gone = false
                    while (!gone) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        gone = change == null || !change.pressed || change.isConsumed ||
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    }
                    true
                }
                if (released != null) return@awaitEachGesture
                onLongPress()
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
                onLongPress()
                true
            }
        }
}
