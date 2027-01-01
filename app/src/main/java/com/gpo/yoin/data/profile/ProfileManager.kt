package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.ProfileDao
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenProvider
import com.gpo.yoin.data.remote.applemusic.AppleMusicLegacyAccountStore
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.spotify.SpotifyElsewhere
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.util.runSuspendCatching
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Owns configured [Profile]s and the currently active [MusicSource]. Switching profiles builds and
 * pings the target source, then ends playback, disposes the previous one, and warms provider caches in the background.
 *
 * Storage layout:
 * - Room `profiles` holds metadata plus [STORE_MARKER_V1] (`"store:v1"`) in `credentialsJson` once
 *   secrets live in [credentialsStore] under `noBackupFilesDir`.
 * - [legacyCodec] decodes pre-migration inline blobs only until startup migration or a write
 *   promotes the row to [STORE_MARKER_V1].
 */
class ProfileManager(
    private val profileDao: ProfileDao,
    private val activeIdStore: ProfileActiveIdStore,
    private val credentialsStore: ProfileCredentialsStore,
    private val legacyCodec: ProfileCredentialsCodec,
    private val scope: CoroutineScope,
    private val spotifyClientIdProvider: () -> String = { "" },
    private val spotifyHttpClientProvider: () -> OkHttpClient = { OkHttpClient() },
    private val subsonicBaseHttpClientProvider: () -> OkHttpClient = { OkHttpClient() },
    private val spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    private val appleMusicNameRegion: (profileId: String) -> AppleMusicNameRegion = { AppleMusicNameRegion.Default },
    private val appleMusicTokens: (endpoint: String) -> AppleMusicDeveloperTokenProvider =
        { endpoint -> AppleMusicDeveloperTokenProvider(endpoint.toHttpUrl()) },
    private val plexSessions: () -> PlexSessions = { error("This ProfileManager has no Plex") },
    private val onSwitchPrepare: suspend () -> Unit = {},
    private val onSwitchCommit: suspend () -> Unit = {},
    private val onProfileDeleted: suspend (profileId: String) -> Unit = {},
    /** The profile signs in anew, perhaps as someone else or to another server: what it held may not be its any more. */
    private val onSignInReplaced: suspend (profileId: String) -> Unit = {},
) {
    val profiles: Flow<List<Profile>> = profileDao.observeAll()

    private val _activeProfileId = MutableStateFlow(activeIdStore.read())
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    val activeProfile: StateFlow<Profile?> =
        combine(profiles, _activeProfileId) { list, id ->
            list.firstOrNull { it.id == id } ?: list.firstOrNull()
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    private val _activeSource = MutableStateFlow<MusicSource?>(null)
    val activeSource: StateFlow<MusicSource?> = _activeSource.asStateFlow()

    private val activeSourceBuilds = MutableStateFlow(1)

    /** False while the active source is building; once true, a null [activeSource] means none is coming. */
    val activeSourceSettled: Flow<Boolean> = activeSourceBuilds.map { builds -> builds == 0 }.distinctUntilChanged()

    private val _switchingState = MutableStateFlow<SwitchState>(SwitchState.Idle)
    val switchingState: StateFlow<SwitchState> = _switchingState.asStateFlow()

    /** Sticky reason the active profile needs re-authorization (`BackupRestored` or `CredentialsRevoked`). */
    private val _reconnectReason = MutableStateFlow<SpotifyProviderStatus.ReconnectReason?>(null)
    val reconnectReason: StateFlow<SpotifyProviderStatus.ReconnectReason?> = _reconnectReason.asStateFlow()

    fun clearReconnectReason() {
        _reconnectReason.value = null
    }

    private val _credentialsRevision = MutableStateFlow(0)
    val credentialsRevision: StateFlow<Int> = _credentialsRevision.asStateFlow()

    private val _activeNeedsReconnect = MutableStateFlow(false)

    /** True when the active profile needs user intervention (settled with no source or [needsReconnect]). */
    val activeNeedsReconnect: StateFlow<Boolean> = _activeNeedsReconnect.asStateFlow()

    private val credentialsRowLock = Mutex()
    private val spotifyPeekLock = Mutex()

    private val sourceFactory = ProfileMusicSourceFactory(
        scope = scope,
        spotifyClientIdProvider = spotifyClientIdProvider,
        spotifyHttpClientProvider = spotifyHttpClientProvider,
        subsonicBaseHttpClientProvider = subsonicBaseHttpClientProvider,
        spotifyRateLimitGate = spotifyRateLimitGate,
        appleMusicNameRegion = appleMusicNameRegion,
        appleMusicTokens = appleMusicTokens,
        plexSessions = plexSessions,
        onPersistCredentialsSilently = ::persistCredentialsSilently,
        onMarkSpotifyRevoked = ::markSpotifyProfileRevoked,
    )

    private val migrationCoordinator = ProfileMigrationCoordinator(
        profileDao = profileDao,
        credentialsStore = credentialsStore,
        legacyCodec = legacyCodec,
        credentialsRowLock = credentialsRowLock,
        decodeCredentials = ::decodeCredentials,
        createProfile = ::create,
    )

    init {
        scope.launch {
            try {
                getActiveProfileSnapshot()?.let { _activeSource.value = buildSource(it) }
            } finally {
                activeSourceBuilds.update { builds -> builds - 1 }
            }
        }
        scope.launch {
            combine(
                activeProfile,
                _activeSource,
                activeSourceSettled,
                _credentialsRevision,
            ) { profile, source, settled, _ ->
                accountNeedsReconnect(profile, sourceUp = source != null, settled = settled)
            }.collect { needs -> _activeNeedsReconnect.value = needs }
        }
    }

    private fun accountNeedsReconnect(profile: Profile?, sourceUp: Boolean, settled: Boolean): Boolean = when {
        profile == null -> false
        !sourceUp -> settled
        else -> decodeCredentials(profile).needsReconnect()
    }

    /** Re-reads credentials for an uninitialized active profile, pings once, and publishes if accepted. */
    suspend fun retryActiveSource(): Boolean {
        val profile = getActiveProfileSnapshot() ?: return false
        if (_activeSource.value == null && _switchingState.value !is SwitchState.Switching) {
            if (withContext(Dispatchers.IO) { publishRetriedSource(profile) }) onSwitchCommit()
        }
        _credentialsRevision.update { revision -> revision + 1 }
        val needs = withContext(Dispatchers.IO) {
            accountNeedsReconnect(
                getActiveProfileSnapshot(),
                sourceUp = _activeSource.value != null,
                settled = activeSourceBuilds.value == 0,
            )
        }
        _activeNeedsReconnect.value = needs
        return !needs
    }

    private suspend fun publishRetriedSource(profile: Profile): Boolean {
        val credentials = decodeCredentials(profile)
        if (credentials == null || credentials.needsReconnect()) return false
        val source = sourceFactory.buildAndVerifyForRetry(profile, credentials) ?: return false
        val published = getActiveProfileSnapshot()?.id == profile.id && _activeSource.compareAndSet(null, source)
        if (!published) source.dispose()
        return published
    }

    private inline fun <T> buildingActiveSource(block: () -> T): T {
        activeSourceBuilds.update { builds -> builds + 1 }
        try {
            return block()
        } finally {
            activeSourceBuilds.update { builds -> builds - 1 }
        }
    }

    /**
     * Switches to account [id]: builds and pings its source off the main thread first, and only once it has answered
     * ends playback, disposes the outgoing source and swaps ([takeOver]). A switch that fails, times out or is
     * cancelled before that leaves the account in use, and what plays from it, as they were (YOI-234).
     */
    suspend fun switchTo(id: String) {
        if (_switchingState.value is SwitchState.Switching) return
        val target = profileDao.getById(id) ?: return
        if (_activeProfileId.value == id) return

        // Built, not yet the account in use: disposed on any way out.
        var connecting: MusicSource? = null
        _switchingState.value = SwitchState.Switching(id, SwitchState.Stage.Connecting)
        try {
            // Wait for any inactive-profile Spotify peek to finish persisting a rotated refresh token.
            spotifyPeekLock.withLock { }
            val source = withContext(Dispatchers.IO) { buildSource(target) }
                ?: throw IllegalStateException("Profile ${target.displayName} has invalid credentials")
            connecting = source
            withTimeoutOrNull(source.pingTimeoutMs) { source.library().ping() }
                ?: throw IllegalStateException("Server did not respond within ${source.pingTimeoutMs / 1000}s")

            // From here on playback is ending: leaving the screen the switch began on must not strand it halfway.
            withContext(NonCancellable) {
                _switchingState.value = SwitchState.Switching(id, SwitchState.Stage.Preparing)
                onSwitchPrepare()
                connecting = null
                takeOver(id, source)
            }
        } catch (t: Throwable) {
            connecting?.dispose()
            // A timeout inside the switch is a failure of it, not its caller leaving.
            if (t is CancellationException && !currentCoroutineContext().isActive) {
                _switchingState.value = SwitchState.Idle
                throw t
            }
            _switchingState.value = SwitchState.Error(id, t.message ?: t.toString(), t)
        }
    }

    /** Makes [source] the account in use, in place of the one whose playback has just ended, and primes it. */
    private suspend fun takeOver(id: String, source: MusicSource) {
        _activeSource.value?.dispose()
        _activeSource.value = source
        setActive(id)
        onSwitchCommit()
        _switchingState.value = SwitchState.Idle
        scope.launch(Dispatchers.IO) {
            runSuspendCatching { withTimeoutOrNull(PRIME_TIMEOUT_MS) { source.prime() } }
        }
    }

    fun acknowledgeSwitchError() {
        if (_switchingState.value is SwitchState.Error) _switchingState.value = SwitchState.Idle
    }

    suspend fun create(displayName: String, credentials: ProfileCredentials): Profile {
        if (profileDao.count() >= MAX_PROFILES) throw ProfileLimitReachedException(MAX_PROFILES)
        val profileId = UUID.randomUUID().toString()
        val profile = Profile(
            id = profileId,
            provider = credentials.providerId,
            displayName = displayName,
            credentialsJson = STORE_MARKER_V1,
            createdAt = System.currentTimeMillis(),
        )
        // Write secret before Room row under credentialsRowLock so orphan sweeps never race create().
        credentialsRowLock.withLock {
            credentialsStore.write(profileId, credentials)
            profileDao.upsert(profile)
        }
        if (_activeProfileId.value == null) {
            buildingActiveSource {
                setActive(profile.id)
                _activeSource.value = buildSource(profile)
            }
        }
        return profile
    }

    suspend fun update(id: String, displayName: String? = null, credentials: ProfileCredentials? = null) {
        val existing = profileDao.getById(id) ?: return
        // First: the old sign-in's session, which covers use for an inactive account too, must not write over the new one.
        if (credentials is ProfileCredentials.Plex) plexSessions().open(id, credentials)
        if (credentials != null) credentialsStore.write(id, credentials)
        val updated = existing.copy(
            provider = credentials?.providerId ?: existing.provider,
            displayName = displayName ?: existing.displayName,
            credentialsJson = if (credentials != null) STORE_MARKER_V1 else existing.credentialsJson,
        )
        profileDao.upsert(updated)
        if (credentials != null) runSuspendCatching { onSignInReplaced(id) }
        if (id == _activeProfileId.value && credentials != null) {
            _activeSource.value?.dispose()
            _activeSource.value = buildSource(updated)
        }
    }

    /** Persists rotated credentials without rebuilding [activeSource]. */
    suspend fun persistCredentialsSilently(id: String, credentials: ProfileCredentials) {
        val existing = profileDao.getById(id) ?: return
        credentialsStore.write(id, credentials)
        if (existing.credentialsJson != STORE_MARKER_V1 || existing.provider != credentials.providerId) {
            profileDao.upsert(
                existing.copy(credentialsJson = STORE_MARKER_V1, provider = credentials.providerId),
            )
        }
    }

    suspend fun delete(id: String) {
        val wasActive = _activeProfileId.value == id
        if (wasActive) onSwitchPrepare()
        profileDao.deleteById(id)
        credentialsStore.delete(id)
        if (wasActive) {
            buildingActiveSource {
                _activeSource.value?.dispose()
                _activeSource.value = null
                val remaining = profileDao.getAll().firstOrNull()
                if (remaining != null) {
                    setActive(remaining.id)
                    _activeSource.value = buildSource(remaining)
                } else {
                    setActive(null)
                }
            }
        }
        runSuspendCatching { onProfileDeleted(id) }
    }

    fun setActive(id: String?) {
        _activeProfileId.value = id
        activeIdStore.write(id)
    }

    /**
     * Decodes [profile]'s credentials from [credentialsStore] or [legacyCodec]. Returns null on
     * missing/unreadable secrets and updates [reconnectReason] on KeyStore AEAD failure or revocation.
     */
    fun decodeCredentials(profile: Profile): ProfileCredentials? {
        val decoded = try {
            if (profile.credentialsJson == STORE_MARKER_V1) {
                credentialsStore.read(profile.id)
            } else {
                legacyCodec.decode(profile.credentialsJson)
            }
        } catch (error: Exception) {
            if (error.isAeadBadTag()) {
                _reconnectReason.value = SpotifyProviderStatus.ReconnectReason.BackupRestored
            }
            null
        } ?: return null

        if (decoded is ProfileCredentials.Spotify && decoded.revoked) {
            _reconnectReason.value = SpotifyProviderStatus.ReconnectReason.CredentialsRevoked
        }
        return decoded
    }

    suspend fun credentialsFor(id: String): ProfileCredentials? = profileDao.getById(id)?.let(::decodeCredentials)

    suspend fun getActiveProfileSnapshot(): Profile? {
        val activeId = _activeProfileId.value
        return if (activeId != null) {
            profileDao.getById(activeId) ?: profileDao.getAll().firstOrNull()
        } else {
            profileDao.getAll().firstOrNull()
        }
    }

    suspend fun migrateAppleMusicValidation(store: AppleMusicLegacyAccountStore) =
        migrationCoordinator.migrateAppleMusicValidation(store)

    suspend fun profileCount(): Int = profileDao.count()

    suspend fun runStartupMigrations() = migrationCoordinator.runStartupMigrations()

    internal suspend fun pruneOrphanCredentials() = migrationCoordinator.pruneOrphanCredentials()

    /** Runs [block] against [id]'s live source or a temporary source disposed afterward. */
    suspend fun <T> withSourceFor(id: String, block: suspend (MusicSource) -> T): T? {
        val active = _activeSource.value
        if (id == _activeProfileId.value && active != null) return block(active)
        val profile = profileDao.getById(id) ?: return null
        val source = withContext(Dispatchers.IO) { buildSource(profile) } ?: return null
        return try {
            block(source)
        } finally {
            try {
                source.dispose()
            } catch (_: Exception) {
            }
        }
    }

    /** Checks inactive Spotify profiles for playback via Web API without waking App Remote. */
    suspend fun peekSpotifyElsewhere(): SpotifyElsewhere? = spotifyPeekLock.withLock {
        sourceFactory.peekSpotifyElsewhere(
            activeId = _activeProfileId.value,
            profileDao = profileDao,
            decodeCredentials = ::decodeCredentials,
            timeoutMs = SPOTIFY_PEEK_TIMEOUT_MS,
        )
    }

    private fun buildSource(profile: Profile): MusicSource? =
        decodeCredentials(profile)?.let { sourceFactory.build(profile, it) }

    /** Marks a Spotify profile's credentials as revoked in storage without rebuilding [activeSource]. */
    suspend fun markSpotifyProfileRevoked(id: String) {
        val profile = profileDao.getById(id) ?: return
        val credentials = decodeCredentials(profile) as? ProfileCredentials.Spotify ?: return
        if (credentials.revoked) return
        persistCredentialsSilently(id, credentials.copy(revoked = true))
        _credentialsRevision.update { revision -> revision + 1 }
    }

    /** plex.tv turned [id]'s sign-in down, or its server is no longer the account's: Reconnect. */
    suspend fun markPlexProfileRevoked(id: String) {
        val profile = profileDao.getById(id) ?: return
        val credentials = decodeCredentials(profile) as? ProfileCredentials.Plex ?: return
        if (credentials.revoked) return
        persistCredentialsSilently(id, credentials.copy(revoked = true))
        _credentialsRevision.update { revision -> revision + 1 }
    }

    sealed interface SwitchState {
        data object Idle : SwitchState

        data class Switching(val profileId: String, val stage: Stage) : SwitchState

        /** [cause] has the line a listener can read, where there is one; [message] is the failure's own. */
        data class Error(val profileId: String, val message: String, val cause: Throwable? = null) : SwitchState

        enum class Stage {
            /** Target source is being constructed and pinged; the account in use plays on. */
            Connecting,

            /** The target answered: the outgoing account's playback is being released. */
            Preparing,
        }
    }

    companion object {
        const val MAX_PROFILES = 5

        /** Sentinel stored in `Profile.credentialsJson` once secrets live in [credentialsStore]. */
        const val STORE_MARKER_V1 = "store:v1"

        private const val PRIME_TIMEOUT_MS = 8_000L
        private const val SPOTIFY_PEEK_TIMEOUT_MS = 5_000L
    }
}

class ProfileLimitReachedException(val limit: Int) :
    Exception("Cannot add more than $limit profiles")
