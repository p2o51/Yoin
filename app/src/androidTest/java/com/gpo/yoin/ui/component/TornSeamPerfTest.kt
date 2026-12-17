package com.gpo.yoin.ui.component

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gpo.yoin.data.album.AlbumScrapbookAlbumNote
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.album.AlbumScrapbookPlays
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumScrapbookPage
import com.gpo.yoin.ui.detail.AlbumScrapbookUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.AlbumTopHeader
import com.gpo.yoin.ui.detail.albumTornCardColor
import com.gpo.yoin.ui.detail.buildAlbumScrapbook
import com.gpo.yoin.ui.detail.rememberScrapbookColors
import java.io.File
import java.util.Collections
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Frame times of the album scrapbook scrolling under its header in each top seam style (the Torn prototype
 * against Dots and Tide). Real frames on the device's own clock, real flings injected as touch (so the seams'
 * speed followers run as they do under a finger); FrameMetrics per frame. Skipped unless asked:
 *
 *   am instrument -w -e tornPerf true [-e seamStyles torn,dots,tide] [-e flings 16] [-e seamTheme light] \
 *     -e class com.gpo.yoin.ui.component.TornSeamPerfTest com.gpo.yoin.test/androidx.test.runner.AndroidJUnitRunner
 *
 * Each style: jank % (frames over their deadline; API 31+, else over one vsync), p50 / p90 / p99 total frame
 * time. Written to logcat (tag TornSeamPerf) and `<external files>/torn-perf/report.txt`.
 */
class TornSeamPerfTest {
    @After
    fun restore() {
        SeamTopPreference.preview(null)
    }

