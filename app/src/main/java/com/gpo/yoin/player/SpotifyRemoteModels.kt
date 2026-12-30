package com.gpo.yoin.player

import android.content.Context
import android.content.res.Resources
import androidx.media3.common.Player
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.SpotifyConnectCommand
import com.gpo.yoin.data.source.spotify.SpotifyConnectState
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import kotlinx.coroutines.CompletableDeferred

internal data class SpotifyRemoteSnapshot(
    val currentTrack: Track? = null,
    /** Track the caller asked to play; held until the first real PlayerState arrives. */
    val pendingTrack: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    /** Entries of [queue] the user added; see [SpotifyQueueView]. */
    val userQueued: Set<Int> = emptySet(),
    /** Entries of [queue] still to play, in Spotify's order; see [SpotifyQueueView]. */
    val upcoming: List<Int> = emptyList(),
    /** The entry Spotify plays from outside Yoin's queue, -1 for none; see [SpotifyQueueView]. */
    val foreignIndex: Int = -1,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val shuffleEnabled: Boolean = false,
    val connectionPhase: ConnectionPhase = ConnectionPhase.Idle,
    val connectionErrorMessage: String? = null,
    val connectionFailure: SpotifyConnectFailure? = null,
    val observedPlayerState: Boolean = false,
    /**
     * Other Spotify Connect device currently playing (e.g. a speaker or desktop), shown on
     * Now Playing; null when playing on this device or unknown.
     */
    val playingOn: String? = null,
) {
    /** [queue] without the foreign entry ([foreignIndex]): the queue Yoin handed Spotify. */
    val yoinQueue: List<Track>
        get() = if (foreignIndex in queue.indices) queue.filterIndexed { i, _ -> i != foreignIndex } else queue

    val view: SpotifyQueueView
        get() = SpotifyQueueView(queue, currentIndex, userQueued, upcoming, foreignIndex)

    internal fun withView(view: SpotifyQueueView) = copy(
        queue = view.queue,
        currentIndex = view.currentIndex,
        userQueued = view.userQueued,
        upcoming = view.upcoming,
        foreignIndex = view.foreignIndex,
    )
}

/** A queue-sheet tap's restart ([SpotifyAppRemotePlayer.restartAt]): [tracks] from [startIndex], [queued] next. */
internal data class SpotifyRestart(
    val tracks: List<Track>,
    val startIndex: Int,
    val queued: List<Track>,
    /** [startIndex] is no position in the album or playlist: start at the track URI directly. */
    val byUri: Boolean = false,
)

/** What Spotify is currently playing from (album, playlist, etc.) for external playback attribution. */
internal data class SpotifyPlaybackContext(
    val uri: String?,
    val title: String?,
)

/**
 * Typed failure for the App Remote connection lifecycle. Maps 1:1 to an
 * actionable UX — each shell snackbar action and each `Now Playing` error
 * rendering keys off this instead of a freeform string.
 */
sealed interface SpotifyConnectFailure {
    /** User hasn't entered a Spotify Developer Client ID yet. */
    data object NoClientId : SpotifyConnectFailure

    /** The Spotify app is not installed on the device. */
    data object SpotifyAppMissing : SpotifyConnectFailure

    /** Spotify explicitly reported that App Remote playback needs Premium. */
    data object PremiumRequired : SpotifyConnectFailure

    /** Auth handshake failed (not logged in, token revoked, etc). */
    data class AuthFailure(val message: String) : SpotifyConnectFailure

    /** Network / IPC / offline-mode / version mismatch. */
    data class TransportFailure(val message: String) : SpotifyConnectFailure

    /**
     * The Spotify app didn't answer a pending start (asleep in the background or closed),
     * and no other device is playing Spotify. Opening it wakes App Remote so the held start
     * runs on return unless Spotify is already playing.
     */
    data object SpotifyAsleep : SpotifyConnectFailure

