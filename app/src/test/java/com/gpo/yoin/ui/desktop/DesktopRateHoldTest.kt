package com.gpo.yoin.ui.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar's hold-to-rate geometry and hit test (bar v3e), in dp from the heart's top-left corner. */
class DesktopRateHoldTest {
    private val g = DesktopRateGeometry

    @Test
    fun should_setTheScoreUnderThePointer_when_inTheBar() {
        val top = desktopRateHit(14f, g.BAR_BOTTOM - g.BAR_HEIGHT, rated = true)
        assertTrue(top.inBar)
        assertEquals(10f, top.draft)
        // 16dp right of the ring's centre, the prototype's demo=rate.
        assertEquals(8.6f, desktopRateHit(30f, g.BAR_BOTTOM - 0.86f * g.BAR_HEIGHT, rated = true).draft)
        // A little below the foot is 0.0, a score; far above clamps to 10.
        assertEquals(0f, desktopRateHit(14f, g.BAR_BOTTOM + 4f, rated = true).draft)
        assertEquals(10f, desktopRateHit(14f, g.BAR_BOTTOM - 400f, rated = true).draft)
        // Beside the bar, within its side slop.
        assertTrue(desktopRateHit(14f + 24f + 27f, g.BAR_BOTTOM - 20f, rated = true).inBar)
        assertFalse(desktopRateHit(14f + 24f + 29f, g.BAR_BOTTOM - 20f, rated = true).inBar)
    }

    @Test
    fun should_stepTheScoreByATenth_when_thePointerMoves() {
        val step = g.BAR_HEIGHT / 100f
        assertEquals(5.0f, desktopRateHit(14f, g.BAR_BOTTOM - 50 * step, rated = false).draft)
        assertEquals(5.1f, desktopRateHit(14f, g.BAR_BOTTOM - 51 * step, rated = false).draft)
    }

    @Test
    fun should_makeTheRingTheClearButton_only_when_theSongIsRated() {
        val onRing = desktopRateHit(17f, g.RING_TOP + 17f, rated = true)
        assertTrue(onRing.clear)
        assertFalse(onRing.inBar)
        assertEquals(DesktopRateOutcome.Cleared, onRing.outcome())
        // The ring's slop: just outside its edge still clears.
        assertTrue(desktopRateHit(-3f, g.RING_TOP - 3f, rated = true).clear)
        val unrated = desktopRateHit(17f, g.RING_TOP + 17f, rated = false)
        assertFalse(unrated.clear)
        assertFalse(unrated.inBar)
        assertEquals(DesktopRateOutcome.Cancelled, unrated.outcome())
    }

    @Test
    fun should_cancel_when_releasedElsewhere() {
        assertEquals(DesktopRateOutcome.Cancelled, desktopRateHit(-200f, -60f, rated = true).outcome())
        // Still on the heart: neither the ring nor the bar.
        assertEquals(DesktopRateOutcome.Cancelled, desktopRateHit(14f, 14f, rated = true).outcome())
    }

    @Test
    fun should_releaseOnce_when_theHoldEnds() {
        val h = DesktopRateHoldState()
        assertEquals(DesktopRateOutcome.Cancelled, h.release())
        h.start(14f, 14f, rated = true)
        assertTrue(h.open)
        h.move(30f, g.BAR_BOTTOM - 0.5f * g.BAR_HEIGHT, rated = true)
        assertEquals(DesktopRateOutcome.Rated(5f), h.release())
        assertFalse(h.open)
        assertEquals(DesktopRateOutcome.Cancelled, h.release())
    }

    @Test
    fun should_dropTheHold_when_cancelled() {
        val h = DesktopRateHoldState()
        h.start(14f, g.BAR_BOTTOM - 10f, rated = true)
        h.cancel()
        assertFalse(h.open)
        assertNull(h.hit.draft)
        // A move after the hold ended changes nothing.
        h.move(14f, g.BAR_BOTTOM - 100f, rated = true)
        assertNull(h.hit.draft)
    }
}
