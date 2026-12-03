package com.gpo.yoin.ui.tips

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The redrawn tips act their feature out on the real pages: each demo, left to play, ends on the answer
 * the app gives — the linked copy's review on the album page, the artist's page, the link turned into
 * words, the shelf down to one kind.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h900dp")
class TipPageScenesTest {

    @get:Rule
    val rule = createComposeRule()

    private fun play(demo: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { demo() } }
        rule.mainClock.advanceTimeByFrame()
    }

    @Test
    fun should_showTheLinkedCopysReview_when_theAlbumLinksDemoPicksTheOtherVersion() {
        play { AlbumLinksDemo(playing = true) }
        rule.onAllNodesWithText("Bought the vinyl", substring = true).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.mainClock.advanceTimeBy(7_800)
        rule.onNodeWithText("Bought the vinyl", substring = true).assertExists()
    }

    @Test
    fun should_openTheArtistsPage_when_theArtistNameIsTapped() {
        play { AlbumArtistLinkDemo(playing = true) }
        rule.onAllNodesWithText("Golden Hour").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.mainClock.advanceTimeBy(4_500)
        rule.onNodeWithText("Golden Hour").assertExists()
    }

    @Test
    fun should_turnThePastedLinkIntoTheSongAndArtist_when_searchIsPressed() {
        play { SearchByLinkDemo(playing = true) }
        rule.mainClock.advanceTimeBy(7_000)
        rule.onNodeWithText("Slow Light Mira Sol").assertExists()
        rule.onAllNodesWithText("Harbour Lights").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
    }

    @Test
    fun should_leaveOnlyAlbums_when_thatKindIsPicked() {
        play { LibraryKindFilterDemo(playing = true) }
        rule.mainClock.advanceTimeBy(800)
        // Low Tide is only ever a single or a compilation here: on the shelf at first, gone under Albums.
        rule.onAllNodesWithText("Low Tide").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        rule.mainClock.advanceTimeBy(6_000)
        rule.onAllNodesWithText("Low Tide").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }
}
