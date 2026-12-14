package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.desktop.ported.theme.MotionProfile
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.theme.DesktopStateLayer
import com.gpo.yoin.desktop.theme.ReduceMotion
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YOI-61: the desktop's click rules and motion profile, without a window. */
class DesktopFeelTest {
    @AfterTest
    fun reset() {
        YoinMotion.setProfileForTest(MotionProfile.DESKTOP)
        ReduceMotion.setForTest(false)
    }

    @Test
    fun should_actOnTheFirstClickAtOnce_when_aDoubleClickActionExists() {
        assertEquals(ClickAction.CLICK, clickActionFor(1, hasDoubleClick = true), "click 1 is a click, never held back")
        assertEquals(ClickAction.DOUBLE, clickActionFor(2, hasDoubleClick = true))
        assertEquals(ClickAction.NONE, clickActionFor(3, hasDoubleClick = true), "a third click doesn't play again")
    }

    @Test
    fun should_clickEveryTime_when_thereIsNoDoubleClickAction() {
        (1..4).forEach { assertEquals(ClickAction.CLICK, clickActionFor(it, hasDoubleClick = false), "Next pressed $it times skips $it times") }
    }

    @Test
    fun should_countARun_when_pressesAreCloseInTimeAndPlace() {
        val c = ClickCounter()
        assertEquals(1, c.next(1_000, Offset(10f, 10f), timeoutMs = 300, slopPx = 8f))
        assertEquals(2, c.next(1_200, Offset(12f, 11f), timeoutMs = 300, slopPx = 8f))
        assertEquals(3, c.next(1_400, Offset(12f, 11f), timeoutMs = 300, slopPx = 8f))
        assertEquals(1, c.next(1_800, Offset(12f, 11f), timeoutMs = 300, slopPx = 8f), "too late: a new run")
        assertEquals(1, c.next(1_900, Offset(60f, 11f), timeoutMs = 300, slopPx = 8f), "too far: a new run")
    }

    @Test
    fun should_drawTheStateLayerAtEightAndTwelvePercent_when_hoveredOrPressed() {
        assertEquals(0f, DesktopStateLayer.alphaFor(hovered = false, pressed = false))
        assertEquals(0.08f, DesktopStateLayer.alphaFor(hovered = true, pressed = false))
        assertEquals(0.12f, DesktopStateLayer.alphaFor(hovered = true, pressed = true))
        assertEquals(0.12f, DesktopStateLayer.alphaFor(hovered = false, pressed = true))
    }

    private fun settleMs(spec: FiniteAnimationSpec<Float>): Long =
        spec.vectorize(Float.VectorConverter).getDurationNanos(AnimationVector1D(0f), AnimationVector1D(1f), AnimationVector1D(0f)) / 1_000_000

    @Test
    fun should_beShortAndCriticallyDamped_when_theDesktopProfileIsOn() {
        YoinMotion.setProfileForTest(MotionProfile.DESKTOP)
        assertTrue(YoinMotion.desktop)
        assertTrue(YoinMotion.fastEffectsSpec<Float>() is SnapSpec, "hover and press colours snap")
        listOf(YoinMotion.spatialSpring<Float>(), YoinMotion.fastSpatialSpring(), YoinMotion.slowSpatialSpring(), YoinMotion.defaultEffectsSpec(), YoinMotion.slowEffectsSpec(), YoinMotion.morphSpec(), YoinMotion.surfaceExitSpec()).forEach {
            assertEquals(1f, (it as SpringSpec<Float>).dampingRatio, "no overshoot on the desktop")
        }
        assertTrue(settleMs(YoinMotion.spatialSpring()) <= 100, "movement settles within 100 ms: ${settleMs(YoinMotion.spatialSpring())}")
        assertTrue(settleMs(YoinMotion.defaultEffectsSpec()) <= 120, "fades within 120 ms")
        assertTrue(settleMs(YoinMotion.slowEffectsSpec()) <= 150, "cover cross-fades within 150 ms: ${settleMs(YoinMotion.slowEffectsSpec())}")
        assertTrue(settleMs(YoinMotion.surfaceExitSpec()) <= 80, "a surface closes within 80 ms: ${settleMs(YoinMotion.surfaceExitSpec())}")
        assertTrue(settleMs(YoinMotion.morphSpec()) <= 150, "the rail's morph, no bounce, about 110 ms")
        assertEquals(1f, YoinMotion.scaleFrom(0.94f), "nothing grows in")
        assertEquals(0f, YoinMotion.offsetFrom(16f), "nothing slides in")
        assertTrue(YoinMotion.surfacesOpenInstantly)
    }

    @Test
    fun should_keepThePhonesSprings_when_thePhoneProfileIsChosen() {
        YoinMotion.setProfileForTest(MotionProfile.PHONE)
        assertTrue((YoinMotion.fastSpatialSpring<Float>() as SpringSpec<Float>).dampingRatio < 1f, "the expressive bounce, for A/B")
        assertEquals(0.94f, YoinMotion.scaleFrom(0.94f))
        assertTrue(!YoinMotion.surfacesOpenInstantly)
    }
}
