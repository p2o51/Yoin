package com.gpo.yoin.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.integration.neodb.NeoDBOAuthResult
import com.gpo.yoin.data.integration.neodb.neoDbSignInInstance
import com.gpo.yoin.data.integration.neodb.NeoDbTokenStore
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.NeoDBConfig
import com.gpo.yoin.data.local.NeoDBConfigDao
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel internal constructor(
    private val geminiConfigDao: GeminiConfigDao,
    private val neoDbConfigDao: NeoDBConfigDao,
    private val profileManager: ProfileManager,
    streamCacheBytes: StateFlow<Long>,
    refreshStreamCacheBytes: () -> Unit,
    private val clearStreamCache: () -> Unit,
    private val neoDbTokenStore: NeoDbTokenStore,
    aiProviderPrefs: StateFlow<AiProviderPrefs>,
    profileAvatarUrls: StateFlow<Map<String, String>>,
    private val putProfileAvatar: (String, String?) -> Unit,
    spotifyProviderStatus: StateFlow<SpotifyProviderStatus>,
    private val observeLatestSpotoolfyBatchId: (String) -> Flow<String?>,
    private val removeProfile: suspend (String) -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    constructor(container: AppContainer) : this(
        geminiConfigDao = container.database.geminiConfigDao(),
        neoDbConfigDao = container.database.neoDbConfigDao(),
        profileManager = container.profileManager,
        streamCacheBytes = container.offlineDownloads.streamCacheBytes,
        refreshStreamCacheBytes = { container.offlineDownloads.refreshStreamCacheBytes() },
        clearStreamCache = { container.offlineDownloads.clearStreamCache() },
        neoDbTokenStore = container.neoDbTokenStore,
        aiProviderPrefs = container.aiProviderStore.prefs,
        profileAvatarUrls = container.profileAvatarStore.urls,
        putProfileAvatar = { profileId, url -> container.profileAvatarStore.put(profileId, url) },
        spotifyProviderStatus = container.spotifyProviderStatus,
        observeLatestSpotoolfyBatchId = { profileId ->
            container.spotoolfyImporter.observeLatestCommitted(profileId).map { it?.batchId }
        },
        removeProfile = { profileId -> removeProfileCard(container, profileId) },
    )

    // The stream cache songs fill as they play (500 MB, the least recently
    // played go first); read again each time Settings opens.
    private val cacheSizeFlow: StateFlow<Long> =
        streamCacheBytes.also { refreshStreamCacheBytes() }

    private val geminiConfigFlow: StateFlow<GeminiConfig> =
        geminiConfigDao.getConfig()
            .map {
                it?.copy(
                    targetLanguage = GeminiConfig.normalizeTargetLanguage(it.targetLanguage),
                ) ?: GeminiConfig()
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, GeminiConfig())

    /**
     * NeoDB 的 instance + token bundle。Instance 走 Room flow；token 走
     * [NeoDbTokenStore]（加密文件，不走备份）—— 文件 IO 没有 observable
     * 流，所以用 MutableStateFlow 在 save/clear 时显式刷。
     */
    private data class NeoDBSettingsBundle(
        val instance: String,
        val accessToken: String,
    )

    private val _neoDbTokenCache = MutableStateFlow(neoDbTokenStore.readToken().orEmpty())

    private val neoDbSettingsBundleFlow: StateFlow<NeoDBSettingsBundle> = combine(
        neoDbConfigDao.observe()
            .map { cfg -> cfg?.instance ?: NeoDBConfig.DEFAULT_INSTANCE },
        _neoDbTokenCache,
    ) { instance, token ->
        NeoDBSettingsBundle(instance = instance, accessToken = token)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        NeoDBSettingsBundle(NeoDBConfig.DEFAULT_INSTANCE, ""),
    )

    // Gemini key + NeoDB config 合并成一条 pair flow，腾出 combine 位子给
    // NeoDB section 而不用退到 Array 变长 combine。
    private data class MiscSettingsBundle(
        val geminiApiKey: String,
        val geminiTargetLanguage: String,
        val neoDb: NeoDBSettingsBundle,
        val aiPrefs: AiProviderPrefs,
    )

    private val miscSettingsBundleFlow: StateFlow<MiscSettingsBundle> = combine(
        geminiConfigFlow,
        neoDbSettingsBundleFlow,
        // The AI page writes these from its own ViewModel; the row's summary follows them live.
        aiProviderPrefs,
    ) { geminiConfig, neoDb, aiPrefs ->
        MiscSettingsBundle(
            geminiApiKey = aiPrefs.geminiKey,
            geminiTargetLanguage = GeminiConfig.normalizeTargetLanguage(geminiConfig.targetLanguage),
            neoDb = neoDb,
            aiPrefs = aiPrefs,
        )
    }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            MiscSettingsBundle(
                "",
                GeminiConfig.DEFAULT_TARGET_LANGUAGE,
                NeoDBSettingsBundle(NeoDBConfig.DEFAULT_INSTANCE, ""),
                aiProviderPrefs.value,
            ),
        )

    // Mapped off the main thread, as Home's cards are (profileCardsFlow): each
    // card reads its account's credentials, a file and a Keystore decrypt, and
    // a switch begun on this page changes them under its overlay.
    val uiState: StateFlow<SettingsUiState> = combine(
        // credentialsRevision, as in profileCardsFlow: a Spotify grant revoked under an unchanged
        // row has to bring the card's Reconnect up while this page is open.
        combine(
            profileManager.profiles,
            profileAvatarUrls,
            profileManager.credentialsRevision,
        ) { profiles, avatarUrls, _ -> profiles to avatarUrls },
        profileManager.activeProfileId,
        cacheSizeFlow,
        miscSettingsBundleFlow,
        // Runtime Spotify status drives the per-card badges (No Client ID,
        // Premium, ...).
        spotifyProviderStatus,
    ) { (profiles, avatarUrls), activeId, cacheSize, misc, spotifyStatus ->
        val resolvedActiveId = activeId ?: profiles.firstOrNull()?.id
        val avatarShapes = assignAvatarShapes(profiles.map { it.id to it.createdAt })
        SettingsUiState.Content(
            profileCards = profiles.map {
                it.toProfileCard(
                    profileManager = profileManager,
                    activeProfileId = resolvedActiveId,
                    spotifyStatus = spotifyStatus,
                    avatarShape = avatarShapes[it.id] ?: 0,
                ).copy(photoUrl = avatarUrls[it.id])
            }.tellingLibrariesApart(),
            activeProfileId = resolvedActiveId,
            canAddProfile = profiles.size < ProfileManager.MAX_PROFILES,
            cacheSizeBytes = cacheSize,
            geminiApiKey = misc.geminiApiKey,
            geminiTargetLanguage = misc.geminiTargetLanguage,
            aiPrefs = misc.aiPrefs,
            neoDbInstance = misc.neoDb.instance,
            neoDbAccessToken = misc.neoDb.accessToken,
        )
    }.flowOn(ioDispatcher).stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState.Loading)

    val switchingState: StateFlow<ProfileManager.SwitchState> = profileManager.switchingState

    /** The newest Spotoolfy import into the account in use; Settings › About reopens its recap (D15). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val spotoolfyRecapBatchId: StateFlow<String?> = profileManager.activeProfileId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else observeLatestSpotoolfyBatchId(id)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // Keep the account in use's Spotify picture fresh (it can change, and
        // accounts added before pictures were kept have none yet). Only the
        // active profile has a live, refreshing token to ask with.
        viewModelScope.launch {
            val source = profileManager.activeSource.first { it != null } as? SpotifyMusicSource
                ?: return@launch
            val profileId = profileManager.activeProfileId.value ?: return@launch
            runSuspendCatching { source.profilePictureUrl() }
                .onSuccess { url -> putProfileAvatar(profileId, url) }
        }
    }

    private val _providerPickerState = MutableStateFlow(ProviderPickerState())
    val providerPickerState: StateFlow<ProviderPickerState> = _providerPickerState.asStateFlow()

    private val _deleteConfirmState = MutableStateFlow<DeleteConfirmState>(DeleteConfirmState.Hidden)
    val deleteConfirmState: StateFlow<DeleteConfirmState> = _deleteConfirmState.asStateFlow()

    private val _events = MutableSharedFlow<SettingsOneShotEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SettingsOneShotEvent> = _events.asSharedFlow()

    fun switchToProfile(profileId: String) {
        if (profileManager.activeProfileId.value == profileId) return
        viewModelScope.launch {
            profileManager.switchTo(profileId)
        }
    }

    fun dismissSwitchError() {
        profileManager.acknowledgeSwitchError()
    }

    // Connecting / editing / reconnecting lives on the service setup page
    // (ServiceSetupViewModel); Settings only lists, switches and removes.

    fun showProviderPicker() {
        _providerPickerState.value = ProviderPickerState(visible = true)
    }

    fun hideProviderPicker() {
        _providerPickerState.value = ProviderPickerState(visible = false)
    }

    private fun emitEvent(event: SettingsOneShotEvent) {
        _events.tryEmit(event)
    }

    fun requestDeleteProfile(profileId: String) {
        viewModelScope.launch {
            val profile = profileManager.profiles.first().firstOrNull { it.id == profileId } ?: return@launch
            _deleteConfirmState.value = DeleteConfirmState.Confirming(
                profileId = profile.id,
                displayName = profile.displayName,
            )
        }
    }

    fun dismissDeleteConfirm() {
        _deleteConfirmState.value = DeleteConfirmState.Hidden
    }

    fun confirmDeleteProfile() {
        val pending = _deleteConfirmState.value as? DeleteConfirmState.Confirming ?: return
        _deleteConfirmState.value = DeleteConfirmState.Hidden
        viewModelScope.launch {
            try {
                removeProfile(pending.profileId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                emitEvent(SettingsOneShotEvent.ShowError(
                    error.message?.let { UiText.Raw(it) } ?: UiText.Res(R.string.player_dlna_stop_failed),
                ))
            }
        }
    }

    /**
     * 保存 NeoDB BYOK 配置。Instance 落 Room；token 走 [NeoDbTokenStore]
     * （加密文件，不进云备份）。
     *
     * instance 留空时回 [NeoDBConfig.DEFAULT_INSTANCE]，省得用户把默认
     * 实例不小心清掉。
     */
    fun saveNeoDbConfig(instance: String, accessToken: String) {
        viewModelScope.launch {
            val normalizedInstance = normalizeNeoDbInstance(instance) ?: return@launch
            val normalizedToken = accessToken.trim()
            neoDbConfigDao.upsert(
                NeoDBConfig(instance = normalizedInstance),
            )
            neoDbTokenStore.writeToken(normalizedToken)
            _neoDbTokenCache.value = normalizedToken
        }
    }

    /**
     * 先记住用户输入的 instance，再打开该实例的网页登录页。这里落到
     * NeoDB/Mastodon OAuth 授权页。成功后回调到 App，自动把 access
     * token 写回本地加密存储，不再需要手动复制粘贴。
     */
    fun openNeoDbSignIn(instance: String) {
        viewModelScope.launch {
            val normalizedInstance = normalizeNeoDbInstance(instance) ?: return@launch
            // Checked before it is stored, so an address the sign-in refuses leaves the account in use alone.
            if (neoDbSignInInstance(normalizedInstance) == null) {
                emitEvent(SettingsOneShotEvent.ShowError(UiText.Res(R.string.settings_neodb_invalid_url)))
                return@launch
            }
            neoDbConfigDao.upsert(NeoDBConfig(instance = normalizedInstance))
            emitEvent(SettingsOneShotEvent.LaunchNeoDbOAuth(normalizedInstance))
        }
    }

    fun commitNeoDbOAuth(result: NeoDBOAuthResult) {
        when (result) {
            NeoDBOAuthResult.Cancelled -> Unit
            is NeoDBOAuthResult.Failure ->
                emitEvent(SettingsOneShotEvent.ShowError(UiText.Raw(result.message)))
            is NeoDBOAuthResult.Success ->
                saveNeoDbConfig(result.instance, result.accessToken)
        }
    }

    /** 「登出 NeoDB」—— 清空 token 但保留 instance，省得用户下次登录又填一遍。 */
    fun clearNeoDbToken() {
        viewModelScope.launch {
            neoDbTokenStore.clear()
            _neoDbTokenCache.value = ""
        }
    }

    /**
     * Reads the NeoDB token again: the NeoDB page runs in its own Activity with its own
     * ViewModel, so Settings' row picks up a sign-in or sign-out made there when the page closes.
     */
    fun refreshNeoDbToken() {
        _neoDbTokenCache.value = neoDbTokenStore.readToken().orEmpty()
    }

    /** Empties the stream cache. Downloads stay: Settings › Downloads removes them. */
    fun clearCache() {
        clearStreamCache()
    }

    private fun normalizeNeoDbInstance(instance: String): String? {
        val raw = instance.trim().trimEnd('/')
            .takeIf(String::isNotEmpty)
            ?: NeoDBConfig.DEFAULT_INSTANCE
        val candidate = if ("://" in raw) raw else "https://$raw"
        val normalized = runCatching {
            val uri = URI(candidate)
            require(!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank())
            uri.resolve("/").toString().trimEnd('/')
        }.getOrNull()
        if (normalized == null) {
            emitEvent(SettingsOneShotEvent.ShowError(UiText.Res(R.string.settings_neodb_invalid_url)))
        }
        return normalized
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(container) as T
    }
}
