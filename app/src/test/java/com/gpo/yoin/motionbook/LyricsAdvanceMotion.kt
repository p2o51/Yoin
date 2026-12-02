package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Motion book: lyrics advancing line by line. The phone's real Now Playing — [NowPlayingScreen] on its
 * Lyrics page (the Expanded stage), with the cover's room behind it — while the playhead runs on the test
 * clock in the app's 250 ms ticks (MotionStage.playhead) across two line changes: the highlight moves to
 * the next line and the page glides it into the focus seat, as it does on a device. The book's song is retimed for the take to a line every 2.4 s (a
 * brisk verse), so two changes fit in four seconds. Nothing is touched. The whole phone screen, its own
 * background included (opaque), under 32 / 24 dp system bars. Not a check: skipped unless
 * YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*LyricsAdvanceMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsAdvanceMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun advanceLight() = record("advance/advance_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun advanceDark() = record("advance/advance_dark_frames")

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        val (original, loader) = MotionStage.serveCover(MotionSong.CoverResource)
        try {
            stage(File(root!!, name))
        } finally {
            SingletonImageLoader.setUnsafe(original)
            loader.shutdown()
        }
    }

    private fun stage(dir: File) {
        val cover = MotionStage.loadBitmap(MotionSong.CoverResource)
        val scheme = MotionStage.coverScheme(cover)
        val lyrics = MotionSong.lyrics(withTranslation = false).mapIndexed { i, line ->
            line.copy(startMs = FirstLineMs + i * LineSpacingMs)
        }
        val state = MotionSong.playing(lyrics = lyrics)
        // Line 6 lands 0.5 s into the take, line 7 2.4 s after it.
        val baseMs = FirstLineMs + 6 * LineSpacingMs - HoldFrames * 1000L / 60
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            val playhead = MotionStage.playhead(takeStartMs = baseMs)
            YoinTheme(colorSchemeOverride = scheme) {
                MotionStage.ProvideCoverRoom(cover) { ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) {
                        NowPlayingScreen(
                            uiState = state,
                            positionMs = playhead,
                            bufferedMs = { 120_000L },
                            hasAudioSpectrum = false,
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onSeek = {},
                            onRatingChange = {},
                            onToggleFavorite = {},
                            onAddCurrentToPlaylist = {},
                            onSkipToQueueItem = {},
                            aboutUiState = AboutUiState.Ready(emptyList()),
                            stageMode = NowPlayingStageMode.Expanded,
                            detailPage = NowPlayingDetailPage.Lyrics,
                            presentation = NowPlayingPresentation.Phone,
                        )
                    }
                } }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        // 0.5 s, line 6, 2.4 s, line 7, then 1.1 s on it.
        stage.frames(HoldFrames + (LineSpacingMs * 60 / 1000).toInt() + 66)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; playhead ${baseMs + stage.elapsedMs} ms")
    }

    private companion object {
        const val HoldFrames = 30
        const val FirstLineMs = 12_000L
        const val LineSpacingMs = 2_400L
    }
}
