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
 * words, the album in the Inbox, the other account's results.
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
    fun should_sayAddedToInbox_when_thatRowOfAHeldAlbumsSheetIsTapped() {
        play { LibraryLongPressDemo(playing = true) }
        // The playlist's sheet has no Inbox row; the album's does, and its tap closes the sheet with the snackbar up.
        rule.mainClock.advanceTimeBy(2_900)
        rule.onNodeWithText("Open in Spotify").assertExists()
        rule.onAllNodesWithText("Add to Inbox").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.mainClock.advanceTimeBy(6_600)
        rule.onNodeWithText("Added to Inbox").assertExists()
        rule.onAllNodesWithText("Open in Spotify").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }

    @Test
    fun should_listTheOtherAccountsResults_when_itIsPickedOnTheSearchsAvatar() {
        play { SearchOtherAccountDemo(playing = true) }
        rule.onAllNodesWithText("City Light").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        var seen = false
        repeat(80) {
            if (seen) return@repeat
            rule.mainClock.advanceTimeBy(200)
            seen = rule.onAllNodesWithText("City Light").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue("the other account's results never came", seen)
    }

    @Test
    fun should_keepTheSongInTheBar_when_theContinueOnDemoTakesItAndClosesNowPlaying() {
        play { ContinueOnDemo(playing = true) }
        rule.onAllNodesWithText("Slow Light").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.mainClock.advanceTimeBy(5_500)
        // Taken: Now Playing is up on the song, the card is gone.
        rule.onNodeWithText("Lyrics").assertExists()
        rule.onAllNodesWithText("Continue here").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.mainClock.advanceTimeBy(3_300)
        rule.onAllNodesWithText("Lyrics").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        rule.onNodeWithText("Slow Light").assertExists()
    }
}
