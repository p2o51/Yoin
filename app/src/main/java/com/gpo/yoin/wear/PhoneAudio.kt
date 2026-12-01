package com.gpo.yoin.wear

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.shared.wear.WearOutputKind

/** The phone's media output and volume as the watch shows and turns them (the crown is volume by default). */
internal class PhoneAudio(context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    data class Output(val kind: WearOutputKind, val name: String?)

    data class Volume(val level: Int, val max: Int)

    fun output(state: PlaybackState): Output {
        state.castDeviceName?.takeIf { state.isCasting }?.let { return Output(WearOutputKind.CAST, it) }
        state.spotifyDevice?.let { return Output(WearOutputKind.REMOTE_DEVICE, it) }
        val device = routedMediaDevice() ?: return Output(WearOutputKind.PHONE, null)
        return when (device.type) {
            in HEADPHONE_TYPES -> Output(
                WearOutputKind.HEADPHONES,
                device.productName?.toString()?.takeIf { it.isNotBlank() }
            )
            in SPEAKER_TYPES -> Output(
                WearOutputKind.SPEAKER,
                device.productName?.toString()?.takeIf { it.isNotBlank() }
            )
            else -> Output(WearOutputKind.PHONE, null)
        }
    }

    fun volume(): Volume = Volume(
        level = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
        max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
    )

    /**
     * Moves the phone's media volume by [steps] without the phone's own volume panel (the watch shows it).
     * Cast and Spotify Connect devices keep their own volume: not turned from here in P1.
     */
    fun adjust(steps: Int): Volume {
        if (steps != 0) {
            val now = volume()
            val target = (now.level + steps).coerceIn(0, now.max)
            if (target != now.level) audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
        return volume()
    }

    private fun routedMediaDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            return runCatching { audioManager.getAudioDevicesForAttributes(media).firstOrNull() }.getOrNull()
        }
        // Before 13 there is no "where does media go": a connected headset takes media, so it wins.
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.firstOrNull { it.type in HEADPHONE_TYPES } ?: outputs.firstOrNull { it.type in SPEAKER_TYPES }
    }

    private companion object {
        val HEADPHONE_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        val SPEAKER_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
        )
    }
}
