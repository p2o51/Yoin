package com.gpo.yoin.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.gpo.yoin.R
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.player.dlna.DlnaDevice
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.player.scrobble.PendingScrobble
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import com.gpo.yoin.perf.YoinPerf
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resumeWithException

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackManager(
    private val context: Context,
    private val repository: YoinRepository,
    private val castManager: CastManager? = null,
    private val dlnaManager: DlnaManager? = null,
    spotifyClientIdProvider: () -> String,
    /** What [SpotifyContextSync] times an unconfirmed Spotify start by (a test passes its virtual clock). */
    spotifyContextClock: () -> Long = SystemClock::elapsedRealtime,
    /** Tells the Subsonic server what plays (null in tests that don't care). */
    private val scrobbleReporter: ScrobbleReporter? = null,
) {
    private enum class ActiveBackend {
        NONE,
        LOCAL,
        SPOTIFY_REMOTE,
    }

    private var controller: MediaController? = null
    private var controllerUsesMusicKit = false
    private var requestedMedia3Source: MusicSource? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // The ▾ queue actions still reading their songs ([queueWhenLoaded]): an account switch cancels them.
    private val queueReads = SupervisorJob(scope.coroutineContext[Job])
    private var positionUpdateJob: Job? = null
    // True while any Yoin Activity is started (driven by YoinApplication's
    // host lifecycle). Gates the 250ms position ticker: nothing consumes
    // interpolated positions in the background — the media notification is
    // driven by Media3 itself, not this StateFlow.
    private var hostStarted = false
    private var connectJob: Job? = null
    private val outputHandoff = Mutex()
    private var stoppingDlna: Job? = null
    private var playbackGeneration = 0L

    // The one start still reading its queue ([playWhenLoaded]): any newer start cancels it.
    private var loadingStart: Job? = null
    private val pendingCommands = mutableListOf<(MediaController) -> Unit>()
    private var lastRecordedTrackId: MediaId? = null
    // Bumped by each repeat-one replay, so the scrobble rule sees a new play of the same entry.
    private var repeatPlays = 0
    private val _currentActivityContext = MutableStateFlow<ActivityContext>(ActivityContext.None)
    val currentActivityContext: StateFlow<ActivityContext> = _currentActivityContext.asStateFlow()

    // Keeps [_currentActivityContext] the one a Yoin play set while Spotify plays that queue,
    // else follows what Spotify reports. See [onSpotifyPlayerContext] and [publishRemoteState].
    private val spotifyContextSync = SpotifyContextSync(clock = spotifyContextClock)

    // Gives up on Spotify's fresh PlayerContext after a reconnect ([SpotifyContextSync.onReportOverdue]).
    private var spotifyReportGraceJob: Job? = null

    // Last context Spotify reported it's playing FROM (album / playlist / …). Used to
    // label externally-started playback. See [onSpotifyPlayerContext].
    private var lastSpotifyContext: SpotifyPlaybackContext? = null
    private var lastKnownDurationSecById: Map<MediaId, Int> = emptyMap()
    private var activeBackend: ActiveBackend = ActiveBackend.NONE
    private var pendingSpotifyHandoff: Boolean = false
    private var preserveLocalUiDuringSpotifyHandoff: Boolean = false

    /**
     * The play mode the user last picked (repeat all by default). Applied to
     * whichever backend a Yoin-started queue lands on, so both the default
     * and the user's choice survive a provider switch. Playback started
     * outside Yoin (e.g. in the Spotify app) is only observed, never
     * overwritten. Not persisted across process death.
     */
    private var preferredPlayMode: PlayMode = PlayMode.RepeatAll

    /** The Spotify source of the last Spotify play, for queue-sheet taps. */
    private var spotifySource: SpotifyMusicSource? = null

    /** The last Spotify play's list was one Yoin shuffled (a page's Shuffle): its order isn't the playlist's. */
    private var spotifyQueueShuffled: Boolean = false

    /**
     * Wall-clock anchor for Spotify position interpolation.
     *
     * App Remote only emits `PlayerState` on state transitions (play /
     * pause / seek / track change), not continuously during playback —
     * so between events we synthesize progress locally. The naive
     * "position += tickInterval" loop drifts with coroutine scheduling
     * jitter (delay is approximate, not exact). Wall-clock anchoring
     * solves it: each real event re-pins `anchorPosition` /
     * `anchorWallClock`, and every tick computes
     * `anchorPosition + (now - anchorWallClock)`. Any drift gets wiped
     * on the next real emission.
     */
    private var spotifyPositionAnchorMs: Long = 0L
    private var spotifyPositionAnchorWallClock: Long = 0L
    private val spotifyRemotePlayer = SpotifyAppRemotePlayer(
        applicationContext = context.applicationContext,
        clientIdProvider = spotifyClientIdProvider,
        onSnapshot = ::publishRemoteState,
        onActionRequired = ::emitSpotifyActionRequired,
        onContext = ::onSpotifyPlayerContext,
        // Playback picked in the Spotify app has no Yoin start, so no source of its own: the profile's.
        queueReader = {
            (spotifySource ?: repository.awaitActiveSource(SPOTIFY_SOURCE_WAIT_MS) as? SpotifyMusicSource)
                ?.playerQueue()
        },
        connectWeb = object : SpotifyConnectWeb {
            private suspend fun source(): SpotifyMusicSource? =
                spotifySource ?: repository.awaitActiveSource(SPOTIFY_SOURCE_WAIT_MS) as? SpotifyMusicSource

            override suspend fun state() = source()?.connectState(localDeviceNames())

            override suspend fun command(
                command: com.gpo.yoin.data.source.spotify.SpotifyConnectCommand,
                deviceId: String?,
            ) {
                checkNotNull(source()) { "No Spotify account" }.connectCommand(command, deviceId)
            }
        },
    )

    /**
     * The shell's action on the "can't reach Spotify" hint: opens the Spotify app (no song,
     * so nothing it plays changes); the start the hint held runs when Yoin is back. False
     * when it can't open.
     */
    fun openSpotify(): Boolean = spotifyRemotePlayer.openSpotify()

    /** Reads again which device Spotify plays on (after a switch from the device sheet). */
    fun refreshSpotifyDevice(afterMs: Long = 0L) = spotifyRemotePlayer.refreshDevice(afterMs)

    /**
     * The Spotify heart check, made here — once per track change, however
     * many Now Playing hosts are open — and pushed into the repository's
     * favorite state (this depends on the repository, never the reverse).
     */
    private val savedStateRefresher = SpotifySavedStateRefresher(
        scope = scope,
        clock = System::currentTimeMillis,
        appRemoteState = ::appRemoteLibraryState,
        sink = object : SpotifySavedStateSink {
            override fun currentProfileId(): String? = repository.currentProfileId()

            override fun recordAppRemoteState(profileId: String, trackId: MediaId, saved: Boolean) {
                repository.recordFavoriteState(profileId, trackId, saved)
            }

            override suspend fun checkWithWebApi(track: Track) {
                repository.refreshFavoriteStates(listOf(track))
            }
        }
    )

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    /**
     * One-shot playback events surfaced up to the shell (see `YoinNavHost`)
     * for actionable user prompts — typically a snackbar when Spotify
     * App Remote refuses to connect.
     */
    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()

    init {
        // Made For You (SpotifyMadeForYou.kt): Home and the Spotify source read App Remote's
        // content tree over the player's own connection.
        com.gpo.yoin.data.source.spotify.SpotifyContentBridge.browser =
            com.gpo.yoin.data.source.spotify.SpotifyContentBrowser { uri, limit, offset ->
                spotifyRemotePlayer.contentChildren(uri, limit, offset)
            }
        castManager?.let { cm ->
            scope.launch {
                cm.castState.collect { state ->
                    _playbackState.value = _playbackState.value.copy(
                        isCasting = state is CastState.Connected || dlnaManager?.connectedDevice?.value != null,
                        castDeviceName = dlnaManager?.connectedDevice?.value?.name
                            ?: (state as? CastState.Connected)?.deviceName,
                    )
                }
            }
        }
        dlnaManager?.let { dm ->
            scope.launch {
                dm.connectedDevice.collect { device ->
                    _playbackState.value = _playbackState.value.copy(
                        isCasting = device != null || castManager?.castState?.value is CastState.Connected,
                        castDeviceName = device?.name
                            ?: (castManager?.castState?.value as? CastState.Connected)?.deviceName,
                    )
                }
            }
        }
        // Warm the App Remote whenever the active profile is (or becomes)
        // Spotify and we have a live host. Lets NowPlaying reflect whatever
        // Spotify is playing externally — the user may have been listening
        // via car audio / smart speaker before opening the app.
        scope.launch {
            repository.activeProviderId.collect { providerId ->
                if (providerId == MediaId.PROVIDER_SPOTIFY) {
                    spotifyRemotePlayer.warmConnection()
                }
            }
        }
    }

    suspend fun connect() {
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) return
        if (controller != null) return
        connectInBackground()
        connectJob?.join()
    }

    fun connectInBackground() {
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) return
        if (controller != null || connectJob?.isActive == true) return
        _playbackState.value = _playbackState.value.copy(
            connectionPhase = ConnectionPhase.Connecting,
            connectionErrorMessage = null,
        )
        connectJob = scope.launch {
            try {
                val built = buildController()
                controller = built
                built.addListener(playerListener)
                castManager?.setLocalPlayerProvider {
                    if (controllerUsesMusicKit || dlnaManager?.connectedDevice?.value != null) null else controller
                }
                syncState()
                startPositionUpdates()
                flushPendingCommands(built)
            } catch (cancellation: CancellationException) {
                // Cancellation (profile switch / Spotify handoff) is not a
                // connection failure — don't flash an Error phase.
                throw cancellation
            } catch (error: Throwable) {
                pendingCommands.clear()
                _playbackState.value = _playbackState.value.copy(
                    connectionPhase = ConnectionPhase.Error,
                    connectionErrorMessage = error.message
                        ?: context.getString(R.string.player_init_failed),
                )
            } finally {
                // A cancelled connect ends after its replacement was launched (a switch between the
                // MusicKit and the local controller): only clear the slot if it is still this job's.
                if (connectJob === coroutineContext[Job]) connectJob = null
            }
        }
    }

    fun onHostStart(hostContext: Context) {
        hostStarted = true
        // Resume the position ticker if playback kept going while we were
        // backgrounded; the first tick re-anchors from the authoritative
        // source (controller position / Spotify wall-clock anchor).
        if (_playbackState.value.isPlaying) {
            startPositionUpdates()
        }
        spotifyRemotePlayer.onHostStart(hostContext)
        if (controller == null && dlnaManager?.connectedDevice?.value != null) connectInBackground()
        // Host just came up — if Spotify is already active, the init-time
        // collector may have fired before hostContext was set, so re-issue
        // the warm connection now. `warmConnection` is idempotent.
        if (repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY) {
            spotifyRemotePlayer.warmConnection()
        }
    }

    /** Another of Yoin's Activities is the host now (see [onHostStart]); nothing else changes. */
    fun onHostChanged(hostContext: Context) {
        spotifyRemotePlayer.onHostChanged(hostContext)
    }

    fun onHostStop() {
        // Kill the ticker BEFORE forwarding: the Spotify teardown below
        // republishes a preserved snapshot (often isPlaying=true) that would
        // otherwise restart the loop and keep 4Hz wakeups alive forever.
        hostStarted = false
        stopPositionUpdates()
        spotifyRemotePlayer.onHostStop()
    }

    /** A refused speaker Stop leaves the old profile and its controls intact. */
    suspend fun disconnectForProfileChange() {
        playbackGeneration++
        outputHandoff.withLock {
            if (dlnaManager?.connectedDevice?.value != null) {
                dlnaManager.disconnect().getOrElse { error ->
                    throw IllegalStateException(context.getString(R.string.player_dlna_stop_failed), error)
                }
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
            }
        }
        disconnect()
    }

    /** The application scope outlives the service long enough to confirm a remote Stop. */
    fun onRemotePlaybackServiceDestroyed() {
        val manager = dlnaManager ?: return
        if (manager.connectedDevice.value == null) return
        val generation = playbackGeneration
        stopPositionUpdates()
        disconnectLocalController(resetState = false)
        scope.launch {
            outputHandoff.withLock {
                val result = manager.disconnect()
                if (result.isSuccess && generation == playbackGeneration) {
                    _playbackState.value = PlaybackState(connectionPhase = ConnectionPhase.Idle)
                    endScrobbleSession()
                } else if (result.isFailure && hostStarted && generation == playbackGeneration) {
                    // Keep a failed-stop renderer controllable when the user is still here.
                    connectInBackground()
                }
            }
        }
    }

    fun disconnect() {
        playbackGeneration++
        // A queue read for the outgoing account never starts, or queues, on the next one.
        cancelLoadingStart()
        queueReads.cancelChildren()
        com.gpo.yoin.player.applemusic.AppleMusicValidationService.stop(context)
        spotifyRemotePlayer.disconnect(resetState = false)
        stoppingDlna = scope.launch {
            outputHandoff.withLock {
                dlnaManager?.disconnect()?.onFailure { error ->
                    Log.w(TAG, "Could not confirm the DLNA renderer stopped", error)
                }
            }
        }
        savedStateRefresher.reset()
        activeBackend = ActiveBackend.NONE
        requestedMedia3Source = null
        pendingSpotifyHandoff = false
        preserveLocalUiDuringSpotifyHandoff = false
        pendingCommands.clear()
        connectJob?.cancel()
        connectJob = null
        positionUpdateJob?.cancel()
        positionUpdateJob = null
        controller?.stop()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        context.stopService(android.content.Intent(context, com.gpo.yoin.player.applemusic.AppleMusicPlaybackService::class.java))
        _playbackState.value = PlaybackState(connectionPhase = ConnectionPhase.Idle)
        endScrobbleSession()
    }

    /**
     * The state was reset without [publishPlaybackState] (the listener is already gone, so the
     * player's own stop never arrives): tell the scrobble rule the song stopped, or its timer
     * counts a play that was cut short as heard to the threshold.
     */
    private fun endScrobbleSession() {
        scrobbleReporter?.onState(null)
    }

    // ── Playback controls ─────────────────────────────────────────────

    /**
     * Starts [tracks] at [startIndex]. [shuffled] says the caller already
     * shuffled the list for a Shuffle button: Media3 / MusicKit play it as
     * given, while Spotify starts its context at the first track with
     * Spotify's own shuffle on (a context can't take Yoin's order). Apple
     * Music imports MusicKit can't play are dropped first; Apple lists above
     * its catalog request limit use the Library Songs start window ([playableStartQueue]).
     * [explicitStart] says the user picked tracks[startIndex] (a row tap); a
     * Play or Shuffle button picks no song, and neither does a shuffled list's
     * first place, so an import there gives way to the next song that plays.
     */
    fun play(
        tracks: List<Track>,
        startIndex: Int = 0,
        source: MusicSource,
        activityContext: ActivityContext = ActivityContext.None,
        shuffled: Boolean = false,
        explicitStart: Boolean = true,
        /** Where the started track begins (a Continue On hand-off picks up mid-song); local players only. */
        startPositionMs: Long = 0L,
        /** Load it without playing (a hand-off of a song paused on the other device); local players only. */
        startPaused: Boolean = false,
    ) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        // The user chose this: a queue still being read must not take over when it lands.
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
        )
    }

    /**
     * Starts the queue [load] reads, from its first track, on [source] with
     * [activityContext] — a start whose tracks must be read first (an
     * artist's Play or Shuffle reads every release). The read runs here, not
     * in the page that asked, so a page recreated by a rotation, or a Wide
     * column handed to a window page, doesn't drop the tap. A newer start —
     * [play], another of these, a pick in the queue ([skipToQueueItem]),
     * [clearQueue], an account switch ([disconnect]) — cancels it
     * ([loadingStart]); an empty or failed read starts nothing.
     */
    fun playWhenLoaded(
        source: MusicSource,
        activityContext: ActivityContext = ActivityContext.None,
        explicitStart: Boolean = true,
        load: suspend () -> List<Track>
    ) {
        cancelLoadingStart()
        loadingStart = scope.launch {
            val tracks = readQueue(load)
            // Superseded while the read was landing: the newer start stands.
            ensureActive()
            loadingStart = null
            if (tracks.isNotEmpty()) {
                startPlayable(tracks, 0, source, activityContext, shuffled = false, explicitStart = explicitStart)
            }
        }
    }

    /**
     * Queues the tracks [load] reads ([addToQueue]; [next] for Play next): a
     * detail page's ▾ Play next / Add to queue, whose songs may have to be
     * read first (an artist's every release). As in [playWhenLoaded], the
     * read runs here, so a rotation or a Wide column closing mid-read still
     * queues; an account switch ([disconnect]) drops it. [onQueued] gets how
     * many songs went in (Apple Music imports MusicKit can't play are left
     * out, as [addToQueue] leaves them; [queueableSongs]): a read of nothing
     * but those queues nothing and still reports 0, while an empty or failed
     * read queues nothing and calls nothing.
     */
    fun queueWhenLoaded(
        source: MusicSource,
        next: Boolean,
        load: suspend () -> List<Track>,
        onQueued: (count: Int) -> Unit
    ) {
        scope.launch(queueReads) {
            val songs = queueableSongs(readQueue(load)) ?: return@launch
            if (songs.isNotEmpty()) addToQueue(songs, source, next)
            onQueued(songs.size)
        }
    }

    private suspend fun readQueue(load: suspend () -> List<Track>): List<Track> = try {
        load()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        Log.w(TAG, "queue read failed; nothing started or queued", error)
        emptyList()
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
    ) {
        val queue = playableStartQueue(
            tracks,
            startIndex,
            explicitStart = explicitStart && !shuffled,
            sourceId = source.id
        )
        // The position belongs to the asked-for track: none when another one starts in its place.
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
        val profileId = repository.currentProfileId()
        com.gpo.yoin.player.applemusic.AppleMusicValidationService.stop(context)
        lastRecordedTrackId = null
        _currentActivityContext.value = activityContext
        spotifyContextSync.onYoinStart(activityContext, tracks[startIndex])
        lastKnownDurationSecById = tracks
            .mapNotNull { track -> track.durationSec?.let { track.id to it } }
            .toMap()
        scope.launch {
            // Guarded: handleFor / buildMediaItem are provider calls that can
            // throw, and the scope has no CoroutineExceptionHandler.
            runCatching {
                stoppingDlna?.let { stop ->
                    stop.join()
                    if (stoppingDlna === stop) stoppingDlna = null
                    if (dlnaManager?.connectedDevice?.value != null) {
                        outputHandoff.withLock { dlnaManager.disconnect().getOrThrow() }
                        withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
                    }
                }
                outputHandoff.withLock {
                    if (generation != playbackGeneration || profileId != repository.currentProfileId()) return@runCatching
                    // Protected/externally controlled providers cannot supply a DLNA URL.
                    // Stop the renderer first; a failed Stop must not start another output.
                    if (source.id != MediaId.PROVIDER_SUBSONIC && dlnaManager?.connectedDevice?.value != null) {
                        dlnaManager.disconnect().getOrThrow()
                        withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
                    }
                    if (source.id != MediaId.PROVIDER_SPOTIFY) selectMedia3Source(source)
                    val handle = source.playback().handleFor(tracks[startIndex])
                    PlayTrace.log(
                        "play ${source.id} ${tracks[startIndex].id.rawId} at=$startIndex/${tracks.size} " +
                            "paused=$startPaused shuffled=$shuffled ${handle.traceLabel()}",
                    )
                    when (handle) {
                        is PlaybackHandle.DirectStream -> {
                            pendingSpotifyHandoff = false
                            preserveLocalUiDuringSpotifyHandoff = false
                            activeBackend = ActiveBackend.LOCAL
                            spotifyRemotePlayer.disconnect(resetState = false)
                            val items = tracks.map { buildMediaItem(it, source) }
                            if (generation != playbackGeneration || profileId != repository.currentProfileId()) return@runCatching
                            val playMode = preferredPlayMode
                            executeOrQueue { player ->
                                player.setMediaItems(items, startIndex, startPositionMs.coerceAtLeast(0L))
                                // A player that was playing something else keeps playWhenReady through
                                // setMediaItems: without this the paused hand-off would start by itself.
                                if (startPaused) player.pause()
                                player.prepare()
                                if (!startPaused) player.play()
                                player.applyPlayMode(playMode)
                            }
                        }

                        is PlaybackHandle.ExternalController -> {
                            if (generation != playbackGeneration || profileId != repository.currentProfileId()) return@runCatching
                            if (handle.type == PlaybackHandle.ControllerType.APPLE_MUSIC_KIT) {
                                pendingSpotifyHandoff = false
                                preserveLocalUiDuringSpotifyHandoff = false
                                activeBackend = ActiveBackend.LOCAL
                                spotifyRemotePlayer.disconnect(resetState = false)
                                val items = tracks.map { buildMediaItem(it, source) }
                                if (generation != playbackGeneration || profileId != repository.currentProfileId()) return@runCatching
                                val playMode = preferredPlayMode
                                executeOrQueue { player ->
                                    player.setMediaItems(items, startIndex, startPositionMs.coerceAtLeast(0L))
                                    player.playWhenReady = !startPaused
                                    player.prepare()
                                    player.applyPlayMode(playMode)
                                }
                                return@runCatching
                            }
                            pendingSpotifyHandoff = true
                            preserveLocalUiDuringSpotifyHandoff =
                                activeBackend == ActiveBackend.LOCAL &&
                                    controller != null &&
                                    _playbackState.value.currentTrack != null
                            if (!preserveLocalUiDuringSpotifyHandoff) {
                                activeBackend = ActiveBackend.SPOTIFY_REMOTE
                            }
                            // Contexts and lists use the Web API on this phone. Bare single
                            // tracks use App Remote directly; both require the requested song
                            // to arrive through PlayerState before the start is confirmed.
                            spotifySource = source as? SpotifyMusicSource
                            spotifyQueueShuffled = shuffled
                            spotifyRemotePlayer.playQueue(
                                tracks = tracks,
                                startIndex = startIndex,
                                startContextPlayback = buildSpotifyStartFn(
                                    source = source,
                                    activityContext = activityContext,
                                    tracks = tracks,
                                    startIndex = startIndex,
                                    shuffled = shuffled,
                                ),
                                remoteContextStart = buildSpotifyRemoteContextFn(
                                    source = source,
                                    activityContext = activityContext,
                                    tracks = tracks,
                                    startIndex = startIndex,
                                    shuffled = shuffled,
                                ),
                                // A shuffled album / playlist / Liked start keeps its
                                // context, so Spotify does the shuffling; a plain
                                // list is played in the order Yoin already shuffled.
                                playMode = if (shuffled && activityContext.isSpotifyContext()) {
                                    preferredPlayMode.withShuffle(true)
                                } else {
                                    preferredPlayMode
                                },
                            )
                        }
                    }
                }
            }.onFailure { error ->
                // A speaker that never confirmed the handoff (withTimeout) is a failed start to
                // show, not a cancelled one: rethrown, the tap would end with nothing on screen.
                val timedOut = error is TimeoutCancellationException
                if (error is CancellationException && !timedOut) throw error
                _playbackState.value = _playbackState.value.copy(
                    connectionPhase = ConnectionPhase.Error,
                    connectionErrorMessage = error.message.takeUnless { timedOut }
                        ?: context.getString(R.string.player_play_failed),
                )
                Log.w(TAG, "play failed for ${tracks[startIndex].id}", error)
                PlayTrace.log("play failed ${tracks[startIndex].id.rawId} ${error.javaClass.simpleName}: ${PlayTrace.maskHosts(error.message)}")
            }
        }
    }

    fun playSingle(
        track: Track,
        source: MusicSource,
        activityContext: ActivityContext = ActivityContext.None,
    ) {
        play(listOf(track), 0, source, activityContext)
    }

    /** Hands a direct Subsonic stream to a renderer after the phone has paused. */
    suspend fun transferToDlna(device: DlnaDevice): Result<Unit> = outputHandoff.withLock {
        runCatching {
            val manager = requireNotNull(dlnaManager)
            val generation = playbackGeneration
            val profileId = repository.currentProfileId()
            check(repository.currentProviderId() == MediaId.PROVIDER_SUBSONIC) {
                context.getString(R.string.player_dlna_subsonic_only)
            }
            check(castManager?.castState?.value !is CastState.Connected) {
                context.getString(R.string.player_dlna_disconnect_cast)
            }
            val player = controller ?: error(context.getString(R.string.player_dlna_play_first))
            check(activeBackend == ActiveBackend.LOCAL && player.mediaItemCount > 0) {
                context.getString(R.string.player_dlna_play_first)
            }
            val source = requestedMedia3Source
                ?: (context.applicationContext as com.gpo.yoin.YoinApplication).container.profileManager.activeSource.value
                ?: error(context.getString(R.string.player_dlna_play_first))
            check(source.id == MediaId.PROVIDER_SUBSONIC)
            val items = (0 until player.mediaItemCount).map { index ->
                val original = player.getMediaItemAt(index)
                val track = original.toTrack()
                check(track.id.provider == MediaId.PROVIDER_SUBSONIC)
                // MediaController may omit localConfiguration. Resolve fresh signed
                // URLs from the source, while keeping queue entry ids and metadata.
                buildMediaItem(track, source).buildUpon().setMediaMetadata(original.mediaMetadata).build()
            }
            val index = player.currentMediaItemIndex.coerceIn(items.indices)
            val position = player.currentPosition.coerceAtLeast(0L)
            val playWhenReady = player.playWhenReady
            val mode = PlayMode.of(player.repeatMode, player.shuffleModeEnabled)
            if (generation != playbackGeneration || profileId != repository.currentProfileId()) return@runCatching
            player.pause()
            withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) {
                while (player.playWhenReady || player.isPlaying) delay(25L)
            }
            val result = manager.connect(device, items, index, position, playWhenReady)
            if (manager.connectedDevice.value != null) {
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { it } }
            } else if (result.isFailure && playWhenReady && generation == playbackGeneration && profileId == repository.currentProfileId()) {
                // The backend only clears selection after a confirmed remote Stop.
                player.play()
            }
            if (generation != playbackGeneration || profileId != repository.currentProfileId()) {
                manager.disconnect().getOrThrow()
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
                return@runCatching
            }
            result.getOrThrow()
            manager.player.applyPlayMode(mode)
            syncState()
        }.onFailure { if (it is CancellationException) throw it }
    }

    /** Stops the speaker before restoring the same queue and position on this device. */
    suspend fun transferFromDlna(): Result<Unit> = outputHandoff.withLock {
        runCatching {
            val manager = dlnaManager ?: return@runCatching
            val generation = playbackGeneration
            val profileId = repository.currentProfileId()
            if (manager.connectedDevice.value == null) return@runCatching
            val remote = manager.player
            val items = (0 until remote.mediaItemCount).map(remote::getMediaItemAt)
            val index = remote.currentMediaItemIndex
            val position = remote.currentPosition.coerceAtLeast(0L)
            val playWhenReady = remote.playWhenReady
            val mode = PlayMode.of(remote.repeatMode, remote.shuffleModeEnabled)
            val restoreLocal = activeBackend == ActiveBackend.LOCAL && repository.currentProviderId() == MediaId.PROVIDER_SUBSONIC
            manager.disconnect().getOrThrow()
            withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
            controller?.let { player ->
                if (restoreLocal && generation == playbackGeneration && profileId == repository.currentProfileId() && items.isNotEmpty()) {
                    player.setMediaItems(items, index.coerceIn(items.indices), position)
                    player.prepare()
                    player.applyPlayMode(mode)
                    if (playWhenReady) player.play()
                }
            }
            syncState()
        }.onFailure { if (it is CancellationException) throw it }
    }

    /**
     * Where the playing track is right now. [playbackState]'s position only ticks while a Yoin window is
     * started; a Continue On pause asked for from another device can come with Yoin in the background.
     */
    fun livePositionMs(): Long = when (activeBackend) {
        ActiveBackend.LOCAL -> controller?.currentPosition?.coerceAtLeast(0L) ?: _playbackState.value.position
        else -> _playbackState.value.position
    }

    fun pause() {
        PlayTrace.log("pause $activeBackend")
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.pause()
            else -> executeOrQueue { it.pause() }
        }
    }

    fun resume() {
        com.gpo.yoin.player.applemusic.AppleMusicValidationService.stop(context)
        PlayTrace.log("resume $activeBackend")
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.resume()
            else -> executeOrQueue { it.play() }
        }
    }

    fun skipNext() {
        PlayTrace.log("next $activeBackend")
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.skipNext()
            else -> executeOrQueue { player ->
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                }
            }
        }
    }

    fun skipPrevious() {
        PlayTrace.log("previous $activeBackend")
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.skipPrevious()
            // Spotify's rule (owner W2, 2026-10-05): past the first 3 s
            // (maxSeekToPreviousPosition) previous restarts the song; only near
            // its start does it go back a song. The pulse reads a restart via
            // TransportTap.restartedInPlace.
            else -> executeOrQueue { player -> player.seekToPrevious() }
        }
    }

    fun seekTo(positionMs: Long) {
        PlayTrace.log("seek $positionMs $activeBackend")
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.seekTo(positionMs)
            else -> executeOrQueue { it.seekTo(positionMs) }
        }
    }

    fun setRepeatMode(mode: Int) {
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.setRepeatMode(mode)
            else -> executeOrQueue { it.repeatMode = mode }
        }
    }

    /**
     * Switches the play mode; the mode is also remembered for the next queue
     * Yoin starts, on any backend. A queue start writes repeat and shuffle
     * together (see [PlayMode]); a switch on the local player writes only the
     * axis that changed — one per tap in the 2 × 2 cycle — and so does a
     * switch on Spotify App Remote. MusicKit answers a
     * redundant repeat write by briefly restoring its previous shuffle, and the
     * first tap after a pause could end on that restored value (tablet QA,
     * 2026-10-17).
     */
    fun setPlayMode(mode: PlayMode) {
        preferredPlayMode = mode
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> {
                // One App Remote call per tap, like the local player: the cycle changes one axis at a time,
                // and a second, redundant call could race the one that matters or fail it.
                val current = _playbackState.value.playMode
                if (mode.repeatMode != current.repeatMode) spotifyRemotePlayer.setRepeatMode(mode.repeatMode)
                if (mode.shuffle != current.shuffle) spotifyRemotePlayer.setShuffle(mode.shuffle)
            }
            else -> executeOrQueue { it.switchPlayMode(mode) }
        }
    }

    // ── Queue management ──────────────────────────────────────────────

    fun addToQueue(track: Track, source: MusicSource) = addToQueue(listOf(track), source, next = false)

    /**
     * Queues [tracks] in order (a detail page's ▾ Play next / Add to queue,
     * owner F1 2026-10-05), Spotify's way: Play next right after the current
     * song; Add to queue after what the user already queued there, ahead of
     * the rest of the album or playlist. Spotify has one queue, its own,
     * which plays before the context resumes: both land there. Apple Music
     * imports MusicKit can't play are left out, as in [play]: one used to
     * fail the whole batch.
     */
    fun addToQueue(tracks: List<Track>, source: MusicSource, next: Boolean) {
        val playable = tracks.filterNot { it.isUnplayableAppleImport }
        if (playable.isEmpty()) return
        queueTracks(playable, source, next)
    }

    private fun queueTracks(tracks: List<Track>, source: MusicSource, next: Boolean) {
        scope.launch {
            runCatching {
                val handle = source.playback().handleFor(tracks.first())
                if (handle is PlaybackHandle.ExternalController &&
                    handle.type != PlaybackHandle.ControllerType.APPLE_MUSIC_KIT
                ) {
                    activeBackend = ActiveBackend.SPOTIFY_REMOTE
                    disconnectLocalController(resetState = false)
                    // Where Spotify's queue is read from after the add ([SpotifyAppRemotePlayer.addToQueue]).
                    spotifySource = source as? SpotifyMusicSource
                    tracks.forEach(spotifyRemotePlayer::addToQueue)
                    return@runCatching
                }
                if (handle is PlaybackHandle.ExternalController) {
                    selectMedia3Source(source)
                    activeBackend = ActiveBackend.LOCAL
                } else {
                    pendingSpotifyHandoff = false
                    preserveLocalUiDuringSpotifyHandoff = false
                }
                val items = tracks.map { track -> buildMediaItem(track, source, userQueued = true) }
                executeOrQueue { player ->
                    if (player.mediaItemCount == 0) {
                        player.addMediaItems(items)
                        return@executeOrQueue
                    }
                    var at = player.currentMediaItemIndex + 1
                    if (!next) {
                        while (at < player.mediaItemCount && player.getMediaItemAt(at).isUserQueued()) at++
                    }
                    player.addMediaItems(at, items)
                }
            }.onFailure { error ->
                Log.w(TAG, "addToQueue failed for ${tracks.size} tracks", error)
            }
        }
    }

    /** Moves queue entry [from] to [to] (list indices; the sheet keeps moves inside one section). */
    fun moveQueueItem(from: Int, to: Int) {
        if (from == to || activeBackend == ActiveBackend.SPOTIFY_REMOTE) return
        executeOrQueue { player ->
            if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount) {
                player.moveMediaItem(from, to)
            }
        }
    }

    /** Takes queue entry [index] out (never the current one). */
    fun removeQueueItem(index: Int) {
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) return
        executeOrQueue { player ->
            if (index in 0 until player.mediaItemCount && index != player.currentMediaItemIndex) {
                player.removeMediaItem(index)
            }
        }
    }

    /** Drops every entry the user added (the sheet's "Clear" on Next in queue). */
    fun clearUserQueue() {
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) return
        executeOrQueue { player ->
            for (i in player.mediaItemCount - 1 downTo 0) {
                if (i != player.currentMediaItemIndex && player.getMediaItemAt(i).isUserQueued()) {
                    player.removeMediaItem(i)
                }
            }
        }
    }

    private fun MediaItem.isUserQueued(): Boolean = mediaMetadata.extras?.getBoolean(EXTRA_USER_QUEUED, false) == true

    fun clearQueue() {
        // The user emptied the queue: one still being read must not refill it.
        cancelLoadingStart()
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> spotifyRemotePlayer.clearQueue()
            else -> executeOrQueue { it.clearMediaItems() }
        }
    }

    fun skipToQueueItem(index: Int) {
        // A song picked in the queue is a newer start: a queue still being read must not replace it.
        cancelLoadingStart()
        lastRecordedTrackId = null
        when (activeBackend) {
            ActiveBackend.SPOTIFY_REMOTE -> {
                // A tap in the queue sheet restarts the same list at that
                // track through the Web API (see play()), not App Remote's
                // play + queue loop, which would pile the list into the
                // user's Spotify queue again.
                val source = spotifySource
                val restart = spotifyRemotePlayer.restartAt(index)
                if (restart == null || source == null) {
                    spotifyRemotePlayer.skipToQueueItem(index)
                } else {
                    spotifyRemotePlayer.playQueue(
                        tracks = restart.tracks,
                        startIndex = restart.startIndex,
                        startContextPlayback = buildSpotifyStartFn(
                            source = source,
                            activityContext = _currentActivityContext.value,
                            tracks = restart.tracks,
                            startIndex = restart.startIndex,
                            // A list Yoin shuffled, or a queued song, has no playlist
                            // position to start at: its song's uri, or another song plays.
                            shuffled = spotifyQueueShuffled || restart.byUri,
                        ),
                        remoteContextStart = buildSpotifyRemoteContextFn(
                            source = source,
                            activityContext = _currentActivityContext.value,
                            tracks = restart.tracks,
                            startIndex = restart.startIndex,
                            shuffled = spotifyQueueShuffled || restart.byUri,
                        ),
                        // Keep whatever Spotify is in now (a Shuffle start
                        // turned its shuffle on).
                        playMode = _playbackState.value.playMode,
                        queued = restart.queued,
                    )
                }
            }
            else -> executeOrQueue { player ->
                if (index in 0 until player.mediaItemCount) {
                    player.seekToDefaultPosition(index)
                }
            }
        }
    }

    // ── Internal ──────────────────────────────────────────────────────

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            PlayTrace.log("player error ${error.errorCodeName}: ${PlayTrace.maskHosts(error.message)} cause=${error.cause?.javaClass?.simpleName}")
            syncState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncState()
            if (isPlaying) startPositionUpdates() else stopPositionUpdates()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncState()
        }

        // A pause / play while buffering changes no isPlaying — but the
        // control reads playWhenReady.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            syncState()
        }

        // playWhenReadyOf reads the suppression too; while buffering, a focus
        // loss / regain changes no isPlaying either.
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            syncState()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) repeatPlays++
            syncState()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            syncState()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncState()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncState()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            localQueue = null
            syncState()
        }
    }

    /**
     * The local player's queue as [syncState] publishes it, read again only when
     * its timeline changes ([Player.Listener.onTimelineChanged]): a pause or a
     * buffering change used to turn every item of a 500-song queue back into a
     * [Track] on the main thread (Gemini review 2026-10-20).
     */
    private class LocalQueue(
        val player: Player,
        val tracks: List<Track>,
        val entryIds: List<String>,
        val userQueued: Set<Int>,
    )

    private var localQueue: LocalQueue? = null

    private fun localQueueOf(player: Player): LocalQueue {
        localQueue?.takeIf { it.player === player && it.tracks.size == player.mediaItemCount }?.let { return it }
        val items = List(player.mediaItemCount, player::getMediaItemAt)
        return LocalQueue(
            player = player,
            tracks = items.map { it.toTrack() },
            entryIds = items.mapIndexed { i, item -> item.mediaMetadata.extras?.getString(EXTRA_QUEUE_ENTRY) ?: "i$i" },
            userQueued = items.indices.filterTo(mutableSetOf()) { i -> items[i].isUserQueued() },
        ).also { localQueue = it }
    }

    private fun syncState() {
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) return
        val player = controller ?: return
        val local = localQueueOf(player)
        val queue = local.tracks
        val currentIndex = player.currentMediaItemIndex
        val entryIds = local.entryIds
        val userQueued = local.userQueued
        val currentItem = player.currentMediaItem?.toTrack()
        val resolved = when {
            currentItem != null -> currentItem
            currentIndex in queue.indices -> queue[currentIndex]
            player.mediaItemCount == 0 -> null
            else -> _playbackState.value.currentTrack
        }
        publishPlaybackState(
            PlaybackState(
                currentTrack = resolved,
                pendingTrack = null,
                isPlaying = player.isPlaying,
                position = player.currentPosition.coerceAtLeast(0L),
                // A stream the extractor can't size (a transcode without a
                // length) has no duration of its own: the song's is the answer.
                duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    ?: resolved?.durationSec?.times(1_000L)
                    ?: 0L,
                bufferedPosition = player.bufferedPosition.coerceAtLeast(0L),
                queue = queue,
                currentIndex = currentIndex,
                queueEntryIds = entryIds,
                userQueued = userQueued,
                upcoming = upcomingOrder(player.currentTimeline, currentIndex, player.shuffleModeEnabled),
                queueEdit = if (controllerUsesMusicKit) QueueEdit.Remove else QueueEdit.Full,
                nextTrack = player.nextMediaItemIndex
                    .takeIf { it != C.INDEX_UNSET && it != currentIndex }
                    ?.let(queue::getOrNull),
                repeatMode = player.repeatMode,
                shuffleEnabled = player.shuffleModeEnabled,
                audioSessionId = if (dlnaManager?.connectedDevice?.value != null) 0 else PlaybackService.audioSessionId.value,
                isCasting = _playbackState.value.isCasting,
                castDeviceName = _playbackState.value.castDeviceName,
                connectionPhase = when {
                    // Keep the device picker reachable after a speaker/network error.
                    player.playerError != null && dlnaManager?.connectedDevice?.value == null -> ConnectionPhase.Error
                    player.playbackState == Player.STATE_BUFFERING -> ConnectionPhase.Connecting
                    else -> ConnectionPhase.Ready
                },
                connectionErrorMessage = player.playerError?.message,
                playWhenReady = playWhenReadyOf(
                    playWhenReady = player.playWhenReady,
                    playbackState = player.playbackState,
                    playbackSuppressionReason = player.playbackSuppressionReason,
                ),
            ),
        )
    }

    private fun startPositionUpdates() {
        if (!hostStarted) return
        if (positionUpdateJob?.isActive == true) return
        positionUpdateJob = scope.launch {
            while (isActive) {
                when (activeBackend) {
                    ActiveBackend.LOCAL -> {
                        val player = controller
                        if (player != null && player.isPlaying) {
                            _playbackState.value = _playbackState.value.copy(
                                position = player.currentPosition.coerceAtLeast(0L),
                                bufferedPosition = player.bufferedPosition.coerceAtLeast(0L),
                            )
                        }
                    }

                    ActiveBackend.SPOTIFY_REMOTE -> {
                        val state = _playbackState.value
                        if (state.isPlaying) {
                            // Wall-clock interpolation, not naive accumulation —
                            // delay() jitter doesn't compound because we re-pin
                            // the anchor on every incoming PlayerState.
                            val elapsed = System.currentTimeMillis() -
                                spotifyPositionAnchorWallClock
                            val projected = spotifyPositionAnchorMs + elapsed
                            val cap = state.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                            val advanced = projected.coerceIn(0L, cap)
                            _playbackState.value = state.copy(
                                position = advanced,
                                bufferedPosition = state.duration.takeIf { it > 0L } ?: advanced,
                            )
                        }
                    }

                    ActiveBackend.NONE -> Unit
                }
                delay(POSITION_UPDATE_INTERVAL_MS)
            }
        }
    }

    private fun stopPositionUpdates() {
        positionUpdateJob?.cancel()
        positionUpdateJob = null
    }

    private fun executeOrQueue(command: (MediaController) -> Unit) {
        val player = controller
        if (player != null) {
            command(player)
        } else {
            pendingCommands += command
            connectInBackground()
        }
    }

    private fun Player.applyPlayMode(mode: PlayMode) {
        repeatMode = mode.repeatMode
        shuffleModeEnabled = mode.shuffle
    }

    /** [mode] on a playing queue: only the axes that differ (see [setPlayMode]). */
    private fun Player.switchPlayMode(mode: PlayMode) {
        if (repeatMode != mode.repeatMode) repeatMode = mode.repeatMode
        if (shuffleModeEnabled != mode.shuffle) shuffleModeEnabled = mode.shuffle
    }

    private fun flushPendingCommands(player: MediaController) {
        val commands = pendingCommands.toList()
        pendingCommands.clear()
        commands.forEach { it(player) }
    }

    private fun disconnectLocalController(resetState: Boolean) {
        pendingCommands.clear()
        connectJob?.cancel()
        connectJob = null
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        localQueue = null
        if (resetState) {
            positionUpdateJob?.cancel()
            positionUpdateJob = null
            _playbackState.value = PlaybackState(connectionPhase = ConnectionPhase.Idle)
            endScrobbleSession()
        }
    }

    private fun publishRemoteState(snapshot: SpotifyRemoteSnapshot) {
        if (snapshot.connectionPhase == ConnectionPhase.Idle || snapshot.connectionPhase == ConnectionPhase.Error) {
            // Spotify may move on while the connection is down: what it last said it plays
            // from no longer vouches for the songs it reports when it's back.
            spotifyContextSync.onDisconnected()
            // The next connection's songs ask again.
            spotifyReportGraceJob?.cancel()
            spotifyReportGraceJob = null
        }
        if (activeBackend != ActiveBackend.SPOTIFY_REMOTE && !pendingSpotifyHandoff) {
            // Warm-connect adoption: if we're idle, the active profile is
            // Spotify, and Spotify just pushed a real PlayerState (the
            // subscription fired with actual track data, connection phase
            // went Ready), claim ourselves the active backend so
            // NowPlaying can render what Spotify is playing externally.
            val canAdoptWarmConnect = activeBackend == ActiveBackend.NONE &&
                snapshot.observedPlayerState &&
                snapshot.currentTrack != null &&
                snapshot.connectionPhase == ConnectionPhase.Ready &&
                repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY
            if (!canAdoptWarmConnect) return
            activeBackend = ActiveBackend.SPOTIFY_REMOTE
            // This track was started OUTSIDE the app (Spotify itself). Derive the
            // "playing from" context from Spotify's own PlayerContext (album /
            // playlist) so we show "Playing from X" instead of a bare label; fall
            // back to None for unrecognised contexts (artist radio, collection, …).
            // [onSpotifyPlayerContext] keeps it in sync as the external context changes.
            _currentActivityContext.value =
                deriveSpotifyActivityContext(lastSpotifyContext) ?: ActivityContext.None
            spotifyContextSync.followSpotify()
        }
        // Re-pin the position anchor on every real snapshot — any seek /
        // pause / resume / track change re-syncs to Spotify's authoritative
        // position and the ticker keeps interpolating from there.
        if (snapshot.observedPlayerState) {
            spotifyPositionAnchorMs = snapshot.positionMs
            spotifyPositionAnchorWallClock = System.currentTimeMillis()
        }
        val previous = _playbackState.value
        val next = PlaybackState(
            currentTrack = snapshot.currentTrack,
            pendingTrack = snapshot.pendingTrack,
            isPlaying = snapshot.isPlaying,
            position = snapshot.positionMs,
            duration = snapshot.durationMs,
            bufferedPosition = snapshot.durationMs.takeIf { it > 0L } ?: snapshot.positionMs,
            queue = snapshot.queue,
            currentIndex = snapshot.currentIndex,
            // Spotify's queue is read here, never rearranged (App Remote can't);
            // SpotifyQueueMirror keeps it in Spotify's order.
            userQueued = snapshot.userQueued,
            upcoming = snapshot.upcoming,
            queueEdit = QueueEdit.None,
            repeatMode = snapshot.repeatMode,
            shuffleEnabled = snapshot.shuffleEnabled,
            audioSessionId = PlaybackService.audioSessionId.value,
            isCasting = previous.isCasting,
            castDeviceName = previous.castDeviceName,
            connectionPhase = snapshot.connectionPhase,
            connectionErrorMessage = snapshot.connectionErrorMessage,
            connectionFailure = snapshot.connectionFailure,
            spotifyDevice = snapshot.playingOn,
        )
        when (snapshot.connectionPhase) {
            ConnectionPhase.Ready -> {
                if (pendingSpotifyHandoff) {
                    pendingSpotifyHandoff = false
                    preserveLocalUiDuringSpotifyHandoff = false
                    disconnectLocalController(resetState = false)
                    activeBackend = ActiveBackend.SPOTIFY_REMOTE
                }
                // Before the play is recorded, so it is filed under the right context. Once
                // Spotify has played a song of a Yoin start's queue, a song outside it hands
                // the context to Spotify (after a reconnect, once Spotify says where it is).
                // Before that, one only does so once the start has plainly given way
                // ([SPOTIFY_START_CONFIRM_TIMEOUT_MS] after one was first heard, or the
                // [SPOTIFY_START_OVERRIDE_SONGS]th one). A play is recorded only once the context
                // is settled ([SpotifyContextSync.settled]), so the song Spotify played before
                // the start isn't filed under the album or artist Yoin started. The full rules
                // are [SpotifyContextSync]'s.
                if (activeBackend == ActiveBackend.SPOTIFY_REMOTE && snapshot.observedPlayerState) {
                    spotifyContextSync.onPlayerState(
                        current = _currentActivityContext.value,
                        track = snapshot.currentTrack,
                        // Not the song from outside it: that one isn't Yoin's.
                        queue = snapshot.yoinQueue
                    )?.let { _currentActivityContext.value = it }
                    awaitSpotifyReportIfAsked()
                    followSpotifyQueueIfMovedOn()
                }
                publishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
                // Spotify's own state, adopted or Yoin-started alike: checks the
                // heart on a track change, rechecks now and then on later events.
                if (activeBackend == ActiveBackend.SPOTIFY_REMOTE && snapshot.observedPlayerState) {
                    savedStateRefresher.onPlayerState(snapshot.currentTrack)
                }
            }

            ConnectionPhase.Error -> {
                if (pendingSpotifyHandoff && preserveLocalUiDuringSpotifyHandoff && controller != null) {
                    pendingSpotifyHandoff = false
                    preserveLocalUiDuringSpotifyHandoff = false
                    activeBackend = ActiveBackend.LOCAL
                    maybeEmitConnectFailure(previous, next)
                    syncState()
                    return
                }
                pendingSpotifyHandoff = false
                preserveLocalUiDuringSpotifyHandoff = false
                publishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
            }

            ConnectionPhase.Connecting -> {
                if (pendingSpotifyHandoff && preserveLocalUiDuringSpotifyHandoff && controller != null) {
                    return
                }
                publishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
            }

            ConnectionPhase.Idle -> {
                publishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
            }
        }
    }

    /**
     * Emit a one-shot [PlaybackEvent.SpotifyConnectError] when the remote
     * connection transitions into an error state (or changes to a different
     * failure kind). Doesn't emit on steady-state error re-publishes so the
     * shell snackbar doesn't thrash.
     */
    private fun maybeEmitConnectFailure(previous: PlaybackState, next: PlaybackState) {
        if (next.connectionPhase != ConnectionPhase.Error) return
        val failure = next.connectionFailure ?: return
        val sameAsBefore = previous.connectionPhase == ConnectionPhase.Error &&
            previous.connectionFailure == failure
        if (sameAsBefore) return
        val message = next.connectionErrorMessage ?: failure.userMessage(context.resources)
        PlayTrace.log("spotify connect failed ${failure.javaClass.simpleName}")
        scope.launch {
            _events.emit(PlaybackEvent.SpotifyConnectError(failure = failure, message = message))
        }
    }

    private fun emitSpotifyActionRequired(failure: SpotifyConnectFailure, message: String) {
        scope.launch {
            _events.emit(PlaybackEvent.SpotifyActionRequired(failure = failure, message = message))
        }
    }

    /**
     * A Subsonic play Yoin on the watch streamed and counted itself (docs/wear.md): the phone is the one that
     * tells the server, through the same offline queue as its own plays, so a play counts once.
     */
    fun reportPlayedElsewhere(profileId: String, songId: String, startedAtMs: Long) {
        scrobbleReporter?.submitPlayedElsewhere(PendingScrobble(profileId, songId, startedAtMs))
    }

    private fun publishPlaybackState(state: PlaybackState) {
        _playbackState.value = state
        if (state.isPlaying) {
            startPositionUpdates()
        } else {
            stopPositionUpdates()
        }
        recordPlayIfDue(state)
        scrobbleReporter?.onState(scrobbleSnapshotOf(state))
    }

    /**
     * What the scrobble rule follows: only songs this device plays itself from a
     * service that takes play reports (Subsonic; Spotify and Apple Music count their own).
     */
    private fun scrobbleSnapshotOf(state: PlaybackState): ScrobbleSnapshot? {
        if (activeBackend != ActiveBackend.LOCAL) return null
        val track = state.currentTrack ?: return null
        if (track.id.provider != repository.currentProviderId()) return null
        if (Capability.PLAY_REPORTING !in repository.currentCapabilities()) return null
        val profileId = repository.currentProfileId() ?: return null
        val entry = state.queueEntryIds.getOrNull(state.currentIndex) ?: "i${state.currentIndex}"
        return ScrobbleSnapshot(
            profileId = profileId,
            songId = track.id.rawId,
            playKey = "$entry#$repeatPlays",
            isPlaying = state.isPlaying,
            positionMs = state.position,
            durationMs = state.duration.takeIf { it > 0L } ?: ((track.durationSec ?: 0) * 1_000L),
        )
    }

    /**
     * Records [state]'s song once, while it plays, under the context shown. A song Spotify
     * plays waits while that context isn't settled ([SpotifyContextSync.settled]); it is
     * recorded when it is, if it still plays: on Spotify's next PlayerState
     * ([publishRemoteState]) or report ([onSpotifyPlayerContext]), or once the wait for
     * that report runs out ([awaitSpotifyReportIfAsked]).
     */
    private fun recordPlayIfDue(state: PlaybackState) {
        val track = state.currentTrack ?: return
        if (track.id == lastRecordedTrackId || !state.isPlaying) return
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE && !spotifyContextSync.settled) return
        lastRecordedTrackId = track.id
        val fallbackDurationSec = track.durationSec ?: lastKnownDurationSecById[track.id]
        val activityContext = _currentActivityContext.value
        scope.launch {
            // Losing one history row must never take playback down with it
            // (scope has no CoroutineExceptionHandler — an uncaught Room
            // failure here would crash the app on track change).
            runCatching {
                repository.recordPlay(
                    track = track,
                    durationMs = state.duration.coerceAtLeast(0L).takeIf { it > 0L }
                        ?: ((fallbackDurationSec ?: 0) * 1_000L),
                    completedPercent = 0f,
                    activityContext = activityContext,
                )
            }.onFailure { error ->
                Log.w(TAG, "recordPlay failed for ${track.id}", error)
            }
        }
    }

    /**
     * Build a Media3 [MediaItem] for a [Track], routing through the owning
     * [MusicSource]'s [PlaybackHandle]. Subsonic returns [DirectStream] and
     * goes through Media3 directly. External-controller providers are handled
     * before this method is called.
     */
    private suspend fun buildMediaItem(track: Track, source: MusicSource, userQueued: Boolean = false): MediaItem {
        val handle = source.playback().handleFor(track)
        val streamUrl = when (handle) {
            is PlaybackHandle.DirectStream -> handle.uri
            is PlaybackHandle.ExternalController -> {
                require(handle.type == PlaybackHandle.ControllerType.APPLE_MUSIC_KIT)
                null // DRM streams never become URLs or enter ExoPlayer's cache.
            }
        }
        if (handle is PlaybackHandle.DirectStream && track.id.provider == MediaId.PROVIDER_SUBSONIC) {
            SubsonicSourceBitrates.record(track.id.rawId, track.audioFormat?.bitRateKbps)
        }
        val artworkUri = track.coverArt
            // The playback theme's URL (CoverSizes.heroPx), not the original.
            ?.let { ref -> source.resolveCoverUrl(ref, com.gpo.yoin.data.model.CoverSizes.heroPx) }
            ?.let(Uri::parse)

        val extras = Bundle().apply {
            if (handle is PlaybackHandle.ExternalController && handle.type == PlaybackHandle.ControllerType.APPLE_MUSIC_KIT) {
                putString("appleMusicCatalogId", handle.payload as String)
            }
            putString(EXTRA_MEDIA_ID, track.id.toString())
            putString(EXTRA_PROVIDER, track.id.provider)
            putString(EXTRA_ARTIST_ID, track.artistId?.toString())
            putString(EXTRA_ALBUM_ID, track.albumId?.toString())
            putString(EXTRA_COVER_ART, (track.coverArt as? CoverRef.SourceRelative)?.coverArtId)
            putString(EXTRA_COVER_URL, (track.coverArt as? CoverRef.Url)?.url)
            putString(EXTRA_CONTENT_TYPE, track.extras["subsonic.contentType"])
            track.durationSec?.let { putInt(EXTRA_DURATION, it) }
            track.trackNumber?.let { putInt(EXTRA_TRACK, it) }
            track.year?.let { putInt(EXTRA_YEAR, it) }
            putString(EXTRA_GENRE, track.genre)
            putBoolean(EXTRA_STARRED, track.isStarred)
            track.userRating?.let { putInt(EXTRA_USER_RATING, it) }
            track.discNumber?.let { putInt(EXTRA_DISC_NUMBER, it) }
            track.contentRating?.let { putString(EXTRA_CONTENT_RATING, it.name) }
            track.audioFormat?.let { putBundle(EXTRA_AUDIO_FORMAT, it.toBundle()) }
            track.replayGain?.let { putBundle(EXTRA_REPLAY_GAIN, it.toBundle()) }
            // The service's own facts (credited artists, the Subsonic file's
            // suffix and size), so the playing song keeps them.
            if (track.extras.isNotEmpty()) {
                putBundle(EXTRA_TRACK_EXTRAS, Bundle().apply { track.extras.forEach(::putString) })
            }
            // The queue sheet's handles on this entry: a stable key through
            // moves, and whether the user added it (Spotify's "Next in queue").
            putString(EXTRA_QUEUE_ENTRY, java.util.UUID.randomUUID().toString())
            if (userQueued) putBoolean(EXTRA_USER_QUEUED, true)
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(artworkUri)
            .setTrackNumber(track.trackNumber)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(streamUrl)
            .setMimeType(track.extras["subsonic.contentType"])
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrack(): Track {
        val extras = mediaMetadata.extras
        val idString = extras?.getString(EXTRA_MEDIA_ID) ?: mediaId
        val id = MediaId.parseOrNull(idString)
            ?: MediaId.subsonic(mediaId)  // legacy session fallback
        val coverRef: CoverRef? = extras?.getString(EXTRA_COVER_URL)?.let(CoverRef::Url)
            ?: extras?.getString(EXTRA_COVER_ART)?.let(CoverRef::SourceRelative)
        return Track(
            id = id,
            title = mediaMetadata.title?.toString(),
            artist = mediaMetadata.artist?.toString(),
            artistId = extras?.getString(EXTRA_ARTIST_ID)?.let(MediaId::parseOrNull),
            album = mediaMetadata.albumTitle?.toString(),
            albumId = extras?.getString(EXTRA_ALBUM_ID)?.let(MediaId::parseOrNull),
            coverArt = coverRef,
            durationSec = extras?.takeIf { it.containsKey(EXTRA_DURATION) }?.getInt(EXTRA_DURATION),
            trackNumber = extras?.takeIf { it.containsKey(EXTRA_TRACK) }?.getInt(EXTRA_TRACK),
            year = extras?.takeIf { it.containsKey(EXTRA_YEAR) }?.getInt(EXTRA_YEAR),
            genre = extras?.getString(EXTRA_GENRE),
            userRating = extras?.takeIf { it.containsKey(EXTRA_USER_RATING) }
                ?.getInt(EXTRA_USER_RATING),
            isStarred = extras?.getBoolean(EXTRA_STARRED, false) == true,
            extras = extras?.trackExtras().orEmpty(),
            audioFormat = extras?.getBundle(EXTRA_AUDIO_FORMAT)?.toAudioFormat(),
            replayGain = extras?.getBundle(EXTRA_REPLAY_GAIN)?.toReplayGain(),
            discNumber = extras?.takeIf { it.containsKey(EXTRA_DISC_NUMBER) }?.getInt(EXTRA_DISC_NUMBER),
            contentRating = ContentRating.fromStorage(extras?.getString(EXTRA_CONTENT_RATING)),
        )
    }

    private fun Bundle.trackExtras(): Map<String, String> {
        val carried = getBundle(EXTRA_TRACK_EXTRAS)
            ?.let { bundle -> bundle.keySet().mapNotNull { key -> bundle.getString(key)?.let { key to it } }.toMap() }
        if (carried != null) return carried
        // Items queued before the extras were carried.
        return getString(EXTRA_CONTENT_TYPE)?.let { mapOf("subsonic.contentType" to it) }.orEmpty()
    }

    /**
     * The Web API start for a Spotify queue (see [spotifyStartAttempts]):
     * tries each attempt best first and throws the last failure when none
     * works, so [SpotifyAppRemotePlayer.playQueue] falls back to App Remote.
     * `null` when the source isn't Spotify or there is nothing to try.
     */
    private fun buildSpotifyStartFn(
        source: MusicSource,
        activityContext: ActivityContext,
        tracks: List<Track>,
        startIndex: Int,
        shuffled: Boolean,
    ): (suspend (deviceId: String?) -> Unit)? {
        val spotifySource = source as? SpotifyMusicSource ?: return null
        val attempts = spotifyStartAttempts(
            activityContext = activityContext,
            tracks = tracks,
            startIndex = startIndex,
            shuffled = shuffled,
            playlistOffset = { id, index ->
                tracks.getOrNull(index)?.let { spotifySource.resolvePlaylistContextOffset(id, index, it.id) }
            },
        )
        if (attempts.isEmpty()) return null
        return { target ->
            val lookUp = suspend {
                runCatching { spotifySource.localDeviceId(localDeviceNames()) }
                    .onFailure { e -> if (e is CancellationException) throw e }
                    .getOrNull()
            }
            // A Spotify app App Remote has only just woken may not be in Spotify Connect
            // yet; one more look before the single-song App Remote fallback, which plays
            // the song without its album or playlist (Gemini review 2026-10-20).
            // [target]: the other device Spotify plays on, where the song starts; else this phone.
            val deviceId = target ?: lookUp() ?: run {
                delay(SPOTIFY_DEVICE_LOOKUP_RETRY_MS)
                lookUp()
            }
            check(deviceId != null) { "This device is not in Spotify Connect; use local App Remote playback" }
            var failure: Throwable? = null
            val started = attempts.any { attempt ->
                runCatching { spotifySource.start(attempt, deviceId) }
                    .onFailure { e ->
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Spotify start $attempt failed: ${e.javaClass.simpleName}: ${e.message}")
                        PlayTrace.log("spotify start $attempt failed ${e.javaClass.simpleName}: ${PlayTrace.maskHosts(e.message)}")
                        failure = e
                    }
                    .isSuccess
            }
            if (!started) throw failure ?: IllegalStateException("No Spotify start succeeded")
            PlayTrace.log("spotify start sent ${if (target != null) "to the playing device" else "here"}")
        }
    }

    /**
     * App Remote's start for the album or playlist [buildSpotifyStartFn] starts, for when the
     * Web API can't (this device not in Spotify Connect yet): the song's entry in it, read from
     * the Web API, whose reads work either way. Null where there is none to start (Liked Songs,
     * a plain list): the song alone, as before.
     */
    private fun buildSpotifyRemoteContextFn(
        source: MusicSource,
        activityContext: ActivityContext,
        tracks: List<Track>,
        startIndex: Int,
        shuffled: Boolean,
    ): (suspend () -> SpotifyRemoteContextStart?)? {
        val spotifySource = source as? SpotifyMusicSource ?: return null
        // The same attempt the Web API start makes, with the playlist offset it starts at.
        val context = spotifyStartAttempts(
            activityContext = activityContext,
            tracks = tracks,
            startIndex = startIndex,
            shuffled = shuffled,
            playlistOffset = { id, index ->
                tracks.getOrNull(index)?.let { spotifySource.resolvePlaylistContextOffset(id, index, it.id) }
            },
        ).remoteContext() ?: return null
        return { context.remoteStart(spotifySource::contextIndexOf) }
    }

    private fun ActivityContext.isSpotifyContext(): Boolean =
        this is ActivityContext.Album || this is ActivityContext.Playlist || this is ActivityContext.LikedSongs

    private suspend fun SpotifyMusicSource.start(attempt: SpotifyStartAttempt, deviceId: String?) = when (attempt) {
        is SpotifyStartAttempt.Context -> startPlayback(
            contextUri = attempt.contextUri,
            offsetUri = attempt.offsetUri,
            offsetPosition = attempt.offsetPosition,
            deviceId = deviceId,
        )
        is SpotifyStartAttempt.LikedSongs -> startPlayback(
            contextUri = SPOTIFY_LIKED_SONGS_CONTEXT_URI,
            offsetUri = attempt.offsetUri,
            deviceId = deviceId,
        )
        is SpotifyStartAttempt.Tracks -> startPlayback(
            uris = attempt.uris,
            offsetPosition = attempt.offsetPosition,
            deviceId = deviceId,
        )
    }

    /** Names Spotify may list this phone under: the user-set device name, then the model. */
    private fun localDeviceNames(): List<String> = listOfNotNull(
        runCatching {
            android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
        }.getOrNull(),
        android.os.Build.MODEL,
    )

    /** App Remote's answer whether [uri] is in Liked Songs; null when it can't give one. */
    private suspend fun appRemoteLibraryState(uri: String): Boolean? {
        val perf = YoinPerf.begin("favorite.check")
        val state = spotifyRemotePlayer.libraryState(uri)
        YoinPerf.end(
            perf,
            "src" to "appRemote",
            "ok" to state.isSuccess,
            "err" to state.exceptionOrNull()?.javaClass?.simpleName
        )
        return state.getOrNull()?.isAdded
    }

    /**
     * The debug library-state probe (`app/src/debug` LibraryStateProbeReceiver,
     * docs/perf/yoinperf-logging.md): connects App Remote when it isn't —
     * plays nothing, leaves the queue alone, and is closed again after the
     * reads where nothing else wanted it ([SpotifyAppRemotePlayer.withProbeConnection])
     * — and reads Spotify's library state for each of [uris], one after another.
     */
    internal suspend fun probeSpotifyLibraryStates(
        uris: List<String>,
        connectTimeoutMs: Long
    ): SpotifyLibraryStateProbe {
        val connectStart = SystemClock.elapsedRealtime()
        val run = spotifyRemotePlayer.withProbeConnection(connectTimeoutMs) { connection ->
            val connectMs = SystemClock.elapsedRealtime() - connectStart
            val account = probedAccount()
            if (connection != SpotifyAppRemotePlayer.ProbeConnection.Connected) {
                return@withProbeConnection SpotifyLibraryStateProbe(connection, connectMs, emptyList(), account)
            }
            val readings = uris.map { uri ->
                val start = SystemClock.elapsedRealtime()
                val state = spotifyRemotePlayer.libraryState(uri)
                SpotifyLibraryStateReading(
                    uri = uri,
                    isAdded = state.getOrNull()?.isAdded,
                    canAdd = state.getOrNull()?.canAdd,
                    elapsedMs = SystemClock.elapsedRealtime() - start,
                    error = state.exceptionOrNull()
                )
            }
            SpotifyLibraryStateProbe(connection, connectMs, readings, account)
        }
        return run.value.copy(left = run.left)
    }

    /**
     * The active account as the probe found it, for its log: its service, or
     * why it has no source — none chosen, its source still being built (a
     * cold start), or none coming (ProfileManager settled without one).
     */
    private suspend fun probedAccount(): String = repository.currentProviderId() ?: when {
        repository.currentProfileId() == null -> SpotifyLibraryStateProbe.ACCOUNT_NONE
        repository.activeSourceSettled.first() -> SpotifyLibraryStateProbe.ACCOUNT_UNAVAILABLE
        else -> SpotifyLibraryStateProbe.ACCOUNT_BUILDING
    }

    /**
     * Spotify reported a new "playing from" context (album / playlist / …). When we're
     * playing externally-started Spotify content, derive an [ActivityContext] so Now
     * Playing shows "Playing from X" instead of a bare "Now Playing".
     *
     * A context play() set (RICH: with cover/artist) is kept while Spotify plays Yoin's
     * queue, and no context, an empty or blank uri, or one Yoin can't name (a `uris` start,
     * an artist page's list) never replaces it. Until Spotify plays a song of that queue
     * its reports don't count (a cold connect first reports what played BEFORE the start),
     * unless the start has plainly given way: a song outside the queue
     * [SPOTIFY_START_CONFIRM_TIMEOUT_MS] after one was first heard, or the
     * [SPOTIFY_START_OVERRIDE_SONGS]th one, hands the context to Spotify, as any song
     * outside it does once the start is confirmed ([publishRemoteState]). A song is
     * recorded once its context is settled ([SpotifyContextSync.settled]); one held back
     * goes on record here when this report settles it. The full rules are
     * [SpotifyContextSync]'s.
     */
    private fun onSpotifyPlayerContext(context: SpotifyPlaybackContext?) {
        Log.d(TAG, "Spotify player context: uri=${context?.uri} title=${context?.title}")
        lastSpotifyContext = context
        spotifyContextSync.onReported(_currentActivityContext.value, context)
            ?.let { _currentActivityContext.value = it }
        awaitSpotifyReportIfAsked()
        followSpotifyQueueIfMovedOn()
        // A song held back while its context was in question goes on record now.
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) recordPlayIfDue(_playbackState.value)
    }

    /**
     * A song that needs Spotify's fresh PlayerContext ([SpotifyContextSync.awaitingReport])
     * waits at most [SPOTIFY_CONTEXT_REPORT_GRACE_MS]; after that its context is decided
     * without the invalidated report, and the song recorded.
     */
    /**
     * Moved on in the Spotify app: the sheet lists Spotify's queue, not Yoin's old one. Asked
     * wherever the context can settle on following Spotify: a state, a fresh PlayerContext, or
     * the grace period running out (a paused song may bring no further state).
     */
    private fun followSpotifyQueueIfMovedOn() {
        if (activeBackend == ActiveBackend.SPOTIFY_REMOTE && spotifyContextSync.followingSpotify) {
            spotifyRemotePlayer.followSpotifyQueue(takeOver = true)
        }
    }

    private fun awaitSpotifyReportIfAsked() {
        if (!spotifyContextSync.awaitingReport) {
            spotifyReportGraceJob?.cancel()
            spotifyReportGraceJob = null
            return
        }
        if (spotifyReportGraceJob?.isActive == true) return
        spotifyReportGraceJob = scope.launch {
            delay(SPOTIFY_CONTEXT_REPORT_GRACE_MS)
            spotifyContextSync.onReportOverdue(_currentActivityContext.value)
                ?.let { _currentActivityContext.value = it }
            followSpotifyQueueIfMovedOn()
            if (activeBackend == ActiveBackend.SPOTIFY_REMOTE) recordPlayIfDue(_playbackState.value)
        }
    }

    private fun selectMedia3Source(source: MusicSource) {
        requestedMedia3Source = source
        val usesMusicKit = source.id == MediaId.PROVIDER_APPLE_MUSIC
        if ((controller != null || connectJob?.isActive == true) && controllerUsesMusicKit != usesMusicKit) {
            controller?.stop()
            disconnectLocalController(resetState = true)
        }
    }

    private suspend fun buildController(): MediaController {
        val source = requestedMedia3Source
            ?: (context.applicationContext as com.gpo.yoin.YoinApplication).container.profileManager.activeSource.value
        val apple = source as? com.gpo.yoin.data.source.applemusic.AppleMusicSource
        controllerUsesMusicKit = apple != null
        apple?.refreshPlaybackToken()
        val serviceClass = if (apple != null) {
            com.gpo.yoin.player.applemusic.AppleMusicPlaybackService::class.java
        } else {
            PlaybackService::class.java
        }
        val sessionToken = SessionToken(context, ComponentName(context, serviceClass))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        return suspendCancellableCoroutine { continuation ->
            // If connectJob is cancelled (profile switch / Spotify handoff)
            // while the controller is still being built, releaseFuture both
            // cancels a pending build and releases an already-built
            // controller — otherwise the orphan keeps PlaybackService bound
            // forever. The resume onCancellation lambda covers the remaining
            // race: cancellation landing after resume but before the
            // coroutine consumes the value. releaseFuture is idempotent.
            continuation.invokeOnCancellation { MediaController.releaseFuture(future) }
            Futures.addCallback(
                future,
                object : FutureCallback<MediaController> {
                    override fun onSuccess(result: MediaController) {
                        continuation.resume(result) { _, _, _ ->
                            MediaController.releaseFuture(future)
                        }
                    }

                    override fun onFailure(t: Throwable) {
                        continuation.resumeWithException(t)
                    }
                },
                MoreExecutors.directExecutor(),
            )
        }
    }

    companion object {
        private const val TAG = "PlaybackManager"

        private const val POSITION_UPDATE_INTERVAL_MS = 250L
        private const val OUTPUT_HANDOFF_TIMEOUT_MS = 5_000L

        /** Wait before the second look for this phone in Spotify Connect ([buildSpotifyStartFn]). */
        private const val SPOTIFY_DEVICE_LOOKUP_RETRY_MS = 1_500L
        private const val SPOTIFY_SOURCE_WAIT_MS = 2_000L

        private const val EXTRA_MEDIA_ID = "media_id"
        private const val EXTRA_PROVIDER = "provider"
        private const val EXTRA_ALBUM_ID = "album_id"
        private const val EXTRA_ARTIST_ID = "artist_id"
        private const val EXTRA_COVER_ART = "cover_art"
        private const val EXTRA_COVER_URL = "cover_url"
        private const val EXTRA_DURATION = "duration_secs"
        private const val EXTRA_CONTENT_TYPE = "subsonic_content_type"
        private const val EXTRA_TRACK = "track"
        private const val EXTRA_YEAR = "year"
        private const val EXTRA_GENRE = "genre"
        private const val EXTRA_STARRED = "starred"
        private const val EXTRA_USER_RATING = "user_rating"
        private const val EXTRA_DISC_NUMBER = "disc_number"

        /** The song's [ContentRating] by name (the Now Playing "E" badge); absent = unknown. */
        private const val EXTRA_CONTENT_RATING = "content_rating"
        private const val EXTRA_AUDIO_FORMAT = "audio_format"
        private const val EXTRA_TRACK_EXTRAS = "track_extras"
        private const val EXTRA_QUEUE_ENTRY = "yoin_queue_entry"
        private const val EXTRA_USER_QUEUED = "yoin_user_queued"
    }
}

