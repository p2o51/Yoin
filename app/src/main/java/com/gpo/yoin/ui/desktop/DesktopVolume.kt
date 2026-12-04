package com.gpo.yoin.ui.desktop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * The playback bar's volume: [level] 0..1 of the media stream, [muted] when
 * the stream is muted (the slider then reads 0), [adjustable] false where the
 * device's volume is fixed (the control is shown but can't be turned).
 */
@Immutable
internal data class DesktopVolume(
    val level: Float,
    val muted: Boolean = false,
    val adjustable: Boolean = true,
)

/**
 * The system's media volume (STREAM_MUSIC), for the desktop bar: the player
 * has no volume of its own (ReplayGain leaves `player.volume` alone), so the
 * bar turns the same volume the keyboard's volume keys do. Cast and Spotify
 * Connect devices keep their own volume (the Devices sheet). Follows changes
 * made elsewhere (keys, the system panel) while it is in composition.
 */
internal class SystemMediaVolume(context: Context) {
    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)

    var state: DesktopVolume by mutableStateOf(read())
        private set

    fun refresh() {
        state = read()
    }

    /** Sets the volume to [fraction] of the stream's steps (rounded); unmutes. */
    fun set(fraction: Float) {
        val manager = audioManager ?: return
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = (fraction.coerceIn(0f, 1f) * max).roundToInt()
        runCatching {
            if (manager.isStreamMute(AudioManager.STREAM_MUSIC) && target > 0) {
                manager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            }
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
        refresh()
    }

    fun toggleMute() {
        val manager = audioManager ?: return
        runCatching { manager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0) }
        refresh()
    }

    private fun read(): DesktopVolume {
        val manager = audioManager ?: return DesktopVolume(level = 1f, adjustable = false)
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val level = manager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        return DesktopVolume(
            level = level.coerceIn(0f, 1f),
            muted = manager.isStreamMute(AudioManager.STREAM_MUSIC),
            adjustable = !manager.isVolumeFixed,
        )
    }
}

/** A [SystemMediaVolume] that follows the system's volume and mute broadcasts while composed. */
@Composable
internal fun rememberSystemMediaVolume(): SystemMediaVolume {
    val context = LocalContext.current
    val volume = remember(context) { SystemMediaVolume(context.applicationContext) }
    DisposableEffect(volume) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = volume.refresh()
        }
        val filter = IntentFilter().apply {
            addAction(VolumeChangedAction)
            addAction(StreamMuteChangedAction)
        }
        // System broadcasts reach a not-exported receiver.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        volume.refresh()
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return volume
}

// AudioManager's (hidden) broadcasts for a stream's volume and mute changing.
private const val VolumeChangedAction = "android.media.VOLUME_CHANGED_ACTION"
private const val StreamMuteChangedAction = "android.media.STREAM_MUTE_CHANGED_ACTION"
