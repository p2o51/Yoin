package com.gpo.yoin.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun rememberActiveOnlySharedContentConfig(
    animatedVisibilityScope: AnimatedVisibilityScope,
    enabled: Boolean = true,
): SharedTransitionScope.SharedContentConfig {
    val transition = animatedVisibilityScope.transition
    val currentEnabled = rememberUpdatedState(enabled)
    return remember(animatedVisibilityScope) {
        object : SharedTransitionScope.SharedContentConfig {
            override val SharedTransitionScope.SharedContentState.isEnabled: Boolean
                get() = currentEnabled.value && transition.currentState != transition.targetState

            override val shouldKeepEnabledForOngoingAnimation: Boolean
                get() = false
        }
    }
}

/**
 * How the pill's title / artist and the hero's grow into each other: SCALED, each laid out once at its own
 * resting size. Remeasured to the flying bounds instead, the hero title was laid out ~150 x 20dp at the
 * start — narrow enough to marquee, so it was clipped to a strip and edge-faded — and popped to its full
 * block only when the bounds were wide enough at the end. Scaled by height from the start edge, the
 * glyphs grow with the bounds and land at their own size.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
internal val NowPlayingHeroTextResize: SharedTransitionScope.ResizeMode =
    SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillHeight, Alignment.CenterStart)

/**
 * How the pill's end of what it shares with Now Playing moves. The two ends are two copies, each flying on its own
 * spec: on the way up the pill's keeps the hero's pace, or it runs ahead and two covers and two titles are seen until
 * it has faded. On the way down the pill's is the one that lands, on its own.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun rememberPillBoundsTransform(): BoundsTransform {
    val scheme = MaterialTheme.motionScheme
    return remember(scheme) {
        val up = YoinMotion.slowSpatialSpec<Rect>(role = YoinMotionRole.Expressive, expressiveScheme = scheme)
        val down = YoinMotion.defaultSpatialSpec<Rect>(role = YoinMotionRole.Standard, expressiveScheme = scheme)
        BoundsTransform { from, to -> pillBoundsSpec(from, to, up, down) }
    }
}

/** [up] where the shared bounds grow, out of the pill; [down] where they go back into it. */
internal fun pillBoundsSpec(from: Rect, to: Rect, up: FiniteAnimationSpec<Rect>, down: FiniteAnimationSpec<Rect>): FiniteAnimationSpec<Rect> =
    if (to.height > from.height) up else down
