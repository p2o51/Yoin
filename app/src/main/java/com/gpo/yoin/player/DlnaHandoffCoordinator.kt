package com.gpo.yoin.player

import android.content.Context
import android.util.Log
import androidx.media3.session.MediaController
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.dlna.DlnaDevice
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Serializes DLNA output handoffs (`transferToDlna`, `transferFromDlna`, profile-change stop,
 * and service-destroyed teardown) under a single mutex so local and renderer outputs never overlap.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DlnaHandoffCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val castManager: CastManager?,
    private val dlnaManager: DlnaManager?,
    private val currentGeneration: () -> Long,
    private val activeBackend: () -> PlaybackBackend,
    private val localController: () -> MediaController?,
    private val requestedMedia3Source: () -> MusicSource?,
    private val isHostStarted: () -> Boolean,
    private val onStopPositionUpdates: () -> Unit,
    private val onDisconnectLocalController: (resetState: Boolean) -> Unit,
    private val onConnectInBackground: () -> Unit,
    private val onResetIdleState: () -> Unit,
    private val onSyncLocalState: () -> Unit,
) {
    private val outputHandoff = Mutex()
    private var stoppingDlna: Job? = null

    suspend fun <T> withOutputLock(block: suspend () -> T): T = outputHandoff.withLock { block() }

    /** Awaits any in-flight background DLNA disconnect before starting new playback. */
    suspend fun awaitPendingDisconnect() {
        stoppingDlna?.let { stop ->
            stop.join()
            if (stoppingDlna === stop) stoppingDlna = null
            if (dlnaManager?.connectedDevice?.value != null) {
                outputHandoff.withLock { dlnaManager.disconnect().getOrThrow() }
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
            }
        }
    }

    /** Stops the DLNA renderer when switching to a provider that cannot supply a DLNA stream URL. */
    suspend fun disconnectIfUnsupportedProvider(sourceId: String) {
        if (sourceId != MediaId.PROVIDER_SUBSONIC && dlnaManager?.connectedDevice?.value != null) {
            dlnaManager.disconnect().getOrThrow()
            withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
        }
    }

    /** Confirms the DLNA renderer has stopped before a profile switch tears down the old session. */
    suspend fun disconnectForProfileChange() {
        outputHandoff.withLock {
            if (dlnaManager?.connectedDevice?.value != null) {
                dlnaManager.disconnect().getOrElse { error ->
                    throw IllegalStateException(context.getString(R.string.player_dlna_stop_failed), error)
                }
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
            }
        }
    }

    /** Starts an asynchronous DLNA disconnect during full teardown. */
    fun startBackgroundDisconnect() {
        stoppingDlna = scope.launch {
            outputHandoff.withLock {
                dlnaManager?.disconnect()?.onFailure { error ->
                    Log.w(TAG, "Could not confirm the DLNA renderer stopped", error)
                }
            }
        }
    }

    /** Confirms a remote DLNA stop in the application scope after the playback service is destroyed. */
    fun onRemotePlaybackServiceDestroyed() {
        val manager = dlnaManager ?: return
        if (manager.connectedDevice.value == null) return
        val generation = currentGeneration()
        onStopPositionUpdates()
        onDisconnectLocalController(false)
        scope.launch {
            outputHandoff.withLock {
                val result = manager.disconnect()
                if (result.isSuccess && generation == currentGeneration()) {
                    onResetIdleState()
                } else if (result.isFailure && isHostStarted() && generation == currentGeneration()) {
                    onConnectInBackground()
                }
            }
        }
    }

    /** Hands a direct Subsonic stream to [device] after the local player pauses. */
    suspend fun transferToDlna(device: DlnaDevice): Result<Unit> = outputHandoff.withLock {
        runSuspendCatching {
            val manager = requireNotNull(dlnaManager)
            val generation = currentGeneration()
            val profileId = repository.currentProfileId()
            check(repository.currentProviderId() == MediaId.PROVIDER_SUBSONIC) {
                context.getString(R.string.player_dlna_subsonic_only)
            }
            check(castManager?.castState?.value !is CastState.Connected) {
                context.getString(R.string.player_dlna_disconnect_cast)
            }
            val player = localController() ?: error(context.getString(R.string.player_dlna_play_first))
            check(activeBackend() == PlaybackBackend.LOCAL && player.mediaItemCount > 0) {
                context.getString(R.string.player_dlna_play_first)
            }
            val source = requestedMedia3Source()
                ?: (context.applicationContext as YoinApplication).container.profileManager.activeSource.value
                ?: error(context.getString(R.string.player_dlna_play_first))
            check(source.id == MediaId.PROVIDER_SUBSONIC)
            val items = (0 until player.mediaItemCount).map { index ->
                val original = player.getMediaItemAt(index)
                val track = original.toTrack()
                check(track.id.provider == MediaId.PROVIDER_SUBSONIC)
                buildMediaItem(track, source).buildUpon().setMediaMetadata(original.mediaMetadata).build()
            }
            val index = player.currentMediaItemIndex.coerceIn(items.indices)
            val position = player.currentPosition.coerceAtLeast(0L)
            val playWhenReady = player.playWhenReady
            val mode = PlayMode.of(player.repeatMode, player.shuffleModeEnabled)
            if (generation != currentGeneration() || profileId != repository.currentProfileId()) {
                return@runSuspendCatching
            }
            player.pause()
            withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) {
                while (player.playWhenReady || player.isPlaying) delay(25L)
            }
            val result = manager.connect(device, items, index, position, playWhenReady)
            if (manager.connectedDevice.value != null) {
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { it } }
            } else if (result.isFailure && playWhenReady &&
                generation == currentGeneration() &&
                profileId == repository.currentProfileId()
            ) {
                player.play()
            }
            if (generation != currentGeneration() || profileId != repository.currentProfileId()) {
                manager.disconnect().getOrThrow()
                withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
                return@runSuspendCatching
            }
            result.getOrThrow()
            manager.player.applyPlayMode(mode)
            onSyncLocalState()
        }
    }

    /** Stops the DLNA renderer before restoring the queue and position on this device. */
    suspend fun transferFromDlna(): Result<Unit> = outputHandoff.withLock {
        runSuspendCatching {
            val manager = dlnaManager ?: return@runSuspendCatching
            val generation = currentGeneration()
            val profileId = repository.currentProfileId()
            if (manager.connectedDevice.value == null) return@runSuspendCatching
            val remote = manager.player
            val items = (0 until remote.mediaItemCount).map(remote::getMediaItemAt)
            val index = remote.currentMediaItemIndex
            val position = remote.currentPosition.coerceAtLeast(0L)
            val playWhenReady = remote.playWhenReady
            val mode = PlayMode.of(remote.repeatMode, remote.shuffleModeEnabled)
            val restoreLocal =
                activeBackend() == PlaybackBackend.LOCAL && repository.currentProviderId() == MediaId.PROVIDER_SUBSONIC
            manager.disconnect().getOrThrow()
            withTimeout(OUTPUT_HANDOFF_TIMEOUT_MS) { PlaybackService.usingDlna.first { !it } }
            localController()?.let { player ->
                if (restoreLocal &&
                    generation == currentGeneration() &&
                    profileId == repository.currentProfileId() &&
                    items.isNotEmpty()
                ) {
                    player.setMediaItems(items, index.coerceIn(items.indices), position)
                    player.prepare()
                    player.applyPlayMode(mode)
                    if (playWhenReady) player.play()
                }
            }
            onSyncLocalState()
        }
    }

    private companion object {
        const val TAG = "PlaybackManager"
        const val OUTPUT_HANDOFF_TIMEOUT_MS = 5_000L
    }
}
