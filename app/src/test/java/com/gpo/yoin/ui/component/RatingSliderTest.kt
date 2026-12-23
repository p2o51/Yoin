package com.gpo.yoin.ui.component

import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RatingSliderTest {

    @get:Rule
    val rule = createComposeRule()

    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun should_showNoNumber_when_trackIsNotRated() {
        rule.setContent {
            YoinTheme { RatingSlider(rating = null, onRatingChange = {}, modifier = Modifier.height(200.dp)) }
        }

        rule.onNode(stateIs("Not rated")).assertExists()
        rule.onNodeWithText("0.0").assertDoesNotExist()
    }

    @Test
    fun should_showZeroPointZero_when_trackIsRatedZero() {
        rule.setContent {
            YoinTheme { RatingSlider(rating = 0f, onRatingChange = {}, modifier = Modifier.height(200.dp)) }
        }

        rule.onNodeWithText("0.0").assertIsDisplayed()
        rule.onNode(stateIs("Rated 0.0 out of 10")).assertExists()
    }

    @Test
    fun should_setAScore_when_unratedBarIsTapped() {
        var rating by mutableStateOf<Float?>(null)
        rule.setContent {
            YoinTheme {
                RatingSlider(rating = rating, onRatingChange = { rating = it }, modifier = Modifier.height(200.dp))
            }
        }

        rule.onNode(stateIs("Not rated")).performClick()
        rule.waitForIdle()

        // A tap lands mid-bar: a score, with its number on the bar.
        val score = rating
        assertNotNull(score)
        score!!
        assertEquals(5f, score, 0.11f)
        rule.onNodeWithText(ratingLabel(score)!!).assertIsDisplayed()
    }

    /** The top of the fill on a 200dp bar, as a fraction of it, read from the pixels. */
    private fun drawnFill(): Float {
        val image = rule.onNodeWithTag("bar").captureToImage().asAndroidBitmap()
        // Beside the number, inside the capsule's straight sides.
        val x = image.width / 8
        val fill = image.getPixel(x, image.height - image.width)
        val top = (0 until image.height).first { image.getPixel(x, it) == fill }
        return 1f - top.toFloat() / image.height
    }

    @Test
    fun should_moveTheFillWithTheFinger_when_dragging() {
        var rating by mutableStateOf<Float?>(5f)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                RatingSlider(
                    rating = rating,
                    onRatingChange = { rating = it },
                    modifier = Modifier.height(400.dp).testTag("bar"),
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        val bar = rule.onNodeWithTag("bar")
        bar.performTouchInput { down(Offset(centerX, height * 0.5f)) }
        rule.mainClock.advanceTimeBy(1_000)
        val before = drawnFill()

        bar.performTouchInput { moveTo(Offset(centerX, height * 0.3f)) }
        rule.mainClock.advanceTimeByFrame()
        // The whole move in one frame, not the start of a spring towards it.
        assertEquals(before + 0.2f, drawnFill(), 0.01f)

        bar.performTouchInput { moveTo(Offset(centerX, height * 0.6f)) }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(before - 0.1f, drawnFill(), 0.01f)

        bar.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(4f, rating!!, 0.01f)
        assertEquals(before - 0.1f, drawnFill(), 0.01f)
    }

    @Test
    fun should_glideToThePress_when_itLandsAwayFromTheFill() = runTest {
        val fill = RatingFill(0.2f)
        fill.follow(0.8f)
        // Nothing jumps on the press; the drag still counts in full on top of it.
        assertEquals(0.2f, fill.fraction, 0.0001f)
        fill.follow(0.9f)
        assertEquals(0.3f, fill.fraction, 0.0001f)
        withContext(StillClock()) { fill.settle(spring()) }
        assertEquals(0.9f, fill.fraction, 0.0001f)
        fill.release()
        fill.rest(0.8f)
        assertEquals(0.9f, fill.fraction, 0.0001f)
        withContext(StillClock()) { fill.settle(spring()) }
        assertEquals(0.8f, fill.fraction, 0.0001f)
    }

    /** Frames 16ms apart, at once. */
    private class StillClock : MonotonicFrameClock {
        private var now = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            now += 16_000_000L
            return onFrame(now)
        }
    }
}
