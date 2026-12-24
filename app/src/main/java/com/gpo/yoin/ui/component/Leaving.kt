package com.gpo.yoin.ui.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

/** Content on its way out ([leaving]): still drawn, but it takes no taps and a screen reader skips it. */
internal fun Modifier.leaving(leaving: Boolean): Modifier = if (!leaving) {
    this
} else {
    clearAndSetSemantics { }.takesNoTaps()
}

/** Takes every touch before anything inside sees it, and does nothing with it. */
internal fun Modifier.takesNoTaps(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
