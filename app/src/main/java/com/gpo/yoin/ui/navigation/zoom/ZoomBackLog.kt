package com.gpo.yoin.ui.navigation.zoom

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Rect

/**
 * Device diagnostics for the zoom's back gesture (tag `ZoomBack`), off unless enabled on the device:
 * `adb shell setprop log.tag.ZoomBack DEBUG`, then `adb logcat -s ZoomBack:D`. Works in release
 * builds (nothing strips android.util.Log here). The check is cached for a second, so a hot path
 * (the per-frame draw) pays one clock read.
 */
internal object ZoomBackLog {
    const val TAG = "ZoomBack"

    private var checkedAt = Long.MIN_VALUE
    private var on = false

    fun enabled(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - checkedAt > RecheckMs || checkedAt == Long.MIN_VALUE) {
            checkedAt = now
            on = runCatching { Log.isLoggable(TAG, Log.DEBUG) }.getOrDefault(false)
        }
        return on
    }

    inline fun d(message: () -> String) {
        if (enabled()) Log.d(TAG, message())
    }

    private var lastTickAt = Long.MIN_VALUE

    /** At most one line per [TickMs] (the draw runs every frame). */
    inline fun tick(message: () -> String) {
        if (!enabled()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickAtValue() < TickMs) return
        markTick(now)
        Log.d(TAG, message())
    }

    fun lastTickAtValue(): Long = lastTickAt

    fun markTick(now: Long) {
        lastTickAt = now
    }

    fun rect(r: Rect?): String =
        if (r == null) "null" else "[%.0f,%.0f %.0fx%.0f]".format(r.left, r.top, r.width, r.height)

    private const val RecheckMs = 1_000L
    const val TickMs = 50L
}
