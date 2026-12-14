package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import com.gpo.yoin.desktop.app.DevHooks
import com.gpo.yoin.desktop.app.YoinApp
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.delay

/**
 * `-Pyoin.dev.libraryBench=1[,quit]` (development only, Mac 0.8 WP4): measures Library against a large library (the
 * mock server's `--scale`). From the page's first frame: when the first lists show (kept or read) and when the read is
 * done; then it scrolls the grid at 2,400 dp/s for 8 s and at 8,000 dp/s for 4 s, timing every frame
 * (`withFrameNanos`), and reads the heap after a GC and the process's resident size. One JSON line goes to stderr and
 * to `library-bench.jsonl` in the data dir; `quit` ends the app after.
 */
object LibraryBench {
    private val setting: String? = DevHooks.setting("yoin.dev.libraryBench")

    @Volatile
    private var ran = false

    /** When Library was first composed (System.nanoTime), before any list shows. */
    @Volatile
    private var pageOpenedAt = 0L

    /** Library's first composition (called by the page itself; a no-op unless the bench is on). */
    fun pageOpened() {
        if (setting != null && pageOpenedAt == 0L) pageOpenedAt = System.nanoTime()
    }

    @Composable
    fun Attach(app: YoinApp, grid: LazyGridState, key: Any?) {
        if (setting == null) return
        val density = LocalDensity.current.density
        LaunchedEffect(grid, key) {
            if (ran) return@LaunchedEffect
            ran = true
            val started = pageOpenedAt.takeIf { it != 0L } ?: System.nanoTime()
            val processStart = ManagementFactory.getRuntimeMXBean().startTime
            var firstShownMs = -1L
            var firstShownUptime = -1L
            while (true) {
                val v = app.libraryFeed.state.value
                if (firstShownMs < 0 && v.contents != null) {
                    firstShownMs = (System.nanoTime() - started) / 1_000_000
                    firstShownUptime = System.currentTimeMillis() - processStart
                }
                if (v.contents != null && !v.refreshing && v.albumsSoFar == 0) break
                withFrameNanos { }
            }
            val fullMs = (System.nanoTime() - started) / 1_000_000
            val fullUptime = System.currentTimeMillis() - processStart
            val c = app.libraryFeed.state.value.contents!!
            delay(1_500) // covers of the first screen
            val steady = scroll(grid, 2_400f * density, 8_000L)
            val fast = scroll(grid, 8_000f * density, 4_000L)
            System.gc()
            delay(500)
            val rt = Runtime.getRuntime()
            val heapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
            val rssMb = runCatching {
                ProcessBuilder("ps", "-o", "rss=", "-p", ProcessHandle.current().pid().toString()).start().inputStream.bufferedReader().readText().trim().toLong() / 1024
            }.getOrDefault(-1L)
            val line = buildString {
                append("{\"filter\":\"").append(key).append('"')
                append(",\"albums\":").append(c.albums.size).append(",\"artists\":").append(c.artists.size)
                append(",\"playlists\":").append(c.playlists.size).append(",\"songsLoaded\":").append(app.libraryFeed.state.value.contents?.songs?.size ?: 0)
                append(",\"firstShownMsFromPage\":").append(firstShownMs).append(",\"firstShownMsFromLaunch\":").append(firstShownUptime)
                append(",\"readDoneMsFromPage\":").append(fullMs).append(",\"readDoneMsFromLaunch\":").append(fullUptime)
                append(",\"steady2400\":").append(steady).append(",\"fast8000\":").append(fast)
                append(",\"heapMbAfterGc\":").append(heapMb).append(",\"rssMb\":").append(rssMb)
                append(",\"maxHeapMb\":").append(rt.maxMemory() / (1024 * 1024)).append('}')
            }
            System.err.println("yoin.dev.libraryBench: $line")
            runCatching {
                val dir = System.getProperty("yoin.desktop.dataDir")?.let { Paths.get(it) }
                if (dir != null) Files.writeString(dir.resolve("library-bench.jsonl"), line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            }
            if (setting.split(",").contains("quit")) {
                app.shutdown()
                kotlin.system.exitProcess(0)
            }
        }
    }

    /** Scrolls [grid] at [pxPerSecond] for [ms] (back up when it hits the end) and summarises the frame times. */
    private suspend fun scroll(grid: LazyGridState, pxPerSecond: Float, ms: Long): String {
        val frames = ArrayList<Double>()
        var last = withFrameNanos { it }
        val end = last + ms * 1_000_000
        var dir = 1f
        while (true) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1e6
            frames += dt
            last = now
            if (now >= end) break
            val moved = grid.scrollBy(dir * pxPerSecond * (dt / 1000.0).toFloat().coerceAtMost(0.05f))
            if (moved == 0f) dir = -dir
        }
        val sorted = frames.sorted()
        fun pct(p: Double) = sorted[((sorted.size - 1) * p).toInt()]
        val over = { limit: Double -> frames.count { it > limit } }
        return "{\"frames\":${frames.size},\"fps\":${"%.1f".format(frames.size * 1000.0 / frames.sum())},\"p50Ms\":${"%.1f".format(pct(0.5))}," +
            "\"p90Ms\":${"%.1f".format(pct(0.9))},\"p99Ms\":${"%.1f".format(pct(0.99))},\"maxMs\":${"%.1f".format(sorted.last())}," +
            "\"over25Ms\":${over(25.0)},\"over50Ms\":${over(50.0)}}"
    }
}
