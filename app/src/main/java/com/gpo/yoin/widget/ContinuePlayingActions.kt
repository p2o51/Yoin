package com.gpo.yoin.widget

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.gpo.yoin.player.OpenNowPlayingActivity
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The play key and the next key of Continue playing. */
internal enum class WidgetTransport { Resume, Toggle, Next }

/**
 * Pause / play / next on a player that is already loaded and reachable through its media session (Media3,
 * MusicKit), without bringing Yoin forward: the widget's broadcast lets the player's service come back to the
 * foreground (a widget tap is an exemption from the background start limits). If the player went away since the
 * widget was drawn (the process was killed), the invisible [WidgetPlayActivity] takes the command instead.
 *
 * Glance creates this reflectively: keep the zero-argument constructor (proguard-rules.pro).
 */
class WidgetTransportAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val command = parameters[CommandKey]?.let { runCatching { WidgetTransport.valueOf(it) }.getOrNull() } ?: return
        val handled = withContext(Dispatchers.Main) {
            val playback = WidgetNowPlaying.playback
            val live = WidgetNowPlaying.live
            if (playback == null || live == null || !live.controllableInBackground) return@withContext false
            when (command) {
                WidgetTransport.Toggle -> if (live.playing) playback.pause() else playback.resume()
                WidgetTransport.Next -> playback.skipNext()
                WidgetTransport.Resume -> playback.resume()
            }
            true
        }
        if (!handled) {
            runCatching { context.startActivity(WidgetPlayIntents.transport(context, command)) }
                .onFailure { Log.w(TAG, "No player to take $command", it) }
            // Draw what is true now (the player is gone: the resume state, whose key goes through the Activity).
            runSuspendCatching { PlayWidget().reload(context, glanceId) }
        }
    }

    companion object {
        val CommandKey = ActionParameters.Key<String>("widget_transport")
        private const val TAG = "WidgetTransport"
    }
}

/** The Continue playing intents that start an Activity. Each carries a unique data URI so PendingIntents never merge. */
internal object WidgetPlayIntents {
    const val EXTRA_TRANSPORT = "widget_transport"

    /** The invisible host for a cold resume, or for a command Spotify's App Remote must have a host for. */
    fun transport(context: Context, command: WidgetTransport): Intent =
        Intent(context, WidgetPlayActivity::class.java)
            .setData("yoin-widget://transport/${command.name}".toUri())
            .putExtra(EXTRA_TRANSPORT, command.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

    /** Now Playing over Yoin as it was (the media notification's own tap). */
    fun nowPlaying(context: Context): Intent =
        Intent(context, OpenNowPlayingActivity::class.java)
            .setData("yoin-widget://now-playing".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
