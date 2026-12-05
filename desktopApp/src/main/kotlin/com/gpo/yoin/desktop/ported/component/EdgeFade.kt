/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/EdgeFade.kt (Android), vertical edges only.
 * Changes: not `composed` (the pixel sizes are read in the draw phase).
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/** Smoothstep-eased alpha stops from the edge (transparent) to the interior (opaque): no visible onset line. */
private val EdgeToInterior = listOf(0f, 0.104f, 0.352f, 0.648f, 0.896f, 1f).map { Color.Black.copy(alpha = it) }
private val InteriorToEdge = EdgeToInterior.reversed()

/**
 * Soft-masks the top and bottom edges so the content fades out into whatever lies behind it (`DstIn` over an
 * offscreen layer lowers the content's own alpha: no colour overlay, works over the aurora and gradients).
 */
fun Modifier.edgeFade(top: Dp, bottom: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val t = top.toPx().coerceAtMost(size.height / 2)
        val b = bottom.toPx().coerceAtMost(size.height / 2)
        if (t > 0f) {
            drawRect(Brush.verticalGradient(EdgeToInterior, startY = 0f, endY = t), size = Size(size.width, t), blendMode = BlendMode.DstIn)
        }
        if (b > 0f) {
            drawRect(
                Brush.verticalGradient(InteriorToEdge, startY = size.height - b, endY = size.height),
                topLeft = Offset(0f, size.height - b), size = Size(size.width, b), blendMode = BlendMode.DstIn,
            )
        }
    }
