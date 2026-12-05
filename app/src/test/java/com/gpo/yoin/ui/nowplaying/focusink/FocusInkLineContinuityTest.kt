package com.gpo.yoin.ui.nowplaying.focusink

import com.gpo.yoin.ui.nowplaying.FocusLyricScale
import com.gpo.yoin.ui.theme.YoinTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Lines moving between their places (owner, round 4: 「位移的时候，起点和终点中间的动画老是对不上」): every
 * line's box, scale and tone run continuously, frame by frame, through line changes — the last frame
 * before a change equals the first after it, the settled frames equal the settled layouts — including
 * lines that wrap to two rows; and the two renders a line cross-fades between (the current style and
 * the rest style) map every point of the line to the same place.
 */
class FocusInkLineContinuityTest {

    private val density = 2.625f
    private val dt = 1 / 120.0
    private val lh = (FocusInkParams.FsActive * FocusInkParams.LineHeight).toFloat()

    /** Uneven timing, and lines 2 and 4 wrap to two rows. */
    private val clock = object : FocusSongClock {
        val starts = doubleArrayOf(0.0, 3.1, 5.0, 9.4, 11.0, 14.2, 18.0, 19.6, 23.5, 27.0)
        override val lineCount = starts.size
        override fun startSec(i: Int) = starts[i]
    }
    private val metrics = List(clock.lineCount) { i -> FocusLineMetric(heightDp = lh * if (i == 2 || i == 4) 2 else 1, widthDp = 300f) }
    private val frame = FocusLyricFrame(winTop = 442f, winBottom = 813f, row1 = 694f, lyricX = 24f, lyricWidth = 364f)

    private class Pose(val box: FloatArray, val scale: Float, val tone: Float, val moving: Boolean)

    private fun poses(t: Double): Map<Int, Pose> = focusLineStates(clock, metrics, frame, t).associate { l ->
        l.index to Pose(focusLineBox(l, metrics[l.index], frame, density), l.scale, l.tone, l.moving)
    }

    @Test
    fun should_moveEveryLineContinuously_throughLineChanges() {
        var prev: Map<Int, Pose>? = null
        var t = 2.0
        var frames = 0
        while (t < 21.0) {
            val now = poses(t)
            // this segment's travel per line: from its pose at the change to its settled pose
            val k = clock.lineAt(t)
            val from = poses(clock.starts[k])
            val to = poses(minOf(clock.starts[k] + 1.0, clock.starts[k + 1] - 1e-6))
            prev?.let { p ->
                for ((i, a) in p) {
                    val b = now[i] ?: continue
                    for (j in 0 until 4) {
                        val travel = abs((to[i]?.box?.get(j) ?: b.box[j]) - (from[i]?.box?.get(j) ?: a.box[j]))
                        // the fastest a cubic ease-out over ScrollSec moves (3 × travel / ScrollSec), or the leaving line's
                        // quadratic over 0.9 s (2 × travel / 0.9 s), in one 120 Hz frame — plus the snap of a line coming to rest
                        val limitPx = (3f * travel / FocusInkParams.ScrollSec.toFloat() * dt.toFloat() * 1.05f) * density + 1.2f
                        val stepPx = abs(b.box[j] - a.box[j]) * density
                        assertTrue("line $i box[$j] jumps ${"%.2f".format(stepPx)} px (limit ${"%.2f".format(limitPx)}) at t=${"%.3f".format(t)}", stepPx <= limitPx)
                    }
                    assertTrue("line $i scale jumps at t=$t", abs(b.scale - a.scale) <= 0.02f)
                    assertTrue("line $i tone jumps at t=$t", abs(b.tone - a.tone) <= 0.01f)
                }
            }
            prev = now
            t += dt
            frames++
        }
        assertTrue(frames > 2000)
    }

