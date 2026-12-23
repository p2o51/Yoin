package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

/** Focus's background (ink, paper) at 30 Hz of frame time while the lines take every vsync. */
class FocusInkBackgroundClockTest {

    /** Runs a composite draw on every vsync of a [hz] panel for [seconds]; returns the background's draw times. */
    private fun backgroundFrames(hz: Double, seconds: Double = 2.0, jitterNs: Long = 0L): List<Long> {
        val clock = FocusInkBackgroundClock()
        val vsync = (1e9 / hz).toLong()
        val out = ArrayList<Long>()
        val vsyncs = (seconds * hz).roundToLong()
        val start = 5_000_000_000L
        for (i in 0 until vsyncs) {
            // alternate early / late landings, as Choreographer's timestamps do
            val now = start + i * vsync + if (i % 2 == 0L) -jitterNs else jitterNs
            val due = clock.due(now)
            if (due) out += now
            clock.drew(now, due)
        }
        return out
    }

    @Test
    fun should_drawTheBackgroundAt30Hz_onAnyPanel() {
        for (hz in listOf(60.0, 90.0, 120.0)) {
            assertEquals("$hz Hz", 60, backgroundFrames(hz).size)
        }
        // 144 Hz: every fifth vsync (34.7 ms), never every fourth (27.8 ms)
        assertEquals(58, backgroundFrames(144.0).size)
    }

    @Test
    fun should_stayAt30Hz_whenVsyncsLandEarlyOrLate() {
        assertEquals(60, backgroundFrames(60.0, jitterNs = 500_000L).size)
        assertEquals(60, backgroundFrames(120.0, jitterNs = 500_000L).size)
    }

    @Test
    fun should_neverRedrawTheBackgroundSoonerThanThePeriodLessItsSlack() {
        for (hz in listOf(60.0, 90.0, 120.0, 144.0)) {
            val frames = backgroundFrames(hz, jitterNs = 300_000L)
            val shortest = frames.zipWithNext { a, b -> b - a }.min()
            assertTrue("$hz Hz: $shortest ns", shortest >= FocusBackgroundFrameNs - FocusBackgroundSlackNs)
        }
    }

    @Test
    fun should_beDueAtOnce_beforeAnyDraw_andAfterAReset() {
        val clock = FocusInkBackgroundClock()
        assertTrue(clock.due(1_000L))
        clock.drew(1_000L, background = true)
        assertFalse(clock.due(1_000L + 8_333_333L))
        clock.reset()
        assertTrue(clock.due(1_000L + 8_333_333L))
    }

    @Test
    fun should_oweTheBackground_untilADrawTakesIt() {
        val clock = FocusInkBackgroundClock()
        clock.drew(1_000_000L, background = true)
        assertFalse(clock.owed)
        clock.drew(9_000_000L, background = false)
        assertTrue(clock.owed)
        clock.drew(35_000_000L, background = true)
        assertFalse(clock.owed)
    }

    @Test
    fun should_countTimeNotFrames() {
        // a stalled frame loop (one 50 ms gap) takes the background on the first vsync after it
        assertTrue(focusBackgroundDue(nowNs = 50_000_000L, lastNs = 1L))
        assertFalse(focusBackgroundDue(nowNs = 1L + 25_000_000L, lastNs = 1L))
    }
}
