package com.gpo.yoin.data.openin

import android.content.Context
import androidx.core.content.edit
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Settings › Features and appearance › Music links › Detect music links in clipboard (on by default), and
 * what the clipboard check remembers between foregrounds: the timestamp of the last clip it looked at and a
 * hash of the last link it offered. Never the clip itself. Kept on this device only.
 *
 * Settings › Smart assist › Music links › each app whose links Yoin reads (owner 2026-12-02: all on by default):
 * the services turned off, by [YoinMusicLinkService] name, so a service added later starts on. A link from a
 * service that is off is left alone by the clipboard check and by "Open in Yoin".
 */
class OpenInSettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val enabled = MutableStateFlow(prefs.getBoolean(KEY_CLIPBOARD_ENABLED, true))

    val clipboardDetectionEnabled: StateFlow<Boolean> = enabled.asStateFlow()

    fun setClipboardDetectionEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_CLIPBOARD_ENABLED, value) }
        enabled.value = value
    }

    private val disabled = MutableStateFlow(prefs.getStringSet(KEY_DISABLED_SERVICES, null).orEmpty().toSet())

    /** The [YoinMusicLinkService] names whose links are left alone; empty by default (every service on). */
    val disabledServices: StateFlow<Set<String>> = disabled.asStateFlow()

    fun isServiceEnabled(service: YoinMusicLinkService): Boolean = service.name !in disabled.value

    /** [serviceName]: a [YoinMusicLinkService] name. */
    fun setServiceEnabled(serviceName: String, value: Boolean) {
        val next = if (value) disabled.value - serviceName else disabled.value + serviceName
        prefs.edit { putStringSet(KEY_DISABLED_SERVICES, next) }
        disabled.value = next
    }

    var lastSeenClipTimestampMs: Long?
        get() = prefs.getLong(KEY_LAST_SEEN_TIMESTAMP, -1L).takeIf { it >= 0L }
        set(value) = prefs.edit {
            if (value == null) remove(KEY_LAST_SEEN_TIMESTAMP) else putLong(KEY_LAST_SEEN_TIMESTAMP, value)
        }

    var lastHandledLinkHash: String?
        get() = prefs.getString(KEY_LAST_HANDLED_HASH, null)
        set(value) = prefs.edit { putString(KEY_LAST_HANDLED_HASH, value) }

    private companion object {
        const val PREFS_NAME = "yoin_open_in"
        const val KEY_CLIPBOARD_ENABLED = "clipboard_enabled"
        const val KEY_LAST_SEEN_TIMESTAMP = "clipboard_last_seen_timestamp"
        const val KEY_LAST_HANDLED_HASH = "clipboard_last_handled_hash"
        const val KEY_DISABLED_SERVICES = "disabled_link_services"
    }
}
