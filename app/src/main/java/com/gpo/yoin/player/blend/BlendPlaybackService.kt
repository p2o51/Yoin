package com.gpo.yoin.player.blend

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.MoreExecutors
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.data.source.applemusic.AppleMusicSource
import com.gpo.yoin.player.AudioOutputKind
import com.gpo.yoin.player.EXTRA_REPLAY_GAIN
import com.gpo.yoin.player.OfflineFirstDataSource
import com.gpo.yoin.player.OpenNowPlayingActivity
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.PlaybackService.Companion.yoinNotificationProvider
import com.gpo.yoin.player.ReplayGainAudioProcessor
import com.gpo.yoin.player.ReplayGainPreference
import com.gpo.yoin.player.SessionQuickActions
import com.gpo.yoin.player.StreamDelivery
import com.gpo.yoin.player.StreamQualityPreference
import com.gpo.yoin.player.SubsonicServerTraitsCache
import com.gpo.yoin.player.SubsonicSourceBitrates
import com.gpo.yoin.player.SubsonicStreamResolver
import com.gpo.yoin.player.activeNetworkUnmetered
import com.gpo.yoin.player.applemusic.AppleMusicMedia3Player
import com.gpo.yoin.player.applemusic.AppleMusicPlaybackObservation
import com.gpo.yoin.player.buildMediaItem
import com.gpo.yoin.player.currentOutputKind
import com.gpo.yoin.player.localMediaSourceFactory
import com.gpo.yoin.player.mediaCacheDataSourceFactory
import com.gpo.yoin.player.musicAudioAttributes
import com.gpo.yoin.player.replayGainRenderersFactory
import com.gpo.yoin.player.toReplayGain
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/**
 * Production cross-source Blend [MediaSessionService]: drives one continuous logical MediaSession
 * backed by ExoPlayer (Subsonic / Navidrome) and Apple MusicKit ([AppleMusicMedia3Player]) using
 * PR #72's confirmed quiesce and native start-position gates. Never mutates `activeProfileId`.
 */
