package com.gpo.yoin.player

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.session.MediaController
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.applemusic.AppleMusicValidationService
import com.gpo.yoin.player.blend.BlendPlaybackCoordinator
import com.gpo.yoin.player.dlna.DlnaDevice
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates backend-neutral playback across Media3 (Subsonic ExoPlayer & Apple Music MusicKit),
 * Spotify App Remote, Chromecast, and DLNA renderers.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackManager(
    private val context: Context,
    private val repository: YoinRepository,
    private val castManager: CastManager? = null,
    private val dlnaManager: DlnaManager? = null,
    spotifyClientIdProvider: () -> String,
    /** Clock used by [SpotifyContextSync] to time unconfirmed Spotify starts. */
    spotifyContextClock: () -> Long = SystemClock::elapsedRealtime,
    /** Subsonic scrobble reporter (null when play reporting is unused). */
    scrobbleReporter: ScrobbleReporter? = null,
    /** Production cross-source Blend playback coordinator (null in isolated single-profile tests). */
    private val blendCoordinator: BlendPlaybackCoordinator? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queueReadsScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private var playbackGeneration = 0L
    private var loadingStart: Job? = null

    /** What the queue was started from ([play]'s origin), for [replaceInQueue]; null: something that never changes it. */
    private var queueOrigin: String? = null

    /** [queueOrigin] of the queue the player really has: a start that fails leaves it that one. */
    private var settledOrigin: String? = null
    private var startingQueue: Job? = null
    private var activeBackend: PlaybackBackend = PlaybackBackend.NONE

    /** User's preferred play mode (repeat all by default), preserved across provider switches. */
    private var preferredPlayMode: PlayMode = PlayMode.RepeatAll

    private val _currentActivityContext = MutableStateFlow<ActivityContext>(ActivityContext.None)
    val currentActivityContext: StateFlow<ActivityContext> = _currentActivityContext.asStateFlow()

    // Field name preserved for debug audit tools that inspect playback state directly.
    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    /** One-shot shell events (actionable snackbars for Spotify connection and scope errors). */
    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()

    private val positionTracker: PlaybackPositionTracker = PlaybackPositionTracker(
        scope = scope,
        activeBackend = { activeBackend },
        localPlayer = { media3Controller.controller },
        currentState = { _playbackState.value },
        updateState = { transform -> _playbackState.value = transform(_playbackState.value) },
        blendPosition = {
            blendCoordinator?.let { it.livePositionMs() to it.liveBufferedPositionMs() }
        },
    )

    private val scrobbleTracker: PlayHistoryScrobbleTracker = PlayHistoryScrobbleTracker(
        scope = scope,
        repository = repository,
        scrobbleReporter = scrobbleReporter,
        activeBackend = { activeBackend },
        isSpotifyContextSettled = { spotifyBridge.isContextSettled },
        currentActivityContext = { _currentActivityContext.value },
        currentTrackOwnerProfileId = { _playbackState.value.currentTrackProfileId },
    )

    private val media3Controller: Media3QueueController = Media3QueueController(
        context = context,
        scope = scope,
        castManager = castManager,
        dlnaManager = dlnaManager,
        activeBackend = { activeBackend },
        currentState = { _playbackState.value },
        updateState = { transform -> _playbackState.value = transform(_playbackState.value) },
        onPublishPlaybackState = ::publishPlaybackState,
        onStartPositionUpdates = positionTracker::start,
        onStopPositionUpdates = positionTracker::stop,
        onRepeatTransition = scrobbleTracker::onRepeatTransition,
        onResetIdleState = ::resetIdleState,
    )

    private val spotifyBridge: SpotifyPlaybackBridge = SpotifyPlaybackBridge(
        context = context,
        scope = scope,
        repository = repository,
        spotifyClientIdProvider = spotifyClientIdProvider,
        spotifyContextClock = spotifyContextClock,
        activeBackend = { activeBackend },
        setActiveBackend = { activeBackend = it },
        hasLocalController = { media3Controller.controller != null },
        currentPlaybackState = { _playbackState.value },
        currentActivityContext = { _currentActivityContext.value },
        setActivityContext = { _currentActivityContext.value = it },
        onPublishPlaybackState = ::publishPlaybackState,
        onAnchorSpotifyPosition = positionTracker::anchorSpotifyPosition,
        onDisconnectLocalController = media3Controller::disconnectLocalController,
        onSyncLocalState = media3Controller::syncState,
        onRecordPlayIfDue = scrobbleTracker::recordPlayIfDue,
        onEmitEvent = { event -> scope.launch { _events.emit(event) } },
        onHandoffSettled = { tookOver -> if (tookOver) settledOrigin = queueOrigin else queueOrigin = settledOrigin },
    )

    private val dlnaCoordinator: DlnaHandoffCoordinator = DlnaHandoffCoordinator(
        context = context,
        scope = scope,
        repository = repository,
        castManager = castManager,
        dlnaManager = dlnaManager,
        currentGeneration = { playbackGeneration },
        activeBackend = { activeBackend },
        localController = { media3Controller.controller },
        requestedMedia3Source = { media3Controller.requestedMedia3Source },
        isHostStarted = { positionTracker.hostStarted },
        onStopPositionUpdates = positionTracker::stop,
        onDisconnectLocalController = media3Controller::disconnectLocalController,
        onConnectInBackground = media3Controller::connectInBackground,
        onResetIdleState = ::resetIdleState,
        onSyncLocalState = media3Controller::syncState,
    )

    init {
        blendCoordinator?.attachListener(
            object : BlendPlaybackCoordinator.StateListener {
                override fun onBlendStatePublished(state: PlaybackState) {
                    if (activeBackend != PlaybackBackend.BLEND) return
                    publishPlaybackState(state)
                }

                override fun onBlendActivityContext(context: ActivityContext) {
                    if (activeBackend == PlaybackBackend.BLEND || context == ActivityContext.None) {
                        _currentActivityContext.value = context
                    }
                }

                override fun onBlendRepeatTransition() {
                    if (activeBackend == PlaybackBackend.BLEND) scrobbleTracker.onRepeatTransition()
                }

                override fun onBlendIdleReset() {
                    if (activeBackend == PlaybackBackend.BLEND) {
                        activeBackend = PlaybackBackend.NONE
                        positionTracker.stop()
                        resetIdleState()
                    }
                }
            },
        )
        spotifyBridge.bindContentBrowser()
        castManager?.let { cm -> scope.launch { cm.castState.collect { updateCastOutputState() } } }
        dlnaManager?.let { dm -> scope.launch { dm.connectedDevice.collect { updateCastOutputState() } } }
        scope.launch {
            repository.activeProviderId.collect { providerId ->
                if (providerId == MediaId.PROVIDER_SPOTIFY) spotifyBridge.warmConnection()
            }
        }
    }

    private fun updateCastOutputState() {
        val dlnaDevice = dlnaManager?.connectedDevice?.value
        val castConnected = castManager?.castState?.value as? CastState.Connected
        _playbackState.value = _playbackState.value.copy(
            isCasting = dlnaDevice != null || castConnected != null,
            castDeviceName = dlnaDevice?.name ?: castConnected?.deviceName,
        )
    }

    /** Opens the Spotify app without altering its playback so a parked start can resume on return. */
    fun openSpotify(): Boolean = spotifyBridge.openSpotify()

    /** Re-reads the active Spotify Connect device after [afterMs] (e.g. after a device switch). */
    fun refreshSpotifyDevice(afterMs: Long = 0L) = spotifyBridge.refreshSpotifyDevice(afterMs)

    suspend fun connect() = media3Controller.connect()

    fun connectInBackground() = media3Controller.connectInBackground()

    fun onHostStart(hostContext: Context) {
        positionTracker.onHostStart()
        spotifyBridge.onHostStart(hostContext)
        if (media3Controller.controller == null && dlnaManager?.connectedDevice?.value != null) {
            connectInBackground()
        }
        if (repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY) {
            spotifyBridge.warmConnection()
        }
    }

    /** Updates the active host Activity without disrupting existing connections. */
    fun onHostChanged(hostContext: Context) = spotifyBridge.onHostChanged(hostContext)

    fun onHostStop() {
        // Stop the ticker before Spotify teardown so preserved snapshots cannot re-arm 4 Hz wakeups.
        positionTracker.onHostStop()
        spotifyBridge.onHostStop()
    }

    /** Stops any active DLNA renderer first; a failed Stop leaves the previous profile intact. */
    suspend fun disconnectForProfileChange() {
        playbackGeneration++
        dlnaCoordinator.disconnectForProfileChange()
        disconnect()
    }

    /** Confirms a remote DLNA stop after the playback service is destroyed. */
    fun onRemotePlaybackServiceDestroyed() = dlnaCoordinator.onRemotePlaybackServiceDestroyed()

    fun disconnect() {
        forgetOrigin()
        playbackGeneration++
        cancelLoadingStart()
        queueReadsScope.coroutineContext.cancelChildren()
        AppleMusicValidationService.stop(context)
        blendCoordinator?.stop(resetIdle = false)
        spotifyBridge.onFullDisconnect()
        dlnaCoordinator.startBackgroundDisconnect()
        activeBackend = PlaybackBackend.NONE
        positionTracker.stop()
        media3Controller.stopAndDisconnect()
        resetIdleState()
    }

    /**
     * Starts cross-source Blend playback for flattened [entries] under `ActivityContext.Blend`.
     * Cleanly stops any active single-profile backend without mutating `activeProfileId`.
     */
    fun playBlend(
        blendId: String,
        blendName: String,
        entries: List<BlendQueueEntry>,
        startIndex: Int = 0,
        shuffled: Boolean = false,
        coverArtId: String? = null,
        explicitStart: Boolean = true,
        startPaused: Boolean = false,
    ) {
        val coordinator = blendCoordinator ?: return
        if (entries.isEmpty()) return
        forgetOrigin()
        playbackGeneration++
        cancelLoadingStart()
        AppleMusicValidationService.stop(context)
        spotifyBridge.disconnectRemote()
        dlnaCoordinator.startBackgroundDisconnect()
        media3Controller.stopAndDisconnect()
        activeBackend = PlaybackBackend.BLEND
        scrobbleTracker.onQueueStart(entries.map { it.track })
        val resolvedCover = coverArtId
            ?: entries.firstNotNullOfOrNull { CoverRef.toStorageKey(it.track.coverArt) }
        coordinator.startBlend(
            blendId = blendId,
            blendName = blendName,
            coverArtId = resolvedCover,
            entries = entries,
            startIndex = startIndex,
            shuffled = shuffled,
            preferredPlayMode = preferredPlayMode,
            explicitStart = explicitStart,
            startPaused = startPaused,
        )
    }

    /** Convenience overload that plays a resolved [BlendDetail] using its flattened playable entries. */
    fun playBlend(
        detail: BlendDetail,
        entries: List<BlendQueueEntry>,
        startIndex: Int = 0,
        shuffled: Boolean = false,
        explicitStart: Boolean = true,
    ) = playBlend(
        blendId = detail.id,
        blendName = detail.title,
        entries = entries,
        startIndex = startIndex,
        shuffled = shuffled,
        coverArtId = detail.blocks.firstNotNullOfOrNull { CoverRef.toStorageKey(it.coverArt) },
        explicitStart = explicitStart,
    )

    /**
     * Starts [tracks] at [startIndex] on [source]. Drops unplayable Apple Music imports and
     * applies the Apple Music start window when needed before routing to the provider's backend.
     */
    fun play(
        tracks: List<Track>,
        startIndex: Int = 0,
        source: MusicSource,
        activityContext: ActivityContext = ActivityContext.None,
        shuffled: Boolean = false,
        explicitStart: Boolean = true,
        startPositionMs: Long = 0L,
        startPaused: Boolean = false,
        origin: String? = null,
    ) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        cancelLoadingStart()
        startPlayable(
            tracks,
            startIndex,
            source,
            activityContext,
            shuffled,
            explicitStart,
            startPositionMs,
            startPaused,
            origin,
        )
    }

    /** Loads a queue asynchronously in the player scope so rotation or pane closure does not drop the tap. */
    fun playWhenLoaded(
        source: MusicSource,
        activityContext: ActivityContext = ActivityContext.None,
        explicitStart: Boolean = true,
        load: suspend () -> List<Track>,
    ) {
        cancelLoadingStart()
        loadingStart = scope.launch {
            val tracks = readQueue(load)
            ensureActive()
            loadingStart = null
            if (tracks.isNotEmpty()) {
                startPlayable(tracks, 0, source, activityContext, shuffled = false, explicitStart = explicitStart)
            }
        }
    }

    /** Loads and appends tracks in the player scope, invoking [onQueued] with the queued playable count. */
    fun queueWhenLoaded(
        source: MusicSource,
        next: Boolean,
        load: suspend () -> List<Track>,
        onQueued: (count: Int) -> Unit,
    ) {
        queueReadsScope.launch {
            val songs = queueableSongs(readQueue(load)) ?: return@launch
            if (songs.isNotEmpty()) addToQueue(songs, source, next)
            onQueued(songs.size)
        }
    }

    fun playSingle(
        track: Track,
        source: MusicSource,
        activityContext: ActivityContext = ActivityContext.None,
    ) = play(listOf(track), 0, source, activityContext)

    /** Hands a direct Subsonic stream to [device] after the local player pauses. */
    suspend fun transferToDlna(device: DlnaDevice): Result<Unit> = dlnaCoordinator.transferToDlna(device)

    /** Stops the DLNA renderer before restoring the queue and position on this device. */
    suspend fun transferFromDlna(): Result<Unit> = dlnaCoordinator.transferFromDlna()

    /** Authoritative current playback position, even while the foreground ticker is paused. */
    fun livePositionMs(): Long = positionTracker.livePositionMs()

    fun pause() {
        PlayTrace.log("pause $activeBackend")
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.pause()
            PlaybackBackend.BLEND -> blendCoordinator?.pause()
            else -> media3Controller.pause()
        }
    }

    fun resume() {
        AppleMusicValidationService.stop(context)
        PlayTrace.log("resume $activeBackend")
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.resume()
            PlaybackBackend.BLEND -> blendCoordinator?.resume()
            else -> media3Controller.resume()
        }
    }

    fun skipNext() {
        PlayTrace.log("next $activeBackend")
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.skipNext()
            PlaybackBackend.BLEND -> blendCoordinator?.skipNext()
            else -> media3Controller.skipNext()
        }
    }

    fun skipPrevious() {
        PlayTrace.log("previous $activeBackend")
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.skipPrevious()
            PlaybackBackend.BLEND -> blendCoordinator?.skipPrevious()
            else -> media3Controller.skipPrevious()
        }
    }

    fun seekTo(positionMs: Long) {
        PlayTrace.log("seek $positionMs $activeBackend")
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.seekTo(positionMs)
            PlaybackBackend.BLEND -> blendCoordinator?.seekTo(positionMs)
            else -> media3Controller.seekTo(positionMs)
        }
    }

    fun setRepeatMode(mode: Int) {
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.setRepeatMode(mode)
            PlaybackBackend.BLEND -> blendCoordinator?.setRepeatMode(mode)
            else -> media3Controller.setRepeatMode(mode)
        }
    }

    /** Switches the play mode on the active backend and remembers it for subsequent Yoin-started queues. */
    fun setPlayMode(mode: PlayMode) {
        preferredPlayMode = mode
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.setPlayMode(mode, _playbackState.value.playMode)
            PlaybackBackend.BLEND -> blendCoordinator?.setPlayMode(mode)
            else -> media3Controller.switchPlayMode(mode)
        }
    }

    fun addToQueue(track: Track, source: MusicSource) = addToQueue(listOf(track), source, next = false)

    /** Queues playable [tracks] either immediately next ([next] = true) or after existing user-queued items. */
    fun addToQueue(tracks: List<Track>, source: MusicSource, next: Boolean) {
        val playable = tracks.filterNot { it.isUnplayableAppleImport }
        if (playable.isEmpty()) return
        queueTracks(playable, source, next)
    }

    /** Moves queue entry [from] to [to] on local Media3 queues. */
    fun moveQueueItem(from: Int, to: Int) {
        if (from == to || activeBackend == PlaybackBackend.SPOTIFY_REMOTE || activeBackend == PlaybackBackend.BLEND) {
            return
        }
        media3Controller.moveQueueItem(from, to)
    }

    /**
     * Removes queue entry [index] (other than the currently playing item) on local Media3 queues. With [entryId]
     * (and its [songId]), that entry wherever it is by now: never another song that took its place.
     */
    fun removeQueueItem(index: Int, entryId: String? = null, songId: String? = null) {
        if (activeBackend == PlaybackBackend.SPOTIFY_REMOTE || activeBackend == PlaybackBackend.BLEND) return
        media3Controller.removeQueueItem(index, entryId, songId)
    }

    /** Whether what plays was started from [origin] ([play]). */
    fun playsFrom(origin: String): Boolean = queueOrigin == origin

    /**
     * [track], of [source], in the place of every [old] in the queue started from [origin] ([play]): a match put right
     * where the list was made (YOI-226). One still to come changes unheard; the one playing gives way to [track] from
     * its beginning, and the list goes on after it. What the listener queued by hand stays, and so does a queue started
     * from anything else: false then, and nothing happens. A Blend is never started from such a list.
     */
    fun replaceInQueue(origin: String, old: MediaId, track: Track, source: MusicSource): Boolean {
        if (queueOrigin != origin || activeBackend == PlaybackBackend.BLEND || old == track.id) return false
        if (track.isUnplayableAppleImport || track.id.provider != old.provider) return false
        scrobbleTracker.onQueueReplaced(track)
        if (old.provider == MediaId.PROVIDER_SPOTIFY) {
            spotifyBridge.replaceInQueue(old, track)
            return true
        }
        val generation = playbackGeneration
        val start = startingQueue
        scope.launch {
            // The list itself may still be on its way to the player.
            start?.join()
            runSuspendCatching { buildMediaItem(track, source) }
                .onSuccess { item ->
                    // Another start meanwhile: this list is gone.
                    if (generation == playbackGeneration) media3Controller.replaceInQueue(old) { item.asNewQueueEntry() }
                }
                .onFailure { error -> Log.w(TAG, "replaceInQueue failed for ${track.id}", error) }
        }
        return true
    }

    /** Clears all user-added queue entries other than the currently playing item. */
    fun clearUserQueue() {
        if (activeBackend == PlaybackBackend.SPOTIFY_REMOTE || activeBackend == PlaybackBackend.BLEND) return
        media3Controller.clearUserQueue()
    }

    fun clearQueue() {
        cancelLoadingStart()
        when (activeBackend) {
            PlaybackBackend.SPOTIFY_REMOTE -> spotifyBridge.clearQueue()
            PlaybackBackend.BLEND -> blendCoordinator?.clearQueue()
            else -> media3Controller.clearQueue()
        }
    }

    /**
     * Plays queue entry [index]. With [entryId] and [songId], that entry wherever it is by now: the queue may have
     * moved on since it was picked (a song removed above it), and never another song that took its place.
     */
    fun skipToQueueItem(index: Int, entryId: String? = null, songId: String? = null) {
        val backend = activeBackend
        if (backend != PlaybackBackend.SPOTIFY_REMOTE && backend != PlaybackBackend.BLEND) {
            if (entryId == null) onQueueSkip()
            // The local player looks in its own list, newer than the published state.
            media3Controller.skipToQueueItem(index, entryId, songId) { if (entryId != null) onQueueSkip() }
            return
        }
        val at = if (entryId == null) index else _playbackState.value.placeOf(index, entryId, songId)
        if (at < 0) return
        onQueueSkip()
        if (backend == PlaybackBackend.BLEND) {
            blendCoordinator?.skipToQueueItem(at)
        } else {
            spotifyBridge.skipToQueueItem(at, _playbackState.value.playMode)
        }
    }

    private fun onQueueSkip() {
        cancelLoadingStart()
        scrobbleTracker.resetRecordedTrack()
    }

    /** Submits a Subsonic play recorded on a companion device (e.g. Wear OS). */
    fun reportPlayedElsewhere(profileId: String, songId: String, startedAtMs: Long) =
        scrobbleTracker.reportPlayedElsewhere(profileId, songId, startedAtMs)

    /** Debug library-state probe over App Remote without disturbing playback or queue state. */
    internal suspend fun probeSpotifyLibraryStates(
        uris: List<String>,
        connectTimeoutMs: Long,
    ): SpotifyLibraryStateProbe = spotifyBridge.probeSpotifyLibraryStates(uris, connectTimeoutMs)

    internal fun attachLocalControllerForTest(
        controller: MediaController,
        activateLocalBackend: Boolean = false,
        usesMusicKit: Boolean = false,
    ) {
        media3Controller.attachControllerForTest(controller, usesMusicKit = usesMusicKit)
        if (activateLocalBackend) activeBackend = PlaybackBackend.LOCAL
    }

    internal val localControllerForTest: MediaController?
        get() = media3Controller.controller

    internal fun publishRemoteStateForTest(snapshot: SpotifyRemoteSnapshot) =
        spotifyBridge.publishRemoteState(snapshot)

    internal fun onSpotifyPlayerContextForTest(context: SpotifyPlaybackContext?) =
        spotifyBridge.onSpotifyPlayerContext(context)

    internal fun setPendingSpotifyHandoffForTest(pending: Boolean) {
        spotifyBridge.pendingSpotifyHandoff = pending
    }

    internal fun closeForTest() {
        scope.cancel()
    }

    private suspend fun readQueue(load: suspend () -> List<Track>): List<Track> =
        runSuspendCatching { load() }
            .onFailure { error -> Log.w(TAG, "queue read failed; nothing started or queued", error) }
            .getOrDefault(emptyList())

    private fun forgetOrigin() {
        queueOrigin = null
        settledOrigin = null
    }

    private fun cancelLoadingStart() {
        loadingStart?.cancel()
        loadingStart = null
    }

    private fun startPlayable(
        tracks: List<Track>,
        startIndex: Int,
        source: MusicSource,
        activityContext: ActivityContext,
        shuffled: Boolean,
        explicitStart: Boolean,
        startPositionMs: Long = 0L,
        startPaused: Boolean = false,
        origin: String? = null,
    ) {
        queueOrigin = origin
        val queue = playableStartQueue(
            tracks = tracks,
            startIndex = startIndex,
            explicitStart = explicitStart && !shuffled,
            sourceId = source.id,
        )
        val position = startPositionMs.takeIf { queue.tracks[queue.startIndex].id == tracks[startIndex].id } ?: 0L
        startQueue(queue.tracks, queue.startIndex, source, activityContext, shuffled, position, startPaused)
    }

    private fun startQueue(
        tracks: List<Track>,
        startIndex: Int,
        source: MusicSource,
        activityContext: ActivityContext,
        shuffled: Boolean,
        startPositionMs: Long = 0L,
        startPaused: Boolean = false,
    ) {
        val generation = ++playbackGeneration
        val origin = queueOrigin
        val profileId = repository.currentProfileId()
        fun isStale() = generation != playbackGeneration || profileId != repository.currentProfileId()
        AppleMusicValidationService.stop(context)
        if (activeBackend == PlaybackBackend.BLEND) {
            blendCoordinator?.stop(resetIdle = false)
            activeBackend = PlaybackBackend.NONE
        }
        // The queue before is let go: nothing to come back to.
        fun over() {
            if (generation == playbackGeneration) settledOrigin = origin
        }
        scrobbleTracker.onQueueStart(tracks)
        _currentActivityContext.value = activityContext
        spotifyBridge.onYoinStart(activityContext, tracks[startIndex])
        startingQueue = scope.launch {
            try {
                dlnaCoordinator.awaitPendingDisconnect()
                dlnaCoordinator.withOutputLock {
                    if (isStale()) return@withOutputLock
                    dlnaCoordinator.disconnectIfUnsupportedProvider(source.id)
                    if (source.id != MediaId.PROVIDER_SPOTIFY) media3Controller.selectMedia3Source(source)
                    val handle = source.playback().handleFor(tracks[startIndex])
                    PlayTrace.log(
                        "play ${source.id} ${tracks[startIndex].id.rawId} at=$startIndex/${tracks.size} " +
                            "paused=$startPaused shuffled=$shuffled ${handle.traceLabel()}",
                    )
                    val isMusicKit = handle is PlaybackHandle.ExternalController &&
                        handle.type == PlaybackHandle.ControllerType.APPLE_MUSIC_KIT
                    if (handle is PlaybackHandle.DirectStream || isMusicKit) {
                        if (isStale()) return@withOutputLock
                        val items = tracks.map { buildMediaItem(it, source) }
                        if (isStale()) return@withOutputLock
                        activeBackend = PlaybackBackend.LOCAL
                        spotifyBridge.disconnectRemote()
                        over()
                        if (isMusicKit) {
                            media3Controller.playMusicKitItems(
                                items, startIndex, startPositionMs, startPaused, preferredPlayMode,
                            )
                        } else {
                            media3Controller.playDirectItems(
                                items, startIndex, startPositionMs, startPaused, preferredPlayMode,
                            )
                        }
                    } else {
                        if (isStale()) return@withOutputLock
                        spotifyBridge.startQueue(
                            tracks = tracks,
                            startIndex = startIndex,
                            source = source,
                            activityContext = activityContext,
                            shuffled = shuffled,
                            preferredPlayMode = preferredPlayMode,
                            startPositionMs = startPositionMs,
                            startPaused = startPaused,
                        )
                        // Else the local player goes on until Spotify is heard.
                        if (!spotifyBridge.pendingSpotifyHandoff || !spotifyBridge.preserveLocalUiDuringSpotifyHandoff) over()
                    }
                }
            } catch (timeout: TimeoutCancellationException) {
                if (generation == playbackGeneration) queueOrigin = settledOrigin
                reportStartFailure(tracks[startIndex], timeout, timedOut = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == playbackGeneration) queueOrigin = settledOrigin
                reportStartFailure(tracks[startIndex], error, timedOut = false)
            }
        }
    }

    private fun reportStartFailure(track: Track, error: Throwable, timedOut: Boolean) {
        _playbackState.value = _playbackState.value.copy(
            connectionPhase = ConnectionPhase.Error,
            connectionErrorMessage = error.message.takeUnless { timedOut }
                ?: context.getString(R.string.player_play_failed),
        )
        Log.w(TAG, "play failed for ${track.id}", error)
        PlayTrace.log(
            "play failed ${track.id.rawId} ${error.javaClass.simpleName}: ${PlayTrace.maskHosts(error.message)}",
        )
    }

    private fun queueTracks(tracks: List<Track>, source: MusicSource, next: Boolean) {
        scope.launch {
            runSuspendCatching {
                val handle = source.playback().handleFor(tracks.first())
                if (handle is PlaybackHandle.ExternalController &&
                    handle.type != PlaybackHandle.ControllerType.APPLE_MUSIC_KIT
                ) {
                    activeBackend = PlaybackBackend.SPOTIFY_REMOTE
                    media3Controller.disconnectLocalController(resetState = false)
                    spotifyBridge.addToQueue(tracks, source)
                    return@runSuspendCatching
                }
                if (handle is PlaybackHandle.ExternalController) {
                    media3Controller.selectMedia3Source(source)
                    activeBackend = PlaybackBackend.LOCAL
                } else {
                    spotifyBridge.clearHandoffFlags()
                }
                val items = tracks.map { track -> buildMediaItem(track, source, userQueued = true) }
                media3Controller.addItemsToQueue(items, next)
            }.onFailure { error ->
                Log.w(TAG, "addToQueue failed for ${tracks.size} tracks", error)
            }
        }
    }

    private fun publishPlaybackState(state: PlaybackState) {
        _playbackState.value = state
        if (state.isPlaying) positionTracker.start() else positionTracker.stop()
        scrobbleTracker.onPlaybackStatePublished(state)
    }

    private fun resetIdleState() {
        _playbackState.value = PlaybackState(connectionPhase = ConnectionPhase.Idle)
        scrobbleTracker.endScrobbleSession()
    }

    private companion object {
        const val TAG = "PlaybackManager"
    }
}
