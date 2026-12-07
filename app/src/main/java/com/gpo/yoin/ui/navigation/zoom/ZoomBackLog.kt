package com.gpo.yoin.ui.navigation.zoom

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Rect
import com.gpo.yoin.BuildConfig

/**
 * Device diagnostics for the zoom's back gesture (tag `ZoomBack`, Log.i): on in debug and
 * releaseDebugSigned builds (BuildConfig.ZOOM_BACK_LOG), off in the store release —
 * `adb logcat -s ZoomBack` reads them. (Log.isLoggable was false on the Android 17 test device even
 * with `setprop log.tag.ZoomBack DEBUG`, so it is not consulted.) Per-frame lines are throttled.
 */
internal object ZoomBackLog {
    const val TAG = "ZoomBack"

    fun enabled(): Boolean = BuildConfig.ZOOM_BACK_LOG

    inline fun d(message: () -> String) {
        if (enabled()) Log.i(TAG, message())
    }

    private var lastTickAt = Long.MIN_VALUE

    /** At most one line per [TickMs] (the draw runs every frame). */
    inline fun tick(message: () -> String) {
        if (!enabled()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickAtValue() < TickMs) return
        markTick(now)
        Log.i(TAG, message())
    }

    private val slots = HashMap<String, Long>()

    /** As [tick], for a second per-frame site (its own throttle). */
    fun tickSlot(slot: String, message: () -> String) {
        if (!enabled()) return
        val now = SystemClock.uptimeMillis()
        if (now - (slots[slot] ?: Long.MIN_VALUE / 2) < TickMs) return
        slots[slot] = now
        Log.i(TAG, message())
    }

    fun lastTickAtValue(): Long = lastTickAt

    fun markTick(now: Long) {
        lastTickAt = now
    }

    fun rect(r: Rect?): String =
        if (r == null) "null" else "[%.0f,%.0f %.0fx%.0f]".format(r.left, r.top, r.width, r.height)

    const val TickMs = 50L
}
