package com.gpo.yoin.ui

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import org.junit.Assert.assertTrue

/**
 * Nothing is moving any more, seen or not: with the clock let go, idling runs whatever is still under way to its end,
 * a spring's invisible tail too, and here there is nothing to run.
 */
internal fun ComposeContentTestRule.assertAtRest() {
    val before = mainClock.currentTime
    mainClock.autoAdvance = true
    waitForIdle()
    mainClock.autoAdvance = false
    val ran = mainClock.currentTime - before
    assertTrue("frames were still asked for, for $ran ms", ran <= 2 * 16)
}
