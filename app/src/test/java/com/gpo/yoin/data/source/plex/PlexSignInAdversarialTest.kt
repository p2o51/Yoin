package com.gpo.yoin.data.source.plex

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.source.plex.PlexSignIn.State
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.settings.service.ServiceSetupRequest
import com.gpo.yoin.ui.settings.service.ServiceSetupViewModel
import com.gpo.yoin.ui.settings.service.SetupService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Signing in with a server that refuses, and signing in again as somebody else. */
@RunWith(RobolectricTestRunner::class)
class PlexSignInAdversarialTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = PlexPendingSignIn(ApplicationProvider.getApplicationContext<Context>())

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    @Test
    fun should_letTheUserPickAnotherServer_when_oneRefusesItsToken() = runBlocking {
        server.servers = listOf(SERVER_ID to "Attic", "fedcba9876543210" to "Cellar")
        server.instead = { if (it.path == "/library/sections/all") MockResponse().setResponseCode(401) else null }
        val signIn = PlexSignIn(server.http.clients, pending, scope, { null }, {}, {}, { _, _ -> })
        signIn.start()
        withTimeout(10_000) { signIn.state.first { it is State.PickServer } }

        signIn.pickServer(SERVER_ID)

        val end = withTimeout(10_000) { signIn.state.first { it is State.Failed || (it is State.PickServer && it.problem != null) } }
        assertTrue("$end", end is State.PickServer)
    }
}
