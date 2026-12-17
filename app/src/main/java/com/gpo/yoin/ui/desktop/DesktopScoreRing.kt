package com.gpo.yoin.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.ui.theme.withTabularFigures

/**
 * The playback bar's score ring as a still badge (D8, owner 2026-12-16: a rating's toast is "a badge and the song's
 * name, an empty badge when there's no score"): the arc runs to the score out of 10 with the score inside; no score is
 * the dashed empty ring. The bar's ring ([DesktopRateStack]) draws its face with the same [drawScoreRing].
 */
@Composable
internal fun ScoreRingBadge(
    score: Float?,
    colors: ScoreRingColors,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    val description = ratingLabel(score)?.let { stringResource(R.string.cmp_rating_state, it) }
        ?: stringResource(R.string.cmp_rating_state_unrated)
    Box(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) { drawScoreRing(score, colors) }
        if (score != null) {
            Text(
                text = ratingLabel(score).orEmpty(),
                // The bar's 10.5sp on its 28dp ring, kept in proportion.
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = (10.5f * size.value / DesktopRateGeometry.RING).sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                ).withTabularFigures(),
                color = colors.label,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** What the ring is drawn in: its [track], the score's [arc], the [dashed] empty ring and the score's [label]. */
@Immutable
internal data class ScoreRingColors(val track: Color, val arc: Color, val dashed: Color, val label: Color) {
    companion object {
        /** On the page (the playback bar). */
        @Composable
        fun onSurface(): ScoreRingColors {
            val scheme = MaterialTheme.colorScheme
            return ScoreRingColors(
                track = scheme.onSurface.copy(alpha = 0.16f),
                arc = scheme.primary,
                dashed = scheme.onSurfaceVariant,
                label = scheme.onSurface,
            )
        }

        /** On the inverse surface (a snackbar). */
        @Composable
        fun inverse(): ScoreRingColors {
            val scheme = MaterialTheme.colorScheme
            return ScoreRingColors(
                track = scheme.inverseOnSurface.copy(alpha = 0.24f),
                arc = scheme.inversePrimary,
                dashed = scheme.inverseOnSurface.copy(alpha = 0.72f),
                label = scheme.inverseOnSurface,
            )
        }
    }
}

/** The ring's face on a [RingGrid]-unit grid scaled to the canvas: track and arc for a [score], else the dashed ring. */
internal fun DrawScope.drawScoreRing(score: Float?, colors: ScoreRingColors) {
    val sw = size.minDimension * 2.5f / RingGrid
    val inset = size.minDimension * 1.5f / RingGrid
    val d = size.minDimension - 2 * inset
    if (score == null) {
        val dash = 3.dp.toPx()
        drawCircle(
            color = colors.dashed,
            radius = d / 2,
            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
        )
    } else {
        drawCircle(colors.track, d / 2, style = Stroke(sw))
        drawArc(
            color = colors.arc,
            startAngle = -90f,
            sweepAngle = 360f * (score / 10f).coerceIn(0f, 1f),
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(d, d),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
    }
}

/** The grid the ring is drawn on (the bar's 32-unit ring). */
private const val RingGrid = 32f
