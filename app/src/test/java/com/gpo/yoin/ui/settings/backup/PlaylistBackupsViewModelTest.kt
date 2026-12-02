package com.gpo.yoin.ui.settings.backup

import app.cash.turbine.test
import com.gpo.yoin.data.backup.PlaylistBackupContent
import com.gpo.yoin.data.backup.PlaylistBackupRecord
import com.gpo.yoin.data.backup.PlaylistBackupStore
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistBackupsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private fun record(id: String, name: String) = PlaylistBackupRecord(
        id = id,
        name = name,
        sourceProvider = MediaId.PROVIDER_SPOTIFY,
        sourceProfileLabel = "Mika",
        sourcePlaylistId = "spotify:$id",
        sourceProfileId = "p1",
        playlistCreatedAt = null,
        firstBackedUpAt = 1_000L,
        lastBackedUpAt = 2_000L,
        lastChangedAt = 2_000L,
        sourceGoneAt = null,
        content = PlaylistBackupContent(tracks = emptyList()),
        restores = emptyList(),
        updatedAt = 2_000L,
    )

    @Test
    fun should_emitLoadingThenStoreUpdates_when_backupsChange() = runTest {
        val upstream = MutableSharedFlow<List<PlaylistBackupRecord>>(replay = 0)
        val store = mockk<PlaylistBackupStore> {
            every { observeAll() } returns upstream
        }
        val viewModel = PlaylistBackupsViewModel(store)

        val first = listOf(record("b1", "Late Night"))
        val updated = listOf(record("b2", "Morning Run"), record("b1", "Late Night"))

        viewModel.uiState.test {
            assertEquals(PlaylistBackupsUiState.Loading, awaitItem())
            runCurrent()

            upstream.emit(first)
            assertEquals(PlaylistBackupsUiState.Content(first), awaitItem())

            upstream.emit(updated)
            assertEquals(PlaylistBackupsUiState.Content(updated), awaitItem())

            upstream.emit(emptyList())
            assertEquals(PlaylistBackupsUiState.Content(emptyList()), awaitItem())
        }
    }
}
