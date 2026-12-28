package com.gpo.yoin.ui.settings.service

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.source.plex.PlexPendingSignIn
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The account page's Plex half against a made-up plex.tv: a new account, and one signed in to again. */
@RunWith(RobolectricTestRunner::class)
class PlexSetupTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val profile = Profile("a", "plex", "mira", ProfileManager.STORE_MARKER_V1, createdAt = 0L)
    private val profiles = MutableStateFlow(emptyList<Profile>())
    private val profileManager = mockk<ProfileManager>(relaxed = true).also { manager ->
        every { manager.profiles } returns profiles
        every { manager.credentialsRevision } returns MutableStateFlow(0)
        every { manager.activeProfileId } returns MutableStateFlow(null)
        every { manager.decodeCredentials(profile) } returns server.credentials().copy(accountToken = "old", revoked = true)
        coEvery { manager.create(any(), any()) } returns profile
    }
    private val container = mockk<AppContainer>(relaxed = true).also { container ->
        every { container.profileManager } returns profileManager
        every { container.database.spotifyConfigDao().getConfig() } returns flowOf(null)
        every { container.spotifyClientIdFlow } returns MutableStateFlow("")
        every { container.spotifyProviderStatus } returns MutableStateFlow(SpotifyProviderStatus.Ready)
        every { container.profileAvatarStore.urls } returns MutableStateFlow(emptyMap())
        every { container.plexSessions } returns PlexSessions(server.http, scope, { null }, { _, _ -> }, {})
        every { container.plexPendingSignIn } returns PlexPendingSignIn(ApplicationProvider.getApplicationContext<Context>())
    }
    private var viewModel: ServiceSetupViewModel? = null

    private fun open(profileId: String? = null) =
        ServiceSetupViewModel(container, ServiceSetupRequest(SetupService.Plex, profileId), ioDispatcher = Dispatchers.IO)
            .also { viewModel = it }

    @After
    fun tearDown() {
        viewModel?.viewModelScope?.cancel()
        scope.cancel()
        server.close()
    }

    @Test
    fun should_makeTheAccount_when_signedInInTheBrowser() = runBlocking {
        val viewModel = open()

        viewModel.events.test(timeout = 20.seconds) {
            viewModel.startPlexSignIn()

            assertTrue((awaitItem() as ServiceSetupEvent.OpenPlexPage).url.startsWith("https://app.plex.tv/auth"))
            assertEquals(ServiceSetupEvent.PlexPageDone, awaitItem())
            assertEquals(ServiceSetupEvent.Done(activateProfileId = null), awaitItem())
        }
        coVerify { profileManager.create("Mira", server.credentials()) }
    }

    @Test
    fun should_renewTheSameAccount_when_reconnected() = runBlocking {
        profiles.value = listOf(profile)
        val viewModel = open(profileId = "a")
        withTimeout(20_000) { viewModel.uiState.first { it.plex.needsReconnect } }

        viewModel.events.test(timeout = 20.seconds) {
            viewModel.startPlexSignIn()
            while (awaitItem() !is ServiceSetupEvent.Done) Unit
        }

        coVerify { profileManager.update("a", "mira", match<ProfileCredentials.Plex> { !it.revoked && it.accountToken == "account-token-1" }) }
        coVerify(exactly = 0) { profileManager.create(any(), any()) }
    }
}
