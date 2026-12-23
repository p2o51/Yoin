package com.gpo.yoin.player.blend

import android.util.Log
import androidx.media3.common.MediaItem
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.PlayTrace
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.player.QueueEdit
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Production cross-source Blend playback coordinator.
 *
 * Uses PR #72's epoch/cancellation (`MixedPlaylistEpoch`), serialized command mutex, and
 * confirmed quiesce barriers to transition seamlessly between Apple Music (MusicKit) and
 * Subsonic/Navidrome (ExoPlayer) without ever mutating `activeProfileId`.
 */
class BlendPlaybackCoordinator internal constructor(
    private val driver: BlendBackendDriver,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    random: Random = Random.Default,
    /** What the player says when nothing in the Blend can play, in the app's language. */
    private val noPlayableMessage: () -> String = { "No playable songs" },
) {
    internal interface StateListener {
        fun onBlendStatePublished(state: PlaybackState)
        fun onBlendActivityContext(context: ActivityContext)
        fun onBlendRepeatTransition()
        fun onBlendIdleReset()
    }

    private val queue = BlendQueueStateMachine(random = random)
    private val epochs = MixedPlaylistEpoch()
    private val operations = Mutex()

    private var listener: StateListener? = null
    private var commandJob: Job? = null
    private var activeTicket: MixedPlaylistTicket? = null

    private var activeBlendId: String? = null
    private var activeBlendName: String? = null
    private var activeBlendCoverArtId: String? = null

    private var wantsPlay = false
    private var transitioning = false
    private var completed = false
    private var needsFullBarrier = true
    private var failureMessage: String? = null

    private val resolvedMediaItems = linkedMapOf<String, MediaItem>()
    private val resolvedCoverUrls = linkedMapOf<MediaId, String>()

    init {
        driver.setCallbacks(
            onBackendChanged = ::onBackendChanged,
            onExternalCommand = ::onExternalCommand,
        )
    }

    internal fun attachListener(listener: StateListener) {
        this.listener = listener
    }

    val isActive: Boolean
        get() = activeBlendId != null && queue.entries.isNotEmpty()

    fun currentActivityContext(): ActivityContext {
        val id = activeBlendId ?: return ActivityContext.None
        val name = activeBlendName ?: return ActivityContext.None
        return ActivityContext.Blend(blendId = id, blendName = name, coverArtId = activeBlendCoverArtId)
    }

    fun livePositionMs(): Long = driver.currentStatus().positionMs.coerceAtLeast(0L)

    fun liveBufferedPositionMs(): Long = driver.currentStatus().bufferedPositionMs.coerceAtLeast(0L)

    fun startBlend(
        blendId: String,
        blendName: String,
        coverArtId: String?,
        entries: List<BlendQueueEntry>,
        startIndex: Int = 0,
        shuffled: Boolean = false,
        preferredPlayMode: PlayMode = PlayMode.RepeatAll,
        explicitStart: Boolean = true,
        startPaused: Boolean = false,
    ) {
        if (entries.isEmpty()) return
        activeBlendId = blendId
        activeBlendName = blendName
        activeBlendCoverArtId = coverArtId
        resolvedMediaItems.clear()
        resolvedCoverUrls.clear()
        completed = false
        failureMessage = null
        val targetIndex = queue.start(
            entries = entries,
            startIndex = startIndex,
            shuffled = shuffled,
            preferredPlayMode = preferredPlayMode,
            explicitStart = explicitStart,
        )
        if (targetIndex < 0) return
        listener?.onBlendActivityContext(
            ActivityContext.Blend(blendId = blendId, blendName = blendName, coverArtId = coverArtId),
        )
        val targetEntry = entries[targetIndex]
        launchOperation("blend_start", targetEntry.entryId, playIntent = !startPaused) { ticket ->
            driver.ensureConnected()
            ensureTicket(ticket)
            startEntryWithFallback(ticket, targetIndex, play = !startPaused, positionMs = 0L)
        }
    }

    fun pause() {
        if (!isActive) return
        val entryId = currentEntryId()
        launchOperation("blend_pause", entryId, playIntent = false) {
            driver.pause()
        }
    }

    fun resume() {
        if (!isActive) return
        val entryId = currentEntryId()
        launchOperation("blend_resume", entryId, playIntent = true) { ticket ->
            driver.ensureConnected()
            ensureTicket(ticket)
            val status = driver.currentStatus()
            if (needsFullBarrier || completed || status.isEnded) {
                val restartIndex = queue.currentIndex.coerceIn(queue.entries.indices)
                startEntryWithFallback(ticket, restartIndex, play = true, positionMs = 0L)
            } else {
                driver.resume { epochs.isCurrent(ticket) }
                ensureTicket(ticket)
                activeTicket = ticket
                epochs.arm(ticket)
            }
        }
    }

    fun skipNext() {
        if (!isActive) return
        val next = queue.nextIndex(manual = true, commit = false) ?: return
        val entry = queue.entries[next]
        val play = wantsPlay
        launchOperation("blend_next", entry.entryId, playIntent = play) { ticket ->
            driver.ensureConnected()
            ensureTicket(ticket)
            queue.skipTo(next)
            startEntryWithFallback(ticket, next, play = play, positionMs = 0L)
        }
    }

    fun skipPrevious() {
        if (!isActive) return
        when (val action = queue.previousAction(livePositionMs(), commit = false)) {
            BlendQueueStateMachine.PreviousAction.RestartCurrent -> seekTo(0L)
            is BlendQueueStateMachine.PreviousAction.SkipTo -> {
                val entry = queue.entries[action.index]
                val play = wantsPlay
                launchOperation("blend_previous", entry.entryId, playIntent = play) { ticket ->
                    driver.ensureConnected()
                    ensureTicket(ticket)
                    queue.skipTo(action.index)
                    startEntryWithFallback(ticket, action.index, play = play, positionMs = 0L)
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        if (!isActive) return
        val clamped = positionMs.coerceAtLeast(0L)
        val entryId = currentEntryId()
        val play = wantsPlay
        launchOperation("blend_seek", entryId, playIntent = play) { ticket ->
            driver.seekTo(clamped)
            ensureTicket(ticket)
            activeTicket = ticket
            if (play) epochs.arm(ticket)
        }
    }

    fun skipToQueueItem(index: Int) {
        if (!isActive || index !in queue.entries.indices) return
        val entry = queue.entries[index]
        val play = wantsPlay
        launchOperation("blend_skip_to", entry.entryId, playIntent = play) { ticket ->
            driver.ensureConnected()
            ensureTicket(ticket)
            queue.skipTo(index)
            startEntryWithFallback(ticket, index, play = play, positionMs = 0L)
        }
    }

    fun setRepeatMode(repeatMode: Int) {
        queue.setRepeatMode(repeatMode)
        publishCurrentState()
    }

    fun setPlayMode(mode: PlayMode) {
        queue.setPlayMode(mode)
        publishCurrentState()
    }

    fun clearQueue() {
        stop(resetIdle = true)
    }

    /**
     * Stops Blend playback, quiescing both ExoPlayer and MusicKit before releasing the session.
     * Safe to call when switching to normal single-profile playback or on disconnect.
     */
    fun stop(resetIdle: Boolean = false) {
        val wasActive = isActive || activeBlendId != null || transitioning
        val ticket = epochs.begin("blend_stop")
        commandJob?.cancel(CancellationException("Blend playback stopped"))
        activeBlendId = null
        activeBlendName = null
        activeBlendCoverArtId = null
        wantsPlay = false
        transitioning = false
        completed = false
        failureMessage = null
        needsFullBarrier = true
        activeTicket = null
        queue.clear()
        resolvedMediaItems.clear()
        resolvedCoverUrls.clear()
        if (resetIdle) {
            listener?.onBlendActivityContext(ActivityContext.None)
            listener?.onBlendIdleReset()
        }
        if (!wasActive) return
        commandJob = scope.launch {
            operations.withLock {
                withContext(NonCancellable) {
                    runCatching {
                        driver.stopAndQuiesce("blend_stop")
                        driver.syncMirror(
                            entries = emptyList(),
                            currentIndex = -1,
                            playMode = queue.playMode,
                            wantsPlay = false,
                            transitioning = false,
                            completed = false,
                            failureMessage = null,
                            resolvedMediaItems = emptyMap(),
                        )
                        driver.releaseSession()
                    }.onFailure { error ->
                        Log.w(TAG, "Blend stop cleanup failed for epoch ${ticket.queueEpoch}", error)
                    }
                }
            }
        }
    }

    private suspend fun startEntryWithFallback(
        ticket: MixedPlaylistTicket,
        initialIndex: Int,
        play: Boolean,
        positionMs: Long,
    ) {
        var candidateIndex: Int? = initialIndex
        var attempts = 0
        val maxAttempts = queue.entries.size.coerceAtLeast(1)
        while (candidateIndex != null && attempts < maxAttempts) {
            ensureTicket(ticket)
            attempts++
            val entry = queue.entries[candidateIndex]
            queue.skipTo(candidateIndex)
            val resolved = runCatching { driver.resolveEntry(entry) }.getOrNull()
            ensureTicket(ticket)
            if (resolved == null) {
                PlayTrace.log("blend skip unavailable ${entry.provider} ${entry.track.id.rawId}")
                queue.markUnavailable(entry.entryId)
                candidateIndex = queue.findNextAvailableAfterFailure(candidateIndex)
                continue
            }
            resolvedMediaItems[entry.entryId] = resolved.mediaItem
            resolved.coverUrl?.let { url -> resolvedCoverUrls[entry.track.id] = url }
            completed = false
            failureMessage = null
            activeTicket = ticket
            syncMirror()
            publishCurrentState()

            driver.startEntry(
                resolved = resolved,
                play = play,
                positionMs = positionMs,
                isTicketCurrent = { epochs.isCurrent(ticket) },
            )
            ensureTicket(ticket)
            needsFullBarrier = false
            if (play) epochs.arm(ticket)
            return
        }
        // No playable entries remained in the Blend.
        driver.stopAndQuiesce("blend_all_unavailable")
        needsFullBarrier = true
        wantsPlay = false
        failureMessage = noPlayableMessage()
    }

    private fun launchOperation(
        name: String,
        targetEntryId: String,
        playIntent: Boolean,
        action: suspend (MixedPlaylistTicket) -> Unit,
    ) {
        val ticket = epochs.begin(targetEntryId)
        commandJob?.cancel(CancellationException("Superseded blend command: $name"))
        wantsPlay = playIntent
        transitioning = true
        failureMessage = null
        syncMirror()
        publishCurrentState()
        commandJob = scope.launch {
            operations.withLock {
                try {
                    ensureTicket(ticket)
                    action(ticket)
                    ensureTicket(ticket)
                    transitioning = false
                    syncMirror()
                    publishCurrentState()
                } catch (timeout: TimeoutCancellationException) {
                    handleFailure(ticket, name, "Playback timed out")
                } catch (cancelled: CancellationException) {
                    needsFullBarrier = true
                    withContext(NonCancellable) {
                        runCatching { driver.stopAndQuiesce("blend_cancel_cleanup") }
                    }
                    throw cancelled
                } catch (error: Exception) {
                    handleFailure(ticket, name, error.message ?: error.javaClass.simpleName)
                }
            }
        }
    }

    private suspend fun handleFailure(ticket: MixedPlaylistTicket, name: String, message: String) {
        needsFullBarrier = true
        withContext(NonCancellable) {
            runCatching { driver.stopAndQuiesce("blend_failure_cleanup") }
        }
        if (epochs.isCurrent(ticket)) {
            wantsPlay = false
            transitioning = false
            failureMessage = message
            PlayTrace.log("blend failed $name: $message")
            syncMirror()
            publishCurrentState()
        }
    }

    private fun onBackendChanged() {
        if (!isActive) return
        val status = driver.currentStatus()
        syncMirror()
        publishCurrentState()

        if (!transitioning && wantsPlay && status.errorMessage != null) {
            val failedEntry = queue.currentEntry()
            if (failedEntry != null) {
                queue.markUnavailable(failedEntry.entryId)
                val next = queue.findNextAvailableAfterFailure(queue.currentIndex)
                if (next != null) {
                    val nextEntry = queue.entries[next]
                    launchOperation("blend_error_skip", nextEntry.entryId, playIntent = true) { ticket ->
                        startEntryWithFallback(ticket, next, play = true, positionMs = 0L)
                    }
                    return
                }
            }
            launchOperation("blend_backend_error", currentEntryId(), playIntent = false) {
                driver.stopAndQuiesce("blend_backend_error")
                needsFullBarrier = true
                failureMessage = status.errorMessage
            }
            return
        }

        val ticket = activeTicket ?: return
        if (transitioning || !wantsPlay || !status.isEnded) return
        if (!epochs.claimNaturalEnd(ticket)) return

        scope.launch {
            delay(1)
            if (!epochs.isCurrent(ticket) || !wantsPlay || transitioning || !isActive) return@launch
            val next = queue.nextIndex(manual = false, commit = false)
            if (next == null) {
                launchOperation("blend_complete", currentEntryId(), playIntent = false) {
                    driver.stopAndQuiesce("blend_queue_complete")
                    completed = true
                    needsFullBarrier = true
                }
            } else {
                val isRepeatOne = next == queue.currentIndex && queue.playMode.repeatOne
                if (isRepeatOne) listener?.onBlendRepeatTransition()
                val nextEntry = queue.entries[next]
                Log.i(
                    TAG,
                    "Natural end handoff from index=${queue.currentIndex} to index=$next " +
                        "provider=${nextEntry.provider} title=${nextEntry.track.title}",
                )
                launchOperation("blend_natural_next", nextEntry.entryId, playIntent = true) { nextTicket ->
                    queue.skipTo(next)
                    startEntryWithFallback(nextTicket, next, play = true, positionMs = 0L)
                }
            }
        }
    }

    private fun onExternalCommand(command: BlendTransportCommand) {
        when (command) {
            BlendTransportCommand.Play -> resume()
            BlendTransportCommand.Pause -> pause()
            BlendTransportCommand.Stop -> stop(resetIdle = true)
            BlendTransportCommand.Next -> skipNext()
            BlendTransportCommand.Previous -> skipPrevious()
            is BlendTransportCommand.Seek -> {
                if (command.index in queue.entries.indices && command.index != queue.currentIndex) {
                    skipToQueueItem(command.index)
                } else {
                    seekTo(command.positionMs)
                }
            }
            is BlendTransportCommand.SetRepeatMode -> setRepeatMode(command.repeatMode)
            is BlendTransportCommand.SetShuffleMode -> setPlayMode(queue.playMode.withShuffle(command.shuffle))
        }
    }

    private fun syncMirror() {
        driver.syncMirror(
            entries = queue.entries,
            currentIndex = queue.currentIndex,
            playMode = queue.playMode,
            wantsPlay = wantsPlay,
            transitioning = transitioning,
            completed = completed,
            failureMessage = failureMessage,
            resolvedMediaItems = resolvedMediaItems,
        )
    }

    private fun publishCurrentState() {
        val current = queue.currentEntry()
        if (current == null || !isActive) return
        val status = driver.currentStatus()
        val durationMs = status.durationMs.takeIf { it > 0L }
            ?: current.track.durationSec?.times(1_000L)
            ?: 0L
        val phase = when {
            failureMessage != null -> ConnectionPhase.Error
            transitioning || status.isBuffering -> ConnectionPhase.Connecting
            else -> ConnectionPhase.Ready
        }
        val state = PlaybackState(
            currentTrack = current.track,
            pendingTrack = if (transitioning) current.track else null,
            isPlaying = !transitioning && status.isPlaying,
            position = if (transitioning) 0L else status.positionMs.coerceAtLeast(0L),
            duration = durationMs,
            bufferedPosition = if (transitioning) 0L else status.bufferedPositionMs.coerceAtLeast(0L),
            queue = queue.entries.map { it.track },
            currentIndex = queue.currentIndex,
            queueEntryIds = queue.entries.map { it.entryId },
            userQueued = emptySet(),
            upcoming = queue.upcomingIndices(),
            queueEdit = QueueEdit.None,
            nextTrack = queue.nextTrack(),
            repeatMode = queue.playMode.repeatMode,
            shuffleEnabled = queue.playMode.shuffle,
            audioSessionId = status.audioSessionId,
            connectionPhase = phase,
            connectionErrorMessage = failureMessage,
            playWhenReady = wantsPlay && !completed && failureMessage == null,
            currentTrackProfileId = current.profileId,
            trackCoverUrls = resolvedCoverUrls.toMap(),
        )
        listener?.onBlendStatePublished(state)
    }

    private suspend fun ensureTicket(ticket: MixedPlaylistTicket) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (!epochs.isCurrent(ticket)) throw CancellationException("Stale blend playback epoch")
    }

    private fun currentEntryId(): String = queue.currentEntry()?.entryId ?: "unconfigured"

    private companion object {
        const val TAG = "BlendPlaybackCoordinator"
    }
}
