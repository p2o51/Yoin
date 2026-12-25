package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The keep sheet's list opens up as accounts are found, and is just there when they already were. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class TemporaryKeepMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private fun found(id: String) =
        TemporaryKeepDestination(profileId = id, name = "Account $id", title = "Song", provider = "subsonic", inLibrary = false)

    private var keep by mutableStateOf(TemporaryKeepUi(entryId = "e", destinations = emptyList(), searching = true))

    /** Where the content ends. */
    private fun end() = rule.onNodeWithText("End").getUnclippedBoundsInRoot().top.value

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Column {
                    TemporaryKeepContent(keep, onKeep = {})
                    Text("End")
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    @Test
    fun an_account_found_opens_its_row_step_by_step() {
        show()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        val before = end()
        keep = keep.copy(destinations = listOf(found("a")))
        val ends = List(60) {
            rule.mainClock.advanceTimeByFrame()
            end()
        }
        val grown = ends.last() - before
        assertTrue("taller: $before $ends", grown > 8f)
        assertTrue("no jump: $before $ends", (listOf(before) + ends).zipWithNext().all { (a, b) -> b - a < grown * 0.6f })
    }

    @Test
    fun accounts_there_from_the_start_do_not_open() {
        keep = keep.copy(destinations = listOf(found("a"), found("b")), searching = false)
        show()
        val ends = List(20) {
            end().also { rule.mainClock.advanceTimeByFrame() }
        }
        assertEquals(1, ends.distinct().size)
    }
}
