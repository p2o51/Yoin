package com.gpo.yoin.ui.library

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.search.MemorySearchSource
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.shared.search.MatchStrength
import com.gpo.yoin.shared.search.MatchTier
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.shared.search.NoteSearchHit
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.shared.search.SearchScore
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxFoundUi
import com.gpo.yoin.ui.inbox.InboxRowUi
import com.gpo.yoin.ui.theme.YoinTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.net.UnknownHostException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What Library search shows while the service is still answering, after it failed, and between one query and the
 * next: the real coordinator under the real page, with the service's answers held until the test lets them go.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class LibrarySearchStatesUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val uiState = MutableStateFlow<LibraryUiState>(
        LibraryUiState.Content(
            selectedTab = LibraryTab.All,
            artists = emptyList(),
            albums = emptyList(),
            songs = emptyList(),
            playlists = emptyList(),
            favorites = null,
            searchQuery = "",
            searchResults = null,
            isSearching = false,
            searchFocusRequestId = 1L,
            searchHideKeyboardRequestId = 1L,
        ),
    )
    private val answers = HashMap<String, CompletableDeferred<SearchResults>>()
    private val notes = HashMap<String, List<NoteSearchHit>>()
    private val inboxFound = MutableStateFlow<InboxFoundUi?>(null)
    private lateinit var coordinator: LibrarySearchCoordinator

    @Before
    fun setUp() {
        val repository = mockk<YoinRepository>(relaxed = true)
        every { repository.currentProfileId() } returns "p1"
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
        every { repository.currentCapabilities() } returns setOf(Capability.SEARCH)
        every { repository.activeProviderId } returns flowOf(MediaId.PROVIDER_SUBSONIC)
        every { repository.capabilities } returns flowOf(setOf(Capability.SEARCH))
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        coEvery { repository.searchCurrentLibrary(any()) } coAnswers { answer(firstArg()).await() }
        val memorySearch = mockk<MemorySearchSource>()
        coEvery { memorySearch.search(any(), any()) } coAnswers {
            MemorySearchMatches(notes = notes[firstArg<String>()].orEmpty())
        }
        coEvery { memorySearch.attachments(any(), any()) } returns emptyMap()
        coordinator = LibrarySearchCoordinator(
            scope = scope,
            repository = repository,
            uiState = uiState,
            messages = MutableSharedFlow(extraBufferCapacity = 8),
            copyResolver = LibraryCopyResolver(),
            memorySearch = memorySearch,
            musicLinkLookup = null,
            currentDataGeneration = { 1L },
            isDataLoadCurrent = { _, _ -> true },
            cachedArtists = { emptyList() },
            cachedFavorites = { null },
            cachedPlaylists = { null },
            visiblePlaylists = { it },
        )
        coordinator.start()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val state by uiState.collectAsState()
            val found by inboxFound.collectAsState()
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    LibraryContent(
                        uiState = state,
                        onTabSelected = {},
                        onSearchQueryChanged = coordinator::search,
                        onSearchSubmitted = coordinator::submitSearch,
                        onClearSearch = coordinator::clearSearch,
                        onRetrySearch = coordinator::retrySearch,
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
                        ) {},
                    )
                }
            }
        }
        settle()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    // ── Still searching ────────────────────────────────────────────────

    @Test
    fun should_showTheNoteFound_and_noEmptyText_when_theServiceIsStillSearching() {
        notes["harbour"] = listOf(note("Harbour at dusk"))

        typeAndPause("harbour")

        assertShown("Harbour at dusk")
        assertNotShown(NO_RESULTS)

        select(LibrarySearchFilter.Memories)
        assertShown("Harbour at dusk")
        assertNotShown(NO_MEMORIES)

        // A type only the service can answer hasn't answered yet.
        select(LibrarySearchFilter.Songs)
        assertNotShown(NO_RESULTS)
    }

    @Test
    fun should_showTheBestMatch_when_itLandsAboveTheNoteShownFirst() {
        notes["harbour"] = listOf(note("Harbour at dusk"))
        typeAndPause("harbour")
        assertShown("Harbour at dusk")

        // More than a page of rows, so the list could be left scrolled past the card.
        val songs = listOf(track("t0", "Harbour")) + (1..20).map { track("t$it", "Harbour Lights $it") }
        val albums = (1..9).map { Album(MediaId.subsonic("a$it"), "Harbour $it", "Artist", null, null, null, null, null, null) }
        answer("harbour").complete(SearchResults(tracks = songs, albums = albums))
        settle()

        // The card, whole: not left above the list's top edge.
        val card = rule.onAllNodesWithText("Harbour").fetchSemanticsNodes().first()
        assertEquals(card.size.height.toFloat(), card.boundsInRoot.height, 0.5f)
    }

    @Test
    fun should_sayNothingWasFound_onlyOnceTheServiceAnswered() {
        typeAndPause("zzz")
        assertNotShown(NO_RESULTS)

        answer("zzz").complete(SearchResults())
        settle()

        assertShown(NO_RESULTS)

        // The next word is another question: the old "nothing" isn't its answer.
        typeAndPause("zz")
        assertNotShown(NO_RESULTS)
    }

    @Test
    fun should_sayNoMemoryMatches_onceTheDeviceAnswered_notWaitingForTheService() {
        select(LibrarySearchFilter.Memories)
        coordinator.search("zzz")
        settle()
        assertNotShown(NO_MEMORIES)

        // Past the typing pause: the device has answered, the service hasn't.
        settle(PAUSE_MS)
        assertShown(NO_MEMORIES)

        // Typed on, or cleared and retyped: not the new words' answer until they are read.
        coordinator.search("zz")
        settle()
        assertNotShown(NO_MEMORIES)
        settle(PAUSE_MS)
        assertShown(NO_MEMORIES)
        coordinator.search("")
        coordinator.search("zz")
        settle()
        assertNotShown(NO_MEMORIES)
        settle(PAUSE_MS)
        assertShown(NO_MEMORIES)
    }

    // ── The service failed ─────────────────────────────────────────────

    @Test
    fun should_keepTheNotes_withTheFailureAndRetry_when_theServiceFails() {
        notes["harbour"] = listOf(note("Harbour at dusk"))
        typeAndPause("harbour")

        answer("harbour").completeExceptionally(IllegalStateException("Server timeout"))
        settle()

        assertShown("Harbour at dusk")
        assertShown(FAILED)
        assertShown(RETRY)
        select(LibrarySearchFilter.Memories)
        assertShown("Harbour at dusk")
        assertShown(RETRY)

        // Retry finds the song; the failure line goes.
        select(LibrarySearchFilter.All)
        answers.remove("harbour")
        rule.onAllNodesWithText(RETRY).onFirst().performClick()
        settle(PAUSE_MS)
        assertShown("Harbour at dusk")
        answer("harbour").complete(SearchResults(tracks = listOf(track("t1", "Harbour Lights"))))
        settle()
        assertShown("Harbour Lights")
        assertNotShown(RETRY)
    }

    @Test
    fun should_keepTheNotesOnShow_whileTypingOn_when_everySearchFails() {
        notes["harb"] = listOf(note("Harbour at dusk"))
        notes["harbour"] = listOf(note("Harbour at dusk"))
        typeAndPause("harb")
        answer("harb").completeExceptionally(IllegalStateException("Server timeout"))
        settle()

        // Typed on, the notes of the longer word not read yet; then read, the service still asked.
        coordinator.search("harbour")
        settle()
        assertShown("Harbour at dusk")
        assertNotShown(RETRY)
        settle(PAUSE_MS)
        assertShown("Harbour at dusk")

        // Cleared: an empty page, saying nothing.
        coordinator.search("")
        settle()
        assertNotShown("Harbour at dusk")
        assertNotShown(NO_RESULTS)
    }

    @Test
    fun should_keepTheInboxHits_withTheFailureAndRetry_when_theServiceFails() {
        inboxFound.value = InboxFoundUi(query = "harbour", rows = listOf(inboxRow("Harbour Bells")))
        typeAndPause("harbour")

        answer("harbour").completeExceptionally(IllegalStateException("Server timeout"))
        settle()

        assertShown("Harbour Bells")
        assertShown(RETRY)
    }

    @Test
    fun should_answerTheMemoriesChipFromTheDevice_when_theServiceFails() {
        typeAndPause("harbour")
        answer("harbour").completeExceptionally(IllegalStateException("Server timeout"))
        settle()
        assertShown(FAILED)
        assertNotShown(NO_RESULTS)

        select(LibrarySearchFilter.Memories)

        assertShown(NO_MEMORIES)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h915dp")
    fun should_sayTheFailureInTheAppsLanguage_when_theServerIsUnreachable() {
        notes["harbour"] = listOf(note("Harbour at dusk"))
        typeAndPause("harbour")
        answer("harbour").completeExceptionally(UnknownHostException("music.example"))
        settle()
        assertShown("Harbour at dusk")
        assertShown("无法连接服务器。请检查网络连接。")

        // Nothing on the device either: the full page.
        typeAndPause("zzz")
        answer("zzz").completeExceptionally(UnknownHostException("music.example"))
        settle()
        assertNotShown("Harbour at dusk")
        assertShown("无法连接服务器。请检查网络连接。")
    }

    // ── From one query to the next ─────────────────────────────────────

    @Test
    fun should_keepTheOldRowsAndTheClearButton_untilTheNewAnswer() {
        notes["some"] = listOf(note("Some old thought"))
        typeAndPause("some")
        answer("some").complete(SearchResults(tracks = listOf(track("t1", "Some Song"))))
        settle()
        assertShown("Some Song")

        typeAndPause("someone")
        assertShown("Some Song")
        assertShown("Some old thought")
        assertClearShown()

        answer("someone").complete(SearchResults(tracks = listOf(track("t2", "Someone Else"))))
        settle()
        assertShown("Someone Else")
        assertNotShown("Some Song")
        assertNotShown("Some old thought")
        assertClearShown()
    }

    @Test
    fun should_dropTheOldRows_when_theNewQueryFindsNothing_orFails() {
        typeAndPause("some")
        answer("some").complete(SearchResults(tracks = listOf(track("t1", "Some Song"))))
        settle()

        typeAndPause("somex")
        assertShown("Some Song")
        answer("somex").complete(SearchResults())
        settle()
        assertNotShown("Some Song")
        assertShown(NO_RESULTS)

        typeAndPause("some")
        settle()
        assertShown("Some Song")
        typeAndPause("somey")
        answer("somey").completeExceptionally(IllegalStateException("Server timeout"))
        settle()
        assertNotShown("Some Song")
        assertShown(FAILED)
    }

    private fun answer(query: String) = answers.getOrPut(query) { CompletableDeferred() }

    /** Types [query] and waits past the typing pause: the notes have answered, the service is asked. */
    private fun typeAndPause(query: String) {
        coordinator.search(query)
        settle(PAUSE_MS)
    }

    private fun select(filter: LibrarySearchFilter) {
        coordinator.selectSearchFilter(filter)
        settle()
    }

    private fun settle(ms: Long = 0L) {
        repeat(2) {
            dispatcher.scheduler.advanceTimeBy(ms)
            dispatcher.scheduler.runCurrent()
            rule.mainClock.advanceTimeBy(1_000L)
            rule.waitForIdle()
        }
    }

    private fun shown(text: String) =
        rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun assertShown(text: String) = assertTrue("\"$text\" should be shown", shown(text) > 0)

    private fun assertNotShown(text: String) = assertEquals("\"$text\" shown", 0, shown(text))

    private fun assertClearShown() = assertTrue(
        "the clear button should be there while there is text",
        rule.onAllNodesWithContentDescription("Clear search").fetchSemanticsNodes().isNotEmpty(),
    )

    private fun note(text: String) = NoteSearchHit(
        entryId = text,
        profileId = "p1",
        provider = MediaId.PROVIDER_SUBSONIC,
        songId = "noted",
        trackTitle = "Quay",
        album = null,
        positionMs = 1_000L,
        fragment = SearchFragment(text, IntRange.EMPTY),
        score = SearchScore(MatchTier.Body, MatchStrength.Contains),
        at = 0L,
        isOtherAccount = false,
    )

    private fun track(id: String, title: String) = Track(
        id = MediaId.subsonic(id),
        title = title,
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = 200,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
    )

    private fun inboxRow(title: String) = InboxRowUi(
        id = title,
        kind = InboxKind.Song,
        title = title,
        artist = "Bell Ringers",
        album = null,
        coverUrl = null,
        origin = InboxOrigin.Shared,
        originService = null,
        listedAt = 0L,
        accounts = emptyList(),
    )

    private companion object {
        const val PAUSE_MS = LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS + 1
        const val NO_RESULTS = "No results found"
        const val NO_MEMORIES = "Nothing you've written matches."
        const val FAILED = "Search failed."
        const val RETRY = "Retry"
    }
}
