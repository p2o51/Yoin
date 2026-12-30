package com.gpo.yoin.ui.library

import app.cash.turbine.test
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.search.MemorySearchSource
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.search.MemoryAttachment
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibrarySearchCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_debounceTypingAndRunLatestQuery_when_userTypesRapidly() = runTest {
        val repository = mockRepository()
        val expected = SearchResults(tracks = listOf(track("t1", "Radiohead")))
        coEvery { repository.searchCurrentLibrary("radiohead") } returns expected

        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()

        coordinator.search("rad")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS - 50)
        coordinator.search("radiohead")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        coVerify(exactly = 0) { repository.searchCurrentLibrary(any()) }

        advanceTimeBy(1)
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals(expected, state.searchResults)
        assertFalse(state.isSearching)
        coVerify(exactly = 0) { repository.searchCurrentLibrary("rad") }
        coVerify(exactly = 1) { repository.searchCurrentLibrary("radiohead") }
    }

    @Test
    fun should_cancelStaleInFlightSearch_when_newerQueryArrives() = runTest {
        val repository = mockRepository()
        val firstGate = CompletableDeferred<SearchResults>()
        val secondResults = SearchResults(tracks = listOf(track("t2", "Second")))
        coEvery { repository.searchCurrentLibrary("first") } coAnswers { firstGate.await() }
        coEvery { repository.searchCurrentLibrary("second") } returns secondResults

        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()

        coordinator.search("first")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS)
        runCurrent()
        assertTrue((uiState.value as LibraryUiState.Content).isSearching)

        // Newer query supersedes the in-flight "first" search.
        coordinator.search("second")
        advanceUntilIdle()
        firstGate.complete(SearchResults(tracks = listOf(track("t1", "First"))))
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals("second", state.searchQuery)
        assertEquals(secondResults, state.searchResults)
        assertFalse(state.isSearching)
    }

    @Test
    fun should_emitSearchErrorAndRecoverOnRetry_when_searchFails() = runTest {
        val repository = mockRepository()
        val recovered = SearchResults(tracks = listOf(track("t-ok", "Recovered")))
        var calls = 0
        coEvery { repository.searchCurrentLibrary("miles") } coAnswers {
            if (calls++ == 0) throw IllegalStateException("Server timeout") else recovered
        }

        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val coordinator = coordinator(repository = repository, uiState = uiState, messages = messages)
        coordinator.start()
        advanceUntilIdle()

        messages.test {
            coordinator.search("miles")
            advanceUntilIdle()

            assertEquals("Server timeout", awaitItem())
            val failed = uiState.value as LibraryUiState.Content
            assertNull(failed.searchResults)
            assertFalse(failed.isSearching)
            assertNotNull(failed.searchError)

            coordinator.retrySearch()
            advanceUntilIdle()

            val succeeded = uiState.value as LibraryUiState.Content
            assertEquals(recovered, succeeded.searchResults)
            assertNull(succeeded.searchError)
            assertFalse(succeeded.isSearching)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_navigateDirectlyAndClearSearch_when_sameProviderMusicLinkPasted() = runTest {
        val repository = mockRepository(
            providerId = MediaId.PROVIDER_SPOTIFY,
            capabilities = setOf(Capability.SEARCH, Capability.CATALOG_SEARCH),
        )
        val albumId = MediaId.spotify("4yP0hdKOZPNshxUOjY0cZj")
        val trackId = MediaId.spotify("0VjIjW4GlUZAMYd2vXMi3b")
        coEvery { repository.getTrack(trackId) } returns track("0VjIjW4GlUZAMYd2vXMi3b", "Blinding Lights")
            .copy(id = trackId, albumId = albumId)

        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()

        coordinator.searchNavigations.test {
            coordinator.submitSearch("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj")
            assertEquals(LibrarySearchNavigation.OpenAlbum(albumId), awaitItem())
            assertEquals("", (uiState.value as LibraryUiState.Content).searchQuery)

            coordinator.submitSearch("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b")
            assertEquals(LibrarySearchNavigation.OpenAlbum(albumId, focusTrackId = trackId), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_rewriteCrossServiceMusicLinkAndSearchImmediately_when_metadataResolves() = runTest {
        val repository = mockRepository(
            providerId = MediaId.PROVIDER_SUBSONIC,
            capabilities = setOf(Capability.SEARCH),
        )
        val results = SearchResults(tracks = listOf(track("t1", "After Hours")))
        coEvery { repository.searchCurrentLibrary("After Hours The Weeknd") } returns results
        val lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink): YoinMusicLink = link
            override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata = MusicLinkMetadata(
                kind = link.kind,
                title = "After Hours",
                artist = "The Weeknd",
            )
        }

        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState, musicLinkLookup = lookup)
        coordinator.start()
        advanceUntilIdle()

        coordinator.submitSearch("https://music.apple.com/us/album/after-hours/1499378108")
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals("After Hours The Weeknd", state.searchQuery)
        assertEquals("After Hours The Weeknd", state.searchLinkRewrite?.toQuery)
        assertEquals(results, state.searchResults)
        assertFalse(state.isSearching)
    }

    @Test
    fun should_offerTheLinkAndSearchNothing_when_itIsAnotherServicesPlaylist() = runTest {
        val url = "https://open.spotify.com/playlist/0Synthetic000000000000"
        val offers = LinkOffers()
        val repository = mockRepository(providerId = MediaId.PROVIDER_SUBSONIC)
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState, offerLink = offers)
        coordinator.start()

        coordinator.search(url)
        advanceUntilIdle()

        assertEquals(listOf(url), offers.queries)
        val state = uiState.value as LibraryUiState.Content
        assertEquals("the link stays in the field", url, state.searchQuery)
        assertFalse(state.isSearching)
        assertNull(state.searchResults)
        assertNull(state.searchLinkRewrite)
        assertTrue("the keyboard goes", state.searchHideKeyboardRequestId > 0L)
        coVerify(exactly = 0) { repository.searchCurrentLibrary(any()) }
    }

    @Test
    fun should_searchTheWordsWithoutAsking_when_itIsAnotherServicesAlbum() = runTest {
        val offers = LinkOffers()
        val repository = mockRepository()
        val found = SearchResults(tracks = listOf(track("t1", "After Hours")))
        coEvery { repository.searchCurrentLibrary("after hours") } returns found
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState, offerLink = offers)
        coordinator.start()

        coordinator.submitSearch(APPLE_ALBUM)
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals("after hours", state.searchQuery)
        assertEquals(found, state.searchResults)
        assertTrue(offers.queries.isEmpty())
    }

    @Test
    fun should_offerTheLinkOnce_when_itsWordsFindNothing() = runTest {
        val offers = LinkOffers()
        val repository = mockRepository()
        coEvery { repository.searchCurrentLibrary(any()) } returns SearchResults()
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState, offerLink = offers)
        coordinator.start()

        coordinator.submitSearch(APPLE_ALBUM)
        advanceUntilIdle()

        assertEquals("over the words, not the address", listOf("after hours"), offers.queries)
        val state = uiState.value as LibraryUiState.Content
        assertEquals("after hours", state.searchQuery)
        assertEquals("nothing found is still said", SearchResults(), state.searchResults)
        assertFalse(state.isSearching)

        coordinator.retrySearch()
        advanceUntilIdle()
        assertEquals(1, offers.queries.size)
    }

    @Test
    fun should_notOfferTheLink_when_searchingItsWordsFails() = runTest {
        val offers = LinkOffers()
        val repository = mockRepository()
        coEvery { repository.searchCurrentLibrary(any()) } throws IllegalStateException("Server timeout")
        val coordinator = coordinator(repository = repository, offerLink = offers)
        coordinator.start()

        coordinator.submitSearch(APPLE_ALBUM)
        advanceUntilIdle()

        assertTrue(offers.queries.isEmpty())
    }

    @Test
    fun should_offerASharedTextsLink_when_noWordsCanBeReadForIt() = runTest {
        val text = "Late Trains https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV"
        val offers = LinkOffers()
        val coordinator = coordinator(repository = mockRepository(), offerLink = offers)
        coordinator.start()

        coordinator.submitSearch(text)
        advanceUntilIdle()

        assertEquals(listOf(text), offers.queries)
    }

    @Test
    fun should_openWithoutAsking_when_theLinkIsTheServicesInUse() = runTest {
        val offers = LinkOffers()
        val repository = mockRepository(
            providerId = MediaId.PROVIDER_SPOTIFY,
            capabilities = setOf(Capability.SEARCH, Capability.CATALOG_SEARCH),
        )
        val coordinator = coordinator(repository = repository, offerLink = offers)
        coordinator.start()

        coordinator.searchNavigations.test {
            coordinator.submitSearch("https://open.spotify.com/playlist/0Synthetic000000000000")
            assertEquals(LibrarySearchNavigation.OpenPlaylist(MediaId.spotify("0Synthetic000000000000")), awaitItem())
        }
        assertTrue(offers.queries.isEmpty())
    }

    @Test
    fun should_offerTheLink_when_itsOwnServiceCantOpenIt() = runTest {
        val url = "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"
        val offers = LinkOffers()
        val repository = mockRepository(providerId = MediaId.PROVIDER_SPOTIFY)
        coEvery { repository.getTrack(any()) } returns null
        val coordinator = coordinator(repository = repository, offerLink = offers)
        coordinator.start()

        coordinator.submitSearch(url)
        advanceUntilIdle()

        assertEquals(listOf(url), offers.queries)
    }

    @Test
    fun should_searchForIt_when_whatIsTypedIsNoMusicLink() = runTest {
        val offers = LinkOffers()
        val repository = mockRepository()
        coEvery { repository.searchCurrentLibrary(any()) } returns SearchResults()
        val coordinator = coordinator(repository = repository, offerLink = offers)
        coordinator.start()

        for (query in listOf("after hours", "https://example.invalid/playlist/1")) {
            coordinator.submitSearch(query)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.searchCurrentLibrary(query) }
        }
        assertTrue(offers.queries.isEmpty())
    }

    @Test
    fun should_searchTheLinksWords_when_itIsNotOffered() = runTest {
        val offers = LinkOffers(taken = false)
        val repository = mockRepository()
        coEvery { repository.searchCurrentLibrary(any()) } returns SearchResults()
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState, offerLink = offers)
        coordinator.start()

        coordinator.submitSearch("https://music.apple.com/us/playlist/late-trains/pl.0synthetic0000000000000000000000")
        advanceUntilIdle()

        assertEquals("late trains", (uiState.value as LibraryUiState.Content).searchQuery)
        coVerify(exactly = 1) { repository.searchCurrentLibrary("late trains") }
    }

    @Test
    fun should_surfaceMemoriesBeforeRemoteResultsAndAttachAlbumMemories_when_memorySourceProvided() = runTest {
        val repository = mockRepository()
        val albumId = MediaId.subsonic("al1")
        val album = Album(albumId, "Kind of Blue", "Miles Davis", null, null, null, null, null, null)
        val remoteGate = CompletableDeferred<SearchResults>()
        coEvery { repository.searchCurrentLibrary("blue") } coAnswers { remoteGate.await() }

        val memoryMatches = MemorySearchMatches(
            memories = emptyList(),
            notes = emptyList(),
        )
        val attachment = MemoryAttachment(
            albumKey = albumId.toString(),
            title = "Late night favorite",
            albumScore = 5f,
            lastAt = 1000L,
        )
        val memorySource = mockk<MemorySearchSource>()
        coEvery { memorySource.search("blue", "p1") } returns memoryMatches
        coEvery { memorySource.attachments(listOf(album), "p1") } returns mapOf(albumId to attachment)

        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState, memorySearch = memorySource)
        coordinator.start()
        advanceUntilIdle()

        coordinator.search("blue")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS)
        runCurrent()

        coVerify(exactly = 1) { memorySource.search("blue", "p1") }
        assertTrue((uiState.value as LibraryUiState.Content).isSearching)

        remoteGate.complete(SearchResults(albums = listOf(album)))
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertFalse(state.isSearching)
        assertEquals(mapOf(albumId to attachment), state.searchMemoryAttachments)
    }

    @Test
    fun should_paginateSearchFilterAndRecoverFromError_when_loadMoreSearchResultsCalled() = runTest {
        val repository = mockRepository()
        val firstTrack = track("t1", "Page 1")
        val secondTrack = track("t2", "Page 2")
        val initial = SearchResults(tracks = listOf(firstTrack), more = setOf(SearchResultType.Tracks))
        val page2 = SearchResults(tracks = listOf(secondTrack), more = emptySet())
        var pageCalls = 0
        coEvery { repository.searchMore("jazz", SearchResultType.Tracks, offset = 1) } coAnswers {
            if (pageCalls++ == 0) throw IllegalStateException("Temporary failure") else page2
        }

        val uiState = MutableStateFlow<LibraryUiState>(
            contentState().copy(
                searchQuery = "jazz",
                searchResults = initial,
                searchResultsQuery = "jazz",
                searchFilter = LibrarySearchFilter.Songs,
            ),
        )
        val coordinator = coordinator(repository = repository, uiState = uiState)

        // First attempt transitions to Failed while keeping existing rows.
        coordinator.loadMoreSearchResults()
        advanceUntilIdle()
        val failed = uiState.value as LibraryUiState.Content
        assertEquals(LibrarySongsMore.Failed, failed.searchPaging[SearchResultType.Tracks])
        assertEquals(listOf(firstTrack), failed.searchResults?.tracks)

        // Retry appends page 2 and clears paging entry.
        coordinator.loadMoreSearchResults()
        advanceUntilIdle()
        val loaded = uiState.value as LibraryUiState.Content
        assertNull(loaded.searchPaging[SearchResultType.Tracks])
        assertEquals(listOf(firstTrack, secondTrack), loaded.searchResults?.tracks)
        assertNull(loaded.searchError)
    }

    @Test
    fun should_searchAgain_when_theSameWordsAreRetypedWithinTheTypingPause() = runTest {
        val repository = mockRepository()
        val expected = SearchResults(tracks = listOf(track("t1", "Radiohead")))
        coEvery { repository.searchCurrentLibrary("radiohead") } returns expected
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()
        coordinator.search("radiohead")
        advanceUntilIdle()

        coordinator.search("")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS / 2)
        coordinator.search("radiohead")
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals(expected, state.searchResults)
        assertFalse(state.isSearching)
    }

    @Test
    fun should_searchAgain_when_aLetterIsAddedAndDeletedRightAfterAFailure() = runTest {
        val repository = mockRepository()
        coEvery { repository.searchCurrentLibrary("miles") } throws IllegalStateException("Server timeout")
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()
        coordinator.search("miles")
        advanceUntilIdle()

        coordinator.search("miless")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS / 2)
        coordinator.search("miles")
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertNotNull(state.searchError)
        assertFalse(state.isSearching)
        coVerify(exactly = 2) { repository.searchCurrentLibrary("miles") }
    }

    @Test
    fun should_finishSearching_when_theAnswerLandsWhileALetterIsAddedAndDeleted() = runTest {
        val repository = mockRepository()
        val expected = SearchResults(tracks = listOf(track("t1", "Radiohead")))
        val gate = CompletableDeferred<SearchResults>()
        coEvery { repository.searchCurrentLibrary("radiohead") } coAnswers { gate.await() }
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()
        coordinator.search("radiohead")
        advanceTimeBy(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS)
        runCurrent()

        coordinator.search("radioheads")
        gate.complete(expected)
        runCurrent()
        coordinator.search("radiohead")
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals(expected, state.searchResults)
        assertFalse(state.isSearching)
    }

    @Test
    fun should_notReadMoreOfTheOldRows_when_theNewQueryHasNotAnswered() = runTest {
        val repository = mockRepository()
        coEvery { repository.searchCurrentLibrary("jazz") } returns
            SearchResults(tracks = listOf(track("t1", "Jazz")), more = setOf(SearchResultType.Tracks))
        coEvery { repository.searchCurrentLibrary("jazz trio") } coAnswers { CompletableDeferred<SearchResults>().await() }
        val uiState = MutableStateFlow<LibraryUiState>(contentState())
        val coordinator = coordinator(repository = repository, uiState = uiState)
        coordinator.start()
        advanceUntilIdle()
        coordinator.search("jazz")
        advanceUntilIdle()
        coordinator.selectSearchFilter(LibrarySearchFilter.Songs)

        // Just typed, then asked: the rows on show are still the old query's.
        coordinator.search("jazz trio")
        coordinator.loadMoreSearchResults()
        advanceUntilIdle()
        coordinator.loadMoreSearchResults()
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.searchMore(any(), any(), any()) }
    }

    private fun coordinator(
        repository: YoinRepository,
        uiState: MutableStateFlow<LibraryUiState> = MutableStateFlow(contentState()),
        messages: MutableSharedFlow<String> = MutableSharedFlow(extraBufferCapacity = 4),
        memorySearch: MemorySearchSource? = null,
        musicLinkLookup: MusicLinkLookup? = null,
        offerLink: LibraryLinkOffer? = null,
    ): LibrarySearchCoordinator = LibrarySearchCoordinator(
        scope = testScope,
        repository = repository,
        uiState = uiState,
        messages = messages,
        copyResolver = LibraryCopyResolver(),
        memorySearch = memorySearch,
        musicLinkLookup = musicLinkLookup,
        currentDataGeneration = { 1L },
        isDataLoadCurrent = { generation, profileId ->
            generation == 1L && profileId == repository.currentProfileId()
        },
        cachedArtists = { emptyList() },
        cachedFavorites = { null },
        cachedPlaylists = { null },
        visiblePlaylists = { it },
        offerLink = offerLink,
    )

    private companion object {
        const val APPLE_ALBUM = "https://music.apple.com/us/album/after-hours/1499378108"
    }

    private class LinkOffers(private val taken: Boolean = true) : LibraryLinkOffer {
        val queries = mutableListOf<String>()

        override suspend fun offer(link: YoinMusicLink, query: String, profileId: String?): Boolean {
            queries += query
            return taken
        }
    }

    private fun mockRepository(
        providerId: String = MediaId.PROVIDER_SUBSONIC,
        capabilities: Set<Capability> = setOf(Capability.SEARCH),
    ): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repo ->
        every { repo.currentProfileId() } returns "p1"
        every { repo.currentProviderId() } returns providerId
        every { repo.currentCapabilities() } returns capabilities
        every { repo.activeProviderId } returns flowOf(providerId)
        every { repo.capabilities } returns flowOf(capabilities)
        every { repo.favoriteOverrides } returns MutableStateFlow(emptyMap())
    }

    private fun contentState(): LibraryUiState.Content = LibraryUiState.Content(
        selectedTab = LibraryTab.All,
        artists = null,
        albums = null,
        songs = null,
        playlists = null,
        favorites = null,
        searchQuery = "",
        searchResults = null,
        isSearching = false,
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
}
