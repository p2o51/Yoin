package com.gpo.yoin.ui.memories.decks

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page's gestures: the list comes back to exactly where it started after a scroll down and back up; a deck stays open at its last card. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-xhdpi")
class MemoryDecksScrollTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun scrollDownAndBackLandsWhereItStarted() = roundTrip(600L)

    @Test
    fun flingDownAndBackLandsWhereItStarted() = roundTrip(150L)

    private fun roundTrip(millis: Long) {
        val deck = MemoryCardSamples.deck(null, null)
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}) }
            }
        }
        rule.waitForIdle()
        val before = rule.onRoot().captureToImage().asAndroidBitmap()
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.5f, durationMillis = millis) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeDown(startY = bottom * 0.5f, endY = bottom * 0.8f, durationMillis = millis) }
        rule.waitForIdle()
        val after = rule.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(0, shift(before, after))
    }

    /** Snapping onto the last card (the spring overshoots it a hair) keeps the deck open, at that card. */
    @Test
    fun theLastCardStaysOpen() {
        val deck = MemoryCardSamples.deck(null, null)
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme { MemoryDecksPage(deck, onBack = {}, onOpenCard = {}) }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasContentDescription("12 月", substring = true)).performClick()
        rule.waitForIdle()
        repeat(4) {
            rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.45f, durationMillis = 200) }
            rule.waitForIdle()
        }
        rule.onNode(hasStateDescription("第 5 张，共 5 张")).assertExists()
    }

    /** The vertical offset (px) that best lines [after] up with [before] over the list's middle band. */
    private fun shift(before: Bitmap, after: Bitmap): Int {
        val x0 = 0
        val y0 = before.height / 4
        val y1 = before.height * 3 / 4
        return (-16..16).minBy { s ->
            var diff = 0L
            for (y in y0 until y1 step 3) for (x in x0 until before.width step 7) {
                val a = before.getPixel(x, y)
                val b = after.getPixel(x, y + s)
                diff += kotlin.math.abs((a shr 8 and 0xff) - (b shr 8 and 0xff))
            }
            diff
        }
    }
}