    @Test
    fun should_reportFrameTimes_when_scrollingTheScrapbookUnderEachSeam() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("tornPerf") == "true")
        val styles = (arguments.getString("seamStyles") ?: "torn,dots,tide").split(',').map { SeamTopStyle.fromKey(it.trim()) }
        val flings = arguments.getString("flings")?.toIntOrNull() ?: 16
        val dark = SeamQa.dark(arguments)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "torn-perf").apply { mkdirs() }
        val report = StringBuilder()
        val metricsThread = HandlerThread("torn-perf-metrics").apply { start() }
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            for (style in styles) {
                SeamTopPreference.preview(style)
                scenario.onActivity { activity ->
                    activity.setContent { SeamQaWindow(dark = dark, reduced = false) { Scene(torn = style == SeamTopStyle.Torn) } }
                }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(SettleMs)
                lateinit var window: Window
                scenario.onActivity { window = it.window }
                val frames = Collections.synchronizedList(mutableListOf<LongArray>())
                val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                    val deadline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) metrics.getMetric(FrameMetrics.DEADLINE) else 0L
                    frames += longArrayOf(metrics.getMetric(FrameMetrics.TOTAL_DURATION), deadline)
                }
                scenario.onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(metricsThread.looper)) }
                val width = window.decorView.width.toFloat()
                val height = window.decorView.height.toFloat()
                repeat(flings) { i ->
                    // Up the page (content scrolls down the book), every third one back: a fast fling, then a slow drag.
                    val up = i % 3 != 2
                    val fast = i % 2 == 0
                    swipe(
                        x = width * .5f,
                        fromY = height * if (up) .78f else .32f,
                        toY = height * if (up) .32f else .78f,
                        durationMs = if (fast) 90L else 420L,
                    )
                    SystemClock.sleep(if (fast) 1_100L else 500L)
                }
                scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
                val vsync = 1e9 / window.decorView.display.refreshRate
                val line = summary(style, frames.toList(), vsync)
                Log.i(Tag, line)
                report.appendLine(line)
            }
        }
        metricsThread.quitSafely()
        File(directory, "report.txt").writeText(
            "device=${Build.MODEL} sdk=${Build.VERSION.SDK_INT} theme=${if (dark) "dark" else "light"} flings=$flings\n$report",
        )
    }

    private fun summary(style: SeamTopStyle, frames: List<LongArray>, vsyncNs: Double): String {
        if (frames.isEmpty()) return "${style.key}: no frames"
        val totals = frames.map { it[0] }.sorted()
        val janky = frames.count { (total, deadline) -> total > if (deadline > 0) deadline else vsyncNs.toLong() }
        fun p(q: Double) = totals[((totals.size - 1) * q).toInt()] / 1e6
        return "%-6s frames=%d jank=%.1f%% p50=%.2fms p90=%.2fms p99=%.2fms".format(
            style.key, totals.size, 100.0 * janky / totals.size, p(.5), p(.9), p(.99),
        )
    }

    /** A straight swipe injected as touch, one move every 8ms. */
    private fun swipe(x: Float, fromY: Float, toY: Float, durationMs: Long) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, time: Long, y: Float) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down, fromY)
        val steps = (durationMs / 8L).coerceAtLeast(2L)
        for (step in 1..steps) {
            val at = down + durationMs * step / steps
            while (SystemClock.uptimeMillis() < at) SystemClock.sleep(1L)
            send(MotionEvent.ACTION_MOVE, at, fromY + (toY - fromY) * step / steps)
        }
        send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis(), toY)
    }

    /** The scrapbook side of the album page; under [torn] the header is its card, as the album page does it. */
    @androidx.compose.runtime.Composable
    private fun Scene(torn: Boolean) {
        val content = remember { album() }
        val book = remember { buildAlbumScrapbook(content, data(), Now) }
        val scheme = MaterialTheme.colorScheme
        val card = if (torn) albumTornCardColor(scheme) else Color.Unspecified
        ExpressivePageBackground(accentColor = scheme.primary) {
            Column(Modifier.fillMaxSize()) {
                AlbumTopHeader(
                    modifier = if (torn) Modifier.background(card) else Modifier,
                    albumName = content.albumName,
                    albumVersion = null,
                    albumExplicit = false,
                    releaseType = null,
                    artistName = content.artistName,
                    releaseDate = "19.4.5",
                    titleColor = scheme.primary,
                    accentText = scheme.secondary,
                    pageFraction = { 1f },
                    selectedPage = 1,
                    pageCount = 2,
                    onPageClick = {},
                    onBackClick = {},
                )
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    CompositionLocalProvider(LocalSeamTornCard provides card) {
                        AlbumScrapbookPage(
                            state = AlbumScrapbookUiState.Ready(book),
                            content = content,
                            colors = rememberScrapbookColors(scheme),
                            currentTrackId = null,
                            pageOffset = { 0f },
                            onSongClick = {},
                            onNoteMomentClick = { _, _ -> },
                            onEditReview = {},
                            backlinks = emptyList(),
                            shareable = false,
                        )
                    }
                }
            }
        }
    }

    private fun t(n: Int) = MediaId("spotify", "t$n")

    private fun album(): AlbumDetailUiState.Content {
        val titles = (1..14).map { "Track $it" }
        return AlbumDetailUiState.Content(
            albumId = "spotify:perf",
            albumName = "Titanic Rising",
            artistName = "Weyes Blood",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = 2019,
            songCount = titles.size,
            totalDuration = 3_000,
            songs = titles.mapIndexed { i, title -> AlbumSong("spotify:t${i + 1}", title, "Weyes Blood", i + 1, 200 + i * 11, isStarred = false) },
            userRating = 9.1f,
            userReview = "A whole film seen from under water. When the strings rise in Movies the room gets bigger.",
            averageTrackRating = 8.8f,
            ratedTrackCount = 6,
            ratedSongIds = (1..12 step 2).map { "spotify:t$it" }.toSet(),
        )
    }

    // Enough pieces for the page to scroll several screens.
    private fun data() = AlbumScrapbookData(
        ratings = (1..12 step 2).associate { t(it) to 8f + (it % 4) * .4f },
        notes = (1..14).associate { n ->
            t(n) to (1..(1 + n % 3)).map { k -> AlbumScrapbookNote("n$n-$k", "Note $k on track $n, a line long enough to wrap once.", k * 30_000L, n * 10L + k) }
        },
        albumNotes = (1..4).map { AlbumScrapbookAlbumNote("an$it", "Album note $it, first heard on a train by the sea.", updatedAt = it.toLong()) },
        plays = AlbumScrapbookPlays(count = 42, firstPlayedAt = Now - 300L * Day, lastPlayedAt = Now - 2L * Day),
    )

    private companion object {
        const val Tag = "TornSeamPerf"
        const val SettleMs = 1_500L
        const val Now = 1_791_000_000_000L
        const val Day = 86_400_000L
    }
}
