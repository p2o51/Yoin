package com.gpo.yoin.ui.component.doodle

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The app's hand-drawn doodles, in one hand (owner 2026-10-08 and 2026-12-02): the Note empty state's
 * drawings, Smart assist's header and the empty / error states' doodles all draw with what is here.
 *
 * - Every drawing sits in one 260 × 170 box ([DoodleViewBoxWidth] × [DoodleViewBoxHeight]).
 * - Lines are a few weights ([DoodleWeight]): outlines 2.4, writing 3, the long ribbon 3.2, bold marks 5; round
 *   caps and joins. The wobble is in the paths themselves: no edge is ruled, each is a slightly bent cubic.
 * - Colours are theme roles ([DoodleInk]), so a doodle follows dynamic colour, dark theme and the playing palette.
 * - Strokes draw themselves in order on effects springs (no overshoot: a stroke never draws past its end);
 *   fills pop in on the expressive spatial spring. Once drawn a doodle rests (a caret blinks a few times, then
 *   stays), so an idle empty page asks for no frames. Reduced motion, previews and screenshot tests: drawn, still.
 */

/** The theme role a doodle mark is drawn in. */
internal enum class DoodleInk {
    Primary, Secondary, Tertiary, Paper, Outline;

    fun color(scheme: ColorScheme): Color = when (this) {
        Primary -> scheme.primary
        Secondary -> scheme.secondary
        Tertiary -> scheme.tertiary
        // A tint of paper, not a block of accent: tertiaryContainer is loud on
        // some playing palettes, so it is mixed into the page's own surface.
        Paper -> lerp(scheme.surfaceContainerHigh, scheme.tertiaryContainer, PaperTint)
        Outline -> scheme.outlineVariant
    }
}

/** The doodles' line weights, in box units. */
internal object DoodleWeight {
    /** Outlines: sheets, sleeves, frames, motion ticks. */
    const val Outline = 2.4f

    /** Writing on a sheet, stems, carets. */
    const val Line = 3f

    /** A long ribbon or wave. */
    const val Ribbon = 3.2f

    /** Bold marks (the app mark's arrows, a magnifier's handle). */
    const val Bold = 5f
}

/** One mark of a doodle, in the order it draws itself in ([delayMs] after the doodle starts). */
internal sealed interface DoodleMark {
    val delayMs: Long
    val ink: DoodleInk
    val path: Path

    /** A stroke that draws itself along its path; [long] ones take the slow effects spring. */
    class Line(
        override val path: Path,
        override val ink: DoodleInk,
        val width: Float,
        override val delayMs: Long,
        val long: Boolean = false,
    ) : DoodleMark {
        constructor(d: String, ink: DoodleInk, width: Float, delayMs: Long, long: Boolean = false) :
            this(parseDoodlePath(d), ink, width, delayMs, long)
    }

    /** A filled shape that pops in from its centre (turned [rotationDegrees] about it). */
    class Fill(
        override val path: Path,
        override val ink: DoodleInk,
        override val delayMs: Long,
        val rotationDegrees: Float = 0f,
    ) : DoodleMark {
        constructor(d: String, ink: DoodleInk, delayMs: Long, rotationDegrees: Float = 0f) :
            this(parseDoodlePath(d), ink, delayMs, rotationDegrees)
    }

    /** A caret that fades in, then blinks [DoodleCaretBlinks] times. */
    class Caret(d: String, override val ink: DoodleInk, val width: Float, override val delayMs: Long) : DoodleMark {
        override val path: Path = parseDoodlePath(d)
    }
}

internal fun parseDoodlePath(d: String): Path = PathParser().parsePathString(d).toPath()

/**
 * [marks] drawn into the 260 × 170 box scaled to the canvas's width (size it at that aspect ratio, e.g. with
 * [doodleSize]). The draw-in restarts when [key] changes.
 */
