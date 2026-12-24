package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.util.lerp

/**
 * A stage length between its rest, focus and expanded values: rest ⇄ focus by [NowPlayingStageProgress.immersive],
 * then ⇄ expanded by [NowPlayingStageProgress.detail].
 *
 * Call it where the length is USED (a layout or draw block, a `() -> Dp`), never in the composition of the
 * player: read there, every frame of the stage spring recomposed the whole page before laying it out (YOI-160).
 */
internal fun NowPlayingStageProgress.stageDp(rest: Dp, focus: Dp, expanded: Dp): Dp =
    lerpDp(lerpDp(rest, focus, immersive), expanded, detail)

/** `Modifier.height` with the height read at layout: a changing [height] lays out again without recomposing. */
internal fun Modifier.liveHeight(height: () -> Dp): Modifier = this then LiveSizeElement(width = null, height = height)

/** `Modifier.width` with the width read at layout: a changing [width] lays out again without recomposing. */
internal fun Modifier.liveWidth(width: () -> Dp): Modifier = this then LiveSizeElement(width = width, height = null)

/**
 * A slot that closes sideways over its content. Normally (0) the content is squeezed and cut with it; [whole] (1), it
 * keeps its own width and shows past the slot, so what is leaving can fade as itself. Between, some of each: it is up
 * to [full] wide and is cut up to [full] past the slot. Once it is [gone] the slot cuts it again, whatever [whole]
 * says: unseen content must take no taps from what lies beside the slot.
 */
internal fun Modifier.clipSlot(full: Dp, whole: () -> Float, gone: () -> Boolean): Modifier = this
    .graphicsLayer {
        val share = whole()
        val cut = share <= 0f || gone()
        clip = cut || share < 1f
        shape = if (cut || share >= 1f) RectangleShape else PastSlotShape(full.toPx() * share)
    }
    .layout { measurable, constraints ->
        val share = whole()
        val placeable = measurable.measure(
            when {
                share <= 0f -> constraints
                share >= 1f -> constraints.copy(maxWidth = Constraints.Infinity)
                else -> constraints.copy(
                    maxWidth = maxOf(constraints.maxWidth, lerp(constraints.maxWidth, full.roundToPx(), share)),
                )
            },
        )
        layout(constraints.constrainWidth(placeable.width), placeable.height) { placeable.place(0, 0) }
    }

/** The slot's own rectangle, [reach] px larger on every side. */
private data class PastSlotShape(val reach: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(size.toRect().inflate(reach))
}

/**
 * How far the portrait rating leaves whole ([clipSlot]) with [focus] and the lyrics [page] both under way, each 0..1:
 * wholly for Focus alone, not at all for the page alone. Where the two overlap (the page opened while Focus is still
 * leaving, or the reverse) one runs into the other without a step; at rest, where they meet, they look the same.
 */
internal fun ratingWhole(focus: Float, page: Float): Float = if (focus <= 0f) 0f else focus / (focus + page)

/** The portrait rating's way sideways, in [margin]'s and [column]'s unit. */
internal fun ratingShift(focus: Float, page: Float, margin: Float, column: Float, slide: Float): Float {
    // Its slot closes under it: this keeps it inside the screen's margin.
    val inside = margin * focus * (2f - focus) - column * focus
    return lerp(slide * maxOf(focus, page), inside, ratingWhole(focus, page))
}

private data class LiveSizeElement(
    val width: (() -> Dp)?,
    val height: (() -> Dp)?,
) : ModifierNodeElement<LiveSizeNode>() {
    override fun create() = LiveSizeNode(width, height)

    override fun update(node: LiveSizeNode) = node.update(width, height)

    override fun InspectorInfo.inspectableProperties() {
        name = "liveSize"
    }
}

private class LiveSizeNode(
    width: (() -> Dp)?,
    height: (() -> Dp)?,
) : Modifier.Node(),
    LayoutModifierNode {
    // Named apart from the constructor's: the derived lengths below are initializers, and there a parameter of the
    // same name wins over the property, so they would keep the FIRST lengths through every later window.
    private var liveWidth by mutableStateOf(width)
    private var liveHeight by mutableStateOf(height)

    // The density is state here: the derived lengths below keep their value until something they READ changes.
    private var density by mutableStateOf<Density?>(null)

    // Whole pixels, derived: a slot whose length doesn't change in this reshape is not laid out by it.
    private val widthPx = derivedStateOf { px(liveWidth) }
    private val heightPx = derivedStateOf { px(liveHeight) }

    override fun onAttach() {
        density = requireDensity()
    }

    override fun onDensityChange() {
        density = requireDensity()
    }

    fun update(width: (() -> Dp)?, height: (() -> Dp)?) {
        liveWidth = width
        liveHeight = height
    }

    private fun px(length: (() -> Dp)?): Int? = density?.run { length?.invoke()?.roundToPx()?.coerceAtLeast(0) }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        // The same sizing as Modifier.width / Modifier.height: the parent's bounds win.
        val w = widthPx.value
        val h = heightPx.value
        val placeable = measurable.measure(
            constraints.constrain(
                Constraints(
                    minWidth = w ?: 0,
                    maxWidth = w ?: Constraints.Infinity,
                    minHeight = h ?: 0,
                    maxHeight = h ?: Constraints.Infinity,
                ),
            ),
        )
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

/**
 * Keeps the content's height while [held], for what a reshape would otherwise lay out again on every frame to no
 * visible end: a page off screen, the cover under its flight, the tools pinned to the slot's foot. The node
 * itself still takes the height it is given; once [held] ends the content is measured at that height again.
 *
 * Put it on a wrapper around the content, so the content's own node is not laid out either.
 *
 * @param grows while held, follow a height above the kept one (never below it).
 * @param alignment where the kept content sits in the live height.
 */
internal fun Modifier.holdHeight(
    grows: Boolean = false,
    alignment: Alignment.Vertical = Alignment.Top,
    held: () -> Boolean,
): Modifier = this then HoldHeightElement(held, grows, alignment)

private data class HoldHeightElement(
    val held: () -> Boolean,
    val grows: Boolean,
    val alignment: Alignment.Vertical,
) : ModifierNodeElement<HoldHeightNode>() {
    override fun create() = HoldHeightNode(held, grows, alignment)

    override fun update(node: HoldHeightNode) = node.update(held, grows, alignment)

    override fun InspectorInfo.inspectableProperties() {
        name = "holdHeight"
    }
}

private class HoldHeightNode(
    held: () -> Boolean,
    private var grows: Boolean,
    private var alignment: Alignment.Vertical,
) : Modifier.Node(),
    LayoutModifierNode {
    private var latestHeld by mutableStateOf(held)
    private val isHeld = derivedStateOf { latestHeld() }
    private var keptHeight = -1

    fun update(held: () -> Boolean, grows: Boolean, alignment: Alignment.Vertical) {
        latestHeld = held
        this.grows = grows
        this.alignment = alignment
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        if (!constraints.hasFixedHeight) {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
        }
        val given = constraints.maxHeight
        val height = when {
            !isHeld.value || keptHeight < 0 -> given
            grows -> maxOf(keptHeight, given)
            else -> keptHeight
        }
        keptHeight = height
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        return layout(placeable.width, given) { placeable.placeRelative(0, alignment.align(height, given)) }
    }
}
