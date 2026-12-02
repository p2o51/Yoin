package com.gpo.yoin.player

import android.content.Context
import android.util.Log
import androidx.media3.common.Player
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.SpotifyConnectCommand
import com.gpo.yoin.data.source.spotify.SpotifyConnectState
import com.spotify.android.appremote.api.SpotifyAppRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bridges Spotify Connect Web API state polling, device attribution (`playingOn`),
 * and remote commands when Spotify is playing on another device without local App Remote.
 */
internal class SpotifyConnectWebBridge(
    private val applicationContext: Context,
    private val scope: CoroutineScope,
    private val connectWeb: SpotifyConnectWeb?,
    private val mirror: SpotifyQueueMirror,
    private val isConnected: () -> Boolean,
    private val hostContext: () -> Context?,
    private val lastSnapshot: () -> SpotifyRemoteSnapshot,
    private val pendingStart: () -> SpotifyPendingStart?,
    private val clearPendingStart: () -> Unit,
    private val clearPendingOperations: () -> Unit,
    private val onWantConnection: () -> Unit,
    private val onCancelUnreachableWatch: () -> Unit,
    private val onClearUnreachable: () -> Unit,
    private val onPublish: (SpotifyRemoteSnapshot) -> Unit,
    private val onPublishError: (SpotifyConnectFailure, String) -> Unit,
    private val onConnectIfPossible: () -> Unit,
    private val onLaunchReplaceable: (suspend () -> Unit) -> Unit,
) {
    private val tag = "SpotifyAppRemotePlayer"

    private var webDevice: WebDevice? = null
    private var webPollJob: Job? = null
    private var webCheckJob: Job? = null
    private var deviceNameJob: Job? = null

    private data class WebDevice(val id: String?, val name: String)

    val hasWebDevice: Boolean
        get() = webDevice != null

    /** True while Yoin drives another device through the Web API instead of App Remote. */
    val drivingOtherDevice: Boolean
        get() = webDevice != null && !isConnected()

    fun onHostStart(wantsConnection: Boolean) {
        if (webDevice != null) {
            startWebPolling(immediately = true)
        } else if (wantsConnection || lastSnapshot().playingOn != null) {
            refreshPlayingOn()
        }
    }

    fun onHostStop() {
        webPollJob?.cancel()
        webPollJob = null
    }

    fun onDisconnect() {
        exitWebMode()
        webCheckJob?.cancel()
        deviceNameJob?.cancel()
    }

    fun refreshDevice(afterMs: Long = 0L) {
        if (webDevice != null) startWebPolling(immediately = afterMs == 0L) else refreshPlayingOn(afterMs)
    }

    /** If App Remote is disconnected and another device is actively playing, starts there immediately. */
    fun startOnOtherDeviceIfAvailable(start: SpotifyPendingStart) {
        if (isConnected() || connectWeb == null) return
        scope.launch {
            val state = readConnectState()
            if (pendingStart() === start && !isConnected() && state != null && state.playsElsewhere) {
                onClearUnreachable()
                startOnOtherDevice(state)
            }
        }
    }

    /** Reads the active Spotify Connect device; returns null when inactive, unreadable, or unsupported. */
    suspend fun readConnectState(): SpotifyConnectState? {
        val web = connectWeb ?: return null
        return try {
            withTimeoutOrNull(CONNECT_STATE_TIMEOUT_MS) { web.state() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.w(tag, "readConnectState: unreadable", error)
            null
        }
    }

    /**
     * Resolves the Web API target device for a start: keeps playback on another active device if one
     * is currently playing, otherwise targets this device (null), and updates `playingOn`.
     */
    suspend fun startTarget(): String? {
        val state = readConnectState()
        val elsewhere = state?.takeIf { it.playsElsewhere }
        val snapshot = lastSnapshot()
        if (snapshot.playingOn != elsewhere?.deviceName) {
            onPublish(snapshot.copy(playingOn = elsewhere?.deviceName))
        }
        return elsewhere?.deviceId
    }

    /**
     * Switches Spotify Connect back to this device when another device is idle/paused,
     * so an App Remote fallback play starts locally rather than on a silent remote device.
     */
    suspend fun bringSpotifyHereIfIdleElsewhere(connected: SpotifyAppRemote) {
        val state = readConnectState() ?: return
        if (state.isThisDevice || state.playsElsewhere) return
        Log.d(tag, "start: Spotify is idle on ${state.deviceName}; switching to this device")
        try {
            withTimeoutOrNull(CONNECT_STATE_TIMEOUT_MS) {
                connected.connectApi.connectSwitchToLocalDevice().awaitUnit()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.w(tag, "connectSwitchToLocalDevice failed", error)
        }
    }

    /** Follows and controls another active Connect device via Web API polling while App Remote is down. */
    fun enterWebMode(state: SpotifyConnectState) {
        Log.d(tag, "enterWebMode: device=${state.deviceName}")
        onWantConnection()
        webDevice = WebDevice(state.deviceId, state.deviceName)
        onCancelUnreachableWatch()
        publishWebState(state)
        startWebPolling()
    }

    fun exitWebMode() {
        if (webDevice == null) return
        Log.d(tag, "exitWebMode")
        webDevice = null
        webPollJob?.cancel()
        webPollJob = null
    }

    fun startWebPolling(immediately: Boolean = false) {
        if (webDevice == null || hostContext() == null) return
        webPollJob?.cancel()
        webPollJob = scope.launch {
            if (!immediately) delay(WEB_POLL_MS)
            while (webDevice != null && !isConnected()) {
                val state = readConnectState()
                when {
                    isConnected() || webDevice == null -> return@launch
                    state == null -> {
                        onPublish(lastSnapshot().copy(isPlaying = false, playingOn = null))
                        exitWebMode()
                        return@launch
                    }
                    state.isThisDevice -> {
                        onPublish(lastSnapshot().copy(playingOn = null))
                        exitWebMode()
                        onConnectIfPossible()
                        return@launch
                    }
                    else -> {
                        webDevice = WebDevice(state.deviceId, state.deviceName)
                        publishWebState(state)
                    }
                }
                delay(WEB_POLL_MS)
            }
        }
    }

    fun publishWebState(state: SpotifyConnectState) {
        val start = pendingStart()
        val heard = state.track
        if (start != null && (heard == null || !sameSong(heard, start.track))) return
        if (start != null) {
            start.heard.complete(Unit)
            clearPendingStart()
        }
        val mirroredQueue = mirror.tracks
        val mapped = heard?.let { song -> mirroredQueue.firstOrNull { it.id == song.id } ?: song }
        val snapshot = lastSnapshot()
        val current = mapped ?: snapshot.currentTrack
        val mirrorIndex = mapped?.let(mirror::onPlaying) ?: -1
        val currentTrack = mirroredQueue.getOrNull(mirrorIndex)?.takeIf { it.id == mapped?.id } ?: current
        val view = mirror.view(currentTrack, state.shuffle)
        onPublish(
            snapshot.copy(
                currentTrack = currentTrack,
                pendingTrack = null,
                isPlaying = state.isPlaying,
                positionMs = state.progressMs,
                durationMs = currentTrack?.durationSec?.times(1_000L) ?: snapshot.durationMs,
                shuffleEnabled = state.shuffle,
                repeatMode = when (state.repeatState) {
                    "track" -> Player.REPEAT_MODE_ONE
                    "context" -> Player.REPEAT_MODE_ALL
                    else -> Player.REPEAT_MODE_OFF
                },
                connectionPhase = ConnectionPhase.Ready,
                connectionErrorMessage = null,
                connectionFailure = null,
                observedPlayerState = true,
                playingOn = state.deviceName,
            ).withView(view),
        )
    }

    /** Executes the pending start on the remote device named by [state] and enters web polling mode. */
    fun startOnOtherDevice(state: SpotifyConnectState) {
        val start = pendingStart()
        clearPendingOperations()
        enterWebMode(state)
        val webStart = start?.webStart ?: run {
            clearPendingStart()
            publishWebState(state)
            return
        }
        onLaunchReplaceable {
            if (pendingStart() !== start) return@onLaunchReplaceable
            start.commandSent = true
            try {
                webStart(state.deviceId)
                withTimeoutOrNull(SPOTIFY_START_HEARD_TIMEOUT_MS) {
                    while (pendingStart() === start) {
                        delay(WEB_START_POLL_MS)
                        readConnectState()?.let(::publishWebState)
                    }
                }
                if (pendingStart() === start) {
                    clearPendingStart()
                    readConnectState()?.let(::publishWebState)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                Log.w(tag, "startOnOtherDevice: start failed", error)
                if (pendingStart() === start) clearPendingStart()
                onPublishError(
                    SpotifyConnectFailure.TransportFailure(
                        applicationContext.getString(R.string.player_spotify_unavailable),
                    ),
                    applicationContext.getString(R.string.player_spotify_unavailable),
                )
            }
        }
    }

    /** Sends a transport command to the active remote device and schedules a follow-up state read. */
    fun webCommand(command: SpotifyConnectCommand, optimistic: SpotifyRemoteSnapshot? = null): Boolean {
        val device = webDevice?.takeIf { drivingOtherDevice } ?: return false
        val web = connectWeb ?: return false
        optimistic?.let(onPublish)
        scope.launch {
            try {
                web.command(command, device.id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                Log.w(tag, "webCommand: $command failed", error)
            }
            delay(WEB_COMMAND_SETTLE_MS)
            if (drivingOtherDevice) readConnectState()?.takeIf { !it.isThisDevice }?.let(::publishWebState)
            startWebPolling()
        }
        return true
    }

    /** Checks for playback on another Connect device during silent warm-up without disturbing playback. */
    fun checkOtherDevice() {
        if (connectWeb == null || webDevice != null || webCheckJob?.isActive == true) return
        webCheckJob = scope.launch {
            val state = readConnectState()
            if (state != null && state.playsElsewhere && !isConnected() && pendingStart() == null) {
                enterWebMode(state)
            }
        }
    }

    /**
     * Reads which external Connect device is playing (for Now Playing attribution), retrying briefly
     * when unreadable and clearing any stale device name if unconfirmed.
     */
    fun refreshPlayingOn(afterMs: Long = 0L) {
        if (connectWeb == null || webDevice != null) return
        deviceNameJob?.cancel()
        deviceNameJob = scope.launch {
            if (afterMs > 0L) delay(afterMs)
            var state = readConnectState()
            var reads = 1
            while (state == null && reads < PLAYING_ON_READS) {
                delay(PLAYING_ON_RETRY_MS)
                state = readConnectState()
                reads++
            }
            if (webDevice != null) return@launch
            val name = state?.takeIf { it.playsElsewhere }?.deviceName
            val snapshot = lastSnapshot()
            if (name != snapshot.playingOn) {
                Log.d(tag, "refreshPlayingOn: ${snapshot.playingOn} -> $name")
                onPublish(snapshot.copy(playingOn = name))
            }
        }
    }

    private fun sameSong(heard: Track, wanted: Track): Boolean =
        heard.id == wanted.id ||
            (heard.title != null && heard.title.equals(wanted.title, ignoreCase = true))

    private companion object {
        const val CONNECT_STATE_TIMEOUT_MS = 2_500L
        const val PLAYING_ON_READS = 3
        const val PLAYING_ON_RETRY_MS = 1_500L
        const val WEB_POLL_MS = 2_000L
        const val WEB_START_POLL_MS = 600L
        const val WEB_COMMAND_SETTLE_MS = 500L
    }
}
