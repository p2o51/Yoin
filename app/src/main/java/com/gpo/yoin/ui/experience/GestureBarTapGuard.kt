package com.gpo.yoin.ui.experience

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Takes the touches that land in the window's bottom navigation-bar inset, so
 * the page drawn edge-to-edge beneath it never reacts to them (YOI-89).
 *
 * Every page scrolls on under the gesture handle, behind the floating bar. A
 * finger setting off to swipe home, or just resting near the handle, reaches
 * the window first (the system only takes the touch once the swipe is clear),
 * and the card or row scrolled under the handle took it as a tap. Nothing of
 * Yoin's own is meant to be pressed there: the floating bar, the snackbars,
 * the Open-in card and the side capsules all sit above the inset.
 *
 * Place it as the LAST child of the window's root, over everything: Compose
 * hands a touch to the topmost sibling with pointer input only, so the strip
 * shields whatever is under it. It draws nothing, takes no layout space (its
 * own full-size box only aligns it), and has no semantics, so TalkBack and
 * keyboard focus pass it by; TalkBack's explore-by-touch still reaches the row
 * under the handle, which is fine for a user who is not swiping home.
 *
 * What it does not change:
 * - A scroll or drag that starts above the strip keeps its pointer when the
 *   finger moves into it (a pointer stays with what it first touched).
 * - 3-button navigation: the bar there is the system's and takes its own
 *   touches already, so the strip under it never sees one.
 * - The keyboard is its own window over the bottom of the screen; the strip
 *   under it gets nothing while it is up.
 * - A side navigation bar (landscape 3-button) has no bottom inset: the strip
 *   is 0 tall. Hidden navigation bars likewise.
 * - Dialogs, popups and `YoinModalBottomSheet` are windows of their own and
 *   have their own (unguarded) bottoms.
 *
 * @param insets the inset to guard; only its bottom edge is read. A parameter
 *   so tests can give a host without a navigation bar a gesture handle.
 */
@Composable
fun GestureBarTapGuard(insets: WindowInsets = WindowInsets.navigationBars) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsBottomHeight(insets)
                .pointerInput(Unit) {
                    // Take the whole gesture, down to the last finger up.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                },
        )
    }
}
