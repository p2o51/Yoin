package com.gpo.yoin.ui.navigation.back

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.gpo.yoin.ui.component.SeamBarFieldShown
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * Original independent visibility clock; shared bounds retain their native springs.
 * The bar's halftone field (seams' bottom field) follows the same target, so it
 * fades as Now Playing starts to rise and grows back once it has collapsed.
 */
@Composable
fun OverlayChromeVisibility(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition,
    exit: ExitTransition,
    enabled: Boolean = true,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    SeamBarFieldShown(shown = !expanded && enabled)
    AnimatedVisibility(
        visible = !expanded && enabled,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content,
    )
}

/**
 * The NP entrance/exit, on every window (51, YOI-146 / YOI-151): rises from the bottom on the
 * Expressive spatial spring with a fade, and goes back down the same way. Nothing enters or
 * leaves by a side edge — Now Playing only ever opens full window. [alreadyOffscreen]: the Focus
 * ink departure already carried the player off screen, so there is nothing left to animate.
 */
@Composable
fun OverlayPlayerVisibility(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    alreadyOffscreen: Boolean = false,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = expanded,
        modifier = modifier,
        enter = YoinMotion.slideInVertically(role = YoinMotionRole.Expressive) { it } +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = if (alreadyOffscreen) {
            ExitTransition.None
        } else {
            YoinMotion.slideOutVertically(role = YoinMotionRole.Standard) { it } +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        },
        content = content,
    )
}
