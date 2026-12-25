package com.gpo.yoin.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionSpeed

/**
 * Something opaque taking another look in its own place (a card in another tone, a card with another line): the new
 * one fades in over the old one, which stays whole until it is covered. A cross-fade would let the page show through
 * both half-way. Only for content that fills the same bounds before and after.
 *
 * Changed again on the way, the next one fades in over what is there. That is why this is not an AnimatedContent:
 * it drops the first of three at once, and the page shows through the second.
 *
 * Nothing plays on the first composition. Reduced motion, or [animate] false: a plain swap.
 */
@Composable
internal fun <T> FadeOver(
    target: T,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    speed: YoinMotionSpeed = YoinMotionSpeed.Default,
    content: @Composable (T) -> Unit,
) {
    val still = !animate || LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val spec = when (speed) {
        YoinMotionSpeed.Fast -> YoinMotion.fastEffectsSpec<Float>(role = YoinMotionRole.Standard)
        YoinMotionSpeed.Default -> YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard)
        YoinMotionSpeed.Slow -> YoinMotion.slowEffectsSpec(role = YoinMotionRole.Standard)
    }
    // Bottom to top; only the last one is left once it has covered the others.
    val copies = remember { mutableStateListOf(FadeOverCopy(target, alpha = 1f)) }
    if (copies.last().value != target) {
        if (still) copies.clear()
        copies += FadeOverCopy(target, alpha = if (still) 1f else 0f)
    }
    Box(modifier, propagateMinConstraints = true) {
        copies.forEach { copy ->
            key(copy) {
                LaunchedEffect(Unit) {
                    if (copy.alpha.value < 1f) copy.alpha.animateTo(1f, spec)
                    val below = copies.indexOf(copy)
                    if (below > 0) copies.removeRange(0, below)
                }
                Box(Modifier.graphicsLayer { alpha = copy.alpha.value }, propagateMinConstraints = true) {
                    content(copy.value)
                }
            }
        }
    }
}

/** One showing of a value, compared by identity: going back to one that is still there is a new fade, not a cut. */
private class FadeOverCopy<T>(val value: T, alpha: Float) {
    val alpha = Animatable(alpha)
}
