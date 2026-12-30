package com.gpo.yoin.ui.detail

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.AlbumSavedState
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumTrackFavoritesCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val favoriteOverrides = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
    private val favoriteStates = MutableStateFlow<Map<MediaId, FavoriteState>>(emptyMap())
    private val libraryStates = MutableStateFlow<Map<MediaId, LibraryMembership>>(emptyMap())
    private val albumSaved = MutableStateFlow<AlbumSavedState>(AlbumSavedState.NotSaved)
    private val uiState = MutableStateFlow<AlbumDetailUiState>(AlbumDetailUiState.Loading)
    private val messages = mutableListOf<UiText>()

    @Before
    fun setUp() {
        every { repository.favoriteOverrides } returns favoriteOverrides
        every { repository.observeFavoriteStates(any()) } returns favoriteStates
        every { repository.trackLibraryStates } returns libraryStates
        every { repository.observeAlbumSaved(any()) } returns albumSaved
        every { repository.currentProfileId() } returns "p"
        every { repository.currentProfileIdFlow } returns flowOf("p")
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_flipQuietlyOnOpeningCatchUpAndAnimateLaterSyncs_when_favoriteStatesArrive() = runTest {
        val t1 = spotifyTrack("t1")
        val t2 = spotifyTrack("t2")
        val album = spotifyAlbum(listOf(t1, t2))
        val refreshGate = CompletableDeferred<Unit>()
        coEvery { repository.refreshFavoriteStates(any(), any(), any()) } coAnswers { refreshGate.await() }
        favoriteStates.value = mapOf(t1.id to FavoriteState(true), t2.id to FavoriteState(false))

        val coordinator = coordinator()
        coordinator.startObserving()
        val openingCheck = coordinator.prepareAlbumTracks(album.tracks)
        publishContent(album, coordinator.songs)
        coordinator.onAlbumPublished(album, openingCheck)
        runCurrent()

        // First correction while opening check is in flight flips quietly.
        assertEquals(true to 1, songRow(t1.id))
        assertEquals(false to 0, songRow(t2.id))

        // Finishing the opening check settles remaining rows so later syncs animate.
        refreshGate.complete(Unit)
        runCurrent()
        favoriteStates.value = favoriteStates.value + (t2.id to FavoriteState(true))
        runCurrent()

        assertEquals(true to 0, songRow(t2.id))
        assertEquals(listOf(true, true), coordinator.songs.map(Track::isStarred))
    }

    @Test
    fun should_showOptimisticTapAndRollBackAnimated_when_favoriteWriteFails() = runTest {
        val t1 = spotifyTrack("t1")
        val album = spotifyAlbum(listOf(t1))
        val writeGate = CompletableDeferred<Result<Unit>>()
        favoriteStates.value = mapOf(t1.id to FavoriteState(false))
        coEvery { repository.setFavorite(t1, true) } coAnswers { writeGate.await() }

        val coordinator = coordinator()
        coordinator.startObserving()
        val openingCheck = coordinator.prepareAlbumTracks(album.tracks)
        publishContent(album, coordinator.songs)
        coordinator.onAlbumPublished(album, openingCheck)
        runCurrent()

        coordinator.toggleStar(t1.id.toString())
        runCurrent()
        assertEquals(true to 0, songRow(t1.id))

        writeGate.complete(Result.failure(IllegalStateException("offline")))
        runCurrent()
        assertEquals(false to 0, songRow(t1.id))
    }

    @Test
    fun should_deduplicateInFlightLibraryAddsAndSkipAddedRows_when_providerIsAppleMusic() = runTest {
        val t1 = appleTrack("am-1")
        val album = Album(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "al-am"),
            name = "Apple Album",
            artist = "Artist",
            artistId = null,
            coverArt = null,
            songCount = 1,
            durationSec = 200,
            year = 2024,
            genre = null,
            tracks = listOf(t1),
        )
        val addGate = CompletableDeferred<Result<LibraryMembership>>()
        coEvery { repository.addToLibrary(t1) } coAnswers { addGate.await() }

        val coordinator = coordinator()
        coordinator.startObserving()
        val openingCheck = coordinator.prepareAlbumTracks(album.tracks)
        publishContent(album, coordinator.songs)
        coordinator.onAlbumPublished(album, openingCheck)
        runCurrent()

        uiState.test {
            awaitItem() // Initial Content

            coordinator.toggleStar(t1.id.toString())
            coordinator.toggleStar(t1.id.toString()) // Ignored while in flight.
            val inFlight = awaitItem() as AlbumDetailUiState.Content
            assertTrue(inFlight.songs.single().libraryActionInFlight)

            libraryStates.value = mapOf(t1.id to LibraryMembership.Added)
            addGate.complete(Result.success(LibraryMembership.Added))
            runCurrent()
            val settled = expectMostRecentItem() as AlbumDetailUiState.Content
            assertFalse(settled.songs.single().libraryActionInFlight)
            assertEquals(LibraryMembership.Added, settled.songs.single().libraryMembership)

            // Already Added: subsequent tap is a no-op.
            coordinator.toggleStar(t1.id.toString())
            runCurrent()
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { repository.addToLibrary(t1) }
        coVerify(exactly = 0) { repository.setFavorite(any<Track>(), any()) }
    }

    @Test
    fun should_observeAlbumSavedAndEmitRateLimitMessage_when_saveFails() = runTest {
        val t1 = spotifyTrack("t1")
        val album = spotifyAlbum(listOf(t1))
        val saveGate = CompletableDeferred<Result<Unit>>()
        coEvery { repository.setAlbumSaved(album, true) } coAnswers { saveGate.await() }

        val coordinator = coordinator()
        coordinator.startObserving()
        val openingCheck = coordinator.prepareAlbumTracks(album.tracks)
        publishContent(album, coordinator.songs)
        coordinator.onAlbumPublished(album, openingCheck)
        runCurrent()

        assertEquals(AlbumLibraryRow.Save, (uiState.value as AlbumDetailUiState.Content).libraryRow)

        coordinator.toggleLibrarySaved(album)
        runCurrent()
        saveGate.complete(Result.failure(SpotifyRateLimitException(retryAfterSeconds = 10, endpoint = "me/library")))
        runCurrent()

        assertEquals(listOf<UiText>(UiText.Res(R.string.cmp_error_spotify_busy)), messages)

        coordinator.onResumed(album)
        runCurrent()
        coVerify(exactly = 2) { repository.refreshFavoriteStates(album.tracks, any(), album) }
    }

    private fun coordinator() = AlbumTrackFavoritesCoordinator(
        scope = testScope,
        repository = repository,
        uiState = uiState,
        onMessage = { messages += it },
    )

    private fun publishContent(album: Album, songs: List<Track>) {
        uiState.value = AlbumDetailUiState.Content(
            albumId = album.id.toString(),
            albumName = album.name,
            artistName = album.artist.orEmpty(),
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = album.year,
            songCount = songs.size,
            totalDuration = album.durationSec,
            songs = songs.map { track ->
                AlbumSong(
                    id = track.id.toString(),
                    title = track.title.orEmpty(),
                    artist = track.artist.orEmpty(),
                    trackNumber = track.trackNumber,
                    duration = track.durationSec,
                    isStarred = track.isStarred,
                )
            },
        )
    }

    private fun songRow(id: MediaId): Pair<Boolean, Int> {
        val content = uiState.value as AlbumDetailUiState.Content
        val row = content.songs.single { it.id == id.toString() }
        return row.isStarred to row.favoriteQuietFlips
    }

    private fun spotifyAlbum(tracks: List<Track>) = Album(
        id = MediaId.spotify("al1"),
        name = "Album",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = tracks.size,
        durationSec = 400,
        year = 2020,
        genre = null,
        tracks = tracks,
    )

    private fun spotifyTrack(rawId: String) = Track(
        id = MediaId.spotify(rawId),
        title = rawId,
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = MediaId.spotify("al1"),
        coverArt = null,
        durationSec = 200,
        trackNumber = 1,
        year = 2020,
        genre = null,
        userRating = null,
    )

    private fun appleTrack(rawId: String) = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, rawId),
        title = rawId,
        artist = "Artist",
        artistId = null,
        album = "Apple Album",
        albumId = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "al-am"),
        coverArt = null,
        durationSec = 200,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
    )
}
