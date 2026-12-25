package com.gpo.yoin.ui.blend

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The picker's list starts at its top for other rows, also when they come too fast for a spinner. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class BlendPickerListTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(BlendPickerUiState(selectedProfileId = "home"))

    @Test
    fun should_startAtTheTop_when_anotherQuerysSongsComeQuickly() {
        state = state.copy(selectedTab = BlendPickerTab.SONGS, query = "a", songs = songs("a"))
        show()
        scrollDown()
        // Typing, and adding a song, leave the rows where they are.
        change(state.copy(query = "b", addingKeys = setOf("one")))
        row("a 0").assertDoesNotExist()
        change(state.copy(isLoading = true))
        row("a 0").assertDoesNotExist()
        change(state.copy(isLoading = false, songs = songs("b")))
        row("b 0").assertIsDisplayed()
    }

    @Test
    fun should_startAtTheTop_when_anotherAccountsPlaylistsComeQuickly() {
        state = state.copy(playlists = playlists("a"))
        show()
        scrollDown()
        change(state.copy(selectedProfileId = "work", playlists = emptyList(), isLoading = true))
        row("a 0").assertDoesNotExist()
        change(state.copy(isLoading = false, playlists = playlists("b")))
        row("b 0").assertIsDisplayed()
    }

    private fun show() {
        rule.setContent {
            YoinTheme {
                BlendPickerSheetBody(
                    state = state,
                    accountCards = emptyList(),
                    onSelectAccount = {},
                    onSelectTab = {},
                    onQueryChange = {},
                    onRetry = {},
                    onAddPlaylist = {},
                    onAddTrack = {},
                    onClose = {},
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun scrollDown() {
        rule.onNode(hasScrollToIndexAction() and hasAnyDescendantRow()).performScrollToIndex(30)
        pass()
        row("a 0").assertDoesNotExist()
    }

    /** Five frames: well within the wait a spinner is kept back for. */
    private fun change(to: BlendPickerUiState) {
        state = to
        pass()
    }

    private fun pass() = repeat(5) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun row(title: String) = rule.onNode(hasText(title) and hasAnyAncestor(hasScrollToIndexAction()))

    private fun hasAnyDescendantRow() = hasAnyDescendant(hasText("a 0"))

    private fun songs(name: String) = List(40) { BlendPickerTrackItem(blendTrack("$name $it"), coverUrl = null) }

    private fun playlists(name: String) = List(40) {
        BlendPickerPlaylistItem(
            Playlist(
                id = MediaId(MediaId.PROVIDER_SUBSONIC, "$name $it"),
                name = "$name $it",
                owner = null,
                coverArt = null,
                songCount = null,
                durationSec = null,
            ),
            coverUrl = null,
        )
    }
}
