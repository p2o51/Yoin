package com.gpo.yoin.player

import android.content.Context
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.PlayerApi
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.client.ErrorCallback
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.Empty
import com.spotify.protocol.types.PlayerContext
import com.spotify.protocol.types.PlayerState
import io.mockk.every
import io.mockk.mockk

/**
 * Shared configurable [AppRemoteConnector] fake for Spotify App Remote tests.
 *
 * When [answers] is true (the default), connects succeed immediately unless [holdConnects]
 * is enabled. When [answers] is false, connects fail with [failWith], queue while
 * [holdConnects] is true, or stay silent (simulating an asleep Spotify app).
 * [aborted] counts attempts torn down before they connected; [resets] counts hard resets.
 */
internal class FakeAppRemote(
    var answers: Boolean = true,
) : AppRemoteConnector {
    var connects: Int = 0
    var aborted: Int = 0
    var resets: Int = 0
    var failWith: Throwable? = null
    var holdConnects: Boolean = false
    var holdStateRead: Boolean = false
    var initialState: PlayerState? = null

    val closed: MutableList<SpotifyAppRemote> = mutableListOf()
    val playerStates: MutableList<Subscription.EventCallback<PlayerState>> = mutableListOf()
    val playerContexts: MutableList<Subscription.EventCallback<PlayerContext>> = mutableListOf()
    val played: MutableList<String> = mutableListOf()
    val startedAt: MutableList<String> = mutableListOf()
    val queued: MutableList<String> = mutableListOf()
    val seeks: MutableList<Long> = mutableListOf()
    var pauses: Int = 0
    var resumes: Int = 0
    val playFailures: ArrayDeque<Throwable> = ArrayDeque()

    val remote: SpotifyAppRemote = mockk(relaxed = true)
    private val playerApi: PlayerApi = mockk(relaxed = true)
    private val heldConnects: MutableList<Connector.ConnectionListener> = mutableListOf()
    private var heldRead: (() -> Unit)? = null

    init {
        every { remote.isConnected } returns true
        every { remote.playerApi } returns playerApi
        every { playerApi.subscribeToPlayerState() } answers { subscription(playerStates, initialState) }
        every { playerApi.subscribeToPlayerContext() } answers { subscription(playerContexts) }
        every { playerApi.playerState } answers { stateRead() }
        every { playerApi.play(any<String>()) } answers {
            played += firstArg<String>()
            answeredEmpty(playFailures.removeFirstOrNull())
        }
        every { playerApi.skipToIndex(any<String>(), any<Int>()) } answers {
            startedAt += "${firstArg<String>()}@${secondArg<Int>()}"
            answeredEmpty(null)
        }
        every { playerApi.pause() } answers {
            pauses++
            answeredEmpty(null)
        }
        every { playerApi.resume() } answers {
            resumes++
            answeredEmpty(null)
        }
        every { playerApi.seekTo(any()) } answers {
            seeks += firstArg<Long>()
            answeredEmpty(null)
        }
        every { playerApi.queue(any<String>()) } answers {
            queued += firstArg<String>()
            answeredEmpty(null)
        }
    }

    override fun connect(
        context: Context,
        params: ConnectionParams,
        listener: Connector.ConnectionListener,
    ): AppRemotePendingConnect {
        connects++
        var settled = false
        when {
            holdConnects -> heldConnects += listener
            answers -> {
                settled = true
                listener.onConnected(remote)
            }
            failWith != null -> {
                settled = true
                listener.onFailure(failWith)
            }
            else -> Unit
        }
        var abortedOnce = false
        return AppRemotePendingConnect {
            if (!settled && !abortedOnce) {
                abortedOnce = true
                aborted++
            }
        }
    }

    override fun resetPendingConnects() {
        resets++
    }

    override fun disconnect(remote: SpotifyAppRemote) {
        closed += remote
    }

    /** Completes all currently held connect listeners without changing [answers] or [holdConnects]. */
    fun completeConnect() {
        heldConnects.toList().also { heldConnects.clear() }.forEach { it.onConnected(remote) }
    }

    /** Completes all currently held connect listeners and allows subsequent connects to succeed immediately. */
    fun answerHeldConnects() {
        answers = true
        holdConnects = false
        completeConnect()
    }

    /** Emits [state] to the most recent PlayerState subscription callback, if any. */
    fun report(state: PlayerState) {
        playerStates.lastOrNull()?.onEvent(state)
    }

    /** Delivers the held direct [PlayerApi.getPlayerState] read, if any. */
    fun answerStateRead() {
        heldRead?.invoke()
        heldRead = null
    }

    private fun stateRead(): CallResult<PlayerState> {
        if (!holdStateRead) return answered(initialState)
        val result = mockk<CallResult<PlayerState>>(relaxed = true)
        every { result.setResultCallback(any()) } answers {
            val callback = firstArg<CallResult.ResultCallback<PlayerState>>()
            heldRead = { callback.onResult(initialState) }
            result
        }
        every { result.setErrorCallback(any<ErrorCallback>()) } returns result
        return result
    }

    private fun answeredEmpty(failure: Throwable?): CallResult<Empty> {
        val result = mockk<CallResult<Empty>>(relaxed = true)
        every { result.setResultCallback(any()) } answers {
            if (failure == null) firstArg<CallResult.ResultCallback<Empty>>().onResult(Empty())
            result
        }
        every { result.setErrorCallback(any()) } answers {
            if (failure != null) firstArg<ErrorCallback>().onError(failure)
            result
        }
        return result
    }

    private fun <T> answered(data: T?): CallResult<T> {
        val result = mockk<CallResult<T>>(relaxed = true)
        every { result.setResultCallback(any()) } answers {
            firstArg<CallResult.ResultCallback<T>>().onResult(data)
            result
        }
        every { result.setErrorCallback(any<ErrorCallback>()) } returns result
        return result
    }

    private fun <T> subscription(
        callbacks: MutableList<Subscription.EventCallback<T>>,
        initial: T? = null,
    ): Subscription<T> {
        val subscription = mockk<Subscription<T>>(relaxed = true)
        every { subscription.setEventCallback(any()) } answers {
            val callback = firstArg<Subscription.EventCallback<T>>()
            callbacks += callback
            initial?.let(callback::onEvent)
            subscription
        }
        every { subscription.setLifecycleCallback(any()) } returns subscription
        return subscription
    }
}
