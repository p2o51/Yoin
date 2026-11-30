package com.gpo.yoin.wear.stream

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.concurrent.futures.await
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.gpo.yoin.shared.wear.WearContinue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the watch's own player holds, for the screens (docs/wear.md, P2). */
data class WatchSession(
    val track: WatchTrack,
    /** The album or playlist the queue came from (what "play on phone" starts there). */
    val context: WearContinue?,
    /** The player means to play (holds through buffering and a suppressed start). */
    val playing: Boolean,
    val buffering: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    /** Wall clock when [positionMs] was read. */
    val snapshotAtMs: Long,
    /** Waiting for headphones: no suitable output, the speaker not chosen. */
    val waitingForHeadset: Boolean,
    val failure: StreamFailure?,
)

/**
 * The screens' handle on [WatchPlayerService]: a Media3 [MediaController] connected on first use (or at once
 * when the service already runs), its state as [session].
 */
class WatchPlayback(context: Context) {
    private val app = context.applicationContext
    private val connecting = Mutex()
    private var controller: MediaController? = null
    private val _session = MutableStateFlow<WatchSession?>(null)
    val session: StateFlow<WatchSession?> = _session.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    /** Connects now if the player already runs (a session to show); otherwise waits for the first start. */
    suspend fun attachIfRunning() {
        if (WatchPlayerService.current != null) connect()
    }

    private suspend fun connect(): MediaController = connecting.withLock {
        controller?.takeIf { it.isConnected }?.let { return it }
        val token = SessionToken(app, ComponentName(app, WatchPlayerService::class.java))
        val built = MediaController.Builder(app, token).buildAsync().await()
        built.addListener(listener)
        controller = built
        publish(built)
        built
    }

    /** Plays [tracks] from [index] at [positionMs]; [continued] = the first song came over from the phone. */
    suspend fun start(
        tracks: List<WatchTrack>,
        index: Int,
        positionMs: Long,
        context: WearContinue?,
        continued: Boolean,
    ) {
        val player = connect()
        val items = tracks.mapIndexed { i, track -> WatchMedia.item(track, context, continued && i == index) }
        player.setMediaItems(items, index.coerceIn(0, items.lastIndex), positionMs.coerceAtLeast(0L))
        player.prepare()
        player.play()
    }

    fun setPlaying(playing: Boolean) {
        val player = controller ?: return
        if (playing) {
            // After an error the player sits idle: prepare again (a retry).
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        } else {
            player.pause()
        }
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    /** The song moved to the phone: the watch stops (its history row is the phone's). */
    fun handOff() {
        val player = controller ?: return
        player.sendCustomCommand(SessionCommand(WatchPlayerService.COMMAND_HAND_OFF, Bundle.EMPTY), Bundle.EMPTY)
    }

    /** The user chose the watch speaker over headphones. */
    fun allowSpeaker() {
        controller?.sendCustomCommand(
            SessionCommand(WatchPlayerService.COMMAND_ALLOW_SPEAKER, Bundle.EMPTY),
            Bundle.EMPTY,
        )
    }

    fun stop() {
        controller?.let {
            it.stop()
            it.clearMediaItems()
        }
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }

    private fun publish(player: Player) {
        val item: MediaItem? = player.currentMediaItem
        val track = item?.let(WatchMedia::track)
        _session.value = if (track == null) {
            null
        } else {
            WatchSession(
                track = track,
                context = WatchMedia.context(item),
                playing = player.playWhenReady,
                buffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: track.durationMs,
                snapshotAtMs = System.currentTimeMillis(),
                waitingForHeadset = player.playWhenReady &&
                    player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT,
                failure = player.playerError?.let(::failureOf),
            )
        }
    }

    companion object {
        fun failureOf(error: PlaybackException): StreamFailure {
            var cause: Throwable? = error
            while (cause != null) {
                if (cause is StreamException) return cause.failure
                cause = cause.cause
            }
            return when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                -> StreamFailure.OFFLINE
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
                -> StreamFailure.SIGNED_OUT
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> StreamFailure.NOT_FOUND
                else -> StreamFailure.FAILED
            }
        }
    }
}
