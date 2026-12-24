package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Whether the keyboard is up or on its way up: false from the moment it starts to leave. `isImeVisible` stays true
 * until its slide is over, so what follows it would come after the slide instead of with it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun isImeStaying(): Boolean {
    val visible = WindowInsets.isImeVisible
    val target = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    val takesRoom by remember(target, density) { derivedStateOf { target.getBottom(density) > 0 } }
    val view = LocalView.current
    return imeStays(visible, takesRoom) {
        ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }
}

/** Whether anything of the keyboard is still on the screen, its way out included. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun isImeOnScreen(): Boolean = WindowInsets.isImeVisible

/** A floating keyboard takes no room at the bottom either, but the window still has one ([windowHasIme]). */
internal inline fun imeStays(visible: Boolean, takesRoom: Boolean, windowHasIme: () -> Boolean): Boolean =
    visible && (takesRoom || windowHasIme())
