package com.gpo.yoin.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The head line's order and "Random mix" trade places in one spot. */
@RunWith(RobolectricTestRunner::class)
class LibraryCollectionHeadMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var random by mutableStateOf(true)
    private var shuffles = 0

    @Test
    fun the_label_coming_in_stands_where_it_will_stay() {
        rule.setContent {
            YoinTheme {
                LibraryCollectionHead(
                    sort = LibrarySort.Recents.takeUnless { random },
                    options = LibrarySort.entries,
                    onSortSelected = {},
                    layout = LibraryLayout.Grid,
                    onLayoutChange = {},
                    onReshuffle = { shuffles++ },
                )
            }
        }
        rule.waitForIdle()
        val start = left("Random mix")
        rule.mainClock.autoAdvance = false
        random = false
        rule.waitForIdle() // the clock stands still: this only hands the change over
        rule.mainClock.advanceTimeByFrame()
        val lefts = List(40) {
            rule.mainClock.advanceTimeByFrame()
            if (it == 3) rule.onNodeWithText("Random mix").performClick()
            left("Recents")
        }
        assertEquals("never pushed aside: $lefts", setOf(start), lefts.toSet())
        assertEquals("the one fading out takes no tap", 0, shuffles)
    }

    /** The first: that tap reaches the order under it, whose menu lists the same names. */
    private fun left(label: String) = rule.onAllNodesWithText(label).onFirst().getUnclippedBoundsInRoot().left
}
