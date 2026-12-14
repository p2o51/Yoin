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
        val onRing = rateHit(17f, 17f, rated = true)
        assertTrue(onRing.clear)
        assertEquals(RateOutcome.Cleared, onRing.outcome())
        assertTrue(rateHit(g.RING / 2, g.RING / 2, rated = true).clear, "where the hold starts: on the clear button")
        val unrated = rateHit(17f, 17f, rated = false)
        assertFalse(unrated.clear)
        assertEquals(RateOutcome.Cancelled, unrated.outcome())
    }

    @Test
    fun elsewhereCancels() {
        assertEquals(RateOutcome.Cancelled, rateHit(-200f, -60f, rated = true).outcome())
        assertEquals(RateOutcome.Cancelled, rateHit(14f, g.HEART_TOP + 14f, rated = true).outcome(), "on the heart below")
        assertEquals(RateOutcome.Cancelled, rateHit(14f, 14f, rated = false).outcome(), "an unrated ring, held in place")
    }

    @Test
    fun holdStateReleasesOnce() {
        val h = RateHoldState()
        assertEquals(RateOutcome.Cancelled, h.release(), "nothing held")
        h.start(14f, 14f, rated = true)
        assertFalse(h.hit.clear, "held in place, the ring isn't taken as clear yet (a stray slow click)")
        h.move(15f, 15f, rated = true)
        assertEquals(RateOutcome.Cancelled, RateHit(h.hit.clear, h.hit.inBar, h.hit.draft).outcome(), "wobbling on the ring is no clear")
        h.move(14f, g.BAR_BOTTOM - 0.5f * g.BAR_HEIGHT, rated = true)
        h.move(14f, 14f, rated = true)
        assertTrue(h.hit.clear, "off the ring and back: the clear button")
        h.move(30f, g.BAR_BOTTOM - 0.5f * g.BAR_HEIGHT, rated = true)
        assertEquals(RateOutcome.Rated(5f), h.release())
        assertFalse(h.open)
    }
}
