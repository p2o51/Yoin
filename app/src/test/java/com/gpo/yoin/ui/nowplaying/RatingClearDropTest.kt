package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The rating column's clear (owner 2026-11-28): an empty bar is "not rated", 0.0 is a score. Holding
 * the bar turns the heart under it into a clear button; lifting the finger on that button takes the
 * rating back to not rated, lifting anywhere else keeps the value under the finger as before.
 */
@RunWith(RobolectricTestRunner::class)
class RatingClearDropTest {

    @get:Rule
    val rule = createComposeRule()

    private val commits = mutableListOf<Float>()
    private val clears = mutableListOf<Float?>()
    private var stored by mutableStateOf<Float?>(7.5f)
    private val target = RatingClearTarget()

    private fun setColumn() {
        rule.setContent {
            YoinTheme {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
                    NowPlayingRatingBar(
                        songId = "tr-1128",
                        rating = stored,
                        onRatingCommit = { commits += it },
                        clear = target,
                        onRatingClear = { clears += it },
                        modifier = Modifier.height(BarHeight.dp).testTag(BAR),
                    )
                    Spacer(Modifier.height(Gap.dp))
                    RatingClearSlot(target = target, starred = false) {
                        Box(Modifier.size(44.dp).testTag(HEART))
                    }
                }
            }
        }
    }

    @Test
    fun should_clearToNotRated_when_theFingerLiftsOnTheClearButton() {
        setColumn()

        rule.onNodeWithTag(BAR).performTouchInput {
            down(at(0.6f))
            moveTo(at(0.2f))
        }
        rule.waitForIdle()
        // Dragging: the heart's place is the clear button now.
        assertTrue(target.armed)
        assertFalse(target.over)

        rule.onNodeWithTag(BAR).performTouchInput { moveTo(onClearButton()) }
        rule.waitForIdle()
        assertTrue(target.over)
        // Over it the bar previews what lifting leaves: nothing, not 0.0.
        rule.onNodeWithTag(BAR).assert(notRated())

        rule.onNodeWithTag(BAR).performTouchInput { up() }
        rule.waitForIdle()

        assertEquals(listOf<Float?>(7.5f), clears)
        assertEquals(emptyList<Float>(), commits)
        assertFalse(target.armed)
        assertFalse(target.over)
        // Empty until the stored rating agrees, and after.
        rule.onNodeWithTag(BAR).assert(notRated())
        stored = null
        rule.waitForIdle()
        rule.onNodeWithTag(BAR).assert(notRated())
    }

    @Test
    fun should_giveAZeroScoreNotUnrated_when_dragToTheBottomOfTheBar() {
        setColumn()

        rule.onNodeWithTag(BAR).performTouchInput {
            down(at(0.6f))
            moveTo(at(0.3f))
            moveTo(at(0f))
        }
        rule.waitForIdle()
        assertFalse(target.over)
        rule.onNodeWithTag(BAR).assert(shows(0f))
        rule.onNodeWithTag(BAR).assert(stateIs("Rated 0.0 out of 10"))

        rule.onNodeWithTag(BAR).performTouchInput { up() }
        rule.waitForIdle()

        assertEquals(listOf(0f), commits)
        assertEquals(emptyList<Float?>(), clears)
    }

    @Test
    fun should_keepTheValueUnderTheFinger_when_itLeavesTheClearButtonBeforeLifting() {
        setColumn()

        rule.onNodeWithTag(BAR).performTouchInput {
            down(at(0.6f))
            moveTo(at(0.2f))
            moveTo(onClearButton())
        }
        rule.waitForIdle()
        assertTrue(target.over)

        rule.onNodeWithTag(BAR).performTouchInput {
            moveTo(at(0.4f))
            up()
        }
        rule.waitForIdle()

        assertEquals(listOf(4f), commits)
        assertEquals(emptyList<Float?>(), clears)
        rule.onNodeWithTag(BAR).assert(shows(4f))
    }

    @Test
    fun should_notShowTheClearButton_when_theBarIsOnlyTapped() {
        setColumn()
        rule.mainClock.autoAdvance = false

        rule.onNodeWithTag(BAR).performTouchInput { down(at(0.5f)) }
        rule.mainClock.advanceTimeBy(48L)
        assertFalse(target.armed)
        rule.onNodeWithTag(BAR).performTouchInput { up() }
        rule.mainClock.advanceTimeBy(48L)

        assertFalse(target.armed)
        assertEquals(listOf(5f), commits)
        assertEquals(emptyList<Float?>(), clears)
    }

    @Test
    fun should_showTheClearButton_when_aStillFingerHoldsTheBar() {
        setColumn()
        rule.mainClock.autoAdvance = false

        rule.onNodeWithTag(BAR).performTouchInput { down(at(0.5f)) }
        rule.mainClock.advanceTimeBy(400L)
        assertTrue(target.armed)

        rule.onNodeWithTag(BAR).performTouchInput { up() }
        rule.mainClock.advanceTimeBy(48L)
        assertFalse(target.armed)
        assertEquals(listOf(5f), commits)
    }

    @Test
    fun should_offerClearRatingToAccessibility_when_theBarHoldsAScore() {
        setColumn()

        val actions = rule.onNodeWithTag(BAR).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        val clear = actions?.singleOrNull { it.label == "Clear rating" }
        assertTrue(clear != null)
        rule.runOnIdle { clear!!.action() }
        rule.waitForIdle()

        assertEquals(listOf<Float?>(7.5f), clears)
        assertEquals(emptyList<Float>(), commits)
        rule.onNodeWithTag(BAR).assert(notRated())

        // Not rated: nothing to clear, no action.
        stored = null
        rule.waitForIdle()
        val after = rule.onNodeWithTag(BAR).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertNull(after?.singleOrNull { it.label == "Clear rating" })
    }

    /** The point on the bar that reads [fraction] of a full rating. */
    private fun TouchInjectionScope.at(fraction: Float) = Offset(centerX, height * (1f - fraction))

    /** The middle of the clear button, under the bar (in the bar's coordinates). */
    private fun TouchInjectionScope.onClearButton() = Offset(centerX, height + (Gap + 22).dp.toPx())

    private fun shows(rating: Float) = SemanticsMatcher.expectValue(
        SemanticsProperties.ProgressBarRangeInfo,
        ProgressBarRangeInfo(current = rating, range = 0f..10f, steps = 99),
    )

    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    private fun notRated() = stateIs("Not rated")

    private companion object {
        const val BAR = "ratingBar"
        const val HEART = "heart"
        const val BarHeight = 300
        const val Gap = 8
    }
}