    fun userMessage(resources: Resources? = null): String = when (this) {
        NoClientId -> resources?.getString(R.string.player_spotify_no_client_id)
            ?: "Open Settings → Spotify to enter a Client ID."
        SpotifyAppMissing -> resources?.getString(R.string.player_spotify_app_missing)
            ?: "Install the Spotify app to play Spotify tracks."
        PremiumRequired -> resources?.getString(R.string.player_spotify_premium_required)
            ?: "Spotify Premium is required for in-app playback." // i18n-allow: SpotifyTypedFailureMappingTest asserts this English
        is AuthFailure -> message.ifBlank {
            resources?.getString(R.string.player_spotify_auth_failed)
                ?: "Spotify authorization failed."
        }
        is TransportFailure -> message.ifBlank {
            resources?.getString(R.string.player_spotify_connection_lost)
                ?: "Spotify playback connection was lost."
        }
        SpotifyAsleep -> resources?.getString(R.string.player_spotify_asleep)
            ?: "Can't reach Spotify. Open it, come back, and this song plays."
    }
}

/**
 * Spotify Connect through the Web API for driving playback on another device when App Remote
 * cannot reach the local Spotify app. Null state indicates no active device.
 */
internal interface SpotifyConnectWeb {
    suspend fun state(): SpotifyConnectState?

    suspend fun command(command: SpotifyConnectCommand, deviceId: String?)
}

/**
 * Abstraction over App Remote connection setup: the SDK via [SpotifyAppRemoteCompat] in
 * production, or a test double in unit tests.
 */
internal interface AppRemoteConnector {
    /**
     * Starts a connect. The SDK hands out no [SpotifyAppRemote] until the handshake finishes, so
     * the returned handle is the only way to tear down a bind Spotify never answers.
     */
    fun connect(
        context: Context,
        params: ConnectionParams,
        listener: Connector.ConnectionListener,
    ): AppRemotePendingConnect

    fun disconnect(remote: SpotifyAppRemote)

    /** Hard reset: tears down every abandoned connect that may still hold a bind to Spotify's service. */
    fun resetPendingConnects()

    object Sdk : AppRemoteConnector {
        override fun connect(context: Context, params: ConnectionParams, listener: Connector.ConnectionListener) =
            SpotifyAppRemoteCompat.connect(context, params, listener)

        override fun disconnect(remote: SpotifyAppRemote) = SpotifyAppRemote.disconnect(remote)

        override fun resetPendingConnects() {
            SpotifyAppRemoteCompat.abortAbandonedConnects(reason = "hard reset")
        }
    }
}

/** A connect [AppRemoteConnector.connect] started that hasn't delivered a connected remote yet. */
internal fun interface AppRemotePendingConnect {
    /** Unbinds whatever the attempt opened; a no-op once it has connected. Safe to call more than once. */
    fun abort()
}

/** Tracks an in-flight start request until Spotify confirms playback of [track]. */
internal class SpotifyPendingStart(
    val track: Track,
    /** Web API start targeting a device id (null for this phone); null when unavailable. */
    val webStart: (suspend (deviceId: String?) -> Unit)? = null,
    /** How far into [track] it starts ([webStart] does so by itself). */
    val positionMs: Long = 0L,
) {
    val heard = CompletableDeferred<Unit>()
    var commandSent = false
}

/** Outcome of the debug library-state probe's App Remote connection attempt. */
internal enum class ProbeConnection {
    /** Connected, or already was. */
    Connected,

    /**
     * No Spotify client id is configured even after Room's initial read.
     * The client id is an app-wide setting shared across accounts.
     */
    NoClientId,

    /** No started Yoin Activity to connect from. */
    NoHost,

    /** A host was available, but App Remote did not connect in time. */
    TimedOut,
}

/** Result of [SpotifyAppRemotePlayer.withProbeConnection] paired with the final connection state. */
internal data class ProbeRun<T>(val value: T, val left: ProbeLeft)

/** How [SpotifyAppRemotePlayer.withProbeConnection] left the App Remote connection on completion. */
internal enum class ProbeLeft {
    /** Already connected before the probe; left untouched. */
    AsFound,

    /** Opened for the probe and claimed by active playback or warm-up meanwhile; kept open. */
    Kept,

    /** Opened exclusively for the probe; disconnected afterward. */
    Closed,

    /** Not connected for the probe (no client id, no host, or timed out). */
    NotConnected,
}
