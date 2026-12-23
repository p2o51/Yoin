@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

@Composable
internal fun blendMotionReduced(): Boolean = LocalMotionProfile.current == MotionProfile.AdaptiveReduced

/**
 * One state of a Blend surface giving way to another (loading, empty, the list; an add button's plus, spinner
 * and tick): a cross-fade in place. The container keeps its size, so nothing around it moves.
 */
internal fun blendStateSwap(): ContentTransform = ContentTransform(
    targetContentEnter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
    initialContentExit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    sizeTransform = null,
)

/** Rows of a Blend list: a new one fades in, a removed one fades out, the rest glide to their places. */
@Composable
internal fun LazyItemScope.blendItemMotion(glides: Boolean = true): Modifier = Modifier.animateItem(
    fadeInSpec = YoinMotion.effectsSpring(),
    placementSpec = if (glides && !blendMotionReduced()) YoinMotion.spatialSpring() else null,
    fadeOutSpec = YoinMotion.effectsSpring(),
)

/** Content on its way out: a finger and a screen reader no longer reach it. */
internal fun Modifier.leaving(leaving: Boolean): Modifier = if (!leaving) {
    this
} else {
    clearAndSetSemantics { }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

internal val AnimatedContentScope.isLeaving: Boolean
    get() = transition.targetState == EnterExitState.PostExit

/**
 * One list item with two faces (a block's row and its reorder card, a song's row and its skipped row). The item
 * takes the shown face's height at once, so the list moves once, on the items' own placement spring; the faces
 * cross-fade over it.
 */
@Composable
internal fun BlendItemFaces(
    showBack: Boolean,
    front: @Composable () -> Unit,
    back: @Composable () -> Unit,
) {
    val target = if (showBack) 1f else 0f
    val turned = animateFloatAsState(target, YoinMotion.defaultEffectsSpec(), label = "blendItemFaces")
    val settled by remember(target) { derivedStateOf { turned.value == target } }
    Layout(
        content = {
            Box(Modifier.graphicsLayer { alpha = 1f - turned.value }.leaving(showBack && !settled)) {
                if (!showBack || !settled) front()
            }
            Box(Modifier.graphicsLayer { alpha = turned.value }.leaving(!showBack && !settled)) {
                if (showBack || !settled) back()
            }
        },
    ) { measurables, constraints ->
        val faces = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val shown = faces[if (showBack) 1 else 0]
        val other = faces[if (showBack) 0 else 1]
        layout(shown.width, shown.height) {
            other.place(0, 0)
            // On top: the face that stays is the one a finger finds.
            shown.place(0, 0)
        }
    }
}
