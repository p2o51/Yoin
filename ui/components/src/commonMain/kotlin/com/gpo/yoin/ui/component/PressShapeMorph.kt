package com.gpo.yoin.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.gpo.yoin.ui.theme.LocalYoinMotionSpecs
import com.gpo.yoin.ui.theme.toComposePath

/**
 * M3 Expressive press morph: while [interactionSource] is pressed, the shape
 * tweens seamlessly from [base] to the rounded [MaterialShapes.Triangle]
 * token and springs back on release. MaterialShapes are all normalized
 * [RoundedPolygon]s, so any pair morphs cleanly — [Morph] matches their
 * curves and the spatial spring drives one progress float.
 *
 * The returned Shape is one remembered instance that reads the spring's
 * progress in createOutline, so the press only re-resolves the outline (draw
 * phase): background and graphicsLayer clip observe those reads. Nothing
 * recomposes per frame — the same approach as Compose 1.13's
 * MorphPolygonShape, which takes a PolygonShape and so can't take
 * MaterialShapes directly.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberPressMorphShape(
    base: RoundedPolygon,
    interactionSource: InteractionSource,
    pressed: RoundedPolygon = MaterialShapes.Triangle,
    // Holds the pressed shape without a press: the song playing now (YOI-72).
    held: Boolean = false,
    // The pointer resting on it morphs it like a press: the desktop (owner 2026-12-05). A phone has no pointer to rest.
    hoverMorphs: Boolean = false,
): Shape {
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered = hoverMorphs && interactionSource.collectIsHoveredAsState().value
    val progress = animateFloatAsState(
        targetValue = if (isPressed || held || isHovered) 1f else 0f,
        animationSpec = LocalYoinMotionSpecs.current.shapeMorph(),
        label = "pressShapeMorph",
    )
    val morph = remember(base, pressed) { Morph(base, pressed) }
    return remember(morph, progress) { MorphProgressShape(morph) { progress.value } }
}

/**
 * [base] that turns into the rounded [MaterialShapes.Triangle] token while
 * [held] (the song playing now, YOI-72) and back when it lets go, with the
 * press morph's spring. A shape that was never held stays the plain static
 * [base] outline, so a long grid builds no [Morph] for cells that never play.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberHeldMorphShape(
    base: RoundedPolygon,
    held: Boolean,
    target: RoundedPolygon = MaterialShapes.Triangle,
): Shape {
    val baseShape = base.toShape()
    var everHeld by remember { mutableStateOf(held) }
    if (held) everHeld = true
    val progress = animateFloatAsState(
        targetValue = if (held) 1f else 0f,
        animationSpec = LocalYoinMotionSpecs.current.shapeMorph(),
        label = "heldShapeMorph",
    )
    if (!everHeld) return baseShape
    val morph = remember(base, target) { Morph(base, target) }
    return remember(morph, progress) { MorphProgressShape(morph) { progress.value } }
}

/**
 * A [Morph] at [progress], scaled from the unit square to the layout bounds.
 *
 * [progress] is read when the outline is resolved, not in composition: hand it
 * a lambda over animation state and the shape follows the animation with draw
 * / layer invalidations only. Keep one remembered instance per element.
 */
class MorphProgressShape(
    private val morph: Morph,
    private val progress: () -> Float,
) : Shape {
    /** A morph frozen at [progress]. */
    constructor(morph: Morph, progress: Float) : this(morph, { progress })

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        // MaterialShapes polygons are normalized to the unit square — scale
        // the morphed path up to the composable's bounds.
        val matrix = Matrix()
        matrix.scale(size.width, size.height, 1f)
        val path = morph.asCubics(progress().coerceIn(0f, 1f)).toComposePath()
        path.transform(matrix)
        return Outline.Generic(path)
    }
}
