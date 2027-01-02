package com.gpo.yoin.ui.settings.service

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.SpotifyConfig
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileLimitReachedException
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.profile.needsReconnect
import com.gpo.yoin.data.repository.SubsonicException
import com.gpo.yoin.data.source.plex.PlexSignIn
import com.gpo.yoin.data.source.spotify.SpotifyOAuthResult
import com.gpo.yoin.data.source.subsonic.SubsonicMusicSource
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexUser
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.toUserMessageText
import com.gpo.yoin.ui.settings.assignAvatarShapes
import com.gpo.yoin.util.runSuspendCatching
import java.net.URI
import java.net.UnknownServiceException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Owns every "connect an account" flow: Subsonic create/edit, Spotify
 * Client ID + OAuth create/reconnect. Settings only lists and switches.
 */
class ServiceSetupViewModel(
    private val container: AppContainer,
    private val request: ServiceSetupRequest,
    // Where the stored credentials (a file and a Keystore decrypt) are read.
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    // Test: one ping with what the form holds, answered with the server's own name (null when it gives none).
    private val probeSubsonic: suspend (ProfileCredentials.Subsonic) -> String? = { credentials ->
        SubsonicMusicSource.fromProfileCredentials(credentials).pingServerName()
    },
) : ViewModel() {
    val profileId: String? get() = request.profileId
    private val tag = "ServiceSetupViewModel"
    private val profileManager: ProfileManager = container.profileManager
    private val database = container.database

    private val subsonicForm = MutableStateFlow(SubsonicFormState(loaded = request.profileId == null))
    private val existingProfileName = MutableStateFlow<String?>(null)
    private val _events = MutableSharedFlow<ServiceSetupEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ServiceSetupEvent> = _events.asSharedFlow()

    private val spotifyState: StateFlow<SpotifySetupState> = combine(
        database.spotifyConfigDao().getConfig().map { it?.clientId.orEmpty() },
        container.spotifyClientIdFlow,
        container.spotifyProviderStatus,
        profileManager.profiles,
    ) { override, effective, status, profiles ->
        val existing = request.profileId?.let { id -> profiles.firstOrNull { it.id == id } }
        // The same rule as the account's card and Home's Reconnect. Read off
        // the main thread (flowOn): the credentials are a file and a Keystore decrypt.
        val needsReconnect = existing?.let { profile ->
            profileManager.decodeCredentials(profile).needsReconnect()
        } ?: false
        SpotifySetupState(
            clientId = effective,
            usesBuildFallback = override.isBlank() && effective.isNotBlank(),
            accountIssue = when (status) {
                SpotifyProviderStatus.SpotifyAppMissing -> UiText.Res(R.string.settings_spotify_install)
                SpotifyProviderStatus.NoPremium -> UiText.Res(R.string.settings_spotify_premium_required)
                // The Spotify app's own sign-in, not Yoin's: not "Reconnect".
                is SpotifyProviderStatus.AuthFailure -> UiText.Res(R.string.settings_spotify_app_sign_in)
                else -> null
            },
            needsReconnect = needsReconnect,
        )
    }.flowOn(ioDispatcher).stateIn(viewModelScope, SharingStarted.Eagerly, SpotifySetupState())

    /** Only a Plex page signs in: anywhere else the pieces it takes aren't made. */
    private val plexSignIn: PlexSignIn? = if (request.service != SetupService.Plex) {
        null
    } else {
        PlexSignIn(
            clients = container.plexSessions.http.clients,
            pending = container.plexPendingSignIn,
            scope = viewModelScope,
            existing = { withContext(ioDispatcher) { existingPlexCredentials(profileManager.profiles.first()) } },
            openPage = { url -> _events.tryEmit(ServiceSetupEvent.OpenPlexPage(url)) },
            onPageDone = { _events.tryEmit(ServiceSetupEvent.PlexPageDone) },
            save = ::savePlexProfile,
        )
    }

    private val plexState: StateFlow<PlexSetupState> = if (plexSignIn == null) {
        MutableStateFlow(PlexSetupState())
    } else {
        combine(
            plexSignIn.state,
            // The revision: a sign-in can end while the row stays as it is.
            combine(profileManager.profiles, profileManager.credentialsRevision) { profiles, _ ->
                profiles.any { it.id == request.profileId } && existingPlexCredentials(profiles).needsReconnect()
            }.flowOn(ioDispatcher),
            ::PlexSetupState,
        ).stateIn(viewModelScope, SharingStarted.Eagerly, PlexSetupState())
    }

    val uiState: StateFlow<ServiceSetupUiState> = combine(
        subsonicForm,
        spotifyState,
        plexState,
        existingProfileName,
        combine(profileManager.profiles, container.profileAvatarStore.urls, ::Pair),
    ) { form, spotify, plex, name, (profiles, avatarUrls) ->
        val existing = request.profileId?.let { id -> profiles.firstOrNull { it.id == id } }
        ServiceSetupUiState(
            service = request.service,
            existingProfileName = name,
            // Until the profile list arrives (and if the account is removed
            // while its page is open) the tapped card's face stands in.
            account = existing?.let { profile ->
                // Same face as the account's Settings card: a Subsonic account
                // leads with its username and lives on its server's host.
                val subsonic = request.service == SetupService.Subsonic
                AccountFace(
                    title = form.initialUsername.takeIf { subsonic && it.isNotBlank() } ?: profile.displayName,
                    detail = if (subsonic) {
                        runCatching { URI(form.initialUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }
                    } else {
                        // A Plex account's server, as its card in Settings said it.
                        request.face?.detail
                    },
                    avatarShape = assignAvatarShapes(profiles.map { it.id to it.createdAt })[profile.id] ?: 0,
                    photoUrl = avatarUrls[profile.id],
                )
            } ?: request.face,
            isManaging = request.profileId != null,
            canAddProfile = request.profileId != null || profiles.size < ProfileManager.MAX_PROFILES,
            subsonic = form,
            spotify = spotify,
            plex = plex,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ServiceSetupUiState(
            service = request.service,
            isManaging = request.profileId != null,
            account = request.face,
            // The form as it starts, not a loaded empty one: an edit form is
            // unloaded until its stored credentials are read, and the page
            // takes them into its fields as it turns loaded.
            subsonic = subsonicForm.value,
        ),
    )

    init {
        request.profileId?.let(::loadExistingProfile)
        plexSignIn?.resume()
    }

    private fun loadExistingProfile(profileId: String) {
        viewModelScope.launch {
            val profile = profileManager.profiles.first().firstOrNull { it.id == profileId } ?: return@launch
            existingProfileName.value = profile.displayName
            if (ProviderKind.fromKeyOrSubsonic(profile.provider) != ProviderKind.SUBSONIC) return@launch
            // A file and a Keystore decrypt: off the main thread.
            val credentials = withContext(ioDispatcher) {
                profileManager.decodeCredentials(profile)
            } as? ProfileCredentials.Subsonic
            subsonicForm.value = SubsonicFormState(
                initialUrl = credentials?.serverUrl.orEmpty(),
                initialUsername = credentials?.username.orEmpty(),
                initialPassword = credentials?.password.orEmpty(),
                credentialsMissing = credentials == null,
                loaded = true,
            )
        }
    }

    fun testSubsonicConnection(url: String, username: String, password: String) {
        val credentials = normalizeSubsonic(url, username, password) ?: return
        subsonicForm.update { it.copy(isBusy = true, status = SubsonicStatus.Testing) }
        viewModelScope.launch {
            val result = runSuspendCatching { probeSubsonic(credentials) }
            subsonicForm.update {
                it.copy(
                    isBusy = false,
                    status = result.fold(
                        onSuccess = { server -> SubsonicStatus.Reachable(server) },
                        onFailure = { error -> SubsonicStatus.Failed(error.toConnectionErrorMessage()) },
                    ),
                )
            }
        }
    }

    fun saveSubsonicProfile(url: String, username: String, password: String) {
        val credentials = normalizeSubsonic(url, username, password) ?: return
        val displayName = buildSubsonicDisplayName(credentials.serverUrl, credentials.username)
        subsonicForm.update { it.copy(isBusy = true, status = SubsonicStatus.Saving) }
        viewModelScope.launch {
            try {
                val editingId = request.profileId
                if (editingId == null) {
                    finishWithNewProfile(profileManager.create(displayName, credentials).id)
                } else {
                    val wasActive = profileManager.activeProfileId.value == editingId
                    if (wasActive) container.playbackManager.disconnectForProfileChange()
                    profileManager.update(editingId, displayName, credentials)
                    if (wasActive) {
                        // Kill playback bound to the stale stream URL and fan
                        // out to downstream VMs.
                        container.notifyMusicConfigurationChanged()
                    }
                    _events.tryEmit(ServiceSetupEvent.Done(activateProfileId = null))
                }
            } catch (limit: ProfileLimitReachedException) {
                subsonicForm.update {
                    it.copy(
                        isBusy = false,
                        status = SubsonicStatus.Failed(
                            UiText.Res(R.string.settings_setup_account_limit, listOf(limit.limit)),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                subsonicForm.update {
                    it.copy(
                        isBusy = false,
                        status = SubsonicStatus.Failed(
                            e.message?.let(UiText::Raw) ?: UiText.Res(R.string.settings_setup_save_failed),
                        ),
                    )
                }
            }
        }
    }

    /** The address was edited: what was said about the old one no longer holds. */
    fun onSubsonicAddressChanged() {
        subsonicForm.update { if (it.addressError == null) it else it.copy(addressError = null) }
    }

    private fun normalizeSubsonic(url: String, username: String, password: String): ProfileCredentials.Subsonic? {
        val normalizedUrl = url.trim().trimEnd('/')
        val normalizedUsername = username.trim()
        val addressError = when {
            normalizedUrl.isBlank() -> UiText.Res(R.string.settings_setup_address_required)
            // Not an http(s) address ("music.home:4533"): Retrofit would throw while the source is
            // built, after Save had already written the account.
            normalizedUrl.toHttpUrlOrNull() == null -> UiText.Res(R.string.settings_setup_check_address)
            else -> null
        }
        if (addressError != null) {
            // Said under the address field, not in the status line under the password.
            subsonicForm.update { it.copy(status = SubsonicStatus.Idle, addressError = addressError) }
            return null
        }
        val error = when {
            normalizedUsername.isBlank() -> UiText.Res(R.string.settings_setup_username_required)
            password.isBlank() -> UiText.Res(R.string.settings_setup_password_required)
            else -> null
        }
        if (error != null) {
            subsonicForm.update { it.copy(status = SubsonicStatus.Failed(error), addressError = null) }
            return null
        }
        subsonicForm.update { it.copy(addressError = null) }
        return ProfileCredentials.Subsonic(
            serverUrl = normalizedUrl,
            username = normalizedUsername,
            password = password,
        )
    }

    fun saveSpotifyClientId(clientId: String) {
        viewModelScope.launch {
            database.spotifyConfigDao().upsert(SpotifyConfig(clientId = clientId.trim()))
        }
    }

    fun connectSpotify() {
        if (container.spotifyClientIdFlow.value.isBlank()) {
            _events.tryEmit(ServiceSetupEvent.ShowError(UiText.Res(R.string.settings_setup_spotify_need_client_error)))
            return
        }
        _events.tryEmit(ServiceSetupEvent.LaunchSpotifyOAuth(targetProfileId = request.profileId))
    }

    fun commitSpotifyOAuth(result: SpotifyOAuthResult) {
        when (result) {
            SpotifyOAuthResult.Cancelled -> Unit
            is SpotifyOAuthResult.Failure -> _events.tryEmit(ServiceSetupEvent.ShowError(UiText.Raw(result.message)))
            is SpotifyOAuthResult.Success -> viewModelScope.launch {
                try {
                    val targetProfileId = result.targetProfileId ?: request.profileId
                    Log.d(tag, "commitSpotifyOAuth: target=$targetProfileId")
                    if (targetProfileId != null) {
                        val wasActive = profileManager.activeProfileId.value == targetProfileId
                        val existing = profileManager.profiles.first().firstOrNull { it.id == targetProfileId }
                        profileManager.update(
                            id = targetProfileId,
                            displayName = existing?.displayName
                                ?: result.displayName.ifBlank { result.userId },
                            credentials = result.credentials,
                        )
                        container.profileAvatarStore.put(targetProfileId, result.avatarUrl)
                        if (wasActive) {
                            container.playbackManager.disconnect()
                            container.notifyMusicConfigurationChanged()
                        }
                        _events.tryEmit(ServiceSetupEvent.Done(activateProfileId = null))
                    } else {
                        val created = profileManager.create(
                            displayName = result.displayName.ifBlank { result.userId },
                            credentials = result.credentials,
                        )
                        container.profileAvatarStore.put(created.id, result.avatarUrl)
                        finishWithNewProfile(created.id)
                    }
                } catch (limit: ProfileLimitReachedException) {
                    _events.tryEmit(
                        ServiceSetupEvent.ShowError(
                            UiText.Res(R.string.settings_setup_spotify_account_limit, listOf(limit.limit)),
                        ),
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    _events.tryEmit(
                        ServiceSetupEvent.ShowError(
                            e.message?.let(UiText::Raw) ?: UiText.Res(R.string.settings_setup_spotify_save_failed),
                        ),
                    )
                }
            }
        }
    }

    fun startPlexSignIn() = plexSignIn?.start() ?: Unit

    fun openPlexPageAgain() = plexSignIn?.openAgain() ?: Unit

    fun cancelPlexSignIn() = plexSignIn?.cancel() ?: Unit

    fun pickPlexServer(id: String) = plexSignIn?.pickServer(id) ?: Unit

    fun otherPlexServers() = plexSignIn?.otherServers() ?: Unit

    fun pickPlexLibrary(id: String) = plexSignIn?.pickLibrary(id) ?: Unit

    override fun onCleared() {
        // The page is gone for good, not just its process: nobody waits for this sign-in any more.
        cancelPlexSignIn()
    }

    private fun existingPlexCredentials(profiles: List<Profile>): ProfileCredentials.Plex? =
        profiles.firstOrNull { it.id == request.profileId }
            ?.let(profileManager::decodeCredentials) as? ProfileCredentials.Plex

    private suspend fun savePlexProfile(credentials: ProfileCredentials.Plex, user: PlexUser) {
        val name = credentials.userName?.takeIf { it.isNotBlank() } ?: credentials.server.name
        try {
            val editingId = request.profileId
            if (editingId == null) {
                val created = profileManager.create(
                    displayName = name,
                    credentials = credentials,
                )
                container.profileAvatarStore.put(created.id, user.thumb)
                finishWithNewProfile(created.id)
            } else {
                val wasActive = profileManager.activeProfileId.value == editingId
                val existing = profileManager.profiles.first().firstOrNull { it.id == editingId }
                if (wasActive) container.playbackManager.disconnectForProfileChange()
                profileManager.update(editingId, existing?.displayName ?: name, credentials)
                container.profileAvatarStore.put(editingId, user.thumb)
                if (wasActive) container.notifyMusicConfigurationChanged()
                _events.tryEmit(ServiceSetupEvent.Done(activateProfileId = null))
            }
        } catch (limit: ProfileLimitReachedException) {
            _events.tryEmit(
                ServiceSetupEvent.ShowError(UiText.Res(R.string.settings_setup_account_limit, listOf(limit.limit))),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (plex: PlexException) {
            throw plex
        } catch (e: Exception) {
            _events.tryEmit(ServiceSetupEvent.ShowError(UiText.Res(R.string.settings_setup_save_failed)))
        }
    }

    /**
     * First-ever profile: ProfileManager already made it active, only the
     * downstream fan-out is needed. Otherwise hand the id back to Settings,
     * which runs the (overlay-backed) switch in its own scope.
     */
    private fun finishWithNewProfile(createdId: String) {
        val hadOtherActive = profileManager.activeProfileId.value.let { it != null && it != createdId }
        if (hadOtherActive) {
            _events.tryEmit(ServiceSetupEvent.Done(activateProfileId = createdId))
        } else {
            container.notifyMusicConfigurationChanged()
            _events.tryEmit(ServiceSetupEvent.Done(activateProfileId = null))
        }
    }

    private fun buildSubsonicDisplayName(serverUrl: String, username: String): String {
        val host = runCatching { URI(serverUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }
        return when {
            host != null && username.isNotBlank() -> "$username @ $host"
            host != null -> host
            username.isNotBlank() -> username
            else -> serverUrl
        }
    }

    private fun Throwable.toConnectionErrorMessage(): UiText = when (this) {
        is SubsonicException -> message?.let(UiText::Raw) ?: UiText.Res(R.string.settings_setup_server_error)
        is UnknownServiceException -> UiText.Res(R.string.settings_setup_http_blocked)
        is IllegalArgumentException -> UiText.Res(R.string.settings_setup_check_address)
        // (its own message is a Java class name: a root the device does not know, YOI-251)
        is SSLException -> toUserMessageText() ?: UiText.Res(R.string.settings_setup_unreachable)
        else -> message?.let(UiText::Raw) ?: UiText.Res(R.string.settings_setup_unreachable)
    }

    class Factory(
        private val container: AppContainer,
        private val request: ServiceSetupRequest,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ServiceSetupViewModel(container, request) as T
    }
}
