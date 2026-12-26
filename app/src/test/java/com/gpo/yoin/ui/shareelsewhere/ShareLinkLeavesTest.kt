package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.data.shareelsewhere.AggregateState
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** song.link has no page for this song: its bar closes together with the gap under it, and the tiles land once. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-notnight")
class ShareLinkLeavesTest {
    @get:Rule
    val rule = createComposeRule()

    private val fixtures = ShareElsewhereFixtures { null }
    private val reading = fixtures.filling(emptySet(), linkReady = false)
    private var state by mutableStateOf(reading)

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme { ProvidePreviewWindow(widthDp = 412, heightDp = 915) { ShareElsewhereContent(state, ShareElsewhereActions()) } }
        }
        tops(3)
    }

    private fun tops(count: Int) = List(count) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Deezer").getUnclippedBoundsInRoot().top.value
    }

    @Test
    fun the_tiles_glide_up_and_land_once() {
        show()
        val from = tops(1).last()
        state = reading.copy(aggregate = AggregateState.Unavailable)
        val way = listOf(from) + tops(60)
        // The bar (76 or more), its own gap and the tiles' (8 each).
        val whole = from - way.last()
        assertTrue("$way", whole >= 91f)
        val steps = way.zipWithNext { a, b -> a - b }
        assertTrue("one way: $steps", steps.all { it >= -0.01f })
        assertTrue("no jump: $steps", steps.all { it < whole * 0.35f })
        assertTrue("it ends gently: $steps", steps.last { it > 0f } <= 2f)
        assertEquals("the bar is gone", 0, rule.onAllNodesWithText("One link for every app").fetchSemanticsNodes().size)
    }
}
