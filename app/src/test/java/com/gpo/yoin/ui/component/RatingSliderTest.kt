package com.gpo.yoin.ui.component

import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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

    /** The album rate sheet's wiring: the bar's value follows onRatingChange, committed when the press ends. */
    private class Committing {
        var live by mutableStateOf<Float?>(8.5f)
        val commits = mutableListOf<Float?>()
        var pressed = false
    }

    private lateinit var hostView: View

    private fun setBar(c: Committing) = rule.setContent {
        hostView = LocalView.current
        YoinTheme {
            RatingSlider(
                rating = c.live,
                onRatingChange = { c.live = it },
                orientation = Orientation.Horizontal,
                claimOnDown = false,
                onInteractionChange = { active ->
                    c.pressed = active
                    if (!active) c.commits += c.live
                },
                modifier = Modifier.width(320.dp).testTag("bar"),
            )
        }
    }

    /** What TalkBack sends on swipe up / down (or the volume keys) to an adjustable node. */
    private fun scroll(action: Int) {
        val id = rule.onNodeWithTag("bar").fetchSemanticsNode().id
        rule.runOnUiThread {
            assertTrue("action $action refused", hostView.accessibilityNodeProvider!!.performAction(id, action, null))
        }
        rule.waitForIdle()
    }

    // YOI-140: the bar read "8.5 out of 10" but TalkBack couldn't change it (no setProgress, so no scroll actions).
    @Test
    fun should_commitAnExactScore_when_talkBackSetsTheBar() {
        val c = Committing()
        setBar(c)
        val bar = rule.onNodeWithTag("bar")
        assertEquals(
            ProgressBarRangeInfo(8.5f, 0f..10f, steps = 99),
            bar.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo],
        )
        bar.assert(stateIs("Rated 8.5 out of 10"))

        bar.performSemanticsAction(SemanticsActions.SetProgress) { it(7.04f) }
        rule.waitForIdle()
        assertEquals(7.0f, c.live)
        assertEquals(listOf<Float?>(7.0f), c.commits)
        assertEquals(false, c.pressed)
        bar.assert(stateIs("Rated 7.0 out of 10"))
    }

    @Test
    fun should_stepATenth_when_talkBackScrollsForwardOrBackward() {
        val c = Committing()
        setBar(c)
        scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        assertEquals(8.6f, c.live)
        scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        assertEquals(8.4f, c.live)
        assertEquals(listOf<Float?>(8.6f, 8.5f, 8.4f), c.commits)
        rule.onNodeWithTag("bar").assert(stateIs("Rated 8.4 out of 10"))
        // Held at the top.
        c.live = 10f
        rule.waitForIdle()
        scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        assertEquals(10f, c.live)
    }
}
