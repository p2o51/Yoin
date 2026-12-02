package com.gpo.yoin.player

import android.content.Context
import android.util.Log
import com.gpo.yoin.data.source.spotify.SpotifyAuthConfig
import com.gpo.yoin.data.source.spotify.SpotifyContentItem
import com.gpo.yoin.data.source.spotify.SpotifyContentPage
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.LibraryState
import com.spotify.protocol.types.ListItem
import com.spotify.protocol.types.PlayerContext
import com.spotify.protocol.types.PlayerState
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Low-level App Remote IPC session: manages the SDK connection handshake, `PlayerState` and
 * `PlayerContext` subscriptions, and read-only IPC queries (`libraryState`, `contentChildren`,
 * and debug probe connections).
 */
internal class SpotifyRemoteSession(
    private val scope: CoroutineScope,
    private val appRemote: AppRemoteConnector,
    private val clientIdProvider: () -> String,
    private val onPlayerState: (PlayerState) -> Unit,
    private val onPlayerStateError: (Throwable) -> Unit,
    private val onPlayerContext: (PlayerContext) -> Unit,
) {
    private val tag = "SpotifyAppRemotePlayer"

    var current: SpotifyAppRemote? = null
        private set

    private var playerStateSubscription: Subscription<PlayerState>? = null
    private var playerContextSubscription: Subscription<PlayerContext>? = null

    val isConnected: Boolean
        get() = current?.isConnected == true

    /** Opens an App Remote IPC connection, disconnecting any leaked remote if cancelled in flight. */
    suspend fun connect(
        context: Context,
        clientId: String,
    ): SpotifyAppRemote = suspendCancellableCoroutine { continuation ->
        val completed = AtomicBoolean(false)
        // Reuse the PKCE OAuth redirect URI so App Remote matches the whitelisted Dashboard URI.
        val params = ConnectionParams.Builder(clientId)
            .setRedirectUri(SpotifyAuthConfig.REDIRECT_URI)
            .showAuthView(true)
            .build()
        appRemote.connect(
            context,
            params,
            object : Connector.ConnectionListener {
                override fun onConnected(spotifyAppRemote: SpotifyAppRemote) {
                    if (completed.compareAndSet(false, true)) {
                        continuation.resume(spotifyAppRemote) { _, _, _ ->
                            Log.d(tag, "connect: cancelled before delivery, disconnecting remote")
                            appRemote.disconnect(spotifyAppRemote)
                        }
                    } else {
                        Log.d(tag, "connect: ignoring duplicate onConnected callback")
                    }
                }

                override fun onFailure(throwable: Throwable) {
                    if (completed.compareAndSet(false, true)) {
                        continuation.resumeWithException(throwable)
                    } else {
                        Log.d(tag, "connect: ignoring late failure callback", throwable)
                    }
                }
            },
        )
    }

    /** Adopts [connected] as the active remote and subscribes to both state and context streams. */
    fun attach(connected: SpotifyAppRemote) {
        current = connected
        subscribe(connected)
    }

    /** (Re-)subscribes to `PlayerState` and `PlayerContext` on an already-connected [connected] remote. */
    fun subscribe(connected: SpotifyAppRemote) {
        subscribeToPlayerState(connected)
        subscribeToPlayerContext(connected)
    }

    /** Cancels subscriptions and disconnects the active remote, if any. */
    fun disconnect() {
        playerStateSubscription?.cancel()
        playerStateSubscription = null
        playerContextSubscription?.cancel()
        playerContextSubscription = null
        current?.let(appRemote::disconnect)
        current = null
    }

    /** Disconnects a connected remote that was never attached (e.g. cancelled during held-start settlement). */
    fun disconnectUnattached(connected: SpotifyAppRemote) {
        appRemote.disconnect(connected)
    }

    /** Reads Spotify's local IPC library state for a track or album [uri] without using the Web API. */
    suspend fun libraryState(uri: String): Result<LibraryState> = withContext(Dispatchers.Main.immediate) {
        val connected = current?.takeIf { it.isConnected }
            ?: return@withContext Result.failure(IllegalStateException("App Remote is not connected"))
        try {
            val state = withTimeout(LIBRARY_STATE_TIMEOUT_MS) { connected.userApi.getLibraryState(uri).awaitData() }
            state?.let { Result.success(it) } ?: Result.failure(IllegalStateException("No library state for $uri"))
        } catch (timeout: TimeoutCancellationException) {
            Result.failure(timeout)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Reads children of [uri] via App Remote's ContentApi, waiting briefly for an active connection. */
    suspend fun contentChildren(
        uri: String,
        limit: Int,
        offset: Int,
        wantsConnection: () -> Boolean,
        ensureConnecting: () -> Unit,
    ): Result<SpotifyContentPage> = withContext(Dispatchers.Main.immediate) {
        if (!isConnected && wantsConnection()) {
            ensureConnecting()
            withTimeoutOrNull(CONTENT_CONNECT_WAIT_MS) {
                while (!isConnected) delay(CONNECTION_POLL_MS)
            }
        }
        val connected = current?.takeIf { it.isConnected }
            ?: return@withContext Result.failure(IllegalStateException("App Remote is not connected"))
        val parent = ListItem(uri, uri, null, "", "", false, true)
        try {
            val page = withTimeout(CONTENT_READ_TIMEOUT_MS) {
                connected.contentApi.getChildrenOfItem(parent, limit, offset).awaitData()
            } ?: return@withContext Result.failure(IllegalStateException("No content for $uri"))
            Result.success(
                SpotifyContentPage(
                    items = page.items.orEmpty().mapNotNull { item ->
                        val itemUri = item?.uri ?: return@mapNotNull null
                        SpotifyContentItem(
                            uri = itemUri,
                            title = item.title.orEmpty(),
                            subtitle = item.subtitle.orEmpty(),
                            imageUrl = item.imageUri?.raw?.takeIf { it.startsWith("https://") },
                            playable = item.playable,
                        )
                    },
                    total = page.total,
                ),
            )
        } catch (timeout: TimeoutCancellationException) {
            Result.failure(timeout)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /**
     * Runs [block] with an App Remote connection for the debug library-state probe without
     * altering caller connection intent, closing the temporary connection afterward if unused.
     */
    suspend fun <T> withProbeConnection(
        timeoutMs: Long,
        clientIdGraceMs: Long,
        hasHost: () -> Boolean,
        shouldKeepAfterProbe: () -> Boolean,
        connectIfPossible: () -> Unit,
        closeTemporary: () -> Unit,
        block: suspend (ProbeConnection) -> T,
    ): ProbeRun<T> = withContext(Dispatchers.Main.immediate) {
        if (isConnected) {
            return@withContext ProbeRun(block(ProbeConnection.Connected), ProbeLeft.AsFound)
        }
        if (!awaitClientId(clientIdGraceMs)) {
            return@withContext ProbeRun(block(ProbeConnection.NoClientId), ProbeLeft.NotConnected)
        }
        connectIfPossible()
        val connected = withTimeoutOrNull(timeoutMs) {
            while (!isConnected) delay(CONNECTION_POLL_MS)
            true
        } ?: false
        var closed = false
        val value = try {
            block(
                when {
                    connected -> ProbeConnection.Connected
                    !hasHost() -> ProbeConnection.NoHost
                    else -> ProbeConnection.TimedOut
                },
            )
        } finally {
            if (!shouldKeepAfterProbe()) {
                closeTemporary()
                closed = true
            }
        }
        val left = when {
            !connected -> ProbeLeft.NotConnected
            closed -> ProbeLeft.Closed
            else -> ProbeLeft.Kept
        }
        ProbeRun(value, left)
    }

    private suspend fun awaitClientId(graceMs: Long): Boolean = clientIdProvider().isNotBlank() ||
        withTimeoutOrNull(graceMs) {
            while (clientIdProvider().isBlank()) delay(CONNECTION_POLL_MS)
            true
        } == true

    private fun subscribeToPlayerState(connected: SpotifyAppRemote) {
        Log.d(tag, "subscribeToPlayerState")
        playerStateSubscription?.cancel()
        playerStateSubscription = connected.playerApi.subscribeToPlayerState()
            .setEventCallback { playerState ->
                scope.launch { onPlayerState(playerState) }
            }
            .setLifecycleCallback(
                object : Subscription.LifecycleCallback {
                    override fun onStart() = Unit
                    override fun onStop() = Unit
                },
            ) as Subscription<PlayerState>
        playerStateSubscription?.setErrorCallback { throwable ->
            scope.launch {
                Log.w(tag, "playerState subscription error", throwable)
                onPlayerStateError(throwable)
            }
        }
    }

    private fun subscribeToPlayerContext(connected: SpotifyAppRemote) {
        playerContextSubscription?.cancel()
        playerContextSubscription = connected.playerApi.subscribeToPlayerContext()
            .setEventCallback { ctx ->
                scope.launch { onPlayerContext(ctx) }
            }
            .setLifecycleCallback(
                object : Subscription.LifecycleCallback {
                    override fun onStart() = Unit
                    override fun onStop() = Unit
                },
            ) as Subscription<PlayerContext>
        playerContextSubscription?.setErrorCallback { throwable ->
            scope.launch {
                Log.w(tag, "playerContext subscription error", throwable)
            }
        }
    }

    private companion object {
        const val LIBRARY_STATE_TIMEOUT_MS = 3_000L
        const val CONTENT_CONNECT_WAIT_MS = 4_000L
        const val CONTENT_READ_TIMEOUT_MS = 8_000L
        const val CONNECTION_POLL_MS = 100L
    }
}
