package com.gpo.yoin.ui.detail

import app.cash.turbine.test
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModelCancellationTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val repository = mockk<YoinRepository>(relaxed = true)

    @Before
    fun setUp() {
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.observeFavoriteStates(any()) } returns flowOf(emptyMap())
        every { repository.observeTracksWithNotes(any()) } returns flowOf(emptySet())
        every { repository.observeAlbumRating(any()) } returns flowOf(null)
    }

    @Test
    fun should_keepLoadingState_when_loadAlbumIsCancelledDuringSourceWait() = runTest {
        coEvery { repository.awaitActiveSource(any()) } throws CancellationException("cancelled")

        val viewModel = viewModel()

        viewModel.uiState.test {
            assertEquals(AlbumDetailUiState.Loading, awaitItem())
            advanceUntilIdle()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_keepLoadingState_when_loadAlbumIsCancelledDuringGetAlbum() = runTest {
        coEvery { repository.awaitActiveSource(any()) } returns mockk<MusicSource>()
        coEvery { repository.getAlbum(any()) } throws CancellationException("cancelled")

        val viewModel = viewModel()

        viewModel.uiState.test {
            assertEquals(AlbumDetailUiState.Loading, awaitItem())
            advanceUntilIdle()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_emitErrorState_when_loadAlbumThrowsNonCancellationException() = runTest {
        coEvery { repository.awaitActiveSource(any()) } returns mockk<MusicSource>()
        coEvery { repository.getAlbum(any()) } throws IllegalStateException("server down")

        val viewModel = viewModel()

        viewModel.uiState.test {
            assertEquals(AlbumDetailUiState.Loading, awaitItem())
            assertTrue(awaitItem() is AlbumDetailUiState.Error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun viewModel() = AlbumDetailViewModel(
        albumId = "subsonic:al-1",
        repository = repository,
        scrapbookSource = AlbumScrapbookSource { flowOf(AlbumScrapbookData.Empty) },
    )
}
