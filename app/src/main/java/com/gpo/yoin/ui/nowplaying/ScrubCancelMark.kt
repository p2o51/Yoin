package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.CancelMarkHeight
import com.gpo.yoin.ui.component.CancelMarkWidth

/*
 * YOI-70 (51): while the wave bar is dragged, an oval "return" mark above the finger (a back arrow; was a ×
 * until 51 12-13); with the finger on it ([ScrubMark.hot]) it fills with the accent, and letting go there calls the
 * drag off and the song stays where it was. Drawn over the whole of Now Playing (the bar reports where,
 * in root px, through the transport signal), so the transport row it rides above doesn't clip it.
 */
internal fun Modifier.scrubCancelMark(
    signal: NowPlayingTransportSignal,
    surface: Color,
    ink: Color,
    hot: Color,
    onHot: Color,
): Modifier {
    var origin = Offset.Zero
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithContent {
        drawContent()
        val mark = signal.scrubMark ?: return@drawWithContent
        val w = CancelMarkWidth.toPx()
        val h = CancelMarkHeight.toPx()
        val c = mark.center - origin
        drawRoundRect(
            color = if (mark.hot) hot else surface,
            topLeft = Offset(c.x - w / 2f, c.y - h / 2f),
            size = Size(w, h),
            cornerRadius = CornerRadius(h / 2f, h / 2f),
        )
        // A "back to where it was" arrow (51 12-13: the × read as close; return fits better): a shaft from the
        // arrowhead to the right, a half turn down and back. 16dp box, the arrowhead at the left of its top line.
        val u = 1.dp.toPx()
        val stroke = 2.5.dp.toPx()
        val tint = if (mark.hot) onHot else ink
        val o = Offset(c.x - 8f * u, c.y - 8f * u)
        val arrow = Path().apply {
            moveTo(o.x + 2f * u, o.y + 6f * u)
            lineTo(o.x + 10f * u, o.y + 6f * u)
            arcTo(Rect(o.x + 6f * u, o.y + 6f * u, o.x + 14f * u, o.y + 14f * u), -90f, 180f, false)
            lineTo(o.x + 6f * u, o.y + 14f * u)
            moveTo(o.x + 5.5f * u, o.y + 2.5f * u)
            lineTo(o.x + 2f * u, o.y + 6f * u)
            lineTo(o.x + 5.5f * u, o.y + 9.5f * u)
        }
        drawPath(arrow, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
