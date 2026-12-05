package com.gpo.yoin.desktop.app

import androidx.compose.animation.core.SpringSpec
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.theme.ReduceMotion
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Mac 0.8 WP7: macOS's Reduce motion takes the movement out of Yoin's motion, as Android's reduced profile does. */
class ReduceMotionTest {
    @AfterTest
    fun reset() = ReduceMotion.setForTest(false)

    private fun damping(spec: Any) = (spec as SpringSpec<*>).dampingRatio

    @Test
    fun should_settleSpatialSpringsWithoutOvershoot_when_reduceMotionIsOn() {
        ReduceMotion.setForTest(false)
        assertTrue(damping(YoinMotion.spatialSpring<Float>()) < 1f, "expressive springs overshoot")
        assertTrue(damping(YoinMotion.fastSpatialSpring<Float>()) < 1f)
        assertEquals(0.94f, YoinMotion.scaleFrom(0.94f))
        assertEquals(16f, YoinMotion.offsetFrom(16f))
        ReduceMotion.setForTest(true)
        listOf(YoinMotion.spatialSpring<Float>(), YoinMotion.fastSpatialSpring<Float>(), YoinMotion.slowSpatialSpring<Float>()).forEach {
            assertEquals(1f, damping(it), "critically damped under Reduce motion")
        }
        assertEquals(1f, YoinMotion.scaleFrom(0.94f), "no growing in")
        assertEquals(0f, YoinMotion.offsetFrom(16f), "no sliding in")
    }
}
