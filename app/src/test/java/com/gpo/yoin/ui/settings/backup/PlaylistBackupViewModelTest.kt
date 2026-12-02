package com.gpo.yoin.ui.settings.backup

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import app.cash.turbine.test
import com.gpo.yoin.data.backup.BackupTrack
import com.gpo.yoin.data.backup.BackupVersion
import com.gpo.yoin.data.backup.PlaylistBackupContent
import com.gpo.yoin.data.backup.PlaylistBackupRecord
import com.gpo.yoin.data.backup.PlaylistBackupStore
import com.gpo.yoin.data.backup.PlaylistRestoreRecord
import com.gpo.yoin.data.backup.PlaylistSnapshots
import com.gpo.yoin.data.backup.RestoreOutcome
import com.gpo.yoin.data.backup.RestoreTarget
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.MatchDecision
import com.gpo.yoin.data.transfer.MatchMethod
import com.gpo.yoin.data.transfer.PlaylistWrite
import com.gpo.yoin.data.transfer.ReviewRow
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.data.transfer.TrackResolution
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testTrack
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistBackupViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val backup = PlaylistBackupRecord(
        id = "b1",
        name = "Road trip",
        sourceProvider = MediaId.PROVIDER_SPOTIFY,
        sourceProfileLabel = "Chen",
        sourcePlaylistId = "spotify:p1",
        sourceProfileId = null,
        playlistCreatedAt = null,
        firstBackedUpAt = 1L,
        lastBackedUpAt = 1L,
        lastChangedAt = 1L,
        sourceGoneAt = null,
        content = PlaylistBackupContent(
            tracks = listOf(
                BackupTrack("Creep", listOf("Radiohead"), null, 238, null, "spotify:t1"),
                BackupTrack("Lemon", listOf("Kenshi Yonezu"), null, 255, null, "spotify:t2"),
                BackupTrack("Demo", listOf("Me"), null, 100, null, "spotify:t3"),
            ),
        ),
        restores = emptyList(),
        updatedAt = 1L,
    )
    private val target = RestoreTarget("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC)
    private val store = mockk<PlaylistBackupStore>(relaxed = true).also {
        every { it.observe("b1") } returns MutableStateFlow(backup)
    }

    @Test
    fun should_keepMatchingAndReview_when_sheetIsClosedMidway() = runTest {
        val release = CompletableDeferred<Unit>()
        val viewModel = viewModel(match = { _, _, onProgress, _ ->
            onProgress(1, 3)
            release.await()
            resolutions()
        })
        advanceUntilIdle()

        viewModel.openRestore()
        assertEquals(RestoreUiState.ChoosingTarget, viewModel.restore.value)
        viewModel.restoreTo(target)
        advanceUntilIdle()
        assertEquals(RestoreUiState.Matching(target, done = 1, total = 3), viewModel.restore.value)

        viewModel.dismissSheet()
        release.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.sheetOpen.value)
        val review = viewModel.restore.value as RestoreUiState.Review
        assertEquals(listOf(true, false, false), review.rows.map { it.checked })

        // Restore reopens the waiting review rather than starting over.
        viewModel.openRestore()
        assertTrue(viewModel.sheetOpen.value)
        assertEquals(review, viewModel.restore.value)
    }

    @Test
    fun should_writeCheckedRowsAndShowRecord_when_creating() = runTest {
        var written: List<ReviewRow>? = null
        val record = PlaylistRestoreRecord(
            at = 9L,
            targetProvider = MediaId.PROVIDER_APPLE_MUSIC,
            targetLabel = "Apple Music",
            added = 2,
            skipped = 0,
            notFound = 1,
        )
        val viewModel = viewModel(
            match = { _, _, _, _ -> resolutions() },
            create = { _, _, rows ->
                written = rows
                RestoreOutcome(record, PlaylistWrite(created = null, added = 2, requested = 2))
            },
        )
        advanceUntilIdle()
        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()

        viewModel.choose(position = 1, index = 0)
        viewModel.createPlaylist()
        advanceUntilIdle()

        assertEquals(listOf(true, true, false), written?.map { it.checked })
        assertEquals(RestoreUiState.Done(target, record), viewModel.restore.value)
        viewModel.dismissSheet()
        assertEquals(RestoreUiState.Idle, viewModel.restore.value)
    }

    @Test
    fun should_showFailure_when_targetCantBeReached() = runTest {
        val viewModel = viewModel(match = { _, _, _, _ -> throw IllegalStateException("Profile unavailable") })
        advanceUntilIdle()

        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()

        assertEquals(RestoreUiState.Failed(target), viewModel.restore.value)
    }

    // An earlier version opened for a restore and then put away stayed "the backup": Back up now
    // handed that version's songs on, and they were filed as what the backup held until now.
    @Test
    fun should_backUpTheStoredRecord_when_anEarlierVersionWasLastOpenedForRestore() = runTest {
        val earlier = BackupVersion(
            since = 0L,
            until = 1L,
            content = PlaylistBackupContent(tracks = backup.content.tracks.take(1)),
        )
        val withHistory = backup.copy(versions = listOf(earlier))
        every { store.observe("b1") } returns MutableStateFlow(withHistory)
        val backedUp = mutableListOf<PlaylistBackupRecord>()
        val viewModel = PlaylistBackupViewModel(
            backupId = "b1",
            store = store,
            restoreTargets = flowOf(listOf(target)),
            match = { _, _, _, _ -> emptyList() },
            create = { _, _, _ -> error("not expected") },
            backUpNow = { backedUp += it },
        )
        advanceUntilIdle()

        viewModel.openRestore(versionSince = earlier.since)
        viewModel.dismissSheet()
        viewModel.backUpAgain()
        advanceUntilIdle()

        assertEquals(listOf(withHistory), backedUp)
    }

    @Test
    fun should_emitLoadingContentThenMissing_when_backupIsRemovedFromStore() = runTest {
        val backupFlow = MutableStateFlow<PlaylistBackupRecord?>(backup)
        every { store.observe("b1") } returns backupFlow
        val viewModel = viewModel(match = { _, _, _, _ -> emptyList() })

        viewModel.uiState.test {
            assertEquals(PlaylistBackupUiState.Loading, awaitItem())
            assertEquals(PlaylistBackupUiState.Content(backup), awaitItem())
            backupFlow.value = null
            assertEquals(PlaylistBackupUiState.Missing, awaitItem())
        }
    }

    @Test
    fun should_finishWriteUnderNonCancellable_when_viewModelIsClearedMidWrite() = runTest {
        val writeGate = CompletableDeferred<Unit>()
        var writeFinished = false
        val record = PlaylistRestoreRecord(
            at = 11L,
            targetProvider = MediaId.PROVIDER_APPLE_MUSIC,
            targetLabel = "Apple Music",
            added = 1,
            skipped = 0,
            notFound = 2,
        )
        val viewModelStore = ViewModelStore()
        val viewModel = ViewModelProvider(
            viewModelStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    PlaylistBackupViewModel(
                        backupId = "b1",
                        store = store,
                        restoreTargets = flowOf(listOf(target)),
                        match = { _, _, _, _ -> resolutions() },
                        create = { _, _, _ ->
                            writeGate.await()
                            writeFinished = true
                            RestoreOutcome(record, PlaylistWrite(created = null, added = 1, requested = 1))
                        },
                    ) as T
            },
        )[PlaylistBackupViewModel::class.java]
        advanceUntilIdle()

        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()
        viewModel.createPlaylist()
        advanceUntilIdle()
        assertTrue(viewModel.restore.value is RestoreUiState.Writing)

        // Clearing the ViewModel cancels viewModelScope, yet NonCancellable lets create() finish.
        viewModelStore.clear()
        writeGate.complete(Unit)
        advanceUntilIdle()

        assertTrue(writeFinished)
    }

    @Test
    fun should_blockCancelDuringWritingAndCancelDuringMatching_when_cancelRestoreIsCalled() = runTest {
        val matchGate = CompletableDeferred<Unit>()
        val writeGate = CompletableDeferred<Unit>()
        val sinkCalls = mutableListOf<String>()
        val sink = object : RestoreProgressSink {
            override fun matching(
                backup: PlaylistBackupRecord,
                target: RestoreTarget,
                done: Int,
                total: Int,
                outcomes: List<ReviewStatus>,
            ) {
                sinkCalls += "matching:$done/$total"
            }

            override fun writing(backup: PlaylistBackupRecord, target: RestoreTarget, count: Int) {
                sinkCalls += "writing:$count"
            }

            override fun finished(backup: PlaylistBackupRecord, target: RestoreTarget, record: PlaylistRestoreRecord) {
                sinkCalls += "finished:${record.added}"
            }

            override fun clear() {
                sinkCalls += "clear"
            }
        }
        val record = PlaylistRestoreRecord(
            at = 15L,
            targetProvider = MediaId.PROVIDER_APPLE_MUSIC,
            targetLabel = "Apple Music",
            added = 1,
            skipped = 0,
            notFound = 2,
        )

        val viewModel = PlaylistBackupViewModel(
            backupId = "b1",
            store = store,
            restoreTargets = flowOf(listOf(target)),
            match = { _, _, onProgress, _ ->
                onProgress(1, 3)
                matchGate.await()
                resolutions()
            },
            create = { _, _, _ ->
                writeGate.await()
                RestoreOutcome(record, PlaylistWrite(created = null, added = 1, requested = 1))
            },
            progress = sink,
        )
        advanceUntilIdle()

        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()
        assertEquals(RestoreUiState.Matching(target, 1, 3), viewModel.restore.value)

        // Cancel during Matching clears progress, closes sheet, and returns to Idle.
        viewModel.cancelRestore()
        advanceUntilIdle()
        assertEquals(RestoreUiState.Idle, viewModel.restore.value)
        assertFalse(viewModel.sheetOpen.value)
        assertTrue("clear" in sinkCalls)

        // Restart restore, proceed to Writing, then verify cancelRestore is blocked.
        matchGate.complete(Unit)
        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()
        assertTrue(viewModel.restore.value is RestoreUiState.Review)

        viewModel.createPlaylist()
        advanceUntilIdle()
        assertTrue(viewModel.restore.value is RestoreUiState.Writing)

        viewModel.cancelRestore()
        assertTrue(viewModel.restore.value is RestoreUiState.Writing)
        assertTrue(viewModel.sheetOpen.value)

        writeGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(RestoreUiState.Done(target, record), viewModel.restore.value)
        assertTrue("finished:1" in sinkCalls)
    }

    @Test
    fun should_debounceSearchGuardStalePositionAndSurfaceFailures_when_searchingInReview() = runTest {
        val queries = mutableListOf<String>()
        val firstGate = CompletableDeferred<List<Track>>()
        val pickedTrack = testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "picked-1"), title = "Creep (Acoustic)")
        var shouldFail = false
        val viewModel = PlaylistBackupViewModel(
            backupId = "b1",
            store = store,
            restoreTargets = flowOf(listOf(target)),
            match = { _, _, _, _ -> resolutions() },
            create = { _, _, _ -> error("not expected") },
            searchTarget = { _, query ->
                queries += query
                if (shouldFail) throw IOException("timeout")
                if (query == "slow-pos-0") firstGate.await() else listOf(pickedTrack)
            },
        )
        advanceUntilIdle()

        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()

        // openSearch runs immediately (no debounce) for position 0.
        viewModel.openSearch(position = 0, query = "slow-pos-0")
        advanceUntilIdle()
        assertEquals(listOf("slow-pos-0"), queries)
        assertTrue(viewModel.search.value?.loading == true)

        // Switching to position 2 before position 0 finishes guards against stale results.
        viewModel.openSearch(position = 2, query = "fresh")
        firstGate.complete(listOf(candidate("stale")))
        advanceUntilIdle()
        assertEquals(2, viewModel.search.value?.position)
        assertEquals(listOf(pickedTrack), viewModel.search.value?.results)
        assertFalse(viewModel.search.value?.loading == true)

        // Debounced typing collapses rapid edits and trims whitespace.
        viewModel.runSearch("  a")
        advanceTimeBy(200L)
        viewModel.runSearch("  ab  ")
        advanceTimeBy(349L)
        assertEquals(listOf("slow-pos-0", "fresh"), queries)
        advanceTimeBy(1L)
        advanceUntilIdle()
        assertEquals(listOf("slow-pos-0", "fresh", "ab"), queries)

        // Blank query clears loading without hitting searchTarget.
        viewModel.runSearch("   ")
        advanceUntilIdle()
        assertFalse(viewModel.search.value?.loading == true)
        assertEquals(listOf("slow-pos-0", "fresh", "ab"), queries)

        // Search failure sets failed = true and empties results.
        shouldFail = true
        viewModel.runSearch("broken", debounce = false)
        advanceUntilIdle()
        assertTrue(viewModel.search.value?.failed == true)
        assertEquals(emptyList<Track>(), viewModel.search.value?.results)

        // Picking a result updates the review row and closes search.
        viewModel.pickSearchResult(pickedTrack)
        assertNull(viewModel.search.value)
        val review = viewModel.restore.value as RestoreUiState.Review
        assertTrue(review.rows[2].checked)
        assertEquals(pickedTrack.id, review.rows[2].choice?.id)
    }

    @Test
    fun should_guardBackUpAgainReentrancyAndResetOnError_when_calledRepeatedly() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        var failNext = false
        val viewModel = PlaylistBackupViewModel(
            backupId = "b1",
            store = store,
            restoreTargets = flowOf(listOf(target)),
            match = { _, _, _, _ -> emptyList() },
            create = { _, _, _ -> error("not expected") },
            backUpNow = {
                calls++
                if (failNext) throw IOException("network error")
                gate.await()
            },
        )
        advanceUntilIdle()

        viewModel.backUpAgain()
        assertTrue(viewModel.backingUp.value)
        // Second call while active is ignored.
        viewModel.backUpAgain()
        advanceUntilIdle()
        assertEquals(1, calls)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.backingUp.value)

        // Failure still resets backingUp to false.
        failNext = true
        viewModel.backUpAgain()
        advanceUntilIdle()
        assertFalse(viewModel.backingUp.value)
        assertEquals(2, calls)
    }

    @Test
    fun should_cancelActiveRestoreDeleteFromStoreAndEmitDeletedEvent_when_deleteIsCalled() = runTest {
        val matchGate = CompletableDeferred<Unit>()
        val viewModel = viewModel(
            match = { _, _, _, _ ->
                matchGate.await()
                resolutions()
            },
        )
        advanceUntilIdle()

        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.delete()
            assertEquals(PlaylistBackupEvent.Deleted, awaitItem())
        }
        coVerify(exactly = 1) { store.delete("b1") }
    }

    @Test
    fun should_notStartWriteWhenAllRowsUnchecked_when_createPlaylistIsCalled() = runTest {
        var createCalled = false
        val viewModel = viewModel(
            match = { _, _, _, _ -> resolutions() },
            create = { _, _, _ ->
                createCalled = true
                error("not expected")
            },
        )
        advanceUntilIdle()

        viewModel.openRestore()
        viewModel.restoreTo(target)
        advanceUntilIdle()
        viewModel.setChecked(position = 0, checked = false)
        viewModel.createPlaylist()
        advanceUntilIdle()

        assertFalse(createCalled)
        assertTrue(viewModel.restore.value is RestoreUiState.Review)
    }

    private fun resolutions(): List<TrackResolution> {
        val tracks = backup.content.tracks.map(PlaylistSnapshots::toTrack)
        return listOf(
            TrackResolution(0, tracks[0], MatchDecision.Matched(candidate("c0"), MatchMethod.Search)),
            TrackResolution(1, tracks[1], MatchDecision.Ambiguous(listOf(candidate("c1"), candidate("c2")))),
            TrackResolution(2, tracks[2], MatchDecision.NotFound),
        )
    }

    private fun viewModel(
        match: suspend (PlaylistBackupRecord, RestoreTarget, (Int, Int) -> Unit, (TrackResolution) -> Unit) -> List<TrackResolution>,
        create: suspend (PlaylistBackupRecord, RestoreTarget, List<ReviewRow>) -> RestoreOutcome = { _, _, _ ->
            error("not expected")
        },
    ) = PlaylistBackupViewModel(
        backupId = "b1",
        store = store,
        restoreTargets = flowOf(listOf(target)),
        match = match,
        create = create,
    )

    private fun candidate(rawId: String) = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, rawId),
        title = rawId,
        artist = "A",
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = 240,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
