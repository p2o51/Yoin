package com.gpo.yoin.ui.experience

import com.gpo.yoin.ui.experience.EdgeAdvanceDirection.Backward
import com.gpo.yoin.ui.experience.EdgeAdvanceDirection.Forward
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drawn half of an edge pull: it goes with the finger, and a release leaves it where it is. */
class EdgeAdvanceHintTest {
    private val state = EdgeAdvanceState(triggerPx = 100f, maxPullPx = 140f, resistance = 0.5f)

    @Test
    fun should_leanWithThePull_and_stayOutWhenLetGo() {
        state.registerPull(Forward, 80f) {}
        assertEquals(-0.4f, state.hint, 1e-4f)
        assertEquals(0.4f, state.progress, 1e-4f)
        assertFalse(state.isHintLoose)

        state.reset()
        assertEquals("the logic is done with it", 0f, state.progress, 0f)
        assertEquals("the picture is not", -0.4f, state.hint, 1e-4f)
        assertTrue(state.isHintLoose)
    }

    @Test
    fun should_goOnFromWhereItIs_when_pulledAgainOnTheWayHome() {
        state.registerPull(Backward, 80f) {}
        state.reset()
        state.registerPull(Backward, 20f) {}
        assertEquals(0.5f, state.hint, 1e-4f)
        assertEquals(0.1f, state.progress, 1e-4f)
    }

    @Test
    fun should_goBackWithTheFinger_and_stopAtNothing() {
        state.registerPull(Forward, 80f) {}
        state.relaxHint(-10f)
        assertEquals("further out is no way back", -0.4f, state.hint, 1e-4f)
        state.relaxHint(40f)
        assertEquals(-0.2f, state.hint, 1e-4f)
        state.relaxHint(400f)
        assertEquals(0f, state.hint, 0f)
        assertEquals("the release rule still counts the pull", 0.4f, state.progress, 1e-4f)
    }

    @Test
    fun should_stayWhereTheTriggerTookIt() {
        var asked = 0
        repeat(5) { state.registerPull(Forward, 50f) { asked++ } }
        assertEquals(1, asked)
        assertEquals(-1f, state.hint, 1e-4f)
    }
}
