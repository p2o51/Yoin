package com.gpo.yoin.data.inbox

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Inbox's entitlement until billing is wired: always free in a release build. A debug build can flip it to
 * unlimited from the capacity page's debug switch, to try the 已归档 section on a device; the switch is kept in
 * this device's preferences and read nowhere else.
 */
class InboxEntitlementStore(context: Context, private val debug: Boolean) : InboxEntitlement {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _unlimited = MutableStateFlow(debug && prefs.getBoolean(KEY_DEBUG_UNLIMITED, false))

    /** The debug switch's state (false, and not shown, in a release build). */
    val debugUnlimited: StateFlow<Boolean> = _unlimited.asStateFlow()

    override fun isUnlimited(): Boolean = _unlimited.value

    override fun unlimitedChanges(): Flow<Boolean> = debugUnlimited

    fun setDebugUnlimited(on: Boolean) {
        if (!debug) return
        prefs.edit { putBoolean(KEY_DEBUG_UNLIMITED, on) }
        _unlimited.value = on
    }

    /** Whether the free Inbox's one-time "archived items aren't kept" note has been read. */
    fun archiveNoteSeen(): Boolean = prefs.getBoolean(KEY_ARCHIVE_NOTE_SEEN, false)

    fun markArchiveNoteSeen() {
        prefs.edit { putBoolean(KEY_ARCHIVE_NOTE_SEEN, true) }
    }

    private companion object {
        const val PREFS = "yoin_inbox"
        const val KEY_DEBUG_UNLIMITED = "debug_unlimited"
        const val KEY_ARCHIVE_NOTE_SEEN = "archive_note_seen"
    }
}
