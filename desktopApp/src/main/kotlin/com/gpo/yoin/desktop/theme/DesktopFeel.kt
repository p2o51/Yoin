package com.gpo.yoin.desktop.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import kotlinx.coroutines.launch

/**
 * The desktop's state layer (YOI-61), Yoin's `LocalIndication` on the Mac in place of Material's ripple: the content
 * colour at [HOVER_ALPHA] while the pointer is over the control and at [PRESS_ALPHA] while it is held down, drawn the
 * frame after the event and gone the frame after it ends — no ripple, no fade, as AppKit and Spotify. Draw-only: hover
 * and press never recompose the control.
 */
object DesktopStateLayer : IndicationNodeFactory {
    const val HOVER_ALPHA = 0.08f
    const val PRESS_ALPHA = 0.12f

    override fun create(interactionSource: InteractionSource): DelegatableNode = StateLayerNode(interactionSource, null, 0.dp)

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = javaClass.hashCode()

    /** The layer's alpha for a control that is [hovered] / [pressed] (pressed wins). */
    fun alphaFor(hovered: Boolean, pressed: Boolean): Float = when {
        pressed -> PRESS_ALPHA
        hovered -> HOVER_ALPHA
        else -> 0f
    }
}

/**
 * The same state layer drawn as [shape] grown by [outset] on every side, over content that is NOT clipped to it (YOI-95):
 * a cover card's words run to the card's edge, and clipping the card to its rounded hover shape shaved the first letter
 * of its last line (the owner's "LLIT" for "ILLIT"). The layer may reach past the card into the gap around it.
 */
data class ShapedStateLayer(val shape: Shape, val outset: Dp = 0.dp) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = StateLayerNode(interactionSource, shape, outset)
}

private class StateLayerNode(private val source: InteractionSource, private val shape: Shape?, private val outset: Dp) :
    Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {
    private val hovers = ArrayList<HoverInteraction.Enter>(1)
    private val presses = ArrayList<PressInteraction.Press>(1)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { i ->
                when (i) {
                    is HoverInteraction.Enter -> hovers += i
                    is HoverInteraction.Exit -> hovers -= i.enter
                    is PressInteraction.Press -> presses += i
                    is PressInteraction.Release -> presses -= i.press
                    is PressInteraction.Cancel -> presses -= i.press
                }
                invalidateDraw()
            }
        }
    }

    override fun onDetach() {
        hovers.clear()
        presses.clear()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = DesktopStateLayer.alphaFor(hovers.isNotEmpty(), presses.isNotEmpty())
        if (a <= 0f) return
        val color = currentValueOf(LocalContentColor).copy(alpha = a)
        if (shape == null) {
            drawRect(color)
            return
        }
        val o = outset.toPx()
        val outline = shape.createOutline(Size(size.width + 2 * o, size.height + 2 * o), layoutDirection, this)
        translate(-o, -o) { drawOutline(outline, color) }
    }
}

/**
 * Material components' motion on the desktop (YOI-61): critically damped and short — spatial ≈ 66 ms, effects ≈ 86 ms
 * (fast: none) — instead of `MotionScheme.expressive()`'s phone springs.
 */
object DesktopMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = YoinMotion.spatialSpring()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = YoinMotion.fastSpatialSpring()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = YoinMotion.slowSpatialSpring()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = YoinMotion.defaultEffectsSpec()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = YoinMotion.fastEffectsSpec()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = YoinMotion.slowEffectsSpec()
}

/**
 * Yoin's scrollbar (YOI-61): always shown on long lists, 8 dp, a pill in the content colour at 25 % (50 % under the
 * pointer, at once).
 */
@Composable
fun yoinScrollbarStyle(): ScrollbarStyle {
    val ink = MaterialTheme.colorScheme.onSurface
    return androidx.compose.runtime.remember(ink) {
        ScrollbarStyle(
            minimalHeight = 32.dp,
            thickness = 8.dp,
            shape = CircleShape,
            hoverDurationMillis = 0,
            unhoverColor = ink.copy(alpha = 0.25f),
            hoverColor = ink.copy(alpha = 0.50f),
        )
    }
}
