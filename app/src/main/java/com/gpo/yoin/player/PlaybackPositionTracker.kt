package com.gpo.yoin.player

import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drives the foreground-only 250 ms position ticker, live position reads, and wall-clock
 * position interpolation for Spotify App Remote (which emits `PlayerState` only on transitions).
 */
internal class PlaybackPositionTracker(
    private val scope: CoroutineScope,
    private val activeBackend: () -> PlaybackBackend,
    private val localPlayer: () -> Player?,
    private val currentState: () -> PlaybackState,
    private val updateState: ((PlaybackState) -> PlaybackState) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val blendPosition: () -> Pair<Long, Long>? = { null },
) {
    private var positionUpdateJob: Job? = null

    /** Gates the 250 ms ticker while any Yoin Activity is started; background UI does not consume it. */
    var hostStarted: Boolean = false
        private set

    private var spotifyPositionAnchorMs: Long = 0L
    private var spotifyPositionAnchorWallClock: Long = 0L

    fun onHostStart() {
        hostStarted = true
        if (currentState().isPlaying) {
            start()
        }
    }

    fun onHostStop() {
        hostStarted = false
        stop()
    }

    /** Re-pins the Spotify interpolation anchor on each authoritative `PlayerState` emission. */
    fun anchorSpotifyPosition(positionMs: Long) {
        spotifyPositionAnchorMs = positionMs
        spotifyPositionAnchorWallClock = clock()
    }

    /** Authoritative current playback position, even while the ticker is paused in the background. */
    fun livePositionMs(): Long = when (activeBackend()) {
        PlaybackBackend.LOCAL -> localPlayer()?.currentPosition?.coerceAtLeast(0L) ?: currentState().position
        PlaybackBackend.BLEND -> blendPosition()?.first?.coerceAtLeast(0L) ?: currentState().position
        else -> currentState().position
    }

    fun start() {
        if (!hostStarted) return
        if (positionUpdateJob?.isActive == true) return
        positionUpdateJob = scope.launch {
            while (isActive) {
                tick()
                delay(POSITION_UPDATE_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        positionUpdateJob?.cancel()
        positionUpdateJob = null
    }

    private fun tick() {
        when (activeBackend()) {
            PlaybackBackend.LOCAL -> {
                val player = localPlayer()
                if (player != null && player.isPlaying) {
                    updateState { state ->
                        state.copy(
                            position = player.currentPosition.coerceAtLeast(0L),
                            bufferedPosition = player.bufferedPosition.coerceAtLeast(0L),
                        )
                    }
                }
            }

            PlaybackBackend.SPOTIFY_REMOTE -> {
                val state = currentState()
                if (state.isPlaying) {
                    val elapsed = clock() - spotifyPositionAnchorWallClock
                    val projected = spotifyPositionAnchorMs + elapsed
                    val cap = state.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                    val advanced = projected.coerceIn(0L, cap)
                    updateState { current ->
                        current.copy(
                            position = advanced,
                            bufferedPosition = current.duration.takeIf { it > 0L } ?: advanced,
                        )
                    }
                }
            }

            PlaybackBackend.BLEND -> {
                val state = currentState()
                val sample = blendPosition()
                if (state.isPlaying && sample != null) {
                    updateState { current ->
                        current.copy(
                            position = sample.first.coerceAtLeast(0L),
                            bufferedPosition = sample.second.coerceAtLeast(0L),
                        )
                    }
                }
            }

            PlaybackBackend.NONE -> Unit
        }
    }

    internal companion object {
        const val POSITION_UPDATE_INTERVAL_MS = 250L
    }
}
