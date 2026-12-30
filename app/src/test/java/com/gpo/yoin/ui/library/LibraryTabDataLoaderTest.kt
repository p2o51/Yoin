package com.gpo.yoin.ui.library

import app.cash.turbine.test
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryTabDataLoaderTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_putBackgroundAlbumBatchesUnderTheRows_when_sortOrderDiffersFromArrival() = runTest {
        val firstBatch = (1..500).map { i -> album("a%03d".format(i), "Album %03d".format(i)) }
        val secondBatch = listOf(album("a000", "AAA Early"))
        val page2Gate = CompletableDeferred<List<Album>>()
        val repository = mockRepository()
        coEvery { repository.getAlbumList("newest", size = 500, offset = 0) } returns firstBatch
        coEvery { repository.getAlbumList("newest", size = 500, offset = 500) } coAnswers { page2Gate.await() }

        val sortStore = LibrarySortStore.InMemory().apply {
            setSort("p1", LibraryTab.Albums, LibrarySort.Alphabetical)
        }
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val loader = loader(repository = repository, uiState = uiState, sortStore = sortStore)
        loader.loadInitialData()
        advanceUntilIdle()

        loader.selectTab(LibraryTab.Albums)
        runCurrent()

        // First 500 albums are shown immediately while page 2 is still in flight.
        val duringLoad = uiState.value as LibraryUiState.Content
        assertEquals(500, duringLoad.albums?.size)

        // Page 2 goes under them; the next time the list is put in order "AAA Early" is at the front.
        page2Gate.complete(secondBatch)
        advanceUntilIdle()
        assertEquals("AAA Early", (uiState.value as LibraryUiState.Content).albums?.last()?.name)
        loader.listInFull()
        advanceUntilIdle()

        val afterLoad = uiState.value as LibraryUiState.Content
        assertEquals(501, afterLoad.albums?.size)
        assertEquals("AAA Early", afterLoad.albums?.first()?.name)
    }

    @Test
    fun should_refreshVisibleTabInPlaceWithoutBlankingRows_when_pullRefreshRuns() = runTest {
        var currentArtists = listOf(artist("ar1", "Before"))
        val refreshGate = CompletableDeferred<Unit>()
        var artistReads = 0
        val repository = mockRepository()
        coEvery { repository.getArtists() } coAnswers {
            if (artistReads++ > 0) refreshGate.await()
            listOf(ArtistIndex("*", currentArtists))
        }

        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = loaderWithObservers(repository = repository, uiState = uiState)
        loader.loadInitialData()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Artists)
        advanceUntilIdle()

        val refreshingFlow = uiState
            .map { (it as? LibraryUiState.Content)?.isRefreshing == true }
            .distinctUntilChanged()

        refreshingFlow.test {
            assertFalse(awaitItem())

            currentArtists = listOf(artist("ar2", "After"))
            observers.pullRefresh()
            assertTrue(awaitItem())

            // Existing rows stay on screen while refresh is in flight.
            assertEquals(listOf("Before"), (uiState.value as LibraryUiState.Content).artists?.map(Artist::name))

            refreshGate.complete(Unit)
            assertFalse(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(listOf("After"), (uiState.value as LibraryUiState.Content).artists?.map(Artist::name))
        verify(exactly = 1) { repository.invalidateReadCache() }
    }

    @Test
    fun should_rereadLibraryAndRetryActiveSearch_when_libraryRevisionRises() = runTest {
        val revision = MutableStateFlow(5L)
        var currentArtists = listOf(artist("ar1", "Initial"))
        val repository = mockRepository(libraryRevision = revision)
        coEvery { repository.getArtists() } coAnswers { listOf(ArtistIndex("*", currentArtists)) }

        var retried = 0
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = loaderWithObservers(
            repository = repository,
            uiState = uiState,
            retrySearch = { retried += 1 },
        )
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()

        // Active search query triggers retrySearch when library revision rises above baseline (5).
        uiState.value = (uiState.value as LibraryUiState.Content).copy(searchQuery = "initial")
        assertEquals(0, retried)

        currentArtists = listOf(artist("ar1", "Initial"), artist("ar2", "Added"))
        revision.value = 6L
        advanceUntilIdle()

        assertEquals(2, (uiState.value as LibraryUiState.Content).artists?.size)
        assertEquals(1, retried)
    }

    @Test
    fun should_rereadSpotifySavedAlbumsMirror_when_libraryAlbumsRevisionRises() = runTest {
        val albumsRevision = MutableStateFlow(1L)
        val initialAlbum = album("sp1", "First").copy(id = MediaId.spotify("sp1"))
        val addedAlbum = album("sp2", "Second").copy(id = MediaId.spotify("sp2"))
        var mirrorAlbums = listOf(initialAlbum)
        val repository = mockRepository(
            providerId = MediaId.PROVIDER_SPOTIFY,
            capabilities = ServiceFeatureCatalog.spotify.capabilities,
            libraryAlbumsRevision = albumsRevision,
        )
        coEvery { repository.refreshSpotifyLibrary(any()) } returns Result.success(Unit)
        coEvery { repository.getSpotifyLocalSearchSnapshot() } coAnswers {
            SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot(
                artists = emptyList(),
                albums = mirrorAlbums,
                tracks = emptyList(),
                playlists = emptyList(),
                starred = Starred(),
            )
        }
        coEvery { repository.getAlbumList("newest", size = 500) } coAnswers { mirrorAlbums }

        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = loaderWithObservers(repository = repository, uiState = uiState)
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Albums)
        advanceUntilIdle()
        assertEquals(1, (uiState.value as LibraryUiState.Content).albums?.size)

        mirrorAlbums = listOf(initialAlbum, addedAlbum)
        albumsRevision.value = 2L
        advanceUntilIdle()

        assertEquals(2, (uiState.value as LibraryUiState.Content).albums?.size)
        coVerify(exactly = 1) { repository.refreshSpotifyLibrary(false) }
    }

    @Test
    fun should_paginateNewestAlbumSongsAndRetryAfterFailure_when_loadMoreSongsCalled() = runTest {
        val albums = (1..12).map { n ->
            album("al$n", "Album $n").copy(tracks = listOf(track("t$n", "Song $n")))
        }
        var failSecondPage = true
        val repository = mockRepository()
        coEvery { repository.getAlbumList("newest", size = match { it < 100 }, offset = any()) } coAnswers {
            val offset = thirdArg<Int>()
            if (offset > 0 && failSecondPage) {
                failSecondPage = false
                throw IllegalStateException("Transient page error")
            }
            albums.drop(offset).take(secondArg<Int>())
        }
        coEvery { repository.getAlbum(any()) } coAnswers { albums.firstOrNull { it.id == firstArg<MediaId>() } }

        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val loader = loader(repository = repository, uiState = uiState)
        loader.loadInitialData()
        advanceUntilIdle()

        loader.selectTab(LibraryTab.Songs)
        advanceUntilIdle()
        val afterFirst = uiState.value as LibraryUiState.Content
        assertEquals(10, afterFirst.songs?.size)
        assertEquals(LibrarySongsMore.Available, afterFirst.songsMore)

        // Second page fails transiently -> state transitions to Failed while keeping rows.
        loader.loadMoreSongs()
        advanceUntilIdle()
        val afterFail = uiState.value as LibraryUiState.Content
        assertEquals(10, afterFail.songs?.size)
        assertEquals(LibrarySongsMore.Failed, afterFail.songsMore)

        // Retry loads the remaining 2 tracks and reaches the end.
        loader.loadMoreSongs()
        advanceUntilIdle()
        val afterRetry = uiState.value as LibraryUiState.Content
        assertEquals(12, afterRetry.songs?.size)
        assertEquals(LibrarySongsMore.None, afterRetry.songsMore)
    }

    @Test
    fun should_hidePendingDeletedPlaylistsAndDropCompletedOnes_when_playlistDeletionsEmit() = runTest {
        val p1 = Playlist(MediaId.subsonic("pl1"), "Morning", "me", null, 3, 600)
        val p2 = Playlist(MediaId.subsonic("pl2"), "Evening", "me", null, 4, 800)
        val repository = mockRepository()
        coEvery { repository.getPlaylists() } returns listOf(p1, p2)

        val deletions = MutableStateFlow(PlaylistDeletions.State())
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = loaderWithObservers(
            repository = repository,
            uiState = uiState,
            playlistDeletions = deletions,
        )
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Playlists)
        advanceUntilIdle()
        assertEquals(
            listOf("pl1", "pl2"),
            (uiState.value as LibraryUiState.Content).playlists?.map { it.id.rawId }?.sorted(),
        )

        // Pending deletion hides pl1 immediately from the visible list.
        val key = PlaylistDeletions.Key("p1", p1.id)
        deletions.value = PlaylistDeletions.State(pending = setOf(key))
        advanceUntilIdle()
        assertEquals(listOf("pl2"), (uiState.value as LibraryUiState.Content).playlists?.map { it.id.rawId })

        // Completed deletion removes pl1 from cachedPlaylists as well.
        deletions.value = PlaylistDeletions.State(
            pending = emptySet(),
            done = listOf(PlaylistDeletions.Done(seq = 1L, key = key)),
        )
        advanceUntilIdle()
        assertEquals(listOf("pl2"), loader.cachedPlaylists?.map { it.id.rawId })
    }

    @Test
    fun should_showFirstPageBeforeOtherPagesFinish_when_appleSongsArePaged() = runTest {
        val repository = mockRepository(MediaId.PROVIDER_APPLE_MUSIC, ServiceFeatureCatalog.appleMusic.capabilities)
        val pages = List(5) { CompletableDeferred<List<Track>>() }
        coEvery { repository.getLibrarySongs(size = 100, offset = any()) } coAnswers { pages[secondArg<Int>() / 100].await() }
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val loader = loader(repository = repository, uiState = uiState)
        loader.loadInitialData()
        advanceUntilIdle()

        loader.selectTab(LibraryTab.Songs)
        runCurrent()
        assertEquals(null, songs(uiState))
        // Four pages are asked for at once; the fifth waits for a free read.
        coVerify(exactly = 4) { repository.getLibrarySongs(size = 100, offset = any()) }

        // The first page lands while the others are still out: it shows at once, in title order.
        pages[0].complete(applePage(0, 100))
        runCurrent()
        assertEquals(100, songs(uiState)?.size)
        val firstTitles = songs(uiState).orEmpty().map { it.title.orEmpty() }
        assertEquals(firstTitles.sorted(), firstTitles)
        assertTrue(pages.drop(1).none { it.isCompleted })

        // The rest land and join it, sorted into place; a short fifth page is the library's end.
        pages[2].complete(applePage(2, 100))
        runCurrent()
        assertEquals(200, songs(uiState)?.size)
        pages[1].complete(applePage(1, 100))
        pages[3].complete(applePage(3, 100))
        pages[4].complete(applePage(4, 40))
        advanceUntilIdle()

        val all = songs(uiState).orEmpty()
        assertEquals(440, all.size)
        val titles = all.map { it.title.orEmpty() }
        assertEquals(titles.sorted(), titles)
        coVerify(exactly = 1) { repository.keepLibrarySongs("p1", MediaId.PROVIDER_APPLE_MUSIC, all) }
    }

    @Test
    fun should_cancelEveryPageReadStillOut_when_songsLoadIsCancelled() = runTest {
        val repository = mockRepository(MediaId.PROVIDER_APPLE_MUSIC, ServiceFeatureCatalog.appleMusic.capabilities)
        val asked = mutableListOf<Int>()
        val cancelled = mutableListOf<Int>()
        coEvery { repository.getLibrarySongs(size = 100, offset = any()) } coAnswers {
            val offset = secondArg<Int>()
            asked += offset
            try {
                awaitCancellation()
            } finally {
                cancelled += offset
            }
        }
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val loader = loader(repository = repository, uiState = uiState)
        loader.loadInitialData()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Songs)
        runCurrent()
        assertEquals(listOf(0, 100, 200, 300), asked)

        // Leaving Songs cancels its load: every read still out stops, and the fifth is never asked for.
        loader.selectTab(LibraryTab.Artists)
        advanceUntilIdle()

        assertEquals(asked.toSet(), cancelled.toSet())
        coVerify(exactly = 0) { repository.getLibrarySongs(size = 100, offset = 400) }
        coVerify(exactly = 0) { repository.keepLibrarySongs(any(), any(), any()) }
        assertEquals(null, songs(uiState))
    }

    @Test
    fun should_showKeptSongsFirstThenReplaceThem_when_songsWereReadBefore() = runTest {
        val repository = mockRepository(MediaId.PROVIDER_APPLE_MUSIC, ServiceFeatureCatalog.appleMusic.capabilities)
        val kept = listOf(appleTrack("old", "Old song"))
        coEvery { repository.readKeptLibrarySongs("p1", MediaId.PROVIDER_APPLE_MUSIC) } returns kept
        val firstPage = CompletableDeferred<List<Track>>()
        coEvery { repository.getLibrarySongs(size = 100, offset = 0) } coAnswers { firstPage.await() }
        coEvery { repository.getLibrarySongs(size = 100, offset = 100) } returns listOf(appleTrack("b", "Beta"))
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val loader = loader(repository = repository, uiState = uiState)
        loader.loadInitialData()
        advanceUntilIdle()

        loader.selectTab(LibraryTab.Songs)
        runCurrent()
        // The kept list shows at once; a page landing early doesn't cut it down to that page.
        assertEquals(kept, songs(uiState))

        firstPage.complete(List(100) { n -> appleTrack("a$n", "Alpha %03d".format(n)) })
        advanceUntilIdle()

        val fresh = songs(uiState).orEmpty()
        assertEquals(101, fresh.size)
        assertEquals("Beta", fresh.last().title)
        assertFalse(fresh.any { it.title == "Old song" })
        coVerify(exactly = 1) { repository.keepLibrarySongs("p1", MediaId.PROVIDER_APPLE_MUSIC, fresh) }
    }

    @Test
    fun should_keepPagesReadAndNotKeepThem_when_aMiddlePageFails() = runTest {
        val repository = mockRepository(MediaId.PROVIDER_APPLE_MUSIC, ServiceFeatureCatalog.appleMusic.capabilities)
        coEvery { repository.getLibrarySongs(size = 100, offset = any()) } coAnswers {
            when (val page = secondArg<Int>() / 100) {
                1 -> throw IllegalStateException("429")
                4 -> applePage(page, 10)
                else -> applePage(page, 100)
            }
        }
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val loader = loader(repository = repository, uiState = uiState)
        loader.loadInitialData()
        advanceUntilIdle()

        loader.selectTab(LibraryTab.Songs)
        advanceUntilIdle()

        val state = uiState.value as LibraryUiState.Content
        assertEquals(LibraryTab.Songs, state.selectedTab)
        assertEquals(310, state.songs?.size)
        coVerify(exactly = 0) { repository.keepLibrarySongs(any(), any(), any()) }
    }

    private fun loader(
        repository: YoinRepository,
        uiState: MutableStateFlow<LibraryUiState>,
        sortStore: LibrarySortStore = LibrarySortStore.InMemory(),
        playlistDeletions: MutableStateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
        retrySearch: () -> Unit = {},
    ): LibraryTabDataLoader = loaderWithObservers(
        repository = repository,
        uiState = uiState,
        sortStore = sortStore,
        playlistDeletions = playlistDeletions,
        retrySearch = retrySearch,
    ).first

    private fun loaderWithObservers(
        repository: YoinRepository,
        uiState: MutableStateFlow<LibraryUiState>,
        sortStore: LibrarySortStore = LibrarySortStore.InMemory(),
        playlistDeletions: MutableStateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
        retrySearch: () -> Unit = {},
    ): Pair<LibraryTabDataLoader, LibraryRevisionObservers> {
        lateinit var loaderRef: LibraryTabDataLoader
        lateinit var observersRef: LibraryRevisionObservers
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val copyResolver = LibraryCopyResolver()
        val sortPipeline = LibrarySortPipeline(
            scope = testScope,
            sortStore = sortStore,
            recentsSource = LibraryRecentsSource.None,
            openStore = LibraryOpenStore.InMemory(),
            pinStore = LibraryPinStore.InMemory(),
            clock = { 0L },
            sortDispatcher = mainDispatcherRule.dispatcher,
            nameOrder = { String.CASE_INSENSITIVE_ORDER },
            scrollIndex = { JvmLibraryScrollIndex },
            currentProfileId = repository::currentProfileId,
            currentProfileIdFlow = repository.currentProfileIdFlow,
            activeProviderIdFlow = repository.activeProviderId,
            currentDataGeneration = { loaderRef.libraryDataGeneration },
            onSorted = { sorted ->
                val current = uiState.value as? LibraryUiState.Content ?: return@LibrarySortPipeline
                uiState.value = loaderRef.withSorted(current, sorted)
            },
        )
        loaderRef = LibraryTabDataLoader(
            scope = testScope,
            repository = repository,
            uiState = uiState,
            messages = messages,
            copyResolver = copyResolver,
            sortPipeline = sortPipeline,
            albumsReadCeiling = LibraryTabDataLoader.ALBUMS_READ_CEILING,
            visiblePlaylists = { observersRef.visiblePlaylists(it) },
            onCancelRefresh = { clearSongsPager -> observersRef.cancelRefresh(clearSongsPager) },
            onResetSearchForReload = {},
            onCancelSearchPaging = {},
            consumePendingSearchShortcut = { PendingSearchShortcut(LibrarySearchScope.CurrentLibrary, "", 0L) },
            dispatchInitialSearch = {},
            canSearchCatalog = { false },
        )
        observersRef = LibraryRevisionObservers(
            scope = testScope,
            repository = repository,
            uiState = uiState,
            messages = messages,
            copyResolver = copyResolver,
            playlistDeletions = playlistDeletions,
            tabDataLoader = loaderRef,
            retrySearch = retrySearch,
            onApplyFavoriteOverrides = { _, _ -> },
            onProfileChanged = {},
        )
        sortPipeline.start()
        return loaderRef to observersRef
    }

    private fun mockRepository(
        providerId: String = MediaId.PROVIDER_SUBSONIC,
        capabilities: Set<Capability> = ServiceFeatureCatalog.subsonic.capabilities,
        libraryRevision: MutableStateFlow<Long> = MutableStateFlow(0L),
        libraryAlbumsRevision: MutableStateFlow<Long> = MutableStateFlow(0L),
        spotifyLibrarySynced: MutableStateFlow<Long> = MutableStateFlow(0L),
    ): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repo ->
        every { repo.currentProfileId() } returns "p1"
        every { repo.currentProfileIdFlow } returns flowOf("p1")
        every { repo.currentProviderId() } returns providerId
        every { repo.activeProviderId } returns flowOf(providerId)
        every { repo.currentCapabilities() } returns capabilities
        every { repo.capabilities } returns flowOf(capabilities)
        every { repo.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repo.libraryRevision } returns libraryRevision
        every { repo.libraryAlbumsRevision } returns libraryAlbumsRevision
        every { repo.spotifyLibrarySynced } returns spotifyLibrarySynced
        coEvery { repo.getArtists() } returns emptyList()
        coEvery { repo.readKeptLibrarySongs(any(), any()) } returns null
    }

    private fun songs(uiState: MutableStateFlow<LibraryUiState>): List<Track>? =
        (uiState.value as? LibraryUiState.Content)?.songs

    private fun appleTrack(id: String, title: String) = track(id, title).copy(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, id))

    /** Page [page] of Apple library songs, [size] of them, titled so later pages sort before earlier ones. */
    private fun applePage(page: Int, size: Int) = List(size) { n ->
        val row = page * 100 + n
        appleTrack("s$row", "Song %03d".format(499 - row))
    }

    private fun artist(id: String, name: String) = Artist(MediaId.subsonic(id), name, null, null)

    private fun album(id: String, name: String) = Album(
        id = MediaId.subsonic(id),
        name = name,
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = null,
        durationSec = null,
        year = null,
        genre = null,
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
