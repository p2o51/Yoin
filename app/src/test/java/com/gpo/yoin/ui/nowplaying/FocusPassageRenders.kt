package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHandoff
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.focusHandover
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.time.Duration
import kotlin.math.exp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/**
 * Review renders of what the player itself does while Focus opens and closes (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder). The stage's shaders do not run here, so its clock is stepped by hand and its cover
 * and lyrics are missing: this shows the rating, the lyric list, the controls and the lyric tools round them.
 * Files are `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`; 00 is the rest before the move.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*FocusPassageRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusPassageRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("FocusPassage")
    private val host = FocusInkHost()
    private val stage = NowPlayingStageProgress(0f, 0f)
    private val handoff = FocusInkHandoff()
    private var chrome = 0f
    private var mode by mutableStateOf(NowPlayingStageMode.Compact)

    @Test
    @Config(qualifiers = "en-w412dp-h892dp-notnight-mdpi")
    fun portrait() = passage("focus-portrait", 412, 892, NowPlayingPresentation.Phone)

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-notnight-mdpi")
    fun landscape() = passage("focus-landscape", 1280, 800, NowPlayingPresentation.DualPane)

    /** The lyrics page opened while Focus is still on its way out: the rating runs from one exit into the other. */
    @Test
    @Config(qualifiers = "en-w412dp-h892dp-notnight-mdpi")
    fun portraitOutIntoThePage() {
        show(412, 892, NowPlayingPresentation.Phone)
        mode = NowPlayingStageMode.Immersive
        repeat(120) { run() }
        mode = NowPlayingStageMode.Compact
        var guard = 0
        while (stage.immersive > 0.3f && guard++ < 200) run()
        var page = 0f
        film("focus-portrait-out-page", frames = 30) {
            page = (page + 0.05f).coerceAtMost(1f)
            mode = NowPlayingStageMode.Expanded
            runBlocking { stage.snapDetail(page) }
        }
    }

    /** The lyric tools step away while the song plays. */
    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-notnight-mdpi")
    fun toolsFold() {
        show(1280, 800, NowPlayingPresentation.DualPane)
        untilIdle()
        film("lyric-tools-fold") {}
    }

    @Test
    @Config(qualifiers = "en-w915dp-h412dp-land-notnight-mdpi")
    fun toolsFoldDense() {
        show(915, 412, NowPlayingPresentation.Landscape)
        untilIdle()
        film("lyric-tools-fold-dense") {}
    }

    /** Runs to just before the tools' 3 s without a touch are up (the first second passed in [show]). */
    private fun untilIdle() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        repeat(120) { run() }
    }

    private fun passage(spot: String, width: Int, height: Int, presentation: NowPlayingPresentation) {
        show(width, height, presentation)
        film("$spot-in") { mode = NowPlayingStageMode.Immersive }
        // the controls step away before it is left
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        repeat(120) { run() }
        film("$spot-out") { mode = NowPlayingStageMode.Compact }
    }

    private fun show(width: Int, height: Int, presentation: NowPlayingPresentation) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        CompositionLocalProvider(LocalFocusInkHost provides host) { Player(presentation) }
                        LaunchedEffect(Unit) {
                            while (true) {
                                withFrameNanos { step() }
                                // back in line behind the stage, whose own step (it never gets a cover here) would undo this
                                yield()
                            }
                        }
                    }
                }
            }
        }
        repeat(60) { run() }
    }

    private fun run() {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    /** What the stage's step writes each frame. */
    private fun step() {
        val e = handoff.step(if (mode == NowPlayingStageMode.Immersive) 1f else 0f, 1 / 60.0, false, floatArrayOf(24f, 110f, 300f, 300f), 400f)
        val en = handoff.entry(false)
        val ho = focusHandover(e, true, true, false, false, outward = en.outward)
        host.drivesFocus = true
        host.stageProgress = e
        host.appPose = en.geo
        val chromeTo = if (handoff.inward || e > 0.6f) 1f else 0f
        chrome += (chromeTo - chrome) * (1f - exp(-(1 / 60f) / (if (handoff.inward) 0.1f else 0.05f)))
        host.entryChrome = if (host.twoColumn) en.chrome else chrome
        host.lyricsOwned = ho.lyricsOwned
        host.listShown = ho.listShown
    }

    private fun film(spot: String, frames: Int, each: () -> Unit) {
        val dir = File(out!!, spot).apply { mkdirs() }
        for (index in 0..frames) {
            if (index > 0) {
                each()
                run()
            }
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index)), null)
        }
    }

    private fun film(spot: String, act: () -> Unit) {
        val dir = File(out!!, spot).apply { mkdirs() }
        fun save(index: Int, bitmap: Bitmap) = Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index)), null)
        save(0, rule.onRoot().captureToImage().asAndroidBitmap())
        act()
        for (index in 1..90) {
            run()
            save(index, rule.onRoot().captureToImage().asAndroidBitmap())
        }
    }

    @Composable
    private fun Player(presentation: NowPlayingPresentation) {
        NowPlayingScreen(
            uiState = NowPlayingUiState.Playing(
                songTitle = "Lantern",
                artist = "Ezra Collective",
                albumName = "Harbour",
                coverArtUrl = null,
                isPlaying = true,
                durationMs = 240_000L,
                songId = "s0",
                rating = 8f,
                isStarred = true,
                lyrics = List(12) { i -> LyricLine(startMs = i * 18_000L + 3_000L, text = "Carry me home, line ${i + 1}") },
                showLyricsTranslation = false,
                lyricsActionInFlight = null,
                lyricsLoading = false,
                queue = emptyList(),
                currentQueueIndex = 0,
                playMode = PlayMode.RepeatAll,
                albumId = "a1",
                artistId = "ar1",
                activityContext = ActivityContext.Album(albumId = "a1", albumName = "Harbour"),
            ),
            positionMs = { 97_000L },
            bufferedMs = { 180_000L },
            hasAudioSpectrum = false,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSeek = {},
            onRatingChange = {},
            onToggleFavorite = {},
            onAddCurrentToPlaylist = {},
            onSkipToQueueItem = {},
            stageMode = mode,
            stageProgress = stage,
            detailPage = NowPlayingDetailPage.Lyrics,
            presentation = presentation,
        )
    }
}
