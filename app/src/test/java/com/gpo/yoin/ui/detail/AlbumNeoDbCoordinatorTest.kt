package com.gpo.yoin.ui.detail

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
class AlbumNeoDbCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val album = Album(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, "al-1"),
        name = "Album",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = 1,
        durationSec = 200,
        year = 2020,
        genre = null,
        tracks = emptyList(),
    )
    private var content: AlbumDetailUiState.Content? = AlbumDetailUiState.Content(
        albumId = album.id.toString(),
        albumName = album.name,
        artistName = "Artist",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2020,
        songCount = 1,
        totalDuration = 200,
        songs = emptyList(),
    )
    private val messages = mutableListOf<UiText>()

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_reportSignedOutOrSynced_when_rateSheetOpens() = runTest {
        coEvery { repository.isNeoDBConfigured() } returnsMany listOf(false, true)
        val coordinator = coordinator()
        coordinator.setRatingRow(ratingRow(rating = 8f, review = "Great"))

        coordinator.neoDb.test {
            assertEquals(AlbumNeoDbSync.Unknown, awaitItem())

            coordinator.onRateSheetOpened()
            assertEquals(AlbumNeoDbSync.SignedOut, awaitItem())

            coordinator.onRateSheetOpened()
            assertEquals(AlbumNeoDbSync.Synced, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_transitionToPendingOnUnsavedDraftAndRestoreWhenClean_when_refreshRuns() = runTest {
        coEvery { repository.isNeoDBConfigured() } returns true
        val coordinator = coordinator()
        coordinator.setRatingRow(ratingRow(rating = 8f))

        coordinator.neoDb.test {
            assertEquals(AlbumNeoDbSync.Unknown, awaitItem())
            coordinator.onRateSheetOpened()
            assertEquals(AlbumNeoDbSync.Synced, awaitItem())

            content = content?.copy(reviewHasUnsavedEdits = true)
            coordinator.refreshNeoDbLine()
            assertEquals(AlbumNeoDbSync.Pending, awaitItem())

            content = content?.copy(reviewHasUnsavedEdits = false)
            coordinator.refreshNeoDbLine()
            assertEquals(AlbumNeoDbSync.Synced, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_persistReviewAndSyncToNeoDb_when_rateSheetClosesWithUnsavedEdits() = runTest {
        val pushGate = CompletableDeferred<Result<Unit>>()
        coEvery { repository.isNeoDBConfigured() } returns true
        coEvery { repository.getAlbumRatingRow(album.id) } returns ratingRow(review = "Draft", reviewDirty = true)
        coEvery { repository.pushAlbumToNeoDB(album) } coAnswers { pushGate.await() }

        content = content?.copy(userReview = "Draft", reviewHasUnsavedEdits = true)
        val coordinator = coordinator()

        coordinator.neoDb.test {
            assertEquals(AlbumNeoDbSync.Unknown, awaitItem())

            coordinator.onRateSheetClosed()
            assertEquals(AlbumNeoDbSync.Syncing, awaitItem())
            assertFalse(content!!.reviewHasUnsavedEdits)
            coVerify(exactly = 1) { repository.setAlbumReview(album, "Draft") }

            // Re-opening while syncing must not clobber the in-flight state.
            coordinator.onRateSheetOpened()
            runCurrent()
            expectNoEvents()

            pushGate.complete(Result.success(Unit))
            assertEquals(AlbumNeoDbSync.Synced, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_emitFailureMessageAndSucceedOnRetry_when_neoDbPushFailsThenRecovers() = runTest {
        coEvery { repository.isNeoDBConfigured() } returns true
        coEvery { repository.getAlbumRatingRow(album.id) } returns ratingRow(rating = 9f, ratingDirty = true)
        coEvery { repository.pushAlbumToNeoDB(album) } returnsMany listOf(
            Result.failure(IllegalStateException("timeout")),
            Result.success(Unit),
        )

        val coordinator = coordinator()

        coordinator.neoDb.test {
            assertEquals(AlbumNeoDbSync.Unknown, awaitItem())

            coordinator.onRateSheetClosed()
            assertEquals(AlbumNeoDbSync.Syncing, awaitItem())
            assertEquals(AlbumNeoDbSync.Failed, awaitItem())
            assertEquals(listOf<UiText>(UiText.Res(R.string.detail_album_neodb_failed)), messages)

            coordinator.retryNeoDbSync()
            assertEquals(AlbumNeoDbSync.Syncing, awaitItem())
            assertEquals(AlbumNeoDbSync.Synced, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_notEmitFailureNotice_when_neoDbPushIsCancelled() = runTest {
        coEvery { repository.isNeoDBConfigured() } returns true
        coEvery { repository.getAlbumRatingRow(album.id) } returns ratingRow(rating = 9f, ratingDirty = true)
        coEvery { repository.pushAlbumToNeoDB(album) } throws CancellationException("cancelled")

        val coordinator = coordinator()
        coordinator.onRateSheetClosed()
        advanceUntilIdle()

        assertEquals(AlbumNeoDbSync.Syncing, coordinator.neoDb.value)
        assertTrue(messages.isEmpty())
    }

    private fun coordinator() = AlbumNeoDbCoordinator(
        scope = testScope,
        repository = repository,
        currentAlbum = { album },
        currentContent = { content },
        clearUnsavedReviewEdits = { content = content?.copy(reviewHasUnsavedEdits = false) },
        onMessage = { messages += it },
    )

    private fun ratingRow(
        rating: Float = 0f,
        review: String? = null,
        ratingDirty: Boolean = false,
        reviewDirty: Boolean = false,
    ) = AlbumRating(
        albumId = album.id.rawId,
        rating = rating,
        review = review,
        neoDbReviewUuid = null,
        ratingNeedsSync = ratingDirty,
        reviewNeedsSync = reviewDirty,
    )
}
