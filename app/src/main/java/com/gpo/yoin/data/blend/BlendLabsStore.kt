package com.gpo.yoin.data.blend

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Device-local Yoin Labs toggle for Yoin Blend (cross-source mixed playlists). Default false. */
class BlendLabsStore private constructor(
    private val prefs: SharedPreferences?,
    initialEnabled: Boolean,
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        initialEnabled = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false),
    )

    private val _enabled = MutableStateFlow(initialEnabled)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    val isEnabled: Boolean get() = _enabled.value

    fun setEnabled(value: Boolean) {
        if (_enabled.value == value) return
        _enabled.value = value
        prefs?.edit { putBoolean(KEY_ENABLED, value) }
    }

    companion object {
        internal const val PREFS_NAME = "yoin_labs_blend"
        internal const val KEY_ENABLED = "blend_enabled"

        /** In-memory store for unit tests and previews. */
        fun inMemory(initialEnabled: Boolean = false): BlendLabsStore =
            BlendLabsStore(prefs = null, initialEnabled = initialEnabled)
    }
}
