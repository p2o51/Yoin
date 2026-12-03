package com.gpo.yoin.ui.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * A right click (a mouse's secondary button, a two-finger trackpad click)
 * calls [onClick]: the context menu a long press opens by touch. The press
 * and its release are taken, so the element's own click never fires for
 * them. Touch and the primary button pass through untouched.
 */
fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier = composed {
    val latest by rememberUpdatedState(onClick)
    pointerInput(Unit) {
        awaitEachGesture {
            val press = awaitPointerEvent(PointerEventPass.Initial)
            if (press.type != PointerEventType.Press || !press.buttons.isSecondaryPressed) return@awaitEachGesture
            press.changes.forEach { it.consume() }
            // Take the rest of this press, release included.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
            latest()
        }
    }
}
