package com.gpo.yoin.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import android.media.AudioManager
import android.net.ConnectivityManager
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.SubsonicCacheKey
import com.gpo.yoin.data.remote.SubsonicStreamUrls
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.data.source.plex.PlexUrls
import com.gpo.yoin.player.sing.SingMixerAudioProcessor
import com.gpo.yoin.player.sing.SingPlaybackSwitcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reads a song from [cache] before [upstream], and stores what [upstream]
 * plays. Every song is stored under [mediaCacheKey].
 */
@OptIn(UnstableApi::class)
internal fun mediaCacheDataSourceFactory(cache: Cache, upstream: DataSource.Factory): CacheDataSource.Factory =
    CacheDataSource.Factory()
        .setCache(cache)
        .setCacheKeyFactory(::mediaCacheKey)
        .setUpstreamDataSourceFactory(upstream)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

/**
 * A song's key in the media cache: [SubsonicCacheKey] for a signed Subsonic
 * stream url, else Media3's own key (the spec's key, or its url). The stream url
 * carries a salt drawn per process, so keyed on the url a song one process
 * stored is never found by the next: it downloads again online, and offline it
 * does not play although its bytes are on disk.
 */
@OptIn(UnstableApi::class)
internal fun mediaCacheKey(spec: DataSpec): String {
    spec.key?.let { return it }
    val url = spec.uri.toString()
    return SubsonicCacheKey.of(url) ?: url
}

/**
 * How the local player opens a song: file:// (a cached Sing stream, an Inbox file's copy) from disk, everything else
 * through [streams] (the downloads, the stream cache, the network). Every container is sniffed from its bytes, so a
 * file plays whatever its name says.
 */
