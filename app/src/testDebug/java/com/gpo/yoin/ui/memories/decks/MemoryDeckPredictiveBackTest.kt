package com.gpo.yoin.ui.memories.decks

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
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

/**
 * YOI-96: system back on an open deck. Half way through the gesture the card after the one in view has drawn in
 * (smaller, its top where it was); called off, the deck is as it was; let go, the deck folds.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-xhdpi")
class MemoryDeckPredictiveBackTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val first = hasStateDescription("第 1 张，共 5 张")
    private val second = hasStateDescription("第 2 张，共 5 张")

    private fun openDecember() {
        val deck = MemoryCardSamples.deck(null, null)
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}) }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasContentDescription("12 月", substring = true)).performClick()
        rule.waitForIdle()
    }

    private fun bounds(card: androidx.compose.ui.test.SemanticsMatcher): Rect {
        val b = rule.onNode(card).getUnclippedBoundsInRoot()
        return Rect(b.left.value, b.top.value, b.right.value, b.bottom.value)
    }

    private fun back(progress: Float) = BackEventCompat(0f, 400f, progress, BackEventCompat.EDGE_LEFT)

    private fun scrub(vararg progress: Float) {
        rule.runOnUiThread {
            val dispatcher = rule.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(back(0f))
            progress.forEach { dispatcher.dispatchOnBackProgressed(back(it)) }
        }
        rule.waitForIdle()
    }

    @Test
    fun theCardsDrawInHalfWayAndComeBackWhenCalledOff() {
        openDecember()
        val focusBefore = bounds(first)
        val nextBefore = bounds(second)

        scrub(0.1f, 0.3f, 0.5f)
        val focus = bounds(first)
        val next = bounds(second)
        // the card after shrinks toward the one in view, and never moves up the page
        assertTrue("next width ${next.width} vs ${nextBefore.width}", next.width < nextBefore.width * 0.9f)
        assertEquals(nextBefore.top, next.top, 0.5f)
        // the one in view stays put (a hair smaller, its foot where it was)
        assertTrue(focus.top >= focusBefore.top - 0.5f)
        assertEquals(focusBefore.bottom, focus.bottom, 0.5f)
        assertTrue(focus.width > next.width)

        // past half way it holds
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.dispatchOnBackProgressed(back(0.9f)) }
        rule.waitForIdle()
        assertEquals(next.width, bounds(second).width, 0.5f)

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        rule.waitForIdle()
        assertRect(focusBefore, bounds(first))
        assertRect(nextBefore, bounds(second))
    }

    @Test
    fun lettingGoFoldsTheDeck() {
        openDecember()
        scrub(0.2f, 0.4f)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(first).assertDoesNotExist()
        rule.onNode(hasContentDescription("12 月", substring = true)).assertExists()
    }

    @Test
    fun threeButtonBackFoldsTheDeck() {
        openDecember()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(first).assertDoesNotExist()
        rule.onNode(hasContentDescription("12 月", substring = true)).assertExists()
    }

    private fun assertRect(expected: Rect, actual: Rect) {
        assertEquals(expected.left, actual.left, 0.5f)
        assertEquals(expected.top, actual.top, 0.5f)
        assertEquals(expected.right, actual.right, 0.5f)
        assertEquals(expected.bottom, actual.bottom, 0.5f)
    }
}
