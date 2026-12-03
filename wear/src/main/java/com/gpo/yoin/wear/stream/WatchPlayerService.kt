package com.gpo.yoin.wear.stream

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import com.gpo.yoin.shared.wear.WearChange
import com.gpo.yoin.shared.wear.WearPlayLog
import com.gpo.yoin.wear.WearActivity
import com.gpo.yoin.wear.data.PhoneLink
import com.gpo.yoin.wear.ongoing.PhoneChip
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Yoin's own player on the watch (docs/wear.md, P2): Media3 ExoPlayer behind a [MediaSession], so the system's
 * media controls, the ongoing-activity chip and headphone buttons drive it like any Wear media app.
 *
 * - **Never the watch speaker by default** — `setSuppressPlaybackOnUnsuitableOutput`: with no Bluetooth headset
 *   the player waits (suppressed) and the app offers the output switcher; it starts by itself once one connects.
 *   The speaker only after the user picks it ([COMMAND_ALLOW_SPEAKER]).
 * - **Streams through token-free URIs** ([WatchMedia]) resolved to signed URLs only in the data source; reported
 *   URIs stay token-free.
 * - **Big buffer, Wi‑Fi / LTE while playing** ([WatchNetwork.HighBandwidth]): the radio fills minutes at a time
 *   and sleeps in between; the request is let go a minute after playback stops.
 * - **Counts its plays** ([WearPlayLog], the phone's rule) and files each for the phone ([WearChange.Played]
 *   through the inbox that waits for the phone), which records history and scrobbles — once.
 */