@OptIn(UnstableApi::class)
internal fun localMediaSourceFactory(context: Context, streams: DataSource.Factory): DefaultMediaSourceFactory =
    DefaultMediaSourceFactory(
        DefaultDataSource.Factory(context, streams),
        // A transcoded mp3 is constant bit rate with no seek table of its own. Not Plex's.
        PlexMp3ExtractorsFactory(DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)),
    )

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var quickActions: SessionQuickActions? = null
    private var localPlayer: ExoPlayer? = null
    private var singSwitcher: SingPlaybackSwitcher? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        // The stream cache and the downloads are the process's, not the
        // service's: Settings reads and clears them, and the downloader fills one.
        val container = (application as YoinApplication).container
        // Session artwork urls can be built here before any window has opened.
        com.gpo.yoin.data.model.CoverSizes.install(this)
        val offlineDownloads = container.offlineDownloads
        val simpleCache = offlineDownloads.streamCache

        // The media queue: its own Dispatcher, so the stream never waits behind cover art or API calls
        // (YoinNetworkCore), while sharing their pool and so their open connections to the server.
        val httpClient = YoinNetworkCore.mediaClient
        val upstreamFactory = OkHttpDataSource.Factory(httpClient)
        val cacheDataSourceFactory = mediaCacheDataSourceFactory(simpleCache, upstreamFactory)
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val audioManager = getSystemService(AudioManager::class.java)
        val traits = SubsonicServerTraitsCache(httpClient)
        val resolver = SubsonicStreamResolver(
            settings = { StreamQualityPreference.current(this) },
            isUnmetered = { connectivity?.activeNetworkUnmetered() ?: false },
            outputKind = { audioManager?.currentOutputKind() ?: AudioOutputKind.Speaker },
            traitsFor = traits::traitsFor,
            sourceKbpsFor = SubsonicSourceBitrates::of,
        )
        streamResolver = resolver
        // Resolved above the cache, so a transcode is stored under its own key
        // (SubsonicCacheKey keeps maxBitRate and format).
        val streamingFactory = ResolvingDataSource.Factory(cacheDataSourceFactory, resolver)
        // A downloaded song plays from the downloads, offline and at the quality
        // it was kept at; anything else streams as above.
        val dataSourceFactory = OfflineFirstDataSource.Factory(
            downloads = offlineDownloads.downloadCache,
            fallback = streamingFactory,
            isComplete = offlineDownloads::isComplete,
            onOfflineOpen = { songRawId, key ->
                val quality = offlineDownloads.qualityOf(key)
                resolver.pin(
                    songRawId,
                    StreamDelivery(maxBitRateKbps = quality?.maxBitRateKbps, format = quality?.format),
                )
            },
        )
        // Plex songs have a way of their own; nothing above ever sees one.
        val plexSongs = PlexSongStreams(
            sessions = container.plexSessions,
            settings = { StreamQualityPreference.current(this) },
            isUnmetered = { connectivity?.activeNetworkUnmetered() ?: false },
            outputKind = { audioManager?.currentOutputKind() ?: AudioOutputKind.Speaker },
        )
        plexStreams = plexSongs
        val songSourceFactory = PlexOrOtherDataSource.Factory(
            plex = {
                PlexSongDataSource(
                    plexSongs,
                    simpleCache,
                    OkHttpDataSource.Factory(container.plexSessions.http.media),
                )
            },
            others = dataSourceFactory,
        )
        // Volume leveling, per song at the sample where it begins (ReplayGainAudioProcessor.kt).
        // A download whose page the cache no longer has still carries its gain.
        val replayGain = ReplayGainAudioProcessor(
            settings = { ReplayGainPreference.current(this) },
            gainFor = { item ->
                item.mediaMetadata.extras?.getBundle(EXTRA_REPLAY_GAIN)?.toReplayGain()
                    ?: offlineDownloads.library.value.replayGainOf(item.mediaId)
            },
        )

        // Sing (player/sing/): live, the mixer takes the separated vocal out of the playing original;
        // a 4-channel [I_L, I_R, V_L, V_R] stream (Lyra) leaves it as stereo at the vocal level. First
        // in the chain, so volume leveling sees the stereo it always sees.
        val singController = container.singController
        val singMixer = SingMixerAudioProcessor(singController.mixControl)

        // Multichannel songs are left to the system Spatializer (behaviour AUTO)
        // unless the listener turned spatial audio off (SpatialAudio.kt).
        val spatialAudio = container.spatialAudio
        var spatialMode = spatialAudio.state.value.mode

        val player = ExoPlayer.Builder(this)
            .setRenderersFactory(replayGainRenderersFactory(this, singMixer, replayGain))
            .setMediaSourceFactory(localMediaSourceFactory(this, songSourceFactory))
            .setAudioAttributes(musicAudioAttributes(spatialMode), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        localPlayer = player
        // Default play mode is repeat all (see PlayMode). PlaybackManager also
        // applies the user's current mode whenever Yoin starts a queue.
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(StreamFormatListener(player, resolver, plexSongs))
        player.addListener(PlexPlayOnListener(player))
        player.addAnalyticsListener(AudioOutputLog)
        singSwitcher = SingPlaybackSwitcher(
            player = player,
            controller = singController,
            scope = serviceScope,
            profileId = { container.profileManager.activeProfileId.value },
            isLocalOutput = { !_usingDlna.value },
            prebufferDataSourceFactory = cacheDataSourceFactory,
        ).also { it.start() }

        setMediaNotificationProvider(yoinNotificationProvider())
        val actions = SessionQuickActions(this, { container.playbackManager }, { container.repository })
        quickActions = actions
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(OpenNowPlayingActivity.pendingIntent(this))
            .setCallback(actions.callback)
            .setBitmapLoader(sessionBitmapLoader(this, container.plexSessions))
            .build()
            .also(actions::attach)
        _audioSessionId.value = player.audioSessionId
        serviceScope.launch {
            spatialAudio.state.collect { state ->
                if (state.mode == spatialMode) return@collect
                spatialMode = state.mode
                // Takes effect at once: the player reopens its audio output.
                player.setAudioAttributes(musicAudioAttributes(spatialMode), true)
            }
        }
        serviceScope.launch {
            container.dlnaManager.connectedDevice.collect { device ->
                // The local player stays paused throughout a remote session. Losing
                // a speaker never makes the phone start unexpectedly.
                player.pause()
                mediaSession?.setPlayer(if (device != null) container.dlnaManager.player else player)
                _usingDlna.value = device != null
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        val container = (application as YoinApplication).container
        if (mediaSession?.player === container.dlnaManager.player && container.dlnaManager.connectedDevice.value != null) {
            container.playbackManager.onRemotePlaybackServiceDestroyed()
        }
        serviceScope.cancel()
        singSwitcher?.release()
        singSwitcher = null
        quickActions?.release()
        quickActions = null
        mediaSession?.run {
            release()
        }
        localPlayer?.release()
        localPlayer = null
        streamResolver = null
        plexStreams = null
        _playingFormat.value = null
        mediaSession = null
        _usingDlna.value = false
        super.onDestroy()
    }

    /**
     * Keeps the stream choices of the playing song and the next one (the
     * player preloads it), and reports what the player decodes.
     */
    @OptIn(UnstableApi::class)
    private class StreamFormatListener(
        private val player: ExoPlayer,
        private val resolver: SubsonicStreamResolver,
        private val plexSongs: PlexSongStreams,
    ) : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val keep = listOfNotNull(
                mediaItem,
                player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let(player::getMediaItemAt),
            ).mapNotNull { it.localConfiguration?.uri?.toString() }
            resolver.retainOnly(keep.mapNotNull(SubsonicStreamUrls::songIdOf).toSet())
            plexSongs.retainOnly(keep.mapNotNull { PlexUrls.songOf(it)?.rawId }.toSet())
            _playingFormat.value = null
        }

        override fun onTracksChanged(tracks: Tracks) {
            val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            val format = group?.let { (0 until it.length).firstOrNull(it::isTrackSelected)?.let(it::getTrackFormat) }
            val mediaId = player.currentMediaItem?.mediaId
            _playingFormat.value = if (format != null && mediaId != null) {
                PlayingFormat(mediaId = mediaId, decoded = format.toAudioFormat())
            } else {
                null
            }
        }
    }

    companion object {
        /** Media3's notification with Yoin's status-bar mark instead of the default note. */
        @OptIn(UnstableApi::class)
        internal fun MediaSessionService.yoinNotificationProvider() =
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_stat_yoin)
            }

        private val _audioSessionId = MutableStateFlow(0)

        /** Audio session ID from ExoPlayer, observed by [AudioVisualizerManager]. */
        val audioSessionId: StateFlow<Int> = _audioSessionId.asStateFlow()

        @Volatile
        private var streamResolver: SubsonicStreamResolver? = null

        @Volatile
        private var plexStreams: PlexSongStreams? = null

        /** The stream the local player opened for a Subsonic or Plex song; null before it opens, and for any other. */
        internal fun streamDeliveryFor(song: MediaId): StreamDelivery? = when (song.provider) {
            MediaId.PROVIDER_SUBSONIC -> streamResolver?.deliveryFor(song.rawId)
            MediaId.PROVIDER_PLEX -> plexStreams?.deliveryFor(song.rawId)
            else -> null
        }

        private val _playingFormat = MutableStateFlow<PlayingFormat?>(null)

        /** What the local player is decoding now, as its tracks say; null when it has no audio track yet. */
        val playingFormat: StateFlow<PlayingFormat?> = _playingFormat.asStateFlow()

        private val _usingDlna = MutableStateFlow(false)
        /** The service has applied the route change before a handoff sends new commands. */
        internal val usingDlna: StateFlow<Boolean> = _usingDlna.asStateFlow()
    }
}
