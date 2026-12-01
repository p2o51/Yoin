package com.gpo.yoin.wear.stream

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Headphones or a speaker the watch can play music to (not its own speaker). */
data class WatchHeadset(val name: String?)

/**
 * The watch's audio outputs, as Google's Wear media guidelines ask (docs/wear.md): music plays only on
 * Bluetooth headphones or speakers unless the user picks the watch speaker; with none connected the app offers
 * the system's output switcher (Wear OS 5+) or Bluetooth settings — never an error.
 */
object WatchOutput {
    private val SUITABLE = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST,
    )

    fun headset(context: Context): WatchHeadset? {
        val audio = context.getSystemService(AudioManager::class.java) ?: return null
        return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type in SUITABLE }
            ?.let { WatchHeadset(it.productName?.toString()?.takeIf { name -> name.isNotBlank() }) }
    }

    /** The connected headset, re-emitted as one comes or goes. */
    fun headsets(context: Context): Flow<WatchHeadset?> = callbackFlow {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio == null) {
            send(null)
            awaitClose {}
            return@callbackFlow
        }
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                trySend(headset(context))
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                trySend(headset(context))
            }
        }
        send(headset(context))
        audio.registerAudioDeviceCallback(callback, null)
        awaitClose { audio.unregisterAudioDeviceCallback(callback) }
    }.distinctUntilChanged()

    /**
     * Opens the system's media output switcher, or Bluetooth settings where there is none (Horologist's
     * `launchOutputSelection`). False when neither could be opened.
     */
    fun chooseOutput(context: Context): Boolean = launchOutputSwitcher(context) || launchBluetoothSettings(context)

    private fun launchOutputSwitcher(context: Context): Boolean {
        val intent = Intent(ACTION_MEDIA_OUTPUT)
            .putExtra(EXTRA_PACKAGE_NAME, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Only the system's own switcher: never hand the package name to a look-alike.
        val component = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .firstOrNull { info ->
                val flags = info.activityInfo.applicationInfo.flags
                flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            } ?: return false
        intent.setClassName(component.activityInfo.packageName, component.activityInfo.name)
        return start(context, intent)
    }

    private fun launchBluetoothSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("EXTRA_CONNECTION_ONLY", true)
            .putExtra("EXTRA_CLOSE_ON_CONNECT", true)
            .putExtra("android.bluetooth.devicepicker.extra.FILTER_TYPE", FILTER_TYPE_AUDIO)
        return start(context, intent)
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (error: ActivityNotFoundException) {
        false
    } catch (error: SecurityException) {
        false
    }

    private const val ACTION_MEDIA_OUTPUT = "com.android.settings.panel.action.MEDIA_OUTPUT"
    private const val EXTRA_PACKAGE_NAME = "com.android.settings.panel.extra.PACKAGE_NAME"
    private const val FILTER_TYPE_AUDIO = 1
}
