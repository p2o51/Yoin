package com.gpo.yoin.player

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyConnectCommand
import com.gpo.yoin.data.source.spotify.SpotifyContentBridge
import com.gpo.yoin.data.source.spotify.SpotifyContentBrowser
import com.gpo.yoin.data.source.spotify.SpotifyContentPage
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Bridges [SpotifyAppRemotePlayer] into [PlaybackManager]'s backend-neutral [PlaybackState],
 * [PlaybackEvent] stream, [SpotifyContextSync] attribution, and saved-state refresher.
 */
internal class SpotifyPlaybackBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    spotifyClientIdProvider: () -> String,
    spotifyContextClock: () -> Long,
    private val activeBackend: () -> PlaybackBackend,
    private val setActiveBackend: (PlaybackBackend) -> Unit,
    private val hasLocalController: () -> Boolean,
    private val currentPlaybackState: () -> PlaybackState,
    private val currentActivityContext: () -> ActivityContext,
    private val setActivityContext: (ActivityContext) -> Unit,
    private val onPublishPlaybackState: (PlaybackState) -> Unit,
    private val onAnchorSpotifyPosition: (Long) -> Unit,
    private val onDisconnectLocalController: (resetState: Boolean) -> Unit,
    private val onSyncLocalState: () -> Unit,
    private val onRecordPlayIfDue: (PlaybackState) -> Unit,
    private val onEmitEvent: (PlaybackEvent) -> Unit,
    appRemote: AppRemoteConnector = AppRemoteConnector.Sdk,
) {
    private val spotifyContextSync = SpotifyContextSync(clock = spotifyContextClock)
    private var spotifyReportGraceJob: Job? = null
    private var lastSpotifyContext: SpotifyPlaybackContext? = null

    var pendingSpotifyHandoff: Boolean = false
    var preserveLocalUiDuringSpotifyHandoff: Boolean = false

    private var spotifySource: SpotifyMusicSource? = null
    private var spotifyQueueShuffled: Boolean = false

    /**
     * Songs replaced in Yoin's copy of the queue while Spotify still plays the list it was handed: what it has there,
     * and the song that belongs there. It takes a changed list only with a start, so it gets this one as the next song
     * begins ([handReplacementsOver]), never in the middle of one.
     */
    private val replaced = LinkedHashMap<MediaId, Track>()

    /** The song that played when [replaced] was last changed, or was too far along to start over. */
    private var replacedDuring: MediaId? = null

    /** The song paused on and what replaces it: started once the listener goes on. */
    private var heldReplacement: Pair<MediaId, Track>? = null

    val isContextSettled: Boolean
        get() = spotifyContextSync.settled

    private val spotifyRemotePlayer = SpotifyAppRemotePlayer(
        applicationContext = context.applicationContext,
        clientIdProvider = spotifyClientIdProvider,
        onSnapshot = ::publishRemoteState,
        onActionRequired = ::emitSpotifyActionRequired,
        onContext = ::onSpotifyPlayerContext,
        appRemote = appRemote,
        queueReader = {
            (spotifySource ?: repository.awaitActiveSource(SPOTIFY_SOURCE_WAIT_MS) as? SpotifyMusicSource)
                ?.playerQueue()
        },
        connectWeb = object : SpotifyConnectWeb {
            private suspend fun source(): SpotifyMusicSource? =
                spotifySource ?: repository.awaitActiveSource(SPOTIFY_SOURCE_WAIT_MS) as? SpotifyMusicSource

            override suspend fun state() = source()?.connectState(localDeviceNames())

            override suspend fun command(command: SpotifyConnectCommand, deviceId: String?) {
                checkNotNull(source()) { "No Spotify account" }.connectCommand(command, deviceId)
            }
        },
    )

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
        },
    )

    fun bindContentBrowser() {
        // Reads only (SpotifyContentReader): nothing Home's Made For You reads can play, queue or skip.
        SpotifyContentBridge.browser = object : SpotifyContentBrowser {
            override suspend fun children(uri: String, limit: Int, offset: Int): Result<SpotifyContentPage> =
                spotifyRemotePlayer.contentChildren(uri, limit, offset)

            override suspend fun recommended(type: String): Result<SpotifyContentPage> =
                spotifyRemotePlayer.contentRecommended(type)
        }
    }

    fun openSpotify(): Boolean = spotifyRemotePlayer.openSpotify()

    fun refreshSpotifyDevice(afterMs: Long = 0L) = spotifyRemotePlayer.refreshDevice(afterMs)

    fun warmConnection() = spotifyRemotePlayer.warmConnection()

    fun onHostStart(hostContext: Context) = spotifyRemotePlayer.onHostStart(hostContext)

    fun onHostChanged(hostContext: Context) = spotifyRemotePlayer.onHostChanged(hostContext)

    fun onHostStop() = spotifyRemotePlayer.onHostStop()

    fun onYoinStart(activityContext: ActivityContext, startTrack: Track) {
        spotifyContextSync.onYoinStart(activityContext, startTrack)
    }

    fun clearHandoffFlags() {
        pendingSpotifyHandoff = false
        preserveLocalUiDuringSpotifyHandoff = false
    }

    fun disconnectRemote() {
        forgetReplacements()
        clearHandoffFlags()
        spotifyRemotePlayer.disconnect(resetState = false)
    }

    fun onFullDisconnect() {
        forgetReplacements()
        spotifyRemotePlayer.disconnect(resetState = false)
        savedStateRefresher.reset()
        clearHandoffFlags()
    }

    fun startQueue(
        tracks: List<Track>,
        startIndex: Int,
        source: MusicSource,
        activityContext: ActivityContext,
        shuffled: Boolean,
        preferredPlayMode: PlayMode,
    ) {
        pendingSpotifyHandoff = true
        preserveLocalUiDuringSpotifyHandoff =
            activeBackend() == PlaybackBackend.LOCAL &&
                hasLocalController() &&
                currentPlaybackState().currentTrack != null
        if (!preserveLocalUiDuringSpotifyHandoff) {
            setActiveBackend(PlaybackBackend.SPOTIFY_REMOTE)
        }
        forgetReplacements()
        spotifySource = source as? SpotifyMusicSource
        spotifyQueueShuffled = shuffled
        spotifyRemotePlayer.playQueue(
            tracks = tracks,
            startIndex = startIndex,
            startContextPlayback = buildSpotifyStartFn(source, activityContext, tracks, startIndex, shuffled),
            remoteContextStart = buildSpotifyRemoteContextFn(source, activityContext, tracks, startIndex, shuffled),
            playMode = if (shuffled && activityContext.isSpotifyContext()) {
                preferredPlayMode.withShuffle(true)
            } else {
                preferredPlayMode
            },
        )
    }

    fun addToQueue(tracks: List<Track>, source: MusicSource) {
        spotifySource = source as? SpotifyMusicSource
        tracks.forEach(spotifyRemotePlayer::addToQueue)
    }

    fun pause() = spotifyRemotePlayer.pause()

    fun resume() {
        if (heldReplacement == null || !restartReplaced(currentPlaybackState().currentIndex)) spotifyRemotePlayer.resume()
    }

    fun skipNext() {
        val next = currentPlaybackState().upcoming.firstOrNull()
        val changed = replaced.isNotEmpty() || heldReplacement != null
        if (!changed || next == null || !restartReplaced(next)) spotifyRemotePlayer.skipNext()
    }

    fun skipPrevious() = spotifyRemotePlayer.skipPrevious()

    fun seekTo(positionMs: Long) = spotifyRemotePlayer.seekTo(positionMs)

    fun setRepeatMode(mode: Int) = spotifyRemotePlayer.setRepeatMode(mode)

    /** Writes only the repeat/shuffle axes that differ from [currentMode] to avoid racing App Remote calls. */
    fun setPlayMode(mode: PlayMode, currentMode: PlayMode) {
        if (mode.repeatMode != currentMode.repeatMode) spotifyRemotePlayer.setRepeatMode(mode.repeatMode)
        if (mode.shuffle != currentMode.shuffle) spotifyRemotePlayer.setShuffle(mode.shuffle)
    }

    fun clearQueue() {
        forgetReplacements()
        spotifyRemotePlayer.clearQueue()
    }

    /**
     * [track] in [old]'s place in the list Yoin handed Spotify: the one playing starts over as [track] (paused, once
     * the listener goes on); one still to come changes in the queue at once and in Spotify as the next song begins.
     */
    fun replaceInQueue(old: MediaId, track: Track) {
        val state = currentPlaybackState()
        val at = state.currentIndex
        val now = (state.currentTrack ?: state.pendingTrack)?.takeIf { it.id == old && at !in state.userQueued }
        when {
            now == null -> if (spotifyRemotePlayer.replaceInQueue(old, track)) {
                if (spotifyRemotePlayer.starting) {
                    restartReplaced(at)
                } else {
                    replaced[old] = track
                    replacedDuring = state.currentTrack?.id
                }
            }
            else -> {
                heldReplacement = old to track
                if (state.isPlaying || spotifyRemotePlayer.starting) restartReplaced(at)
            }
        }
    }

    private fun forgetReplacements() {
        replaced.clear()
        replacedDuring = null
        heldReplacement = null
    }

    /** Hands Spotify the queue as it is now, from [index] on; false when it can't be. */
    private fun restartReplaced(index: Int): Boolean {
        val restart = spotifyRemotePlayer.restartAt(index) ?: return false
        val held = heldReplacement
        val tracks = if (held == null) restart.tracks else restart.tracks.map { if (it.id == held.first) held.second else it }
        restart(restart.copy(tracks = tracks), currentPlaybackState().playMode)
        return true
    }

    /**
     * Another song than the one a replacement was made during: the changed list goes over from here, with this song (or
     * the one that replaced it) from its beginning. True when it did, and [snapshot] is history.
     */
    private fun handReplacementsOver(snapshot: SpotifyRemoteSnapshot): Boolean {
        if (replaced.isEmpty() || spotifyRemotePlayer.starting) return false
        if (activeBackend() != PlaybackBackend.SPOTIFY_REMOTE || !snapshot.isPlaying) return false
        val playing = snapshot.currentTrack?.id ?: return false
        if (playing == replacedDuring || snapshot.currentIndex in snapshot.userQueued) return false
        val gone = replaced[playing]
        val target = when {
            gone != null -> snapshot.queue.indices.filter { it !in snapshot.userQueued && snapshot.queue[it].id == gone.id }
                .let { places -> places.firstOrNull { it > snapshot.currentIndex } ?: places.firstOrNull() }
            snapshot.foreignIndex >= 0 -> null
            // Heard from its beginning (not Yoin back on screen in the middle of it).
            snapshot.positionMs > REPLACE_WITHIN_MS -> {
                replacedDuring = playing
                null
            }
            else -> snapshot.currentIndex
        } ?: return false
        return restartReplaced(target)
    }

    fun skipToQueueItem(index: Int, currentPlayMode: PlayMode) {
        val restart = spotifyRemotePlayer.restartAt(index)
        if (restart == null) {
            spotifyRemotePlayer.skipToQueueItem(index)
            return
        }
        restart(restart, currentPlayMode)
    }

    private fun restart(restart: SpotifyRestart, currentPlayMode: PlayMode) {
        forgetReplacements()
        val source = spotifySource
        if (source == null) {
            spotifyRemotePlayer.playQueue(restart.tracks, restart.startIndex, queued = restart.queued)
            return
        }
        val activityContext = currentActivityContext()
        val startShuffled = spotifyQueueShuffled || restart.byUri
        spotifyRemotePlayer.playQueue(
            tracks = restart.tracks,
            startIndex = restart.startIndex,
            startContextPlayback = buildSpotifyStartFn(
                source = source,
                activityContext = activityContext,
                tracks = restart.tracks,
                startIndex = restart.startIndex,
                shuffled = startShuffled,
            ),
            remoteContextStart = buildSpotifyRemoteContextFn(
                source = source,
                activityContext = activityContext,
                tracks = restart.tracks,
                startIndex = restart.startIndex,
                shuffled = startShuffled,
            ),
            playMode = currentPlayMode,
            queued = restart.queued,
        )
    }

    fun publishRemoteState(snapshot: SpotifyRemoteSnapshot) {
        if (snapshot.connectionPhase == ConnectionPhase.Idle || snapshot.connectionPhase == ConnectionPhase.Error) {
            spotifyContextSync.onDisconnected()
            spotifyReportGraceJob?.cancel()
            spotifyReportGraceJob = null
        }
        if (activeBackend() != PlaybackBackend.SPOTIFY_REMOTE && !pendingSpotifyHandoff) {
            val canAdoptWarmConnect = activeBackend() == PlaybackBackend.NONE &&
                snapshot.observedPlayerState &&
                snapshot.currentTrack != null &&
                snapshot.connectionPhase == ConnectionPhase.Ready &&
                repository.currentProviderId() == MediaId.PROVIDER_SPOTIFY
            if (!canAdoptWarmConnect) return
            setActiveBackend(PlaybackBackend.SPOTIFY_REMOTE)
            setActivityContext(deriveSpotifyActivityContext(lastSpotifyContext) ?: ActivityContext.None)
            spotifyContextSync.followSpotify()
        }
        if (snapshot.connectionPhase == ConnectionPhase.Ready && snapshot.observedPlayerState && handReplacementsOver(snapshot)) return
        if (snapshot.observedPlayerState) {
            onAnchorSpotifyPosition(snapshot.positionMs)
        }
        val previous = currentPlaybackState()
        val next = PlaybackState(
            currentTrack = snapshot.currentTrack,
            pendingTrack = snapshot.pendingTrack,
            isPlaying = snapshot.isPlaying,
            position = snapshot.positionMs,
            duration = snapshot.durationMs,
            bufferedPosition = snapshot.durationMs.takeIf { it > 0L } ?: snapshot.positionMs,
            queue = snapshot.queue,
            currentIndex = snapshot.currentIndex,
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
                    clearHandoffFlags()
                    onDisconnectLocalController(false)
                    setActiveBackend(PlaybackBackend.SPOTIFY_REMOTE)
                }
                if (activeBackend() == PlaybackBackend.SPOTIFY_REMOTE && snapshot.observedPlayerState) {
                    spotifyContextSync.onPlayerState(
                        current = currentActivityContext(),
                        track = snapshot.currentTrack,
                        queue = snapshot.yoinQueue,
                    )?.let(setActivityContext)
                    awaitSpotifyReportIfAsked()
                    followSpotifyQueueIfMovedOn()
                }
                onPublishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
                if (activeBackend() == PlaybackBackend.SPOTIFY_REMOTE && snapshot.observedPlayerState) {
                    savedStateRefresher.onPlayerState(snapshot.currentTrack)
                }
            }

            ConnectionPhase.Error -> {
                if (pendingSpotifyHandoff && preserveLocalUiDuringSpotifyHandoff && hasLocalController()) {
                    clearHandoffFlags()
                    setActiveBackend(PlaybackBackend.LOCAL)
                    maybeEmitConnectFailure(previous, next)
                    onSyncLocalState()
                    return
                }
                clearHandoffFlags()
                onPublishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
            }

            ConnectionPhase.Connecting -> {
                if (pendingSpotifyHandoff && preserveLocalUiDuringSpotifyHandoff && hasLocalController()) {
                    return
                }
                onPublishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
            }

            ConnectionPhase.Idle -> {
                onPublishPlaybackState(next)
                maybeEmitConnectFailure(previous, next)
            }
        }
    }

    fun onSpotifyPlayerContext(playerContext: SpotifyPlaybackContext?) {
        Log.d(TAG, "Spotify player context: uri=${playerContext?.uri} title=${playerContext?.title}")
        lastSpotifyContext = playerContext
        // What Spotify plays (read from the subscription it already reports on): a radio shows on Made For You.
        SpotifyContentBridge.onPlayingContext(playerContext?.uri, playerContext?.title)
        spotifyContextSync.onReported(currentActivityContext(), playerContext)
            ?.let(setActivityContext)
        awaitSpotifyReportIfAsked()
        followSpotifyQueueIfMovedOn()
        if (activeBackend() == PlaybackBackend.SPOTIFY_REMOTE) {
            onRecordPlayIfDue(currentPlaybackState())
        }
    }

    /** Debug library-state probe over App Remote without disturbing playback or queue state. */
    suspend fun probeSpotifyLibraryStates(
        uris: List<String>,
        connectTimeoutMs: Long,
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
                    error = state.exceptionOrNull(),
                )
            }
            SpotifyLibraryStateProbe(connection, connectMs, readings, account)
        }
        return run.value.copy(left = run.left)
    }

    private fun maybeEmitConnectFailure(previous: PlaybackState, next: PlaybackState) {
        if (next.connectionPhase != ConnectionPhase.Error) return
        val failure = next.connectionFailure ?: return
        val sameAsBefore = previous.connectionPhase == ConnectionPhase.Error &&
            previous.connectionFailure == failure
        if (sameAsBefore) return
        val message = next.connectionErrorMessage ?: failure.userMessage(context.resources)
        val reason = when (failure) {
            SpotifyConnectFailure.NoClientId -> "no_client_id"
            SpotifyConnectFailure.SpotifyAppMissing -> "app_missing"
            SpotifyConnectFailure.PremiumRequired -> "premium_required"
            SpotifyConnectFailure.SpotifyAsleep -> "asleep"
            is SpotifyConnectFailure.AuthFailure -> "auth"
            is SpotifyConnectFailure.TransportFailure -> "transport"
        }
        PlayTrace.log("spotify connect failed $reason")
        onEmitEvent(PlaybackEvent.SpotifyConnectError(failure = failure, message = message))
    }

    private fun emitSpotifyActionRequired(failure: SpotifyConnectFailure, message: String) {
        onEmitEvent(PlaybackEvent.SpotifyActionRequired(failure = failure, message = message))
    }

    private fun followSpotifyQueueIfMovedOn() {
        if (activeBackend() == PlaybackBackend.SPOTIFY_REMOTE && spotifyContextSync.followingSpotify) {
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
            spotifyContextSync.onReportOverdue(currentActivityContext())
                ?.let(setActivityContext)
            followSpotifyQueueIfMovedOn()
            if (activeBackend() == PlaybackBackend.SPOTIFY_REMOTE) {
                onRecordPlayIfDue(currentPlaybackState())
            }
        }
    }

    private fun buildSpotifyStartFn(
        source: MusicSource,
        activityContext: ActivityContext,
        tracks: List<Track>,
        startIndex: Int,
        shuffled: Boolean,
    ): (suspend (deviceId: String?) -> Unit)? {
        val spotify = source as? SpotifyMusicSource ?: return null
        val attempts = spotifyStartAttempts(
            activityContext = activityContext,
            tracks = tracks,
            startIndex = startIndex,
            shuffled = shuffled,
            playlistOffset = { id, index ->
                tracks.getOrNull(index)?.let { spotify.resolvePlaylistContextOffset(id, index, it.id) }
            },
        )
        if (attempts.isEmpty()) return null
        return { target ->
            val lookUp = suspend {
                runSuspendCatching { spotify.localDeviceId(localDeviceNames()) }.getOrNull()
            }
            // Retry local device lookup once in case a newly woken Spotify app hasn't registered yet.
            val deviceId = target ?: lookUp() ?: run {
                delay(SPOTIFY_DEVICE_LOOKUP_RETRY_MS)
                lookUp()
            }
            check(deviceId != null) { "This device is not in Spotify Connect; use local App Remote playback" }
            var failure: Throwable? = null
            val started = attempts.any { attempt ->
                runSuspendCatching { spotify.start(attempt, deviceId) }
                    .onFailure { error ->
                        Log.w(TAG, "Spotify start $attempt failed: ${error.javaClass.simpleName}: ${error.message}")
                        PlayTrace.log(
                            "spotify start $attempt failed ${error.javaClass.simpleName}: " +
                                PlayTrace.maskHosts(error.message),
                        )
                        failure = error
                    }
                    .isSuccess
            }
            if (!started) throw failure ?: IllegalStateException("No Spotify start succeeded")
            PlayTrace.log("spotify start sent ${if (target != null) "to the playing device" else "here"}")
        }
    }

    private fun buildSpotifyRemoteContextFn(
        source: MusicSource,
        activityContext: ActivityContext,
        tracks: List<Track>,
        startIndex: Int,
        shuffled: Boolean,
    ): (suspend () -> SpotifyRemoteContextStart?)? {
        val spotify = source as? SpotifyMusicSource ?: return null
        val remoteCtx = spotifyStartAttempts(
            activityContext = activityContext,
            tracks = tracks,
            startIndex = startIndex,
            shuffled = shuffled,
            playlistOffset = { id, index ->
                tracks.getOrNull(index)?.let { spotify.resolvePlaylistContextOffset(id, index, it.id) }
            },
        ).remoteContext() ?: return null
        return { remoteCtx.remoteStart(spotify::contextIndexOf) }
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

    private fun localDeviceNames(): List<String> = listOfNotNull(
        runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull(),
        Build.MODEL,
    )

    private suspend fun appRemoteLibraryState(uri: String): Boolean? {
        val perf = YoinPerf.begin("favorite.check")
        val state = spotifyRemotePlayer.libraryState(uri)
        YoinPerf.end(
            perf,
            "src" to "appRemote",
            "ok" to state.isSuccess,
            "err" to state.exceptionOrNull()?.javaClass?.simpleName,
        )
        return state.getOrNull()?.isAdded
    }

    private suspend fun probedAccount(): String = repository.currentProviderId() ?: when {
        repository.currentProfileId() == null -> SpotifyLibraryStateProbe.ACCOUNT_NONE
        repository.activeSourceSettled.first() -> SpotifyLibraryStateProbe.ACCOUNT_UNAVAILABLE
        else -> SpotifyLibraryStateProbe.ACCOUNT_BUILDING
    }

    private companion object {
        const val TAG = "PlaybackManager"
        const val SPOTIFY_DEVICE_LOOKUP_RETRY_MS = 1_500L
        const val SPOTIFY_SOURCE_WAIT_MS = 2_000L

        /** How far into a song it may still start over for a changed list without being heard as a jump. */
        const val REPLACE_WITHIN_MS = 3_000L
    }
}

