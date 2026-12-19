package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's back rule (YOI-65, `.claude/skills/predictive-back`): while the finger is down a surface
 * only moves a small preview, about the first 20% of its motion; the rest plays after release.
 */
class FocusBackPreviewTest {

    private fun inFocus() = FocusInkHandoff().apply { repeat(200) { step(1f, 1 / 60.0, false, null, Float.NaN) } }

    private val lines = (-2..12).map { rank ->
        FocusLineState(
            index = rank + 2, rel = rank, cur = if (rank == 0) 1f else 0f, scale = 1f,
            y = 120f + rank * 42f, yCenter = 136f + rank * 42f, soak = 0f, start = 0f, entry = 0f,
            opacityIn = 1f, advX = 0f, advY = 0f, exitOn = rank < -1, trackEntry = false, tone = 0f, pos = 0f,
        )
    }

    @Test
    fun clockDoesNotAdvanceToAnotherLyricWhenThePlayerStalls() {
        val clock = object : FocusSongClock {
            override val lineCount = 5
            override fun startSec(i: Int) = i * 2.0
        }
        assertEquals(1.2, clock.interpolatedTime(1.0, 1.2), 0.0001)
        assertEquals(0, clock.lineAt(clock.interpolatedTime(1.95, 9.0)))
        assertEquals(1, clock.lineAt(clock.interpolatedTime(2.0, 2.1)))
    }

    @Test
    fun previewAndCancelKeepEvenTheLastTabletLinesIntact() {
        val h = inFocus()
        for (amount in listOf(0f, .55f, 1f, .3f, .8f, .1f, 0f)) {
            h.step(1f, 1 / 60.0, false, null, 60f, scrub = amount)
            val en = h.entry(false)
            assertEquals(lines, focusEntryLines(lines, en, floatArrayOf(0f, 0f, 640f, 640f), 800f, -1f))
            assertEquals(lines, focusReturnLines(lines, en.lyricReturnProgress()) { 320f + it * 42f })
            assertEquals(1f, focusReturnInkShare(en.e), 0f)
        }
    }

    @Test
    fun committedExitMovesTheBlockToTheMeasuredRowAndHandsItOffOnce() {
        var center = 136f
        var alpha = 1f
        for (i in 80 downTo 0) {
            val en = focusEntry(i / 100f, outward = true)
            val shifted = focusReturnLines(lines, en.lyricReturnProgress()) { 320f + it * 42f }
            val current = shifted.first { it.rel == 0 }
            assertTrue(current.yCenter >= center)
            assertEquals(42f, shifted.first { it.rel == 1 }.yCenter - current.yCenter, 0.001f)
            center = current.yCenter
            val ho = focusHandover(en.e, true, true, false, true, outward = true)
            assertTrue(ho.lyricsOwned <= alpha)
            alpha = ho.lyricsOwned
            if (i <= 32) assertEquals(320f, center, 0.001f)
            assertEquals(lines, focusReturnLines(lines, en.lyricReturnProgress()) { Float.NaN })
        }
        assertEquals(0f, alpha, 0f)
    }

    @Test
    fun theListTakesOverOnlyAfterTheLinesHaveLanded() {
        for (i in 100 downTo 0) {
            val en = focusEntry(i / 100f, outward = true)
            if (focusReturnInkShare(en.e) < 1f) assertEquals(1f, en.lyricReturnProgress(), 0f)
        }
    }

    @Test
    fun aFullBackGesture_onlyPreviewsTheFirstFifthOfFocusExit() {
        assertTrue(FocusBackScrubDepth <= 0.2f)
        val h = inFocus()
        repeat(60) { h.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = 1f) }
        assertTrue("held at ${h.e}", h.e >= 0.8f - 1e-3f)
        assertEquals(1f - FocusBackScrubDepth, h.e, 0.01f)
    }

    @Test
    fun releaseRunsTheRestOfTheExit() {
        val h = inFocus()
        repeat(60) { h.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = 1f) }
        repeat(90) { h.step(0f, 1 / 60.0, false, null, Float.NaN) }
        assertEquals(0f, h.e, 1e-4f)
    }

    @Test
    fun cancelledPreviewAndRegrabFollowTheSpringWithoutChangingPaths() {
        val h = inFocus()
        for (amount in listOf(0f, .2f, .8f, 1f, .7f, .4f, .8f, .3f, .05f, 0f)) {
            h.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = amount)
            val pose = h.entry(false).geo
            assertEquals(focusExitPose(1f - amount * FocusBackScrubDepth), pose, .001f)
            assertTrue(pose >= .76f)
        }
        assertEquals(1f, h.step(1f, 1 / 60.0, false, null, Float.NaN), 0f)
    }

    @Test
    fun catchingAnEntryDoesNotJumpToFullFocus() {
        for (hz in listOf(60, 90, 120)) {
            val h = FocusInkHandoff()
            val dt = 1.0 / hz
            repeat(hz / 4) { h.step(1f, dt, false, null, Float.NaN) }
            val before = h.entry(false)
            h.step(1f, dt, false, null, Float.NaN, scrub = 0f)
            assertEquals(before.geo, h.entry(false).geo, .001f)
            h.step(1f, dt, false, null, Float.NaN, scrub = .6f)
            assertTrue(h.entry(false).geo < before.geo)
            var last = h.entry(false).geo
            repeat(hz) {
                h.step(0f, dt, false, null, Float.NaN)
                val pose = h.entry(false).geo
                assertTrue(pose <= last && last - pose < 6f / hz)
                last = pose
            }
            assertEquals(0f, last, 0f)
        }
    }
}
