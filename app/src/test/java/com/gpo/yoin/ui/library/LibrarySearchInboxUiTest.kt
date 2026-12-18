package com.gpo.yoin.ui.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxFoundUi
import com.gpo.yoin.ui.inbox.InboxRowUi
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * YOI-97: one search. What Library's search finds in the Inbox is a section of its All page, beside everything else;
 * a tap hands the entry back to the Inbox (archived or not).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class LibrarySearchInboxUiTest {

    @get:Rule
    val rule = createComposeRule()

    private fun row(id: String, title: String, artist: String) = InboxRowUi(
        id = id,
        kind = InboxKind.Song,
        title = title,
        artist = artist,
        album = null,
        coverUrl = null,
        origin = InboxOrigin.Shared,
        originService = null,
        listedAt = 0L,
        accounts = emptyList(),
    )

    @Test
    fun should_showTheInboxSection_and_openTheEntryTapped() {
        val opened = mutableListOf<Pair<String, Boolean>>()
        val found = InboxFoundUi(
            query = "paper moon",
            rows = listOf(row("a", "Paper Moon", "Tommy heavenly6"), row("c", "Paper Moon Blues", "Nat King Cole")),
            archivedIds = setOf("c"),
        )
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = LibraryTab.All,
                            artists = emptyList(),
                            albums = emptyList(),
                            songs = emptyList(),
                            playlists = emptyList(),
                            favorites = null,
                            searchQuery = "paper moon",
                            searchResults = SearchResults(),
                            isSearching = false,
                            searchFocusRequestId = 1L,
                            searchHideKeyboardRequestId = 1L,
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
                        coverArtUrlBuilder = null,
                        inbox = LibraryInboxSlot(
                            chip = LibraryInboxChip(selected = false, full = false, onSelectedChange = {}, onFullClick = {}),
                            found = found,
                            onOpenFound = { r, archived -> opened += r.id to archived },
                        ) {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(600L)
        rule.waitForIdle()

        rule.onAllNodesWithText("Inbox").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Tommy heavenly6").assertIsDisplayed()
        // The archived one too: a tap opens it where it is (the Inbox's archive), the search closing behind.
        rule.onNodeWithText("Nat King Cole").assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertEquals(listOf("c" to true), opened)
    }
}
