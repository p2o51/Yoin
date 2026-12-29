package com.gpo.yoin.ui.navigation.back

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
 * The bar's way back as Now Playing goes down, on the same spring; see [barExit].
 */
internal fun barEnter(travel: BarTravel): EnterTransition = YoinMotion.fadeIn(role = YoinMotionRole.Standard) + if (travel.side != 0) {
    YoinMotion.slideInHorizontally(role = YoinMotionRole.Standard) { travel.side * travel.length(it) }
} else {
    YoinMotion.slideInVertically(role = YoinMotionRole.Standard) { travel.length(it) }
}

/**
 * The bar's way out as Now Playing rises: its own length and no more, on the spring the player rises on. Sent the
 * whole screen's length it was gone within a frame, with the page barely up.
 */
internal fun barExit(travel: BarTravel): ExitTransition = YoinMotion.fadeOut(role = YoinMotionRole.Standard) + if (travel.side != 0) {
    YoinMotion.slideOutHorizontally(role = YoinMotionRole.Expressive) { travel.side * travel.length(it) }
} else {
    YoinMotion.slideOutVertically(role = YoinMotionRole.Expressive) { travel.length(it) }
}

/**
 * Where the bar goes: down (0), or over the [side] edge the capsules sit on (-1 left, 1 right), and how far (px).
 * [length] is given the size of what slides, which is the bar's own only where nothing full-size holds it.
 */
internal class BarTravel(val side: Int = 0, val length: (Int) -> Int = { it })

/**
 * Takes every touch away from what is on its way out while [leaving]. Still drawn, it lies over the page it leaves:
 * a tap meant for the mini player coming back there would press the closing player's own button.
 */
internal fun Modifier.untouchableWhile(leaving: () -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (leaving()) event.changes.forEach { it.consume() }
        }
    }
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
    ) {
        val open = rememberUpdatedState(expanded)
        Box(Modifier.untouchableWhile { !open.value }, propagateMinConstraints = true) { this@AnimatedVisibility.content() }
    }
}
