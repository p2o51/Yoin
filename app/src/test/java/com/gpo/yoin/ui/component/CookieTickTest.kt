package com.gpo.yoin.ui.component

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Yoin's check box: a check box to TalkBack and to a finger, whatever it looks like. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class CookieTickTest {

    @get:Rule
    val rule = createComposeRule()

    private var on by mutableStateOf(false)
    private val tick get() = rule.onNodeWithContentDescription("Slow Ferry")

    private fun show(profile: MotionProfile = MotionProfile.Full) = rule.setContent {
        YoinTheme {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                CookieTick(on, { on = it }, Modifier.semantics { contentDescription = "Slow Ferry" })
            }
        }
    }

    private fun turn(to: Boolean) {
        rule.runOnUiThread { on = to }
        rule.waitForIdle()
    }

    /** How many of its points are painted at all. */
    private fun painted(): Int = tick.captureToImage().asAndroidBitmap().let { map ->
        val ground = map.getPixel(0, 0)
        (0 until map.width).sumOf { x -> (0 until map.height).count { y -> map.getPixel(x, y) != ground } }
    }

    @Test
    fun should_beACheckBox_ofAFingersSize() {
        show()
        tick.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assertIsOff()
        tick.performClick().assertIsOn()
        tick.performClick().assertIsOff()
    }

    @Test
    fun should_growIntoTheCookie_andBeTheRingAgainSooner() {
        show()
        val ring = painted()
        rule.mainClock.autoAdvance = false
        fun framesTo(done: () -> Boolean): Int {
            var frames = 0
            while (!done() && frames < 200) {
                rule.mainClock.advanceTimeByFrame()
                frames++
            }
            return frames
        }
        turn(true)
        rule.mainClock.advanceTimeBy(2_000)
        val cookie = painted()
        assertTrue("$ring, $cookie", cookie > ring * 2)
        turn(false)
        val back = framesTo { painted() <= ring }
        turn(true)
        val there = framesTo { painted() >= cookie }
        assertTrue("back in $back frames, there in $there", back < 40)
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(cookie, painted())
    }

    @Test
    fun should_onlyFade_when_motionIsReduced() {
        show(MotionProfile.AdaptiveReduced)
        rule.mainClock.autoAdvance = false
        turn(true)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val early = painted()
        rule.mainClock.advanceTimeBy(2_000)
        val late = painted()
        assertTrue("the whole cookie from the start: $early of $late", early >= late * 95 / 100)
    }
}