@Composable
internal fun Doodle(marks: List<DoodleMark>, modifier: Modifier = Modifier, key: Any? = marks) {
    val scheme = MaterialTheme.colorScheme
    val still = LocalInspectionMode.current || LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val progress = remember(key) { marks.map { Animatable(if (still) 1f else 0f) } }
    val blink = remember(key) { Animatable(1f) }
    val longStroke = YoinMotion.slowEffectsSpec<Float>()
    val shortStroke = YoinMotion.defaultEffectsSpec<Float>()
    val pop = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)

    LaunchedEffect(key, still) {
        if (still) {
            // Reduced motion arriving mid-draw: finish the drawing at once.
            progress.forEach { it.snapTo(1f) }
            blink.snapTo(1f)
            return@LaunchedEffect
        }
        coroutineScope {
            marks.forEachIndexed { index, mark ->
                launch {
                    delay(mark.delayMs)
                    val spec: FiniteAnimationSpec<Float> = when {
                        mark is DoodleMark.Fill -> pop
                        mark is DoodleMark.Line && mark.long -> longStroke
                        else -> shortStroke
                    }
                    progress[index].animateTo(1f, spec)
                }
            }
        }
        if (marks.any { it is DoodleMark.Caret }) {
            repeat(DoodleCaretBlinks) {
                delay(CaretBlinkMs)
                blink.snapTo(0f)
                delay(CaretBlinkMs)
                blink.snapTo(1f)
            }
        }
    }

    Canvas(modifier = modifier) {
        val unit = size.width / DoodleViewBoxWidth
        scale(unit, unit, pivot = Offset.Zero) {
            marks.forEachIndexed { index, mark ->
                val p = progress[index].value
                if (p <= 0f) return@forEachIndexed
                val color = mark.ink.color(scheme)
                when (mark) {
                    is DoodleMark.Line -> drawDoodleStroke(mark.path, p, color, mark.width)
                    is DoodleMark.Fill -> {
                        val center = mark.path.getBounds().center
                        drawDoodlePop(p, center, mark.rotationDegrees) {
                            drawPath(mark.path, color.copy(alpha = color.alpha * p.coerceIn(0f, 1f)))
                        }
                    }
                    is DoodleMark.Caret -> drawPath(
                        path = mark.path,
                        color = color.copy(alpha = p.coerceIn(0f, 1f) * blink.value),
                        style = Stroke(width = mark.width, cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

/** [path] drawn from its start to [progress] of its length, as a doodle line of [width] (box units). */
internal fun DrawScope.drawDoodleStroke(path: Path, progress: Float, color: Color, width: Float) {
    if (progress <= 0f || color.alpha <= 0f) return
    val shown = if (progress >= 1f) {
        path
    } else {
        val measure = PathMeasure().apply { setPath(path, false) }
        Path().also { measure.getSegment(0f, measure.length * progress, it, true) }
    }
    drawPath(shown, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A filled shape popping in on [progress] (scaled from [center], turned [rotation] about it). */
internal fun DrawScope.drawDoodlePop(progress: Float, center: Offset, rotation: Float = 0f, block: DrawScope.() -> Unit) {
    if (progress <= 0f) return
    withTransform({
        scale(progress, progress, pivot = center)
        rotate(rotation, pivot = center)
    }) { block() }
}

/** A four-point sparkle of [radius] around [c] (Smart assist's sparkle). */
internal fun doodleSparkle(c: Offset, radius: Float): Path {
    val k = radius * 0.13f
    val m = radius * 0.3f
    return Path().apply {
        moveTo(c.x, c.y - radius)
        cubicTo(c.x + k, c.y - m, c.x + m, c.y - k, c.x + radius, c.y)
        cubicTo(c.x + m, c.y + k, c.x + k, c.y + m, c.x, c.y + radius)
        cubicTo(c.x - k, c.y + m, c.x - m, c.y + k, c.x - radius, c.y)
        cubicTo(c.x - m, c.y - k, c.x - k, c.y - m, c.x, c.y - radius)
        close()
    }
}

/** A filled dot of [radius] around ([x], [y]), as path data. */
internal fun doodleDot(x: Float, y: Float, radius: Float): String =
    "M${x - radius} $y a$radius $radius 0 1 0 ${radius * 2} 0 a$radius $radius 0 1 0 ${-radius * 2} 0 Z"

/**
 * The size a doodle takes in [maxWidth] × [maxHeight] with [reserve] kept under it for its words: as wide as
 * [widest] allows, or null when the box is too short to hold it (a landscape phone, the keyboard up).
 */
internal fun doodleSize(maxWidth: Dp, maxHeight: Dp, reserve: Dp, widest: Dp = DoodleMaxWidth): DpSize? {
    val width = minOf(maxWidth, widest)
    val height = width * (DoodleViewBoxHeight / DoodleViewBoxWidth)
    return if (maxHeight >= height + reserve) DpSize(width, height) else null
}

/** The drawings' coordinate box; callers size the canvas at this aspect ratio. */
internal const val DoodleViewBoxWidth = 260f
internal const val DoodleViewBoxHeight = 170f

/** How wide a page's empty-state doodle gets (the Note page's). */
internal val DoodleMaxWidth: Dp = 220.dp

internal const val DoodleCaretBlinks = 3
private const val CaretBlinkMs = 500L
private const val PaperTint = 0.45f
