package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.ProfileDao
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.ServerCredentials
import com.gpo.yoin.data.remote.SubsonicApiFactory
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.toElsewhere
import com.gpo.yoin.data.source.subsonic.SubsonicMusicSource
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * Owns the list of configured [Profile]s and the currently active
 * [MusicSource]. A profile switch rebuilds the source, disposes the old one,
 * and primes the new one (currently: a ping) so UI can block on real work
 * instead of faking a loading animation.
 *
 * Storage layout (Batch 3D):
 * - Room `profiles` table holds **metadata + a marker** in
 *   `credentialsJson`. The marker is [STORE_MARKER_V1] (`"store:v1"`)
 *   for any profile whose secret has been moved into the encrypted
 *   on-disk store.
 * - Per-profile secrets live in [credentialsStore], a file-backed
 *   store under `noBackupFilesDir` so secrets aren't sucked into
 *   Android's auto-backup.
 * - [legacyCodec] is used **only** by the one-shot startup migration
 *   that thaws inline blobs persisted by pre-3D builds and re-writes
 *   them through the store. After that migration runs, normal
 *   read/write traffic never touches the legacy codec.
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
    private val spotifyRateLimitGate: com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate? = null,
    // An Apple Music account's name region (Settings › the account), by profile id; read by the source live.
    private val appleMusicNameRegion: (profileId: String) -> com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion =
        { com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion.Default },
    private val onSwitchPrepare: suspend () -> Unit = {},
    private val onSwitchCommit: suspend () -> Unit = {},
    // Per-profile cleanup outside this manager (the Home layout row). Runs
    // after the delete, and after the switch when the profile was active.
    private val onProfileDeleted: suspend (profileId: String) -> Unit = {},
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

    // Builds of the active profile's source still in flight. Starts at one:
    // the launch build in init, counted from construction.
    private val activeSourceBuilds = MutableStateFlow(1)

    /**
     * False while the active profile's source is still being built — at
     * launch, and while a delete hands over to the next profile. Once true, a
     * null [activeSource] means none is coming (no profile, unreadable
     * credentials), so nothing should keep waiting for one.
     */
    val activeSourceSettled: Flow<Boolean> = activeSourceBuilds.map { builds -> builds == 0 }.distinctUntilChanged()

    private val _switchingState = MutableStateFlow<SwitchState>(SwitchState.Idle)
    val switchingState: StateFlow<SwitchState> = _switchingState.asStateFlow()

    /**
     * Latest observed reason that the active profile needs the user to
     * re-authorise. Null when credentials are healthy.
     *
     * Set from two distinct signals:
     *  - `AEADBadTagException` on decrypt → [SpotifyProviderStatus.ReconnectReason.BackupRestored]
     *    (device restored from backup, AndroidKeyStore key isn't portable).
     *  - `ProfileCredentials.Spotify.revoked = true` → [SpotifyProviderStatus.ReconnectReason.CredentialsRevoked]
     *    (refresh token rejected with `invalid_grant`).
     *
     * AppContainer fan-outs this into [SpotifyProviderStatus.NeedsReconnect]
     * so UI can show the right copy ("backup restore" vs "access revoked").
     */
    private val _reconnectReason = MutableStateFlow<SpotifyProviderStatus.ReconnectReason?>(null)
    val reconnectReason: StateFlow<SpotifyProviderStatus.ReconnectReason?> =
        _reconnectReason.asStateFlow()

    /** Called after a successful re-auth flow — clears the sticky slot. */
    fun clearReconnectReason() {
        _reconnectReason.value = null
    }

    // Bumped when an account's stored credentials change state while its Room
    // row stays as it was (Spotify's grant revoked, read again by a retry), so
    // what reads them — the account cards, [activeNeedsReconnect] — reads again.
    private val _credentialsRevision = MutableStateFlow(0)
    val credentialsRevision: StateFlow<Int> = _credentialsRevision.asStateFlow()

    private val _activeNeedsReconnect = MutableStateFlow(false)

    /**
     * The account in use needs its owner before it works: Home's avatar dot
     * and its card's Reconnect (owner 2026-10-11). True when its source has
     * settled without coming (its credentials couldn't be read — a restore
     * without them, a key that didn't come along) or its credentials say so
     * ([needsReconnect]: Spotify's grant revoked or short of a required
     * scope). False with no account, and while its source is still being
     * built. Unlike the sticky, app-wide [reconnectReason], it is this
     * account's, and clears as soon as the account works again (re-entered
     * credentials, a reconnect, [retryActiveSource]). Read from local state
     * only: nothing is asked of any server for it.
     */
    val activeNeedsReconnect: StateFlow<Boolean> = _activeNeedsReconnect.asStateFlow()

    // Held by create() from its secret's write to its row's, and by the
    // startup sweep ([pruneOrphanCredentials]): a secret written for a row
    // still to come is never taken for an orphan.
    private val credentialsRowLock = Mutex()

    init {
        // Build the initial source for whatever profile boot-migration left active.
        scope.launch {
            try {
                val initial = getActiveProfileSnapshot()
                if (initial != null) {
                    _activeSource.value = buildSource(initial)
                }
            } finally {
                activeSourceBuilds.update { builds -> builds - 1 }
            }
        }
        // Read again when the account in use, its source, the build under way
        // or its stored credentials change — not otherwise.
        scope.launch {
            combine(
                activeProfile,
                _activeSource,
                activeSourceSettled,
                _credentialsRevision
            ) { profile, source, settled, _ ->
                accountNeedsReconnect(profile, sourceUp = source != null, settled = settled)
            }.collect { needs -> _activeNeedsReconnect.value = needs }
        }
    }

    /**
     * Whether [profile], the account in use, needs its owner: with no source,
     * once none is coming; with one, when its credentials say so.
     */
    private fun accountNeedsReconnect(profile: Profile?, sourceUp: Boolean, settled: Boolean): Boolean = when {
        profile == null -> false
        !sourceUp -> settled
        else -> decodeCredentials(profile).needsReconnect()
    }

    /**
     * Home's Reconnect: one more try at the account in use, without
     * switching. With no source, its credentials are read again; if they read
     * (and don't need the owner anyway), its source is built and pinged, and
     * published unless the service turned the credentials down
     * ([refusesCredentials]) — a server that doesn't answer (offline, a
     * timeout) gets the source all the same, as a cold start would, and Home
     * and Library tell their own network errors. Published only if the
     * account is still the one in use with no source — a switch or an edit
     * meanwhile wins — and then fanned out as a switch is ([onSwitchCommit]:
     * Library, Memories and the widgets read again; Home already reloads on
     * its scope). A source that is up is left alone. Local reads and one
     * ping, off the main thread: no more. True when the account needs
     * nothing from its owner afterwards — [activeNeedsReconnect] already
     * says so when this returns; false: its page is the way on.
     */
    suspend fun retryActiveSource(): Boolean {
        val profile = getActiveProfileSnapshot() ?: return false
        if (_activeSource.value == null && _switchingState.value !is SwitchState.Switching) {
            if (withContext(Dispatchers.IO) { publishRetriedSource(profile) }) onSwitchCommit()
        }
        // Read again: the cards follow, and the answer is the one Home shows.
        _credentialsRevision.update { revision -> revision + 1 }
        val needs = withContext(Dispatchers.IO) {
            accountNeedsReconnect(
                getActiveProfileSnapshot(),
                sourceUp = _activeSource.value != null,
                settled = activeSourceBuilds.value == 0
            )
        }
        _activeNeedsReconnect.value = needs
        return !needs
    }

    /**
     * [retryActiveSource]'s build: [profile]'s source from its credentials
     * read again, pinged, and published as the active one unless the service
     * turned the credentials down or the account in use has moved on (or got
     * a source) meanwhile. True when it was published; a source that wasn't
     * is disposed.
     */
    private suspend fun publishRetriedSource(profile: Profile): Boolean {
        val credentials = decodeCredentials(profile)
        if (credentials == null || credentials.needsReconnect()) return false
        val source = buildSource(profile, credentials)
        var published = false
        try {
            val refused = try {
                // A timeout (null) is a server that didn't answer, not a refusal.
                withTimeoutOrNull(PING_TIMEOUT_MS) { source.library().ping() }
                false
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                error.refusesCredentials()
            }
            published = !refused &&
                getActiveProfileSnapshot()?.id == profile.id &&
                _activeSource.compareAndSet(null, source)
        } finally {
            if (!published) source.dispose()
        }
        return published
    }

    /** Runs [block], which builds the active profile's source, with [activeSourceSettled] held down. */
    private inline fun <T> buildingActiveSource(block: () -> T): T {
        activeSourceBuilds.update { builds -> builds + 1 }
        try {
            return block()
        } finally {
            activeSourceBuilds.update { builds -> builds - 1 }
        }
    }

    /**
     * Switch the active profile: its [MusicSource] built and its server
     * asked once ([SwitchState.Stage.Connecting]: a ping), then committed;
     * the provider-owned warm-up ([MusicSource.prime]) runs after, in the
     * background. Subscribers of [switchingState] see the progression so UI
     * can show a loading overlay that blocks only on real work.
     * The source is built off the main thread — the target's credentials are
     * a file and a Keystore decrypt, its client a Retrofit stack — so a
     * switch begun from a tap never holds that tap's frames.
     */
    suspend fun switchTo(id: String) {
        if (_switchingState.value is SwitchState.Switching) return
        val target = profileDao.getById(id) ?: return
        if (_activeProfileId.value == id) return

        val previousSource = _activeSource.value
        var newSource: MusicSource? = null

        _switchingState.value = SwitchState.Switching(id, SwitchState.Stage.Preparing)
        try {
            onSwitchPrepare()

            _switchingState.value = SwitchState.Switching(id, SwitchState.Stage.Connecting)
            // A look at another Spotify account's playback may be renewing its
            // token: built after it, the source reads the renewed one (a refresh
            // token renews once; the old one would come back invalid_grant).
            spotifyPeekLock.withLock { }
            newSource = withContext(Dispatchers.IO) { buildSource(target) }
                ?: throw IllegalStateException("Profile ${target.displayName} has invalid credentials")
            withTimeoutOrNull(PING_TIMEOUT_MS) { newSource.library().ping() }
                ?: throw IllegalStateException("Server did not respond within ${PING_TIMEOUT_MS / 1000}s")

            previousSource?.dispose()
            _activeSource.value = newSource
            setActive(id)
            onSwitchCommit()
            _switchingState.value = SwitchState.Idle
            // The server answered: the account is live and playable now. The
            // provider's warm-up runs behind it rather than in front of it —
            // Spotify's paged three lists for ~8 s while the switch stood
            // waiting, though every page reads its cache first and joins a
            // list read already out. A cold cache is not a switch error.
            val warming = newSource
            scope.launch(Dispatchers.IO) {
                runCatching { withTimeoutOrNull(PRIME_TIMEOUT_MS) { warming.prime() } }
            }
        } catch (t: Throwable) {
            if (newSource != null && newSource !== previousSource) {
                newSource.dispose()
            }
            _activeSource.value = previousSource
            if (t is CancellationException) {
                // The caller went away mid-switch (its page closed). Nothing failed: no error to
                // leave behind for the next screen that watches the switch.
                _switchingState.value = SwitchState.Idle
                throw t
            }
            _switchingState.value = SwitchState.Error(id, t.message ?: t.toString())
        }
    }

    fun acknowledgeSwitchError() {
        if (_switchingState.value is SwitchState.Error) {
            _switchingState.value = SwitchState.Idle
        }
    }

    suspend fun create(
        displayName: String,
        credentials: ProfileCredentials,
    ): Profile {
        val existing = profileDao.count()
        if (existing >= MAX_PROFILES) {
            throw ProfileLimitReachedException(MAX_PROFILES)
        }
        val profileId = UUID.randomUUID().toString()
        val profile = Profile(
            id = profileId,
            provider = credentials.providerId,
            displayName = displayName,
            credentialsJson = STORE_MARKER_V1,
            createdAt = System.currentTimeMillis(),
        )
        // Write the secret first — if Room insert fails after, we're left
        // with an orphan `.bin` (deleted by the next launch's sweep,
        // [pruneOrphanCredentials], as no profile id matches it), not a Room
        // row pointing at nothing. The sweep waits for both: it never sees
        // this secret without its row.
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

    suspend fun update(
        id: String,
        displayName: String? = null,
        credentials: ProfileCredentials? = null,
    ) {
        val existing = profileDao.getById(id) ?: return
        if (credentials != null) {
            credentialsStore.write(id, credentials)
        }
        val updated = existing.copy(
            provider = credentials?.providerId ?: existing.provider,
            displayName = displayName ?: existing.displayName,
            credentialsJson = if (credentials != null) STORE_MARKER_V1 else existing.credentialsJson,
        )
        profileDao.upsert(updated)
        if (id == _activeProfileId.value && credentials != null) {
            _activeSource.value?.dispose()
            _activeSource.value = buildSource(updated)
        }
    }

    /**
     * Persist refreshed credentials without rebuilding [activeSource]. Used by
     * sources that rotate their own tokens in-place (e.g. Spotify's access
     * token refresh) — the live source already owns the new secret in memory,
     * the encrypted file just catches up.
     */
    suspend fun persistCredentialsSilently(id: String, credentials: ProfileCredentials) {
        val existing = profileDao.getById(id) ?: return
        credentialsStore.write(id, credentials)
        // If the row is still on the legacy inline marker (never migrated),
        // promote it to `store:v1` here as a side effect — token refresh
        // is the most common write path and a natural migration moment.
        if (existing.credentialsJson != STORE_MARKER_V1 ||
            existing.provider != credentials.providerId
        ) {
            profileDao.upsert(
                existing.copy(
                    credentialsJson = STORE_MARKER_V1,
                    provider = credentials.providerId,
                ),
            )
        }
    }

    suspend fun delete(id: String) {
        val wasActive = _activeProfileId.value == id
        if (wasActive) onSwitchPrepare()
        profileDao.deleteById(id)
        // Drop the encrypted file too — leaving it would leak the secret
        // forever on disk under a profile id no Room row references.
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
        // After the switch, so Home no longer observes the outgoing profile
        // (no Default flash). Cleanup never fails the delete.
        try {
            onProfileDeleted(id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
        }
    }

    fun setActive(id: String?) {
        _activeProfileId.value = id
        activeIdStore.write(id)
    }

    /**
     * Read credentials for a profile.
     *
     * Branches on the row's `credentialsJson`:
     * - [STORE_MARKER_V1] → primary path, read from [credentialsStore].
     *   `null` means "marker says secrets exist but the file's missing"
     *   (typical post-restore case) — caller surfaces as a recoverable
     *   missing-credentials state.
     * - Anything else → legacy inline blob from a pre-3D build. Decoded
     *   via [legacyCodec]; the next mutation through [create] /
     *   [update] / [persistCredentialsSilently] migrates it into the
     *   store and rewrites the row to the marker. The startup migration
     *   in [migrateInlineCredentialsIfNeeded] does this proactively.
     *
     * Returns `null` for any unrecoverable failure (corrupt file,
     * undecryptable, malformed legacy JSON) so callers can render
     * "credentials unavailable" without crashing.
     */
    fun decodeCredentials(profile: Profile): ProfileCredentials? {
        val decoded = runCatching {
            if (profile.credentialsJson == STORE_MARKER_V1) {
                credentialsStore.read(profile.id)
            } else {
                legacyCodec.decode(profile.credentialsJson)
            }
        }.getOrElse { error ->
            if (error.isAeadBadTag()) {
                // 换机恢复典型症状：AndroidKeyStore 的 v1 密钥是设备本地、
                // 不跨设备；restore 过来的加密 blob 在新机器上解不开。
                // 记一条 NeedsReconnect 信号让 UI 走重授权 + 清掉坏的
                // 存储文件，避免每次调 profile 都反复弹。
                _reconnectReason.value = SpotifyProviderStatus.ReconnectReason.BackupRestored
            }
            null
        } ?: return null

        if (decoded is ProfileCredentials.Spotify && decoded.revoked) {
            // invalid_grant 路径 —— OAuth refresh 失败后 SpotifyAuthService
            // 会把 revoked 标成 true 落库；这里把"需要重新授权"这件事
            // 上提成全局信号。
            _reconnectReason.value = SpotifyProviderStatus.ReconnectReason.CredentialsRevoked
        }
        return decoded
    }

    /** [id]'s credentials, read as [decodeCredentials] does; null for no such profile or unreadable ones. */
    suspend fun credentialsFor(id: String): ProfileCredentials? = profileDao.getById(id)?.let(::decodeCredentials)

    suspend fun getActiveProfileSnapshot(): Profile? {
        val activeId = _activeProfileId.value
        return if (activeId != null) {
            profileDao.getById(activeId) ?: profileDao.getAll().firstOrNull()
        } else {
            profileDao.getAll().firstOrNull()
        }
    }

    private val appleMigrationMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun migrateAppleMusicValidation(store: com.gpo.yoin.data.remote.applemusic.AppleMusicLegacyAccountStore) {
        appleMigrationMutex.lock()
        try {
            val account = store.read() ?: return
            val credentials = ProfileCredentials.AppleMusic(account.endpoint, account.musicUserToken)
            val existing = profileDao.getAll().firstOrNull {
                it.provider == credentials.providerId && decodeCredentials(it) == credentials
            }
            if (existing == null) create("Apple Music", credentials)
            store.clear()
        } finally {
            appleMigrationMutex.unlock()
        }
    }

    suspend fun profileCount(): Int = profileDao.count()

    /**
     * One-shot startup migration for pre-3D inline `credentialsJson` blobs.
     *
     * Rows already on [STORE_MARKER_V1] are skipped; corrupt inline blobs are
     * left untouched so one broken row does not block the rest of the
     * migration. Idempotent across launches.
     */
    suspend fun runStartupMigrations() {
        migrateInlineCredentialsIfNeeded()
        pruneOrphanCredentials()
    }

    /**
     * Deletes the stored credentials (`.bin`, and what a cut-short write
     * left) of profile ids no profile row names: a create() that died
     * between its secret and its row, a Room wipe (a destructive downgrade)
     * — secrets nothing can use, a Spotify token among them. Only ids with
     * no row at all: an existing profile's files are never touched, even
     * ones that won't read (its card says so, its page enters them again).
     * Waits for a create() under way ([credentialsRowLock]) rather than
     * sweep its secret before its row is in. A store or a Room that can't
     * be read leaves everything as it is; the next launch tries again.
     */
    internal suspend fun pruneOrphanCredentials() {
        credentialsRowLock.withLock {
            try {
                val named = profileDao.getAll().mapTo(HashSet()) { it.id }
                for (orphan in credentialsStore.storedProfileIds() - named) {
                    credentialsStore.delete(orphan)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Pull pre-3D inline credential blobs out of `profiles.credentialsJson`
     * and into [credentialsStore]. Idempotent: rows already on
     * [STORE_MARKER_V1] are skipped; rows whose blob can't be decoded
     * are left alone (UI surfaces them as "credentials unavailable" via
     * [decodeCredentials] returning null) so a single corrupt row
     * doesn't poison the rest of the migration.
     */
    private suspend fun migrateInlineCredentialsIfNeeded() {
        for (profile in profileDao.getAll()) {
            if (profile.credentialsJson == STORE_MARKER_V1) continue
            val decoded = runCatching { legacyCodec.decode(profile.credentialsJson) }.getOrNull()
                ?: continue
            credentialsStore.write(profile.id, decoded)
            profileDao.upsert(profile.copy(credentialsJson = STORE_MARKER_V1))
        }
    }

    /**
     * [block] run with profile [id]'s source, for work that reaches a profile
     * other than the active one (a playlist copy, docs/playlist-transfer.md):
     * the active profile's live source, or a source built for the call and
     * disposed after it — never published, so nothing else switches. Null
     * when the profile is gone or its credentials can't be read.
     */
    suspend fun <T> withSourceFor(id: String, block: suspend (MusicSource) -> T): T? {
        val active = _activeSource.value
        if (id == _activeProfileId.value && active != null) return block(active)
        val profile = profileDao.getById(id) ?: return null
        val source = withContext(Dispatchers.IO) { buildSource(profile) } ?: return null
        return try {
            block(source)
        } finally {
            runCatching { source.dispose() }
        }
    }

    private val spotifyPeekLock = Mutex()

    /**
     * What a signed-in Spotify account other than the one in use is playing
     * (owner 2026-11-10: Home's header shows it for 5 s). One `GET /me/player`
     * per such account, with its stored token: nothing connects to Spotify, so
     * nothing wakes it. A token renewed on the way is stored before this
     * returns, and [switchTo] waits for a look in progress. Null when nothing
     * plays or pauses on any of them, or the active account is Spotify.
     */
    suspend fun peekSpotifyElsewhere(): com.gpo.yoin.data.source.spotify.SpotifyElsewhere? =
        spotifyPeekLock.withLock {
            val activeId = _activeProfileId.value
            val active = activeId?.let { profileDao.getById(it) }
            if (active?.provider == MediaId.PROVIDER_SPOTIFY) return@withLock null
            val answers = profileDao.getAll()
                .filter { it.id != activeId && it.provider == MediaId.PROVIDER_SPOTIFY }
                .mapNotNull { profile -> peekSpotify(profile) }
            com.gpo.yoin.data.source.spotify.pickSpotifyElsewhere(answers)
        }

    private suspend fun peekSpotify(profile: Profile): com.gpo.yoin.data.source.spotify.SpotifyElsewhere? {
        val credentials = withContext(Dispatchers.IO) { decodeCredentials(profile) }
            as? ProfileCredentials.Spotify ?: return null
        if (credentials.revoked) return null
        val httpClient = spotifyHttpClientProvider()
        val client = com.gpo.yoin.data.source.spotify.SpotifyApiClient(
            httpClient = httpClient,
            authService = com.gpo.yoin.data.source.spotify.SpotifyAuthService(httpClient),
            initialCredentials = credentials,
            clientIdProvider = spotifyClientIdProvider,
            // Stored before the read goes on (not launched): a switch right
            // after must build from the renewed token.
            onCredentialsRefreshed = { refreshed -> persistCredentialsSilently(profile.id, refreshed) },
            onCredentialsRevoked = { markSpotifyProfileRevoked(profile.id) },
            rateLimitGate = spotifyRateLimitGate,
            rateLimitProfileId = profile.id,
        )
        val state = try {
            withTimeoutOrNull(SPOTIFY_PEEK_TIMEOUT_MS) { client.getPlaybackState() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        return state?.toElsewhere(profile.id)
    }

    private fun buildSource(profile: Profile): MusicSource? {
        val credentials = decodeCredentials(profile) ?: return null
        return buildSource(profile, credentials)
    }

    private fun buildSource(profile: Profile, credentials: ProfileCredentials): MusicSource {
        return when (credentials) {
            is ProfileCredentials.AppleMusic -> com.gpo.yoin.data.source.applemusic.AppleMusicSource(
                credentials = credentials,
                nameRegion = { appleMusicNameRegion(profile.id) },
            )
            is ProfileCredentials.Subsonic -> SubsonicMusicSource(
                credentials = ServerCredentials(
                    serverUrl = credentials.serverUrl,
                    username = credentials.username,
                    password = credentials.password,
                ),
                apiFactory = { provider ->
                    SubsonicApiFactory.create(
                        credentialsProvider = provider,
                        loggingEnabled = false,
                        baseHttpClient = subsonicBaseHttpClientProvider(),
                    )
                },
                profileId = profile.id,
            )
            is ProfileCredentials.Spotify -> com.gpo.yoin.data.source.spotify.SpotifyMusicSource(
                initialCredentials = credentials,
                clientIdProvider = spotifyClientIdProvider,
                httpClient = spotifyHttpClientProvider(),
                profileId = profile.id,
                rateLimitGate = spotifyRateLimitGate,
                onCredentialsPersisted = { refreshed ->
                    scope.launch {
                        persistCredentialsSilently(profile.id, refreshed)
                    }
                },
                onCredentialsRevoked = {
                    scope.launch {
                        markSpotifyProfileRevoked(profile.id)
                    }
                },
            )
        }
    }

    /**
     * Mark a Spotify profile's stored credentials as revoked so the next
     * UI render knows to surface a Reconnect affordance. Decoded blob is
     * re-encoded with `revoked = true` and written back via
     * [persistCredentialsSilently] so the active source isn't rebuilt
     * (the in-memory tokens are already useless either way).
     *
     * No-op if the profile no longer exists, was deleted, or is not a
     * Spotify profile.
     */
    suspend fun markSpotifyProfileRevoked(id: String) {
        val profile = profileDao.getById(id) ?: return
        val credentials = decodeCredentials(profile) as? ProfileCredentials.Spotify
            ?: return
        if (credentials.revoked) return
        persistCredentialsSilently(id, credentials.copy(revoked = true))
        // The row is unchanged: what reads the credentials reads them again.
        _credentialsRevision.update { revision -> revision + 1 }
    }

    sealed interface SwitchState {
        data object Idle : SwitchState

        data class Switching(val profileId: String, val stage: Stage) : SwitchState

        data class Error(val profileId: String, val message: String) : SwitchState

        enum class Stage {
            /** The outgoing account's playback is let go. */
            Preparing,

            /** The target's source is built and its server asked (a ping). */
            Connecting
        }
    }

    companion object {
        const val MAX_PROFILES = 5

        /**
         * Sentinel value persisted in `Profile.credentialsJson` when the
         * profile's secrets have been moved to [credentialsStore].
         * Pre-3D rows hold an inline JSON blob; post-migration rows hold
         * exactly this string. Public so tests and DAO assertions can
         * reference it without re-deriving the literal.
         */
        const val STORE_MARKER_V1 = "store:v1"

        private const val PING_TIMEOUT_MS = 8_000L
        private const val PRIME_TIMEOUT_MS = 8_000L
        private const val SPOTIFY_PEEK_TIMEOUT_MS = 5_000L
    }
}

class ProfileLimitReachedException(val limit: Int) :
    Exception("Cannot add more than $limit profiles")

/**
 * `AEADBadTagException` is AndroidKeyStore 在 AES-GCM 模式下解不开
 * ciphertext（tag 对不上）时抛的，最典型的触发条件是「换机恢复」——
 * 本地加密 blob 被 backup / restore 带过来，但 keystore 里的 v1 密钥
 * 没跟过来。用 class FQN 字符串匹配，避免 import 到不同 Android 版本
 * 搬家了位置的类。
 */
private fun Throwable.isAeadBadTag(): Boolean {
    var cursor: Throwable? = this
    while (cursor != null) {
        if (cursor::class.java.name.endsWith("AEADBadTagException") ||
            cursor::class.java.name.endsWith("BadPaddingException")
        ) {
            return true
        }
        cursor = cursor.cause
    }
    return false
}
