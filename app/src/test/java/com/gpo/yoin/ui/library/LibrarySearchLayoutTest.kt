package com.gpo.yoin.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The search surface's chips and rows use the width there is. Native graphics, so labels measure as on a device. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibrarySearchLayoutTest {

    @get:Rule
    val rule = createComposeRule()

    private var filter by mutableStateOf(LibrarySearchFilter.All)

    @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    @Test
    fun should_keepTheLastChipWhole_when_itIsTurnedOn() {
        setSearch(412, 915)
        val memories = rule.onNode(hasText("Memories") and hasClickAction())
        memories.performScrollTo()
        memories.performClick()
        rule.waitForIdle()

        assertEquals(LibrarySearchFilter.Memories, filter)
        assertEquals("shown whole", memories.fetchSemanticsNode().size.width.toFloat(), memories.shownWidth(), 1f)
    }

    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    @Test
    fun should_fillTheRow_when_theWindowSeatsMoreThanThree() {
        setSearch(800, 1280)
        // The third and the fourth song: side by side, not a row apart.
        val third = rule.onNodeWithText("Song 3").fetchSemanticsNode().positionInRoot
        val fourth = rule.onNodeWithText("Song 4").fetchSemanticsNode().positionInRoot
        assertEquals(third.y, fourth.y, 1f)
        assertTrue(fourth.x > third.x)
    }

    private fun SemanticsNodeInteraction.shownWidth(): Float = fetchSemanticsNode().boundsInRoot.width

    private fun setSearch(width: Int, height: Int) {
        val songs = (1..9).map { i ->
            Track(MediaId.spotify("s$i"), "Song $i", "Someone", null, null, null, null, 200, null, null, null, null)
        }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = LibraryTab.All,
                            artists = emptyList(),
                            albums = emptyList(),
                            songs = emptyList(),
                            playlists = emptyList(),
                            favorites = null,
                            searchQuery = "zzz",
                            searchResults = SearchResults(tracks = songs),
                            isSearching = false,
                            searchFocusRequestId = 1L,
                            searchHideKeyboardRequestId = 1L,
                            canSearchSpotifyCatalog = true,
                            searchScope = LibrarySearchScope.SpotifyGlobal,
                            searchFilter = filter,
                        ),
                        onTabSelected = {},
                        onSearchQueryChanged = {},
                        onClearSearch = {},
                        onSearchFilterSelected = { filter = it },
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(600L)
        rule.waitForIdle()
    }
}
