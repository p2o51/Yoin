package com.gpo.yoin.player

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.Player
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.SpotifyConnectCommand
import com.gpo.yoin.data.source.spotify.SpotifyContentPage
import com.gpo.yoin.data.source.spotify.SpotifyPlayerQueue
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.SpotifyDisconnectedException
import com.spotify.protocol.types.LibraryState
import com.spotify.protocol.types.PlayerContext
import com.spotify.protocol.types.PlayerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

internal class SpotifyAppRemotePlayer(
    private val applicationContext: Context,
    private val clientIdProvider: () -> String,
    private val onSnapshot: (SpotifyRemoteSnapshot) -> Unit,
    private val onActionRequired: (SpotifyConnectFailure, String) -> Unit = { _, _ -> },
    private val onContext: (SpotifyPlaybackContext?) -> Unit = {},
    appRemote: AppRemoteConnector = AppRemoteConnector.Sdk,
    queueReader: suspend () -> SpotifyPlayerQueue? = { null },
    connectWeb: SpotifyConnectWeb? = null,
    spotifyLaunchIntent: (Context) -> Intent? = SpotifyAppRemoteCompat::launchIntent,
) {
    internal typealias ProbeConnection = com.gpo.yoin.player.ProbeConnection
    internal typealias ProbeRun<T> = com.gpo.yoin.player.ProbeRun<T>
    internal typealias ProbeLeft = com.gpo.yoin.player.ProbeLeft

    private val tag = "SpotifyAppRemotePlayer"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var hostContext: Context? = null
    private var connectJob: Job? = null
    private var replaceableOperationJob: Job? = null
    private var wantsConnection: Boolean = false

    /** Connect attempts in a row cut off by [SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS]; zero once one connects. */
    private var consecutiveConnectTimeouts = 0

    /** The connect job while it waits on Spotify's answer; cleared once it's connected and settling. */
    private var awaitingSpotify: Job? = null

    /** Holds the play mode requested by a Yoin start until the write completes or fails. */
    private var playModeWrite: PlayModeWrite? = null

    private class PlayModeWrite(val mode: PlayMode)

    private var lastSnapshot: SpotifyRemoteSnapshot = SpotifyRemoteSnapshot()
    private val pendingOperations = mutableListOf<suspend (SpotifyAppRemote) -> Unit>()

    // Orders a superseded start's in-flight HTTP call before the replacement start executes.
    private val startMutex = Mutex()
    private var pendingStart: SpotifyPendingStart? = null

    private val queueSync = SpotifyRemoteQueueSync(
        scope = scope,
        queueReader = queueReader,
        lastSnapshot = { lastSnapshot },
        hasPendingStart = { pendingStart != null },
        onPublish = ::publish,
    )

    private val session = SpotifyRemoteSession(
        scope = scope,
        appRemote = appRemote,
        clientIdProvider = clientIdProvider,
        onPlayerState = ::handlePlayerState,
        onPlayerStateError = { handleRemoteError(it) },
        onPlayerContext = ::handlePlayerContext,
    )

    private var unreachableWatch: SpotifyUnreachableWatch? = null

    private val webBridge = SpotifyConnectWebBridge(
        applicationContext = applicationContext,
        scope = scope,
        connectWeb = connectWeb,
        mirror = queueSync.mirror,
        isConnected = { session.isConnected },
        hostContext = { hostContext },
        lastSnapshot = { lastSnapshot },
        pendingStart = { pendingStart },
        clearPendingStart = { pendingStart = null },
        clearPendingOperations = { pendingOperations.clear() },
        onWantConnection = { wantsConnection = true },
        onCancelUnreachableWatch = { unreachableWatch?.cancelWatch() },
        onClearUnreachable = { unreachableWatch?.clear() },
        onPublish = ::publish,
        onPublishError = ::publishError,
        onConnectIfPossible = ::connectIfPossible,
        onLaunchReplaceable = { block -> launchOperation(replaceable = true, block = block) },
    )

    private val startExecutor = SpotifyRemoteStartExecutor(
        applicationContext = applicationContext,
        session = session,
        webBridge = webBridge,
        queueSync = queueSync,
        isCurrentStart = { pendingStart === it },
        enqueueReconnectObserver = { op -> enqueueOperation(operation = op) },
        onContextPlaybackError = ::emitContextPlaybackActionIfNeeded,
        onRemoteError = { error -> handleRemoteError(error, userStart = true) },
    )

    private val watch = SpotifyUnreachableWatch(
        applicationContext = applicationContext,
        scope = scope,
        spotifyLaunchIntent = spotifyLaunchIntent,
        isConnected = { session.isConnected },
        hostContext = { hostContext },
        pendingOperationCount = { pendingOperations.size },
        pendingStart = { pendingStart },
        lastSnapshot = { lastSnapshot },
        readConnectState = webBridge::readConnectState,
        onStartOnOtherDevice = webBridge::startOnOtherDevice,
        onPublishError = ::publishError,
        onDropHeldStart = ::dropHeldStart,
        onCancelConnect = ::cancelConnectJob,
        onDisconnectForRetry = { disconnectRemote(preserveSnapshot = true) },
        onConnectIfPossible = ::connectIfPossible,
    ).also { unreachableWatch = it }

    /** Updates the active host [context] without disturbing the current connection. */
    fun onHostChanged(context: Context) {
        hostContext = context
    }

    fun onHostStart(context: Context) {
        Log.d(tag, "onHostStart: host=${context.javaClass.simpleName}")
        hostContext = context
        watch.onHostStart()
        if (wantsConnection) {
            forceFreshConnect("back on screen")
            if (pendingOperations.isNotEmpty()) watch.armUnreachableWatch()
        }
        webBridge.onHostStart(wantsConnection)
    }

    /** Re-reads the active Spotify Connect device after [afterMs] (e.g. after a device switch). */
    fun refreshDevice(afterMs: Long = 0L) = webBridge.refreshDevice(afterMs)

    /**
     * Opportunistically connects App Remote without an explicit play action so external playback
     * is reflected immediately. Soft failures are suppressed when no user operation is waiting.
     */
    fun warmConnection() {
        val wanted = wantsConnection
        wantsConnection = true
        val connected = session.current?.takeIf { it.isConnected }
        if (connected != null) {
            if (!wanted) {
                Log.d(tag, "warmConnection: keeping probe connection and re-subscribing")
                session.subscribe(connected)
            }
            return
        }
        if (webBridge.hasWebDevice) webBridge.startWebPolling(immediately = true)
        if (connectJob?.isActive == true) return
        Log.d(tag, "warmConnection: attempting soft connect for PlayerState observation")
        connectIfPossible()
        webBridge.checkOtherDevice()
    }

    fun onHostStop() {
        Log.d(tag, "onHostStop")
        hostContext = null
        watch.onHostStop()
        webBridge.onHostStop()
        // Cancel any in-flight handshake while keeping pendingOperations for the next foreground reconnect.
        cancelConnectJob()
        disconnectRemote(preserveSnapshot = true)
    }

    fun disconnect(resetState: Boolean) {
        Log.d(tag, "disconnect(resetState=$resetState)")
        wantsConnection = false
        pendingOperations.clear()
        queueSync.onDisconnect()
        playModeWrite = null
        cancelConnectJob()
        replaceableOperationJob?.cancel()
        replaceableOperationJob = null
        pendingStart = null
        watch.onDisconnect()
        webBridge.onDisconnect()
        disconnectRemote(preserveSnapshot = !resetState)
        if (resetState) publish(SpotifyRemoteSnapshot())
    }

    /**
     * Starts the requested track, confirming it through App Remote's state subscription.
     * Falls back to App Remote playback if the Web API start fails or goes unconfirmed within
     * [SPOTIFY_START_HEARD_TIMEOUT_MS].
     */
    fun playQueue(
        tracks: List<Track>,
        startIndex: Int,
        startContextPlayback: (suspend (deviceId: String?) -> Unit)? = null,
        playMode: PlayMode? = null,
        queued: List<Track> = emptyList(),
        remoteContextStart: (suspend () -> SpotifyRemoteContextStart?)? = null,
        positionMs: Long = 0L,
    ) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        Log.d(
            tag,
            "playQueue: size=${tracks.size} startIndex=$startIndex track=${tracks[startIndex].id} " +
                "hasContext=${startContextPlayback != null}",
        )
        queueSync.reset(tracks, startIndex, queued)
        val modeWrite = playMode?.let(::PlayModeWrite)
        playModeWrite = modeWrite
        val start = SpotifyPendingStart(tracks[startIndex], startContextPlayback, positionMs)
        pendingStart = start
        val repeatMode = playMode?.repeatMode ?: lastSnapshot.repeatMode
        val shuffleEnabled = playMode?.shuffle ?: lastSnapshot.shuffleEnabled
        val view = queueSync.mirror.view(playing = null, shuffle = shuffleEnabled)
        publish(
            SpotifyRemoteSnapshot(
                currentTrack = null,
                pendingTrack = tracks[startIndex],
                isPlaying = false,
                positionMs = positionMs,
                durationMs = 0L,
                queue = view.queue,
                currentIndex = view.currentIndex,
                userQueued = view.userQueued,
                upcoming = view.upcoming,
                repeatMode = repeatMode,
                shuffleEnabled = shuffleEnabled,
                connectionPhase = ConnectionPhase.Connecting,
                connectionErrorMessage = null,
                observedPlayerState = false,
            ),
        )
        webBridge.startOnOtherDeviceIfAvailable(start)
        enqueueOperation(replacePending = true) { connected ->
            startExecutor.execute(
                connected = connected,
                start = start,
                startContextPlayback = startContextPlayback,
                remoteContextStart = remoteContextStart,
                playMode = playMode,
                onFinally = { if (playModeWrite === modeWrite) playModeWrite = null },
            )
        }
    }

    fun pause() {
        if (webBridge.webCommand(SpotifyConnectCommand.Pause, lastSnapshot.copy(isPlaying = false))) return
        Log.d(tag, "pause")
        enqueueOperation { connected -> connected.playerApi.pause().awaitUnit() }
    }

    fun resume() {
        if (webBridge.webCommand(SpotifyConnectCommand.Resume, lastSnapshot.copy(isPlaying = true))) return
        Log.d(tag, "resume")
        enqueueOperation { connected -> connected.playerApi.resume().awaitUnit() }
    }

    fun skipNext() {
        if (webBridge.webCommand(SpotifyConnectCommand.Next, null)) return
        enqueueOperation { connected -> connected.playerApi.skipNext().awaitUnit() }
    }

    fun skipPrevious() {
        if (webBridge.webCommand(SpotifyConnectCommand.Previous, null)) return
        enqueueOperation { connected -> connected.playerApi.skipPrevious().awaitUnit() }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        if (webBridge.webCommand(SpotifyConnectCommand.Seek(clamped), lastSnapshot.copy(positionMs = clamped))) return
        enqueueOperation { connected -> connected.playerApi.seekTo(clamped).awaitUnit() }
    }

    fun setRepeatMode(mode: Int) {
        val repeatState = when (mode) {
            Player.REPEAT_MODE_ONE -> "track"
            Player.REPEAT_MODE_ALL -> "context"
            else -> "off"
        }
        if (webBridge.webCommand(SpotifyConnectCommand.Repeat(repeatState), lastSnapshot.copy(repeatMode = mode))) {
            return
        }
        enqueueOperation { connected ->
            connected.playerApi.setRepeat(mode.coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)).awaitUnit()
        }
    }

    fun setShuffle(enabled: Boolean) {
        if (webBridge.webCommand(SpotifyConnectCommand.Shuffle(enabled), lastSnapshot.copy(shuffleEnabled = enabled))) {
            return
        }
        enqueueOperation { connected -> connected.playerApi.setShuffle(enabled).awaitUnit() }
    }

    fun addToQueue(track: Track) {
        queueSync.add(track)
        enqueueOperation { connected ->
            connected.playerApi.queue(track.spotifyUri()).awaitUnit()
            queueSync.syncWithSpotify()
        }
    }

    /** Only in Yoin's copy: Spotify takes a changed list in with the next start ([SpotifyPlaybackBridge.replaceInQueue]). */
    fun replaceInQueue(old: MediaId, track: Track): Boolean = queueSync.replace(old, track)

    /** A start is on its way: Spotify hasn't been heard playing it. */
    val starting: Boolean get() = pendingStart != null

    /** What Spotify plays, or is asked to. */
    val sounding: Track? get() = pendingStart?.track ?: lastSnapshot.currentTrack?.takeIf { lastSnapshot.isPlaying }

    fun followSpotifyQueue(takeOver: Boolean = false) = queueSync.followSpotifyQueue(takeOver)

    fun clearQueue() = queueSync.clear()

    fun skipToQueueItem(index: Int) {
        val restart = restartAt(index) ?: return
        playQueue(restart.tracks, restart.startIndex, queued = restart.queued)
    }

    fun restartAt(index: Int): SpotifyRestart? = queueSync.restartAt(index)

    /** Opens Spotify (the hint's action) and starts a fresh connect rather than waiting on the retry loop. */
    fun openSpotify(): Boolean = watch.openSpotify().also { opened ->
        if (opened) forceFreshConnect("Spotify opened")
    }

    suspend fun libraryState(uri: String): Result<LibraryState> = session.libraryState(uri)

    suspend fun contentChildren(uri: String, limit: Int, offset: Int): Result<SpotifyContentPage> =
        session.contentChildren(
            uri = uri,
            limit = limit,
            offset = offset,
            wantsConnection = { wantsConnection },
            ensureConnecting = { if (connectJob?.isActive != true) connectIfPossible() },
        )

    suspend fun contentRecommended(type: String): Result<SpotifyContentPage> =
        session.contentRecommended(
            type = type,
            wantsConnection = { wantsConnection },
            ensureConnecting = { if (connectJob?.isActive != true) connectIfPossible() },
        )

    suspend fun <T> withProbeConnection(timeoutMs: Long, block: suspend (ProbeConnection) -> T): ProbeRun<T> =
        session.withProbeConnection(
            timeoutMs = timeoutMs,
            clientIdGraceMs = SpotifyUnreachableWatch.CLIENT_ID_BOOTSTRAP_GRACE_MS,
            hasHost = { hostContext != null },
            shouldKeepAfterProbe = { wantsConnection || pendingOperations.isNotEmpty() },
            connectIfPossible = ::connectIfPossible,
            closeTemporary = {
                cancelConnectJob()
                if (session.current != null) disconnectRemote(preserveSnapshot = true)
            },
            block = block,
        )

    private fun enqueueOperation(
        replacePending: Boolean = false,
        operation: suspend (SpotifyAppRemote) -> Unit,
    ) {
        Log.d(
            tag,
            "enqueueOperation(replacePending=$replacePending, connected=${session.isConnected}, " +
                "pending=${pendingOperations.size})",
        )
        wantsConnection = true
        if (replacePending) {
            if (watch.parked) cancelConnectJob()
            watch.clear()
            pendingOperations.clear()
            replaceableOperationJob?.cancel()
            replaceableOperationJob = null
        }
        val connected = session.current
        if (connected != null && connected.isConnected) {
            launchOperation(replaceable = replacePending) {
                runCatching { operation(connected) }.onFailure(::handleRemoteError)
            }
            return
        }
        pendingOperations += operation
        connectIfPossible()
        watch.armUnreachableWatch()
    }

    private fun launchOperation(replaceable: Boolean, block: suspend () -> Unit) {
        if (replaceable) replaceableOperationJob?.cancel()
        val job = scope.launch {
            if (replaceable) startMutex.withLock { block() } else block()
        }
        if (replaceable) replaceableOperationJob = job
    }

    private fun publishConnecting() {
        publish(
            lastSnapshot.copy(
                connectionPhase = ConnectionPhase.Connecting,
                connectionErrorMessage = null,
                connectionFailure = null,
            ),
        )
    }

    private fun connectIfPossible() {
        if (session.isConnected || connectJob?.isActive == true) return
        val context = hostContext ?: return
        val clientId = clientIdProvider().trim()
        Log.d(tag, "connectIfPossible: hasHost=true clientIdConfigured=${clientId.isNotBlank()}")
        if (clientId.isBlank()) {
            handleBlankClientId()
            return
        }
        watch.onClientIdPresent()
        connectJob = scope.launch {
            if (lastSnapshot.connectionPhase == ConnectionPhase.Error &&
                !watch.parked &&
                (pendingStart == null || pendingOperations.isNotEmpty())
            ) {
                publishConnecting()
            }
            val self = coroutineContext.job
            awaitingSpotify = self
            val result = runCatching {
                if (watch.shouldBoundConnectTimeout) {
                    // A timeout cancels session.connect, which unbinds the attempt Spotify didn't answer.
                    withTimeoutOrNull(SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS) { session.connect(context, clientId) }
                        ?: throw onConnectAttemptTimedOut()
                } else {
                    session.connect(context, clientId)
                }
            }
            if (awaitingSpotify === self) awaitingSpotify = null
            result.onSuccess { connected ->
                onConnected(connected)
            }.onFailure { error ->
                Log.w(tag, "connectIfPossible: failed", error)
                handleRemoteError(error, duringConnect = true)
            }
            connectJob = null
        }
    }

    /**
     * Counts a connect Spotify left unanswered. After [SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET] in a
     * row, resets App Remote before the next retry: the process can get into a state where every
     * new connect hangs (seen with two leaked binds on Spotify's service) until nothing is bound.
     */
    private fun onConnectAttemptTimedOut(): Throwable {
        consecutiveConnectTimeouts++
        Log.w(
            tag,
            "connectIfPossible: no answer in ${SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS}ms " +
                "(consecutiveTimeouts=$consecutiveConnectTimeouts)",
        )
        PlayTrace.log("spotify connect no answer, $consecutiveConnectTimeouts in a row")
        if (consecutiveConnectTimeouts >= SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET) {
            resetAppRemote("$consecutiveConnectTimeouts timeouts in a row")
        }
        return SpotifyDisconnectedException()
    }

    /** Drops the cached session and unbinds every abandoned connect, so the next attempt starts clean. */
    private fun resetAppRemote(reason: String) {
        Log.w(tag, "resetAppRemote: $reason")
        PlayTrace.log("spotify connect reset: $reason")
        consecutiveConnectTimeouts = 0
        session.reset()
    }

    /**
     * Abandons any connect in flight and any scheduled retry, then connects from scratch:
     * coming back to Yoin or opening Spotify from the hint shouldn't wait on a loop that may be stuck.
     */
    private fun forceFreshConnect(reason: String) {
        if (!wantsConnection || session.isConnected || hostContext == null) return
        val wasConnecting = connectJob?.isActive == true
        // Already connected and settling a held start: let it finish.
        if (wasConnecting && awaitingSpotify?.isActive != true) return
        Log.d(
            tag,
            "forceFreshConnect: $reason (connecting=$wasConnecting " +
                "consecutiveTimeouts=$consecutiveConnectTimeouts)",
        )
        cancelConnectJob()
        watch.cancelRetry()
        if (wasConnecting || consecutiveConnectTimeouts > 0) resetAppRemote(reason)
        connectIfPossible()
    }

    private fun handleBlankClientId() {
        if (watch.tryClientIdBootstrapRetry(wantsConnection)) return
        if (!isUserWaitingOnConnection()) {
            Log.d(tag, "connectIfPossible: clientId blank with no user waiting — silent abort")
            return
        }
        publish(
            lastSnapshot.copy(
                connectionPhase = ConnectionPhase.Error,
                connectionErrorMessage = SpotifyConnectFailure.NoClientId.userMessage(applicationContext.resources),
                connectionFailure = SpotifyConnectFailure.NoClientId,
            ),
        )
    }

    private suspend fun onConnected(connected: SpotifyAppRemote) {
        Log.d(tag, "connectIfPossible: connected (after $consecutiveConnectTimeouts timeouts)")
        PlayTrace.log("spotify connected after $consecutiveConnectTimeouts unanswered")
        consecutiveConnectTimeouts = 0
        watch.onConnected()
        webBridge.exitWebMode()
        webBridge.refreshPlayingOn()
        if (watch.parked) {
            try {
                watch.settleHeldStart(connected)
            } catch (error: CancellationException) {
                session.disconnectUnattached(connected)
                throw error
            }
        }
        session.attach(connected)
        watch.onConnectionReady()
        if (pendingOperations.isNotEmpty() && pendingStart != null) {
            publishConnecting()
        } else if (pendingStart == null) {
            publish(lastSnapshot.copy(connectionErrorMessage = null, connectionFailure = null))
        }
        flushPendingOperations(connected)
    }

    private fun flushPendingOperations(connected: SpotifyAppRemote) {
        // An empty replacement would cancel the in-flight start waiting for PlayerState.
        if (pendingOperations.isEmpty()) return
        val operations = pendingOperations.toList()
        pendingOperations.clear()
        Log.d(tag, "flushPendingOperations: count=${operations.size}")
        launchOperation(replaceable = true) {
            for (operation in operations) {
                runCatching { operation(connected) }.onFailure { error ->
                    Log.w(tag, "flushPendingOperations: operation failed", error)
                    handleRemoteError(error)
                }
            }
        }
    }

    private fun handlePlayerState(playerState: PlayerState) {
        Log.d(
            tag,
            "playerState: paused=${playerState.isPaused} position=${playerState.playbackPosition} " +
                "trackUri=${playerState.track?.uri}",
        )
        if (!wantsConnection) return
        val start = pendingStart
        if (start != null && (!start.commandSent || !spotifyPlays(playerState, start.track))) return
        start?.heard?.complete(Unit)
        pendingStart = null
        val before = lastSnapshot.currentTrack?.id
        val wasPlaying = lastSnapshot.isPlaying
        publish(buildSnapshotFromPlayerState(playerState, lastSnapshot, queueSync.mirror, playModeWrite?.mode))
        if (lastSnapshot.currentTrack?.id != before || lastSnapshot.isPlaying != wasPlaying) {
            webBridge.refreshPlayingOn()
        }
        followSpotifyQueue()
    }

    private fun handlePlayerContext(ctx: PlayerContext) {
        if (wantsConnection) onContext(SpotifyPlaybackContext(uri = ctx.uri, title = ctx.title))
    }

    private fun disconnectRemote(preserveSnapshot: Boolean) {
        Log.d(tag, "disconnectRemote(preserveSnapshot=$preserveSnapshot)")
        session.disconnect()
        if (!preserveSnapshot) return
        // An in-flight command or a completed failure keeps its phase across host changes.
        when {
            pendingStart == null ->
                publish(lastSnapshot.copy(connectionPhase = ConnectionPhase.Idle, connectionErrorMessage = null))
            pendingOperations.isNotEmpty() -> publishConnecting()
        }
    }

    private fun handleRemoteError(error: Throwable, userStart: Boolean = false, duringConnect: Boolean = false) {
        if (error is CancellationException) throw error
        Log.w(tag, "handleRemoteError: ${error::class.java.simpleName}", error)

        val failure = failureFor(error, applicationContext.resources)
        if (watch.tryRecoverError(error, failure, userStart, duringConnect, wantsConnection)) return

        if (!userStart && !isUserWaitingOnConnection()) {
            Log.d(tag, "handleRemoteError: warm-connect failure, suppressing Error banner")
            disconnectRemote(preserveSnapshot = true)
            webBridge.checkOtherDevice()
            return
        }

        publishError(failure, failure.userMessage(applicationContext.resources))
    }

    private fun cancelConnectJob() {
        connectJob?.cancel()
        connectJob = null
    }

    private fun dropHeldStart() {
        Log.d(tag, "dropHeldStart: pending=${pendingOperations.size}")
        pendingOperations.clear()
        pendingStart = null
        publish(
            lastSnapshot.copy(
                pendingTrack = null,
                connectionPhase = ConnectionPhase.Idle,
                connectionFailure = null,
                connectionErrorMessage = null,
            ),
        )
    }

    private fun publishError(failure: SpotifyConnectFailure, message: String) {
        watch.cancelWatch()
        publish(buildErrorSnapshot(lastSnapshot, failure, message))
    }

    private fun publish(snapshot: SpotifyRemoteSnapshot) {
        lastSnapshot = snapshot
        onSnapshot(snapshot)
    }

    private fun emitContextPlaybackActionIfNeeded(error: Throwable) {
        val failure = contextPlaybackActionFailure(error, applicationContext.resources) ?: return
        onActionRequired(failure, failure.userMessage(applicationContext.resources))
    }

    private fun isUserWaitingOnConnection(): Boolean =
        pendingOperations.isNotEmpty() || lastSnapshot.observedPlayerState
}

/** Grace window for Spotify's subscription to report the requested track after a start command answers. */
internal const val SPOTIFY_START_HEARD_TIMEOUT_MS = 4_000L

/** Delay before reading Spotify's queue after a start or add-to-queue so Web API state catches up. */
internal const val SPOTIFY_QUEUE_READ_DELAY_MS = 800L