@OptIn(UnstableApi::class)
class WatchPlayerService : MediaSessionService() {
    private lateinit var session: MediaSession
    private lateinit var network: WatchNetwork.HighBandwidth
    private lateinit var link: PhoneLink
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val okHttp by lazy { OkHttpClient.Builder().build() }
    private val playLog = WearPlayLog(monotonicMs = SystemClock::elapsedRealtime, wallMs = System::currentTimeMillis)
    private var entry = 0
    private var continuedConsumed = false
    private val recent = object : LinkedHashMap<String, MediaItem>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaItem>?) = size > 6
    }
    private val evaluate = Runnable { report() }
    private val letNetworkGo = Runnable { network.release() }

    override fun onCreate() {
        super.onCreate()
        current = this
        network = WatchNetwork.HighBandwidth(this)
        link = PhoneLink(this)
        val logins = WatchLogins.get(this)
        val resolver = StreamResolver(logins, StreamCatalog(logins))
        val upstream = OkHttpDataSource.Factory(okHttp)
        val dataSource = ResolvingDataSource.Factory(upstream, TokenResolver(resolver))
        val bitmaps = CacheBitmapLoader(
            DataSourceBitmapLoader.Builder(this)
                .setDataSourceFactory(dataSource)
                .setMaximumOutputDimension(StreamResolver.COVER_PX)
                .build(),
        )
        session = MediaSession.Builder(this, buildPlayer(dataSource, suppressOnSpeaker = true))
            .setCallback(Callback(dataSource))
            .setBitmapLoader(bitmaps)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, WearActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
    }

    private fun buildPlayer(dataSource: ResolvingDataSource.Factory, suppressOnSpeaker: Boolean): ExoPlayer {
        val load = DefaultLoadControl.Builder()
            // Audio is small: fill minutes at once so the radio can sleep between bursts.
            .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_BUFFER_MS, REBUFFER_MS)
            .build()
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setLoadControl(load)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSuppressPlaybackOnUnsuitableOutput(suppressOnSpeaker)
            .build()
            .also { it.addListener(listener) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            entry++
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) continuedConsumed = false
            mediaItem?.let { recent[it.mediaId] = it }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            report()
            val active = player.isPlaying ||
                (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
            // The watch's own media notification is its chip now (docs/wear.md): the phone's Yoin chip goes.
            val holds = player.playWhenReady && player.mediaItemCount > 0
            if (holds && !playingNow) PhoneChip.cancel(this@WatchPlayerService)
            playingNow = holds
            if (active) {
                handler.removeCallbacks(letNetworkGo)
                network.acquire()
            } else if (network.held) {
                handler.removeCallbacks(letNetworkGo)
                handler.postDelayed(letNetworkGo, NETWORK_GRACE_MS)
            }
        }
    }

    /** Feeds the play log the player's state and files what it counts. */
    private fun report() {
        handler.removeCallbacks(evaluate)
        val player = session.player
        val item = player.currentMediaItem
        val track = item?.let(WatchMedia::track)
        val snapshot = if (track != null && player.playbackState != Player.STATE_IDLE) {
            ScrobbleSnapshot(
                profileId = track.profileId,
                songId = track.rawId,
                playKey = "e$entry",
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: track.durationMs,
            )
        } else {
            null
        }
        if (snapshot != null && item != null && WatchMedia.continued(item) && !continuedConsumed) {
            continuedConsumed = true
            playLog.continued(snapshot.playKey)
        }
        playLog.update(snapshot).forEach { record ->
            val played = recent["subsonic:${record.songId}"] ?: item ?: return@forEach
            val playedTrack = WatchMedia.track(played) ?: return@forEach
            val change = WearChange.Played(
                startedAtMs = record.startedAtMs,
                durationMs = playedTrack.durationMs,
                counted = record.counted,
                title = playedTrack.title,
                artist = playedTrack.artist.orEmpty(),
                album = playedTrack.album.orEmpty(),
                albumId = playedTrack.albumId,
                coverArtId = playedTrack.coverArtId,
                context = WatchMedia.context(played),
            )
            // Kept on the watch until the phone applies it (offline included), then deleted there.
            scope.launch {
                val filed = link.write(record.profileId, playedTrack.trackId, change)
                Log.i(TAG, "Watch play ${playedTrack.trackId} counted=${record.counted} filed=$filed")
            }
        }
        playLog.msUntilCount()?.let { handler.postDelayed(evaluate, it + 250L) }
    }

    /** The song moves to the phone: its history is the phone's; the watch stops and lets go of the queue. */
    private fun handOff() {
        playLog.handOff()
        session.player.stop()
        session.player.clearMediaItems()
        report()
    }

    /** The user chose the watch speaker: the same queue on a player that doesn't hold back for headphones. */
    private fun allowSpeaker(dataSource: ResolvingDataSource.Factory) {
        val old = session.player
        val items = (0 until old.mediaItemCount).map(old::getMediaItemAt)
        val index = old.currentMediaItemIndex
        val position = old.currentPosition
        val next = buildPlayer(dataSource, suppressOnSpeaker = false)
        session.player = next
        old.removeListener(listener)
        old.release()
        if (items.isNotEmpty()) {
            next.setMediaItems(items, index, position)
            next.prepare()
            next.play()
        }
    }

    /** The account was removed or changed on the phone (docs/wear.md, revocation). */
    fun revoked(profileIds: Set<String>) {
        val track = session.player.currentMediaItem?.let(WatchMedia::track) ?: return
        if (track.profileId in profileIds) {
            session.player.stop()
            session.player.clearMediaItems()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session.player
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        current = null
        playingNow = false
        handler.removeCallbacksAndMessages(null)
        network.release()
        scope.cancel()
        session.player.release()
        session.release()
        super.onDestroy()
    }

    private inner class Callback(private val dataSource: ResolvingDataSource.Factory) : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            // Yoin's own controller (same package) may move the song to the phone or allow the speaker.
            if (controller.packageName == packageName) {
                commands.add(SessionCommand(COMMAND_HAND_OFF, Bundle.EMPTY))
                commands.add(SessionCommand(COMMAND_ALLOW_SPEAKER, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                COMMAND_HAND_OFF -> handOff()
                COMMAND_ALLOW_SPEAKER -> allowSpeaker(dataSource)
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map(WatchMedia::withStreamUri).toMutableList())
    }

    /** `yoin-stream://` / `yoin-cover://` → the signed Subsonic URL, at load time only. */
    private class TokenResolver(private val resolver: StreamResolver) : ResolvingDataSource.Resolver {
        override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
            val scheme = dataSpec.uri.scheme
            if (scheme != WatchMedia.STREAM_SCHEME && scheme != WatchMedia.COVER_SCHEME) return dataSpec
            return try {
                dataSpec.withUri(resolver.resolve(dataSpec.uri))
            } catch (error: StreamException) {
                throw IOException("Not signed in for ${dataSpec.uri.authority}", error)
            }
        }

        /** Errors and analytics name the token-free URI, never the signed one. */
        override fun resolveReportedUri(uri: Uri): Uri = uri
    }

    companion object {
        /** Yoin's controller: the song moves to the phone (stop, history left to the phone). */
        const val COMMAND_HAND_OFF = "com.gpo.yoin.wear.HAND_OFF"

        /** Yoin's controller: the user chose the watch speaker. */
        const val COMMAND_ALLOW_SPEAKER = "com.gpo.yoin.wear.ALLOW_SPEAKER"

        private const val MIN_BUFFER_MS = 60_000
        private const val MAX_BUFFER_MS = 180_000
        private const val START_BUFFER_MS = 2_500
        private const val REBUFFER_MS = 5_000
        private const val NETWORK_GRACE_MS = 60_000L
        private const val TAG = "WatchPlayer"

        /** The running service, for revocation from the data listener. */
        @Volatile
        var current: WatchPlayerService? = null
            private set

        /**
         * The watch's own player means to play (a queue and play pressed, also while it waits for headphones);
         * then the phone's Yoin chip ([PhoneChip]) stays down. Read off the main thread by the data listener.
         */
        @Volatile
        var playingNow: Boolean = false
            private set
    }
}
