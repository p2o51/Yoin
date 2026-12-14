/*
 * After app/src/main/java/com/gpo/yoin/ui/nowplaying/NowPlayingAuroraBackground.kt (the cover-coloured
 * aurora) and ui/nowplaying/EdgeDotBand.kt (the ordered edge dots: one fixed lattice whose dots are
 * biggest at the window edge and shrink inward, slow waves travelling round the border), Android.
 * Changes: a compact re-implementation — five drifting radial washes instead of the Android shader
 * stack, and the band without the entrance burst, lyric swells or tap dots. Same look, far less code.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import kotlin.math.atan2
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The aurora washes plus the edge dot band, filling the window behind Focus. */
@Composable
fun FocusBackdrop(playing: Boolean, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val washes = listOf(c.primaryContainer, c.tertiaryContainer, c.secondaryContainer, c.primary.copy(alpha = 0.55f), c.tertiary.copy(alpha = 0.45f))
    // Reduce motion: the aurora and the dot waves stand still (Android's animator scale 0 stops them the same way).
    val drift = rememberInfiniteTransition().animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (playing) 60_000 else 180_000, easing = LinearEasing), RepeatMode.Restart),
    )
    val still = com.gpo.yoin.desktop.ported.theme.YoinMotion.reduced
    val base = c.surface
    val dot = c.onSurface
    Box(
        modifier.fillMaxSize().drawWithCache {
            val w = size.width
            val h = size.height
            // The lattice, once per size: positions, distance to the edge and angle round the centre.
            val step = 12.dp.toPx()
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            var row = 0
            var y = step / 2
            while (y < h) {
                var x = step / 2 + if (row % 2 == 1) step / 2 else 0f
                while (x < w) {
                    xs += x; ys += y
                    x += step
                }
                y += step * 0.866f
                row++
            }
            val n = xs.size
            val edge = FloatArray(n) { minOf(xs[it], ys[it], w - xs[it], h - ys[it]) }
            val ang = FloatArray(n) { atan2(ys[it] - h / 2, xs[it] - w / 2) }
            val all = List(n) { Offset(xs[it], ys[it]) }
            val maxR = 2.2.dp.toPx()
            val bandBase = min(w, h) * 0.16f
            val faint = 1.4.dp.toPx()
            onDrawBehind {
                // Read here, in the draw phase: the drift redraws without recomposing.
                val t = if (still) 0.18f else drift.value
                drawRect(base)
                val tau = 2 * PI.toFloat()
                washes.forEachIndexed { i, col ->
                    val ph = t * tau + i * 1.3f
                    val cx = w * (0.5f + 0.38f * sin(ph * (1 + i % 2) + i))
                    val cy = h * (0.5f + 0.34f * cos(ph * (1 + (i + 1) % 2) * 0.8f + i * 0.7f))
                    val r = maxOf(w, h) * (0.42f + 0.08f * sin(ph + i))
                    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = col.alpha * 0.85f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
                }
                // The faint uniform dot matrix over the whole window (prototype fx-dots), in one batch.
                drawPoints(all, PointMode.Points, dot.copy(alpha = 0.05f), strokeWidth = faint, cap = StrokeCap.Round)
                // The edge band: dots grow toward the edge; the band's inner edge waves round the border.
                for (i in 0 until n) {
                    if (edge[i] > bandBase * 1.6f) continue
                    val band = bandBase * (1f + 0.35f * sin(ang[i] * 3 + t * tau * 2) + 0.2f * sin(ang[i] * 5 - t * tau * 3))
                    if (edge[i] >= band) continue
                    val k = 1f - edge[i] / band
                    val r = maxR * sqrt(k)
                    if (r > 0.3f) drawCircle(dot.copy(alpha = 0.10f + 0.18f * k), r, all[i])
                }
            }
        },
    )
}