@UnstableApi
class BlendPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var quickActions: SessionQuickActions? = null
    private lateinit var localPlayer: ExoPlayer
    internal lateinit var mirrorPlayer: BlendMirrorPlayer
        private set

    private var applePlayer: AppleMusicMedia3Player? = null
    private var appleProfileId: String? = null
    private var appleSource: AppleMusicSource? = null
    private var activeProvider: String? = null

    @Volatile
    private var nativeApple: AppleMusicPlaybackObservation? = null

    @Volatile
    private var nativeAppleAtMs: Long = 0L

    @Volatile
    private var destroyed: Boolean = false

    private var onBackendChanged: (() -> Unit)? = null
    private var onExternalCommand: ((BlendTransportCommand) -> Unit)? = null

    private val backendListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!destroyed) {
                mirrorPlayer.publish()
                onBackendChanged?.invoke()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val container = (application as YoinApplication).container
        CoverSizes.install(this)
        val offlineDownloads = container.offlineDownloads
        val upstreamFactory = OkHttpDataSource.Factory(YoinNetworkCore.mediaClient)
        val cacheDataSourceFactory = mediaCacheDataSourceFactory(offlineDownloads.streamCache, upstreamFactory)
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val audioManager = getSystemService(AudioManager::class.java)
        val traits = SubsonicServerTraitsCache(YoinNetworkCore.mediaClient)
        val resolver = SubsonicStreamResolver(
            settings = { StreamQualityPreference.current(this) },
            isUnmetered = { connectivity?.activeNetworkUnmetered() ?: false },
            outputKind = { audioManager?.currentOutputKind() ?: AudioOutputKind.Speaker },
            traitsFor = traits::traitsFor,
            sourceKbpsFor = SubsonicSourceBitrates::of,
        )
        val streamingFactory = ResolvingDataSource.Factory(cacheDataSourceFactory, resolver)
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
        val replayGain = ReplayGainAudioProcessor(
            settings = { ReplayGainPreference.current(this) },
            gainFor = { item ->
                item.mediaMetadata.extras?.getBundle(EXTRA_REPLAY_GAIN)?.toReplayGain()
                    ?: offlineDownloads.library.value.replayGainOf(item.mediaId)
            },
        )
        val spatialAudio = container.spatialAudio
        var spatialMode = spatialAudio.state.value.mode
        localPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(replayGainRenderersFactory(this, replayGain))
            .setMediaSourceFactory(localMediaSourceFactory(this, dataSourceFactory))
            .setAudioAttributes(musicAudioAttributes(spatialMode), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { it.addListener(backendListener) }

        mirrorPlayer = BlendMirrorPlayer { command -> onExternalCommand?.invoke(command) }
        setMediaNotificationProvider(yoinNotificationProvider())
        val actions = SessionQuickActions(this, { container.playbackManager }, { container.repository })
        quickActions = actions
        mediaSession = MediaSession.Builder(this, mirrorPlayer)
            .setId("yoin-blend")
            .setSessionActivity(OpenNowPlayingActivity.pendingIntent(this))
            .setCallback(actions.callback)
            .build()
            .also(actions::attach)

        serviceScope.launch {
            spatialAudio.state.collect { state ->
                if (state.mode == spatialMode) return@collect
                spatialMode = state.mode
                localPlayer.setAudioAttributes(musicAudioAttributes(spatialMode), true)
            }
        }
        activeService.value = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!mirrorPlayer.wantsPlay && !mirrorPlayer.transitioning) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        destroyed = true
        if (activeService.value === this) activeService.value = null
        serviceScope.cancel()
        quickActions?.detach()
        quickActions?.release()
        quickActions = null
        localPlayer.stopForMixedHandoff()
        applePlayer?.stop()
        mediaSession?.release()
        mediaSession = null
        localPlayer.removeListener(backendListener)
        localPlayer.release()
        releaseAppleBackend()
        mirrorPlayer.backend = null
        mirrorPlayer.release()
        super.onDestroy()
    }

    internal fun attachCallbacks(
        onBackendChanged: () -> Unit,
        onExternalCommand: (BlendTransportCommand) -> Unit,
    ) {
        this.onBackendChanged = onBackendChanged
        this.onExternalCommand = onExternalCommand
    }

    internal suspend fun startEntry(
        resolved: BlendResolvedEntry,
        play: Boolean,
        positionMs: Long,
        profileManager: ProfileManager,
        isTicketCurrent: () -> Boolean,
    ) {
        stopAndQuiesce(stop = true, reason = "blend_handoff")
        ensureCurrent(isTicketCurrent)
        val entry = resolved.entry
        Log.i(
            TAG,
            "Starting entry provider=${entry.provider} id=${entry.track.id.rawId} " +
                "title=${entry.track.title} play=$play pos=$positionMs",
        )
        val backend: Player = if (entry.provider == MediaId.PROVIDER_APPLE_MUSIC) {
            ensureAppleBackend(entry.profileId, profileManager, isTicketCurrent)
        } else {
            localPlayer
        }
        ensureCurrent(isTicketCurrent)
        val beforeSequence = nativeApple?.sequence ?: 0L
        val beforeQueue = nativeApple?.queueEpoch ?: 0L
        activeProvider = entry.provider
        mirrorPlayer.backend = backend
        mirrorPlayer.publish()

        backend.repeatMode = Player.REPEAT_MODE_OFF
        backend.shuffleModeEnabled = false
        backend.setMediaItems(listOf(resolved.mediaItem), 0, positionMs.coerceAtLeast(0L))
        backend.playWhenReady = play
        backend.prepare()

        awaitStarted(
            provider = entry.provider,
            mediaItem = resolved.mediaItem,
            play = play,
            beforeSequence = beforeSequence,
            requireNewQueue = true,
            beforeQueue = beforeQueue,
            isTicketCurrent = isTicketCurrent,
        )
        Log.i(
            TAG,
            "Started entry provider=${entry.provider} id=${entry.track.id.rawId} title=${entry.track.title}",
        )
    }

    internal suspend fun pauseActive() {
        stopAndQuiesce(stop = false, reason = "blend_pause")
    }

    internal suspend fun resumeActive(isTicketCurrent: () -> Boolean) {
        val backend = mirrorPlayer.backend ?: return
        val provider = activeProvider ?: return
        val mediaItem = backend.currentMediaItem ?: return
        val beforeSequence = nativeApple?.sequence ?: 0L
        backend.play()
        awaitStarted(
            provider = provider,
            mediaItem = mediaItem,
            play = true,
            beforeSequence = beforeSequence,
            requireNewQueue = false,
            isTicketCurrent = isTicketCurrent,
        )
    }

    internal fun seekActive(positionMs: Long) {
        mirrorPlayer.backend?.seekTo(positionMs.coerceAtLeast(0L))
        mirrorPlayer.publish()
    }

    internal suspend fun stopAndQuiesce(stop: Boolean, reason: String) {
        val beforeSequence = nativeApple?.sequence ?: 0L
        val nativeGate = MixedNativeStopGate(beforeSequence)
        var localStableAt = 0L
        var localPosition = localPlayer.currentPosition
        if (stop) {
            applePlayer?.stop()
            localPlayer.stopForMixedHandoff()
        } else {
            applePlayer?.pause()
            localPlayer.pause()
        }
        withTimeout(QUIESCE_TIMEOUT_MS) {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val sample = nativeApple
                val appleQuiet = applePlayer == null || (
                    sample != null && nativeGate.observe(
                        sequence = sample.sequence,
                        elapsedMs = nativeAppleAtMs,
                        stopped = sample.stopped || !stop,
                        playing = sample.playing,
                        error = sample.error,
                        positionMs = sample.positionMs,
                    )
                )
                val localQuiet = !localPlayer.isPlaying && !localPlayer.playWhenReady &&
                    (!stop || localPlayer.playbackState == Player.STATE_IDLE || localPlayer.playbackState == Player.STATE_ENDED)
                if (!localQuiet || abs(localPlayer.currentPosition - localPosition) > POSITION_SLACK_MS) {
                    localStableAt = 0L
                    localPosition = localPlayer.currentPosition
                } else if (localStableAt == 0L) {
                    localStableAt = now
                }
                if (appleQuiet && localStableAt > 0L && now - localStableAt >= LOCAL_STABLE_MS) {
                    break
                }
                delay(POLL_MS)
            }
        }
        Log.d(TAG, "Quiesce confirmed (stop=$stop, reason=$reason)")
    }

    internal fun currentStatus(): BlendBackendStatus {
        val backend = mirrorPlayer.backend ?: return BlendBackendStatus()
        val duration = backend.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        return BlendBackendStatus(
            isPlaying = backend.isPlaying,
            playWhenReady = backend.playWhenReady,
            positionMs = backend.currentPosition.coerceAtLeast(0L),
            bufferedPositionMs = backend.bufferedPosition.coerceAtLeast(0L),
            durationMs = duration,
            isEnded = backend.playbackState == Player.STATE_ENDED,
            isBuffering = backend.playbackState == Player.STATE_BUFFERING,
            errorMessage = backend.playerError?.message,
            audioSessionId = if (backend === localPlayer) localPlayer.audioSessionId else 0,
        )
    }

    internal fun stopSessionAndSelf() {
        mirrorPlayer.backend = null
        mirrorPlayer.entries = emptyList()
        mirrorPlayer.index = -1
        mirrorPlayer.wantsPlay = false
        mirrorPlayer.transitioning = false
        mirrorPlayer.completed = false
        mirrorPlayer.publish()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun ensureAppleBackend(
        profileId: String,
        profileManager: ProfileManager,
        isTicketCurrent: () -> Boolean,
    ): AppleMusicMedia3Player {
        val existing = applePlayer
        if (existing != null && appleProfileId == profileId) return existing

        releaseAppleBackend()
        val profile = profileManager.profiles.first().firstOrNull {
            it.id == profileId && it.provider == MediaId.PROVIDER_APPLE_MUSIC
        } ?: error("Apple Music profile unavailable")
        val credentials = profileManager.decodeCredentials(profile) as? ProfileCredentials.AppleMusic
            ?: error("Apple Music credentials missing")
        val source = AppleMusicSource(
            credentials,
            (application as YoinApplication).container.appleMusicDeveloperTokens.forEndpoint(credentials.endpoint),
        )
        val developerToken = withTimeout(TOKEN_TIMEOUT_MS) { source.refreshPlaybackToken() }
        ensureCurrent(isTicketCurrent)
        appleSource = source
        appleProfileId = profileId
        return AppleMusicMedia3Player(
            context = this,
            developerToken = developerToken,
            userToken = credentials.musicUserToken,
            refreshDeveloperToken = { source.refreshPlaybackToken() },
            onObservation = { observation ->
                nativeApple = observation
                nativeAppleAtMs = SystemClock.elapsedRealtime()
                if (!destroyed) {
                    mirrorPlayer.publish()
                    onBackendChanged?.invoke()
                }
            },
        ).also { player ->
            player.addListener(backendListener)
            applePlayer = player
        }
    }

    private fun releaseAppleBackend() {
        applePlayer?.removeListener(backendListener)
        applePlayer?.stop()
        applePlayer?.release()
        applePlayer = null
        appleProfileId = null
        appleSource?.dispose()
        appleSource = null
        nativeApple = null
        nativeAppleAtMs = 0L
    }

    private suspend fun awaitStarted(
        provider: String,
        mediaItem: MediaItem,
        play: Boolean,
        beforeSequence: Long,
        requireNewQueue: Boolean,
        beforeQueue: Long = 0L,
        isTicketCurrent: () -> Boolean,
    ) = withTimeout(START_TIMEOUT_MS) {
        val expectedCatalogId = mediaItem.mediaMetadata.extras?.getString("appleMusicCatalogId")
            ?: mediaItem.mediaId.removePrefix("${MediaId.PROVIDER_APPLE_MUSIC}:")
        while (true) {
            ensureCurrent(isTicketCurrent)
            if (provider == MediaId.PROVIDER_APPLE_MUSIC) {
                val sample = nativeApple
                check(sample?.error != true) { sample?.message ?: "Apple Music start failed" }
                val identityMatches = sample?.catalogId == expectedCatalogId
                if (sample != null &&
                    sample.sequence > beforeSequence &&
                    identityMatches &&
                    (!requireNewQueue || sample.queueEpoch > beforeQueue) &&
                    sample.startPositionConfirmed &&
                    sample.playing == play &&
                    (!play || sample.positionMs > 0L)
                ) {
                    return@withTimeout
                }
            } else {
                check(localPlayer.playerError == null) {
                    localPlayer.playerError?.message ?: "Local playback failed"
                }
                if (localPlayer.currentMediaItem?.mediaId == mediaItem.mediaId &&
                    localPlayer.playbackState == Player.STATE_READY &&
                    localPlayer.isPlaying == play &&
                    localPlayer.playWhenReady == play &&
                    (!play || localPlayer.currentPosition > 0L)
                ) {
                    return@withTimeout
                }
            }
            delay(POLL_MS)
        }
    }

    private suspend fun ensureCurrent(isTicketCurrent: () -> Boolean) {
        currentCoroutineContext().ensureActive()
        if (!isTicketCurrent()) throw CancellationException("Stale blend playback epoch")
    }

    companion object {
        private const val TAG = "BlendPlaybackService"
        private const val QUIESCE_TIMEOUT_MS = 12_000L
        private const val START_TIMEOUT_MS = 60_000L
        private const val TOKEN_TIMEOUT_MS = 25_000L
        private const val LOCAL_STABLE_MS = 400L
        private const val POSITION_SLACK_MS = 100L
        private const val POLL_MS = 50L

        internal val activeService = MutableStateFlow<BlendPlaybackService?>(null)
    }
}

