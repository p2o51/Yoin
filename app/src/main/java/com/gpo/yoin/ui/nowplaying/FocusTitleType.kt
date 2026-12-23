package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.ui.nowplaying.focusink.focusShortTitleSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The height one line of this style is really set at. A larger system type grows small type more than its line
 * height ([Density]'s own conversion of the two), and text keeps their ratio: its line is taller than `lineHeight.toDp()`.
 */
internal fun TextStyle.setLineDp(density: Density): Dp = with(density) {
    ceil(fontSize.toPx() * (lineHeight.value / fontSize.value)).toDp()
}

/** The title's scale over a short window's lyrics (set at [lyricDp]; [focusShortTitleSize]), [share] of the way there. */
internal fun focusShortTitleScale(style: TextStyle, density: Density, lyricDp: Float, windowHeight: Dp, share: Float): Float {
    val usual = with(density) { style.fontSize.toDp().value }
    return 1f + (focusShortTitleSize(usual, lyricDp, windowHeight.value) / usual - 1f) * share.coerceIn(0f, 1f)
}

/** Sets its content [scale] times its size, from the foot of its start: its line keeps its height, its room the full width. */
internal fun Modifier.setAtScale(scale: Float): Modifier = if (scale == 1f) {
    this
} else {
    layout { measurable, constraints ->
        fun roomy(width: Int) = if (width == Constraints.Infinity) width else (width / scale).roundToInt()
        val content = measurable.measure(constraints.copy(minWidth = 0, maxWidth = roomy(constraints.maxWidth)))
        layout((content.width * scale).roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth), content.height) {
            val x = if (layoutDirection == LayoutDirection.Ltr) 0 else (content.width * (scale - 1f)).roundToInt()
            content.placeWithLayer(x, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(if (layoutDirection == LayoutDirection.Ltr) 0f else 1f, 1f)
            }
        }
    }
}

/** The wider of the title and the artist, each on one line (px); both and the gap where they stand [beside] each other. */
@Composable
internal fun rememberFocusTitleInk(title: String, titleStyle: TextStyle, artist: String, artistStyle: TextStyle, titleScale: Float = 1f, beside: Boolean = false): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widths = remember(title, titleStyle, artist, artistStyle, measurer, density) {
        fun width(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toFloat()
        width(title, titleStyle) to width(artist, artistStyle)
    }
    val titleWidth = widths.first * titleScale
    return if (beside) titleWidth + widths.second + with(density) { HeroOneLineGap.toPx() } else maxOf(titleWidth, widths.second)
}

/** Whether [artist] needs a second line in [width], and fits on two: 1, else 0 (one line, or too long for two). */
@Composable
internal fun rememberArtistSecondLine(artist: String, style: TextStyle, width: Dp): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(artist, style, width, measurer, density) {
        val room = with(density) { width.roundToPx() }.coerceAtLeast(1)
        val lines = measurer.measure(artist, style.copy(lineBreak = LineBreak.Heading), constraints = Constraints(maxWidth = room)).lineCount
        if (lines == 2) 1f else 0f
    }
}

/**
 * The artist in a short window's Focus: [line] (one line, scrolling where it is too long), or, where two lines hold
 * the whole name, those: they take turns as [second] goes to 1.
 */
@Composable
internal fun FocusArtistLines(
    artist: String,
    style: TextStyle,
    color: Color,
    second: Float,
    modifier: Modifier = Modifier,
    linesModifier: Modifier = Modifier,
    line: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.graphicsLayer { alpha = abs(2f * second - 1f) }.wrapContentHeight(Alignment.Top, unbounded = true)) {
        if (second < 0.5f) {
            line()
        } else {
            Text(
                text = artist,
                style = style.copy(lineBreak = LineBreak.Heading),
                color = color,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = linesModifier.fillMaxWidth(),
            )
        }
    }
}
