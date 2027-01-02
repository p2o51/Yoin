package com.gpo.yoin.ui.detail

import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.AlbumSavedState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The album's own heart on a Subsonic server's page (YOI-253), which has no library row; none on Plex. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModelAlbumFavoriteTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val repository = mockk<YoinRepository>(relaxed = true)
    private val profile = MutableStateFlow<String?>("p")

    @Before
    fun setUp() {
        coEvery { repository.awaitActiveSource(any()) } returns mockk<MusicSource>()
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.observeAlbumRating(any()) } returns flowOf(null)
        every { repository.observeTracksWithNotes(any()) } returns flowOf(emptySet())
        every { repository.resolveCoverUrl(any(), any()) } returns null
        every { repository.observeFavoriteStates(any()) } returns flowOf(emptyMap())
        every { repository.observeAlbumSaved(any()) } returns flowOf(AlbumSavedState.Unsupported)
        every { repository.currentProfileId() } answers { profile.value }
        every { repository.currentProfileIdFlow } returns profile
    }

    @Test
    fun should_turnAtOnceAndWriteIt_when_theHeartIsTapped() = runTest {
        val album = album(starred = true)
        val write = CompletableDeferred<Result<Unit>>()
        coEvery { repository.setAlbumFavorite(album, false) } coAnswers { write.await() }
        val viewModel = viewModel(album)
        runCurrent()
        assertEquals(true, heart(viewModel))

        viewModel.toggleAlbumKept()
        runCurrent()
        assertEquals(false, heart(viewModel))

        write.complete(Result.success(Unit))
        runCurrent()
        assertEquals(false, heart(viewModel))
        coVerify(exactly = 1) { repository.setAlbumFavorite(album, false) }
        coVerify(exactly = 0) { repository.setAlbumSaved(any(), any()) }
    }

    @Test
    fun should_turnBackAndSayIt_when_theWriteFails() = runTest {
        val album = album(starred = false)
        val write = CompletableDeferred<Result<Unit>>()
        coEvery { repository.setAlbumFavorite(album, true) } coAnswers { write.await() }
        val viewModel = viewModel(album)
        val messages = mutableListOf<UiText>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        runCurrent()

        viewModel.toggleAlbumKept()
        runCurrent()
        write.complete(Result.failure(IllegalStateException("boom")))
        runCurrent()

        assertEquals(false, heart(viewModel))
        assertEquals(listOf<UiText>(UiText.Res(R.string.detail_album_favorite_failed)), messages)
    }

    @Test
    fun should_writeTapsInTheirOrder_when_theHeartIsTappedTwice() = runTest {
        val album = album(starred = false)
        val first = CompletableDeferred<Result<Unit>>()
        val writes = mutableListOf<Boolean>()
        coEvery { repository.setAlbumFavorite(album, any()) } coAnswers {
            writes += secondArg<Boolean>()
            if (writes.size == 1) first.await() else Result.success(Unit)
        }
        val viewModel = viewModel(album)
        runCurrent()

        viewModel.toggleAlbumKept()
        viewModel.toggleAlbumKept()
        runCurrent()
        assertEquals(listOf(true), writes)

        first.complete(Result.success(Unit))
        runCurrent()
        assertEquals(listOf(true, false), writes)
        assertEquals(false, heart(viewModel))
    }

    @Test
    fun should_keepTheLastTap_when_anEarlierWriteFailsLate() = runTest {
        val album = album(starred = false)
        val writes = List(3) { CompletableDeferred<Result<Unit>>() }
        var asked = 0
        coEvery { repository.setAlbumFavorite(album, any()) } coAnswers { writes[asked++].await() }
        val viewModel = viewModel(album)
        val messages = mutableListOf<UiText>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        runCurrent()

        // On, off, on.
        repeat(3) { viewModel.toggleAlbumKept() }
        runCurrent()
        writes[0].complete(Result.failure(IllegalStateException("boom")))
        runCurrent()
        assertEquals(true, heart(viewModel))

        writes[1].complete(Result.success(Unit))
        writes[2].complete(Result.success(Unit))
        runCurrent()
        assertEquals(true, heart(viewModel))
        // Nothing the user asked for is missing.
        assertEquals(emptyList<UiText>(), messages)
    }

    @Test
    fun should_showWhatTheServerHas_when_everyWriteFails() = runTest {
        val album = album(starred = false)
        coEvery { repository.setAlbumFavorite(album, any()) } returns Result.failure(IllegalStateException("boom"))
        val viewModel = viewModel(album)
        val messages = mutableListOf<UiText>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        runCurrent()

        // On, off: the second failure doesn't bring back an "on" that never was.
        repeat(2) { viewModel.toggleAlbumKept() }
        runCurrent()

        assertEquals(false, heart(viewModel))
        assertEquals(listOf<UiText>(UiText.Res(R.string.detail_album_favorite_failed)), messages)
    }

    @Test
    fun should_haveNoHeart_when_theServiceHasNoFavoriteAlbums() = runTest {
        val album = album(starred = false, id = MediaId(MediaId.PROVIDER_PLEX, "al1"))
        val viewModel = viewModel(album)
        runCurrent()

        assertNull(heart(viewModel))
        viewModel.toggleAlbumKept()
        runCurrent()
        coVerify(exactly = 0) { repository.setAlbumFavorite(any(), any()) }
    }

    @Test
    fun should_leaveThePage_when_anotherAccountIsInUse() = runTest {
        val viewModel = viewModel(album(starred = true))
        runCurrent()

        profile.value = "other"
        runCurrent()

        assertNull(heart(viewModel))
    }

    private fun album(starred: Boolean, id: MediaId = MediaId.subsonic("al1")) = Album(
        id = id,
        name = "Album",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = 0,
        durationSec = 0,
        year = 2020,
        genre = null,
        isStarred = starred,
    )

    private fun viewModel(album: Album): AlbumDetailViewModel {
        coEvery { repository.getAlbum(any()) } returns album
        return AlbumDetailViewModel(
            albumId = album.id.toString(),
            repository = repository,
            scrapbookSource = AlbumScrapbookSource { flowOf(AlbumScrapbookData.Empty) },
            playback = null,
            clock = { 1_791_000_000_000L },
        )
    }

    private fun heart(viewModel: AlbumDetailViewModel): Boolean? =
        (viewModel.uiState.value as AlbumDetailUiState.Content).albumFavorite
}
