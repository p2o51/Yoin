package com.gpo.yoin.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The small phone of Screen corners goes from one example to the next without a cut. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-mdpi")
class CornerExamplesTest {

    @get:Rule
    val rule = createComposeRule()

    private fun open(profile: MotionProfile = MotionProfile.Full) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        ScreenCornersPageContent(
                            value = 40f,
                            following = false,
                            reported = null,
                            onValueChange = {},
                            onInteractionChange = {},
                            onFollow = {},
                            onBackClick = {},
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun map(): PixelMap = rule.onRoot().captureToImage().toPixelMap()

    /** The phone's middle (the page's weighted middle, where the phone sits). */
    private val middle = Offset(206f, 440f)

    private fun tap() = rule.onRoot().performTouchInput { click(middle) }

    private fun distance(a: Color, b: Color) = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    /** The clock on by [millis], the middle's biggest change from one frame to the next. */
    private fun biggestStep(millis: Long): Float {
        val seen = mutableListOf(map()[206, 440])
        repeat((millis / 16).toInt()) {
            rule.mainClock.advanceTimeByFrame()
            seen += map()[206, 440]
        }
        return seen.zipWithNext(::distance).max()
    }

    @Test
    fun a_tap_half_way_fades_to_the_next_example() {
        open()
        tap()
        // Memories, on its way up.
        rule.mainClock.advanceTimeBy(560)
        val before = map()[206, 440]
        tap()
        val step = biggestStep(350)
        val after = map()[206, 440]
        val total = distance(before, after)
        assertTrue("another example is there: $before $after", total > 0.05f)
        assertTrue("no cut: $step of $total", step < total * 0.4f)
    }

    @Test
    fun it_moves_on_by_itself_without_a_cut() {
        open()
        tap()
        // Memories plays through and hands over to Back: a full page to a full page.
        rule.mainClock.advanceTimeBy(400)
        var frames = 0
        while (rule.onAllNodesWithText("Back gesture").fetchSemanticsNodes().isEmpty()) {
            assertTrue("it moves on by itself", frames++ < 400)
            rule.mainClock.advanceTimeByFrame()
        }
        val before = map()[206, 440]
        val step = biggestStep(350)
        val after = map()[206, 440]
        val total = distance(before, after)
        assertTrue("another example is there: $before $after", total > 0.05f)
        assertTrue("no cut: $step of $total", step < total * 0.4f)
    }

    @Test
    fun reduced_motion_holds_a_still_and_a_tap_swaps_it() {
        open(MotionProfile.AdaptiveReduced)
        rule.mainClock.advanceTimeBy(200)
        val still = map().buffer
        rule.mainClock.advanceTimeBy(5_000)
        assertTrue("nothing moves by itself", still.contentEquals(map().buffer))
        tap()
        rule.mainClock.advanceTimeBy(64)
        val next = map().buffer
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue("the next still is there at once", next.contentEquals(map().buffer))
        assertEquals(false, still.contentEquals(next))
    }
}
