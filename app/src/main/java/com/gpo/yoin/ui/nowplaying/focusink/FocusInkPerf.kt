package com.gpo.yoin.ui.nowplaying.focusink

import android.util.Log

/**
 * Focus v15's own timings, for measuring on a device. Off unless enabled:
 *
 *     adb shell setprop log.tag.FocusInkPerf DEBUG
 *
 * then every 2 s while Focus shows: `adb logcat -s FocusInkPerf`. It reports how many vsyncs the frame
 * loop saw and how many composite draws it issued (and how many of them re-recorded the base's and the
 * cover's cached layers: the base ≤ 30/s), the UI-thread CPU of the per-frame step (timing,
 * uniforms, JNI) and of recording the draw, how many pool textures were rendered (and their wall time on
 * the pool thread, which includes the GPU render it waits for), atlas builds, and the route and tier.
 * The work is also wrapped in android.os.Trace sections (FocusInk.step, FocusInk.pool, FocusInk.atlas)
 * for Perfetto.
 */
internal class FocusInkPerf(val enabled: Boolean) {
    private var vsyncs = 0
    private var draws = 0
    private var baseDraws = 0
    private var coverDraws = 0
    private var stepSum = 0L
    private var stepMax = 0L
    private var recordSum = 0L
    private var recordMax = 0L
    private var uniformSets = 0
    private var poolCount = 0
    private var poolSum = 0L
    private var poolMax = 0L
    private var atlasCount = 0
    private var atlasSum = 0L
    private var windowStart = 0L
    private val lock = Any()

    fun step(ns: Long, drew: Boolean, setCalls: Int) {
        if (!enabled) return
        vsyncs++
        if (drew) draws++
        stepSum += ns
        if (ns > stepMax) stepMax = ns
        uniformSets += setCalls
    }

    /** A composite draw re-recorded the base's / the cover's layer (FocusInkBackgroundClock). */
    fun layers(base: Boolean, cover: Boolean) {
        if (!enabled) return
        if (base) baseDraws++
        if (cover) coverDraws++
    }

    fun record(ns: Long) {
        if (!enabled) return
        recordSum += ns
        if (ns > recordMax) recordMax = ns
    }

    /** From the pool thread. */
    fun pool(ns: Long) {
        if (!enabled) return
        synchronized(lock) {
            poolCount++
            poolSum += ns
            if (ns > poolMax) poolMax = ns
        }
    }

    /** From the atlas job. */
    fun atlas(ns: Long) {
        if (!enabled) return
        synchronized(lock) {
            atlasCount++
            atlasSum += ns
        }
    }

    fun maybeLog(nowNanos: Long, describe: () -> String) {
        if (!enabled) return
        if (windowStart == 0L) {
            windowStart = nowNanos
            return
        }
        val span = nowNanos - windowStart
        if (span < 2_000_000_000L) return
        val s = span / 1e9
        fun ms(ns: Long) = "%.2f".format(ns / 1e6)
        val pool: String
        val atlas: String
        synchronized(lock) {
            pool = "pool $poolCount (${"%.1f".format(poolCount / s)}/s) avg ${ms(if (poolCount > 0) poolSum / poolCount else 0)} " +
                "max ${ms(poolMax)} ms"
            atlas = "atlas $atlasCount avg ${ms(if (atlasCount > 0) atlasSum / atlasCount else 0)} ms"
            poolCount = 0
            poolSum = 0
            poolMax = 0
            atlasCount = 0
            atlasSum = 0
        }
        Log.d(
            TAG,
            "${describe()} | vsync ${"%.1f".format(vsyncs / s)}/s draws ${"%.1f".format(draws / s)}/s " +
                "(base ${"%.1f".format(baseDraws / s)}/s cover ${"%.1f".format(coverDraws / s)}/s) | " +
                "step avg ${ms(if (vsyncs > 0) stepSum / vsyncs else 0)} max ${ms(stepMax)} ms | " +
                "record avg ${ms(if (draws > 0) recordSum / draws else 0)} max ${ms(recordMax)} ms | " +
                "uniform sets/draw ${if (draws > 0) uniformSets / draws else 0} | $pool | $atlas",
        )
        vsyncs = 0
        draws = 0
        baseDraws = 0
        coverDraws = 0
        stepSum = 0
        stepMax = 0
        recordSum = 0
        recordMax = 0
        uniformSets = 0
        windowStart = nowNanos
    }

    companion object {
        const val TAG = "FocusInkPerf"

        fun create() = FocusInkPerf(runCatching { Log.isLoggable(TAG, Log.DEBUG) }.getOrDefault(false))
    }
}
