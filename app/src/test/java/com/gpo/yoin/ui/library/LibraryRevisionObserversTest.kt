package com.gpo.yoin.ui.library

import app.cash.turbine.test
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
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRevisionObserversTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_rebaselineRevisionAndReloadLibrary_when_activeProfileChanges() = runTest {
        val profileFlow = MutableStateFlow<String?>("p1")
        val revision = MutableStateFlow(5L)
        var currentArtists = listOf(artist("ar1", "Profile One Artist"))
        val repository = mockRepository(
            profileIdFlow = profileFlow,
            libraryRevision = revision,
        )
        coEvery { repository.getArtists() } coAnswers { listOf(ArtistIndex("*", currentArtists)) }

        var profileChangeCallbacks = 0
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = buildHarness(
            repository = repository,
            uiState = uiState,
            onProfileChanged = { profileChangeCallbacks += 1 },
        )
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()

        // Initial baseline (5) does not trigger a second artist read.
        coVerify(exactly = 1) { repository.getArtists() }

        val artistNames = uiState
            .map { (it as? LibraryUiState.Content)?.artists?.map(Artist::name) }
            .distinctUntilChanged()

        artistNames.test {
            assertEquals(listOf("Profile One Artist"), awaitItem())

            // Switching to p2 triggers onProfileChanged + reload and re-baselines revision at 5.
            currentArtists = listOf(artist("ar2", "Profile Two Artist"))
            profileFlow.value = "p2"
            advanceUntilIdle()

            assertEquals(1, profileChangeCallbacks)
            assertEquals(listOf("Profile Two Artist"), expectMostRecentItem())
            coVerify(exactly = 2) { repository.getArtists() }

            // Rising above p2's baseline (5 -> 6) rereads artists in place.
            currentArtists = listOf(artist("ar2", "Profile Two Artist"), artist("ar3", "Added On P2"))
            revision.value = 6L
            advanceUntilIdle()

            assertEquals(listOf("Added On P2", "Profile Two Artist"), expectMostRecentItem()?.sorted())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_rereadCachedLikedSongsAndFollowedArtists_when_spotifyFavoriteOverridesChange() = runTest {
        val overrides = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
        val initialTrack = track("sp-t1", "Old Song", provider = MediaId.PROVIDER_SPOTIFY, isStarred = true)
        val updatedTrack = track("sp-t2", "New Liked Song", provider = MediaId.PROVIDER_SPOTIFY, isStarred = true)
        val initialArtist = artist("sp-ar1", "Old Artist", provider = MediaId.PROVIDER_SPOTIFY)
        val updatedArtist = artist("sp-ar2", "New Artist", provider = MediaId.PROVIDER_SPOTIFY)
        val repository = mockRepository(
            providerId = MediaId.PROVIDER_SPOTIFY,
            capabilities = ServiceFeatureCatalog.spotify.capabilities,
            favoriteOverrides = overrides,
        )
        coEvery { repository.refreshSpotifyLibrary(any()) } returns Result.success(Unit)
        coEvery { repository.getArtists() } returns listOf(ArtistIndex("*", listOf(initialArtist)))
        coEvery { repository.getLibrarySongs(size = any()) } returns listOf(initialTrack)
        coEvery { repository.readCachedLikedSongs(size = any()) } returns listOf(initialTrack, updatedTrack)
        coEvery { repository.readCachedFollowedArtists() } returns listOf(
            ArtistIndex("*", listOf(initialArtist, updatedArtist)),
        )

        var applyCount = 0
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = buildHarness(
            repository = repository,
            uiState = uiState,
            onApplyFavoriteOverrides = { _, _ -> applyCount += 1 },
        )
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Songs)
        advanceUntilIdle()

        // Initial emission applies overrides without triggering cached mirror rereads.
        assertEquals(1, applyCount)
        coVerify(exactly = 0) { repository.readCachedLikedSongs(any()) }
        coVerify(exactly = 0) { repository.readCachedFollowedArtists() }

        val songTitles = uiState
            .map { (it as? LibraryUiState.Content)?.songs?.map(Track::title) }
            .distinctUntilChanged()

        songTitles.test {
            assertEquals(listOf("Old Song"), awaitItem())

            overrides.value = mapOf(updatedTrack.id to true)
            advanceUntilIdle()

            assertEquals(2, applyCount)
            assertEquals(listOf("Old Song", "New Liked Song"), awaitItem())
            assertEquals(2, (uiState.value as LibraryUiState.Content).artists?.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_rereadFavoritesTab_when_favoriteOverridesChangeWhileFavoritesSelected() = runTest {
        val overrides = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
        val firstFav = track("t1", "First Favorite", isStarred = true)
        val secondFav = track("t2", "Second Favorite", isStarred = true)
        var starredTracks = listOf(firstFav)
        val repository = mockRepository(favoriteOverrides = overrides)
        coEvery { repository.getStarred() } coAnswers { Starred(tracks = starredTracks) }

        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = buildHarness(repository = repository, uiState = uiState)
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Favorites)
        advanceUntilIdle()

        val favTitles = uiState
            .map { (it as? LibraryUiState.Content)?.favorites?.tracks?.map(Track::title) }
            .distinctUntilChanged()

        favTitles.test {
            assertEquals(listOf("First Favorite"), awaitItem())

            starredTracks = listOf(firstFav, secondFav)
            overrides.value = mapOf(secondFav.id to true)
            advanceUntilIdle()

            assertEquals(listOf("First Favorite", "Second Favorite"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_rereadCachedListsAndRetrySearch_when_spotifyMirrorSyncCompletes() = runTest {
        val synced = MutableStateFlow(0L)
        var currentArtists = listOf(artist("sp-a1", "Before Sync", provider = MediaId.PROVIDER_SPOTIFY))
        var currentPlaylists = listOf(Playlist(MediaId.spotify("pl1"), "Before Playlist", "me", null, 2, 300))
        val repository = mockRepository(
            providerId = MediaId.PROVIDER_SPOTIFY,
            capabilities = ServiceFeatureCatalog.spotify.capabilities,
            spotifyLibrarySynced = synced,
        )
        coEvery { repository.refreshSpotifyLibrary(any()) } returns Result.success(Unit)
        coEvery { repository.getArtists() } coAnswers { listOf(ArtistIndex("*", currentArtists)) }
        coEvery { repository.getPlaylists() } coAnswers { currentPlaylists }

        var retried = 0
        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = buildHarness(
            repository = repository,
            uiState = uiState,
            retrySearch = { retried += 1 },
        )
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Playlists)
        advanceUntilIdle()

        val generationBefore = loader.libraryDataGeneration
        uiState.value = (uiState.value as LibraryUiState.Content).copy(searchQuery = "after")

        currentArtists = listOf(artist("sp-a2", "After Sync", provider = MediaId.PROVIDER_SPOTIFY))
        currentPlaylists = listOf(Playlist(MediaId.spotify("pl2"), "After Playlist", "me", null, 5, 900))
        synced.value = 1L
        advanceUntilIdle()

        val content = uiState.value as LibraryUiState.Content
        assertTrue(loader.libraryDataGeneration > generationBefore)
        assertEquals(listOf("After Sync"), content.artists?.map(Artist::name))
        assertEquals(listOf("After Playlist"), content.playlists?.map(Playlist::name))
        assertEquals(1, retried)
    }

    @Test
    fun should_ignoreOtherProfileDeletionsAndFilterActiveProfile_when_playlistDeletionsEmit() = runTest {
        val p1 = Playlist(MediaId.subsonic("pl1"), "Morning", "me", null, 3, 600)
        val p2 = Playlist(MediaId.subsonic("pl2"), "Evening", "me", null, 4, 800)
        val deletions = MutableStateFlow(PlaylistDeletions.State())
        val repository = mockRepository()
        coEvery { repository.getPlaylists() } returns listOf(p1, p2)

        val uiState = MutableStateFlow<LibraryUiState>(libraryBeforeLists("p1"))
        val (loader, observers) = buildHarness(
            repository = repository,
            uiState = uiState,
            playlistDeletions = deletions,
        )
        loader.loadInitialData()
        observers.start()
        advanceUntilIdle()
        loader.selectTab(LibraryTab.Playlists)
        advanceUntilIdle()

        // Pending and completed deletions for a different profile leave active profile playlists intact.
        val otherProfileKey = PlaylistDeletions.Key("other-profile", p1.id)
        deletions.value = PlaylistDeletions.State(
            pending = setOf(otherProfileKey),
            done = listOf(PlaylistDeletions.Done(seq = 1L, key = otherProfileKey)),
        )
        advanceUntilIdle()
        assertEquals(listOf("pl1", "pl2"), observers.visiblePlaylists(listOf(p1, p2)).map { it.id.rawId })
        assertEquals(listOf("pl1", "pl2"), loader.cachedPlaylists?.map { it.id.rawId })

        // Pending deletion on the active profile hides pl1 immediately.
        val activeKey = PlaylistDeletions.Key("p1", p1.id)
        deletions.value = PlaylistDeletions.State(pending = setOf(activeKey))
        advanceUntilIdle()
        assertEquals(listOf("pl2"), observers.visiblePlaylists(listOf(p1, p2)).map { it.id.rawId })
        assertFalse(observers.visiblePlaylists(listOf(p1, p2)).any { it.id == p1.id })
    }

    private fun buildHarness(
        repository: YoinRepository,
        uiState: MutableStateFlow<LibraryUiState>,
        playlistDeletions: MutableStateFlow<PlaylistDeletions.State> = MutableStateFlow(PlaylistDeletions.State()),
        retrySearch: () -> Unit = {},
        onApplyFavoriteOverrides: (Map<MediaId, Boolean>, Boolean) -> Unit = { _, _ -> },
        onProfileChanged: () -> Unit = {},
    ): Pair<LibraryTabDataLoader, LibraryRevisionObservers> {
        lateinit var loaderRef: LibraryTabDataLoader
        lateinit var observersRef: LibraryRevisionObservers
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val copyResolver = LibraryCopyResolver()
        val sortPipeline = LibrarySortPipeline(
            scope = testScope,
            sortStore = LibrarySortStore.InMemory(),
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
            onApplyFavoriteOverrides = onApplyFavoriteOverrides,
            onProfileChanged = onProfileChanged,
        )
        sortPipeline.start()
        return loaderRef to observersRef
    }

    private fun mockRepository(
        profileIdFlow: MutableStateFlow<String?> = MutableStateFlow("p1"),
        providerId: String = MediaId.PROVIDER_SUBSONIC,
        capabilities: Set<Capability> = ServiceFeatureCatalog.subsonic.capabilities,
        favoriteOverrides: MutableStateFlow<Map<MediaId, Boolean>> = MutableStateFlow(emptyMap()),
        libraryRevision: MutableStateFlow<Long> = MutableStateFlow(0L),
        libraryAlbumsRevision: MutableStateFlow<Long> = MutableStateFlow(0L),
        spotifyLibrarySynced: MutableStateFlow<Long> = MutableStateFlow(0L),
    ): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repo ->
        every { repo.currentProfileId() } answers { profileIdFlow.value }
        every { repo.currentProfileIdFlow } returns profileIdFlow
        every { repo.currentProviderId() } returns providerId
        every { repo.activeProviderId } returns flowOf(providerId)
        every { repo.currentCapabilities() } returns capabilities
        every { repo.capabilities } returns flowOf(capabilities)
        every { repo.favoriteOverrides } returns favoriteOverrides
        every { repo.libraryRevision } returns libraryRevision
        every { repo.libraryAlbumsRevision } returns libraryAlbumsRevision
        every { repo.spotifyLibrarySynced } returns spotifyLibrarySynced
        coEvery { repo.getArtists() } returns emptyList()
    }

    private fun artist(id: String, name: String, provider: String = MediaId.PROVIDER_SUBSONIC) =
        Artist(MediaId(provider, id), name, null, null)

    private fun track(
        id: String,
        title: String,
        provider: String = MediaId.PROVIDER_SUBSONIC,
        isStarred: Boolean = false,
    ) = Track(
        id = MediaId(provider, id),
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
        isStarred = isStarred,
    )
}
