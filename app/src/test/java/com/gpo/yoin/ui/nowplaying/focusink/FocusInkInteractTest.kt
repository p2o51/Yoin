package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The interaction layer (focus-interact): impulses, the paused pool's pace, the seek's glide. */
class FocusInkInteractTest {

    private val a = FloatArray(24)
    private val b = FloatArray(24)
    private val c = FloatArray(24)

    private fun line(i: Int, rel: Int, y: Float) = FocusLineState(
        index = i, rel = rel, cur = if (rel == 0) 1f else 0f, scale = 1f, y = y, yCenter = y + 17f, soak = 0f, start = 0f,
        entry = 0f, opacityIn = 1f, advX = 0f, advY = 0f, exitOn = false, trackEntry = false, tone = 0f, pos = 0f,
    )

    private val frame = FocusLyricFrame(winTop = 500f, winBottom = 800f, row1 = 700f, lyricX = 28f, lyricWidth = 356f)
    private val metrics = List(20) { FocusLineMetric(heightDp = 34f, widthDp = 300f) }

    @Test
    fun should_spreadARingFromTheKey_pushingOutOnPlay_andDrawingInOnPause() {
        val ix = FocusInkInteractions()
        ix.ripple(100f, 700f, "play")
        ix.step(0.5, playing = true)
        ix.fill(a, b, c)
        assertEquals(2f, b[0], 0f)
        // the ring's radius: 240 dp/s × 0.5 s; wavelength 46 dp
        assertEquals(120f, a[2], 0.5f)
        assertEquals(46f, a[3], 0f)
        assertTrue("play pushes outward", b[2] > 0f)
        val p = FocusInkInteractions()
        p.ripple(100f, 700f, "pause")
        p.step(0.5, playing = false)
        p.fill(a, b, c)
        assertTrue("pause draws in", b[2] < 0f)
    }

    @Test
    fun should_sweepRightForNext_andLeftForPrevious_onAFasterRing() {
        val ix = FocusInkInteractions()
        ix.ripple(200f, 700f, "next")
        ix.ripple(200f, 700f, "prev")
        ix.step(0.25, playing = true)
        ix.fill(a, b, c)
        assertEquals(240f * 2.2f * 0.25f, a[2], 0.5f)
        assertTrue(c[0] > 0f)
        assertTrue(c[4] < 0f)
    }

    @Test
    fun should_dragTheInkWithTheLyrics_whenALineIsTapped() {
        val ix = FocusInkInteractions()
        val lines = (4..9).map { line(it, it - 5, 500f + (it - 4) * 47f) }
        // forward by 3 lines: the tapped line comes up to the current slot
        ix.seek(lines, metrics, frame, fromIdx = 5, toIdx = 8, settledY = { i -> 547f + (i - 8) * 47f }, reduced = false)
        val glide = ix.seek!!
        assertEquals(FocusInkParams.ScrollSec + 0.07 * 2, glide.period, 1e-9)
        ix.fill(a, b, c)
        assertEquals(1f, b[0], 0f)
        assertEquals(118f, a[2], 0f)
        assertTrue("forward: the jet goes up", b[1] < 0f)
        assertTrue("forward: the eddy turns clockwise", b[2] > 0f)
        assertTrue(abs(b[2]) <= 2.6f * 2 / (glide.period + 0.6).toFloat() + 1e-3f)
        // a long jump is capped
        val far = FocusInkInteractions()
        far.seek(lines, metrics, frame, 5, 19, { null }, reduced = false)
        assertEquals(FocusInteractParams.SeekMaxSec, far.seek!!.period, 1e-9)
    }

    @Test
    fun should_glideTheLinesFromWhereTheyWere_toTheirNewPlaces() {
        val ix = FocusInkInteractions()
        val before = (4..9).map { line(it, it - 5, 500f + (it - 4) * 47f) }
        ix.seek(before, metrics, frame, 5, 7, { i -> 547f + (i - 7) * 47f }, reduced = false)
        val after = (6..11).map { line(it, it - 7, 500f + (it - 6) * 47f) }
        val t0 = focusSeekLines(after, ix.seek)
        // at the tap the lines are where they were
        assertEquals(before.first { it.index == 7 }.y, t0.first { it.index == 7 }.y, 1e-3f)
        // and a line that wasn't there comes in from the side the lyrics come from
        assertTrue(t0.first { it.index == 11 }.y > after.first { it.index == 11 }.y)
        repeat(200) { ix.step(1 / 120.0, playing = true) }
        val done = focusSeekLines(after, ix.seek)
        for (l in after) assertEquals(l.y, done.first { it.index == l.index }.y, 0.5f)
    }

    @Test
    fun should_slowThePoolToAQuarter_whenPaused() {
        val ix = FocusInkInteractions()
        repeat(144) { ix.step(1 / 120.0, playing = false) }
        assertTrue(ix.flowK < 0.3f && ix.flowK > 0.25f)
        repeat(600) { ix.step(1 / 120.0, playing = false) }
        assertEquals(FocusInteractParams.PauseFlow.toFloat(), ix.flowK, 1e-3f)
        repeat(600) { ix.step(1 / 120.0, playing = true) }
        assertEquals(1f, ix.flowK, 1e-3f)
    }

    @Test
    fun should_cutWithAFadeIn_andMoveNoInk_withReducedMotion() {
        val ix = FocusInkInteractions()
        val lines = (4..9).map { line(it, it - 5, 500f + (it - 4) * 47f) }
        ix.seek(lines, metrics, frame, 5, 8, { 0f }, reduced = true)
        assertFalse(ix.active)
        assertEquals(null, ix.seek)
        assertEquals(0f, ix.reducedFade, 0f)
        repeat(42) { ix.step(1 / 120.0, playing = true) }
        assertEquals(1f, ix.reducedFade, 1e-6f)
    }

    @Test
    fun should_keepAtMostSixImpulses_andLetThemGo() {
        val ix = FocusInkInteractions()
        repeat(9) { ix.push(10f * it, 100f, 24.0, 70f, 0.6) }
        assertEquals(FocusInteractParams.MaxImpulses, ix.count)
        repeat(1500) { ix.step(1 / 120.0, playing = true) }
        assertFalse(ix.active)
    }
}
