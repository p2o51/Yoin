package com.gpo.yoin.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGreetingTest {

    @Test
    fun should_greetTheMorning_when_hourIsFiveToTen() {
        (5..10).forEach { assertEquals(HomeDayPart.Morning, homeDayPartAt(it)) }
    }

    @Test
    fun should_greetNoon_when_hourIsElevenOrTwelve() {
        listOf(11, 12).forEach { assertEquals(HomeDayPart.Noon, homeDayPartAt(it)) }
    }

    @Test
    fun should_greetTheAfternoon_when_hourIsOneToFivePm() {
        (13..17).forEach { assertEquals(HomeDayPart.Afternoon, homeDayPartAt(it)) }
    }

    @Test
    fun should_greetTheEvening_when_hourIsSixPmToFourAm() {
        (listOf(18, 19, 20, 21, 22, 23) + (0..4)).forEach { assertEquals(HomeDayPart.Evening, homeDayPartAt(it)) }
    }

    // ── Said once (owner 2026-11-30) ─────────────────────────────────────

    @Test
    fun should_notComeBack_when_theAppWasNeverInTheBackground() {
        assertFalse(homeGreetingBackAfterBackground(stoppedAt = -1L, nowMs = 1_000_000L))
    }

    @Test
    fun should_notComeBack_when_backWithinTenMinutes() {
        assertFalse(homeGreetingBackAfterBackground(stoppedAt = 1_000L, nowMs = 1_000L + HomeGreetingReturnAfterMs - 1))
    }

    @Test
    fun should_comeBack_when_awayTenMinutesOrMore() {
        assertTrue(homeGreetingBackAfterBackground(stoppedAt = 1_000L, nowMs = 1_000L + HomeGreetingReturnAfterMs))
    }

    @Test
    fun should_keepTheGreetingAway_when_aQuickTripOutAndBack() {
        HomeGreetingAwayLatch.awayFor = HomeDayPart.Evening
        HomeGreetingAwayLatch.onStop(nowMs = 5_000L)
        HomeGreetingAwayLatch.onStart(nowMs = 65_000L)
        assertEquals(HomeDayPart.Evening, HomeGreetingAwayLatch.awayFor)
        HomeGreetingAwayLatch.awayFor = null
    }

    @Test
    fun should_bringTheGreetingBack_when_backAfterAWhile() {
        HomeGreetingAwayLatch.awayFor = HomeDayPart.Evening
        HomeGreetingAwayLatch.onStop(nowMs = 5_000L)
        HomeGreetingAwayLatch.onStart(nowMs = 5_000L + HomeGreetingReturnAfterMs)
        assertNull(HomeGreetingAwayLatch.awayFor)
        assertEquals(-1L, HomeGreetingAwayLatch.stoppedAt)
    }

    @Test
    fun should_waitAboutThreeSeconds_when_theGreetingIsStillUp() {
        assertEquals(2_500L..3_500L, memoryBubbleIdleRange(greetingUp = true))
        assertEquals(MemoryBubbleIdleRangeMs, memoryBubbleIdleRange(greetingUp = false))
    }
}
