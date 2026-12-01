package com.gpo.yoin

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
                MIGRATION_17_18,
                MIGRATION_18_19,
                MIGRATION_19_20,
                MIGRATION_20_21,
                MIGRATION_21_22,
                MIGRATION_22_23,
                MIGRATION_23_24,
                MIGRATION_24_25,
                MIGRATION_25_26,
                MIGRATION_26_27,
                MIGRATION_27_28,
                MIGRATION_28_29,
                MIGRATION_29_30,
                MIGRATION_30_31,
                MIGRATION_31_32,
                MIGRATION_32_33,
                MIGRATION_33_34,
                MIGRATION_34_35,
                MIGRATION_35_36,
                MIGRATION_36_37,
                MIGRATION_37_38,
                MIGRATION_38_39,
                com.gpo.yoin.data.local.MIGRATION_LIBRARY_ALBUM_DATES,
            )
            .addCallback(createCallback)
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

    /** Whether Now Playing opens in the side panel (its corner toggle remembers the choice). */
    val nowPlayingPanelPreference: com.gpo.yoin.ui.nowplaying.NowPlayingPanelPreference by lazy {
        com.gpo.yoin.ui.nowplaying.SharedPrefsNowPlayingPanelPreference(context)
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

        // v24 → v25: memory_copy_cache 的 PK 加 profileId。两个 Subsonic
        // profile（不同服务器）共享 provider="subsonic"，raw album id 又在
        // 同一命名空间，旧 PK (provider, entityType, entityId) 会让 B 号
        // 吃到 A 号的 Gemini 文案。SQLite 改不了 PK，旧行也没法可靠补
        // profileId —— 文案本来就是可再生的 AI 缓存，直接重建表最干净。
        // 顺带给 detail_cache.accessedAt 建索引（LRU 淘汰按它排序扫描）。
        // v25 → v26: persisted candidate pools for the home Jump Back In
        // widget grid. Written pre-shuffled at fetch time so the shelf is
        // deterministic across app opens until the pools age out — the grid
        // rotates on a TTL instead of re-rolling every cold start.
        // song_notes 加歌内时间戳：笔记锚定到歌曲时间线（时间线排序 +
        // 随播放高亮当前条）。旧行保持 NULL = 未锚定。
        // v27 → v28: Memory 卡的 AI 拟题（memoryTitle）缓存进 memory_copy_cache
        // 同表两列 —— title 与 copy 同 key 同 TTL，失效跟随各自的 promptHash。
        // 旧行 NULL = 还没拟过题，读到 NULL 走 deterministic fallback。
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_copy_cache ADD COLUMN title TEXT")
                db.execSQL("ALTER TABLE memory_copy_cache ADD COLUMN titlePromptHash TEXT")
            }
        }

        // v28 → v29: the user's own album Memory titles (album_memory_titles). One row per
        // (profile, provider, album); restoring Yoin's title deletes the row. Additive table.
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `album_memory_titles` (
                        `profileId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `provider`, `albumId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        // v29 → v30: when the album review was written (album_ratings.reviewUpdatedAt). Old reviews take their
        // row's updatedAt — the best date there is (a later rating change may have moved it).
        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE album_ratings ADD COLUMN reviewUpdatedAt INTEGER")
                db.execSQL(
                    "UPDATE album_ratings SET reviewUpdatedAt = updatedAt " +
                        "WHERE review IS NOT NULL AND TRIM(review) != ''",
                )
            }
        }

        // v30 → v31: Spotoolfy import (docs/spotoolfy-migration.md §4.6, §4.7). track_album_links lets a track
        // noted or rated but never played in Yoin find its album; import_batches / import_items are the import's
        // own bookkeeping. All three are additive. Also re-creates the activity_events cap trigger, which fresh
        // installs before v31 never got.
        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_album_links` (
                        `profileId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `provider`, `trackId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `import_batches` (
                        `batchId` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `profileId` TEXT,
                        `fileSha256` TEXT NOT NULL,
                        `importedAt` INTEGER NOT NULL,
                        `noteCount` INTEGER NOT NULL,
                        `ratingCount` INTEGER NOT NULL,
                        `summaryJson` TEXT NOT NULL,
                        PRIMARY KEY(`batchId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `import_items` (
                        `batchId` TEXT NOT NULL,
                        `targetKind` TEXT NOT NULL,
                        `targetKey` TEXT NOT NULL,
                        PRIMARY KEY(`targetKind`, `targetKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_import_items_batchId` ON `import_items` (`batchId`)")
                createActivityEventsCapTrigger(db)
            }
        }

        // v31 → v32: playlist cloud backups (docs/playlist-transfer.md §7), one row per playlist, synced as
        // playlist_backup. Additive.
        /**
         * v33: `local_ratings.rating` becomes nullable — null is "not rated",
         * 0.0 a real score. Until now a stored 0 was both: the scrapbook's
         * Clear wrote 0 ("a stored 0 is not rated"), and every surface but
         * Now Playing's bar read 0 as unrated. A stored 0 keeps that reading
         * here: it becomes NULL. SQLite can't drop NOT NULL in place, so the
         * table is rebuilt.
         */
        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_ratings_new` (
                        `profileId` TEXT NOT NULL DEFAULT '',
                        `songId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `rating` REAL,
                        `serverRating` INTEGER NOT NULL,
                        `needsSync` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `songId`, `provider`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "INSERT INTO `local_ratings_new` " +
                        "(profileId, songId, provider, rating, serverRating, needsSync, updatedAt) " +
                        "SELECT profileId, songId, provider, NULLIF(rating, 0), serverRating, needsSync, updatedAt " +
                        "FROM `local_ratings`",
                )
                db.execSQL("DROP TABLE `local_ratings`")
                db.execSQL("ALTER TABLE `local_ratings_new` RENAME TO `local_ratings`")
            }
        }

        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlist_backups` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sourceProvider` TEXT NOT NULL,
                        `sourceProfileLabel` TEXT NOT NULL,
                        `sourcePlaylistId` TEXT NOT NULL,
                        `sourceProfileId` TEXT,
                        `playlistCreatedAt` TEXT,
                        `firstBackedUpAt` INTEGER NOT NULL,
                        `lastBackedUpAt` INTEGER NOT NULL,
                        `lastChangedAt` INTEGER NOT NULL,
                        `sourceGoneAt` INTEGER,
                        `trackCount` INTEGER NOT NULL,
                        `unexportedCount` INTEGER NOT NULL,
                        `contentJson` TEXT NOT NULL,
                        `versionsJson` TEXT NOT NULL,
                        `restoresJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlist_backups_lastChangedAt` " +
                        "ON `playlist_backups` (`lastChangedAt`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlist_backups_sourceProvider_sourcePlaylistId` " +
                        "ON `playlist_backups` (`sourceProvider`, `sourcePlaylistId`)",
                )
            }
        }

        // v33 → v34: playlist_backups.sourceAccount, the account a backup came from, so two accounts' playlists
        // with the same id (Subsonic's "1") stop sharing one backup. Additive; existing rows pick theirs up on
        // their next backup.
        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `playlist_backups` ADD COLUMN `sourceAccount` TEXT")
            }
        }

        // The Jump Back In album cards keep the release's version ("全景声") for its tag.
        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `home_grid_pool_cache` ADD COLUMN `version` TEXT")
            }
        }

        // Gemini Nano lyric highlights (data/highlight/).
        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyric_highlights` (
                        `profileId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `songId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `coverArtId` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `text` TEXT,
                        `startMs` INTEGER,
                        `lyricsFingerprint` TEXT,
                        `model` TEXT,
                        `attemptedAt` INTEGER NOT NULL,
                        `lastShownAt` INTEGER,
                        PRIMARY KEY(`profileId`, `provider`, `songId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_lyric_highlights_shown` " +
                        "ON `lyric_highlights` (`profileId`, `provider`, `lastShownAt`)",
                )
            }
        }

        // Album About: the scrapbook's credits line and About card (album_about_entries).
        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `album_about_entries` (
                        `provider` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `albumDisplay` TEXT NOT NULL,
                        `artistDisplay` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `entryKey` TEXT NOT NULL,
                        `promptText` TEXT,
                        `titleText` TEXT,
                        `answerText` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`provider`, `albumId`, `kind`, `entryKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        // The "E" badge: Spotify's mirrored saved tracks and albums, and Jump Back In's pools, keep the
        // service's explicit / clean mark. Rows from before it are unknown until the next sync rewrites them.
        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `spotify_library_track_cache` ADD COLUMN `contentRating` TEXT")
                db.execSQL("ALTER TABLE `spotify_library_album_cache` ADD COLUMN `contentRating` TEXT")
                // Library's kind filter (EP / single): the saved albums keep Spotify's album_type too.
                db.execSQL("ALTER TABLE `spotify_library_album_cache` ADD COLUMN `releaseType` TEXT")
                db.execSQL("ALTER TABLE `home_grid_pool_cache` ADD COLUMN `contentRating` TEXT")
            }
        }

        // Album links (owner 2026-11-29): which album ids the listener linked as one release, one row per pair.
        val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `album_links` (
                        `profileId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `albumIdA` TEXT NOT NULL,
                        `albumIdB` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `provider`, `albumIdA`, `albumIdB`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_album_links_profileId_provider_albumIdB` " +
                        "ON `album_links` (`profileId`, `provider`, `albumIdB`)",
                )
            }
        }

        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE song_notes ADD COLUMN positionMs INTEGER")
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `home_grid_pool_cache` (
                        `profileId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `itemType` TEXT NOT NULL,
                        `itemId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT,
                        `coverArtKey` TEXT,
                        `albumId` TEXT,
                        `durationSec` INTEGER,
                        `sortOrder` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `provider`, `itemType`, `itemId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `memory_copy_cache`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_copy_cache` (
                        `profileId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `copy` TEXT NOT NULL,
                        `promptHash` TEXT NOT NULL,
                        `generatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `provider`, `entityType`, `entityId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_detail_cache_accessedAt`
                    ON `detail_cache` (`accessedAt`)
                    """.trimIndent(),
                )
            }
        }

        // v23 → v24: per-profile customizable home layout. One row per profile
        // holds the ordered/toggled section list as JSON; absence = catalog
        // defaults, so existing users keep today's home until they customize.
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `home_layout` (
                        `profileId` TEXT NOT NULL,
                        `sectionsJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `detail_cache` (
                        `profileId` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `json` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        `accessedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `kind`, `entityId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `activity_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `coverArtId` TEXT,
                        `songId` TEXT,
                        `albumId` TEXT,
                        `artistId` TEXT,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_info` (
                        `songId` TEXT NOT NULL PRIMARY KEY,
                        `creationTime` TEXT,
                        `creationLocation` TEXT,
                        `lyricist` TEXT,
                        `composer` TEXT,
                        `producer` TEXT,
                        `review` TEXT,
                        `cachedAt` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gemini_config` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `apiKey` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        // v3 → v4: add `provider` column to every table that stores a remote
        // entity id, so Subsonic / Spotify / ... data can coexist. Existing
        // rows are tagged "subsonic". Also introduces the `profiles` table.
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // local_ratings: rebuild with composite PK (songId, provider)
                db.execSQL(
                    """
                    CREATE TABLE `local_ratings_new` (
                        `songId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `rating` REAL NOT NULL,
                        `serverRating` INTEGER NOT NULL,
                        `needsSync` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`songId`, `provider`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `local_ratings_new`
                        (`songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`)
                    SELECT `songId`, 'subsonic', `rating`, `serverRating`, `needsSync`, `updatedAt`
                    FROM `local_ratings`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `local_ratings`")
                db.execSQL("ALTER TABLE `local_ratings_new` RENAME TO `local_ratings`")

                // song_info: rebuild with composite PK
                db.execSQL(
                    """
                    CREATE TABLE `song_info_new` (
                        `songId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `creationTime` TEXT,
                        `creationLocation` TEXT,
                        `lyricist` TEXT,
                        `composer` TEXT,
                        `producer` TEXT,
                        `review` TEXT,
                        `cachedAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`songId`, `provider`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `song_info_new`
                        (`songId`, `provider`, `creationTime`, `creationLocation`,
                         `lyricist`, `composer`, `producer`, `review`, `cachedAt`)
                    SELECT `songId`, 'subsonic', `creationTime`, `creationLocation`,
                           `lyricist`, `composer`, `producer`, `review`, `cachedAt`
                    FROM `song_info`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `song_info`")
                db.execSQL("ALTER TABLE `song_info_new` RENAME TO `song_info`")

                // cache_metadata: rebuild with composite PK
                db.execSQL(
                    """
                    CREATE TABLE `cache_metadata_new` (
                        `songId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        `lastAccessedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`songId`, `provider`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `cache_metadata_new`
                        (`songId`, `provider`, `title`, `artist`, `album`,
                         `fileSizeBytes`, `cachedAt`, `lastAccessedAt`)
                    SELECT `songId`, 'subsonic', `title`, `artist`, `album`,
                           `fileSizeBytes`, `cachedAt`, `lastAccessedAt`
                    FROM `cache_metadata`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `cache_metadata`")
                db.execSQL("ALTER TABLE `cache_metadata_new` RENAME TO `cache_metadata`")

                // play_history: add `provider` column in place
                db.execSQL(
                    """
                    ALTER TABLE `play_history`
                    ADD COLUMN `provider` TEXT NOT NULL DEFAULT 'subsonic'
                    """.trimIndent(),
                )

                // activity_events: add `provider` column in place
                db.execSQL(
                    """
                    ALTER TABLE `activity_events`
                    ADD COLUMN `provider` TEXT NOT NULL DEFAULT 'subsonic'
                    """.trimIndent(),
                )

                // profiles: new table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `profiles` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `provider` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `credentialsJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        // v4 → v5: single-row spotify_config table for user-supplied OAuth client id.
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_config` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `clientId` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        // v5 → v6: drop legacy single-row server_config table. Batch 3D moved
        // credentials into profile rows + encrypted file store; the remaining
        // migration tolerates inline profile blobs, but we no longer carry the
        // pre-profile plaintext table forward.
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `server_config`")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_home_album_cache` (
                        `profileId` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `artist` TEXT,
                        `artistId` TEXT,
                        `coverArtKey` TEXT,
                        `songCount` INTEGER,
                        `year` INTEGER,
                        `sortOrder` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `albumId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_home_artist_cache` (
                        `profileId` TEXT NOT NULL,
                        `artistId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `coverArtKey` TEXT,
                        `sortOrder` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `artistId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyrics_cache` (
                        `trackProvider` TEXT NOT NULL,
                        `trackRawId` TEXT NOT NULL,
                        `lyricsProvider` TEXT NOT NULL,
                        `lrc` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackProvider`, `trackRawId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_notes` (
                        `trackId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `content` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        PRIMARY KEY(`trackId`, `provider`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_song_notes_title_artist`
                    ON `song_notes` (`title`, `artist`)
                    """.trimIndent(),
                )
            }
        }

        /**
         * v10 → v11（0.3 冻结 schema，为 0.4 抛光期打基础）：
         *
         *  - `album_notes`: 专辑级多条笔记（镜像 song_notes 结构）。
         *  - `album_ratings`: 专辑 rating + review；NeoDB 双向同步的本地真源，
         *    分离 ratingNeedsSync / reviewNeedsSync 因为 Mark vs Review
         *    是两个 NeoDB 资源，离线写入时可能只脏一边。
         *  - `external_mappings`: Yoin 实体 ↔ 第三方 uuid（目前仅 NeoDB），
         *    复合 PK (provider, entityType, entityId, externalService)。
         *  - `memory_copy_cache`: 「余音 Gemini 文案」缓存；按
         *    (provider, entityType, entityId) 唯一。
         *  - `neodb_config`: 单行 BYOK 配置。v11 里还带 `accessToken` 列
         *    —— v12 会把它干掉，token 迁到 noBackupFilesDir 里的加密文件。
         *  - activity_events 加 index(provider, timestamp) 跑 Memory 抽样时
         *    不再全表扫；加 AFTER INSERT trigger 强制总条数 ≤ 10000
         *    （按 provider 分别滚动淘汰）。
         *  - play_history 加 index(provider, playedAt) 辅助历史页。
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `album_notes` (
                        `id` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `content` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `albumName` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                // v11 新表的 DEFAULT 只出现在 provider 列（和 entity 上的
                // `@ColumnInfo(defaultValue = …)` 对齐）。其它列故意不带
                // SQL DEFAULT，防止 Room schema 校验报 "expected DEFAULT …"。
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_album_notes_albumId_provider`
                    ON `album_notes` (`albumId`, `provider`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_album_notes_albumName_artist`
                    ON `album_notes` (`albumName`, `artist`)
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `album_ratings` (
                        `albumId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `rating` REAL NOT NULL,
                        `review` TEXT,
                        `neoDbReviewUuid` TEXT,
                        `ratingNeedsSync` INTEGER NOT NULL,
                        `reviewNeedsSync` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`albumId`, `provider`)
                    )
                    """.trimIndent(),
                )

                // external_mappings 是「多对一」关联表：多个 Yoin 实体可以
                // 共享同一个 externalId（Subsonic 版 + Spotify 版同一张专辑
                // 指向同一个 NeoDB uuid）。PK 以 (externalService, externalId,
                // ...) 打头锚定 external 侧，正查走 PK 前缀；反查走
                // UNIQUE INDEX 保证「每个 Yoin 实体 per service 最多一个 uuid」。
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `external_mappings` (
                        `externalService` TEXT NOT NULL,
                        `externalId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `syncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`externalService`, `externalId`, `provider`, `entityType`, `entityId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_external_mappings_yoin_entity`
                    ON `external_mappings` (`provider`, `entityType`, `entityId`, `externalService`)
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_copy_cache` (
                        `provider` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `copy` TEXT NOT NULL,
                        `promptHash` TEXT NOT NULL,
                        `generatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`provider`, `entityType`, `entityId`)
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `neodb_config` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `instance` TEXT NOT NULL DEFAULT 'https://neodb.social',
                        `accessToken` TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_activity_events_provider_timestamp`
                    ON `activity_events` (`provider`, `timestamp`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_play_history_provider_playedAt`
                    ON `play_history` (`provider`, `playedAt`)
                    """.trimIndent(),
                )

                // 滚动淘汰：每插一条新 activity_event，若总数超过 10000
                // 就按 (timestamp ASC, id ASC) 顺序淘汰最老的。触发器
                // 全局（不按 provider 分），因为 Memory 的候选池由 provider
                // 过滤决定；整表容量才是真正的上限。
                createActivityEventsCapTrigger(db)
            }
        }

        /** 滚动淘汰 activity_events 的目标上限。 */
        const val ACTIVITY_EVENTS_CAP: Int = 10_000

        /**
         * activity_events 的滚动淘汰触发器。Room 只建实体表，不建触发器：v11 起的老库由
         * MIGRATION_10_11 建，全新安装由 [createCallback] 建，v31 再补一次（之前的全新安装缺它）。
         */
        fun createActivityEventsCapTrigger(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `trg_activity_events_cap`
                AFTER INSERT ON `activity_events`
                WHEN (SELECT COUNT(*) FROM `activity_events`) > $ACTIVITY_EVENTS_CAP
                BEGIN
                    DELETE FROM `activity_events`
                    WHERE `id` IN (
                        SELECT `id` FROM `activity_events`
                        ORDER BY `timestamp` ASC, `id` ASC
                        LIMIT ((SELECT COUNT(*) FROM `activity_events`) - $ACTIVITY_EVENTS_CAP)
                    );
                END
                """.trimIndent(),
            )
        }

        /** 全新安装：Room 建完表之后补上实体之外的东西。 */
        val createCallback = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                createActivityEventsCapTrigger(db)
            }
        }

        /**
         * v11 → v12：把 `neodb_config.accessToken` 列干掉。Token 改走
         * [com.gpo.yoin.data.integration.neodb.NeoDbTokenStore] 落到
         * `noBackupFilesDir`，和 profile credentials 一样不进云备份。
         *
         * 迁移逻辑：用户在 0.3 开发版里已经填过的 token 直接丢弃（我们
         * 不自动搬家到加密文件 —— Room 是 backup inclusion zone，丢掉
         * 相对更干净），下次打开 Settings 重新登录即可。Release 前没有
         * 正式用户，这个 trade-off 可接受。
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE `neodb_config_new` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `instance` TEXT NOT NULL DEFAULT 'https://neodb.social'
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `neodb_config_new` (`id`, `instance`)
                    SELECT `id`, `instance` FROM `neodb_config`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `neodb_config`")
                db.execSQL("ALTER TABLE `neodb_config_new` RENAME TO `neodb_config`")
            }
        }

        /**
         * v12 → v13：给 `play_history` / `activity_events` 补 `profileId`。
         *
         * 之前 Memory / Recent Activity 只按 provider 过滤；一旦用户配置两个
         * 同 provider profile（尤其两台 Subsonic 服务器），历史与 Memory
         * 就会串内容。v13 开始这些行为改按 `(profileId, provider)` 共同分区。
         *
         * 历史行回填默认值空串：旧数据保留但不会再命中任何真实 active
         * profile；用户切到新版本后产生的新播放记录会带上正确 profileId。
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE `play_history`
                    ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    ALTER TABLE `activity_events`
                    ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''
                    """.trimIndent(),
                )
                db.execSQL("DROP INDEX IF EXISTS `index_play_history_provider_playedAt`")
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_play_history_profileId_provider_playedAt`
                    ON `play_history` (`profileId`, `provider`, `playedAt`)
                    """.trimIndent(),
                )
                db.execSQL("DROP INDEX IF EXISTS `index_activity_events_provider_timestamp`")
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_activity_events_profileId_provider_timestamp`
                    ON `activity_events` (`profileId`, `provider`, `timestamp`)
                    """.trimIndent(),
                )
            }
        }

        /**
         * v13 → v14：把 `local_ratings.rating` 从旧五分制翻到十分制。
         *
         * `serverRating` 继续保存 provider-native 值（Subsonic 0–5），所以
         * 这里只改本地 UI / 聚合语义，不碰同步字段。旧数据统一乘 2，避免升级后
         * 3.7 之类的历史评分被误当成 3.7/10 显示。
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    UPDATE `local_ratings`
                    SET `rating` = CASE
                        WHEN `rating` > 0 THEN MIN(`rating` * 2.0, 10.0)
                        ELSE `rating`
                    END
                    """.trimIndent(),
                )
            }
        }

        /**
         * v14 → v15：把 `song_info` 按 `(songId, provider)` 键的结构化表替换
         * 成 `song_about_entries` —— 一张统一的 Q&A 表，canonical About 字段
         * 和用户 Ask Gemini 问答合并一起，按 normalized `title + artist + album`
         * 为 key。重新以元数据而非 provider 身份缓存，因为 Gemini Grounding
         * 用元数据匹配；不同 profile/provider 播同一首歌应该共享缓存。
         *
         * 旧 `song_info` 直接 drop：要把 6 列结构化数据转成 canonical 行，必须
         * 补一次 title/artist/album lookup；在 release 前用户量小，下次打开
         * About 重新抓一下就好，不值得加 JOIN 逻辑。
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `song_info`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_about_entries` (
                        `titleKey` TEXT NOT NULL,
                        `artistKey` TEXT NOT NULL,
                        `albumKey` TEXT NOT NULL,
                        `titleDisplay` TEXT NOT NULL,
                        `artistDisplay` TEXT NOT NULL,
                        `albumDisplay` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `entryKey` TEXT NOT NULL,
                        `promptText` TEXT,
                        `answerText` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`titleKey`, `artistKey`, `albumKey`, `kind`, `entryKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_about_lookup`
                    ON `song_about_entries` (`titleKey`, `artistKey`, `albumKey`, `kind`, `updatedAt`)
                    """.trimIndent(),
                )
            }
        }

        /**
         * v15 → v16：`song_about_entries.titleText` —— Gemini 为每条 ask 生成
         * 的简洁标题。之前 ask 行 UI 直接把用户原始问题当大标题展示，长问题
         * 堆起来丑。现在 Gemini 返回 `[TITLE]+[ANSWER]` 双 tag，title 做成
         * 界面上方的 headline，answer 走正文。
         *
         * Canonical 行填 NULL（它们按 entryKey 走固定 label）。已存在的 ask
         * 行也先填 NULL —— UI 回退到 `promptText`，不中断现有缓存。
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE `song_about_entries`
                    ADD COLUMN `titleText` TEXT
                    """.trimIndent(),
                )
            }
        }

        /**
         * v16 → v17：把用户私有数据补成真正 profile-local。
         *
         * 播放历史和 activity_events 在 v13 已经带 `(profileId, provider)`；
         * 这里把评分、专辑长评和 notes 也收进同一作用域，避免两个同
         * provider profile 之间串 Memory 信号。旧行按同 provider 最早创建
         * 的 profile 回填；找不到 profile 时保留空串，数据不丢但不会命中
         * 正常 active profile。
         */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migratePrivateDataToProfileScope(db)
            }
        }

        /**
         * v17 → v18：修复开发版中已经发布过 `version=17` 但 identity hash
         * 仍对应旧 provider-local 私有表的设备。Room 看到同 version/hash
         * 不一致时不会自动跑 v16→v17，因此需要 bump 一版，让已安装的
         * v17 数据库有机会补齐 profile-local 表结构。
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migratePrivateDataToProfileScope(db)
            }
        }

        /**
         * v18 → v19：缓存 Gemini 歌词翻译。Key 包含源歌词 hash、目标语言和模型，
         * 避免手动换词或模型升级后复用过期翻译。
         */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyrics_translation_cache` (
                        `trackProvider` TEXT NOT NULL,
                        `trackRawId` TEXT NOT NULL,
                        `sourceHash` TEXT NOT NULL,
                        `targetLanguage` TEXT NOT NULL,
                        `model` TEXT NOT NULL,
                        `translationsJson` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackProvider`, `trackRawId`, `sourceHash`, `targetLanguage`, `model`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * v19 → v20：Gemini 输出统一目标语言。默认保持 Settings/UI 当前英语
         * 语境；用户可在 Settings → AI Features 切换。
         */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE `gemini_config`
                    ADD COLUMN `targetLanguage` TEXT NOT NULL DEFAULT 'English'
                    """.trimIndent(),
                )
            }
        }

        /**
         * v20 → v21：歌词缓存记住 provider 内部 song id。这样用户手动选中某条
         * QQ / 网易云歌词后，翻译可以回到同一条 provider 记录，而不是重新搜索。
         */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE `lyrics_cache`
                    ADD COLUMN `lyricsProviderSongId` TEXT
                    """.trimIndent(),
                )
            }
        }

        /**
         * v21 → v22：Spotify Library 持久缓存（按 profile 隔离），支撑
         * cache-first Library 浏览、favorite 对账与 429 backoff。
         */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_library_sync_meta` (
                        `profileId` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        `backoffUntilMs` INTEGER NOT NULL,
                        `lastSyncError` TEXT,
                        PRIMARY KEY(`profileId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_library_track_cache` (
                        `profileId` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `title` TEXT,
                        `artist` TEXT,
                        `artistId` TEXT,
                        `album` TEXT,
                        `albumId` TEXT,
                        `coverArtKey` TEXT,
                        `durationSec` INTEGER,
                        `addedAt` TEXT,
                        `isSaved` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        `pendingFavoriteAction` INTEGER NOT NULL,
                        `lastSyncError` TEXT,
                        PRIMARY KEY(`profileId`, `trackId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_library_album_cache` (
                        `profileId` TEXT NOT NULL,
                        `albumId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `artist` TEXT,
                        `artistId` TEXT,
                        `coverArtKey` TEXT,
                        `songCount` INTEGER,
                        `year` INTEGER,
                        `isSaved` INTEGER NOT NULL,
                        `addedAt` TEXT,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `albumId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_library_artist_cache` (
                        `profileId` TEXT NOT NULL,
                        `artistId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `albumCount` INTEGER,
                        `coverArtKey` TEXT,
                        `isFollowed` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `artistId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spotify_library_playlist_cache` (
                        `profileId` TEXT NOT NULL,
                        `playlistId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `owner` TEXT,
                        `coverArtKey` TEXT,
                        `songCount` INTEGER,
                        `durationSec` INTEGER,
                        `canWrite` INTEGER NOT NULL,
                        `snapshotId` TEXT,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`profileId`, `playlistId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private fun migratePrivateDataToProfileScope(db: SupportSQLiteDatabase) {
            rebuildLocalRatingsForProfileScope(db)
            rebuildAlbumRatingsForProfileScope(db)
            ensureSongNotesProfileScope(db)
            ensureAlbumNotesProfileScope(db)
        }

        private fun rebuildLocalRatingsForProfileScope(db: SupportSQLiteDatabase) {
            val columns = db.tableColumns("local_ratings")
            if ("songId" !in columns) return
            val profileIdExpression = profileIdExpressionForProviderBackfill(
                tableName = "local_ratings",
                providerColumn = "provider",
                hasProfileIdColumn = "profileId" in columns,
            )
            db.execSQL("DROP TABLE IF EXISTS `local_ratings_new`")
            db.execSQL(
                """
                CREATE TABLE `local_ratings_new` (
                    `profileId` TEXT NOT NULL DEFAULT '',
                    `songId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL DEFAULT 'subsonic',
                    `rating` REAL NOT NULL,
                    `serverRating` INTEGER NOT NULL,
                    `needsSync` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `songId`, `provider`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT OR REPLACE INTO `local_ratings_new`
                    (`profileId`, `songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`)
                SELECT
                    $profileIdExpression,
                    `songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`
                FROM `local_ratings`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `local_ratings`")
            db.execSQL("ALTER TABLE `local_ratings_new` RENAME TO `local_ratings`")
        }

        private fun rebuildAlbumRatingsForProfileScope(db: SupportSQLiteDatabase) {
            val columns = db.tableColumns("album_ratings")
            if ("albumId" !in columns) return
            val profileIdExpression = profileIdExpressionForProviderBackfill(
                tableName = "album_ratings",
                providerColumn = "provider",
                hasProfileIdColumn = "profileId" in columns,
            )
            db.execSQL("DROP TABLE IF EXISTS `album_ratings_new`")
            db.execSQL(
                """
                CREATE TABLE `album_ratings_new` (
                    `profileId` TEXT NOT NULL DEFAULT '',
                    `albumId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL DEFAULT 'subsonic',
                    `rating` REAL NOT NULL,
                    `review` TEXT,
                    `neoDbReviewUuid` TEXT,
                    `ratingNeedsSync` INTEGER NOT NULL,
                    `reviewNeedsSync` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `albumId`, `provider`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT OR REPLACE INTO `album_ratings_new`
                    (`profileId`, `albumId`, `provider`, `rating`, `review`, `neoDbReviewUuid`,
                     `ratingNeedsSync`, `reviewNeedsSync`, `updatedAt`)
                SELECT
                    $profileIdExpression,
                    `albumId`, `provider`, `rating`, `review`, `neoDbReviewUuid`,
                    `ratingNeedsSync`, `reviewNeedsSync`, `updatedAt`
                FROM `album_ratings`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `album_ratings`")
            db.execSQL("ALTER TABLE `album_ratings_new` RENAME TO `album_ratings`")
        }

        private fun ensureSongNotesProfileScope(db: SupportSQLiteDatabase) {
            val columns = db.tableColumns("song_notes")
            if ("trackId" !in columns) return
            if ("profileId" !in columns) {
                db.execSQL("ALTER TABLE `song_notes` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''")
            }
            backfillProfileIdColumn(db, tableName = "song_notes", providerColumn = "provider")
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_song_notes_title_artist`
                ON `song_notes` (`title`, `artist`)
                """.trimIndent(),
            )
            db.execSQL("DROP INDEX IF EXISTS `index_song_notes_trackId_provider`")
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_song_notes_profileId_trackId_provider`
                ON `song_notes` (`profileId`, `trackId`, `provider`)
                """.trimIndent(),
            )
        }

        private fun ensureAlbumNotesProfileScope(db: SupportSQLiteDatabase) {
            val columns = db.tableColumns("album_notes")
            if ("albumId" !in columns) return
            if ("profileId" !in columns) {
                db.execSQL("ALTER TABLE `album_notes` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''")
            }
            backfillProfileIdColumn(db, tableName = "album_notes", providerColumn = "provider")
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_album_notes_albumName_artist`
                ON `album_notes` (`albumName`, `artist`)
                """.trimIndent(),
            )
            db.execSQL("DROP INDEX IF EXISTS `index_album_notes_albumId_provider`")
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_album_notes_profileId_albumId_provider`
                ON `album_notes` (`profileId`, `albumId`, `provider`)
                """.trimIndent(),
            )
        }

        private fun backfillProfileIdColumn(
            db: SupportSQLiteDatabase,
            tableName: String,
            providerColumn: String,
        ) {
            db.execSQL(
                """
                UPDATE `$tableName`
                SET `profileId` = COALESCE((
                    SELECT `id` FROM `profiles`
                    WHERE `profiles`.`provider` = `$tableName`.`$providerColumn`
                    ORDER BY `createdAt` ASC
                    LIMIT 1
                ), '')
                WHERE `profileId` = ''
                """.trimIndent(),
            )
        }

        private fun profileIdExpressionForProviderBackfill(
            tableName: String,
            providerColumn: String,
            hasProfileIdColumn: Boolean,
        ): String {
            val profileLookup = """
                (
                    SELECT `id` FROM `profiles`
                    WHERE `profiles`.`provider` = `$tableName`.`$providerColumn`
                    ORDER BY `createdAt` ASC
                    LIMIT 1
                )
            """.trimIndent()
            return if (hasProfileIdColumn) {
                "COALESCE(NULLIF(`$tableName`.`profileId`, ''), $profileLookup, '')"
            } else {
                "COALESCE($profileLookup, '')"
            }
        }

        private fun SupportSQLiteDatabase.tableColumns(tableName: String): Set<String> {
            val cursor = query("PRAGMA table_info(`$tableName`)")
            return cursor.use {
                val nameIndex = it.getColumnIndex("name")
                buildSet {
                    while (it.moveToNext()) {
                        add(it.getString(nameIndex))
                    }
                }
            }
        }

        // v10: 笔记支持多条 per 单曲。主键从 (trackId, provider) 组合换成独立
        // UUID `id`；(trackId, provider) 降级成普通索引。现有单条笔记通过
        // `hex(randomblob(16))` 赋 id 保留下来。
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_notes_new` (
                        `id` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `provider` TEXT NOT NULL DEFAULT 'subsonic',
                        `content` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `song_notes_new`
                        (id, trackId, provider, content, createdAt, updatedAt, title, artist)
                    SELECT lower(hex(randomblob(16))), trackId, provider, content,
                           createdAt, updatedAt, title, artist
                    FROM `song_notes`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `song_notes`")
                db.execSQL("ALTER TABLE `song_notes_new` RENAME TO `song_notes`")
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_song_notes_title_artist`
                    ON `song_notes` (`title`, `artist`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_song_notes_trackId_provider`
                    ON `song_notes` (`trackId`, `provider`)
                    """.trimIndent(),
                )
            }
        }
    }
}
