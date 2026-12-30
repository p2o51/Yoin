package com.gpo.yoin.ui.settings.applemusic

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.apple.android.sdk.authentication.AuthenticationFactory
import com.apple.android.sdk.authentication.TokenError
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicValidationAccount
import com.gpo.yoin.data.remote.applemusic.YoinTokenService
import com.gpo.yoin.player.applemusic.AppleMusicValidationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl

class AppleMusicValidationViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as YoinApplication).container
    private val manager = container.profileManager
    private val tokens = container.appleMusicDeveloperTokens
    private val auth = AuthenticationFactory.createAuthenticationManager(application)
    private var profileId: String? = null
    private var initialized = false
    private var pendingEndpoint: String? = null
    private val mutableState = MutableStateFlow(AppleMusicValidationUiState(busy = true))
    val state = mutableState.asStateFlow()
    private val authIntents = Channel<Intent>(Channel.BUFFERED)
    val authorization = authIntents.receiveAsFlow()
    private val savedProfiles = Channel<String>(Channel.BUFFERED)
    val saved = savedProfiles.receiveAsFlow()
    private val regionStore = container.appleMusicNameRegionStore
    private val nameRegionProfileId = MutableStateFlow<String?>(null)

    /** This account's name region ([AppleMusicNameRegionGroup]); the default until the account exists. */
    val nameRegion: StateFlow<AppleMusicNameRegion> =
        combine(nameRegionProfileId, regionStore.regions) { id, regions ->
            id?.let { regions[it] } ?: AppleMusicNameRegion.Default
        }.stateIn(viewModelScope, SharingStarted.Eagerly, AppleMusicNameRegion.Default)

    /**
     * Keeps [region] for this account. Pages already read carry the old names, so they are forgotten and
     * every screen reads its content again, as after the account's connection changes.
     */
    fun setNameRegion(region: AppleMusicNameRegion) {
        val id = profileId ?: return
        if (regionStore.get(id) == region) return
        regionStore.put(id, region)
        viewModelScope.launch {
            container.repository.forgetDetails(id)
            container.librarySnapshotStore.forget(id)
            container.notifyMusicConfigurationChanged()
        }
    }

    fun initialize(targetProfileId: String?) {
        if (initialized) return
        initialized = true
        profileId = targetProfileId
        nameRegionProfileId.value = targetProfileId
        viewModelScope.launch {
            try {
                val profile = manager.profiles.first().firstOrNull { it.id == targetProfileId }
                val credentials = profile?.let(
                    manager::decodeCredentials
                ) as? com.gpo.yoin.data.profile.ProfileCredentials.AppleMusic
                mutableState.value = AppleMusicValidationUiState(
                    endpoint = credentials?.endpoint?.let(YoinTokenService::current).orEmpty(), connected = credentials != null,
                    status = if (credentials != null) {
                        UiText.Res(R.string.settings_apple_status_connected_profiles)
                    } else {
                        UiText.Res(R.string.settings_apple_status_need_service)
                    },
                    retryable = false,
                )
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    fun connect(endpoint: String) = launchOperation {
        if (pendingEndpoint != null) return@launchOperation
        val url = endpoint.trim().toHttpUrl()
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        // Apple's sign-in takes the user a while: a token kept from before needs time left for it.
        val developerToken = tokens.forEndpoint(url.toString()).token(SIGN_IN_TOKEN_MIN_VALIDITY_S)
        val service = YoinTokenService.current(url.toString())
        pendingEndpoint = service
        mutableState.update {
            it.copy(
                endpoint = service,
                status = UiText.Res(R.string.settings_apple_status_authorize),
                retryable = false,
            )
        }
        authIntents.send(
            auth.createIntentBuilder(developerToken).setHideStartScreen(false)
                .setStartScreenMessage(getApplication<Application>().getString(R.string.settings_apple_auth_start))
                .build(),
        )
    }

    fun authorizationResult(data: Intent?) = launchOperation {
        val endpoint = pendingEndpoint ?: error("Authorization session expired")
        pendingEndpoint = null
        if (data == null) {
            mutableState.update {
                it.copy(status = UiText.Res(R.string.settings_apple_status_failed), retryable = true)
            }
            return@launchOperation
        }
        val result = auth.handleTokenResult(data)
        if (result.isError) {
            val message = when (result.error) {
                TokenError.USER_CANCELLED -> UiText.Res(R.string.settings_apple_status_cancelled)
                TokenError.NO_SUBSCRIPTION, TokenError.SUBSCRIPTION_EXPIRED ->
                    UiText.Res(R.string.settings_apple_status_subscription)
                else -> UiText.Res(R.string.settings_apple_status_auth_failed)
            }
            mutableState.update { it.copy(status = message, retryable = true) }
            return@launchOperation
        }
        val token = requireNotNull(result.musicUserToken?.takeIf { it.isNotBlank() })
        val candidate = AppleMusicValidationAccount(endpoint, token)
        val storefront = api(candidate).storefront()
        AppleMusicValidationService.stop(getApplication())
        val credentials = com.gpo.yoin.data.profile.ProfileCredentials.AppleMusic(endpoint, token)
        val existingId = profileId
        val savedId = if (existingId == null) {
            manager.create("Apple Music", credentials).id
        } else {
            check(manager.profiles.first().any { it.id == existingId }) { "This account was removed. Add it again." }
            if (manager.activeProfileId.value == existingId) container.playbackManager.disconnect()
            manager.update(existingId, credentials = credentials)
            existingId
        }
        profileId = savedId
        nameRegionProfileId.value = savedId
        container.notifyMusicConfigurationChanged()
        mutableState.update {
            it.copy(
                connected = true,
                storefront = storefront,
                status = UiText.Res(R.string.settings_apple_status_connected_profiles),
                retryable = false,
            )
        }
        savedProfiles.send(savedId)
    }

    private fun api(account: AppleMusicValidationAccount): AppleMusicApiClient {
        val provider = tokens.forEndpoint(account.endpoint)
        return AppleMusicApiClient(
            provider::token,
            { account.musicUserToken },
            rejectDeveloperToken = provider::reject,
        )
    }

    private fun launchOperation(block: suspend () -> Unit) {
        if (state.value.busy) return
        viewModelScope.launch {
            mutableState.update { it.copy(busy = true) }
            try {
                withTimeout(30_000) { block() }
            } catch (_: TimeoutCancellationException) {
                pendingEndpoint = null
                mutableState.update {
                    it.copy(status = UiText.Res(R.string.settings_apple_status_failed), retryable = true)
                }
            } catch (
                cancelled: CancellationException
            ) {
                throw cancelled
            } catch (
                _: Exception
            ) {
                mutableState.update {
                    it.copy(status = UiText.Res(R.string.settings_apple_status_failed), retryable = true)
                }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }
}

private const val SIGN_IN_TOKEN_MIN_VALIDITY_S = 900L

data class AppleMusicValidationUiState(
    val endpoint: String = "",
    val connected: Boolean = false,
    val storefront: String? = null,
    val busy: Boolean = false,
    val status: UiText = UiText.Res(R.string.settings_apple_status_need_service),
    val retryable: Boolean = false,
)
