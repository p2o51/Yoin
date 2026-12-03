package com.gpo.yoin.ui.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp")
class LibraryOpenInSearchUiTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepPreFilledQueryAndHideKeyboard_when_mountedDirectlyWithSearchShortcut() {
        var clearedCount = 0
        var hideKeyboardCount = 0
        val fakeKeyboard = object : SoftwareKeyboardController {
            override fun show() {}
            override fun hide() {
                hideKeyboardCount += 1
            }
        }
        val state = LibraryUiState.Content(
            selectedTab = LibraryTab.All,
            artists = emptyList(),
            albums = emptyList(),
            songs = emptyList(),
            playlists = emptyList(),
            favorites = null,
            searchScope = LibrarySearchScope.AppleMusicGlobal,
            canSearchAppleMusicCatalog = true,
            searchQuery = "The Golden Age Beck",
            searchResults = SearchResults(tracks = listOf(beckTrack())),
            isSearching = false,
            searchFocusRequestId = 1L,
            searchHideKeyboardRequestId = 1L,
        )

        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 1280, heightDp = 800) {
                    CompositionLocalProvider(LocalSoftwareKeyboardController provides fakeKeyboard) {
                        LibraryContent(
                            uiState = state,
                            onTabSelected = {},
                            onSearchQueryChanged = {},
                            onClearSearch = { clearedCount += 1 },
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
        }

        rule.mainClock.advanceTimeBy(600L)
        rule.waitForIdle()

        assertEquals(0, clearedCount)
        assertTrue("expected keyboard hide inside expanded dialog", hideKeyboardCount >= 1)
        val queryNodes = rule.onAllNodes(hasSetTextAction() and hasText("The Golden Age Beck"))
        assertTrue(queryNodes.fetchSemanticsNodes().isNotEmpty())
        queryNodes.assertAll(isNotFocused())
        queryNodes.onFirst().assertIsDisplayed()
    }

    @Test
    fun should_showUnresolvedLinkNoticeAndBrowserOption_then_openNextResolvedLinkCleanly() {
        val openedUrls = mutableListOf<String>()
        var clearedCount = 0
        val queries = mutableListOf<String>()
        var state by mutableStateOf(
            LibraryUiState.Content(
                selectedTab = LibraryTab.All,
                artists = emptyList(),
                albums = emptyList(),
                songs = emptyList(),
                playlists = emptyList(),
                favorites = null,
                searchScope = LibrarySearchScope.AppleMusicGlobal,
                canSearchAppleMusicCatalog = true,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                searchFocusRequestId = 1L,
                searchUnresolvedUrl = "https://music.amazon.co.jp/albums/B0BQ8G6Q1Z",
            ),
        )

        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 1280, heightDp = 800) {
                    CompositionLocalProvider(
                        LocalUriHandler provides object : UriHandler {
                            override fun openUri(uri: String) {
                                openedUrls += uri
                            }
                        },
                    ) {
                        LibraryContent(
                            uiState = state,
                            onTabSelected = {},
                            onSearchQueryChanged = { queries += it },
                            onClearSearch = { clearedCount += 1 },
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
        }

        rule.mainClock.advanceTimeBy(400L)
        rule.waitForIdle()

        rule.onNodeWithText("Couldn't read details from this link").assertIsDisplayed()
        rule.onNodeWithText("Open in browser").assertIsDisplayed().performClick()
        assertEquals(listOf("https://music.amazon.co.jp/albums/B0BQ8G6Q1Z"), openedUrls)

        state = state.copy(
            searchQuery = "The Golden Age Beck",
            searchResults = SearchResults(tracks = listOf(beckTrack())),
            searchFocusRequestId = 2L,
            searchHideKeyboardRequestId = 1L,
            searchUnresolvedUrl = null,
        )
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()

        assertTrue(rule.onAllNodesWithText("Couldn't read details from this link").fetchSemanticsNodes().isEmpty())
        val queryNodes = rule.onAllNodes(hasSetTextAction() and hasText("The Golden Age Beck"))
        assertTrue(queryNodes.fetchSemanticsNodes().isNotEmpty())
        queryNodes.onFirst().assertIsDisplayed()
        assertEquals(0, clearedCount)

        rule.onAllNodesWithContentDescription("Close search").onFirst().performClick()
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()
        assertTrue(clearedCount >= 1)
    }

    private fun beckTrack() = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "beck-1"),
        title = "The Golden Age",
        artist = "Beck",
        artistId = null,
        album = "Sea Change",
        albumId = null,
        coverArt = null,
        durationSec = 275,
        trackNumber = 1,
        year = 2002,
        genre = null,
        userRating = null,
    )
}
