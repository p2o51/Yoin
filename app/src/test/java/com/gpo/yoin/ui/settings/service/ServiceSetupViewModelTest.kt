package com.gpo.yoin.ui.settings.service

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileLimitReachedException
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.repository.SubsonicException
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The account page's Subsonic form as the page first gets it: an edit form
 * starts unloaded — the page keys its fields on that — and is filled with
 * the account's stored credentials once they are read (ACC-06: they were
 * readable, yet the page opened empty with Save off).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ServiceSetupViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val profile = Profile(
        id = "a",
        provider = "subsonic",
        displayName = "qa @ 127.0.0.1",
        credentialsJson = ProfileManager.STORE_MARKER_V1,
        createdAt = 0L
    )
    private val stored = ProfileCredentials.Subsonic(
        serverUrl = "http://127.0.0.1:4933",
        username = "qa",
        password = "pw"
    )
    private val profileManager = mockk<ProfileManager>().also { manager ->
        every { manager.profiles } returns MutableStateFlow(listOf(profile))
        every { manager.decodeCredentials(profile) } returns stored
    }
    private val container = mockk<AppContainer>().also { container ->
        every { container.profileManager } returns profileManager
        every { container.database.spotifyConfigDao().getConfig() } returns flowOf(null)
        every { container.spotifyClientIdFlow } returns MutableStateFlow("")
        every { container.spotifyProviderStatus } returns MutableStateFlow(SpotifyProviderStatus.Ready)
        every { container.profileAvatarStore.urls } returns MutableStateFlow(emptyMap())
    }

    private val viewModels = mutableListOf<ServiceSetupViewModel>()

    // The test's own dispatcher for the credentials' reads, and every page's
    // work stopped with its test: nothing left on a real pool to touch Main
    // once the next test has it (it would fail there, not here).
    private fun viewModel(
        request: ServiceSetupRequest,
        // The server a Test asks; a test that doesn't press Test has none.
        probeSubsonic: suspend (ProfileCredentials.Subsonic) -> String? = { error("no server in this test") }
    ) = ServiceSetupViewModel(
        container,
        request,
        ioDispatcher = mainDispatcherRule.dispatcher,
        probeSubsonic = probeSubsonic
    ).also(viewModels::add)

    @After
    fun clearViewModels() {
        viewModels.forEach { it.viewModelScope.cancel() }
    }

    @Test
    fun should_startUnloadedThenCarryTheStoredCredentials_when_managingASubsonicAccount() = runTest {
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic, profileId = "a"))

        // The page's first frame: not loaded yet (not a loaded, empty form).
        assertFalse(viewModel.uiState.value.subsonic.loaded)

        val form = viewModel.uiState.first { it.subsonic.loaded }.subsonic
        assertEquals("http://127.0.0.1:4933", form.initialUrl)
        assertEquals("qa", form.initialUsername)
        assertEquals("pw", form.initialPassword)
        assertFalse(form.credentialsMissing)
    }

    @Test
    fun should_sayThePasswordIsMissing_when_theStoredCredentialsCannotBeRead() = runTest {
        every { profileManager.decodeCredentials(profile) } returns null
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic, profileId = "a"))

        val form = viewModel.uiState.first { it.subsonic.loaded }.subsonic

        assertTrue(form.credentialsMissing)
        assertEquals("", form.initialPassword)
    }

    @Test
    fun should_startLoadedAndEmpty_when_addingASubsonicAccount() = runTest {
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic))

        val form = viewModel.uiState.value.subsonic
        assertTrue(form.loaded)
        assertEquals("", form.initialUrl)
        assertEquals("", form.initialUsername)
    }

    // "music.home:4533" used to pass Save: the account was written, then building its source
    // threw on the address, leaving a saved account that could not connect.
    @Test
    fun should_refuseToSaveAndWriteNoAccount_when_theAddressIsNotAnHttpUrl() = runTest {
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic))

        viewModel.saveSubsonicProfile("music.home:4533", "qa", "pw")

        val form = viewModel.uiState.first { it.subsonic.addressError != null }.subsonic
        assertEquals(UiText.Res(R.string.settings_setup_check_address), form.addressError)
        coVerify(exactly = 0) { profileManager.create(any(), any()) }
    }

    @Test
    fun should_sayTheAddressIsInvalidUnderTheAddressAndClearIt_when_theAddressIsEdited() = runTest {
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic))

        viewModel.testSubsonicConnection("music.home:4533", "qa", "pw")
        val failed = viewModel.uiState.first { it.subsonic.addressError != null }.subsonic
        assertEquals(UiText.Res(R.string.settings_setup_check_address), failed.addressError)
        // Not in the status line under the password.
        assertEquals(SubsonicStatus.Idle, failed.status)

        viewModel.onSubsonicAddressChanged()

        assertEquals(null, viewModel.uiState.first { it.subsonic.addressError == null }.subsonic.addressError)
    }

    @Test
    fun should_passTheAddressOnToSave_when_itIsAnHttpUrlWithAPort() = runTest {
        // Where Save ends is not this test's subject: stop it at the account limit.
        coEvery { profileManager.create(any(), any()) } throws ProfileLimitReachedException(1)
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic))

        viewModel.saveSubsonicProfile("http://music.home:4533/", "qa", "pw")
        viewModel.uiState.first { it.subsonic.status is SubsonicStatus.Failed }

        coVerify(exactly = 1) {
            profileManager.create(any(), ProfileCredentials.Subsonic("http://music.home:4533", "qa", "pw"))
        }
    }

    // The account page names the server next to its status (iOS: Server, "Navidrome 0.64").
    @Test
    fun should_nameTheServer_when_theConnectionTestIsAnswered() = runTest {
        val asked = mutableListOf<ProfileCredentials.Subsonic>()
        val answer = CompletableDeferred<String?>()
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic)) { credentials ->
            asked += credentials
            answer.await()
        }

        viewModel.uiState.map { it.subsonic }.distinctUntilChanged().test {
            assertEquals(SubsonicStatus.Idle, awaitItem().status)

            viewModel.testSubsonicConnection(" http://music.home:4533/ ", " qa ", "pw")
            val testing = awaitItem()
            assertEquals(SubsonicStatus.Testing, testing.status)
            assertTrue(testing.isBusy)

            answer.complete("Navidrome 0.64.2")
            val reached = awaitItem()
            assertEquals(SubsonicStatus.Reachable(server = "Navidrome 0.64.2"), reached.status)
            assertFalse(reached.isBusy)
        }
        // One ping, with the form as Save would store it.
        assertEquals(listOf(ProfileCredentials.Subsonic("http://music.home:4533", "qa", "pw")), asked)
    }

    @Test
    fun should_sayTheServerWasFoundWithoutAName_when_aPlainSubsonicServerAnswers() = runTest {
        val answer = CompletableDeferred<String?>()
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic)) { answer.await() }

        viewModel.uiState.map { it.subsonic.status }.distinctUntilChanged().test {
            assertEquals(SubsonicStatus.Idle, awaitItem())
            viewModel.testSubsonicConnection("http://music.home:4533", "qa", "pw")
            assertEquals(SubsonicStatus.Testing, awaitItem())
            answer.complete(null)
            assertEquals(SubsonicStatus.Reachable(server = null), awaitItem())
        }
    }

    @Test
    fun should_sayWhyAndNameNoServer_when_theServerRefusesTheTest() = runTest {
        val answer = CompletableDeferred<String?>()
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic)) { answer.await() }

        viewModel.uiState.map { it.subsonic.status }.distinctUntilChanged().test {
            assertEquals(SubsonicStatus.Idle, awaitItem())
            viewModel.testSubsonicConnection("http://music.home:4533", "qa", "pw")
            assertEquals(SubsonicStatus.Testing, awaitItem())
            answer.completeExceptionally(SubsonicException(code = 40, message = "Wrong username or password"))
            assertEquals(SubsonicStatus.Failed(UiText.Raw("Wrong username or password")), awaitItem())
        }
    }

    @Test
    fun should_askForTheRoot_when_theServersRootIsNotTrusted() = runTest {
        val viewModel = viewModel(ServiceSetupRequest(SetupService.Subsonic)) {
            val path = CertPathValidatorException("Trust anchor for certification path not found.")
            throw SSLHandshakeException(path.toString()).apply { initCause(CertificateException(path)) }
        }

        viewModel.testSubsonicConnection("https://music.home:4533", "qa", "pw")

        val failed = viewModel.uiState.first { it.subsonic.status is SubsonicStatus.Failed }.subsonic.status
        assertEquals(SubsonicStatus.Failed(UiText.Res(R.string.cmp_error_untrusted_root)), failed)
    }
}
