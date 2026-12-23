package com.gpo.yoin.ui.settings

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.integration.neodb.NeoDBOAuthResult
import com.gpo.yoin.data.integration.neodb.NeoDbTokenStore
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.NeoDBConfig
import com.gpo.yoin.data.local.NeoDBConfigDao
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.InMemoryCredentialsCipher
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeGeminiConfigDao(initial: GeminiConfig? = null) : GeminiConfigDao {
        val state = MutableStateFlow(initial)
        override fun getConfig(): Flow<GeminiConfig?> = state
        override suspend fun upsert(config: GeminiConfig) {
            state.value = config
        }
    }

    private class FakeNeoDbConfigDao(initial: NeoDBConfig? = null) : NeoDBConfigDao {
        val state = MutableStateFlow(initial)
        val upserts = mutableListOf<NeoDBConfig>()
        override fun observe(): Flow<NeoDBConfig?> = state
        override suspend fun get(): NeoDBConfig? = state.value
        override suspend fun upsert(config: NeoDBConfig) {
            upserts += config
            state.value = config
        }

        override suspend fun clear() {
            state.value = null
        }
    }

    private class Harness(
        tempFolder: TemporaryFolder,
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        val geminiDao = FakeGeminiConfigDao()
        val neoDbDao = FakeNeoDbConfigDao()
        val profilesFlow = MutableStateFlow<List<Profile>>(emptyList())
        val activeProfileIdFlow = MutableStateFlow<String?>(null)
        val activeSourceFlow = MutableStateFlow<MusicSource?>(null)
        val credentialsRevisionFlow = MutableStateFlow(0)
        val switchingStateFlow = MutableStateFlow<ProfileManager.SwitchState>(ProfileManager.SwitchState.Idle)
        val streamCacheBytesFlow = MutableStateFlow(4_096L)
        val aiPrefsFlow = MutableStateFlow(AiProviderPrefs())
        val avatarUrlsFlow = MutableStateFlow<Map<String, String>>(emptyMap())
        val spotifyStatusFlow = MutableStateFlow<SpotifyProviderStatus>(SpotifyProviderStatus.Ready)
        val decodedCredentials = mutableMapOf<String, ProfileCredentials?>()
        val removedProfileIds = mutableListOf<String>()
        val latestBatches = mutableMapOf<String, MutableStateFlow<String?>>()
        var removeFailure: Exception? = null
        var refreshCacheCalls = 0
        var clearCacheCalls = 0
        val tokenStore = NeoDbTokenStore(InMemoryCredentialsCipher(), tempFolder.newFolder())

        val profileManager: ProfileManager = mockk(relaxed = true) {
            every { profiles } returns profilesFlow
            every { activeProfileId } returns activeProfileIdFlow
            every { activeSource } returns activeSourceFlow
            every { credentialsRevision } returns credentialsRevisionFlow
            every { switchingState } returns switchingStateFlow
            every { decodeCredentials(any()) } answers {
                val profile = firstArg<Profile>()
                decodedCredentials[profile.id]
            }
            coEvery { switchTo(any()) } returns Unit
        }

        fun createViewModel(): SettingsViewModel = SettingsViewModel(
            geminiConfigDao = geminiDao,
            neoDbConfigDao = neoDbDao,
            profileManager = profileManager,
            streamCacheBytes = streamCacheBytesFlow,
            refreshStreamCacheBytes = { refreshCacheCalls++ },
            clearStreamCache = { clearCacheCalls++ },
            neoDbTokenStore = tokenStore,
            aiProviderPrefs = aiPrefsFlow,
            profileAvatarUrls = avatarUrlsFlow,
            putProfileAvatar = { id, url ->
                if (url != null) avatarUrlsFlow.value = avatarUrlsFlow.value + (id to url)
            },
            spotifyProviderStatus = spotifyStatusFlow,
            observeLatestSpotoolfyBatchId = { id ->
                latestBatches.getOrPut(id) { MutableStateFlow(null) }
            },
            removeProfile = { id ->
                removeFailure?.let { throw it }
                removedProfileIds += id
            },
            ioDispatcher = ioDispatcher,
        )
    }

    private fun harness() = Harness(tempFolder, mainDispatcherRule.dispatcher)

    @Test
    fun should_gateCanAddProfileAtMaxProfiles_when_profilesReachLimit() = runTest {
        val h = harness()
        val initialProfiles = (1 until ProfileManager.MAX_PROFILES).map { i ->
            testProfile(id = "p$i", displayName = "Server $i", createdAt = i.toLong()).also {
                h.decodedCredentials[it.id] = ProfileCredentials.Subsonic("https://s$i.example", "user$i", "pw")
            }
        }
        h.profilesFlow.value = initialProfiles
        h.activeProfileIdFlow.value = "p1"

        val viewModel = h.createViewModel()
        advanceUntilIdle()

        val beforeLimit = viewModel.uiState.value as SettingsUiState.Content
        assertTrue(beforeLimit.canAddProfile)
        assertEquals(ProfileManager.MAX_PROFILES - 1, beforeLimit.profileCards.size)
        assertEquals(1, h.refreshCacheCalls)

        val extra = testProfile(id = "p-max", displayName = "Max", createdAt = 99L).also {
            h.decodedCredentials[it.id] = ProfileCredentials.Subsonic("https://max.example", "max", "pw")
        }
        h.profilesFlow.value = initialProfiles + extra
        advanceUntilIdle()

        val atLimit = viewModel.uiState.value as SettingsUiState.Content
        assertFalse(atLimit.canAddProfile)
        assertEquals(ProfileManager.MAX_PROFILES, atLimit.profileCards.size)
    }

    @Test
    fun should_switchOnlyToInactiveProfileAndAcknowledgeErrors_when_requested() = runTest {
        val h = harness()
        h.profilesFlow.value = listOf(testProfile(id = "p1"), testProfile(id = "p2"))
        h.activeProfileIdFlow.value = "p1"
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.switchToProfile("p1")
        advanceUntilIdle()
        coVerify(exactly = 0) { h.profileManager.switchTo("p1") }

        viewModel.switchToProfile("p2")
        advanceUntilIdle()
        coVerify(exactly = 1) { h.profileManager.switchTo("p2") }

        viewModel.dismissSwitchError()
        verify(exactly = 1) { h.profileManager.acknowledgeSwitchError() }
    }

    @Test
    fun should_confirmAndDeleteProfile_when_deleteFlowCompletes() = runTest {
        val h = harness()
        val p1 = testProfile(id = "p1", displayName = "Home Navidrome")
        h.profilesFlow.value = listOf(p1)
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.deleteConfirmState.test {
            assertEquals(DeleteConfirmState.Hidden, awaitItem())

            viewModel.requestDeleteProfile("unknown")
            advanceUntilIdle()
            expectNoEvents()

            viewModel.requestDeleteProfile("p1")
            assertEquals(DeleteConfirmState.Confirming("p1", "Home Navidrome"), awaitItem())

            viewModel.dismissDeleteConfirm()
            assertEquals(DeleteConfirmState.Hidden, awaitItem())

            viewModel.requestDeleteProfile("p1")
            assertEquals(DeleteConfirmState.Confirming("p1", "Home Navidrome"), awaitItem())

            viewModel.confirmDeleteProfile()
            assertEquals(DeleteConfirmState.Hidden, awaitItem())
        }
        advanceUntilIdle()
        assertEquals(listOf("p1"), h.removedProfileIds)
    }

    @Test
    fun should_emitErrorEvent_when_profileRemovalThrows() = runTest {
        val h = harness()
        h.profilesFlow.value = listOf(testProfile(id = "p1", displayName = "Broken"))
        h.removeFailure = IllegalStateException("disk locked")
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.requestDeleteProfile("p1")
            advanceUntilIdle()
            viewModel.confirmDeleteProfile()
            assertEquals(SettingsOneShotEvent.ShowError(UiText.Raw("disk locked")), awaitItem())
        }
    }

    @Test
    fun should_normalizeNeoDbUrlsAndPersistToken_when_savingAndClearingConfig() = runTest {
        val h = harness()
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.saveNeoDbConfig(instance = "  neodb.social/  ", accessToken = "  tok-123  ")
        advanceUntilIdle()

        assertEquals(NeoDBConfig(instance = "https://neodb.social"), h.neoDbDao.state.value)
        assertEquals("tok-123", h.tokenStore.readToken())
        val saved = viewModel.uiState.value as SettingsUiState.Content
        assertEquals("https://neodb.social", saved.neoDbInstance)
        assertEquals("tok-123", saved.neoDbAccessToken)

        // Blank instance falls back to the default NeoDB host.
        viewModel.saveNeoDbConfig(instance = "   ", accessToken = "tok-456")
        advanceUntilIdle()
        assertEquals(NeoDBConfig.DEFAULT_INSTANCE, h.neoDbDao.state.value?.instance)

        // Clearing token wipes the secret while keeping the configured instance.
        viewModel.clearNeoDbToken()
        advanceUntilIdle()
        assertEquals(null, h.tokenStore.readToken())
        val cleared = viewModel.uiState.value as SettingsUiState.Content
        assertEquals("", cleared.neoDbAccessToken)
        assertEquals(NeoDBConfig.DEFAULT_INSTANCE, cleared.neoDbInstance)

        // Refresh picks up a token written by another Activity.
        h.tokenStore.writeToken("external-token")
        viewModel.refreshNeoDbToken()
        advanceUntilIdle()
        assertEquals("external-token", (viewModel.uiState.value as SettingsUiState.Content).neoDbAccessToken)
    }

    @Test
    fun should_rejectInvalidNeoDbUrl_when_savingOrOpeningSignIn() = runTest {
        val h = harness()
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.saveNeoDbConfig("https://bad host/path", "secret")
            assertEquals(
                SettingsOneShotEvent.ShowError(UiText.Res(R.string.settings_neodb_invalid_url)),
                awaitItem(),
            )
            viewModel.openNeoDbSignIn("://missing-scheme")
            assertEquals(
                SettingsOneShotEvent.ShowError(UiText.Res(R.string.settings_neodb_invalid_url)),
                awaitItem(),
            )
            // The browser sign-in is https only, and a refused address isn't stored over the one in use.
            viewModel.openNeoDbSignIn("http://books.example.org")
            assertEquals(
                SettingsOneShotEvent.ShowError(UiText.Res(R.string.settings_neodb_invalid_url)),
                awaitItem(),
            )
        }
        assertTrue(h.neoDbDao.upserts.isEmpty())
        assertEquals(null, h.tokenStore.readToken())
    }

    @Test
    fun should_launchAndCommitNeoDbOAuth_when_signInFlowRuns() = runTest {
        val h = harness()
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.openNeoDbSignIn("books.example.org/subpath")
            assertEquals(
                SettingsOneShotEvent.LaunchNeoDbOAuth("https://books.example.org"),
                awaitItem(),
            )

            viewModel.commitNeoDbOAuth(NeoDBOAuthResult.Cancelled)
            expectNoEvents()

            viewModel.commitNeoDbOAuth(NeoDBOAuthResult.Failure("denied"))
            assertEquals(SettingsOneShotEvent.ShowError(UiText.Raw("denied")), awaitItem())

            viewModel.commitNeoDbOAuth(
                NeoDBOAuthResult.Success(
                    instance = "https://books.example.org/",
                    accessToken = "oauth-tok",
                ),
            )
            advanceUntilIdle()
            expectNoEvents()
        }

        assertEquals("https://books.example.org", h.neoDbDao.state.value?.instance)
        assertEquals("oauth-tok", h.tokenStore.readToken())
    }

    @Test
    fun should_toggleProviderPickerClearCacheAndTrackSpotoolfyBatch_when_invoked() = runTest {
        val h = harness()
        h.profilesFlow.value = listOf(testProfile(id = "p-sp", provider = MediaId.PROVIDER_SPOTIFY))
        h.latestBatches["p-sp"] = MutableStateFlow("batch-42")
        h.activeProfileIdFlow.value = "p-sp"
        val viewModel = h.createViewModel()
        advanceUntilIdle()

        viewModel.showProviderPicker()
        assertTrue(viewModel.providerPickerState.value.visible)
        viewModel.hideProviderPicker()
        assertFalse(viewModel.providerPickerState.value.visible)

        viewModel.clearCache()
        assertEquals(1, h.clearCacheCalls)

        assertEquals("batch-42", viewModel.spotoolfyRecapBatchId.value)
        h.activeProfileIdFlow.value = null
        advanceUntilIdle()
        assertEquals(null, viewModel.spotoolfyRecapBatchId.value)
    }
}
