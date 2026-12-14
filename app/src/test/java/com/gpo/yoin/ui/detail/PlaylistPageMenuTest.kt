package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
 * YOI-54: a playlist page has no ⋮ in its header; Cloud backup, Rename and Delete are in the Play split's ▾
 * menu, after Shuffle play, and open what the ⋮ opened.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp")
class PlaylistPageMenuTest {
    @get:Rule
    val rule = createComposeRule()

    private var backedUp = 0
    private val menuState = PlaylistPageMenuState()

    @Test
    fun should_haveNoHeaderOverflow_when_thePlaylistIsShown() {
        show(canWrite = true)

        rule.onNodeWithText("niwa core vol.7").assertExists()
        rule.onNodeWithContentDescription("More actions", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun should_offerThePageActionsInThePlayMenu_when_theAccountCanEditIt() {
        show(canWrite = true)

        openPlayMenu()
        // The rows sit in the menu after Shuffle play.
        listOf("Shuffle play", "Cloud backup", "Rename", "Delete").forEach { row -> rule.onNode(menuRow(row)).assertExists() }

        rule.onNode(menuRow("Cloud backup")).performClick()
        settle()
        assertEquals(1, backedUp)
    }

    @Test
    fun should_openTheRenameDialog_when_renameIsPicked() {
        show(canWrite = true)

        openPlayMenu()
        rule.onNode(menuRow("Rename")).performClick()
        // The dialog's field blinks its caret, so the page never idles once it is up: read the page's state.
        assertTrue(menuState.renaming)
    }

    @Test
    fun should_askFirst_when_deleteIsPicked() {
        show(canWrite = true)

        openPlayMenu()
        rule.onNode(menuRow("Delete")).performClick()
        settle()
        rule.onNodeWithText("Delete playlist?").assertExists()
    }

    @Test
    fun should_leaveOutRenameAndDelete_when_theAccountCannotEditIt() {
        show(canWrite = false)

        openPlayMenu()
        rule.onNode(menuRow("Cloud backup")).assertExists()
        rule.onNode(menuRow("Rename")).assertDoesNotExist()
        rule.onNode(menuRow("Delete")).assertDoesNotExist()
    }

    private fun show(canWrite: Boolean) {
        // The page reveals itself on its entrance beat (DetailEnterIntro): the bar takes taps from then on.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                PlaylistDetailScreen(
                    uiState = PlaylistPageFixtures.content(canWrite = canWrite),
                    onBackClick = {},
                    onPlayAllClick = {},
                    onSongClick = {},
                    onRetry = {},
                    onBackUp = { backedUp++ },
                    menuState = menuState,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        settle()
    }

    private fun openPlayMenu() {
        rule.onNodeWithContentDescription(PLAY_MENU, useUnmergedTree = true).performClick()
        settle()
    }

    private fun settle() {
        repeat(6) { rule.mainClock.advanceTimeBy(500L) }
        rule.waitForIdle()
    }

    // A menu row: Robolectric lays the popup out off its screen, so rows are found, not checked for display.
    private fun menuRow(text: String) = hasText(text) and hasClickAction()

    private companion object {
        // R.string.cmp_play_cd_more: the split's ▾.
        const val PLAY_MENU = "More play options"
    }
}

/** A playlist page's content for tests and renders (YOI-54's screenshot). */
internal object PlaylistPageFixtures {
    private val titles = listOf(
        "Rising" to "safmusic",
        "slide and escape" to "safmusic",
        "no context" to "safmusic",
        "Ain't for you" to "ksr:3",
        "VORTEX" to "ksr:3, otuyyuto, lymph",
        "Ryogoku" to "ksr:3, HUGO",
        "偏執病" to "LynxXxCERO:A",
        "golden slumbers" to "niwathegarden",
    )

    fun content(canWrite: Boolean) = PlaylistDetailUiState.Content(
        playlistId = "subsonic:pl",
        playlistName = "niwa core vol.7",
        owner = "niwathegarden",
        comment = "niwathegarden officials playlist",
        isPublic = true,
        songCount = titles.size,
        totalDuration = 1_500,
        coverArtUrl = null,
        songs = titles.mapIndexed { index, (title, artist) ->
            PlaylistSong(
                id = "subsonic:s$index",
                title = title,
                artist = artist,
                album = "Album",
                duration = 180,
                coverArtUrl = null,
                rowKey = "row-$index",
            )
        },
        canWrite = canWrite,
    )
}
