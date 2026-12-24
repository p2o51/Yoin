package com.gpo.yoin.ui.nowplaying

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The edge band leaves out the dots it can tell are empty and keeps the angles it has worked out. Every dot it does
 * draw must be the one the plain sum gives, float for float: [plainBand] works all of them out, every time.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EdgeDotBandTest {

    @Test
    fun should_drawExactlyThePlainBandsDots() {
        var drawn = 0
        for ((w, h, density) in listOf(Triple(1600f, 2560f, 2f), Triple(2560f, 1600f, 2f), Triple(1080f, 2400f, 2.625f))) {
            val state = EdgeBandState()
            val cover = Rect(w * 0.1f, h * 0.1f, w * 0.55f, h * 0.45f)
            val lyrics = Offset(w * 0.6f, h * 0.7f)
            state.enter(0f)
            for (ms in listOf(0f, 60f, 120f, 200f, 220f, 350f, 700f, 1300f, 1900f, 2600f, 2950f)) {
                if (ms == 700f) state.lineChange(620f)
                if (ms == 1300f) state.songChange(1250f)
                for (focus in listOf(0.05f, 0.4f, 0.55f, 0.8f, 0.999f, 1f)) {
                    for (playing in listOf(0f, 1f)) {
                        val got = record(w, h, density) { dots ->
                            drawEdgeBand(state, dots, ms, focus, playing, cover, lyrics, Palette, Color.Blue, dark = true, overPool = true)
                        }
                        // (the plain band reads the phase the drawing has just moved on to)
                        val want = record(w, h, density) { dots ->
                            plainBand(state, dots, ms, focus, playing, cover, lyrics, w, h, density)
                            dots.draw(drawContext.canvas.nativeCanvas, rMaxOf(state, ms, density)) { 0 }
                        }
                        assertEquals("$w x $h at $ms, focus $focus: batches", want.size, got.size)
                        want.zip(got).forEach { (a, b) ->
                            assertArrayEquals(a.points, b.points, 0f)
                            assertEquals(a.stroke, b.stroke, 0f)
                            drawn += a.points.size / 2
                        }
                    }
                }
            }
        }
        assertTrue("dots compared: $drawn", drawn > 1_000_000)
    }

    private class Batch(val points: FloatArray, val stroke: Float)

    private fun record(w: Float, h: Float, density: Float, draw: DrawScope.(DotLayers) -> Unit): List<Batch> {
        val batches = mutableListOf<Batch>()
        val canvas = object : android.graphics.Canvas() {
            override fun drawPoints(pts: FloatArray, offset: Int, count: Int, paint: Paint) {
                batches += Batch(pts.copyOfRange(offset, offset + count), paint.strokeWidth)
            }
        }
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(canvas), Size(w, h)) { draw(DotLayers(12)) }
        return batches
    }

    private fun burstAndFade(state: EdgeBandState, ms: Float) = edgeBandLife((ms - state.bornAtMs) / 1000f)

    private fun rMaxOf(state: EdgeBandState, ms: Float, dp: Float) = 1.2f * dp * (1f + 0.4f * burstAndFade(state, ms).first)

    private fun plainBand(
        state: EdgeBandState,
        dots: DotLayers,
        ms: Float,
        focus: Float,
        playing: Float,
        cover: Rect,
        origin: Offset,
        w: Float,
        h: Float,
        dp: Float,
    ) {
        dots.reset()
        val (burst, fade) = burstAndFade(state, ms)
        if (fade <= 0f) return
        val tt = state.phase
        val short = min(w, h)
        val diag = hypot(w, h)
        val pitch = 5.4f * dp
        val rowStep = pitch * 0.866f
        val bandWidth = short * 0.15f * (1f + 1.4f * burst) * (0.25f + 0.75f * fade)
        val rMax = rMaxOf(state, ms, dp)
        val corner = short * 0.09f
        val limit = bandWidth * 1.7f
        val lp = (ms - state.linePulseAtMs) / 1000f
        val lineAmp = if (lp in 0f..1.6f) 0.38f * exp(-lp * 1.6f) else 0f
        val lineRadius = lp * 620f * dp
        val sp = (ms - state.songPulseAtMs) / 1000f
        val songAmp = if (sp in 0f..1.4f) 0.55f * sin(PI.toFloat() * sp / 1.4f) else 0f
        var j = 0
        while (j * rowStep <= h) {
            val y = j * rowStep
            val off = if (j and 1 == 1) pitch / 2f else 0f
            var i = 0
            while (i * pitch + off <= w) {
                val x = i * pitch + off
                i++
                val ex = min(x, w - x)
                val ey = min(y, h - y)
                if (ex > limit && ey > limit) continue
                var e = min(ex, ey)
                if (ex < corner && ey < corner) e = corner - hypot(corner - ex, corner - ey)
                val th = atan2(y - h / 2f, x - w / 2f)
                val wave = (0.5f + 0.36f * sin(2f * th - tt * 0.35f) + 0.16f * sin(5f * th + tt * 0.25f + 1.1f)).coerceIn(0.08f, 1f)
                val ek = (focus * 1.8f - hypot(x - cover.center.x, y - cover.center.y) / diag * 0.8f).coerceIn(0f, 1f)
                val q = ek - 1f
                val grow = 1f + 2.1f * q * q * q + 1.1f * q * q
                var swell = 1f
                if (lineAmp > 0f) {
                    val dd = hypot(x - origin.x, y - origin.y) - lineRadius
                    swell += lineAmp * exp(-dd * dd / (5000f * dp * dp))
                }
                if (songAmp > 0f) {
                    val dx = x - sp * w * 0.9f
                    swell += songAmp * exp(-dx * dx / (9000f * dp * dp))
                }
                val reach = max(1f, bandWidth * wave * grow * (0.78f + 0.22f * playing) * swell)
                var d = 1f - e / reach
                if (d <= 0f) continue
                d = d * d * (3f - 2f * d)
                val r = rMax * d
                if (r < 0.25f * dp) continue
                val seg = floor(((th / (2f * PI.toFloat()) + 0.5f) + tt * 0.004f) * 12).toInt()
                dots.add(((seg % 12) + 12) % 12, x, y, r, rMax)
            }
            j++
        }
    }

    private companion object {
        val Palette = intArrayOf(0xFFCC3344.toInt(), 0xFF33AA66.toInt(), 0xFF3355CC.toInt(), 0xFFDDAA22.toInt())
    }
}
