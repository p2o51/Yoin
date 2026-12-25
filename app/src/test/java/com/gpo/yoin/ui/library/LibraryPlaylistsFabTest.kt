package com.gpo.yoin.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Playlists' New playlist button is the round-cornered "+" that grows into its panel (Inbox v3): it draws no words, so its
 * icon names it to accessibility services, whether the list is at its top or scrolled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class LibraryPlaylistsFabTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_nameTheNewPlaylistButton() {
        setPlaylists()

        newPlaylistButton()
            .assertExists()
            // Named once.
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
    }

    @Test
    fun should_keepTheNewPlaylistButton_when_theListScrolls() {
        setPlaylists()
        rule.onNodeWithTag(ROOT).performTouchInput { swipeUp(startY = centerY, endY = top + 10f) }
        rule.waitForIdle()
        newPlaylistButton().assertExists()
    }

    private fun newPlaylistButton(): SemanticsNodeInteraction =
        rule.onNode(hasContentDescription(NEW_PLAYLIST) and hasClickAction())

    private fun setPlaylists() {
        val playlists = (0 until 60).map { i ->
            Playlist(MediaId.subsonic("pl$i"), "Playlist $i", "me", null, null, null)
        }
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize().testTag(ROOT)) {
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = LibraryTab.Playlists,
                            artists = emptyList(),
                            albums = emptyList(),
                            songs = emptyList(),
                            playlists = playlists,
                            favorites = null,
                            searchQuery = "",
                            searchResults = null,
                            isSearching = false,
                            canCreatePlaylists = true
                        ),
                        onTabSelected = {},
                        onSearchQueryChanged = {},
                        onClearSearch = {},
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private companion object {
        const val ROOT = "root"
        const val NEW_PLAYLIST = "New playlist"
    }
}
