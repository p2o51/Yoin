package com.gpo.yoin.wear.ui

import com.gpo.yoin.wear.ui.components.CrownSteps
import org.junit.Assert.assertEquals
import org.junit.Test

class CrownStepsTest {

    @Test
    fun should_giveOneStepPerClick_when_aBezelSendsWholeUnits() {
        val crown = CrownSteps(unitPx = 64f)
        assertEquals(1, crown.steps(64f))
        assertEquals(-1, crown.steps(-64f))
        assertEquals(3, crown.steps(192f))
    }

    @Test
    fun should_sumFractions_when_aCrownTurnsSmoothly() {
        val crown = CrownSteps(unitPx = 64f)
        // CROWN_UNITS_PER_STEP = 0.5 unit: 0.25 unit twice is one step.
        assertEquals(0, crown.steps(16f))
        assertEquals(1, crown.steps(16f))
        assertEquals(0, crown.steps(-16f))
        assertEquals(-1, crown.steps(-16f))
    }
}
