package com.gpo.yoin.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.MoreExecutors
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.applemusic.AppleMusicSource
import com.gpo.yoin.player.applemusic.AppleMusicPlaybackService
import com.gpo.yoin.player.dlna.DlnaManager
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Manages the Media3 [MediaController] lifecycle (Subsonic ExoPlayer and Apple Music MusicKit
 * services), command queueing before connection, cached queue snapshots, and local queue mutations.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class Media3QueueController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val castManager: CastManager?,
    private val dlnaManager: DlnaManager?,
    private val activeBackend: () -> PlaybackBackend,
    private val currentState: () -> PlaybackState,
    private val updateState: ((PlaybackState) -> PlaybackState) -> Unit,
    private val onPublishPlaybackState: (PlaybackState) -> Unit,
    private val onStartPositionUpdates: () -> Unit,
    private val onStopPositionUpdates: () -> Unit,
    private val onRepeatTransition: () -> Unit,
    private val onResetIdleState: () -> Unit,
) {
    var controller: MediaController? = null
        private set

    private var controllerUsesMusicKit: Boolean = false

    var requestedMedia3Source: MusicSource? = null
        private set

    private var connectJob: Job? = null
    private val pendingCommands = mutableListOf<(MediaController) -> Unit>()

    /** Cached snapshot of the local player's queue, rebuilt only when the timeline changes. */
    private class LocalQueue(
        val player: Player,
        val tracks: List<Track>,
        val entryIds: List<String>,
        val userQueued: Set<Int>,
    )

    private var localQueue: LocalQueue? = null

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            PlayTrace.log(
                "player error ${error.errorCodeName}: ${PlayTrace.maskHosts(error.message)} " +
                    "cause=${error.cause?.javaClass?.simpleName}",
            )
            syncState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncState()
            if (isPlaying) onStartPositionUpdates() else onStopPositionUpdates()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncState()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            syncState()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            syncState()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) onRepeatTransition()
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

    internal fun attachControllerForTest(testController: MediaController, usesMusicKit: Boolean = false) {
        controller = testController
        controllerUsesMusicKit = usesMusicKit
        localQueue = null
    }

    suspend fun connect() {
        if (isDelegatedBackend()) return
        if (controller != null) return
        connectInBackground()
        connectJob?.join()
    }

    fun connectInBackground() {
        if (isDelegatedBackend()) return
        if (controller != null || connectJob?.isActive == true) return
        updateState { state ->
            state.copy(
                connectionPhase = ConnectionPhase.Connecting,
                connectionErrorMessage = null,
            )
        }
        connectJob = scope.launch {
            try {
                val built = buildController()
                if (isDelegatedBackend()) {
                    built.release()
                    return@launch
                }
                controller = built
                built.addListener(playerListener)
                castManager?.setLocalPlayerProvider {
                    if (controllerUsesMusicKit || dlnaManager?.connectedDevice?.value != null) null else controller
                }
                syncState()
                onStartPositionUpdates()
                flushPendingCommands(built)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                pendingCommands.clear()
                updateState { state ->
                    state.copy(
                        connectionPhase = ConnectionPhase.Error,
                        connectionErrorMessage = error.message ?: context.getString(R.string.player_init_failed),
                    )
                }
            } finally {
                if (connectJob === coroutineContext[Job]) connectJob = null
            }
        }
    }

    fun selectMedia3Source(source: MusicSource) {
        requestedMedia3Source = source
        val usesMusicKit = source.id == MediaId.PROVIDER_APPLE_MUSIC
        if ((controller != null || connectJob?.isActive == true) && controllerUsesMusicKit != usesMusicKit) {
            controller?.stop()
            disconnectLocalController(resetState = true)
        }
    }

    fun playDirectItems(
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
        startPaused: Boolean,
        playMode: PlayMode,
    ) {
        executeOrQueue { player ->
            player.setMediaItems(items, startIndex, startPositionMs.coerceAtLeast(0L))
            // Pause before prepare so a paused handoff does not resume on an already-playing controller.
            if (startPaused) player.pause()
            player.prepare()
            if (!startPaused) player.play()
            player.applyPlayMode(playMode)
        }
    }

    fun playMusicKitItems(
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
        startPaused: Boolean,
        playMode: PlayMode,
    ) {
        executeOrQueue { player ->
            player.setMediaItems(items, startIndex, startPositionMs.coerceAtLeast(0L))
            player.playWhenReady = !startPaused
            player.prepare()
            player.applyPlayMode(playMode)
        }
    }

    fun pause() = executeOrQueue { it.pause() }

    fun resume() = executeOrQueue { it.play() }

    fun skipNext() = executeOrQueue { player ->
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        }
    }

    fun skipPrevious() = executeOrQueue { player ->
        // Past maxSeekToPreviousPosition (3 s), seeks to start of current track; otherwise skips back.
        player.seekToPrevious()
    }

    fun seekTo(positionMs: Long) = executeOrQueue { it.seekTo(positionMs) }

    fun setRepeatMode(mode: Int) = executeOrQueue { it.repeatMode = mode }

    fun switchPlayMode(mode: PlayMode) = executeOrQueue { it.switchPlayMode(mode) }

    fun addItemsToQueue(items: List<MediaItem>, next: Boolean) = executeOrQueue { player ->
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

    fun moveQueueItem(from: Int, to: Int) = executeOrQueue { player ->
        if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount) {
            player.moveMediaItem(from, to)
        }
    }

    fun removeQueueItem(index: Int, entryId: String? = null, songId: String? = null) = executeOrQueue { player ->
        val at = if (entryId == null) index else player.queueIndexOf(index, entryId, songId)
        if (at in 0 until player.mediaItemCount && at != player.currentMediaItemIndex) {
            player.removeMediaItem(at)
        }
    }

    /**
     * Where [entryId] is now, looked for at [index] first; -1 once it has left. An entry without an id of its own
     * is known by its place alone ("i3"), so there the song has to be [songId] too.
     */
    private fun Player.queueIndexOf(index: Int, entryId: String, songId: String?): Int {
        fun matches(i: Int): Boolean {
            val item = getMediaItemAt(i)
            if (item.queueEntryId(i) != entryId) return false
            return entryId != "i$i" || songId == null || item.toTrack().id.toString() == songId
        }
        val indices = 0 until mediaItemCount
        return if (index in indices && matches(index)) index else indices.firstOrNull(::matches) ?: -1
    }

    /** See [replaceInQueue]; on the Cast device too while one plays this queue. */
    fun replaceInQueue(old: MediaId, item: () -> MediaItem) = executeOrQueue { player ->
        player.replaceInQueue(old, restarts = controllerUsesMusicKit, item = item)
        castManager?.editCastQueue { it.replaceInQueue(old, restarts = true, item = item) }
    }

    fun clearUserQueue() = executeOrQueue { player ->
        for (i in player.mediaItemCount - 1 downTo 0) {
            if (i != player.currentMediaItemIndex && player.getMediaItemAt(i).isUserQueued()) {
                player.removeMediaItem(i)
            }
        }
    }

    fun clearQueue() = executeOrQueue { it.clearMediaItems() }

    /** Plays the entry last seen at [index]; [onFound] runs first, and only when the queue still has it. */
    fun skipToQueueItem(
        index: Int,
        entryId: String? = null,
        songId: String? = null,
        onFound: () -> Unit = {},
    ) = executeOrQueue { player ->
        val at = if (entryId == null) {
            index
        } else {
            // The player itself: its list is newer than the last published state.
            queuePlaceOf(
                size = player.mediaItemCount,
                index = index,
                entryId = entryId,
                songId = songId,
                entryIdAt = { player.getMediaItemAt(it).queueEntryId(it) },
                songIdAt = { player.getMediaItemAt(it).toTrack().id.toString() },
            )
        }
        if (at in 0 until player.mediaItemCount) {
            onFound()
            player.seekToDefaultPosition(at)
        }
    }

    fun executeOrQueue(command: (MediaController) -> Unit) {
        val player = controller
        if (player != null) {
            command(player)
        } else {
            pendingCommands += command
            connectInBackground()
        }
    }

    fun disconnectLocalController(resetState: Boolean) {
        pendingCommands.clear()
        connectJob?.cancel()
        connectJob = null
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        localQueue = null
        if (resetState) {
            onStopPositionUpdates()
            onResetIdleState()
        }
    }

    /** Tears down the local controller and stops Apple Music playback service on account disconnect. */
    fun stopAndDisconnect() {
        requestedMedia3Source = null
        pendingCommands.clear()
        connectJob?.cancel()
        connectJob = null
        controller?.stop()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        localQueue = null
        context.stopService(Intent(context, AppleMusicPlaybackService::class.java))
    }

    fun syncState() {
        if (isDelegatedBackend()) return
        val player = controller ?: return
        val local = localQueueOf(player)
        val queue = local.tracks
        val currentIndex = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem?.toTrack()
        val stateBefore = currentState()
        val resolved = when {
            currentItem != null -> currentItem
            currentIndex in queue.indices -> queue[currentIndex]
            player.mediaItemCount == 0 -> null
            else -> stateBefore.currentTrack
        }
        onPublishPlaybackState(
            PlaybackState(
                currentTrack = resolved,
                pendingTrack = null,
                isPlaying = player.isPlaying,
                position = player.currentPosition.coerceAtLeast(0L),
                duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    ?: resolved?.durationSec?.times(1_000L)
                    ?: 0L,
                bufferedPosition = player.bufferedPosition.coerceAtLeast(0L),
                queue = queue,
                currentIndex = currentIndex,
                queueEntryIds = local.entryIds,
                userQueued = local.userQueued,
                upcoming = upcomingOrder(player.currentTimeline, currentIndex, player.shuffleModeEnabled),
                queueEdit = if (controllerUsesMusicKit) QueueEdit.Remove else QueueEdit.Full,
                nextTrack = player.nextMediaItemIndex
                    .takeIf { it != C.INDEX_UNSET && it != currentIndex }
                    ?.let(queue::getOrNull),
                repeatMode = player.repeatMode,
                shuffleEnabled = player.shuffleModeEnabled,
                audioSessionId = if (dlnaManager?.connectedDevice?.value != null) {
                    0
                } else {
                    PlaybackService.audioSessionId.value
                },
                isCasting = stateBefore.isCasting,
                castDeviceName = stateBefore.castDeviceName,
                connectionPhase = when {
                    player.playerError != null && dlnaManager?.connectedDevice?.value == null -> ConnectionPhase.Error
                    player.playbackState == Player.STATE_BUFFERING -> ConnectionPhase.Connecting
                    else -> ConnectionPhase.Ready
                },
                connectionErrorMessage = player.playerError?.let { error ->
                    if (error.cause is PlexSignInOverException) {
                        context.getString(R.string.cmp_error_plex_reconnect)
                    } else {
                        error.message
                    }
                },
                playWhenReady = playWhenReadyOf(
                    playWhenReady = player.playWhenReady,
                    playbackState = player.playbackState,
                    playbackSuppressionReason = player.playbackSuppressionReason,
                ),
            ),
        )
    }

    private fun localQueueOf(player: Player): LocalQueue {
        localQueue?.takeIf { it.player === player && it.tracks.size == player.mediaItemCount }?.let { return it }
        val items = List(player.mediaItemCount, player::getMediaItemAt)
        return LocalQueue(
            player = player,
            tracks = items.map { it.toTrack() },
            entryIds = items.mapIndexed { i, item -> item.queueEntryId(i) },
            userQueued = items.indices.filterTo(mutableSetOf()) { i -> items[i].isUserQueued() },
        ).also { localQueue = it }
    }

    private fun flushPendingCommands(player: MediaController) {
        val commands = pendingCommands.toList()
        pendingCommands.clear()
        commands.forEach { it(player) }
    }

    private fun isDelegatedBackend(): Boolean =
        activeBackend() == PlaybackBackend.SPOTIFY_REMOTE || activeBackend() == PlaybackBackend.BLEND

    private suspend fun buildController(): MediaController {
        val source = requestedMedia3Source
            ?: (context.applicationContext as YoinApplication).container.profileManager.activeSource.value
        val apple = source as? AppleMusicSource
        controllerUsesMusicKit = apple != null
        apple?.refreshPlaybackToken()
        val serviceClass = if (apple != null) {
            AppleMusicPlaybackService::class.java
        } else {
            PlaybackService::class.java
        }
        val sessionToken = SessionToken(context, ComponentName(context, serviceClass))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        return suspendCancellableCoroutine { continuation ->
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
}

internal fun Player.applyPlayMode(mode: PlayMode) {
    repeatMode = mode.repeatMode
    shuffleModeEnabled = mode.shuffle
}

/** Writes only the repeat/shuffle axes that differ so MusicKit does not transiently reset shuffle. */
internal fun Player.switchPlayMode(mode: PlayMode) {
    if (repeatMode != mode.repeatMode) repeatMode = mode.repeatMode
    if (shuffleModeEnabled != mode.shuffle) shuffleModeEnabled = mode.shuffle
}
