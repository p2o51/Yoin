package com.gpo.yoin.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A wait is shown only once it has lasted. */
@RunWith(RobolectricTestRunner::class)
class ShortWaitTest {

    @get:Rule
    val rule = createComposeRule()

    private var target by mutableStateOf("a")
    private var shown = ""

    private fun show(first: String) {
        target = first
        rule.mainClock.autoAdvance = false
        rule.setContent { shown = withoutShortWaits(target, waiting = target == WAIT) }
        pass(500)
    }

    private fun pass(ms: Long) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    @Test
    fun a_quick_answer_takes_the_place_of_what_was_there() {
        show("a")
        target = WAIT
        pass(80)
        assertEquals("a", shown)
        target = "b"
        pass(16)
        assertEquals("b", shown)
    }

    @Test
    fun a_wait_that_goes_on_is_shown_and_the_next_one_starts_anew() {
        show("a")
        target = WAIT
        pass(300)
        assertEquals(WAIT, shown)
        target = "b"
        pass(16)
        assertEquals("b", shown)
        target = WAIT
        pass(80)
        assertEquals("b", shown)
    }

    @Test
    fun what_opens_on_a_wait_shows_it_at_once() {
        target = WAIT
        rule.mainClock.autoAdvance = false
        rule.setContent { shown = withoutShortWaits(target, waiting = target == WAIT) }
        rule.waitForIdle()
        assertEquals(WAIT, shown)
    }

    private companion object {
        const val WAIT = "wait"
    }
}
