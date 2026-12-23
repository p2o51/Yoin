package com.gpo.yoin.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An album row's marks: the number and the equalizer fade over each other, the note marker unfolds. */
@RunWith(RobolectricTestRunner::class)
class AlbumTrackRowMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var playing by mutableStateOf(false)
    private var noted by mutableStateOf(false)

    private fun show() = rule.setContent {
        YoinTheme {
            AlbumTrackRow(
                index = 6,
                song = AlbumSong("s", "A song title long enough to run into the marker at the end of the row", "Artist", 7, 200, isStarred = false),
                hasNote = noted,
                isNowPlaying = playing,
                accent = Color.Red,
                onClick = {},
                onLongClick = {},
                onToggleStar = {},
            )
        }
    }

    private fun title() = rule.onNodeWithText("A song title", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun count(text: String) = rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun the_number_and_the_equalizer_cross_without_moving_the_title() {
        show()
        rule.waitForIdle()
        val left = title().left
        rule.mainClock.autoAdvance = false
        playing = true
        val both = List(30) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals(left, title().left)
            count("7")
        }
        assertEquals("the number is still there as the equalizer comes in", 1, both[2])
        assertEquals("and gone at the end", 0, both.last())
        rule.onAllNodesWithContentDescription("Now playing", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun a_note_landing_eases_the_title_over() {
        show()
        rule.waitForIdle()
        val from = title().right.value
        rule.mainClock.autoAdvance = false
        noted = true
        val rights = List(60) {
            rule.mainClock.advanceTimeByFrame()
            title().right.value
        }
        assertEquals("18dp for the marker and its gap", from - 18f, rights.last(), 1f)
        assertTrue("through the widths between: $rights", rights.any { it < from - 2f && it > from - 16f })
    }
}
