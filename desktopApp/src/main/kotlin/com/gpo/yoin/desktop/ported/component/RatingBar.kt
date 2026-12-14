/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/RatingSlider.kt (the column bar: track,
 * capsule fill, two-tone label split) and ui/component/RatingFormat.kt (Android).
 * Changes: the bar is split into the drawing ([RatingColumnBar], driven by a fraction) and a
 * vertical pointer slider ([RatingSlider]); the bottom bar's hold-the-heart gesture drives the
 * drawing directly. No haptics, no clear drop zone, no accessibility custom actions yet.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import kotlin.math.roundToInt

/** The bar's number: one decimal, a full 10 as "10"; null when unrated (never "0.0" for unrated). */
fun ratingLabel(rating: Float?): String? {
    if (rating == null) return null
    val tenths = (rating.coerceIn(0f, 10f) * 10f).roundToInt()
    if (tenths >= 100) return "10"
    return "%d.%d".format(tenths / 10, tenths % 10)
}

/** How much of the bar [rating] fills, 0..1; unrated is empty, like 0.0. */
fun ratingFillFraction(rating: Float?): Float = ((rating ?: 0f) / 10f).coerceIn(0f, 1f)

/** A pointer at [y] on a standing bar [heightPx] tall → the score it sets, in 0.1 steps. */
fun ratingAt(y: Float, heightPx: Float): Float =
    ((1f - y / heightPx).coerceIn(0f, 1f) * 100).roundToInt() / 10f

val ColumnBarThickness = 48.dp

/**
 * The standing column bar showing [rating] (springing to it), its number at the top, two-toned along the
 * fill's edge. Pure drawing; [RatingSlider] adds the pointer.
 */
@Composable
fun RatingColumnBar(
    rating: Float?,
    modifier: Modifier = Modifier,
    thickness: Dp = ColumnBarThickness,
    labelStyle: TextStyle = MaterialTheme.typography.titleLarge,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    fillColor: Color = MaterialTheme.colorScheme.primary,
    labelRidesFill: Boolean = false,
) {
    val fraction = animateFloatAsState(ratingFillFraction(rating), YoinMotion.spatialSpring())
    val label = ratingLabel(rating)
    val last = remember { mutableStateOf("") }
    SideEffect { if (label != null) last.value = label }
    val labelAlpha by animateFloatAsState(if (label != null) 1f else 0f, YoinMotion.defaultEffectsSpec())
    Box(
        modifier.width(thickness).clip(YoinShapeTokens.Full).background(trackColor),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val f = { fraction.value }
        Box(Modifier.matchParentSize().drawBehind { fillOutline(f())?.let { drawOutline(it, fillColor) } })
        ColumnBarLabel(
            fraction = f,
            ridesFill = labelRidesFill,
            trackContent = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = labelAlpha),
            fillContent = MaterialTheme.colorScheme.onPrimary.copy(alpha = labelAlpha),
        ) { c ->
            Text(
                label ?: last.value,
                style = labelStyle.withTabularFigures(),
                color = c,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 36.dp),
            )
        }
    }
}

/** A standing rating bar you drag (or click) to set a score; [onCommit] fires once on release. */
@Composable
fun RatingSlider(
    rating: Float?,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    thickness: Dp = ColumnBarThickness,
) {
    var draft by remember { mutableStateOf<Float?>(null) }
    var heightPx by remember { mutableIntStateOf(1) }
    val commit by rememberUpdatedState(onCommit)
    RatingColumnBar(
        rating = draft ?: rating,
        thickness = thickness,
        modifier = modifier
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            // A control you press and drag: the hand, as every Yoin control (YOI-61 phase 2).
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    draft = ratingAt(down.position.y, heightPx.toFloat())
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        draft = ratingAt(c.position.y, heightPx.toFloat())
                        c.consume()
                        if (!c.pressed) break
                    }
                    draft?.let(commit)
                    draft = null
                }
            },
    )
}

/**
 * The lying rating bar (Android `RatingSlider` with `Orientation.Horizontal`, the album's Rate and comment): the same
 * track, capsule fill and two-tone number, filling from the start; a press or a drag along it sets the score in 0.1
 * steps ([onChange] as it moves), [onInteraction] is true while held and false on release — where the caller commits.
 * Unrated ([rating] null): empty, no number. Accessibility: an adjustable 0–10 in tenths (each change also commits).
 */
