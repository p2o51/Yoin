package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.CancelMarkHeight
import com.gpo.yoin.ui.component.CancelMarkWidth

/*
 * YOI-70 (51): while the wave bar is dragged, an oval × above the finger; with the finger on it ([ScrubMark.hot]) it
 * fills red, and letting go there calls the drag off. Drawn over the whole of Now Playing (the bar reports where,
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
        val r = 7.dp.toPx()
        val stroke = 2.5.dp.toPx()
        val tint = if (mark.hot) onHot else ink
        drawLine(tint, Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), stroke, StrokeCap.Round)
        drawLine(tint, Offset(c.x - r, c.y + r), Offset(c.x + r, c.y - r), stroke, StrokeCap.Round)
    }
}
