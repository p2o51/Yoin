@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.delay

@Composable
internal fun blendMotionReduced(): Boolean = LocalMotionProfile.current == MotionProfile.AdaptiveReduced

/**
 * One state of a Blend surface giving way to another in the same place (a sheet's loading, empty and list; an add
 * button's plus, spinner and tick): one goes, then the other comes, so no two are ever seen on top
 * of each other. The container keeps its size, so nothing around it moves.
 */
internal fun blendSwap(): ContentTransform = YoinMotion.outThenIn(SwapMs)

private const val SwapMs = 160

/** An add button answers a tap: its plus turns into the tick sooner than a whole surface changes over. */
internal fun blendTick(): ContentTransform = YoinMotion.outThenIn(TickMs)

private const val TickMs = 100

/**
 * Whether the page's list is just turning into its reorder cards or back. A playlist's songs go or come all at once
 * then, and the blocks under them travel over their whole place: the songs are gone before the blocks set off, and
 * come back once the blocks have cleared it. A row on its way out isn't composed again, so its fade asks here as it
 * starts.
 */
@Stable
internal class BlendListTurn(internal var reordering: Boolean) {
    internal var turning = false

    // motion-allow: alpha alone, at a fixed time, once the rows on the move have cleared the place.
    internal val rowIn = SpecAtStart { if (turning) tween(TurnRowInMs, delayMillis = TurnRowInDelayMs) else tween(RowInMs, delayMillis = RowInDelayMs) }
    // motion-allow: alpha alone, over in two frames, before the blocks have moved.
    internal val rowOut = SpecAtStart { if (turning) tween(TurnRowOutMs) else rowOutSpec() }
}

/** An alpha spec chosen as the fade starts. */
@Immutable
internal class SpecAtStart(private val pick: () -> FiniteAnimationSpec<Float>) : FiniteAnimationSpec<Float> {
    override fun <V : AnimationVector> vectorize(
        converter: TwoWayConverter<Float, V>,
    ): VectorizedFiniteAnimationSpec<V> = pick().vectorize(converter)
}

@Composable
internal fun rememberBlendListTurn(reordering: Boolean): BlendListTurn {
    val turn = remember { BlendListTurn(reordering) }
    // After composing and before the list is measured, which is when its rows start to fade.
    SideEffect {
        if (turn.reordering != reordering) turn.turning = true
        turn.reordering = reordering
    }
    LaunchedEffect(turn, reordering) {
        delay(TurnMs)
        turn.turning = false
    }
    return turn
}

/**
 * Rows of a Blend list. The rest glide to their places; a removed row is gone before they reach its spot, and a new
 * one comes once they have cleared it.
 */
@Composable
internal fun LazyItemScope.blendItemMotion(turn: BlendListTurn? = null, glides: Boolean = true): Modifier = Modifier.animateItem(
    // motion-allow: alpha alone, at a fixed time, once the leaving row has cleared the place.
    fadeInSpec = turn?.rowIn ?: tween(RowInMs, delayMillis = RowInDelayMs),
    placementSpec = if (glides && !blendMotionReduced()) {
        YoinMotion.spatialSpring(IntOffset.VisibilityThreshold)
    } else {
        null
    },
    fadeOutSpec = turn?.rowOut ?: rowOutSpec(),
)

// motion-allow: alpha alone, and over at a fixed time: a spring's tail would still be there when the neighbours arrive.
private fun rowOutSpec(): FiniteAnimationSpec<Float> = tween(RowOutMs, easing = LinearOutSlowInEasing)

private const val RowOutMs = 60

private const val RowInDelayMs = 90
private const val RowInMs = 120

/** The blocks have the height of a whole playlist to go. */
private const val TurnRowInDelayMs = 150
private const val TurnRowInMs = 60

/** Two frames: the blocks have hardly set off by then. */
private const val TurnRowOutMs = 30

/** Long enough for every fade of the turn to have started. */
private const val TurnMs = 250L

/** A button's face on its way out: a screen reader hears the one coming in, a finger still finds the button. */
internal fun Modifier.silentWhile(leaving: Boolean): Modifier = if (leaving) clearAndSetSemantics { } else this

internal val AnimatedContentScope.isLeaving: Boolean
    get() = transition.targetState == EnterExitState.PostExit
