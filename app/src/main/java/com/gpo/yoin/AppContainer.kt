package com.gpo.yoin

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.room.Room
import com.gpo.yoin.data.local.YoinDatabaseMigrations
import com.gpo.yoin.data.notes.LocalMentionResolver
import com.gpo.yoin.data.notes.MentionAccount
import com.gpo.yoin.data.notes.MentionResolver
import com.gpo.yoin.data.notes.NoteBacklinkRepository
import com.gpo.yoin.data.notes.RoomMentionNameLookup
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.album.TrackAlbumLinkEnricher
import com.gpo.yoin.data.album.LinkedSongRatings
import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.migration.spotoolfy.IcuWordSegmenter
import com.gpo.yoin.data.migration.spotoolfy.SpotoolfyImporter
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.offline.DownloadSettingsStore
import com.gpo.yoin.data.offline.OfflineCollection
import com.gpo.yoin.data.offline.OfflineDownloads
import com.gpo.yoin.data.profile.AndroidKeyStoreCredentialsCipher
import com.gpo.yoin.data.profile.EncryptedProfileCredentialsCodec
import com.gpo.yoin.data.profile.FileBackedProfileCredentialsStore
import com.gpo.yoin.data.profile.PlaintextProfileCredentialsCodec
import com.gpo.yoin.data.profile.AppleMusicNameRegionStore
import com.gpo.yoin.data.profile.ProfileAvatarStore
import com.gpo.yoin.data.profile.ProfileCredentialsCodec
import com.gpo.yoin.data.profile.ProfileCredentialsStore
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SharedPrefsProfileActiveIdStore
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.integration.neodb.NeoDBApi
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.integration.neodb.NeoDbRestoreGuard
import com.gpo.yoin.data.integration.neodb.NeoDbTokenStore
import com.gpo.yoin.data.integration.neodb.NeoDbVoicesService
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.FileAiProviderStore
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.repository.RoomLibraryRecentsSource
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.data.memory.LedgerAlbumLookup
import com.gpo.yoin.data.echoes.LibraryAlbumDateBackfill
import com.gpo.yoin.data.echoes.EchoesRepository
import com.gpo.yoin.data.echoes.EchoesSnapshotStore
import com.gpo.yoin.data.source.spotify.SpotifyAuthConfig
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.sync.CloudSyncManager
import com.gpo.yoin.perf.YoinPerfHttp
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.player.AudioVisualizerManager
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.PlaybackEvent
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.SpotifyConnectFailure
import com.gpo.yoin.player.scrobble.FilePendingScrobbleStore
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.player.scrobble.SourceScrobbleTarget
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.experience.MotionCapabilityProvider
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.library.LibraryOpenStore
import com.gpo.yoin.ui.library.PlaylistDeletions
import com.gpo.yoin.ui.library.LibrarySortStore
import com.gpo.yoin.ui.library.SharedPrefsLibraryOpenStore
import com.gpo.yoin.ui.library.SharedPrefsLibrarySortStore
import com.gpo.yoin.ui.memories.AlbumMemoryTitleResolver
import com.gpo.yoin.ui.memories.MemoriesDeckCoordinator
import com.gpo.yoin.ui.theme.PlaybackThemeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.File
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AppContainer(private val context: Context) {

    /** Whose turn Home's memory 1×2s are: the next each app start or return after half an hour away. */
    val jbiMemoryTurn: com.gpo.yoin.ui.home.JbiMemoryTurn by lazy {
        com.gpo.yoin.ui.home.JbiMemoryTurn(context.getSharedPreferences("yoin_home_jbi", Context.MODE_PRIVATE)).also { turn ->
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(turn)
        }
    }

    private val applicationScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Stops the app-wide work and waits, briefly, for what is already running. Only
     * [YoinApplication.onTerminate] calls it, and only an emulated process ever gets that call
     * (Robolectric, after each test): a query still running here when the test ends would reach
     * the database Robolectric resets between tests, and its exception would fail whichever
     * coroutine test came next.
     */
    internal fun stopForTermination() {
        runBlocking {
            withTimeoutOrNull(TERMINATION_WAIT_MS) { applicationScope.coroutineContext.job.cancelAndJoin() }
        }
    }

    private val _profileStartupDone = MutableStateFlow(false)

    /**
     * True once this launch's profile migrations have run — the legacy Apple
     * Music validation migration can still ADD a profile, so the first-run
     * landing waits for this before deciding there is no account.
     */
    val profileStartupDone: StateFlow<Boolean> get() = _profileStartupDone

    val spotifyRateLimitGate: SpotifyRateLimitGate by lazy { SpotifyRateLimitGate() }

    val database: YoinDatabase by lazy {
        Room.databaseBuilder(context, YoinDatabase::class.java, "yoin-database")
            .addMigrations(*YoinDatabaseMigrations.ALL)
            .addCallback(YoinDatabaseMigrations.createCallback)
            // v11 冻结了 0.3 schema；0.5 上架前的备份降级保险（用户拿着 v11
            // 备份在旧版设备恢复）走这条：数据丢但应用不崩。没数据丢失比
            // 崩溃到用户面前可接受。
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = false)
            .build()
    }

    /** Spotoolfy → Yoin (docs/spotoolfy-migration.md): staged in the landing, written once Spotify connects. */
    val spotoolfyImporter: SpotoolfyImporter by lazy {
        SpotoolfyImporter(
            database = database,
            directory = File(context.noBackupFilesDir, "spotoolfy-import"),
            segmenter = IcuWordSegmenter(),
        )
    }

    /**
     * A first run that ended between Spotify connecting and its Spotoolfy file going in: the landing never comes
     * back once an account exists, so the staged file goes into the Spotify account that run added, here, off any
     * screen's lifetime. Nothing staged, nothing happens.
     */
    fun resumeInterruptedSpotoolfyImport() {
        applicationScope.launch {
            val spotify = profileManager.profiles.first()
                .filter { it.provider == MediaId.PROVIDER_SPOTIFY }
                .maxByOrNull { it.createdAt }
            val unknownTitle = context.getString(R.string.landing_spotoolfy_unknown_title)
            val result = runCatching { spotoolfyImporter.resumeInterrupted(spotify?.id, unknownTitle) }.getOrNull()
            if (result is SpotoolfyImporter.CommitResult.Committed) trackAlbumLinkEnricher.kick()
        }
    }

    /** After a backup restore, drops the old phone's NeoDB dirty flags ([NeoDbRestoreGuard]). */
    fun clearNeoDbPendingAfterRestore() {
        applicationScope.launch {
            runCatching {
                NeoDbRestoreGuard.clearIfRestored(context.noBackupFilesDir) {
                    database.albumRatingDao().clearAllNeoDbPending()
                }
            }
        }
    }

    /** Albums for tracks noted or rated but never played here (imports above all), looked up in the background. */
    val trackAlbumLinkEnricher: TrackAlbumLinkEnricher by lazy {
        TrackAlbumLinkEnricher(
            links = database.trackAlbumLinkDao(),
            notes = database.songNoteDao(),
            activeSource = profileManager.activeSource,
            activeProfileId = profileManager.activeProfileId,
            scope = applicationScope,
        ).also { enricher ->
            // A newly active account (one just added in the landing included) gets its pass at once.
            applicationScope.launch { profileManager.activeProfileId.collect { enricher.kick() } }
        }
    }

    private val _musicConfigurationRevision = MutableStateFlow(0L)
    private val _playlistMutationRevision = MutableStateFlow(0L)

    /**
     * Increments whenever the active profile's configuration changes (switch,
     * credential edit of the active profile, delete-of-active). Feature VMs
     * subscribe via `YoinNavHost` to refresh their content.
     */
    val musicConfigurationRevision: StateFlow<Long> = _musicConfigurationRevision.asStateFlow()
    val playlistMutationRevision: StateFlow<Long> = _playlistMutationRevision.asStateFlow()

    fun notifyMusicConfigurationChanged() {
        _musicConfigurationRevision.value += 1
    }

    fun notifyPlaylistMutation() {
        _playlistMutationRevision.value += 1
    }

    /**
     * One-line notices that outlive their page (ui/common/AppNotices.kt): the
     * window in front shows each, once, on its own snackbar (ShowAppNotices).
     */
    val appNotices: AppNotices = AppNotices()

    /** Playlist deletions that outlive the page they start on (PlaylistDeletions). */
    val playlistDeletions: PlaylistDeletions by lazy {
        PlaylistDeletions(
            scope = applicationScope,
            currentProfileId = repository::currentProfileId,
            deleterForCurrentAccount = repository::playlistDeleterForCurrentAccount,
            notices = appNotices,
            onDeleted = ::notifyPlaylistMutation,
        )
    }

    /**
     * Legacy plaintext codec — used only by the one-shot startup
     * migration to thaw inline `credentialsJson` blobs persisted by
     * pre-3D builds. Steady-state read/write traffic goes through
     * [credentialsStore], not this codec.
     */
    private val legacyCredentialsCodec: ProfileCredentialsCodec = PlaintextProfileCredentialsCodec()

    /**
     * Encrypted credential persistence (Batch 3D).
     *
     * Files live under `noBackupFilesDir/profile_credentials/` so
     * Android's auto-backup pipeline excludes them — secrets stay
     * device-local and require re-authorisation after a device restore,
     * even though the profile metadata in Room rides the backup.
     *
     * Wire-up order: [AndroidKeyStoreCredentialsCipher] (raw AES-GCM) →
     * [EncryptedProfileCredentialsCodec] (envelope) →
     * [FileBackedProfileCredentialsStore] (per-profile `.bin` files).
     */
    private val credentialsStore: ProfileCredentialsStore by lazy {
        FileBackedProfileCredentialsStore(
            storageDir = java.io.File(context.noBackupFilesDir, "profile_credentials"),
            codec = EncryptedProfileCredentialsCodec(
                cipher = AndroidKeyStoreCredentialsCipher(),
            ),
        )
    }

    private val spotifyHttpClient: OkHttpClient by lazy {
        com.gpo.yoin.data.remote.YoinNetworkCore.newApiBuilder()
            .cache(
                Cache(
                    directory = File(context.cacheDir, "http/spotify"),
                    maxSize = ProviderHttpCacheBytes,
                ),
            )
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            // Debug-only `http` timing marks; null (nothing added) in release.
            .apply { YoinPerfHttp.interceptor()?.let(::addInterceptor) }
            .build()
    }

    private val subsonicBaseHttpClient: OkHttpClient by lazy {
        com.gpo.yoin.data.remote.YoinNetworkCore.newApiBuilder()
            .cache(
                Cache(
                    directory = File(context.cacheDir, "http/subsonic"),
                    maxSize = ProviderHttpCacheBytes,
                ),
            )
            // Debug-only `http` timing marks, ahead of the auth interceptor
            // SubsonicApiFactory appends (the query is never logged anyway).
            .apply { YoinPerfHttp.interceptor()?.let(::addInterceptor) }
            .build()
    }

    /**
     * Current Spotify OAuth client id. Resolves user-entered value from the
     * `spotify_config` Room row; falls back to the dev-time
     * `BuildConfig.SPOTIFY_CLIENT_ID` when the user hasn't set one. Refresh
     * loops and the OAuth activity both read this.
     */
    val spotifyClientIdFlow: StateFlow<String> by lazy {
        database.spotifyConfigDao().getConfig()
            .map { it?.clientId?.takeIf { id -> id.isNotBlank() } ?: SpotifyAuthConfig.FALLBACK_CLIENT_ID }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = SpotifyAuthConfig.FALLBACK_CLIENT_ID,
            )
    }

    init {
        // Warm `spotifyClientIdFlow` on `applicationScope` so Room starts emitting immediately
        // without constructing `YoinDatabase` synchronously on the Application.onCreate() main thread.
        applicationScope.launch {
            @Suppress("UNUSED_EXPRESSION")
            spotifyClientIdFlow
        }
    }

    /**
     * Registers background startup observers without constructing [lyricHighlightProcessor] (and its
     * [repository] / [database] / [playbackManager] graph) synchronously during Application.onCreate().
     * Lifecycle callbacks and [LyricHighlightProcessor] calls stay strictly ordered on Main.
     */
    internal fun startBackgroundServices() {
        startPendingRatingRetries()
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(
            com.gpo.yoin.data.highlight.LazyForegroundLifecycleObserver(
                scope = applicationScope,
                factory = { lyricHighlightProcessor },
                onForeground = { it.onForeground() },
                onBackground = { it.onBackground() },
            ),
        )
    }

    /**
     * Latest non-transient connect failure for the Spotify backend. Drives
     * the sticky parts of [spotifyProviderStatus] (app-missing / premium
     * required / auth failure). Transient transport errors are kept out of
     * this store so retrying a connection doesn't need a manual reset.
     */
    private val _lastSpotifyStickyFailure = MutableStateFlow<SpotifyConnectFailure?>(null)

    /**
     * Single source of truth for "can the user use Spotify right now?".
     * Composed from:
     *  - active profile's provider (only evaluated when Spotify is active)
     *  - [spotifyClientIdFlow]: any blank value produces [SpotifyProviderStatus.NoClientId]
     *  - [_lastSpotifyStickyFailure]: mapped into the corresponding status
     *    variant, or `Ready` when nothing sticky has been observed
     *
     * UI consumers should read this rather than independently deriving
     * equivalent checks from `spotifyClientIdFlow` +
     * `PlaybackEvent.SpotifyConnectError`.
     */
    val spotifyProviderStatus: StateFlow<SpotifyProviderStatus> by lazy {
        // Listen once — events come through PlaybackManager as the SDK
        // dispatches them; the sticky slot is the only cache we want.
        applicationScope.launch {
            playbackManager.events.collect { event ->
                when (event) {
                    is PlaybackEvent.SpotifyConnectError -> {
                        // Drop TransportFailure from the sticky slot — those
                        // usually recover on the next connect, no point
                        // surfacing a persistent badge for them.
                        val failure = event.failure
                        // The unreachable hints too: the next connect clears them.
                        if (failure !is SpotifyConnectFailure.TransportFailure &&
                            failure != SpotifyConnectFailure.SpotifyAsleep
                        ) {
                            _lastSpotifyStickyFailure.value = failure
                        }
                    }
                    is PlaybackEvent.SpotifyActionRequired -> Unit
                }
            }
        }
        // Clear the sticky slot when the client id becomes non-blank — user
        // probably just fixed the obvious cause, and we don't want a stale
        // AuthFailure to linger through the next successful connect.
        applicationScope.launch {
            spotifyClientIdFlow.collect { clientId ->
                if (clientId.isNotBlank() &&
                    _lastSpotifyStickyFailure.value == SpotifyConnectFailure.NoClientId
                ) {
                    _lastSpotifyStickyFailure.value = null
                }
            }
        }

        combine(
            profileManager.activeSource,
            spotifyClientIdFlow,
            _lastSpotifyStickyFailure,
            profileManager.reconnectReason,
        ) { source, clientId, lastFailure, reconnectReason ->
            val isSpotify = source?.id == MediaId.PROVIDER_SPOTIFY
            when {
                !isSpotify -> SpotifyProviderStatus.Ready
                // NeedsReconnect 优先级高于 clientId / lastFailure：换机恢复
                // 和 invalid_grant 都要求重授权，UI 走统一入口。
                reconnectReason != null -> SpotifyProviderStatus.NeedsReconnect(reconnectReason)
                clientId.isBlank() -> SpotifyProviderStatus.NoClientId
                lastFailure == null -> SpotifyProviderStatus.Ready
                lastFailure is SpotifyConnectFailure.NoClientId ->
                    SpotifyProviderStatus.NoClientId
                lastFailure is SpotifyConnectFailure.SpotifyAppMissing ->
                    SpotifyProviderStatus.SpotifyAppMissing
                lastFailure is SpotifyConnectFailure.PremiumRequired ->
                    SpotifyProviderStatus.NoPremium
                lastFailure is SpotifyConnectFailure.AuthFailure ->
                    SpotifyProviderStatus.AuthFailure(lastFailure.message)
                else -> SpotifyProviderStatus.Ready
            }
        }.stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = SpotifyProviderStatus.Ready,
        )
    }

    /** "Open in Yoin" and the clipboard prompt (docs/open-in-yoin.md). */
    val openInSettingsStore: com.gpo.yoin.data.openin.OpenInSettingsStore by lazy {
        com.gpo.yoin.data.openin.OpenInSettingsStore(context)
    }

    val musicLinkLookup: com.gpo.yoin.data.openin.MusicLinkLookup by lazy {
        // Yoin's public token service: a catalog read needs no account, and no Music User Token is sent.
        val tokens = com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenProvider(
            com.gpo.yoin.data.remote.applemusic.YoinTokenService.URL.toHttpUrl(),
        )
        com.gpo.yoin.data.openin.MusicLinkResolver(
            transport = OkHttpClient(),
            appleMusicCatalog = com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient(tokens::token, { null }),
            activeSpotify = { profileManager.activeSource.value },
        )
    }

    val openInCoordinator: com.gpo.yoin.data.openin.OpenInCoordinator by lazy {
        com.gpo.yoin.data.openin.OpenInCoordinator(
            scope = applicationScope,
            lookup = musicLinkLookup,
            profiles = { profileManager.profiles.first() },
            activeProfileId = { profileManager.activeProfileId.value },
        )
    }

    val clipboardLinkWatcher: com.gpo.yoin.data.openin.ClipboardLinkWatcher by lazy {
        com.gpo.yoin.data.openin.ClipboardLinkWatcher(context, openInSettingsStore, openInCoordinator, applicationScope)
    }

    /** Account pictures from their services (Spotify profile photos), by profile id. */
    val profileAvatarStore: ProfileAvatarStore by lazy { ProfileAvatarStore(context) }
    val appleMusicNameRegionStore: AppleMusicNameRegionStore by lazy { AppleMusicNameRegionStore(context) }

    val profileManager: ProfileManager by lazy {
        ProfileManager(
            profileDao = database.profileDao(),
            activeIdStore = SharedPrefsProfileActiveIdStore(context),
            credentialsStore = credentialsStore,
            legacyCodec = legacyCredentialsCodec,
            scope = applicationScope,
            spotifyClientIdProvider = { spotifyClientIdFlow.value },
            spotifyHttpClientProvider = { spotifyHttpClient },
            spotifyRateLimitGate = spotifyRateLimitGate,
            subsonicBaseHttpClientProvider = { subsonicBaseHttpClient },
            appleMusicNameRegion = { profileId -> appleMusicNameRegionStore.get(profileId) },
            onSwitchPrepare = {
                // Tear down the current playback session — its stream URLs
                // are scoped to the outgoing profile.
                playbackManager.disconnectForProfileChange()
            },
            onSwitchCommit = {
                // Fan out to feature VMs so the first render after the switch
                // shows new-profile content.
                notifyMusicConfigurationChanged()
            },
            // A deleted profile's home layout row, feed snapshot, and Library
            // opens and sort choices would otherwise be orphaned.
            onProfileDeleted = { profileId ->
                homeLayoutStore.clearLayout(profileId)
                homeSnapshotStore.delete(profileId)
                libraryOpenStore.clear(profileId)
                librarySortStore.clear(profileId)
                appleMusicNameRegionStore.remove(profileId)
                // Ratings it still owed its server can't be sent now (I10).
                database.localRatingDao().clearPendingForProfile(profileId)
            },
        ).also { manager ->
            applicationScope.launch {
                try {
                    // One-shot carry-forward: pre-3D inline credentialsJson
                    // blobs → encrypted file store + marker rows.
                    manager.runStartupMigrations()
                    // Accounts deleted before the delete cleared them still owe ratings (I10).
                    runCatching { database.localRatingDao().clearPendingForDeletedProfiles() }
                    runCatching {
                        manager.migrateAppleMusicValidation(
                            com.gpo.yoin.data.remote.applemusic.AppleMusicValidationStore(context)
                        )
                    }
                } finally {
                    _profileStartupDone.value = true
                }
            }
        }
    }

    /** Playlist backups (docs/playlist-transfer.md §7): kept in Room, synced with Cloud sync. */
    val playlistBackupStore: com.gpo.yoin.data.backup.PlaylistBackupStore by lazy {
        com.gpo.yoin.data.backup.PlaylistBackupStore(database)
    }

    /** Backs a playlist up from the playlist page; restores one from Settings › Playlist backups. */
    val playlistBackupService: com.gpo.yoin.data.backup.PlaylistBackupService by lazy {
        com.gpo.yoin.data.backup.PlaylistBackupService(profileManager, playlistBackupStore) { profile ->
            cloudSync.accountKeys.of(profile)
        }
    }

    /** Optional Google Drive sync (docs/cloud-sync.md). Constructing it does no I/O. */
    val cloudSync: CloudSyncManager by lazy {
        CloudSyncManager(
            context = context,
            database = database,
            profileManager = profileManager,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            spotifyHttpClient = { spotifyHttpClient },
        )
    }

    /** Export / import backups and Memories transfers (docs/cloud-sync.md「导出与导入」「转移 Memories」). */
    val memoriesPortability: com.gpo.yoin.data.sync.backup.MemoriesPortability by lazy {
        com.gpo.yoin.data.sync.backup.MemoriesPortability(
            context = context,
            db = database,
            profileManager = profileManager,
            cloudSync = cloudSync,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
        )
    }

    val castManager: CastManager by lazy {
        CastManager(context).also { it.initialize() }
    }

    val dlnaManager: com.gpo.yoin.player.dlna.DlnaManager by lazy {
        com.gpo.yoin.player.dlna.DlnaManager(context)
    }

    /** The system Spatializer's state and Yoin's spatial audio setting, watched for the process. */
    val spatialAudio: com.gpo.yoin.player.SpatialAudioMonitor by lazy {
        com.gpo.yoin.player.SpatialAudioMonitor(context)
    }

    /** The stream cache and the listener's downloads (Subsonic); brought up on first use. */
    val offlineDownloads: OfflineDownloads by lazy {
        OfflineDownloads(
            context = context,
            settingsStore = DownloadSettingsStore(context),
            activeProfileId = profileManager.activeProfileId,
            activeSubsonic = {
                profileManager.activeSource.value as? com.gpo.yoin.data.source.subsonic.SubsonicMusicSource
            },
            scope = applicationScope,
        ).also { it.ensureStarted() }
    }

    /**
     * Sing (karaoke) on this device: Lyra-Sing-Lite through LiteRT, separating while the song
     * plays and the mixer takes the vocal out live; finished vocal tracks are cached (player/sing/).
     * Reads a song as the player would: downloads, then the stream cache, then the network. Nothing
     * here loads LiteRT until a song is actually separated.
     */
    private var singEngineInitialized = false

    val singEngine: com.gpo.yoin.player.sing.OnDeviceSingStreamProvider by lazy {
        singEngineInitialized = true
        com.gpo.yoin.player.sing.OnDeviceSingStreamProvider.create(context, offlineDownloads, applicationScope)
    }

    /** Yoin Labs model inspection, proactive download, and removal for on-device Lyra-Sing-Lite. */
    val singModelManager: com.gpo.yoin.player.sing.SingModelManager by lazy {
        com.gpo.yoin.player.sing.SingModelManager.create(context, applicationScope) {
            if (singEngineInitialized) singEngine.invalidateModelCache()
        }
    }

    /** Cached `/api/v1/capabilities` Sing probe per active Subsonic/Lyra server URL. */
    val lyraSingCapabilities: com.gpo.yoin.player.sing.LyraSingCapabilityCache by lazy {
        com.gpo.yoin.player.sing.LyraSingCapabilityCache(subsonicBaseHttpClient)
    }

    /** Lyra server Sing path (`/api/v1/sing/{id}/...`), falling back to [singEngine] when offline. */
    val lyraSingProvider: com.gpo.yoin.player.sing.LyraSingStreamProvider by lazy {
        com.gpo.yoin.player.sing.LyraSingStreamProvider(
            credentialsProvider = {
                (profileManager.activeSource.value as? com.gpo.yoin.data.source.subsonic.SubsonicMusicSource)?.rawCredentials
            },
            httpClient = subsonicBaseHttpClient,
            fallback = singEngine,
            capabilityCache = lyraSingCapabilities,
        )
    }

    /** The Sing API a UI binds to (none yet): on/off, vocal level, status. */
    val singController: com.gpo.yoin.player.sing.SingController by lazy {
        applicationScope.launch {
            profileManager.activeSource.collect { source ->
                val subsonic = source as? com.gpo.yoin.data.source.subsonic.SubsonicMusicSource ?: return@collect
                lyraSingCapabilities.refresh(subsonic.rawCredentials)
            }
        }
        com.gpo.yoin.player.sing.SingController(
            scope = applicationScope,
            selector = com.gpo.yoin.player.sing.SingProviderSelector(
                onDevice = singEngine,
                lyra = lyraSingProvider,
                isLyraOnline = {
                    val creds = (profileManager.activeSource.value as? com.gpo.yoin.data.source.subsonic.SubsonicMusicSource)
                        ?.rawCredentials
                    lyraSingCapabilities.isSingEnabled(creds)
                },
            ),
            waitForHandover = true,
        )
    }

    val playbackManager: PlaybackManager by lazy {
        PlaybackManager(
            context = context,
            repository = repository,
            castManager = castManager,
            dlnaManager = dlnaManager,
            spotifyClientIdProvider = { spotifyClientIdFlow.value },
            scrobbleReporter = scrobbleReporter,
        ).also { playback ->
            // The Continue playing widget follows the player (it never builds one by itself).
            com.gpo.yoin.widget.WidgetNowPlaying.attach(context, playback) { repository.currentProfileId() }
        }
    }

    /** Shared Gemini Nano client serialized via its internal mutex across all on-device features. */
    private val geminiNanoModel: com.gpo.yoin.data.highlight.GeminiNanoLyricModel by lazy {
        com.gpo.yoin.data.highlight.GeminiNanoLyricModel()
    }

    /** Cached 3-slot daily Home greetings pre-generated on-device so Home opens with zero wait. */
    val homeGreetingStore: com.gpo.yoin.data.highlight.HomeGreetingStore by lazy {
        com.gpo.yoin.data.highlight.HomeGreetingStore(context)
    }

    /**
     * Gemini Nano lyric highlights for Home's 「歌词一句」 (data/highlight/): picked a few at a time while Yoin is
     * in the foreground, on devices with Nano only. Also drives once-a-day 3-slot Home greeting pre-generation.
     */
    val lyricHighlightProcessor: com.gpo.yoin.data.highlight.LyricHighlightProcessor by lazy {
        com.gpo.yoin.data.highlight.LyricHighlightProcessor(
            context = context,
            repository = repository,
            dao = database.lyricHighlightDao(),
            albumRatingDao = database.albumRatingDao(),
            model = geminiNanoModel,
            currentTrack = { playbackManager.playbackState.value.currentTrack },
            profileStartupDone = profileStartupDone,
            testMode = BuildConfig.NANO_TEST,
            playHistoryDao = database.playHistoryDao(),
            homeGreetingStore = homeGreetingStore,
        )
    }

    /** On-device suggested follow-up questions for Now Playing's About -> Ask Gemini bar. */
    val aboutFollowUpGenerator: com.gpo.yoin.data.highlight.AboutFollowUpGenerator by lazy {
        com.gpo.yoin.data.highlight.AboutFollowUpGenerator(
            model = geminiNanoModel,
            status = lyricHighlightProcessor.status,
            enabled = lyricHighlightProcessor.aboutFollowUpsEnabled,
            isForeground = {
                androidx.lifecycle.ProcessLifecycleOwner.get()
                    .lifecycle
                    .currentState
                    .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            },
        )
    }

    /**
     * Reports Subsonic plays to the server (scrobble), queueing those it can't send
     * yet in noBackupFilesDir: the queue is this device's, never restored elsewhere.
     */
    val scrobbleReporter: ScrobbleReporter by lazy {
        ScrobbleReporter(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            store = FilePendingScrobbleStore(File(context.noBackupFilesDir, "scrobble-queue.json")),
            target = { SourceScrobbleTarget.of(profileManager.activeSource.value) },
            monotonicMs = SystemClock::elapsedRealtime,
            wallMs = System::currentTimeMillis,
            log = { message, error -> Log.i("YoinScrobble", message, error) },
        ).also { reporter ->
            // Each account that becomes active (and the first at launch) sends what it missed.
            applicationScope.launch { profileManager.activeSource.collect { reporter.flush() } }
        }
    }

    /**
     * Ratings the active service hasn't taken yet (written offline, or while its server was down)
     * go out again, off the caller's thread. [YoinApplication] calls it when a network comes back;
     * [startPendingRatingRetries] when an account becomes active.
     */
    fun retryPendingRatings() {
        applicationScope.launch {
            try {
                repository.syncPendingRatings()
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // applicationScope has no handler: an escape here would take the process down.
                Log.w("YoinRatings", "Waiting ratings not sent", error)
            }
        }
    }

    /** Each account that becomes active (and the first at launch) sends the ratings it still owes its server. */
    fun startPendingRatingRetries() {
        applicationScope.launch {
            profileManager.activeSource.collect { source -> if (source != null) retryPendingRatings() }
        }
    }

    val audioVisualizerManager: AudioVisualizerManager by lazy {
        AudioVisualizerManager()
    }

    // One palette for the app session; every window shows the same scheme instance.
    val playbackThemeState: PlaybackThemeState by lazy {
        PlaybackThemeState(
            CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main),
        )
    }

    /** Once-a-day UI hints (the Now Playing "tap to expand" lyric line). */
    val lyricHintStore: com.gpo.yoin.ui.nowplaying.LyricHintStore by lazy {
        com.gpo.yoin.ui.nowplaying.SharedPrefsLyricHintStore(context)
    }

    /** Spotify Connect devices seen per account (the Devices sheet's "recently used" rows). */
    val spotifyDeviceMemory: com.gpo.yoin.ui.nowplaying.SpotifyDeviceMemory by lazy {
        com.gpo.yoin.ui.nowplaying.SharedPrefsSpotifyDeviceMemory(context)
    }

    /** Home edit-mode hints (session count, sections seen), per device. */
    val homeEditHintStore: com.gpo.yoin.ui.home.HomeEditHintStore by lazy {
        com.gpo.yoin.ui.home.SharedPrefsHomeEditHintStore(context)
    }

    /** Jump Back In cards hidden for a while from Home edit mode, per account. */
    val jbiHiddenStore: com.gpo.yoin.ui.home.JbiHiddenStore by lazy {
        com.gpo.yoin.ui.home.SharedPrefsJbiHiddenStore(context)
    }

    val experienceSessionStore: ExperienceSessionStore by lazy {
        ExperienceSessionStore()
    }

    /** Android 17's Continue On: hands playback to another device and takes it from one (docs/continue-on.md). */
    val continueOn: com.gpo.yoin.player.continueon.ContinueOn by lazy {
        com.gpo.yoin.player.continueon.ContinueOn(
            context = context,
            playback = playbackManager,
            profiles = profileManager,
            accountKey = { profile -> cloudSync.accountKeys.of(profile) },
            requestNowPlaying = experienceSessionStore::requestNowPlaying,
        )
    }

    /** The mini player's progress between position ticks, shared by every window's pill. */
    val playbackProgressSmoother: com.gpo.yoin.ui.component.PlaybackProgressSmoother by lazy {
        com.gpo.yoin.ui.component.PlaybackProgressSmoother { playbackManager.playbackState.value.duration }
    }

    val motionCapabilityProvider: MotionCapabilityProvider by lazy {
        MotionCapabilityProvider(context.applicationContext)
    }

    val geminiService: GeminiService by lazy {
        GeminiService(
            client = com.gpo.yoin.data.remote.YoinNetworkCore.newApiBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .build(),
            json = Json { ignoreUnknownKeys = true; isLenient = true },
        )
    }

    private val neoDbJson: Json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val neoDbHttpClient: OkHttpClient by lazy {
        com.gpo.yoin.data.remote.YoinNetworkCore.newApiBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // NeoDBApi 是 internal（和 internal DTO 对齐），AppContainer 只在内部
    // 构造 NeoDBSyncService 时用一次，所以这里直接 private 不对外。
    private val neoDbApi: NeoDBApi by lazy {
        NeoDBApi(client = neoDbHttpClient, json = neoDbJson)
    }

    /**
     * NeoDB token 落在 `noBackupFilesDir/neodb/token.bin`，换机恢复后需要
     * 重新登录 —— 和 profile credentials 对齐，走同一把 AES-GCM key。
     */
    internal val neoDbTokenStore: NeoDbTokenStore by lazy {
        NeoDbTokenStore(
            cipher = AndroidKeyStoreCredentialsCipher(),
            storageDir = java.io.File(context.noBackupFilesDir, "neodb"),
        )
    }

    val neoDbSyncService: NeoDBSyncService by lazy {
        NeoDBSyncService(
            api = neoDbApi,
            configDao = database.neoDbConfigDao(),
            tokenStore = neoDbTokenStore,
            mappingDao = database.externalMappingDao(),
            albumRatingDao = database.albumRatingDao(),
        )
    }

    /** Others' words on an album from NeoDB (the "别人怎么说" page); reads only, works signed out. */
    val neoDbVoicesService: NeoDbVoicesService by lazy {
        NeoDbVoicesService(
            api = neoDbApi,
            configDao = database.neoDbConfigDao(),
            tokenStore = neoDbTokenStore,
            client = neoDbHttpClient,
            json = neoDbJson,
        )
    }

    val memoriesDeckCoordinator: MemoriesDeckCoordinator by lazy {
        MemoriesDeckCoordinator(
            repository = repository,
            sessionStore = experienceSessionStore,
            titleStore = albumMemoryTitleStore,
        )
    }

    /** 回响 / Echoes' release-date table, filled in the background (data/echoes/, EchoesWork). */
    val libraryAlbumDateBackfill: LibraryAlbumDateBackfill by lazy {
        LibraryAlbumDateBackfill(database.libraryAlbumDateDao())
    }

    /** 回响 / Echoes' day: Home's section reads it (every account, the one in use first). */
    val echoesRepository: EchoesRepository by lazy {
        EchoesRepository(
            database = database,
            profileIds = {
                val active = profileManager.activeProfileId.value
                profileManager.profiles.first().map { it.id }.sortedByDescending { it == active }
            },
            lookup = LedgerAlbumLookup { profileId, provider, albumId ->
                repository.getCachedAlbumFor(profileId, MediaId(provider, albumId))?.let { album ->
                    MemoryLedgerAlbum(
                        profileId = profileId,
                        provider = provider,
                        albumId = albumId,
                        name = album.name,
                        artist = album.artist.orEmpty(),
                        coverKey = CoverRef.toStorageKey(album.coverArt),
                    )
                }
            },
        )
    }

    /** 回响 / Echoes' day, precomputed at midnight and kept for Home's first frame (EchoesWork). */
    val echoesSnapshots: EchoesSnapshotStore by lazy {
        EchoesSnapshotStore(File(context.noBackupFilesDir, "echoes_snapshot.json"), echoesRepository)
    }

    /** The user's own album Memory titles (Memories edits them; the album page's second page will too). */
    val albumMemoryTitleStore: AlbumMemoryTitleStore by lazy {
        AlbumMemoryTitleStore(database.albumMemoryTitleDao(), profileManager.activeProfileId)
    }

    /**
     * Album Memory titles exactly as Memories shows them (Home's Jump Back In card, the album page's second page).
     * Clock, zone and app language stay the defaults, as [memoriesDeckCoordinator]'s: the titles must agree.
     */
    val albumMemoryTitleResolver: AlbumMemoryTitleResolver by lazy {
        AlbumMemoryTitleResolver(
            repository = repository,
            titleStore = albumMemoryTitleStore,
            playHistoryDao = database.playHistoryDao(),
            activeProfileId = profileManager.activeProfileId,
        )
    }

    val lyricsProviderRegistry: LyricsProviderRegistry by lazy { LyricsProviderRegistry() }

    private val detailCacheStore: DetailCacheStore by lazy {
        DetailCacheStore(
            database.detailCacheDao(),
            scope = applicationScope,
            // A downloaded album or playlist keeps its page: it must open offline however long ago it was visited.
            keeps = { profileId, kind, id ->
                val offlineKind = when (kind) {
                    DetailCacheStore.KIND_ALBUM -> OfflineCollection.Kind.Album
                    DetailCacheStore.KIND_PLAYLIST -> OfflineCollection.Kind.Playlist
                    else -> null
                }
                offlineKind != null && offlineDownloads.holds(profileId, offlineKind, id)
            },
        )
    }

    val albumScrapbookSource: AlbumScrapbookSource by lazy { AlbumScrapbookSource.from(database, profileManager.activeProfileId) }

    /** Album links (owner 2026-11-29): the scrapbook's hint and ▾ 链接到… / 取消链接 (data/album/AlbumLinkStore.kt). */
    val albumLinkStore: AlbumLinkStore by lazy {
        AlbumLinkStore(
            dao = database.albumLinkDao(),
            activeProfileId = profileManager.activeProfileId,
            cachedAlbum = { profileId, id -> repository.getCachedAlbumFor(profileId, id) },
        )
    }

    /** A song's score from the copies its album is linked to, for Now Playing (data/album/LinkedSongRatings.kt). */
    val linkedSongRatings: LinkedSongRatings by lazy {
        LinkedSongRatings(
            edges = albumLinkStore::observeEdges,
            albumTracks = { id -> repository.getAlbum(id)?.tracks },
            rating = { id -> repository.getRating(id).map { it?.rating } },
        )
    }

    val homeLayoutStore: HomeLayoutStore by lazy {
        HomeLayoutStore(database.homeLayoutDao())
    }

    /**
     * Library's chosen order per profile and view: this device only, out of
     * Room and the cloud sync (Auto Backup skips it on Android 12+ only).
     */
    val librarySortStore: LibrarySortStore by lazy { SharedPrefsLibrarySortStore(context) }

    /**
     * What was opened from Library, by the id Library lists it under (Recents):
     * on this device, out of Room and the cloud sync.
     */
    val libraryOpenStore: LibraryOpenStore by lazy { SharedPrefsLibraryOpenStore(context) }

    /** Library's Recents: the visits and plays already in Room, nothing new stored. */
    val libraryRecentsSource: LibraryRecentsSource by lazy {
        RoomLibraryRecentsSource(database.activityEventDao(), database.playHistoryDao())
    }

    /**
     * Home's last feed per account (P2 PR3): JSON under `noBackupFilesDir`,
     * so it stays out of cloud backup and device transfer, and the system
     * doesn't clear it as it may cacheDir. Constructing it touches no disk;
     * Home reads it, off the main thread, when it has nothing up.
     */
    val homeSnapshotStore: HomeSnapshotStore by lazy {
        HomeSnapshotStore(
            directory = { java.io.File(context.noBackupFilesDir, HomeSnapshotStore.DIRECTORY_NAME) },
            scope = applicationScope
        )
    }

    val repository: YoinRepository by lazy {
        YoinRepository(
            activeSource = profileManager.activeSource,
            activeProfileId = profileManager.activeProfileId,
            activeSourceSettled = profileManager.activeSourceSettled,
            activeNeedsReconnect = profileManager.activeNeedsReconnect,
            database = database,
            spotifyLibrarySyncCoordinator = SpotifyLibrarySyncCoordinator(
                database = database,
                rateLimitGate = spotifyRateLimitGate,
                scope = applicationScope,
                // 回响 / Echoes: the saved albums' full release dates, which the sync reads anyway.
                onAlbumsRead = { profileId, albums ->
                    libraryAlbumDateBackfill.recordLibrary(profileId, MediaId.PROVIDER_SPOTIFY, albums)
                },
            ),
            spotifyRateLimitGate = spotifyRateLimitGate,
            geminiService = geminiService,
            songAboutEntryDao = database.songAboutEntryDao(),
            geminiConfigDao = database.geminiConfigDao(),
            lyricsCacheDao = database.lyricsCacheDao(),
            lyricsTranslationCacheDao = database.lyricsTranslationCacheDao(),
            songNoteDao = database.songNoteDao(),
            albumNoteDao = database.albumNoteDao(),
            albumRatingDao = database.albumRatingDao(),
            memoryCopyCacheDao = database.memoryCopyCacheDao(),
            neoDbSyncService = neoDbSyncService,
            lyricsProviderRegistry = lyricsProviderRegistry,
            detailCacheStore = detailCacheStore,
            aiProviderStore = aiProviderStore,
        )
    }

    /** Mentions in notes, resolved for the account in use (notes revamp; data/notes/MentionResolver). */
    val mentionResolver: MentionResolver by lazy {
        LocalMentionResolver(
            account = { profileManager.activeProfile.value?.let { MentionAccount(it.id, it.provider) } },
            names = RoomMentionNameLookup(database.noteMentionDao()),
        )
    }

    /** 被提及: the account in use's writings that mention an album, track or artist (data/notes/NoteBacklinks). */
    val noteBacklinks: NoteBacklinkRepository by lazy {
        NoteBacklinkRepository(database.noteMentionDao(), profileManager.activeProfileId)
    }

    /** AI settings v2: service, tier and the non-Gemini keys (data/local/AiProviderStore). */
    val aiProviderStore: AiProviderStore by lazy { FileAiProviderStore(context.applicationContext) }

    companion object {
        const val ProviderHttpCacheBytes: Long = 50L * 1024L * 1024L

        /** The longest [stopForTermination] waits: work held up behind the main thread gives up here. */
        private const val TERMINATION_WAIT_MS = 2_000L
    }
}
