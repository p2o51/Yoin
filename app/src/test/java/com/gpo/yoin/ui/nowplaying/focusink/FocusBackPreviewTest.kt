package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's back rule (YOI-65, `.claude/skills/predictive-back`): while the finger is down a surface
 * only moves a small preview, about the first 20% of its motion; the rest plays after release.
 */
class FocusBackPreviewTest {

    private fun inFocus() = FocusInkHandoff().apply { repeat(200) { step(1f, 1 / 60.0, false, null, Float.NaN) } }

    @Test
    fun aFullBackGesture_onlyPreviewsTheFirstFifthOfFocusExit() {
        assertTrue(FocusBackScrubDepth <= 0.2f)
        val h = inFocus()
        repeat(60) { h.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = 1f) }
        assertTrue("held at ${h.e}", h.e >= 0.8f - 1e-3f)
        assertEquals(1f - FocusBackScrubDepth, h.e, 0.01f)
    }

    @Test
    fun releaseRunsTheRestOfTheExit() {
        val h = inFocus()
        repeat(60) { h.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = 1f) }
        repeat(90) { h.step(0f, 1 / 60.0, false, null, Float.NaN) }
        assertEquals(0f, h.e, 1e-4f)
    }
}
