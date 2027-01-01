package com.gpo.yoin.di

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.data.album.TrackAlbumLinkEnricher
import com.gpo.yoin.data.backup.PlaylistBackupService
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.echoes.EchoesRepository
import com.gpo.yoin.data.echoes.LibraryAlbumDateBackfill
import com.gpo.yoin.data.highlight.AboutFollowUpGenerator
import com.gpo.yoin.data.highlight.GeminiNanoLyricModel
import com.gpo.yoin.data.highlight.LyricHighlightProcessor
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxLibraryRoute
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.addInboxEntry
import com.gpo.yoin.data.inbox.asInboxWrite
import com.gpo.yoin.data.inbox.inboxLibraryRoute
import com.gpo.yoin.data.integration.neodb.ElsewhereLinksResolver
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.integration.neodb.NeoDbVoicesService
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.aiSettings
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.memory.LedgerAlbumLookup
import com.gpo.yoin.data.migration.spotoolfy.IcuWordSegmenter
import com.gpo.yoin.data.migration.spotoolfy.SpotoolfyImporter
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.notes.LocalMentionResolver
import com.gpo.yoin.data.notes.MentionAccountDirectory
import com.gpo.yoin.data.notes.MentionArtwork
import com.gpo.yoin.data.notes.MentionCoverSource
import com.gpo.yoin.data.notes.MentionResolver
import com.gpo.yoin.data.notes.NoteBacklinkRepository
import com.gpo.yoin.data.notes.RoomMentionNameLookup
import com.gpo.yoin.data.openin.ClipboardLinkWatcher
import com.gpo.yoin.data.openin.OpenInCoordinator
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.remote.musicbrainz.MusicBrainzBarcodeClient
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.repository.ProfileSourceProvider
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.data.sync.CloudSyncManager
import com.gpo.yoin.data.sync.backup.MemoriesPortability
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.portability.memories.FileTransferRecordStore
import com.gpo.yoin.shared.portability.memories.MemoryTransferRunner
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.library.PlaylistDeletions
import com.gpo.yoin.ui.memories.AlbumMemoryTitleResolver
import com.gpo.yoin.ui.memories.MemoriesDeckCoordinator
import com.gpo.yoin.ui.settings.sync.MemoryTransferService
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns domain repositories, on-device AI highlight/follow-up services, NeoDB integration, Echoes,
 * Memories, Notes, Open-in link coordination, and backup/import services.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class FeatureGraph(
    private val context: Context,
    private val scope: CoroutineScope,
    private val storage: StorageGraph,
    private val network: NetworkGraph,
    private val profileManager: () -> ProfileManager,
    private val playbackManager: () -> PlaybackManager,
    private val experienceSessionStore: () -> ExperienceSessionStore,
    private val cloudSync: () -> CloudSyncManager,
    private val spotifyRateLimitGate: () -> SpotifyRateLimitGate,
    private val profileStartupDone: StateFlow<Boolean>,
    private val appNotices: AppNotices,
    private val onPlaylistMutation: () -> Unit,
) {
    val lyricsProviderRegistry: LyricsProviderRegistry by lazy {
        LyricsProviderRegistry(orderStore = storage.lyricsSourceOrderStore)
    }

    val neoDbSyncService: NeoDBSyncService by lazy {
        NeoDBSyncService(
            api = network.neoDbApi,
            configDao = storage.database.neoDbConfigDao(),
            tokenStore = storage.neoDbTokenStore,
            mappingDao = storage.database.externalMappingDao(),
            albumRatingDao = storage.database.albumRatingDao(),
        )
    }

    val neoDbVoicesService: NeoDbVoicesService by lazy {
        NeoDbVoicesService(
            api = network.neoDbApi,
            configDao = storage.database.neoDbConfigDao(),
            tokenStore = storage.neoDbTokenStore,
            client = network.neoDbHttpClient,
            json = network.neoDbJson,
        )
    }

    /** The "别人怎么说" page's links elsewhere; one per app, so what it found is kept between visits. */
    val elsewhereLinksResolver: ElsewhereLinksResolver by lazy { ElsewhereLinksResolver() }

    val libraryAlbumDateBackfill: LibraryAlbumDateBackfill by lazy {
        LibraryAlbumDateBackfill(storage.database.libraryAlbumDateDao())
    }

    val repository: YoinRepository by lazy {
        val profiles = profileManager()
        val rateLimitGate = spotifyRateLimitGate()
        val db = storage.database
        YoinRepository(
            activeSource = profiles.activeSource,
            activeProfileId = profiles.activeProfileId,
            activeSourceSettled = profiles.activeSourceSettled,
            activeNeedsReconnect = profiles.activeNeedsReconnect,
            database = db,
            spotifyLibrarySyncCoordinator = SpotifyLibrarySyncCoordinator(
                database = db,
                rateLimitGate = rateLimitGate,
                scope = scope,
                onAlbumsRead = { profileId, albums ->
                    libraryAlbumDateBackfill.recordLibrary(profileId, MediaId.PROVIDER_SPOTIFY, albums)
                },
            ),
            spotifyRateLimitGate = rateLimitGate,
            geminiService = network.geminiService,
            songAboutEntryDao = db.songAboutEntryDao(),
            geminiConfigDao = db.geminiConfigDao(),
            lyricsCacheDao = db.lyricsCacheDao(),
            lyricsTranslationCacheDao = db.lyricsTranslationCacheDao(),
            songNoteDao = db.songNoteDao(),
            albumNoteDao = db.albumNoteDao(),
            albumRatingDao = db.albumRatingDao(),
            memoryCopyCacheDao = db.memoryCopyCacheDao(),
            neoDbSyncService = neoDbSyncService,
            lyricsProviderRegistry = lyricsProviderRegistry,
            detailCacheStore = storage.detailCacheStore,
            aiProviderStore = storage.aiProviderStore,
            profileSourceProvider = object : ProfileSourceProvider {
                override suspend fun <T> withSourceFor(
                    profileId: String,
                    block: suspend (MusicSource) -> T,
                ): T? = profiles.withSourceFor(profileId, block)
            },
        )
    }

    val blendRepository: BlendRepository by lazy {
        BlendRepository(
            dao = storage.database.blendDao(),
            profileManager = profileManager(),
            accountKeyOf = { profile -> cloudSync().accountKeys.of(profile) },
        )
    }

    /** One lyrics loader for the app: every Now Playing (and Focus) shares its memory and lookups. */
    val lyricsLoader: LyricsLoadCoordinator by lazy {
        val repo = repository
        LyricsLoadCoordinator(
            scope = scope,
            fetch = { request, askAi ->
                repo.getLoadedLyrics(
                    request.trackId,
                    request.title,
                    request.artist,
                    request.durationMs,
                    album = request.album,
                    askAi = askAi,
                )
            },
            profileKey = repo::currentProfileId,
            cachedFromOlderOrder = repo::lyricsFromOlderOrder,
        ).also { loader ->
            repo.addLyricsReplacedListener(loader::forget)
            val registry = lyricsProviderRegistry
            var seen = registry.sourceOrder.value
            scope.launch {
                registry.sourceOrder.collect { order ->
                    if (order == seen) return@collect
                    seen = order
                    loader.onSourceOrderChanged { lyrics ->
                        !lyrics.userChosen && lyrics.providerName?.let(registry::dependsOnOrder) == true
                    }
                }
            }
        }
    }

    val playlistDeletions: PlaylistDeletions by lazy {
        PlaylistDeletions(
            scope = scope,
            currentProfileId = repository::currentProfileId,
            deleterForCurrentAccount = repository::playlistDeleterForCurrentAccount,
            notices = appNotices,
            onDeleted = onPlaylistMutation,
        )
    }

    val spotoolfyImporter: SpotoolfyImporter by lazy {
        SpotoolfyImporter(
            database = storage.database,
            directory = File(context.noBackupFilesDir, "spotoolfy-import"),
            segmenter = IcuWordSegmenter(),
        )
    }

    val trackAlbumLinkEnricher: TrackAlbumLinkEnricher by lazy {
        val profiles = profileManager()
        TrackAlbumLinkEnricher(
            links = storage.database.trackAlbumLinkDao(),
            notes = storage.database.songNoteDao(),
            activeSource = profiles.activeSource,
            activeProfileId = profiles.activeProfileId,
            scope = scope,
        ).also { enricher ->
            scope.launch { profiles.activeProfileId.collect { enricher.kick() } }
        }
    }

    val openInCoordinator: OpenInCoordinator by lazy {
        val profiles = profileManager()
        OpenInCoordinator(
            scope = scope,
            lookup = network.musicLinkLookup,
            profiles = { profiles.profiles.first() },
            activeProfileId = { profiles.activeProfileId.value },
            serviceEnabled = storage.openInSettingsStore::isServiceEnabled,
        )
    }

    val clipboardLinkWatcher: ClipboardLinkWatcher by lazy {
        ClipboardLinkWatcher(context, storage.openInSettingsStore, openInCoordinator, scope)
    }

    val playlistBackupService: PlaylistBackupService by lazy {
        PlaylistBackupService(profileManager(), storage.playlistBackupStore) { profile ->
            cloudSync().accountKeys.of(profile)
        }
    }

    val memoriesPortability: MemoriesPortability by lazy {
        MemoriesPortability(
            context = context,
            db = storage.database,
            profileManager = profileManager(),
            cloudSync = cloudSync(),
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            accountKey = { profileId -> mentionAccounts.keyOf(profileId) },
        )
    }

    /** 转移 Memories: its run outlives the page, and the process being killed (YOI-248). */
    val memoryTransfers: MemoryTransferRunner by lazy {
        MemoryTransferRunner(
            scope = scope,
            backend = { memoriesPortability },
            store = FileTransferRecordStore { File(context.noBackupFilesDir, "memories_transfer.json") },
            onRunning = { MemoryTransferService.start(context, memoryTransfers) },
            ready = { profileStartupDone.first { it } },
            io = Dispatchers.IO,
        )
    }

    /** Shared Gemini Nano client serialized via its internal mutex across on-device features. */
    private val geminiNanoModel: GeminiNanoLyricModel by lazy { GeminiNanoLyricModel() }

    val lyricHighlightProcessor: LyricHighlightProcessor by lazy {
        val db = storage.database
        LyricHighlightProcessor(
            context = context,
            repository = repository,
            dao = db.lyricHighlightDao(),
            albumRatingDao = db.albumRatingDao(),
            model = geminiNanoModel,
            currentTrack = { playbackManager().playbackState.value.currentTrack },
            profileStartupDone = profileStartupDone,
            testMode = BuildConfig.NANO_TEST,
            playHistoryDao = db.playHistoryDao(),
            homeGreetingStore = storage.homeGreetingStore,
        )
    }

    val aboutFollowUpGenerator: AboutFollowUpGenerator by lazy {
        AboutFollowUpGenerator(
            model = geminiNanoModel,
            status = lyricHighlightProcessor.status,
            enabled = lyricHighlightProcessor.aboutFollowUpsEnabled,
            isForeground = {
                ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            },
        )
    }

    val memoriesDeckCoordinator: MemoriesDeckCoordinator by lazy {
        MemoriesDeckCoordinator(
            repository = repository,
            sessionStore = experienceSessionStore(),
            titleStore = storage.albumMemoryTitleStore,
        )
    }

    val echoesRepository: EchoesRepository by lazy {
        val profiles = profileManager()
        EchoesRepository(
            database = storage.database,
            profileIds = {
                val active = profiles.activeProfileId.value
                profiles.profiles.first().map { it.id }.sortedByDescending { it == active }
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

    val albumMemoryTitleResolver: AlbumMemoryTitleResolver by lazy {
        AlbumMemoryTitleResolver(
            repository = repository,
            titleStore = storage.albumMemoryTitleStore,
            playHistoryDao = storage.database.playHistoryDao(),
            activeProfileId = profileManager().activeProfileId,
        )
    }

    /** The accounts on this device as mentions name them (YOI-94: `acc`). */
    val mentionAccounts: MentionAccountDirectory by lazy {
        val profiles = profileManager()
        MentionAccountDirectory(
            profiles = { profiles.profiles.first() },
            activeProfileId = { profiles.activeProfileId.value },
            computeKey = { profile -> withContext(Dispatchers.IO) { cloudSync().accountKeys.of(profile) } },
        )
    }

    val mentionResolver: MentionResolver by lazy {
        val directory = mentionAccounts
        LocalMentionResolver(
            account = { directory.current() },
            names = RoomMentionNameLookup(storage.database.noteMentionDao()),
            accounts = { directory.all() },
        )
    }

    /**
     * Drawn mentions' covers (YOI-100): the account in use's through its plays and source; another account's
     * (a mention it owns) through that account's plays, else a source borrowed for it.
     */
    val mentionArtwork: MentionArtwork by lazy {
        val profiles = profileManager()
        val dao = storage.database.noteMentionDao()
        MentionArtwork(
            here = { resolved -> repository.mentionArtworkUrl(resolved.mention.kind, resolved.id, MentionArtworkSizePx) },
            played = { profileId, kind, id ->
                when (kind) {
                    MentionKind.Track -> dao.playedTrackCover(profileId, id.provider, id.rawId)
                    MentionKind.Album -> dao.playedAlbumCover(profileId, id.provider, id.rawId)
                    MentionKind.Artist -> null
                }
            },
            onAccount = { profileId, block ->
                profiles.withSourceFor(profileId) { source ->
                    block(
                        object : MentionCoverSource {
                            override suspend fun cover(kind: MentionKind, id: MediaId): CoverRef? = when (kind) {
                                MentionKind.Track -> source.library().getTrack(id)?.coverArt
                                MentionKind.Album -> source.library().getAlbum(id)?.coverArt
                                MentionKind.Artist -> source.library().getArtist(id)?.coverArt
                            }

                            override fun url(cover: CoverRef, size: Int): String? = source.resolveCoverUrl(cover, size)
                        },
                    )
                }
            },
            size = MentionArtworkSizePx,
        )
    }

    val noteBacklinks: NoteBacklinkRepository by lazy {
        NoteBacklinkRepository(storage.database.noteMentionDao(), profileManager().activeProfileId) { profileId ->
            mentionAccounts.keyOf(profileId)
        }
    }

    /** The Inbox's store (docs/design.md › Inbox): this device only, never synced. */
    val inboxRepository: InboxRepository by lazy { InboxRepository(storage.database, inboxEntitlement) }

    /** Free until billing is wired; a debug build can flip it from the capacity page. */
    val inboxEntitlement: com.gpo.yoin.data.inbox.InboxEntitlementStore by lazy {
        com.gpo.yoin.data.inbox.InboxEntitlementStore(context, debug = BuildConfig.DEBUG)
    }

    /** Album barcodes (the Inbox's "+" sheet) to releases. */
    val barcodeClient: MusicBrainzBarcodeClient by lazy { MusicBrainzBarcodeClient() }

    /** The listener's accounts as the Inbox reaches them. */
    private val inboxAccounts: InboxAccounts by lazy {
        val profiles = profileManager()
        object : InboxAccounts {
            override suspend fun profiles(): List<Profile> {
                val active = profiles.activeProfileId.value
                return profiles.profiles.first().sortedByDescending { it.id == active }
            }

            override fun activeProfileId(): String? = profiles.activeProfileId.value

            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? =
                profiles.withSourceFor(profileId, block)
        }
    }

    private val inboxHeld = com.gpo.yoin.data.inbox.InboxHeldPrefs(context)

    /** How long the Inbox's own files outlive their entries: the listener's Undo, however long, has had its time. */
    private fun inboxFileGraceMs(): Long = com.gpo.yoin.ui.inbox.inboxFileGraceMillis(
        com.gpo.yoin.ui.inbox.inboxUndoMillis(context, com.gpo.yoin.ui.inbox.InboxViewModel.UNDO_MS),
    )

    val inboxCoordinator: InboxCoordinator by lazy {
        val profiles = profileManager()
        InboxCoordinator(
            scope = scope,
            repository = inboxRepository,
            accounts = inboxAccounts,
            matcher = InboxMatcher(),
            held = inboxHeld,
            writer = InboxLibraryWriter { profileId, kind, id ->
                val active = profiles.activeSource.value
                if (profileId != profiles.activeProfileId.value || active == null) {
                    // An account not in use: straight on a source built for the call.
                    return@InboxLibraryWriter profiles.withSourceFor(profileId) { it.addInboxEntry(kind, id) }
                        ?: Result.failure(IllegalStateException("The account isn't available"))
                }
                // The account in use: through the repository, so Library, the album page and Now Playing see it.
                when (inboxLibraryRoute(kind, active.capabilities)) {
                    InboxLibraryRoute.Favorite -> repository.setFavorite(id, true)
                    InboxLibraryRoute.AddToLibrary -> repository.addToLibrary(inboxTrack(id)).asInboxWrite()
                    InboxLibraryRoute.SaveAlbum -> repository.setAlbumSaved(
                        repository.getAlbum(id) ?: Album(id, "", null, null, null, null, null, null, null),
                        true,
                    )
                    InboxLibraryRoute.Unsupported -> active.addInboxEntry(kind, id)
                }
            },
            dropFiles = {
                inboxAudioFiles.sweep()
                inboxImages.sweep()
            },
        ).also { inbox ->
            // Made seconds after it was asked for, whatever page is up by then: the lists of playlists read again.
            scope.launch { inbox.playlistsMade.collect { onPlaylistMutation() } }
        }
    }

    /** Auto-matches the playlists whose songs the Inbox keeps across accounts with Live Updates. */
    val inboxPlaylistMatcher: com.gpo.yoin.data.inbox.InboxPlaylistMatcher by lazy {
        com.gpo.yoin.data.inbox.InboxPlaylistMatcher(
            scope = scope,
            repository = inboxRepository,
            accounts = inboxAccounts,
            progressSink = com.gpo.yoin.ui.inbox.InboxPlaylistLiveUpdate(context),
        )
    }

    /** The songs of the Spotify and Apple Music playlists kept as a link, read through the accounts. */
    val inboxLinkPlaylists: com.gpo.yoin.data.inbox.InboxLinkPlaylists by lazy {
        com.gpo.yoin.data.inbox.InboxLinkPlaylists(
            scope = scope,
            repository = inboxRepository,
            accounts = inboxAccounts,
            reader = com.gpo.yoin.data.inbox.LinkedPlaylistReader(inboxAccounts, network.appleMusicPublicPlaylists::read),
            rests = com.gpo.yoin.data.inbox.InboxLinkRestPrefs(context),
            onKept = inboxPlaylistMatcher::enqueue,
        )
    }

    private fun appleMusicLinksOn(): Boolean =
        storage.openInSettingsStore.isServiceEnabled(com.gpo.yoin.shared.openin.YoinMusicLinkService.AppleMusic)

    /** The tide code a share card prints for its song (YOI-246). */
    val shareTideCodes: com.gpo.yoin.shared.tidecode.SongTideCodes by lazy {
        network.shareTideCodes(::appleMusicLinksOn) { id ->
            val playing = playbackManager().playbackState.value.currentTrack?.takeIf { it.id == id }
            // Spotify's player leaves out the ISRC its Web API gives.
            val whole = playing != null &&
                (id.provider != MediaId.PROVIDER_SPOTIFY || com.gpo.yoin.data.model.Track.EXTRA_ISRC in playing.extras)
            if (whole) playing else repository.getTrack(id) ?: playing
        }
    }

    /** What a tide code read off a card opens. */
    val tideCodeLinks: com.gpo.yoin.data.tidecode.TideCodeLinks by lazy { network.tideCodeLinks(::appleMusicLinksOn) }

    /** Share to Yoin: a shared link kept in the Inbox, then read (YOI-46). */
    val shareToInbox: com.gpo.yoin.data.inbox.ShareToInbox by lazy {
        com.gpo.yoin.data.inbox.ShareToInbox(
            scope = scope,
            repository = inboxRepository,
            coordinator = inboxCoordinator,
            lookup = network.musicLinkLookup,
            serviceName = { service -> context.getString(com.gpo.yoin.ui.openin.serviceNameRes(service)) },
            serviceEnabled = storage.openInSettingsStore::isServiceEnabled,
            scheduleRetry = { com.gpo.yoin.data.inbox.ShareToInboxWork.schedule(context) },
            onPlaylistSaved = inboxPlaylistMatcher::enqueue,
            linkPlaylists = inboxLinkPlaylists,
            navidrome = com.gpo.yoin.data.inbox.NavidromeShareReader.over(com.gpo.yoin.data.remote.YoinNetworkCore.apiClient),
            ownHosts = ::ownServerHosts,
            audioFiles = inboxAudioFiles,
            images = { inboxImages },
            tideLink = { image ->
                com.gpo.yoin.data.inbox.image.InboxPictureCodes(context).tideCode(image)?.let { tideCodeLinks.find(it) }?.url
            },
            artistLine = { artists ->
                val distinct = artists.map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
                when (distinct.size) {
                    0 -> ""
                    1 -> distinct[0]
                    2 -> context.getString(com.gpo.yoin.R.string.inbox_text_list_artists_two, distinct[0], distinct[1])
                    else -> context.getString(com.gpo.yoin.R.string.inbox_text_list_artists_more, distinct[0], distinct[1])
                }
            },
        )
    }

    /** The hosts of the listener's own Subsonic / Navidrome servers: a share there is in their library already. */
    private suspend fun ownServerHosts(): Set<String> {
        val profiles = profileManager()
        return profiles.profiles.first().mapNotNullTo(HashSet()) { profile ->
            (profiles.decodeCredentials(profile) as? com.gpo.yoin.data.profile.ProfileCredentials.Subsonic)
                ?.serverUrl?.let(com.gpo.yoin.shared.openin.YoinNavidromeShareParser::hostOf)
        }
    }

    /** Audio files shared into the Inbox (Inbox phase 2): their copies, kept while their entries are listed. */
    val inboxAudioFiles: com.gpo.yoin.data.inbox.InboxAudioFiles by lazy {
        com.gpo.yoin.data.inbox.InboxAudioFiles(
            dir = java.io.File(context.noBackupFilesDir, "inbox-audio"),
            repository = inboxRepository,
            matchMissing = { inboxCoordinator.matchMissing(it) },
            graceMs = ::inboxFileGraceMs,
            held = inboxHeld,
        ).also { it.watch(scope) }
    }

    /**
     * Screenshots and photos in the Inbox (YOI-97): their copies, the text read off them on the device and the songs
     * that text names. The worker starts with the first use and runs in the app's scope.
     */
    val inboxImages: com.gpo.yoin.data.inbox.image.InboxImages by lazy {
        val profiles = profileManager()
        com.gpo.yoin.data.inbox.image.InboxImages(
            dir = java.io.File(context.noBackupFilesDir, "inbox-images"),
            photos = java.io.File(context.cacheDir, com.gpo.yoin.data.inbox.image.InboxImages.PHOTO_DIR),
            shared = java.io.File(context.cacheDir, com.gpo.yoin.data.inbox.image.InboxImages.SHARED_DIR),
            repository = inboxRepository,
            reader = com.gpo.yoin.data.inbox.image.MlKitInboxTextReader(context),
            finder = com.gpo.yoin.data.inbox.image.ImageSongFinder(
                inboxAccounts,
            ),
            // The names in a picture's text: Gemini Nano where this device has it ready, else the AI service set up
            // in Settings (the text only), else the rules. Nano answers only the app in front: a picture read while
            // Yoin is off screen waits for Nano until Yoin is back (onScreen), it doesn't fall to the rules.
            names = com.gpo.yoin.data.inbox.image.ImageNameReader(
                device = {
                    if (geminiNanoModel.status() == com.gpo.yoin.data.highlight.NanoStatus.AVAILABLE) {
                        com.gpo.yoin.data.inbox.image.NanoSongNameModel(geminiNanoModel, onScreen = ::yoinOnScreen)
                    } else {
                        null
                    }
                },
                cloud = {
                    storage.aiProviderStore.aiSettings().takeIf { it.isReadyByItself() }?.let { ai ->
                        com.gpo.yoin.data.inbox.image.CloudSongNameModel { prompt ->
                            network.geminiService.complete(ai, prompt, timeoutSeconds = INBOX_NAMES_TIMEOUT_SECONDS)
                        }
                    }
                },
            ),
            graceMs = ::inboxFileGraceMs,
            onScreen = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
                .map { it.isAtLeast(Lifecycle.State.STARTED) },
            // A look-up no account answered, tried again: the network back (and Yoin back on screen, as artwork is),
            // the account in use switched or reconnected, its credentials renewed, an account added or removed.
            lookupsAgain = merge(
                com.gpo.yoin.ui.component.ArtworkRetrySignal.generation.drop(1),
                profiles.activeSource.map { it != null }.distinctUntilChanged().drop(1),
                profiles.activeProfileId.drop(1),
                profiles.credentialsRevision.drop(1),
                profiles.profiles.map { list -> list.map { it.id }.toSet() }.distinctUntilChanged().drop(1),
            ),
            links = network.musicLinkLookup,
        ).also { it.start(scope) }
    }

    private fun yoinOnScreen(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** The Open in Yoin card's 加入收件箱. */
    val openInInbox: com.gpo.yoin.data.inbox.OpenInInbox by lazy {
        com.gpo.yoin.data.inbox.OpenInInbox(scope, inboxCoordinator, keepLink = shareToInbox::share)
    }

    private fun inboxTrack(id: MediaId) = com.gpo.yoin.data.model.Track(
        id = id,
        title = null,
        artist = null,
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = null,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}

/** The AI service in Settings gets this long to name the songs in a picture's text. */
private const val INBOX_NAMES_TIMEOUT_SECONDS = 25L

/** A mention's thumbnail and peek card's cover, requested once at the larger (peek) size. */
internal const val MentionArtworkSizePx = 240
