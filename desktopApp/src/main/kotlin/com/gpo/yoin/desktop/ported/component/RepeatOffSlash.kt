/* Ported from app/src/main/java/com/gpo/yoin/ui/nowplaying/PlaybackControls.kt (Android), repeatOffSlash. */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import com.gpo.yoin.shared.tokens.YoinTokens

/**
 * A diagonal stroke across a play-mode symbol for repeat off, [progress] of it drawn from the
 * top-left. It cuts a gap in the symbol, not in what is behind, so it reads over the strands it
 * crosses on any container ([YoinTokens.RepeatOffSlash]).
 */
fun Modifier.repeatOffSlash(progress: Float, color: Color): Modifier = drawWithContent {
    if (progress <= 0f) {
        drawContent()
        return@drawWithContent
    }
    val side = size.minDimension
    val inset = side * YoinTokens.RepeatOffSlash.INSET.toFloat()
    val start = Offset(inset, inset)
    val end = Offset(size.width - inset, size.height - inset)
    val tip = start + (end - start) * progress.coerceAtMost(1f)
    val stroke = side * YoinTokens.RepeatOffSlash.STROKE.toFloat()
    val halo = stroke * YoinTokens.RepeatOffSlash.HALO.toFloat()
    drawContext.canvas.saveLayer(size.toRect().inflate(halo), Paint())
    drawContent()
    drawLine(Color.Black, start, tip, strokeWidth = halo, cap = StrokeCap.Round, blendMode = BlendMode.Clear)
    drawContext.canvas.restore()
    drawLine(color, start, tip, strokeWidth = stroke, cap = StrokeCap.Round)
}
