package com.gpo.yoin.ui.memories.decks

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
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

/** Letting go to fold a deck changes nothing by itself: the card pulled up under the bar doesn't jump over the month. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-mdpi")
class MemoryDecksFoldEdgeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun the_month_is_not_covered_as_the_fold_starts() {
        val deck = MemoryCardSamples.deck(null, null)
        var motion by mutableStateOf(MemoryDeckMotion(t = 1f, position = 4f, pull = 72.dp))
        rule.setContent { YoinTheme { Box { MemoryDecksFrame(deck, open = 0, motion = motion) } } }
        rule.waitForIdle()
        val held = barPixels()

        motion = motion.copy(closing = true)
        rule.waitForIdle()
        assertEquals("letting go", 0f, changed(held, barPixels()), 0.02f)

        // The edge is gone before the cards from above come in: none is cut in flight.
        motion = motion.copy(t = 0.9f)
        rule.waitForIdle()
        // The sample cover is close to the fill's colour, and the fill still covers the page here.
        val whole = changed(held, barPixels(), by = 8)
        assertTrue("the card is whole: $whole", whole > 0.3f)
    }

    @Test
    fun the_scroll_edge_runs_off_the_page_and_is_not_dropped_on_it() {
        val deck = MemoryCardSamples.deck(null, null)
        var motion by mutableStateOf(MemoryDeckMotion(t = 1f, position = 4f, pull = 72.dp, closing = true))
        rule.setContent { YoinTheme { Box { MemoryDecksFrame(deck, open = 0, motion = motion) } } }
        rule.waitForIdle()
        var before = barPixels()
        // The fold's first tenth, in frames of 16 ms.
        for (frame in 1..8) {
            motion = motion.copy(t = 1f - frame * 0.0145f)
            rule.waitForIdle()
            val after = barPixels()
            assertTrue("frame $frame uncovers ${changed(before, after)}", changed(before, after) < 0.4f)
            before = after
        }
    }

    /** The bar's part of the page: above the scroll edge. */
    private fun barPixels(): Bitmap = rule.onRoot().captureToImage().asAndroidBitmap().let {
        Bitmap.createBitmap(it, 0, 0, it.width, 60)
    }

    /** The share of pixels that are another colour, [by] more than so much (clearly, as it comes). */
    private fun changed(before: Bitmap, after: Bitmap, by: Int = 24): Float {
        var count = 0
        for (y in 0 until before.height) for (x in 0 until before.width) {
            val a = before.getPixel(x, y)
            val b = after.getPixel(x, y)
            if ((0..16 step 8).any { abs((a shr it and 0xff) - (b shr it and 0xff)) > by }) count++
        }
        return count.toFloat() / (before.width * before.height)
    }
}
