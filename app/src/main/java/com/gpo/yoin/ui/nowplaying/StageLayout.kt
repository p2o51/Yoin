package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.lerp as lerpDp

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
 * A slot that closes sideways over its content. Normally the content is squeezed and cut with it; [whole], it keeps
 * its own width and shows past the slot, so what is leaving can fade as itself.
 */
internal fun Modifier.clipSlot(whole: () -> Boolean): Modifier = this
    .graphicsLayer { clip = !whole() }
    .layout { measurable, constraints ->
        val placeable = measurable.measure(
            if (whole()) constraints.copy(maxWidth = Constraints.Infinity) else constraints,
        )
        layout(constraints.constrainWidth(placeable.width), placeable.height) { placeable.place(0, 0) }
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
