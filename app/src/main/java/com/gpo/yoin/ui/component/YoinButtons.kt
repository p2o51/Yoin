package com.gpo.yoin.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonElevation
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion

/*
 * Yoin's buttons (YOI-75): nothing rises off the page under a mouse, a trackpad or a finger.
 * Material's filled and tonal buttons, toggle buttons, split buttons and filter chips cast a
 * shadow while hovered, and FABs lift further; Yoin's cast none (elevation null, or a FAB's
 * four elevations equal). A press answers with M3 Expressive's squeeze instead, kept light:
 * the pill's corners tighten to 12dp ([YoinButtonDefaults.shapes]) and the button scales to
 * [YoinButtonDefaults.PressedScale] on the fast spatial spring ([pressSqueeze]). A hover keeps
 * only the state layer: no shadow, no scale. The desktop app's YoinButtons.kt is the same spec.
 *
 * A control that already answers a press its own way (a Button Group's neighbour compression,
 * a split button's or toggle button's shape morph, [elasticPress], the transport keys' stretch)
 * only drops the shadow: a second squeeze on top would fight it.
 */

internal object YoinButtonDefaults {
    /** A pill at rest; while pressed the corners tighten to 12dp (M3 Expressive's press morph). */
    val shapes: ButtonShapes = ButtonShapes(
        shape = RoundedCornerShape(percent = 50),
        pressedShape = RoundedCornerShape(12.dp),
    )

    /** How far a press squeezes a button: light, a few pixels on a pill. */
    const val PressedScale = 0.97f

    /**
     * What M3's `shapes` overload pads a button by when given nothing (its 40dp size's
     * 16dp sides). A button that was on that overload keeps its width with this.
     */
    val ExpressiveContentPadding: PaddingValues
        get() = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight)

    /** A FAB's resting elevation (M3's level 3), now also its pressed, focused and hovered one. */
    val FabElevation: Dp = 6.dp

    /** M3's FAB shadow, held still: the same at rest, never lifting under a pointer or a press. */
    @Composable
    fun fabElevation(): FloatingActionButtonElevation = FloatingActionButtonDefaults.elevation(
        defaultElevation = FabElevation,
        pressedElevation = FabElevation,
        focusedElevation = FabElevation,
        hoveredElevation = FabElevation,
    )
}

/**
 * M3 Expressive's press squeeze: while [interactionSource] is pressed the content scales to
 * [YoinButtonDefaults.PressedScale] on the fast spatial spring, and springs back on release.
 * A hover doesn't move it. Reduced motion (battery saver, low RAM, "remove animations") holds
 * it still. The scale is read in the layer, so a press never recomposes.
 */
internal fun Modifier.pressSqueeze(interactionSource: InteractionSource): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val still = LocalMotionProfile.current == MotionProfile.AdaptiveReduced ||
        rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val scale = animateFloatAsState(
        targetValue = if (pressed && !still) YoinButtonDefaults.PressedScale else 1f,
        animationSpec = YoinMotion.fastSpatialSpec(),
        label = "pressSqueeze",
    )
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** M3's filled [Button] the Yoin way: no shadow on hover, the press squeeze instead. */
@Composable
internal fun YoinButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shapes: ButtonShapes = YoinButtonDefaults.shapes,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier.pressSqueeze(source),
        enabled = enabled,
        colors = colors,
        elevation = null,
        border = border,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** M3's [FilledTonalButton] the Yoin way: no shadow on hover, the press squeeze instead. */
@Composable
internal fun YoinFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shapes: ButtonShapes = YoinButtonDefaults.shapes,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier.pressSqueeze(source),
        enabled = enabled,
        colors = colors,
        elevation = null,
        border = border,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/**
 * M3's [ExtendedFloatingActionButton] (the one that folds its label away) the Yoin way: its
 * resting shadow stays, but it never lifts under a pointer or a press; the press squeezes it.
 */
@Composable
internal fun YoinExtendedFloatingActionButton(
    text: @Composable () -> Unit,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = contentColorFor(containerColor),
) {
    val source = remember { MutableInteractionSource() }
    ExtendedFloatingActionButton(
        text = text,
        icon = icon,
        onClick = onClick,
        modifier = modifier.pressSqueeze(source),
        expanded = expanded,
        containerColor = containerColor,
        contentColor = contentColor,
        elevation = YoinButtonDefaults.fabElevation(),
        interactionSource = source,
    )
}
