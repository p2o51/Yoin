package com.gpo.yoin.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.source.spotify.SpotifyConnectState
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates unreachable-Spotify detection, grace-watch timers, one-shot cold-start/transport
 * retry budgets, held-start backoff retries, and post-wake settlement when App Remote fails
 * to answer a pending start.
 */
internal class SpotifyUnreachableWatch(
    private val applicationContext: Context,
    private val scope: CoroutineScope,
    private val spotifyLaunchIntent: (Context) -> Intent?,
    private val isConnected: () -> Boolean,
    private val hostContext: () -> Context?,
    private val pendingOperationCount: () -> Int,
    private val pendingStart: () -> SpotifyPendingStart?,
    private val lastSnapshot: () -> SpotifyRemoteSnapshot,
    private val readConnectState: suspend () -> SpotifyConnectState?,
    private val onStartOnOtherDevice: (SpotifyConnectState) -> Unit,
    private val onPublishError: (SpotifyConnectFailure, String) -> Unit,
    private val onDropHeldStart: () -> Unit,
    private val onCancelConnect: () -> Unit,
    private val onDisconnectForRetry: () -> Unit,
    private val onConnectIfPossible: () -> Unit,
) {
    private val tag = "SpotifyAppRemotePlayer"

    private var unreachableWatch: Job? = null
    private var retryJob: Job? = null

    /**
     * One-shot retry budget for a cold-start [UserNotAuthorizedException].
     * On first launch, `SpotifyAppRemote.connect(...)` with `showAuthView(true)` can return
     * `UserNotAuthorizedException` even as Spotify records consent; retrying once succeeds cleanly.
     */
    private var coldStartAuthRetryAvailable: Boolean = true

    /** One-shot grace retry while Room's initial client-id emission is still loading on cold start. */
    private var clientIdBootstrapRetryAvailable: Boolean = true

    /** One-shot retry budget for transient transport / bound-service cold-start timeouts. */
    private var transportRetryAvailable: Boolean = true

    /**
     * True while the unreachable hint is active and the requested start is held.
     * The held start only runs on reconnect if Spotify was opened for it ([openedForStart]).
     */
    var parked: Boolean = false
        private set

    /** True when Spotify was launched to wake App Remote for the currently parked start. */
    private var openedForStart: Boolean = false

    /** Ensures Yoin auto-opens Spotify at most once per tapped start. */
    private var autoOpenedFor: SpotifyPendingStart? = null

    /**
     * True after Spotify has been launched and before App Remote connects.
     * Grants [SPOTIFY_WAKE_GRACE_MS] instead of [SPOTIFY_UNREACHABLE_AFTER_MS] while Spotify warms up.
     */
    var wakingSpotify: Boolean = false
        private set

    /** Backoff connect attempts made for the current parked start. */
    private var heldRetries: Int = 0

    /** Quiet connect retries remaining after returning to foreground with nothing queued. */
    private var foregroundRetries: Int = 0

    /** True when each connect attempt should be bounded by [SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS]. */
    val shouldBoundConnectTimeout: Boolean
        get() = wakingSpotify || parked || foregroundRetries > 0

    fun onHostStart() {
        if (parked && !openedForStart) {
            parked = false
            onDropHeldStart()
        }
        if (parked) heldRetries = 0
        if (pendingOperationCount() == 0) foregroundRetries = SPOTIFY_FOREGROUND_RETRY_MAX
    }

    fun onHostStop() {
        coldStartAuthRetryAvailable = true
        clientIdBootstrapRetryAvailable = true
        transportRetryAvailable = true
        cancelWatch()
        cancelRetry()
        foregroundRetries = 0
    }

    fun onConnected() {
        heldRetries = 0
        foregroundRetries = 0
        cancelWatch()
        wakingSpotify = false
    }

    fun onConnectionReady() {
        coldStartAuthRetryAvailable = true
        transportRetryAvailable = true
    }

    fun onClientIdPresent() {
        clientIdBootstrapRetryAvailable = true
    }

    fun onDisconnect() {
        clear()
        cancelRetry()
        wakingSpotify = false
    }

    fun cancelWatch() {
        unreachableWatch?.cancel()
        unreachableWatch = null
    }

    fun cancelRetry() {
        retryJob?.cancel()
        retryJob = null
    }

    fun clear() {
        parked = false
        openedForStart = false
        cancelWatch()
    }

    /** Schedules the one-shot bootstrap grace retry when Room hasn't emitted the client id yet. */
    fun tryClientIdBootstrapRetry(wantsConnection: Boolean): Boolean {
        if (!clientIdBootstrapRetryAvailable || !wantsConnection) return false
        clientIdBootstrapRetryAvailable = false
        Log.d(tag, "connectIfPossible: clientId blank, retrying after bootstrap grace")
        scope.launch {
            delay(CLIENT_ID_BOOTSTRAP_GRACE_MS)
            onConnectIfPossible()
        }
        return true
    }

    /**
     * Attempts automatic recovery for [error] (cold-start auth retry, transient transport retry,
     * foreground quiet retries, waking retry, or held-start unreachable handling).
     * Returns true when recovery was scheduled or unreachable state was reported.
     */
    fun tryRecoverError(
        error: Throwable,
        failure: SpotifyConnectFailure,
        userStart: Boolean,
        duringConnect: Boolean,
        wantsConnection: Boolean,
    ): Boolean {
        val hasPendingOperations = pendingOperationCount() > 0

        // Cold-start SDK quirk: first connect after fresh launch may return UserNotAuthorizedException
        // while consent is still persisting; retry silently once before surfacing an auth banner.
        if (error is UserNotAuthorizedException &&
            coldStartAuthRetryAvailable &&
            wantsConnection &&
            !userStart &&
            hasPendingOperations
        ) {
            coldStartAuthRetryAvailable = false
            Log.d(tag, "handleRemoteError: silently retrying cold-start UserNotAuthorizedException")
            onDisconnectForRetry()
            scheduleRetry(COLD_START_AUTH_RETRY_DELAY_MS, onConnectIfPossible)
            return true
        }

        if (failure is SpotifyConnectFailure.TransportFailure &&
            transportRetryAvailable &&
            wantsConnection &&
            !userStart
        ) {
            transportRetryAvailable = false
            Log.d(tag, "handleRemoteError: silently retrying transport failure after ${TRANSPORT_RETRY_DELAY_MS}ms")
            onDisconnectForRetry()
            scheduleRetry(TRANSPORT_RETRY_DELAY_MS, onConnectIfPossible)
            return true
        }

        val unreachable = isUnreachableError(error, applicationContext.resources)

        if (duringConnect &&
            !hasPendingOperations &&
            foregroundRetries > 0 &&
            hostContext() != null &&
            (unreachable || error is UserNotAuthorizedException)
        ) {
            val wait = heldRetryDelay(SPOTIFY_FOREGROUND_RETRY_MAX - foregroundRetries)
            foregroundRetries--
            Log.d(tag, "handleRemoteError: back on screen, connecting again in ${wait}ms")
            onDisconnectForRetry()
            scheduleRetry(wait) {
                if (hostContext() != null && !isConnected()) onConnectIfPossible()
            }
            return true
        }

        if (duringConnect && hasPendingOperations && unreachable) {
            if (wakingSpotify && unreachableWatch?.isActive == true) {
                Log.d(tag, "handleRemoteError: Spotify still waking, connecting again")
                onDisconnectForRetry()
                scheduleRetry(TRANSPORT_RETRY_DELAY_MS, onConnectIfPossible)
                return true
            }
            if (parked) {
                scheduleHeldRetry()
                return true
            }
            reportUnreachable()
            return true
        }

        return false
    }

    /**
     * Bounds waiting on an unresponsive Spotify app to [SPOTIFY_UNREACHABLE_AFTER_MS]
     * (or [SPOTIFY_WAKE_GRACE_MS] after launching Spotify) instead of the SDK's ~30 s timeout.
     */
    fun armUnreachableWatch() {
        if (isConnected() || hostContext() == null || unreachableWatch?.isActive == true) return
        val after = if (wakingSpotify) SPOTIFY_WAKE_GRACE_MS else SPOTIFY_UNREACHABLE_AFTER_MS
        unreachableWatch = scope.launch {
            delay(after)
            unreachableWatch = null
            if (!isConnected() &&
                pendingOperationCount() > 0 &&
                lastSnapshot().connectionPhase != ConnectionPhase.Error
            ) {
                Log.d(tag, "unreachableWatch: no connection after ${after}ms")
                reportUnreachable()
            }
        }
    }

    /**
     * Stops waiting on App Remote and checks Spotify Connect over the Web API.
     * Plays on another active device if found; otherwise parks the start, optionally launches
     * Spotify once, publishes [SpotifyConnectFailure.SpotifyAsleep], and schedules bounded retries.
     */
    fun reportUnreachable() {
        cancelRetry()
        cancelWatch()
        if (!parked) {
            openedForStart = false
            heldRetries = 0
        }
        parked = true
        val wasWaking = wakingSpotify
        wakingSpotify = false
        val held = pendingOperationCount()
        scope.launch {
            val state = readConnectState()
            if (!parked || isConnected() || pendingOperationCount() != held) return@launch
            Log.d(tag, "reportUnreachable: elsewhere=${state?.playsElsewhere == true}")
            if (state != null && state.playsElsewhere) {
                parked = false
                onStartOnOtherDevice(state)
            } else {
                val start = pendingStart()
                val opened = hostContext() != null && start != null && autoOpenedFor !== start && !wasWaking &&
                    openSpotify()
                if (opened) autoOpenedFor = start
                Log.d(tag, "reportUnreachable: openedSpotify=$opened")
                if (opened) PlayTrace.log("spotify opened to wake it")
                val message = if (opened) {
                    applicationContext.resources.getString(R.string.player_spotify_opened)
                } else {
                    SpotifyConnectFailure.SpotifyAsleep.userMessage(applicationContext.resources)
                }
                onPublishError(SpotifyConnectFailure.SpotifyAsleep, message)
            }
        }
        onCancelConnect()
        scheduleHeldRetry()
    }

    /**
     * Schedules the next bounded connect attempt for a parked start with exponential backoff
     * while Yoin remains in the foreground, up to [SPOTIFY_HELD_RETRY_MAX] attempts.
     */
    fun scheduleHeldRetry() {
        if (!parked || hostContext() == null || heldRetries >= SPOTIFY_HELD_RETRY_MAX) return
        val wait = heldRetryDelay(heldRetries++)
        Log.d(tag, "scheduleHeldRetry: try $heldRetries in ${wait}ms")
        scheduleRetry(wait) {
            if (parked && hostContext() != null && !isConnected()) onConnectIfPossible()
        }
    }

    /**
     * Launches the Spotify app without passing a track URI so existing playback is untouched.
     * Returns false when Spotify has no launchable intent or starting it fails.
     */
    fun openSpotify(): Boolean {
        val context = hostContext() ?: applicationContext
        val intent = spotifyLaunchIntent(context) ?: return false
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(intent) }
            .onFailure { Log.w(tag, "openSpotify: launch failed", it) }
            .isSuccess
        if (opened) {
            if (parked) openedForStart = true
            wakingSpotify = true
        }
        return opened
    }

    /**
     * Resolves a parked start on the first reconnect: drops it unless Spotify was opened for it
     * and is currently paused, avoiding cutting into playback the user started directly in Spotify.
     */
    suspend fun settleHeldStart(connected: SpotifyAppRemote) {
        val opened = openedForStart
        val keep = opened && run {
            val state = try {
                withTimeoutOrNull(PLAYER_STATE_LOOK_TIMEOUT_MS) { connected.playerApi.playerState.awaitData() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                null
            }
            // Treat unknown state as playing rather than interrupting active audio.
            state?.isPaused == true
        }
        if (!parked) {
            Log.d(tag, "settleHeldStart: a new start came in meanwhile, leaving it alone")
            return
        }
        parked = false
        openedForStart = false
        Log.d(tag, "settleHeldStart: opened=$opened keep=$keep")
        if (!keep) onDropHeldStart()
    }

    private fun scheduleRetry(delayMs: Long, action: () -> Unit) {
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(delayMs)
            action()
        }
    }

    internal companion object {
        const val COLD_START_AUTH_RETRY_DELAY_MS = 1_200L
        const val CLIENT_ID_BOOTSTRAP_GRACE_MS = 1_500L
        const val TRANSPORT_RETRY_DELAY_MS = 800L
        private const val PLAYER_STATE_LOOK_TIMEOUT_MS = 2_000L
    }
}

/** Delay before declaring an unanswered Spotify start unreachable and waking the Spotify app. */
internal const val SPOTIFY_UNREACHABLE_AFTER_MS = 1_500L

/** Grace window after launching the Spotify app for its first App Remote connection. */
internal const val SPOTIFY_WAKE_GRACE_MS = 8_000L

/** Per-attempt connect timeout while Spotify is waking or a start is parked. */
internal const val SPOTIFY_CONNECT_ATTEMPT_TIMEOUT_MS = 4_000L

/** Timed-out connects in a row before App Remote is reset (cached session dropped, every bind undone). */
internal const val SPOTIFY_CONNECT_TIMEOUTS_BEFORE_RESET = 3

/** Maximum connect attempts for a parked start after showing the asleep hint (~45 s total). */
internal const val SPOTIFY_HELD_RETRY_MAX = 14

/** Quiet connect retries after returning to foreground with nothing queued. */
internal const val SPOTIFY_FOREGROUND_RETRY_MAX = 4

/** Backoff between connects for a held start: 0.8 s, 1.6 s, then every 3.2 s. */
internal fun heldRetryDelay(attempt: Int): Long = (800L shl attempt.coerceAtMost(2))