@Composable
fun RatingSliderHorizontal(
    rating: Float?,
    onChange: (Float) -> Unit,
    onInteraction: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    thickness: Dp = ColumnBarThickness,
    labelStyle: TextStyle = MaterialTheme.typography.titleLarge,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    fillColor: Color = MaterialTheme.colorScheme.primary,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val change by rememberUpdatedState(onChange)
    val interaction by rememberUpdatedState(onInteraction)
    val fraction = animateFloatAsState(ratingFillFraction(rating), YoinMotion.spatialSpring())
    val label = ratingLabel(rating)
    val last = remember { mutableStateOf("") }
    SideEffect { if (label != null) last.value = label }
    val labelAlpha by animateFloatAsState(if (label != null) 1f else 0f, YoinMotion.defaultEffectsSpec())
    fun at(x: Float): Float = ((x / widthPx).coerceIn(0f, 1f) * 100).roundToInt() / 10f
    Box(
        modifier.fillMaxWidth().height(thickness).clip(YoinShapeTokens.Full).background(trackColor)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo((rating ?: 0f).coerceIn(0f, 10f), 0f..10f, steps = 99)
                setProgress { v ->
                    val snapped = (v.coerceIn(0f, 10f) * 10f).roundToInt() / 10f
                    interaction(true)
                    change(snapped)
                    interaction(false)
                    true
                }
            }
            // A control you press and drag: the hand, as every Yoin control (YOI-61 phase 2).
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    interaction(true)
                    try {
                        change(at(down.position.x))
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            change(at(c.position.x))
                            c.consume()
                            if (!c.pressed) break
                        }
                    } finally {
                        interaction(false)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val f = { fraction.value }
        Box(Modifier.matchParentSize().drawBehind { fillOutlineAlong(f())?.let { drawOutline(it, fillColor) } })
        val track = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = labelAlpha)
        val onFill = MaterialTheme.colorScheme.onPrimary.copy(alpha = labelAlpha)
        @Composable
        fun number(c: Color) = Text(
            label ?: last.value, style = labelStyle.withTabularFigures(), color = c, maxLines = 1, softWrap = false,
            textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 36.dp),
        )
        // The number at the end, onSurfaceVariant over the track and onPrimary where the fill runs under it (split
        // along the fill's own edge, as the standing bar's).
        Box(Modifier.matchParentSize().padding(end = 12.dp), contentAlignment = Alignment.CenterEnd) { number(track) }
        Box(
            Modifier.matchParentSize().drawWithContent {
                val outline = fillOutlineAlong(f()) ?: return@drawWithContent
                clipPath(Path().apply { addOutline(outline) }) { this@drawWithContent.drawContent() }
            }.padding(end = 12.dp),
            contentAlignment = Alignment.CenterEnd,
        ) { number(onFill) }
    }
}

/** The lying bar's fill: a capsule from the start to [fraction] of the width. */
private fun DrawScope.fillOutlineAlong(fraction: Float): Outline? {
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0f) return null
    val fill = Size(size.width * f, size.height)
    return YoinShapeTokens.Full.createOutline(fill, layoutDirection, this)
}

@Composable
private fun BoxScope.ColumnBarLabel(
    fraction: () -> Float,
    ridesFill: Boolean = false,
    trackContent: Color,
    fillContent: Color,
    content: @Composable (Color) -> Unit,
) {
    Box(Modifier.matchParentSize()) {
        Box(Modifier.labelTop(fraction, ridesFill)) { content(trackContent) }
    }
    Box(
        Modifier.matchParentSize().drawWithContent {
            val outline = fillOutline(fraction()) ?: return@drawWithContent
            clipPath(Path().apply { addOutline(outline) }) { this@drawWithContent.drawContent() }
        },
    ) {
        Box(Modifier.labelTop(fraction, ridesFill)) { content(fillContent) }
    }
}

/**
 * The number's place: 8 dp from the top; with [ridesFill] (the bar's rising rating bar, prototype
 * ratingBar) 12 dp from the top until the fill reaches 80 %, then just inside the fill's top, so a high
 * score is never cut by the fill's edge.
 */
private fun Modifier.labelTop(fraction: () -> Float, ridesFill: Boolean): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
    val h = c.maxHeight
    val f = fraction().coerceIn(0f, 1f)
    val top = when {
        !ridesFill -> 8.dp.roundToPx()
        f >= 0.8f -> ((1f - f) * h + 10.dp.toPx()).roundToInt()
        else -> 12.dp.roundToPx()
    }
    layout(c.maxWidth, h) { p.place((c.maxWidth - p.width) / 2, top) }
}

private fun DrawScope.fillOutline(fraction: Float): Outline? {
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0f) return null
    val fill = Size(size.width, size.height * f)
    val origin = Offset(0f, size.height - fill.height)
    return when (val o = YoinShapeTokens.Full.createOutline(fill, layoutDirection, this)) {
        is Outline.Rounded -> Outline.Rounded(o.roundRect.translate(origin))
        is Outline.Rectangle -> Outline.Rectangle(o.rect.translate(origin))
        is Outline.Generic -> Outline.Generic(Path().apply { addPath(o.path, origin) })
    }
}

/**
 * The score cookie (prototype dkScoreCookie): a 12-sided cookie in the primary container with the score;
 * an unrated song shows a dashed ring instead. [average]: the score is the album's song average, not one given
 * (Android's emblem kinds Album / Average): the secondary container, so the two read apart.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScoreCookie(score: Float?, modifier: Modifier = Modifier, size: Dp = 32.dp, average: Boolean = false) {
    val shape = MaterialShapes.Cookie12Sided.toShape()
    if (score == null) {
        Box(
            modifier.width(size).height(size).clip(shape)
                .drawBehind {
                    drawCircle(
                        color = Color.Gray.copy(alpha = 0.6f),
                        radius = this.size.minDimension / 2.4f,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
                        ),
                    )
                },
        )
        return
    }
    val c = MaterialTheme.colorScheme
    Box(
        modifier.width(size).height(size).clip(shape).background(if (average) c.secondaryContainer else c.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            ratingLabel(score) ?: "",
            style = MaterialTheme.typography.labelMedium.withTabularFigures().copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.34f).sp,
            ),
            color = if (average) c.onSecondaryContainer else c.onPrimaryContainer,
        )
    }
}

/** Spacer helper for callers laying a fixed-height bar. */
fun Modifier.barHeight(h: Dp) = this.height(h).fillMaxWidth()