    @Test
    fun should_startFromTheOldPoseAndEndOnTheNewOne_atEveryChange() {
        for (k in 1 until clock.lineCount - 1) {
            val change = clock.starts[k]
            val before = poses(change - 1e-6)
            val after = poses(change)
            for ((i, a) in before) {
                val b = after[i] ?: continue
                for (j in 0 until 4) assertEquals("line $i at change $k box[$j]", a.box[j], b.box[j], 0.6f / density)
                assertEquals("line $i at change $k scale", a.scale, b.scale, 1e-3f)
                assertEquals("line $i at change $k tone", a.tone, b.tone, 2e-3f)
            }
            // settled: once the glide is done the lines sit on whole device pixels, at the next change's start
            val settledAt = minOf(change + 1.0, clock.starts[k + 1] - 1e-6)
            val settled = poses(settledAt)
            for ((i, p) in settled) {
                if (p.moving) continue
                for (j in 0 until 2) {
                    val px = p.box[j] * density
                    assertEquals("line $i settled on a pixel", Math.round(px).toFloat(), px, 1e-3f)
                }
            }
        }
    }

    @Test
    fun should_keepTwoRowLinesWhole_whileTheyMove() {
        // a two-row line keeps its two rows (one layout per line, scaled — never re-wrapped)
        for (t in listOf(4.9, 5.0, 5.2, 5.6, 6.0)) {
            val l = focusLineStates(clock, metrics, frame, t).first { it.index == 2 }
            val box = focusLineBox(l, metrics[2], frame, density)
            assertEquals((metrics[2].heightDp + 2 * FocusInkParams.Pad.toFloat()) * l.scale, box[3], 1e-3f)
        }
    }

    @Test
    fun should_mapBothRendersOfALineToTheSamePlace() {
        val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
        val bold = focusAtlasContentRect(500f, density, 364f, lh * 2)
        val regular = focusAtlasContentRect(120f, density * sR, 364f, lh * 2)
        // the shader maps the padded box onto each rect: for any point of the line, both land on the same
        // texel of their own render (the content box exactly — no slack stretching one of them)
        val pad = FocusInkParams.Pad.toFloat()
        for (v in listOf(0f, 10f, lh, lh * 1.7f, lh * 2)) {
            val lp = (v + pad) / (lh * 2 + 2 * pad)
            assertEquals((v + pad) * density, bold[3] * lp, 1e-3f)
            assertEquals((v + pad) * density * sR, regular[3] * lp, 1e-3f)
        }
        // and every grapheme of the rest style starts where the current style's does
        val adv = floatArrayOf(10f, 12f, 0f, 9f, 11f)
        val origins = focusGlyphOrigins("ab😀c", adv)
        assertEquals(listOf(0 to 0f, 1 to 10f, 2 to 22f, 4 to 31f), origins)
    }

    @Test
    fun should_useTheOriginalFocusLyricSizes() {
        // the app's own Focus list: the current line bodyLarge × FocusLyricScale, the rest bodyMedium × FocusLyricScale
        assertEquals(YoinTypography.bodyLarge.fontSize.value * FocusLyricScale, FocusInkParams.FsActive.toFloat(), 1e-4f)
        assertEquals(YoinTypography.bodyMedium.fontSize.value * FocusLyricScale, FocusInkParams.FsRest.toFloat(), 1e-4f)
        assertEquals(
            YoinTypography.bodyLarge.lineHeight.value / YoinTypography.bodyLarge.fontSize.value,
            FocusInkParams.LineHeight.toFloat(),
            1e-4f,
        )
        assertEquals(0f, YoinTypography.bodyLarge.letterSpacing.value, 0f)
    }

    @Test
    fun should_joinTheToneStepsSmoothly() {
        assertEquals(0.05f, focusTone(0f, 0f), 0f)
        assertEquals(0.05f, focusTone(1f, 0f), 0f)
        assertEquals(0.09f, focusTone(2f, 0f), 1e-6f)
        assertEquals(0.30f, focusTone(3f, 0f), 1e-6f)
        assertEquals(0f, focusTone(1f, 1f), 0f)
        var p = focusTone(0f, 0f)
        for (i in 1..400) {
            val v = focusTone(i / 100f, 0f)
            assertTrue(abs(v - p) < 0.01f)
            p = v
        }
    }
}
