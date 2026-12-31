package com.gpo.yoin.ui.component

import androidx.compose.foundation.MarqueeDefaults
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Single-line text that scrolls when it doesn't fit, with soft fades at its clip edges.
 * [running] = false holds an overflowing line at its start until its page has settled.
 * With the system's animations removed it never scrolls and ends in "…" ([marqueeOverflow]).
 * [fillWidth] = false takes only the width of a line that fits, for a caller that centres it.
 */
@Composable
internal fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    running: Boolean = true,
    fillWidth: Boolean = true,
) {
    // Keep the fade's initial phase and basicMarquee's offset together, including replacements
    // with the same measured width. Color changes alone must not restart a playing title.
    val density = LocalDensity.current
    key(text, style, density, LocalLayoutDirection.current, running) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = marqueeOverflow(),
            modifier = modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .fadingMarquee(
                    iterations = if (running) Int.MAX_VALUE else 0,
                    repeatDelayMillis = 1800,
                    initialDelayMillis = MarqueeInitialDelayMs,
                ),
        )
    }
}

/**
 * The system's "remove animations". Asked for by name because basicMarquee runs at a duration scale of its own
 * and scrolls on under it, where Compose's other animations stop by themselves.
 */
@Composable
internal fun rememberAnimationsRemoved(): Boolean =
    rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f

/** How a line under [fadingMarquee] ends: cut, for the fade to soften, or in "…" where it can't scroll (iOS's too). */
@Composable
internal fun marqueeOverflow(): TextOverflow =
    if (rememberAnimationsRemoved()) TextOverflow.Ellipsis else TextOverflow.Clip

/**
 * [basicMarquee] with [MarqueeText]'s soft edges, for a single-line Text that keeps its own layout (the
 * Now Playing pill's title, which wraps its text for its shared bounds): an edge fades only while the line
 * overflows — the end while it waits at its start, both while it scrolls. A fitting line draws unchanged.
 * The phase restarts with the marquee's (both follow the measured widths); a caller whose text can change
 * at the same width keys the Text, as [MarqueeText] does. Nothing at all with the system's animations removed:
 * the Text takes [marqueeOverflow].
 */
internal fun Modifier.fadingMarquee(
    iterations: Int = Int.MAX_VALUE,
    repeatDelayMillis: Int = 1800,
    initialDelayMillis: Int = MarqueeInitialDelayMs,
): Modifier = composed {
    if (rememberAnimationsRemoved()) return@composed Modifier
    val density = LocalDensity.current
    val viewport = remember(density) { MarqueeViewport(density) }
    val running = iterations > 0
    LaunchedEffect(viewport, running, initialDelayMillis) {
        snapshotFlow { viewport.animationTarget }.collectLatest { target ->
            viewport.movingTarget = null
            if (running && target != null) {
                delay(initialDelayMillis.toLong())
                viewport.movingTarget = target
            }
        }
    }
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        viewport.containerWidth = placeable.width
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
        .marqueeFade(viewport)
        .basicMarquee(
            iterations = iterations,
            repeatDelayMillis = repeatDelayMillis,
            initialDelayMillis = initialDelayMillis,
            spacing = MarqueeDefaults.Spacing,
        )
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            viewport.contentWidth = placeable.width
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
}

/**
 * basicMarquee measures Text unbounded once, then constrains its own viewport. Reuse those
 * actual sizes instead of subcomposing every card and measuring its text a second time.
 * These states are observed only by drawing/the phase coroutine, never by composition.
 */
private class MarqueeViewport(private val density: Density) {
    var widths by mutableStateOf(IntSize.Zero)
        private set
    var movingTarget by mutableStateOf<Float?>(null)

    // Foundation restarts only when this nullable target changes, not on every pixel of
    // viewport resize: its fractional spacing can round adjacent widths to the same value.
    val animationTarget: Float?
        get() {
            val measured = widths
            if (measured.width <= measured.height) return null
            val spacing = with(MarqueeDefaults.Spacing) {
                density.calculateSpacing(measured.width, measured.height)
            }
            return (measured.width + spacing).toFloat()
        }

    var contentWidth = 0
        set(value) {
            if (field == value) return
            field = value
            widths = IntSize(value, containerWidth)
        }
    var containerWidth = 0
        set(value) {
            if (field == value) return
            field = value
            widths = IntSize(contentWidth, value)
        }
}

private fun Modifier.marqueeFade(viewport: MarqueeViewport): Modifier = drawWithCache {
    val edge = minOf(18.dp.toPx(), size.width / 2f)
    val colors = listOf(0f, 0.104f, 0.352f, 0.648f, 0.896f, 1f).map { Color.Black.copy(alpha = it) }
    val leftMask = Brush.horizontalGradient(colors, startX = 0f, endX = edge)
    val rightMask = Brush.horizontalGradient(colors.reversed(), startX = size.width - edge, endX = size.width)
    val layerPaint = Paint()
    onDrawWithContent {
        val widths = viewport.widths
        if (widths.width <= widths.height || edge <= 0f) {
            drawContent()
        } else {
            // Isolate DstIn from the card/background, only when a mask is needed. A fitting
            // title does not allocate an additional offscreen fade layer.
            val canvas = drawContext.canvas
            canvas.saveLayer(Rect(Offset.Zero, size), layerPaint)
            try {
                drawContent()
                val moving = viewport.movingTarget == viewport.animationTarget
                if (moving || layoutDirection == LayoutDirection.Rtl) {
                    drawRect(leftMask, size = Size(edge, size.height), blendMode = BlendMode.DstIn)
                }
                if (moving || layoutDirection == LayoutDirection.Ltr) {
                    drawRect(
                        rightMask,
                        topLeft = Offset(size.width - edge, 0f),
                        size = Size(edge, size.height),
                        blendMode = BlendMode.DstIn
                    )
                }
            } finally {
                canvas.restore()
            }
        }
    }
}

private const val MarqueeInitialDelayMs = 1200
