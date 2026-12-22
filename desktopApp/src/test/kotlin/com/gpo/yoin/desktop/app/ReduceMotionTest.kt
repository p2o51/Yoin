package com.gpo.yoin.desktop.app

import androidx.compose.animation.core.SpringSpec
import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.ported.theme.MotionProfile
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.theme.ReduceMotion
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP7: macOS's Reduce motion takes the movement out of Yoin's motion, as Android's reduced profile does. These
 * are the phone profile's springs (`-Dyoin.dev.motion=phone`); the desktop profile (YOI-61) is [DesktopFeelTest]'s.
 */
class ReduceMotionTest {
    @BeforeTest
    fun phone() = YoinMotion.setProfileForTest(MotionProfile.PHONE)

    @AfterTest
    fun reset() {
        ReduceMotion.setForTest(false)
        YoinMotion.setProfileForTest(MotionProfile.DESKTOP)
    }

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

    @Test
    fun should_readWindowsAnimationSetting_onlyOnWindows() {
        val shown = ReduceMotion.windowsAnimations()
        if (DesktopOs.isWindows) assertNotNull(shown, "user32 answers") else assertNull(shown)
        ReduceMotion.refresh()
        if (DesktopOs.isWindows) assertEquals(shown == false, ReduceMotion.enabled, "Animation effects off = reduced")
    }
}
