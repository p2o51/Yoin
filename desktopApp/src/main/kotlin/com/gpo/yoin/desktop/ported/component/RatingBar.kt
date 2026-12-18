/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/RatingSlider.kt (the column bar: track,
 * capsule fill, two-tone label split) and ui/component/RatingFormat.kt (Android).
 * Changes: the bar is split into the drawing ([RatingColumnBar], driven by a fraction) and a
 * vertical pointer slider ([RatingSlider]); the bottom bar's hold-the-heart gesture drives the
 * drawing directly. No haptics, no clear drop zone. Accessibility: [ratingSemantics] (YOI-140), Android's
 * progress range / state plus a setter, and on the Mac a slider VoiceOver steps and reads as the exact score.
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
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.MacSliderValues
import com.gpo.yoin.desktop.ScreenReader
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.sliderSteps
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.a11y_album_score
import com.gpo.yoin.desktop.res.a11y_named_value
import com.gpo.yoin.desktop.res.a11y_not_rated
import org.jetbrains.compose.resources.stringResource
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

/** [v] on the score's grid: tenths within 0..10, what a pointer, a step or a screen reader's set value commits. */
fun ratingSnapped(v: Float): Float = (v.coerceIn(0f, 10f) * 10f).roundToInt() / 10f

/**
 * One screen-reader step from [rating] toward [direction] (+1 up, -1 down): a tenth, the bar's own pointer step,
 * held in 0..10. Unrated counts from 0.0: up gives 0.1, down 0.0 (a score, as the bar's bottom end).
 */
fun ratingStepped(rating: Float?, direction: Int): Float {
    val tenths = ((rating ?: 0f).coerceIn(0f, 10f) * 10f).roundToInt() + direction.coerceIn(-1, 1)
    return tenths.coerceIn(0, 100) / 10f
}

/**
 * Screen readers (YOI-140): a score control as an adjustable 0–10 in tenths, read as [state] ("8.5", the bar's own
 * number, or "Not rated"); setting it, increment / decrement ([onRate] with the snapped or stepped score) and the
 * pointer commit through the same path. [rating] null: unrated, at 0. A leaf: the number drawn inside isn't a node of
 * its own.
 *
 * On the Mac: an AXSlider whose AXIncrement / AXDecrement step a tenth ([sliderSteps]; no press, so VO-Space does
 * nothing) and whose value VoiceOver reads as [state] through [MacSliderValues] (else it says "73%" for 7.3), named
 * [name]. Without that hook (another JBR, Windows, tests) it's named [nameWithValue] instead, carrying the score, and
 * each change from a screen reader is spoken ([spoken]: the words for a new score) through [ScreenReader]. Android-style
 * range, state and setProgress serve tests and Windows (Java Access Bridge hands NVDA the exact number). [more]: the
 * node's other semantics (it clears the rest of its node's and its children's).
 */
fun Modifier.ratingSemantics(
    name: String,
    nameWithValue: String,
    rating: Float?,
    state: String,
    spoken: (Float) -> String? = ::ratingLabel,
    more: SemanticsPropertyReceiver.() -> Unit = {},
    onRate: (Float) -> Unit,
): Modifier = this.clearAndSetSemantics {
    val wordsHooked = MacSliderValues.active
    fun rate(v: Float): Boolean {
        onRate(v)
        // With the hook VoiceOver reads the new value's words itself (on Compose's value change); otherwise say them.
        if (!wordsHooked) spoken(v)?.let(ScreenReader::announce)
        return true
    }
    if (wordsHooked) MacSliderValues.set(name, state)
    contentDescription = if (wordsHooked) name else nameWithValue
    // 0.1-step control: 99 discrete values between the endpoints (Android RatingSlider).
    progressBarRangeInfo = ProgressBarRangeInfo((rating ?: 0f).coerceIn(0f, 10f), 0f..10f, steps = 99)
    stateDescription = state
    setProgress { v -> rate(ratingSnapped(v)) }
    sliderSteps { d -> rate(ratingStepped(rating, d)) }
    more()
}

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
 * Unrated ([rating] null): empty, no number. Accessibility: [ratingSemantics] named [name] with the score ("Album score,
 * 8.5"); a set value or a step is a press and release of its own (onInteraction true, onChange, false), so it commits.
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
    name: String = stringResource(Res.string.a11y_album_score),
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val change by rememberUpdatedState(onChange)
    val interaction by rememberUpdatedState(onInteraction)
    val fraction = animateFloatAsState(ratingFillFraction(rating), YoinMotion.spatialSpring())
    val label = ratingLabel(rating)
    val last = remember { mutableStateOf("") }
    SideEffect { if (label != null) last.value = label }
    val labelAlpha by animateFloatAsState(if (label != null) 1f else 0f, YoinMotion.defaultEffectsSpec())
    val notRated = stringResource(Res.string.a11y_not_rated)
    val state = label ?: notRated
    val a11yName = stringResource(Res.string.a11y_named_value, name, state)
    fun at(x: Float): Float = ((x / widthPx).coerceIn(0f, 1f) * 100).roundToInt() / 10f
    Box(
        modifier.fillMaxWidth().height(thickness).clip(YoinShapeTokens.Full).background(trackColor)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            // The caller's 0 is unrated (the album's clear): spoken as such.
            .ratingSemantics(name, a11yName, rating, state, spoken = { v -> if (v > 0f) ratingLabel(v) else notRated }) { v ->
                interaction(true)
                try {
                    change(v)
                } finally {
                    interaction(false)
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