/**
 * Production [BlendBackendDriver] that connects to [BlendPlaybackService] via Media3 [MediaController]
 * and resolves cross-account streams via [ProfileManager.withSourceFor] without switching profiles.
 */
@UnstableApi
internal class AndroidBlendBackendDriver(
    private val context: Context,
    private val profileManager: ProfileManager,
) : BlendBackendDriver {

    private var controller: MediaController? = null
    private var onBackendChanged: (() -> Unit)? = null
    private var onExternalCommand: ((BlendTransportCommand) -> Unit)? = null

    override fun setCallbacks(
        onBackendChanged: () -> Unit,
        onExternalCommand: (BlendTransportCommand) -> Unit,
    ) {
        this.onBackendChanged = onBackendChanged
        this.onExternalCommand = onExternalCommand
        BlendPlaybackService.activeService.value?.attachCallbacks(onBackendChanged, onExternalCommand)
    }

    override suspend fun ensureConnected() {
        val current = BlendPlaybackService.activeService.value
        if (current != null && controller != null) {
            attachCallbacks(current)
            return
        }
        if (controller == null) {
            val token = SessionToken(context, ComponentName(context, BlendPlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            controller = suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { MediaController.releaseFuture(future) }
                Futures.addCallback(
                    future,
                    object : FutureCallback<MediaController> {
                        override fun onSuccess(result: MediaController) {
                            continuation.resume(result) { _, _, _ -> MediaController.releaseFuture(future) }
                        }

                        override fun onFailure(t: Throwable) {
                            continuation.resumeWithException(t)
                        }
                    },
                    MoreExecutors.directExecutor(),
                )
            }
        }
        val service = withTimeout(CONNECT_TIMEOUT_MS) {
            BlendPlaybackService.activeService.first { it != null }!!
        }
        attachCallbacks(service)
    }

    override suspend fun resolveEntry(entry: BlendQueueEntry): BlendResolvedEntry? {
        return profileManager.withSourceFor(entry.profileId) { source ->
            if (source.id != entry.provider) return@withSourceFor null
            val mediaItem = buildMediaItem(entry.track, source)
            val coverUrl = entry.track.coverArt?.let { ref -> source.resolveCoverUrl(ref, CoverSizes.heroPx) }
            BlendResolvedEntry(entry = entry, mediaItem = mediaItem, coverUrl = coverUrl)
        }
    }

    override suspend fun startEntry(
        resolved: BlendResolvedEntry,
        play: Boolean,
        positionMs: Long,
        isTicketCurrent: () -> Boolean,
    ) {
        val service = requireNotNull(BlendPlaybackService.activeService.value) { "BlendPlaybackService not connected" }
        service.startEntry(resolved, play, positionMs, profileManager, isTicketCurrent)
    }

    override suspend fun pause() {
        BlendPlaybackService.activeService.value?.pauseActive()
    }

    override suspend fun resume(isTicketCurrent: () -> Boolean) {
        BlendPlaybackService.activeService.value?.resumeActive(isTicketCurrent)
    }

    override suspend fun seekTo(positionMs: Long) {
        BlendPlaybackService.activeService.value?.seekActive(positionMs)
    }

    override suspend fun stopAndQuiesce(reason: String) {
        BlendPlaybackService.activeService.value?.stopAndQuiesce(stop = true, reason = reason)
    }

    override suspend fun releaseSession() {
        controller?.release()
        controller = null
        BlendPlaybackService.activeService.value?.stopSessionAndSelf()
    }

    override fun syncMirror(
        entries: List<BlendQueueEntry>,
        currentIndex: Int,
        playMode: PlayMode,
        wantsPlay: Boolean,
        transitioning: Boolean,
        completed: Boolean,
        failureMessage: String?,
        resolvedMediaItems: Map<String, MediaItem>,
    ) {
        val service = BlendPlaybackService.activeService.value ?: return
        val mirror = service.mirrorPlayer
        mirror.entries = entries
        mirror.index = currentIndex
        mirror.playMode = playMode
        mirror.wantsPlay = wantsPlay
        mirror.transitioning = transitioning
        mirror.completed = completed
        mirror.failureMessage = failureMessage
        mirror.resolvedItems = resolvedMediaItems.toMap()
        mirror.publish()
    }

    override fun currentStatus(): BlendBackendStatus =
        BlendPlaybackService.activeService.value?.currentStatus() ?: BlendBackendStatus()

    private fun attachCallbacks(service: BlendPlaybackService) {
        val changed = onBackendChanged
        val command = onExternalCommand
        if (changed != null && command != null) {
            service.attachCallbacks(changed, command)
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
    }
}
