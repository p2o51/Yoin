package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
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
 * Motion book: turning the lyrics' translation on. The phone's real Now Playing — [NowPlayingScreen] on
 * its Lyrics page (the Expanded stage) — with a synced song whose translation is already fetched (the
 * view model then only flips `showLyricsTranslation`, NowPlayingLyricsController.translateLyrics). A
 * scripted finger taps the translate key in the lyric tools; the tap flips the state as the view model
 * would, and the screen does the rest: the pluck glow on the key, each row opening its translation on
 * the unroll spring, the wave travelling down the page from the focus line, the focus line held in place.
 * The playhead ticks on the test clock as the app's does (no line change inside the take). The whole
 * phone screen, its own background included (the screen paints it edge to edge, so the frames are
 * opaque), with the cover's room behind (MotionStage.ProvideCoverRoom), under a 32 dp status bar and a
 * 24 dp gesture bar given to it as window insets. Not a check: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*LyricsTranslationMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsTranslationMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun translationLight() = record("translation/translation_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun translationDark() = record("translation/translation_dark_frames")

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
        var state by mutableStateOf(MotionSong.playing(showTranslation = false))
        // Just after line 5 starts; the take ends before line 6.
        val baseMs = MotionSong.LineStartMs(5) + 300L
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
                            onTranslateLyrics = { state = state.copy(showLyricsTranslation = !state.showLyricsTranslation) },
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
        val key = rule.onNodeWithContentDescription("Translate lyrics")
        stage.frames(HoldFrames)
        stage.frame { key.performTouchInput { down(center) } }
        stage.frames(4) // ~70 ms press
        stage.frame { key.performTouchInput { up() } }
        stage.frames(ToggleFrames)
        stage.frames(HoldFrames)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; translation ${state.showLyricsTranslation}")
    }

    private companion object {
        const val HoldFrames = 30
        const val ToggleFrames = 50
    }
}
