package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.union
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.flow.first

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

/**
 * The keyboard's room for a sheet that brings it along ([insets], [sheetImeInsets]): all of it from the moment it
 * sets off, until both are up. Growing with it frame by frame, the sheet stood still, went under it and rose again.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun risingWithKeyboard(sheetState: SheetState, leaving: Boolean, insets: WindowInsets): WindowInsets {
    val target = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    var rising by remember { mutableStateOf(true) }
    LaunchedEffect(sheetState, insets, target, density) {
        snapshotFlow { !sheetState.moving && insets.getBottom(density) >= target.getBottom(density) }.first { it }
        rising = false
    }
    return if (rising && !leaving) insets.union(target) else insets
}

/** Whether anything of the keyboard is still on the screen, its way out included. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun isImeOnScreen(): Boolean = WindowInsets.isImeVisible

/** A floating keyboard takes no room at the bottom either, but the window still has one ([windowHasIme]). */
internal inline fun imeStays(visible: Boolean, takesRoom: Boolean, windowHasIme: () -> Boolean): Boolean =
    visible && (takesRoom || windowHasIme())
