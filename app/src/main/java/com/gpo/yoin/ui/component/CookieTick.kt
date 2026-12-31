package com.gpo.yoin.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Yoin's check box: chosen or not, in a list one goes through row by row. Not chosen it is a quiet ring; chosen the ring
 * turns and swells into a primary cookie, and once that is on its way the tick is drawn along its line, a little past its
 * end and back. Taking it off is quicker. With reduced motion the two only cross-fade.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CookieTick(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val held = animateFloatAsState(if (pressed && !reduced) 1f else 0f, YoinMotion.fastSpatialSpec(), label = "cookieTickHeld")
    val filled = animateFloatAsState(if (checked) 1f else 0f, YoinMotion.fastEffectsSpec(), label = "cookieTickFill")

    val turn = remember { Animatable(if (checked) 1f else 0f) }
    val drawn = remember { Animatable(if (checked) 1f else 0f) }
    val on = YoinMotion.spatialSpring<Float>()
    val off = YoinMotion.fastSpatialSpec<Float>()
    LaunchedEffect(checked, reduced) {
        val goal = if (checked) 1f else 0f
        if (reduced) {
            // Whole under the fade: the cookie stays one until the ring has taken its place.
            turn.snapTo(goal)
            drawn.snapTo(goal)
        } else {
            launch { turn.animateTo(goal, if (checked) on else off) }
            if (checked) snapshotFlow { turn.value }.first { it >= TickStarts }
            drawn.animateTo(goal, if (checked) on else off)
        }
    }

    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val shape = remember(morph, turn) { MorphProgressShape(morph) { turn.value } }
    val cookie = remember(morph) { MorphProgressShape(morph, 1f) }
    Box(
        modifier = modifier
            .size(48.dp)
            .handPointer(enabled = enabled)
            .toggleable(value = checked, interactionSource = press, indication = null, enabled = enabled, role = Role.Checkbox) {
                haptics.performToggle(it)
                onCheckedChange(it)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(CookieSize).drawBehind {
                val fill = filled.value.coerceIn(0f, 1f)
                val across = if (reduced) size.width else lerp(RingSize.toPx(), size.width, turn.value) * lerp(1f, HeldScale, held.value)
                val ring = if (reduced) RingSize.toPx() else across
                val line = RingLine.toPx()
                if (fill < 1f) {
                    drawCircle(scheme.onSurfaceVariant, radius = (ring - line) / 2f, alpha = 1f - fill, style = Stroke(line))
                }
                if (fill > 0f) {
                    centered(across) { drawCookie(if (reduced) cookie else shape, scheme.primary, fill, if (reduced) 0f else turn.value) }
                    centered(across) { drawTick(if (reduced) 1f else drawn.value, scheme.onPrimary, fill) }
                }
            },
        )
    }
}

private inline fun DrawScope.centered(across: Float, draw: DrawScope.() -> Unit) = inset((size.width - across) / 2f) { draw() }

/** A ninth of a turn, so it comes to rest upright. */
private fun DrawScope.drawCookie(shape: MorphProgressShape, color: Color, alpha: Float, turn: Float) = rotate(CookieTurn * (turn - 1f)) {
    drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha)
}

/** The tick, drawn as far as [upTo] of its length; past 1 its long arm reaches further. */
private fun DrawScope.drawTick(upTo: Float, color: Color, alpha: Float) {
    if (upTo <= 0f) return
    val (start, knee, end) = TickLine.map { Offset(it.x * size.width, it.y * size.height) }
    val short = (knee - start).getDistance()
    val long = (end - knee).getDistance()
    val far = upTo * (short + long)
    val path = Path().apply {
        moveTo(start.x, start.y)
        val bend = lerp(start, knee, (far / short).coerceAtMost(1f))
        lineTo(bend.x, bend.y)
        if (far > short) lerp(knee, end, (far - short) / long).let { lineTo(it.x, it.y) }
    }
    drawPath(path, color, alpha, Stroke(TickWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val CookieSize = 30.dp
private val RingSize = 22.dp
private val RingLine = 2.dp
private val TickWidth = 3.dp
private const val HeldScale = .86f
private const val CookieTurn = 40f

/** How far the ring has turned when the tick sets out. */
private const val TickStarts = .35f

/** Where the tick starts, bends and ends, in parts of the cookie. */
private val TickLine = listOf(Offset(.31f, .52f), Offset(.445f, .655f), Offset(.70f, .37f))
