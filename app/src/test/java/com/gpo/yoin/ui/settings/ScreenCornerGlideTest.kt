package com.gpo.yoin.ui.settings

import android.graphics.Bitmap
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page's own corner and the bar's fill are one movement. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h700dp-notnight-mdpi")
class ScreenCornerGlideTest {

    @get:Rule
    val rule = createComposeRule()

    private var value by mutableFloatStateOf(12f)
    private lateinit var glide: ScreenCornerGlide
    private var barComposed = 0

    private fun open(start: Float) {
        value = start
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 700) {
                    glide = rememberScreenCornerGlide(value)
                    ScreenCornersPageContent(
                        value = value,
                        following = false,
                        reported = null,
                        onValueChange = { value = it },
                        onInteractionChange = {},
                        onFollow = {},
                        onBackClick = {},
                        examplesPlaying = false,
                        barModifier = Modifier
                            .testTag("bar")
                            .composed {
                                SideEffect { barComposed++ }
                                Modifier
                            },
                        glide = glide,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun bar(): Rect = rule.onNodeWithTag("bar").fetchSemanticsNode().boundsInRoot

    /** Where on the bar [dp] sits, from its left edge. */
    private fun at(dp: Float): Float = bar().run { height / 2f + (width - height) * dp / 64f }

    private fun shot(): Bitmap = rule.onRoot().captureToImage().asAndroidBitmap()

    /** The page's corner as drawn: the first page pixel of its top row, put back on the circle. */
    private fun assertCornerDrawn(shot: Bitmap, dp: Float) {
        val first = (0 until shot.width).first { android.graphics.Color.green(shot.getPixel(it, 0)) > 100 }
        val expected = dp - sqrt((dp - 0.25f).coerceAtLeast(0f))
        assertTrue("corner of $dp starts at $first, expected $expected", abs(first - expected) <= 2f)
    }

    private fun assertFillDrawn(shot: Bitmap, dp: Float) {
        val box = bar()
        val y = box.center.y.toInt()
        val ink = shot.getPixel(box.left.toInt() + 12, y)
        val drawn = (box.left.toInt() + 12 until shot.width).first { shot.getPixel(it, y) != ink } - box.left
        val expected = box.height + (box.width - box.height) * dp / 64f
        assertTrue("fill of $dp ends at $drawn, expected $expected", abs(drawn - expected) <= 1.5f)
    }

    @Test
    fun a_tap_takes_the_page_and_the_bar_there_together() {
        open(12f)
        rule.onNodeWithTag("bar").performTouchInput {
            down(Offset(at(32f), height / 2f))
            up()
        }
        val path = List(24) {
            rule.mainClock.advanceTimeByFrame()
            val dp = glide.dp
            val shot = shot()
            assertCornerDrawn(shot, dp)
            assertFillDrawn(shot, dp)
            dp
        }
        assertEquals(32f, value, 0f)
        assertTrue("it sets off at once: $path", path[2] > 12.1f)
        assertEquals("it lands: $path", 32f, path.last(), 0f)
        assertTrue("no swing past it: $path", path.max() <= 32.2f)
        assertTrue("only one way: $path", path.zipWithNext().all { (a, b) -> b >= a - 0.1f })
    }

    @Test
    fun the_glide_does_not_compose_the_bar() {
        open(12f)
        rule.onNodeWithTag("bar").performTouchInput {
            down(Offset(at(32f), height / 2f))
            up()
        }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val after = barComposed
        assertTrue("still on its way", glide.dp < 32f)
        repeat(30) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(32f, glide.dp, 0f)
        assertEquals(after, barComposed)
    }

    @Test
    fun a_drag_keeps_the_head_under_the_finger_and_lands_on_a_whole_dp() {
        open(12f)
        val bar = rule.onNodeWithTag("bar")
        // Far from the head: it catches up on the spring, on top of the finger's own way.
        var x = at(30f)
        bar.performTouchInput { down(Offset(x, height / 2f)) }
        var last = glide.dp
        repeat(50) { move ->
            x += 1f
            bar.performTouchInput { moveTo(Offset(x, height / 2f)) }
            rule.mainClock.advanceTimeByFrame()
            val dp = glide.dp
            // A dp of the bar is 4.75 px here.
            assertTrue("no jump at move $move: $last to $dp", abs(dp - last) < 9f)
            if (move > 45) assertEquals("under the finger", x, at(dp), 1f)
            last = dp
        }
        assertTrue("between two whole dp", glide.dp % 1f != 0f)
        assertEquals("the value stays whole", 0f, value % 1f, 0f)
        bar.performTouchInput { up() }
        repeat(20) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(value, glide.dp, 0f)
    }

    /** The Tips demo moves the value from outside, nearly every frame: the spring must not start over each time. */
    @Test
    fun a_value_that_moves_every_frame_is_followed() {
        open(64f)
        repeat(30) {
            rule.runOnIdle { value -= 1f }
            rule.mainClock.advanceTimeByFrame()
        }
        assertTrue("$value is shown as ${glide.dp}", abs(glide.dp - value) < 5f)
    }
}
