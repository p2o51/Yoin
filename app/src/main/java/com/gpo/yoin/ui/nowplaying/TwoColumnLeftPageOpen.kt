package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** How far what rests in the left column has gone when the left page is [opened]: first, and done halfway. */
internal fun leftPageRestAway(opened: Float): Float = (opened / RestAwayBy).coerceIn(0f, 1f)

/** How far the left page's own text has come when it is [opened]: once what rested has nearly gone. */
internal fun leftPageCame(opened: Float): Float = ((opened - PageComesFrom) / (1f - PageComesFrom)).coerceIn(0f, 1f)

/** How far the header's label has come: only as the cover, on its way down to its slot, has cleared the words. */
internal fun leftPageLabelCame(opened: Float): Float = ((opened - LabelComesFrom) / (1f - LabelComesFrom)).coerceIn(0f, 1f)

/** The strip of the page that shows when it is [opened]: from [origin] to the whole [height], and [feather] past it. */
internal fun leftPageWindow(
    origin: ClosedFloatingPointRange<Float>,
    height: Float,
    feather: Float,
    opened: Float,
): ClosedFloatingPointRange<Float> {
    val p = opened.coerceIn(0f, 1f)
    val top = origin.start + (-feather - origin.start) * p
    val bottom = origin.endInclusive + (height + feather - origin.endInclusive) * p
    return top..maxOf(top, bottom)
}

/**
 * The page opens out of [origin] (px down this block) to all of it as [opened] goes to 1, with soft edges: no line
 * of text is cut across on the way. Open, it draws as it is, with no layer of its own.
 */
internal fun Modifier.opensFrom(
    opened: () -> Float,
    origin: Density.() -> ClosedFloatingPointRange<Float>?,
): Modifier = this
    .graphicsLayer {
        val p = opened()
        alpha = leftPageCame(p)
        compositingStrategy = if (p < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithContent {
        drawContent()
        val p = opened()
        val from = origin()
        if (p >= 1f || from == null || size.height <= 0f) return@drawWithContent
        val feather = OpeningFeather.toPx()
        val window = leftPageWindow(from, size.height, feather, p)
        val span = (window.endInclusive - window.start).coerceAtLeast(1f)
        val soft = (feather / span).coerceAtMost(0.5f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                soft to Color.Black,
                1f - soft to Color.Black,
                1f to Color.Transparent,
                startY = window.start,
                endY = window.start + span,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private const val RestAwayBy = 0.5f
private const val PageComesFrom = 0.3f
private const val LabelComesFrom = 0.85f
private val OpeningFeather = 32.dp
