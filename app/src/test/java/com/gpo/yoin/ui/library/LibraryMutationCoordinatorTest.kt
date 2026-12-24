package com.gpo.yoin.ui.library

import android.content.res.Resources
import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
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
class LibraryMutationCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_deduplicateInFlightAddsAndEmitSuccess_when_addSongToLibrarySucceeds() = runTest {
        val repository = mockRepository()
        val gate = CompletableDeferred<Result<LibraryMembership>>()
        val track = sampleTrack("t1")
        coEvery { repository.addToLibrary(track) } coAnswers { gate.await() }

        val uiState = MutableStateFlow<LibraryUiState>(contentState(canAddToLibrary = true))
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val coordinator = coordinator(repository = repository, uiState = uiState, messages = messages)

        coordinator.workingLibraryTrackIds.test {
            assertEquals(emptySet<MediaId>(), awaitItem())

            coordinator.addSongToLibrary(track)
            coordinator.addSongToLibrary(track) // Ignored while first request is in flight.
            assertEquals(setOf(track.id), awaitItem())
            runCurrent()

            gate.complete(Result.success(LibraryMembership.Added))
            assertEquals(emptySet<MediaId>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        val content = uiState.value as LibraryUiState.Content
        assertEquals(LibraryActionFeedback("Added to library", isError = false), content.libraryActionFeedback[track.id])
        coVerify(exactly = 1) { repository.addToLibrary(track) }
    }

    @Test
    fun should_trackPendingAdditionAndRecheck_when_appleMusicReturnsPending() = runTest {
        val repository = mockRepository()
        val track = sampleTrack("t-pending")
        coEvery { repository.addToLibrary(track) } returnsMany listOf(
            Result.success(LibraryMembership.Pending),
            Result.success(LibraryMembership.Added),
        )

        val uiState = MutableStateFlow<LibraryUiState>(contentState(canAddToLibrary = true))
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val coordinator = coordinator(repository = repository, uiState = uiState, messages = messages)

        messages.test {
            coordinator.addSongToLibrary(track)
            advanceUntilIdle()
            assertEquals(APPLE_MUSIC_PENDING_ENGLISH, awaitItem())

            coordinator.checkPendingLibraryAddition()
            advanceUntilIdle()
            assertEquals("Added to library", awaitItem())

            // Pending track is cleared once confirmed Added; another check is a no-op.
            coordinator.checkPendingLibraryAddition()
            advanceUntilIdle()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 2) { repository.addToLibrary(track) }
    }

    @Test
    fun should_emitErrorFeedbackAndCleanWorkingSet_when_addSongToLibraryFails() = runTest {
        val repository = mockRepository()
        val track = sampleTrack("t-fail")
        coEvery { repository.addToLibrary(track) } returns Result.failure(IllegalStateException("Network down"))

        val uiState = MutableStateFlow<LibraryUiState>(contentState(canAddToLibrary = true))
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val coordinator = coordinator(repository = repository, uiState = uiState, messages = messages)

        messages.test {
            coordinator.addSongToLibrary(track)
            advanceUntilIdle()
            val message = awaitItem()
            assertTrue(message.isNotBlank())
            cancelAndIgnoreRemainingEvents()
        }

        val content = uiState.value as LibraryUiState.Content
        assertTrue(content.libraryActionFeedback[track.id]?.isError == true)
        assertTrue(coordinator.workingLibraryTrackIds.value.isEmpty())
    }

    @Test
    fun should_sayTheFailureInTheAppsLanguage_when_theServerIsUnreachable() = runTest {
        val unreachable = "无法连接服务器。请检查网络连接。"
        val resources = mockk<Resources>(relaxed = true)
        every { resources.getString(R.string.cmp_error_unreachable_connect) } returns unreachable
        val repository = mockRepository()
        val track = sampleTrack("t-offline")
        coEvery { repository.addToLibrary(track) } returns Result.failure(UnknownHostException("music.example"))

        val uiState = MutableStateFlow<LibraryUiState>(contentState(canAddToLibrary = true))
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val coordinator = coordinator(
            repository = repository,
            uiState = uiState,
            messages = messages,
            copyResolver = LibraryCopyResolver().apply { update(resources) },
        )

        messages.test {
            coordinator.addSongToLibrary(track)
            advanceUntilIdle()
            assertEquals(unreachable, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        val content = uiState.value as LibraryUiState.Content
        assertEquals(LibraryActionFeedback(unreachable, isError = true), content.libraryActionFeedback[track.id])
    }

    @Test
    fun should_ignoreCompletionAndClearWorkingIds_when_profileChangesMidAdd() = runTest {
        var activeProfile = "profile-a"
        val repository = mockRepository(currentProfileId = { activeProfile })
        val gate = CompletableDeferred<Result<LibraryMembership>>()
        val track = sampleTrack("t-switch")
        coEvery { repository.addToLibrary(track) } coAnswers { gate.await() }

        val uiState = MutableStateFlow<LibraryUiState>(contentState(canAddToLibrary = true))
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val coordinator = coordinator(repository = repository, uiState = uiState, messages = messages)

        coordinator.addSongToLibrary(track)
        runCurrent()
        assertEquals(setOf(track.id), coordinator.workingLibraryTrackIds.value)

        activeProfile = "profile-b"
        coordinator.onProfileChanged()
        assertEquals(emptySet<MediaId>(), coordinator.workingLibraryTrackIds.value)

        gate.complete(Result.success(LibraryMembership.Added))
        advanceUntilIdle()

        val content = uiState.value as LibraryUiState.Content
        assertTrue(content.libraryActionFeedback.isEmpty())
        assertEquals(emptySet<MediaId>(), coordinator.workingLibraryTrackIds.value)
    }

    @Test
    fun should_applyFavoriteOverridesToSongsFavoritesAndSearch_when_songsAreLikedOrNot() = runTest {
        val starred = sampleTrack("t1", isStarred = true)
        val plain = sampleTrack("t2", isStarred = false)
        val uiState = MutableStateFlow<LibraryUiState>(
            contentState().copy(
                songs = listOf(starred, plain),
                favorites = Starred(tracks = listOf(starred)),
                searchResults = SearchResults(tracks = listOf(starred, plain)),
            ),
        )
        val coordinator = coordinator(repository = mockRepository(), uiState = uiState)
        val overrides = mapOf(starred.id to false, plain.id to true)

        // When Songs is NOT the liked list, unstarred songs remain with updated isStarred flag.
        coordinator.applyFavoriteOverrides(overrides, songsAreLikedSongs = false)
        val subsonicContent = uiState.value as LibraryUiState.Content
        assertEquals(listOf(false, true), subsonicContent.songs?.map(Track::isStarred))
        assertEquals(emptyList<Track>(), subsonicContent.favorites?.tracks)
        assertEquals(listOf(false, true), subsonicContent.searchResults?.tracks?.map(Track::isStarred))

        // When Songs IS the liked list (Spotify), unstarred songs are dropped from Songs.
        coordinator.applyFavoriteOverrides(mapOf(plain.id to false), songsAreLikedSongs = true)
        val spotifyContent = uiState.value as LibraryUiState.Content
        assertEquals(emptyList<Track>(), spotifyContent.songs)
    }

    @Test
    fun should_spliceCreatedPlaylistAndEmitMessage_when_createPlaylistSucceeds() = runTest {
        val repository = mockRepository()
        val created = Playlist(MediaId.subsonic("pl-new"), "Night Drive", "me", null, 0, 0)
        coEvery { repository.createPlaylist("Night Drive") } returns Result.success(created)

        val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val spliced = mutableListOf<Playlist>()
        var mutatedCount = 0
        val coordinator = coordinator(
            repository = repository,
            messages = messages,
            onPlaylistMutated = { mutatedCount += 1 },
            onPlaylistCreated = { spliced += it },
        )

        messages.test {
            coordinator.createPlaylist("   ") // Blank names are ignored.
            coordinator.createPlaylist("  Night Drive  ")
            advanceUntilIdle()

            assertEquals("Created \"Night Drive\"", awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(listOf(created), spliced)
        assertEquals(1, mutatedCount)
        coVerify(exactly = 1) { repository.createPlaylist("Night Drive") }
    }

    @Test
    fun should_rereadPlaylistsInPlace_when_invalidatedOnVisibleTabExceptSpotifyAll() = runTest {
        val fresh = listOf(Playlist(MediaId.subsonic("pl-fresh"), "Fresh", "me", null, 2, 120))
        var staleMarks = 0
        val loaded = mutableListOf<List<Playlist>>()
        var isSpotify = false
        val uiState = MutableStateFlow<LibraryUiState>(contentState(selectedTab = LibraryTab.All))
        val coordinator = coordinator(
            repository = mockRepository(),
            uiState = uiState,
            isSpotifyProvider = { isSpotify },
            markPlaylistsStale = { staleMarks += 1 },
            hasCachedPlaylists = { true },
            loadPlaylists = { fresh },
            onPlaylistsLoaded = { loaded += it },
        )

        // Subsonic All re-reads playlists in place.
        coordinator.invalidatePlaylists()
        advanceUntilIdle()
        assertEquals(1, staleMarks)
        assertEquals(listOf(fresh), loaded)

        // Spotify All only marks stale without triggering a full mirror sync.
        isSpotify = true
        coordinator.invalidatePlaylists()
        advanceUntilIdle()
        assertEquals(2, staleMarks)
        assertEquals(1, loaded.size)

        // Spotify Playlists tab still re-reads fresh.
        uiState.value = contentState(selectedTab = LibraryTab.Playlists)
        coordinator.invalidatePlaylists()
        advanceUntilIdle()
        assertEquals(3, staleMarks)
        assertEquals(2, loaded.size)
        assertFalse(coordinator.workingLibraryTrackIds.value.isNotEmpty())
    }

    private fun coordinator(
        repository: YoinRepository,
        uiState: MutableStateFlow<LibraryUiState> = MutableStateFlow(contentState()),
        trackLibraryStates: MutableStateFlow<Map<MediaId, LibraryMembership>> = MutableStateFlow(emptyMap()),
        messages: MutableSharedFlow<String> = MutableSharedFlow(extraBufferCapacity = 4),
        copyResolver: LibraryCopyResolver = LibraryCopyResolver(),
        onPlaylistMutated: () -> Unit = {},
        isSpotifyProvider: () -> Boolean = { false },
        markPlaylistsStale: () -> Unit = {},
        hasCachedPlaylists: () -> Boolean = { true },
        loadPlaylists: suspend () -> List<Playlist> = { emptyList() },
        onPlaylistsLoaded: (List<Playlist>) -> Unit = {},
        onPlaylistCreated: (Playlist) -> Unit = {},
    ): LibraryMutationCoordinator = LibraryMutationCoordinator(
        scope = testScope,
        repository = repository,
        uiState = uiState,
        trackLibraryStates = trackLibraryStates,
        messages = messages,
        copyResolver = copyResolver,
        onPlaylistMutated = onPlaylistMutated,
        currentDataGeneration = { 1L },
        isDataLoadCurrent = { generation, profileId ->
            generation == 1L && profileId == repository.currentProfileId()
        },
        isSpotifyProvider = isSpotifyProvider,
        markPlaylistsStale = markPlaylistsStale,
        hasCachedPlaylists = hasCachedPlaylists,
        loadPlaylists = loadPlaylists,
        onPlaylistsLoaded = onPlaylistsLoaded,
        onPlaylistCreated = onPlaylistCreated,
    )

    private fun mockRepository(currentProfileId: () -> String? = { "p1" }): YoinRepository =
        mockk<YoinRepository>(relaxed = true).also { repo ->
            every { repo.currentProfileId() } answers { currentProfileId() }
        }

    private fun contentState(
        selectedTab: LibraryTab = LibraryTab.All,
        canAddToLibrary: Boolean = false,
    ): LibraryUiState.Content = LibraryUiState.Content(
        selectedTab = selectedTab,
        artists = null,
        albums = null,
        songs = null,
        playlists = null,
        favorites = null,
        searchQuery = "",
        searchResults = null,
        isSearching = false,
        canAddToLibrary = canAddToLibrary,
    )

    private fun sampleTrack(id: String, isStarred: Boolean = false): Track = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, id),
        title = "Track $id",
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = 180,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
        isStarred = isStarred,
    )
}
