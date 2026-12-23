@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.min

@Composable
internal fun blendMotionReduced(): Boolean = LocalMotionProfile.current == MotionProfile.AdaptiveReduced

/**
 * One state of a Blend surface giving way to another in the same place (loading, empty, the list; the top bar's
 * actions; an add button's plus, spinner and tick): one goes, then the other comes, so no two are ever seen on top
 * of each other. The container keeps its size, so nothing around it moves.
 */
internal fun blendSwap(): ContentTransform = YoinMotion.outThenIn(SwapMs)

private const val SwapMs = 160

/**
 * Rows of a Blend list. The rest glide to their places; a removed row is gone before they reach its spot, and a new
 * one comes once they have cleared it.
 */
@Composable
internal fun LazyItemScope.blendItemMotion(glides: Boolean = true): Modifier = Modifier.animateItem(
    fadeInSpec = tween(RowInMs, delayMillis = RowInDelayMs),
    placementSpec = if (glides && !blendMotionReduced()) {
        YoinMotion.spatialSpring(IntOffset.VisibilityThreshold)
    } else {
        null
    },
    // Alpha alone, and over at a fixed time: a spring's tail would still be there when the neighbours arrive.
    fadeOutSpec = tween(RowOutMs, easing = LinearOutSlowInEasing),
)

private const val RowOutMs = 60

private const val RowInDelayMs = 90
private const val RowInMs = 120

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

/** A button's face on its way out: a screen reader hears the one coming in, a finger still finds the button. */
internal fun Modifier.silentWhile(leaving: Boolean): Modifier = if (leaving) clearAndSetSemantics { } else this

internal val AnimatedContentScope.isLeaving: Boolean
    get() = transition.targetState == EnterExitState.PostExit

/** Where a face's title starts, for [BlendItemFaces]; its baseline is the face's first. */
private val BlendTitleStart = VerticalAlignmentLine(::min)

/** The title both faces of an item have: the faces keep the two on one spot while they change over. */
internal fun Modifier.blendFaceTitle(): Modifier = layout { measurable, constraints ->
    val title = measurable.measure(constraints)
    layout(title.width, title.height, alignmentLines = mapOf(BlendTitleStart to 0)) { title.place(0, 0) }
}

/**
 * One list item with two faces (a block's row and its reorder card). The item
 * takes the shown face's height at once, so the list moves once, on the items' own placement spring. The title
 * travels from its place on one face to its place on the other; the rest of the faces give way one after the
 * other, so two lines are never read on top of each other.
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
    val travels = !blendMotionReduced()
    Layout(
        content = {
            Box(Modifier.leaving(showBack && !settled)) {
                if (!showBack || !settled) front()
            }
            Box(Modifier.leaving(!showBack && !settled)) {
                if (showBack || !settled) back()
            }
        },
    ) { measurables, constraints ->
        val (frontFace, backFace) = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val travelX = if (travels) titleGap(frontFace, backFace, BlendTitleStart) else 0f
        val travelY = if (travels) titleGap(frontFace, backFace, FirstBaseline) else 0f
        val shown = if (showBack) backFace else frontFace
        layout(shown.width, shown.height) {
            // The shown face on top: it is the one a finger finds.
            frontFace.placeWithLayer(0, 0, zIndex = if (showBack) 0f else 1f) {
                alpha = faceAlpha(1f - turned.value)
                translationX = travelX * turned.value
                translationY = travelY * turned.value
            }
            backFace.placeWithLayer(0, 0, zIndex = if (showBack) 1f else 0f) {
                alpha = faceAlpha(turned.value)
                translationX = -travelX * (1f - turned.value)
                translationY = -travelY * (1f - turned.value)
            }
        }
    }
}

private fun titleGap(front: Placeable, back: Placeable, line: AlignmentLine): Float {
    val from = front[line]
    val to = back[line]
    return if (from == AlignmentLine.Unspecified || to == AlignmentLine.Unspecified) 0f else (to - from).toFloat()
}

/** How much of a face is there when the change is [share] of the way to it: nothing until the other is nearly gone. */
private fun faceAlpha(share: Float): Float = ((share - FaceFrom) / (1f - FaceFrom)).coerceIn(0f, 1f)

private const val FaceFrom = 0.4f