/**
 * What the debug library-state probe found: how App Remote's connection
 * went, then one reading per URI. [account]: the active account as the probe
 * ran — its service's id, or [ACCOUNT_NONE] (none chosen),
 * [ACCOUNT_BUILDING] (its source still being built, as on a cold start) or
 * [ACCOUNT_UNAVAILABLE] (no source coming: its credentials didn't open).
 * [left]: how the probe left the connection, once it was done (null: not
 * told).
 */
internal data class SpotifyLibraryStateProbe(
    val connection: SpotifyAppRemotePlayer.ProbeConnection,
    val connectMs: Long,
    val readings: List<SpotifyLibraryStateReading>,
    val account: String = ACCOUNT_NONE,
    val left: SpotifyAppRemotePlayer.ProbeLeft? = null
) {
    /**
     * The probe's notes on the connection, one fact a line, for its log. An
     * account that isn't Spotify's is said on its own line: it doesn't stop
     * the probe, which connects App Remote for itself on any account. Nor
     * does it explain a missing client id — that is the app's one setting,
     * not the account's. What became of the connection is said as it turned
     * out, only where the probe connected: one it opened was closed after it,
     * or kept because something wanted it meanwhile (a Spotify account's
     * source coming in on a cold start warms it).
     */
    fun connectionNotes(connectTimeoutMs: Long): List<String> = buildList {
        when (account) {
            MediaId.PROVIDER_SPOTIFY -> Unit
            ACCOUNT_NONE -> add("no active account")
            ACCOUNT_BUILDING -> add("the active account's source was still being built")
            ACCOUNT_UNAVAILABLE -> add("the active account has no source: its credentials didn't open")
            else -> add("active account is $account, not Spotify")
        }
        when (connection) {
            SpotifyAppRemotePlayer.ProbeConnection.Connected -> Unit
            SpotifyAppRemotePlayer.ProbeConnection.NoClientId -> add(
                "no Spotify client id configured: set one in Settings › Spotify (one for the app, not per account)"
            )
            SpotifyAppRemotePlayer.ProbeConnection.NoHost ->
                add("App Remote did not connect: open Yoin (an Activity must be started) and retry")
            SpotifyAppRemotePlayer.ProbeConnection.TimedOut ->
                add("App Remote did not connect within ${connectTimeoutMs / 1_000} s: open Spotify and retry")
        }
        when (left) {
            SpotifyAppRemotePlayer.ProbeLeft.Closed -> add("App Remote was opened for the probe alone: closed after it")
            SpotifyAppRemotePlayer.ProbeLeft.Kept -> add(
                "App Remote was opened for the probe and kept: the account's warm-up or a play wanted it meanwhile"
            )
            SpotifyAppRemotePlayer.ProbeLeft.AsFound ->
                if (account != MediaId.PROVIDER_SPOTIFY) add("App Remote was already connected: left as it was")
            SpotifyAppRemotePlayer.ProbeLeft.NotConnected, null -> Unit
        }
    }

    companion object {
        const val ACCOUNT_NONE = "none"
        const val ACCOUNT_BUILDING = "building"
        const val ACCOUNT_UNAVAILABLE = "unavailable"
    }
}

/** One App Remote `getLibraryState` read: its answer, or the [error] it failed with. */
internal data class SpotifyLibraryStateReading(
    val uri: String,
    val isAdded: Boolean?,
    val canAdd: Boolean?,
    val elapsedMs: Long,
    val error: Throwable?
)

/**
 * The window indices of [timeline] that play after [current], in play order
 * ([shuffle] follows the timeline's shuffle order), without wrapping: the
 * queue sheet's "next" list.
 */
internal fun upcomingOrder(timeline: Timeline, current: Int, shuffle: Boolean): List<Int> {
    if (current < 0 || current >= timeline.windowCount) return emptyList()
    val order = mutableListOf<Int>()
    var index = timeline.getNextWindowIndex(current, Player.REPEAT_MODE_OFF, shuffle)
    while (index != C.INDEX_UNSET && order.size < timeline.windowCount) {
        order += index
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle)
    }
    return order
}

/** How a start's [PlaybackHandle] reads in [PlayTrace]: a stream by [PlayTrace.describe], never its headers. */
private fun PlaybackHandle.traceLabel(): String = when (this) {
    is PlaybackHandle.DirectStream -> "stream ${PlayTrace.describe(uri)}"
    is PlaybackHandle.ExternalController -> "controller $type"
}
