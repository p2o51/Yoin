package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.EnterExitState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-65: Focus entered mid-rise, and Focus's pull-down preview. */
class FocusYoi65Test {

    @Test
    fun should_holdFocusUntilThePlayerHasRisen_andDropItWhileLeaving() {
        assertEquals(FocusEntryDecision.AfterRise, focusEntryDecision(EnterExitState.PreEnter, EnterExitState.Visible))
        assertEquals(FocusEntryDecision.Now, focusEntryDecision(EnterExitState.Visible, EnterExitState.Visible))
        assertEquals(FocusEntryDecision.Drop, focusEntryDecision(EnterExitState.Visible, EnterExitState.PostExit))
        assertEquals(FocusEntryDecision.Drop, focusEntryDecision(EnterExitState.PreEnter, EnterExitState.PostExit))
    }

    @Test
    fun should_previewOnlyTheFirstFifthOfTheClose_neverOutrunningTheFinger() {
        val h = 2400f
        assertEquals(0f, focusPullTravel(0f, h), 0f)
        var last = 0f
        for (pull in listOf(10f, 60f, 240f, 600f, 1200f, 5000f)) {
            val t = focusPullTravel(pull, h)
            assertTrue("never past the finger", t <= pull + 1e-3f)
            assertTrue("never past a fifth of the close", t <= h * FocusPullPreviewShare + 1e-3f)
            assertTrue("follows the finger", t > last)
            last = t
        }
        // 1:1 at first
        assertEquals(10f, focusPullTravel(10f, h), 0.3f)
        assertEquals(0f, focusPullTravel(100f, 0f), 0f)
    }
}
