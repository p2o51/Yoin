package com.gpo.yoin.ui.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar's hold-to-rate geometry and hit test (bar v3f, YOI-43), in dp from the ring's top-left corner. */
class DesktopRateHoldTest {
    private val g = DesktopRateGeometry

    @Test
    fun should_setTheScoreUnderThePointer_when_inTheBar() {
        val top = desktopRateHit(14f, g.BAR_BOTTOM - g.BAR_HEIGHT, clearable = true)
        assertTrue(top.inBar)
        assertEquals(10f, top.draft)
        // 16dp right of the ring's centre, the prototype's demo=rate.
        assertEquals(8.6f, desktopRateHit(30f, g.BAR_BOTTOM - 0.86f * g.BAR_HEIGHT, clearable = true).draft)
        // A little below the foot is 0.0, a score; far above clamps to 10.
        assertEquals(0f, desktopRateHit(14f, g.BAR_BOTTOM + 4f, clearable = true).draft)
        assertEquals(10f, desktopRateHit(14f, g.BAR_BOTTOM - 400f, clearable = true).draft)
        // Beside the bar, within its side slop.
        assertTrue(desktopRateHit(14f + 24f + 27f, g.BAR_BOTTOM - 20f, clearable = true).inBar)
        assertFalse(desktopRateHit(14f + 24f + 29f, g.BAR_BOTTOM - 20f, clearable = true).inBar)
    }

    @Test
    fun should_stepTheScoreByATenth_when_thePointerMoves() {
        val step = g.BAR_HEIGHT / 100f
        assertEquals(5.0f, desktopRateHit(14f, g.BAR_BOTTOM - 50 * step, clearable = false).draft)
        assertEquals(5.1f, desktopRateHit(14f, g.BAR_BOTTOM - 51 * step, clearable = false).draft)
    }

    @Test
    fun should_makeTheRingTheClearButton_only_when_clearable() {
        val onRing = desktopRateHit(17f, 17f, clearable = true)
        assertTrue(onRing.clear)
        assertFalse(onRing.inBar)
        assertEquals(DesktopRateOutcome.Cleared, onRing.outcome())
        // The ring's slop: just outside its edge still clears.
        assertTrue(desktopRateHit(-3f, -3f, clearable = true).clear)
        assertFalse(desktopRateHit(-5f, 14f, clearable = true).clear)
        val notClearable = desktopRateHit(17f, 17f, clearable = false)
        assertFalse(notClearable.clear)
        assertFalse(notClearable.inBar)
        assertEquals(DesktopRateOutcome.Cancelled, notClearable.outcome())
    }

    @Test
    fun should_cancel_when_releasedElsewhere() {
        assertEquals(DesktopRateOutcome.Cancelled, desktopRateHit(-200f, -60f, clearable = true).outcome())
        // On the heart below the ring: neither the ring nor the bar.
        assertEquals(DesktopRateOutcome.Cancelled, desktopRateHit(14f, g.HEART_TOP + 14f, clearable = true).outcome())
    }

    @Test
    fun should_armTheClear_only_once_thePointerHasLeftTheRing() {
        val h = DesktopRateHoldState()
        // The press starts on the ring: let go there and nothing happens.
        h.start(14f, 14f, rated = true)
        assertTrue(h.open)
        assertFalse(h.hit.clear)
        h.move(16f, 12f)
        assertFalse(h.hit.clear)
        assertEquals(DesktopRateOutcome.Cancelled, h.release())
        // Up into the bar and back: now the ring clears.
        h.start(14f, 14f, rated = true)
        h.move(14f, g.BAR_BOTTOM - 40f)
        assertTrue(h.hit.inBar)
        h.move(14f, 14f)
        assertTrue(h.hit.clear)
        assertEquals(DesktopRateOutcome.Cleared, h.release())
        // An unrated song never clears.
        h.start(14f, 14f, rated = false)
        h.move(14f, g.BAR_BOTTOM - 40f)
        h.move(14f, 14f)
        assertFalse(h.hit.clear)
        assertEquals(DesktopRateOutcome.Cancelled, h.release())
    }

    @Test
    fun should_releaseOnce_when_theHoldEnds() {
        val h = DesktopRateHoldState()
        assertEquals(DesktopRateOutcome.Cancelled, h.release())
        h.start(14f, 14f, rated = true)
        assertTrue(h.open)
        h.move(30f, g.BAR_BOTTOM - 0.5f * g.BAR_HEIGHT)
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
        h.move(14f, g.BAR_BOTTOM - 100f)
        assertNull(h.hit.draft)
    }
}
