package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** YOI-160: the expanded page is composed under a still finger, and only then. */
@RunWith(RobolectricTestRunner::class)
class StagePressAheadTest {

    @get:Rule
    val rule = createComposeRule()

    private val press = StagePressAhead()

    @Before
    fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LaunchedEffect(Unit) { press.run() }
            Box(Modifier.size(200.dp).testTag("page").stagePressAhead(press, enabled = true))
        }
        rule.mainClock.advanceTimeBy(200L)
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        rule.onNodeWithTag("page").performTouchInput(block)
        rule.waitForIdle()
    }

    private fun advance(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    @Test
    fun stillFinger_goesAhead_andALiftedOneLetsGoAFewFramesLater() {
        touch { down(center) }
        assertFalse(press.ahead)
        advance(StagePressAheadDelayMs + 48L)
        assertTrue(press.ahead)
        touch { up() }
        // The tap's new stage arrives in here: the page must still be there for it.
        advance(32L)
        assertTrue(press.ahead)
        advance(160L)
        assertFalse(press.ahead)
    }

    @Test
    fun swipe_preparesNothing() {
        touch { down(center) }
        touch { moveBy(Offset(60f, 0f)) }
        advance(StagePressAheadDelayMs + 160L)
        assertFalse(press.ahead)
        touch { up() }
        advance(160L)
        assertFalse(press.ahead)
    }
}
