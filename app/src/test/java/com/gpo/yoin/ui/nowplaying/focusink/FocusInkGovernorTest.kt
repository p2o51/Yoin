package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Focus v15's quality governor on an adaptive-refresh panel (Pixel 11 Pro: 120 Hz moving, 60 Hz settled). */
class FocusInkGovernorTest {

    private val vsync120 = 8_333_333L
    private val vsync60 = 16_666_667L

    @Test
    fun should_notCountA60HzVsync_afterThePanelRanAt120Hz() {
        assertFalse(focusVsyncMissed(vsync60, shortestNs = vsync120))
    }

    @Test
    fun should_countASkipped60HzVsync() {
        assertTrue(focusVsyncMissed(2 * vsync60, shortestNs = vsync120))
        assertTrue(focusVsyncMissed(2 * vsync60, shortestNs = vsync60))
    }

    @Test
    fun should_keepThe60HzPanelRule() {
        assertFalse(focusVsyncMissed(vsync60 + 1_000_000L, shortestNs = vsync60))
        assertTrue(focusVsyncMissed(vsync60 * 17 / 10, shortestNs = vsync60))
    }

    @Test
    fun should_notJudgeBeforeAnyGapWasSeen() {
        assertFalse(focusVsyncMissed(100_000_000L, shortestNs = Long.MAX_VALUE))
    }
}
