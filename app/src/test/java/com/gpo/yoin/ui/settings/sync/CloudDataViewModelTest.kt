package com.gpo.yoin.ui.settings.sync

import app.cash.turbine.test
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.sync.CloudAccountContent
import com.gpo.yoin.data.sync.CloudDataSummary
import com.gpo.yoin.data.sync.CloudDeviceFiles
import com.gpo.yoin.data.sync.CloudFile
import com.gpo.yoin.data.sync.CloudGlobalContent
import com.gpo.yoin.data.sync.CloudGlobalCounts
import com.gpo.yoin.data.sync.CloudNote
import com.gpo.yoin.data.sync.CloudPlaylistBackupEntry
import com.gpo.yoin.data.sync.CloudScopeCounts
import com.gpo.yoin.data.sync.CloudSyncController
import com.gpo.yoin.data.sync.CloudSyncPhase
import com.gpo.yoin.data.sync.CloudSyncState
import com.gpo.yoin.testutil.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CloudDataViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val accountRef = CloudAccountRef(
        syncProfileId = "sync-sp-1",
        provider = MediaId.PROVIDER_SPOTIFY,
        displayName = "Mika",
    )

    private val pixelFiles = CloudDeviceFiles(
        deviceId = "dev-pixel",
        deviceName = "Pixel 9",
        isThisDevice = true,
        lastSyncAt = 1_000L,
        files = listOf(CloudFile("manifest.json", 512L, "manifest", 1_000L)),
    )

    private val tabletFiles = CloudDeviceFiles(
        deviceId = "dev-tablet",
        deviceName = "Pixel Tablet",
        isThisDevice = false,
        lastSyncAt = 900L,
        files = listOf(CloudFile("events-1.jsonl", 2_048L, "events", 900L)),
    )

    @Test
    fun should_loadFilesFromLoadingToReady_when_pageIsFiles() = runTest {
        val gate = CompletableDeferred<Result<List<CloudDeviceFiles>>>()
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun cloudFiles(): Result<List<CloudDeviceFiles>> = gate.await()
        }

        val viewModel = CloudDataViewModel(controller, CloudDataPage.Files)

        viewModel.files.test {
            assertEquals(CloudDataLoad.Loading, awaitItem())
            gate.complete(Result.success(listOf(pixelFiles, tabletFiles)))
            assertEquals(CloudDataLoad.Ready(listOf(pixelFiles, tabletFiles)), awaitItem())
        }
    }

    @Test
    fun should_foldFilesFailureToFailedAndRecoverOnReload_when_cloudFilesFailsThenSucceeds() = runTest {
        val fake = FakeCloudSyncController(clock = { 1_000L }).apply {
            filesResult = Result.failure(IOException("offline"))
        }
        val viewModel = CloudDataViewModel(fake, CloudDataPage.Files)

        viewModel.files.test {
            assertEquals(CloudDataLoad.Loading, awaitItem())
            assertEquals(CloudDataLoad.Failed, awaitItem())

            fake.filesResult = Result.success(listOf(pixelFiles))
            viewModel.load()
            assertEquals(CloudDataLoad.Loading, awaitItem())
            assertEquals(CloudDataLoad.Ready(listOf(pixelFiles)), awaitItem())
        }
    }

    @Test
    fun should_loadAccountContentAndSummary_when_pageIsAccount() = runTest {
        val content = CloudAccountContent(
            notes = listOf(CloudNote("n1", "Creep", "Radiohead", "late night", 15_000L, 2_000L)),
        )
        val summary = CloudDataSummary(
            scopes = mapOf(accountRef.syncProfileId to CloudScopeCounts(notes = 1, songsWithData = 1)),
        )
        val requestedScopes = mutableListOf<String>()
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun cloudAccountContent(syncProfileId: String): CloudAccountContent {
                requestedScopes += syncProfileId
                return content
            }

            override suspend fun cloudDataSummary(): CloudDataSummary = summary
        }

        val viewModel = CloudDataViewModel(controller, CloudDataPage.Account(accountRef))

        viewModel.account.test {
            assertEquals(CloudDataLoad.Loading, awaitItem())
            assertEquals(CloudDataLoad.Ready(content), awaitItem())
        }
        assertEquals(summary, viewModel.summary.value)
        assertEquals(listOf(accountRef.syncProfileId), requestedScopes)
    }

    @Test
    fun should_keepAccountReadyWithNullSummary_when_summaryReadThrows() = runTest {
        val content = CloudAccountContent(
            notes = listOf(CloudNote("n1", "Track", "Artist", "memo", null, 3_000L)),
        )
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun cloudAccountContent(syncProfileId: String): CloudAccountContent = content
            override suspend fun cloudDataSummary(): CloudDataSummary = throw IOException("replica busy")
        }

        val viewModel = CloudDataViewModel(controller, CloudDataPage.Account(accountRef))
        advanceUntilIdle()

        assertEquals(CloudDataLoad.Ready(content), viewModel.account.value)
        assertNull(viewModel.summary.value)
    }

    @Test
    fun should_foldAccountReadExceptionToFailed_when_cloudAccountContentThrows() = runTest {
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun cloudAccountContent(syncProfileId: String): CloudAccountContent =
                throw IllegalStateException("corrupt replica")
        }

        val viewModel = CloudDataViewModel(controller, CloudDataPage.Account(accountRef))

        viewModel.account.test {
            assertEquals(CloudDataLoad.Loading, awaitItem())
            assertEquals(CloudDataLoad.Failed, awaitItem())
        }
    }

    @Test
    fun should_loadGlobalContentAndFoldErrors_when_pageIsGlobal() = runTest {
        val expected = CloudGlobalContent(
            playlistBackups = listOf(
                CloudPlaylistBackupEntry("Road trip", 14, MediaId.PROVIDER_SPOTIFY, "Mika", 5_000L),
            ),
        )
        var shouldFail = true
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun cloudGlobalContent(): CloudGlobalContent {
                if (shouldFail) throw IOException("storage error")
                return expected
            }
        }

        val viewModel = CloudDataViewModel(controller, CloudDataPage.Global)

        viewModel.global.test {
            assertEquals(CloudDataLoad.Loading, awaitItem())
            assertEquals(CloudDataLoad.Failed, awaitItem())

            shouldFail = false
            viewModel.load()
            assertEquals(CloudDataLoad.Ready(expected), awaitItem())
        }
    }

    @Test
    fun should_removeDeviceOptimisticallyAndEmitEvent_when_removeDeviceIsCalled() = runTest {
        val fake = FakeCloudSyncController(clock = { 1_000L }).apply {
            filesResult = Result.success(listOf(pixelFiles, tabletFiles))
        }
        val viewModel = CloudDataViewModel(fake, CloudDataPage.Files)
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.removeDevice(deviceId = tabletFiles.deviceId, name = tabletFiles.deviceName)
            assertEquals(CloudDataEvent.DeviceRemoved(tabletFiles.deviceName), awaitItem())
        }

        assertEquals(CloudDataLoad.Ready(listOf(pixelFiles)), viewModel.files.value)
        assertTrue("removeDevice(${tabletFiles.deviceId})" in fake.calls)
    }

    @Test
    fun should_guardReentrancyAndEmitAccountRemoved_when_removeAccountRunsConcurrently() = runTest {
        val removeGate = CompletableDeferred<Result<Unit>>()
        var invocations = 0
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun removeAccountFromCloud(syncProfileId: String): Result<Unit> {
                invocations++
                return removeGate.await()
            }
        }
        val viewModel = CloudDataViewModel(controller, CloudDataPage.Account(accountRef))
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.removeAccount()
            assertTrue(viewModel.removing.value)
            runCurrent()
            // Second tap while the first removal is in flight must be ignored.
            viewModel.removeAccount()
            runCurrent()
            assertEquals(1, invocations)

            removeGate.complete(Result.success(Unit))
            assertEquals(CloudDataEvent.AccountRemoved(accountRef.displayName), awaitItem())
            assertFalse(viewModel.removing.value)
        }
        assertEquals(1, invocations)
    }

    @Test
    fun should_emitRemoveFailedAndResetFlag_when_removeAccountReturnsFailureOrThrows() = runTest {
        var throwInstead = false
        val fake = FakeCloudSyncController(clock = { 1_000L })
        val controller = object : CloudSyncController by fake {
            override suspend fun removeAccountFromCloud(syncProfileId: String): Result<Unit> {
                if (throwInstead) throw IOException("network reset")
                return Result.failure(IllegalStateException("drive 500"))
            }
        }
        val viewModel = CloudDataViewModel(controller, CloudDataPage.Account(accountRef))
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.removeAccount()
            assertEquals(CloudDataEvent.RemoveFailed(accountRef.displayName), awaitItem())
            assertFalse(viewModel.removing.value)

            throwInstead = true
            viewModel.removeAccount()
            assertEquals(CloudDataEvent.RemoveFailed(accountRef.displayName), awaitItem())
            assertFalse(viewModel.removing.value)
        }
    }

    @Test
    fun should_ignoreRemoveAccountAndMirrorSyncState_when_pageIsNotAccount() = runTest {
        val fake = FakeCloudSyncController(
            initial = CloudSyncState(phase = CloudSyncPhase.Syncing),
            clock = { 1_000L },
        )
        val viewModel = CloudDataViewModel(fake, CloudDataPage.Global)
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.removeAccount()
            advanceUntilIdle()
            expectNoEvents()
        }
        assertFalse(viewModel.removing.value)
        assertEquals(CloudSyncPhase.Syncing, viewModel.syncState.value.phase)
        fake.setState(CloudSyncState(phase = CloudSyncPhase.UpToDate))
        assertEquals(CloudSyncPhase.UpToDate, viewModel.syncState.value.phase)
        assertEquals(CloudGlobalCounts(), CloudDataSummary().global)
    }
}
