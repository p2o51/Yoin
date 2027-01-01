package com.gpo.yoin

import android.content.Context
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.album.LinkedSongRatings
import com.gpo.yoin.data.album.TrackAlbumLinkEnricher
import com.gpo.yoin.data.backup.PlaylistBackupService
import com.gpo.yoin.data.backup.PlaylistBackupStore
import com.gpo.yoin.data.blend.BlendLabsStore
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.echoes.EchoesRepository
import com.gpo.yoin.data.echoes.EchoesSnapshotStore
import com.gpo.yoin.data.echoes.LibraryAlbumDateBackfill
import com.gpo.yoin.data.highlight.AboutFollowUpGenerator
import com.gpo.yoin.data.highlight.HomeGreetingStore
import com.gpo.yoin.data.highlight.LyricHighlightProcessor
import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.integration.chatgpt.chatGptConnection
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.integration.neodb.NeoDbTokenStore
import com.gpo.yoin.data.integration.neodb.NeoDbVoicesService
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.migration.spotoolfy.SpotoolfyImporter
import com.gpo.yoin.data.notes.MentionAccountDirectory
import com.gpo.yoin.data.notes.MentionArtwork
import com.gpo.yoin.data.notes.MentionResolver
import com.gpo.yoin.data.notes.NoteBacklinkRepository
import com.gpo.yoin.data.offline.OfflineDownloads
import com.gpo.yoin.data.openin.ClipboardLinkWatcher
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.OpenInCoordinator
import com.gpo.yoin.data.openin.OpenInSettingsStore
import com.gpo.yoin.data.profile.AppleMusicNameRegionStore
import com.gpo.yoin.data.profile.ProfileAvatarStore
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileCredentialsCodec
import com.gpo.yoin.data.profile.ProfileCredentialsStore
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.SharedPrefsProfileActiveIdStore
import com.gpo.yoin.data.profile.SpotifyProviderStatus
import com.gpo.yoin.data.profile.SpotifyProviderStatusMonitor
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokens
import com.gpo.yoin.data.remote.applemusic.AppleMusicValidationStore
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.plex.PlexPendingSignIn
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.spotify.SpotifyAuthConfig
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.data.sync.CloudSyncManager
import com.gpo.yoin.data.sync.backup.MemoriesPortability
import com.gpo.yoin.di.AppStartupCoordinator
import com.gpo.yoin.di.FeatureGraph
import com.gpo.yoin.di.NetworkGraph
import com.gpo.yoin.di.PlaybackGraph
import com.gpo.yoin.di.StorageGraph
import com.gpo.yoin.player.AudioVisualizerManager
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlexSongStreams
import com.gpo.yoin.player.SpatialAudioMonitor
import com.gpo.yoin.player.blend.BlendPlaybackCoordinator
import com.gpo.yoin.player.continueon.ContinueOn
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.shared.portability.memories.MemoryTransfers
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.component.PlaybackProgressSmoother
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.experience.MotionCapabilityProvider
import com.gpo.yoin.ui.home.HomeEditHintStore
import com.gpo.yoin.ui.home.JbiHiddenStore
import com.gpo.yoin.ui.home.JbiMemoryTurn
import com.gpo.yoin.ui.library.LibraryOpenStore
import com.gpo.yoin.ui.library.LibraryPinStore
import com.gpo.yoin.ui.library.LibrarySortStore
import com.gpo.yoin.ui.library.PlaylistDeletions
import com.gpo.yoin.ui.memories.AlbumMemoryTitleResolver
import com.gpo.yoin.ui.memories.MemoriesDeckCoordinator
import com.gpo.yoin.ui.nowplaying.LyricHintStore
import com.gpo.yoin.ui.nowplaying.SpotifyDeviceMemory
import com.gpo.yoin.ui.theme.PlaybackThemeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * Application-scoped dependency composition root.
 *
 * Delegates domain singletons to [StorageGraph], [NetworkGraph], [PlaybackGraph], [FeatureGraph],
 * [AppStartupCoordinator], and [SpotifyProviderStatusMonitor], keeping cross-cutting lifecycle
 * wiring (`profileManager`, `cloudSync`, revision signals, and Sing/Lyra) at the root.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AppContainer(private val context: Context) {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The app's own scope, for writes that must outlive the window that started them (Add to playlist). */
    val backgroundScope: CoroutineScope get() = applicationScope

    private val storageGraph = StorageGraph(
        context = context,
        scope = applicationScope,
        activeProfileId = { profileManager.activeProfileId },
        holdsOfflineCollection = { profileId, kind, id -> offlineDownloads.holds(profileId, kind, id) },
        cachedAlbumFor = { profileId, id -> repository.getCachedAlbumFor(profileId, id) },
        albumTracks = { id -> repository.getAlbum(id)?.tracks },
        songRating = { id -> repository.getRating(id).map { it?.rating } },
        echoesRepository = { echoesRepository },
    )

    private val networkGraph = NetworkGraph(
        context = context,
        activeSource = { profileManager.activeSource.value },
        appleMusicDeveloperTokenStore = { storageGraph.appleMusicDeveloperTokenStore },
        chatGpt = { chatGpt },
    )

    private val startupCoordinator = AppStartupCoordinator(
        scope = applicationScope,
        profiles = { profileManager.profiles },
        activeSource = { profileManager.activeSource },
        unknownTrackTitle = { context.getString(R.string.landing_spotoolfy_unknown_title) },
        resumeSpotoolfyImport = { spotifyProfileId, unknownTitle ->
            spotoolfyImporter.resumeInterrupted(spotifyProfileId, unknownTitle)
        },
        kickTrackAlbumLinkEnricher = { trackAlbumLinkEnricher.kick() },
        noBackupFilesDir = { context.noBackupFilesDir },
        clearAllNeoDbPending = { database.albumRatingDao().clearAllNeoDbPending() },
        clearPendingRatingsForDeletedProfiles = { database.localRatingDao().clearPendingForDeletedProfiles() },
        appleMusicValidationStore = { AppleMusicValidationStore(context) },
        syncPendingRatings = { repository.syncPendingRatings() },
        lyricHighlightProcessor = { lyricHighlightProcessor },
    )

    private val playbackGraph = PlaybackGraph(
        context = context,
        scope = applicationScope,
        profileManager = { profileManager },
        repository = { repository },
        cloudSync = { cloudSync },
        spotifyClientId = { spotifyClientIdFlow.value },
    )

    val appNotices: AppNotices = AppNotices()

    private val featureGraph = FeatureGraph(
        context = context,
        scope = applicationScope,
        storage = storageGraph,
        network = networkGraph,
        profileManager = { profileManager },
        playbackManager = { playbackManager },
        experienceSessionStore = { experienceSessionStore },
        cloudSync = { cloudSync },
        spotifyRateLimitGate = { spotifyRateLimitGate },
        profileStartupDone = startupCoordinator.profileStartupDone,
        appNotices = appNotices,
        onPlaylistMutation = ::notifyPlaylistMutation,
    )

    private val spotifyProviderStatusMonitor: SpotifyProviderStatusMonitor by lazy {
        SpotifyProviderStatusMonitor(
            scope = applicationScope,
            activeSource = profileManager.activeSource,
            spotifyClientId = spotifyClientIdFlow,
            reconnectReason = profileManager.reconnectReason,
            playbackEvents = playbackManager.events,
        )
    }

    /**
     * Stops app-wide background work before Robolectric resets the database between tests
     * (invoked from [YoinApplication.onTerminate]).
     */
    internal fun stopForTermination() {
        runBlocking {
            withTimeoutOrNull(TERMINATION_WAIT_MS) { applicationScope.coroutineContext.job.cancelAndJoin() }
        }
    }

    // Persistence & UI stores (StorageGraph)
    val database: YoinDatabase get() = storageGraph.database
    val jbiMemoryTurn: JbiMemoryTurn get() = storageGraph.jbiMemoryTurn
    val openInSettingsStore: OpenInSettingsStore get() = storageGraph.openInSettingsStore
    val profileAvatarStore: ProfileAvatarStore get() = storageGraph.profileAvatarStore
    val appleMusicNameRegionStore: AppleMusicNameRegionStore get() = storageGraph.appleMusicNameRegionStore
    val playlistBackupStore: PlaylistBackupStore get() = storageGraph.playlistBackupStore
    val blendLabsStore: BlendLabsStore get() = storageGraph.blendLabsStore
    val homeGreetingStore: HomeGreetingStore get() = storageGraph.homeGreetingStore
    val lyricHintStore: LyricHintStore get() = storageGraph.lyricHintStore
    val spotifyDeviceMemory: SpotifyDeviceMemory get() = storageGraph.spotifyDeviceMemory
    val homeEditHintStore: HomeEditHintStore get() = storageGraph.homeEditHintStore
    val jbiHiddenStore: JbiHiddenStore get() = storageGraph.jbiHiddenStore
    internal val neoDbTokenStore: NeoDbTokenStore get() = storageGraph.neoDbTokenStore
    val echoesSnapshots: EchoesSnapshotStore get() = storageGraph.echoesSnapshots
    val albumMemoryTitleStore: AlbumMemoryTitleStore get() = storageGraph.albumMemoryTitleStore
    val albumScrapbookSource: AlbumScrapbookSource get() = storageGraph.albumScrapbookSource
    val albumLinkStore: AlbumLinkStore get() = storageGraph.albumLinkStore
    val linkedSongRatings: LinkedSongRatings get() = storageGraph.linkedSongRatings
    val homeLayoutStore: HomeLayoutStore get() = storageGraph.homeLayoutStore
    val libraryPinStore: LibraryPinStore get() = storageGraph.libraryPinStore
    val librarySortStore: LibrarySortStore get() = storageGraph.librarySortStore
    val libraryOpenStore: LibraryOpenStore get() = storageGraph.libraryOpenStore
    val libraryRecentsSource: LibraryRecentsSource get() = storageGraph.libraryRecentsSource
    val homeSnapshotStore: HomeSnapshotStore get() = storageGraph.homeSnapshotStore
    val librarySnapshotStore: LibrarySnapshotStore get() = storageGraph.librarySnapshotStore
    val aiProviderStore: AiProviderStore get() = storageGraph.aiProviderStore
    private val legacyCredentialsCodec: ProfileCredentialsCodec get() = storageGraph.legacyCredentialsCodec
    private val credentialsStore: ProfileCredentialsStore get() = storageGraph.credentialsStore

    // Network clients (NetworkGraph)
    val geminiService: GeminiService get() = networkGraph.geminiService

    /** The person's ChatGPT account (Settings › Online AI); reads nothing until something asks for it. */
    val chatGpt: ChatGptConnection by lazy { chatGptConnection(context, applicationScope, aiProviderStore) }
    val musicLinkLookup: MusicLinkLookup get() = networkGraph.musicLinkLookup
    val appleMusicDeveloperTokens: AppleMusicDeveloperTokens get() = networkGraph.appleMusicDeveloperTokens
    private val spotifyHttpClient: OkHttpClient get() = networkGraph.spotifyHttpClient
    private val subsonicBaseHttpClient: OkHttpClient get() = networkGraph.subsonicBaseHttpClient

    // Playback & media routing (PlaybackGraph)
    val castManager: CastManager get() = playbackGraph.castManager
    val dlnaManager: DlnaManager get() = playbackGraph.dlnaManager
    val spatialAudio: SpatialAudioMonitor get() = playbackGraph.spatialAudio
    val offlineDownloads: OfflineDownloads get() = playbackGraph.offlineDownloads
    val scrobbleReporter: ScrobbleReporter get() = playbackGraph.scrobbleReporter
    val blendPlaybackCoordinator: BlendPlaybackCoordinator get() = playbackGraph.blendPlaybackCoordinator
    val playbackManager: PlaybackManager get() = playbackGraph.playbackManager
    val audioVisualizerManager: AudioVisualizerManager get() = playbackGraph.audioVisualizerManager
    val playbackThemeState: PlaybackThemeState get() = playbackGraph.playbackThemeState
    val experienceSessionStore: ExperienceSessionStore get() = playbackGraph.experienceSessionStore
    val continueOn: ContinueOn get() = playbackGraph.continueOn
    val playbackProgressSmoother: PlaybackProgressSmoother get() = playbackGraph.playbackProgressSmoother
    val motionCapabilityProvider: MotionCapabilityProvider get() = playbackGraph.motionCapabilityProvider

    // Domain repositories & feature services (FeatureGraph)
    val repository: YoinRepository get() = featureGraph.repository
    val lyricsLoader: LyricsLoadCoordinator get() = featureGraph.lyricsLoader
    val lyricsProviderRegistry: LyricsProviderRegistry get() = featureGraph.lyricsProviderRegistry
    val playlistDeletions: PlaylistDeletions get() = featureGraph.playlistDeletions
    val spotoolfyImporter: SpotoolfyImporter get() = featureGraph.spotoolfyImporter
    val trackAlbumLinkEnricher: TrackAlbumLinkEnricher get() = featureGraph.trackAlbumLinkEnricher
    val openInCoordinator: OpenInCoordinator get() = featureGraph.openInCoordinator
    val clipboardLinkWatcher: ClipboardLinkWatcher get() = featureGraph.clipboardLinkWatcher
    val shareElsewhereSearcher: com.gpo.yoin.data.shareelsewhere.ShareElsewhereSearcher
        get() = networkGraph.shareElsewhereSearcher
    val aggregateLinkClient: com.gpo.yoin.data.shareelsewhere.AggregateLinkClient
        get() = networkGraph.aggregateLinkClient
    // The Magic links switches (Settings › Smart assist): a service that is off is neither searched nor shown.
    val linkServiceSwitches: com.gpo.yoin.data.shareelsewhere.LinkServiceSwitches by lazy {
        com.gpo.yoin.data.shareelsewhere.LinkServiceSwitches {
            com.gpo.yoin.shared.openin.YoinMusicLinkService.entries.filterTo(LinkedHashSet(), openInSettingsStore::isServiceEnabled)
        }
    }
    val friendsAppsStore: com.gpo.yoin.data.shareelsewhere.FriendsAppsStore by lazy {
        com.gpo.yoin.data.shareelsewhere.SharedPrefsFriendsAppsStore(context)
    }
    val playlistBackupService: PlaylistBackupService get() = featureGraph.playlistBackupService
    val blendRepository: BlendRepository get() = featureGraph.blendRepository
    val blendQuickAdd: com.gpo.yoin.ui.blend.BlendQuickAddHost by lazy {
        com.gpo.yoin.ui.blend.BlendQuickAddHost()
    }
    val memoriesPortability: MemoriesPortability get() = featureGraph.memoriesPortability
    val memoryTransfers: MemoryTransfers get() = featureGraph.memoryTransfers
    val lyricHighlightProcessor: LyricHighlightProcessor get() = featureGraph.lyricHighlightProcessor
    val aboutFollowUpGenerator: AboutFollowUpGenerator get() = featureGraph.aboutFollowUpGenerator
    val neoDbSyncService: NeoDBSyncService get() = featureGraph.neoDbSyncService
    val neoDbVoicesService: NeoDbVoicesService get() = featureGraph.neoDbVoicesService
    val elsewhereLinksResolver: com.gpo.yoin.data.integration.neodb.ElsewhereLinksResolver
        get() = featureGraph.elsewhereLinksResolver
    val elsewhereSiteStore: com.gpo.yoin.data.integration.neodb.ElsewhereSiteStore by lazy {
        com.gpo.yoin.data.integration.neodb.SharedPrefsElsewhereSiteStore(context)
    }
    val memoriesDeckCoordinator: MemoriesDeckCoordinator get() = featureGraph.memoriesDeckCoordinator
    val libraryAlbumDateBackfill: LibraryAlbumDateBackfill get() = featureGraph.libraryAlbumDateBackfill
    val echoesRepository: EchoesRepository get() = featureGraph.echoesRepository
    val shareTideCodes: com.gpo.yoin.shared.tidecode.SongTideCodes get() = featureGraph.shareTideCodes
    val tideCodeLinks: com.gpo.yoin.data.tidecode.TideCodeLinks get() = featureGraph.tideCodeLinks
    val inboxCoordinator: com.gpo.yoin.data.inbox.InboxCoordinator get() = featureGraph.inboxCoordinator
    val inboxPlaylistMatcher: com.gpo.yoin.data.inbox.InboxPlaylistMatcher get() = featureGraph.inboxPlaylistMatcher
    val inboxEntitlement: com.gpo.yoin.data.inbox.InboxEntitlementStore get() = featureGraph.inboxEntitlement
    val openInInbox: com.gpo.yoin.data.inbox.OpenInInbox get() = featureGraph.openInInbox

    /** 加入收件箱 in the song, album and artist menus (YOI-63). */
    val inboxQuickAdd: com.gpo.yoin.ui.inbox.InboxQuickAdd by lazy {
        com.gpo.yoin.ui.inbox.InboxQuickAdd(
            scope = applicationScope,
            coordinator = inboxCoordinator,
            notices = appNotices,
            activeProfileId = { profileManager.activeProfileId.value },
            webUrl = { kind, id -> repository.webUrl(kind, id) },
            loadAlbum = { id -> repository.getAlbum(id) },
            loadArtist = { id -> repository.getArtist(id) },
        )
    }
    val shareToInbox: com.gpo.yoin.data.inbox.ShareToInbox get() = featureGraph.shareToInbox
    val inboxLinkPlaylists: com.gpo.yoin.data.inbox.InboxLinkPlaylists get() = featureGraph.inboxLinkPlaylists
    val inboxAudioFiles: com.gpo.yoin.data.inbox.InboxAudioFiles get() = featureGraph.inboxAudioFiles
    val inboxImages: com.gpo.yoin.data.inbox.image.InboxImages get() = featureGraph.inboxImages

    /** The application's context, for the Inbox's own audio (its names, the file picker's writes). */
    val appContext: Context get() = context

    /** The Inbox widget's keys, waiting for Library's Inbox to open their way in (YOI-63). */
    val inboxLaunches: com.gpo.yoin.ui.inbox.InboxLaunches by lazy { com.gpo.yoin.ui.inbox.InboxLaunches() }
    val inboxBarcodes: com.gpo.yoin.data.remote.musicbrainz.MusicBrainzBarcodeClient get() = featureGraph.barcodeClient

    /**
     * The Inbox's 听歌识曲, or null when this build has no recognizer. ShazamKit (with its AAR in app/libs) is offered
     * once Yoin's developer token can be fetched; a debug build made with -PyoinFakeRecognizer=true plays a script.
     */
    val songRecognition: com.gpo.yoin.data.recognition.SongRecognition? by lazy {
        val tokens = networkGraph.yoinDeveloperTokens
        when {
            BuildConfig.FAKE_SONG_RECOGNIZER -> com.gpo.yoin.data.recognition.SongRecognition(
                ready = { true },
                newRecognizer = { com.gpo.yoin.data.recognition.FakeSongRecognizer() },
                file = {
                    kotlinx.coroutines.delay(1_200L)
                    com.gpo.yoin.data.recognition.RecognitionState.Match(com.gpo.yoin.data.recognition.FakeSongRecognizer.DEMO_TRACK)
                },
            )
            com.gpo.yoin.data.inbox.InboxFeatures.RECOGNITION_COMPILED -> com.gpo.yoin.data.recognition.SongRecognition(
                ready = {
                    tokens.token()
                    true
                },
                newRecognizer = {
                    requireNotNull(
                        com.gpo.yoin.data.recognition.shazam.ShazamKitRecognizers.create(context) { tokens.token() },
                    )
                },
                file = com.gpo.yoin.data.recognition.shazam.ShazamKitRecognizers.createFile(context) { tokens.token() },
            )
            else -> null
        }
    }
    val albumMemoryTitleResolver: AlbumMemoryTitleResolver get() = featureGraph.albumMemoryTitleResolver
    val mentionResolver: MentionResolver get() = featureGraph.mentionResolver
    val mentionAccounts: MentionAccountDirectory get() = featureGraph.mentionAccounts
    val mentionArtwork: MentionArtwork get() = featureGraph.mentionArtwork
    val noteBacklinks: NoteBacklinkRepository get() = featureGraph.noteBacklinks

    // Startup lifecycle & runtime status
    val profileStartupDone: StateFlow<Boolean> get() = startupCoordinator.profileStartupDone
    val spotifyProviderStatus: StateFlow<SpotifyProviderStatus> get() = spotifyProviderStatusMonitor.status
    fun resumeInterruptedSpotoolfyImport() { startupCoordinator.resumeInterruptedSpotoolfyImport() }
    fun clearNeoDbPendingAfterRestore() { startupCoordinator.clearNeoDbPendingAfterRestore() }
    internal fun startBackgroundServices() { startupCoordinator.startBackgroundServices() }
    fun retryPendingRatings() { startupCoordinator.retryPendingRatings() }
    fun startPendingRatingRetries() { startupCoordinator.startPendingRatingRetries() }

    val spotifyRateLimitGate: SpotifyRateLimitGate by lazy { SpotifyRateLimitGate() }

    /**
     * Current Spotify OAuth client id from `spotify_config`, falling back to
     * [SpotifyAuthConfig.FALLBACK_CLIENT_ID] when unset.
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
        // Warm `spotifyClientIdFlow` off the main thread so Room starts emitting without blocking onCreate().
        applicationScope.launch {
            spotifyClientIdFlow.value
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
            appleMusicTokens = { endpoint -> appleMusicDeveloperTokens.forEndpoint(endpoint) },
            plexSessions = { plexSessions },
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
            // A deleted profile's home layout row, feed and library snapshots, and Library
            // opens, sort choices and pins would otherwise be orphaned.
            onProfileDeleted = { profileId ->
                // The developer token doesn't outlive a removed account; one still in use costs another fetch.
                // Not awaited: it waits for a fetch in flight.
                applicationScope.launch { appleMusicDeveloperTokens.yoin.clear() }
                plexSessions.close(profileId)
                homeLayoutStore.clearLayout(profileId)
                homeSnapshotStore.delete(profileId)
                librarySnapshotStore.delete(profileId)
                libraryOpenStore.clear(profileId)
                librarySortStore.clear(profileId)
                libraryPinStore.clear(profileId)
                appleMusicNameRegionStore.remove(profileId)
                // Ratings it still owed its server can't be sent now (I10).
                database.localRatingDao().clearPendingForProfile(profileId)
                // Where its Inbox entries were found goes with it.
                database.inboxDao().deleteMatchesOfProfile(profileId)
            },
            onSignInReplaced = { profileId -> librarySnapshotStore.forget(profileId) },
        ).also(startupCoordinator::runProfileStartupMigrations)
    }

    val plexPendingSignIn: PlexPendingSignIn by lazy { PlexPendingSignIn(context) }

    /** The Plex accounts' ways to their servers: library reads, the player and the pictures share them. */
    val plexSessions: PlexSessions by lazy {
        PlexSessions(
            http = networkGraph.plexHttpClients,
            scope = applicationScope,
            credentialsOf = { profileId ->
                withContext(Dispatchers.IO) { profileManager.credentialsFor(profileId) as? ProfileCredentials.Plex }
            },
            onRenewed = { profileId, credentials -> profileManager.persistCredentialsSilently(profileId, credentials) },
            onSignedOut = { profileId -> profileManager.markPlexProfileRevoked(profileId) },
        )
    }

    /** How the player has its Plex songs open; Sing reads them the same way. */
    internal val plexSongStreams: PlexSongStreams by lazy { PlexSongStreams.create(context, plexSessions) }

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

    /**
     * Sing (karaoke) on this device: Lyra-Sing-Lite through LiteRT, separating while the song
     * plays and the mixer takes the vocal out live; finished vocal tracks are cached (player/sing/).
     * Reads a song as the player would: downloads, then the stream cache, then the network. Nothing
     * here loads LiteRT until a song is actually separated.
     */
    private var singEngineInitialized = false

    val singEngine: com.gpo.yoin.player.sing.OnDeviceSingStreamProvider by lazy {
        singEngineInitialized = true
        com.gpo.yoin.player.sing.OnDeviceSingStreamProvider.create(
            context = context,
            downloads = offlineDownloads,
            plex = { plexSongStreams },
            scope = applicationScope,
        )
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
        val controller = com.gpo.yoin.player.sing.SingController(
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
        // On the main thread, where Sing is turned on and off.
        applicationScope.launch(Dispatchers.Main) {
            playbackManager.playbackState
                .map { it.currentTrack?.id?.provider }
                .distinctUntilChanged()
                .collect(controller::onPlayingProvider)
        }
        controller
    }

    companion object {
        const val ProviderHttpCacheBytes: Long = 50L * 1024L * 1024L

        /** Maximum wait in [stopForTermination] for background jobs to cancel cleanly. */
        private const val TERMINATION_WAIT_MS = 2_000L
    }
}
