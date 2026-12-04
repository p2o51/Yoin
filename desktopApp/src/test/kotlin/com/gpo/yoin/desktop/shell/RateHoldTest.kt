package com.gpo.yoin.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RateHoldTest {
    private val g = RateGeometry

    @Test
    fun inTheBarTheScoreFollowsThePointer() {
        val top = rateHit(14f, g.BAR_BOTTOM - g.BAR_HEIGHT, rated = true)
        assertTrue(top.inBar)
        assertEquals(10f, top.draft)
        assertEquals(8.6f, rateHit(30f, g.BAR_BOTTOM - 0.86f * g.BAR_HEIGHT, rated = true).draft)
        assertEquals(0f, rateHit(14f, g.BAR_BOTTOM + 4f, rated = true).draft, "a little below the foot is 0.0")
        assertEquals(10f, rateHit(14f, g.BAR_BOTTOM - 400f, rated = true).draft, "above the bar clamps to 10")
    }

    @Test
    fun theRingIsTheClearButtonOnlyForARatedSong() {
        val onRing = rateHit(17f, g.RING_TOP + 17f, rated = true)
        assertTrue(onRing.clear)
        assertEquals(RateOutcome.Cleared, onRing.outcome())
        val unrated = rateHit(17f, g.RING_TOP + 17f, rated = false)
        assertFalse(unrated.clear)
        assertEquals(RateOutcome.Cancelled, unrated.outcome())
    }

    @Test
    fun elsewhereCancels() {
        assertEquals(RateOutcome.Cancelled, rateHit(-200f, -60f, rated = true).outcome())
        assertEquals(RateOutcome.Cancelled, rateHit(14f, 14f, rated = true).outcome(), "still on the heart")
    }

    @Test
    fun holdStateReleasesOnce() {
        val h = RateHoldState()
        assertEquals(RateOutcome.Cancelled, h.release(), "nothing held")
        h.start(14f, 14f, rated = true)
        h.move(30f, g.BAR_BOTTOM - 0.5f * g.BAR_HEIGHT, rated = true)
        assertEquals(RateOutcome.Rated(5f), h.release())
        assertFalse(h.open)
    }
}
