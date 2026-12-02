package com.gpo.yoin.ui.settings.sync

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import androidx.activity.result.contract.ActivityResultContracts
import app.cash.turbine.test
import com.gpo.yoin.data.sync.CloudSyncController
import com.gpo.yoin.data.sync.CloudSyncPhase
import com.gpo.yoin.data.sync.TurnOnStep
import com.gpo.yoin.data.sync.auth.GoogleAccountPick
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncViewModelTest {

    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val fake = FakeCloudSyncController()
    private val viewModel = CloudSyncViewModel(fake, testScope)

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_passControllerStateThrough_when_controllerChanges() {
        fake.setState(CloudSyncSamples.needsReauth(now = 0L))
        assertEquals(CloudSyncPhase.NeedsReauth, viewModel.state.value.phase)
    }

    @Test
    fun should_turnOnQuietly_when_controllerStarts() = runTest {
        viewModel.events.test {
            viewModel.turnOn()
            expectNoEvents()
        }
        assertEquals(listOf("beginTurnOn"), fake.calls)
        assertFalse(viewModel.turningOn.value)
        assertTrue(viewModel.state.value.enabled)
    }

    @Test
    fun should_askForTheAccountFirst_when_theSignInSheetIsConfigured() = runTest {
        val vm = CloudSyncViewModel(fake, testScope, accountPickerEnabled = true)
        vm.events.test {
            vm.turnOn()
            assertEquals(CloudSyncEvent.PickAccount, awaitItem())
            assertTrue(vm.turningOn.value)
            vm.onAccountPicked(GoogleAccountPick.Picked("listener@gmail.com"))
            expectNoEvents()
        }
        assertEquals(listOf("beginTurnOn(listener@gmail.com)"), fake.calls)
        assertFalse(vm.turningOn.value)
    }

    @Test
    fun should_stopQuietly_when_theAccountSheetIsClosed() = runTest {
        val vm = CloudSyncViewModel(fake, testScope, accountPickerEnabled = true)
        vm.events.test {
            vm.turnOn()
            awaitItem()
            vm.onAccountPicked(GoogleAccountPick.Canceled)
            expectNoEvents()
        }
        assertEquals(emptyList<String>(), fake.calls)
        assertFalse(vm.turningOn.value)
    }

    @Test
    fun should_fallBackToGooglesChooser_when_theAccountSheetIsUnavailable() = runTest {
        val vm = CloudSyncViewModel(fake, testScope, accountPickerEnabled = true)
        vm.turnOn()
        vm.onAccountPicked(GoogleAccountPick.Unavailable)
        assertEquals(listOf("beginTurnOn"), fake.calls)
    }

    @Test
    fun should_showMessage_when_turnOnFails() = runTest {
        fake.beginTurnOnResult = TurnOnStep.Failed("Couldn't reach Google")
        viewModel.events.test {
            viewModel.turnOn()
            assertEquals(CloudSyncEvent.ShowMessage("Couldn't reach Google"), awaitItem())
        }
        assertFalse(viewModel.turningOn.value)
    }

    @Test
    fun should_sayNothing_when_userCancelsTheGoogleSheet() = runTest {
        fake.completeTurnOnResult = TurnOnStep.Canceled
        viewModel.events.test {
            viewModel.onConsentResult(resultCode = 0, data = null)
            expectNoEvents()
        }
        assertEquals(listOf("completeTurnOn(0)"), fake.calls)
        assertFalse(viewModel.turningOn.value)
        assertFalse(viewModel.state.value.enabled)
    }

    @Test
    fun should_reportFailure_when_deleteCloudDataFails() = runTest {
        fake.setState(CloudSyncSamples.upToDate(now = 0L))
        fake.deleteCloudDataResult = Result.failure(IllegalStateException("offline"))
        viewModel.events.test {
            viewModel.deleteCloudData()
            val event = awaitItem() as CloudSyncEvent.ShowMessage
            assertTrue(event.message.startsWith("Couldn't delete"))
        }
        assertEquals(listOf("deleteCloudData"), fake.calls)
        assertFalse(viewModel.deleting.value)
        assertTrue(viewModel.state.value.enabled)
    }

    @Test
    fun should_forwardActions_when_called() {
        viewModel.resolveReview(true)
        viewModel.startSyncingAccount("p3")
        viewModel.linkAccount("p3", "a-7f3c")
        viewModel.keepAccountAsBefore("p1")
        viewModel.startFreshAccount("p1")
        viewModel.removeDevice("d-phone")
        viewModel.uploadAgain()
        viewModel.turnOff()
        assertEquals(
            listOf(
                "resolveReview(true)",
                "startSyncingAccount(p3)",
                "linkAccount(p3,a-7f3c)",
                "keepAccountAsBefore(p1)",
                "startFreshAccount(p1)",
                "removeDevice(d-phone)",
                "uploadAgain",
                "turnOff",
            ),
            fake.calls,
        )
    }

    @Test
    fun should_syncOnlyWhenEnabled_when_anAccountIsAdded() {
        viewModel.onAccountAdded()
        assertTrue(fake.calls.isEmpty())
        fake.setState(CloudSyncSamples.upToDate(now = 0L))
        viewModel.onAccountAdded()
        assertEquals(listOf("syncNow"), fake.calls)
    }

    @Test
    fun should_deliverConsentLaunch_when_thePageStartsCollectingLater() = runTest {
        val sender = mockk<IntentSender>()
        fake.beginTurnOnResult = TurnOnStep.NeedsConsent(sender)

        // Nobody collects yet: the Activity is being recreated, or in the background.
        viewModel.turnOn()

        viewModel.events.test {
            assertEquals(CloudSyncEvent.LaunchConsent(sender), awaitItem())
        }
        assertTrue(viewModel.turningOn.value)
    }

    @Test
    fun should_showMessage_when_theConsentSheetCouldNotBeSent() = runTest {
        fake.completeTurnOnResult = TurnOnStep.Canceled
        val data = mockk<Intent> {
            every { hasExtra(any()) } returns false
            every {
                hasExtra(ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION)
            } returns true
        }

        viewModel.events.test {
            viewModel.onConsentResult(Activity.RESULT_CANCELED, data)
            assertTrue(awaitItem() is CloudSyncEvent.ShowMessage)
        }
        assertEquals(listOf("completeTurnOn(${Activity.RESULT_CANCELED})"), fake.calls)
        assertFalse(viewModel.turningOn.value)
    }

    @Test
    fun should_showGenericMessage_when_theControllerThrows() = runTest {
        val throwing = object : CloudSyncController by fake {
            override suspend fun beginTurnOn(accountEmail: String?): TurnOnStep = throw IOException("GET /drive/v3?access_token=secret")
        }
        val vm = CloudSyncViewModel(throwing, testScope)

        vm.events.test {
            vm.turnOn()
            val message = (awaitItem() as CloudSyncEvent.ShowMessage).message
            assertFalse(message.contains("secret"))
            assertEquals("Couldn't reach Google. Try again in a moment.", message)
        }
        assertFalse(vm.turningOn.value)
    }

    @Test
    fun should_tellTheResult_when_anAccountIsRemovedFromTheCloud() = runTest {
        fake.setState(CloudSyncSamples.proto(0L))
        viewModel.events.test {
            viewModel.removeFromCloud("sp-old", "mika.old")
            assertEquals(CloudSyncEvent.ShowMessage("Removed mika.old"), awaitItem())
        }
        assertTrue("removeAccountFromCloud(sp-old)" in fake.calls)
        assertTrue(viewModel.state.value.cloudOnlyAccounts.none { it.syncProfileId == "sp-old" })
        assertTrue(viewModel.removing.value.isEmpty())
    }

    @Test
    fun should_sayItFailed_when_removingFromTheCloudFails() = runTest {
        fake.removeAccountResult = Result.failure(IOException("offline"))
        viewModel.events.test {
            viewModel.removeFromCloud("sp-old", "mika.old")
            assertEquals(CloudSyncEvent.ShowMessage("Couldn't remove mika.old"), awaitItem())
        }
    }

    @Test
    fun should_resumeSyncing_when_anAccountRemovedFromTheCloudIsResumed() = runTest {
        fake.setState(CloudSyncSamples.proto(0L))
        viewModel.events.test {
            viewModel.resumeAccountSync("old")
            assertEquals(CloudSyncEvent.ShowMessage("Syncing resumed"), awaitItem())
        }
        assertEquals(com.gpo.yoin.data.sync.SyncAccountStatus.Syncing, viewModel.state.value.accounts.first { it.localProfileId == "old" }.status)
    }

    @Test
    fun should_startFreshThenOpenTheTransfer_when_movingThePreviousAccountsMemories() = runTest {
        fake.setState(CloudSyncSamples.accountChanged(0L))
        viewModel.events.test {
            viewModel.transferFromPreviousAccount("p1")
            assertEquals(
                CloudSyncEvent.OpenTransfer(
                    TransferArgs(sourceCloudScope = "s-9a8b7c", targetProfileId = "p1", sourceProvider = "subsonic"),
                ),
                awaitItem(),
            )
        }
        assertEquals(listOf("startFreshAccount(p1)"), fake.calls)
        assertEquals(null, viewModel.preparingTransfer.value)
    }

    @Test
    fun should_readTheCloudCountsAndFiles_when_refreshed() {
        fake.setState(CloudSyncSamples.proto(0L))
        viewModel.refreshCloudData()
        assertEquals(212, viewModel.summary.value?.scopes?.get("sp-old")?.notes)
        assertEquals(3, viewModel.files.value?.size)
    }

    @Test
    fun should_notOpenTheTransfer_when_theProfileDoesntSyncAsTheNewAccount() = runTest {
        fake.setState(CloudSyncSamples.accountChanged(0L))
        fake.startFreshStatus = com.gpo.yoin.data.sync.SyncAccountStatus.NeedsReconnect
        viewModel.events.test {
            viewModel.transferFromPreviousAccount("p1")
            assertEquals(CloudSyncEvent.ShowMessage("Couldn't switch to the new account yet"), awaitItem())
        }
        assertEquals(null, viewModel.preparingTransfer.value)
    }
}