/** Result of the debug App Remote library-state probe. */
internal data class SpotifyLibraryStateProbe(
    val connection: SpotifyAppRemotePlayer.ProbeConnection,
    val connectMs: Long,
    val readings: List<SpotifyLibraryStateReading>,
    val account: String = ACCOUNT_NONE,
    val left: SpotifyAppRemotePlayer.ProbeLeft? = null,
) {
    /** Human-readable diagnostic lines describing how the probe connected and finished. */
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
                "no Spotify client id configured: set one in Settings › Spotify (one for the app, not per account)",
            )
            SpotifyAppRemotePlayer.ProbeConnection.NoHost ->
                add("App Remote did not connect: open Yoin (an Activity must be started) and retry")
            SpotifyAppRemotePlayer.ProbeConnection.TimedOut ->
                add("App Remote did not connect within ${connectTimeoutMs / 1_000} s: open Spotify and retry")
        }
        when (left) {
            SpotifyAppRemotePlayer.ProbeLeft.Closed -> add("App Remote was opened for the probe alone: closed after it")
            SpotifyAppRemotePlayer.ProbeLeft.Kept -> add(
                "App Remote was opened for the probe and kept: the account's warm-up or a play wanted it meanwhile",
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

/** One App Remote `getLibraryState` read: its result flags, elapsed time, or failure. */
internal data class SpotifyLibraryStateReading(
    val uri: String,
    val isAdded: Boolean?,
    val canAdd: Boolean?,
    val elapsedMs: Long,
    val error: Throwable?,
)
