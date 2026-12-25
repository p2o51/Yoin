package com.gpo.yoin.ui.memories.decks

import android.graphics.Bitmap
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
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

/**
 * YOI-96: system back on an open deck. Half way through the gesture the card after the one in view has drawn in
 * (smaller, its top where it was); called off, the deck is as it was; let go, the deck folds. Back while the deck
 * opens turns it around where it is.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-xhdpi")
class MemoryDeckPredictiveBackTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val first = hasStateDescription("第 1 张，共 5 张")
    private val december = hasContentDescription("12 月", substring = true)
    private val second = hasStateDescription("第 2 张，共 5 张")

    private var profile by mutableStateOf(MotionProfile.Full)

    private fun openDecember(wait: Boolean = true) {
        show()
        rule.mainClock.autoAdvance = wait
        rule.onNode(december).performClick()
        rule.waitForIdle()
    }

    private fun show() {
        val deck = MemoryCardSamples.deck(null, null)
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                YoinTheme { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}) }
            }
        }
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

    @Test
    fun backWhileTheDeckOpensRunsItBackFromWhereItIs() {
        openDecember(wait = false)
        rule.mainClock.advanceTimeBy(570)
        val opening = page()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        var before = opening
        repeat(4) {
            rule.mainClock.advanceTimeByFrame()
            val after = page()
            assertTrue("frame $it changes ${changed(before, after)} of the page", changed(before, after) < 0.12f)
            before = after
        }
        rule.mainClock.advanceTimeBy(700)
        rule.onNode(december).assertExists()
        // The opening is over for good: nothing brings the deck back, and it opens again to the end.
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(december).performClick()
        rule.mainClock.advanceTimeBy(1_500)
        rule.onNode(first).assertExists()
    }

    @Test
    fun withReducedMotionTheDeckIsOpenAndFoldedAtOnce() {
        profile = MotionProfile.AdaptiveReduced
        openDecember(wait = false)
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(first).assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(first).assertDoesNotExist()
        rule.onNode(december).assertExists()
    }

    @Test
    fun aTapGoesByTheMotionProfileOfItsMoment() {
        profile = MotionProfile.AdaptiveReduced
        show()
        rule.mainClock.autoAdvance = false
        profile = MotionProfile.Full
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(december).performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(first).assertDoesNotExist()
        rule.mainClock.advanceTimeBy(1_500)
        rule.onNode(first).assertExists()

        profile = MotionProfile.AdaptiveReduced
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val fold = rule.onNode(first).fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        rule.runOnUiThread { fold.action() }
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(december).performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNode(first).assertExists()
    }

    @Test
    fun theStreamLandsOnACardWithoutAJump() {
        openDecember()
        rule.mainClock.autoAdvance = false
        rule.onNode(first).performTouchInput { swipeUp(durationMillis = 120) }
        val tops = List(90) {
            rule.mainClock.advanceTimeByFrame()
            bounds(second).top
        }
        val steps = tops.zipWithNext { a, b -> abs(b - a) }
        assertTrue("it moved: $tops", steps.sum() > 100f)
        assertTrue("the last step is under a pixel: $steps", steps.last { it > 0f } <= 0.5f)
    }

    private fun page(): Bitmap = rule.onRoot().captureToImage().asAndroidBitmap()

    /** The share of pixels that are clearly another colour. */
    private fun changed(before: Bitmap, after: Bitmap): Float {
        var count = 0
        for (y in 0 until before.height step 4) for (x in 0 until before.width step 4) {
            val a = before.getPixel(x, y)
            val b = after.getPixel(x, y)
            if ((0..16 step 8).any { abs((a shr it and 0xff) - (b shr it and 0xff)) > 24 }) count++
        }
        return count * 16f / (before.width * before.height)
    }

    private fun assertRect(expected: Rect, actual: Rect) {
        assertEquals(expected.left, actual.left, 0.5f)
        assertEquals(expected.top, actual.top, 0.5f)
        assertEquals(expected.right, actual.right, 0.5f)
        assertEquals(expected.bottom, actual.bottom, 0.5f)
    }
}
