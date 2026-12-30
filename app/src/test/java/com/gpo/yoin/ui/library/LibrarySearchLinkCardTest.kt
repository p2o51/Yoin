package com.gpo.yoin.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.inbox.InboxAddResult
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInCoordinator
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.theme.YoinTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The Open in Yoin card over Library's search surface: what closing it leaves, and where it stands with a keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp-mdpi")
class LibrarySearchLinkCardTest {

    @get:Rule
    val rule = createComposeRule()

    private val link = "https://open.spotify.com/playlist/0Synthetic000000000000"
    private val added = MutableStateFlow<OpenInInbox.Added?>(null)
    private val openIn = OpenInCoordinator(
        scope = CoroutineScope(Job() + Dispatchers.Unconfined),
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink) = link

            override suspend fun metadata(link: YoinMusicLink) = MusicLinkMetadata(link.kind, "Late Trains", "Mira Sol")
        },
        profiles = { listOf(Profile("nav", MediaId.PROVIDER_SUBSONIC, "Navidrome", "{}", createdAt = 0)) },
        activeProfileId = { "nav" },
    )
    private val container = mockk<AppContainer>(relaxed = true).also {
        every { it.openInCoordinator } returns openIn
        every { it.openInInbox.added } returns added
        every { it.profileManager.activeSource } returns MutableStateFlow(null)
    }
    private var query by mutableStateOf(link)
    private var closed = 0

    @Test
    fun should_emptyTheField_when_theCardIsClosed() {
        show()
        rule.onNodeWithContentDescription("Dismiss").performClick()
        rule.waitForIdle()
        assertEquals(1, closed)
        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_emptyTheField_when_theInboxReceiptHasHadItsTime() {
        show()
        rule.mainClock.advanceTimeBy(60_000)
        assertEquals("the card waits for its answer", 0, closed)
        added.value =
            OpenInInbox.Added(openIn.prompt.value!!.serial, "Late Trains", "Mira Sol", InboxAddResult("e1", true, null, emptyList()))
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(60_000)
        rule.waitForIdle()
        assertEquals(1, closed)
        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_leaveTheNewWordsAlone_when_theyTakeTheCardAway() {
        show()
        query = "late trains"
        rule.waitForIdle()
        assertNull(openIn.prompt.value)
        assertEquals(0, closed)
    }

    @Test
    fun should_standOnTheKeyboard_when_itIsCalledBack() {
        show()
        val title = rule.onNodeWithText("Late Trains")
        val without = title.getUnclippedBoundsInRoot()
        rule.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                ShadowDialog.getLatestDialog().window!!.decorView,
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, KEYBOARD))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build(),
            )
        }
        rule.waitForIdle()
        title.assertIsDisplayed()
        val lift = (without.top - title.getUnclippedBoundsInRoot().top).value
        assertEquals("up by the keyboard's height", KEYBOARD.toFloat(), lift, 1f)
        assertNotNull(openIn.prompt.value)
        assertTrue(query == link)
    }

    private fun show() {
        runBlocking { assertTrue(openIn.offerPasted(YoinMusicLinkParser.parse(link)!!, link, profileId = null)) }
        rule.setContent {
            YoinTheme {
                LibraryContent(
                    uiState = LibraryUiState.Content(
                        selectedTab = LibraryTab.All,
                        artists = emptyList(),
                        albums = emptyList(),
                        songs = emptyList(),
                        playlists = emptyList(),
                        favorites = null,
                        searchQuery = query,
                        searchResults = null,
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
                    searchLinkCard = librarySearchLinkCard(container, query, onAccept = {}, onClose = { closed++ }),
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Late Trains").assertIsDisplayed()
    }

    private companion object {
        /** px, and dp at mdpi. */
        const val KEYBOARD = 300
    }
}
