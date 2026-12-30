package com.gpo.yoin.player

import android.content.Context
import android.util.Log
import com.gpo.yoin.R
import com.spotify.android.appremote.api.SpotifyAppRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Executes a Spotify playback start: tries the Web API context/list start first, waits up to
 * [SPOTIFY_START_HEARD_TIMEOUT_MS] for confirmation via `PlayerState`, and falls back to App
 * Remote (`skipToIndex` or `play`) when needed without re-issuing plays across host stops.
 */
internal class SpotifyRemoteStartExecutor(
    private val applicationContext: Context,
    private val session: SpotifyRemoteSession,
    private val webBridge: SpotifyConnectWebBridge,
    private val queueSync: SpotifyRemoteQueueSync,
    private val isCurrentStart: (SpotifyPendingStart) -> Boolean,
    private val enqueueReconnectObserver: (suspend (SpotifyAppRemote) -> Unit) -> Unit,
    private val onContextPlaybackError: (Throwable) -> Unit,
    private val onRemoteError: (Throwable) -> Unit,
) {
    private val tag = "SpotifyAppRemotePlayer"

    suspend fun execute(
        connected: SpotifyAppRemote,
        start: SpotifyPendingStart,
        startContextPlayback: (suspend (deviceId: String?) -> Unit)?,
        remoteContextStart: (suspend () -> SpotifyRemoteContextStart?)?,
        playMode: PlayMode?,
        onFinally: () -> Unit,
    ) {
        try {
            if (!isCurrentStart(start)) return
            val generation = session.generation
            fun connectionChanged() = session.current !== connected || session.generation != generation

            start.commandSent = true
            val accepted = startContextPlayback?.let { command ->
                val target = webBridge.startTarget()
                if (!isCurrentStart(start)) return
                runCatching { command(target) }.onFailure { error ->
                    if (error is CancellationException) throw error
                    onContextPlaybackError(error)
                    Log.w(tag, "Web API start failed; trying App Remote", error)
                }.isSuccess
            } == true
            if (accepted && awaitStart(start)) {
                playMode?.let { applyPlayMode(connected, it) }
                queueSync.syncWithSpotify()
                return
            }
            if (!isCurrentStart(start)) return
            if (connectionChanged()) {
                confirmOnReconnect(start)
                return
            }
            val remoteContext = remoteContextStart?.let { find ->
                runCatching { find() }.onFailure { error ->
                    if (error is CancellationException) throw error
                    Log.w(tag, "App Remote context start unresolved; playing track alone", error)
                }.getOrNull()
            }
            if (!isCurrentStart(start)) return
            if (!connectionChanged()) webBridge.bringSpotifyHereIfIdleElsewhere(connected)
            if (!isCurrentStart(start)) return
            if (connectionChanged()) {
                confirmOnReconnect(start)
                return
            }
            val answered = withTimeoutOrNull(SPOTIFY_START_HEARD_TIMEOUT_MS) {
                if (remoteContext != null) {
                    Log.d(tag, "App Remote start: ${remoteContext.contextUri} at ${remoteContext.index}")
                    connected.playerApi.skipToIndex(remoteContext.contextUri, remoteContext.index).awaitUnit()
                } else {
                    connected.playerApi.play(start.track.spotifyUri()).awaitUnit()
                }
                true
            } == true
            check(answered || start.heard.isCompleted) {
                applicationContext.getString(R.string.player_spotify_unavailable)
            }
            if (awaitStart(start)) {
                // App Remote starts a song at its beginning only.
                if (start.positionMs > 0L) goTo(connected, start.positionMs)
                playMode?.let { applyPlayMode(connected, it) }
                queueSync.syncWithSpotify()
            } else if (isCurrentStart(start)) {
                if (connectionChanged()) {
                    confirmOnReconnect(start)
                } else {
                    error(applicationContext.getString(R.string.player_spotify_unavailable))
                }
            }
        } catch (error: Throwable) {
            onRemoteError(error)
        } finally {
            onFinally()
        }
    }

    private suspend fun awaitStart(start: SpotifyPendingStart): Boolean =
        withTimeoutOrNull(SPOTIFY_START_HEARD_TIMEOUT_MS) { start.heard.await() } != null

    /** Observes an in-flight start after reconnect without re-issuing a play command. */
    private fun confirmOnReconnect(start: SpotifyPendingStart) {
        if (!isCurrentStart(start)) return
        enqueueReconnectObserver { connected ->
            if (!isCurrentStart(start)) return@enqueueReconnectObserver
            val generation = session.generation
            if (!awaitStart(start) && isCurrentStart(start)) {
                if (session.current !== connected || session.generation != generation) {
                    confirmOnReconnect(start)
                } else {
                    onRemoteError(
                        IllegalStateException(applicationContext.getString(R.string.player_spotify_unavailable)),
                    )
                }
            }
        }
    }

    private suspend fun goTo(connected: SpotifyAppRemote, positionMs: Long) {
        runCatching {
            withTimeoutOrNull(SPOTIFY_START_HEARD_TIMEOUT_MS) { connected.playerApi.seekTo(positionMs).awaitUnit() }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.w(tag, "start at $positionMs failed: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private suspend fun applyPlayMode(connected: SpotifyAppRemote, mode: PlayMode) {
        runCatching {
            withTimeoutOrNull(SPOTIFY_START_HEARD_TIMEOUT_MS) {
                connected.playerApi.setRepeat(mode.repeatMode).awaitUnit()
                connected.playerApi.setShuffle(mode.shuffle).awaitUnit()
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.w(tag, "applyPlayMode($mode) failed: ${error.javaClass.simpleName}: ${error.message}")
        }
    }
}
