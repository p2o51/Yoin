package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-70: Focus's hold-and-drag preview of a lyric line, its ×, and the hand back to the live lyrics. */
class FocusLyricScrubTest {

    private class FixedClock(override val lineCount: Int, val lineSec: Double = 4.6) : FocusSongClock {
        override fun startSec(i: Int) = i * lineSec
    }

    private val clock = FixedClock(20)
    private val metrics = List(20) { FocusLineMetric(heightDp = 27f * 1.24f, widthDp = 200f) }
    private val frame = FocusLyricFrame(winTop = 495f, winBottom = 808f, row1 = 694f, lyricX = 28f, lyricWidth = 356f)

    private fun still(i: Int) = focusLineStates(clock, metrics, frame, clock.startSec(i) + 1e-3, reducedMotion = true)

    @Test
    fun should_moveOnThroughTheSong_when_theFingerGoesUp() {
        val step = FocusScrubParams.stepDp()
        assertEquals(5f, focusScrubPosition(5, 0f, 20), 1e-4f)
        assertEquals(7f, focusScrubPosition(5, -2 * step, 20), 1e-4f)
        assertEquals(3.5f, focusScrubPosition(5, 1.5f * step, 20), 1e-4f)
    }

    @Test
    fun should_stopAtTheSongsEnds_when_dragFarther() {
        assertEquals(0f, focusScrubPosition(2, 10_000f, 20), 0f)
        assertEquals(19f, focusScrubPosition(2, -10_000f, 20), 0f)
    }

    @Test
    fun should_showTheLinesStillFrame_when_thePositionIsWhole() {
        val lines = focusScrubLines(7f, 20, ::still)
        val current = lines.single { it.cur > 0.99f }
        assertEquals(7, current.index)
        assertEquals(still(7).first { it.index == 7 }.y, current.y, 1e-3f)
    }

    @Test
    fun should_joinTwoStillFrames_when_thePositionIsBetweenLines() {
        val half = focusScrubLines(7.5f, 20, ::still)
        val a = still(7).associateBy { it.index }
        val b = still(8).associateBy { it.index }
        val line8 = half.first { it.index == 8 }
        assertEquals((a.getValue(8).y + b.getValue(8).y) / 2f, line8.y, 1e-3f)
        assertEquals(0.5f, line8.cur, 1e-3f)
        assertTrue(half.all { it.moving })
    }

    @Test
    fun should_beOnTheCancelMark_when_theFingerIsAboveTheHold() {
        assertTrue(focusScrubOnCancel(100f, 200f - FocusScrubParams.CancelLift, 100f, 200f))
        assertTrue(focusScrubOnCancel(120f, 200f - FocusScrubParams.CancelLift + 20f, 100f, 200f))
        assertFalse(focusScrubOnCancel(100f, 200f, 100f, 200f))
        assertFalse(focusScrubOnCancel(100f, 200f - 2 * FocusScrubParams.CancelLift, 100f, 200f))
    }

    @Test
    fun should_handBackToTheLiveLines_when_theyMatchTheHeldFrame() {
        // the held still frame of line 7 (starts 32.2 s, next 36.8 s) holds while the scroll into it runs
        assertFalse(focusScrubHandedOver(32.2, 32.2, 36.8))
        assertFalse(focusScrubHandedOver(32.2 + FocusInkParams.LeaveGlideSec - 0.01, 32.2, 36.8))
        assertTrue(focusScrubHandedOver(32.2 + FocusInkParams.LeaveGlideSec, 32.2, 36.8))
        // a short line: the next one began first
        assertTrue(focusScrubHandedOver(33.0, 32.2, 33.0))
        // the song went somewhere else (a skip, a seek from the bar)
        assertTrue(focusScrubHandedOver(10.0, 32.2, 36.8))
    }

    @Test
    fun should_matchTheStillFrame_when_theLiveLinesHaveScrolledIn() {
        // what makes the hand-back seamless: past the scroll and the glide, the live lines sit where the still ones do
        val live = focusLineStates(clock, metrics, frame, 32.2 + FocusInkParams.LeaveGlideSec + 0.01)
        val held = still(7).associateBy { it.index }
        for (l in live) held[l.index]?.let { assertEquals(it.y, l.y, 0.5f) }
    }
}
