/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/PressShapeMorph.kt (rememberPressMorphShape,
 * MorphProgressShape).
 * Changes: hover morphs as well as a press (the pointer's hover is the Mac's "about to press"; owner 2026-12-05,
 * "鼠标悬停 shape 也会变成三角形 和手机一致"); the path is built from Morph.asCubics (no Android Path interop).
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.gpo.yoin.desktop.ported.theme.YoinMotion

/**
 * M3 Expressive press morph (Android's backdrop shapes on Home): while [interactionSource] is hovered or pressed,
 * the shape tweens from [base] to the rounded [MaterialShapes.Triangle] token and springs back when the pointer leaves:
 * on the desktop profile critically damped, ≈ 110 ms, no bounce ([YoinMotion.morphSpec]; owner 2026-12-07, YOI-61),
 * on the phone profile the expressive fast spatial spring (Android `YoinMotion.fastSpatialSpec(role = Expressive)`). One
 * remembered Shape reads the spring in createOutline, so the morph only re-resolves the outline (draw phase).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberPressMorphShape(
    base: RoundedPolygon,
    interactionSource: InteractionSource,
    pressed: RoundedPolygon = MaterialShapes.Triangle,
): Shape {
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val progress = animateFloatAsState(
        targetValue = if (isHovered || isPressed) 1f else 0f,
        animationSpec = YoinMotion.morphSpec(),
        label = "pressShapeMorph",
    )
    val morph = remember(base, pressed) { Morph(base, pressed) }
    return remember(morph, progress) { MorphProgressShape(morph) { progress.value } }
}

/** A [Morph] at [progress], scaled from the unit square (MaterialShapes are normalized) to the layout bounds. */
class MorphProgressShape(private val morph: Morph, private val progress: () -> Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cubics = morph.asCubics(progress().coerceIn(0f, 1f))
        val path = Path()
        cubics.firstOrNull()?.let { path.moveTo(it.anchor0X, it.anchor0Y) }
        cubics.forEach { path.cubicTo(it.control0X, it.control0Y, it.control1X, it.control1Y, it.anchor1X, it.anchor1Y) }
        path.close()
        path.transform(Matrix().apply { scale(size.width, size.height, 1f) })
        return Outline.Generic(path)
    }
}
