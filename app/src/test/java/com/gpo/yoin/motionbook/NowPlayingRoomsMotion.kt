package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.AboutUiState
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
 * Motion book: Now Playing's room changing with every song — the fixture songs skipped through back to
 * back on the phone's real [NowPlayingScreen] (at rest). Each skip hands the screen the next song (its
 * cover rides in from the skip's side) and, in the same cut, the next cover's palette and room
 * (MotionStage.ProvideCoverRoom: the field and dark scheme the app root derives from the cover), as
 * YoinTheme lands a new palette in one cut. In the app the palette follows the cover's load a moment
 * later; here they land together. Real songs carry no lyrics here. The whole phone screen, opaque.
 * Not a check: skipped unless YOIN_MOTION_OUT (and YOIN_MOTION_FIXTURES) are set.
 *
 * `YOIN_MOTION_OUT=… YOIN_MOTION_FIXTURES=… ./gradlew :app:testDebugUnitTest --tests '*NowPlayingRoomsMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingRoomsMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun roomsLight() = record("rooms/rooms_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun roomsDark() = record("rooms/rooms_dark_frames")

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        assumeTrue("YOIN_MOTION_FIXTURES not set", MotionSong.fixtures.isNotEmpty())
        MotionSong.useLead()
        val (original, loader) = MotionStage.serveCovers()
        try {
            stage(File(root!!, name))
        } finally {
            SingletonImageLoader.setUnsafe(original)
            loader.shutdown()
        }
    }

    private fun stage(dir: File) {
        val songs = MotionSong.fixtures
        val covers = songs.map { it.cover() }
        val schemes = covers.map { MotionStage.coverScheme(it) }
        var index by mutableIntStateOf(0)
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            val playhead = MotionStage.playhead(takeStartMs = 42_000L)
            YoinTheme(colorSchemeOverride = schemes[index]) {
                MotionStage.ProvideCoverRoom(covers[index]) {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) {
                            NowPlayingScreen(
                                uiState = MotionSong.playing(song = songs[index], lyrics = emptyList()),
                                positionMs = playhead,
                                bufferedMs = { 120_000L },
                                hasAudioSpectrum = false,
                                skipDirection = 1,
                                onTogglePlayPause = {},
                                onSkipNext = {},
                                onSkipPrevious = {},
                                onSeek = {},
                                onRatingChange = {},
                                onToggleFavorite = {},
                                onAddCurrentToPlaylist = {},
                                onSkipToQueueItem = {},
                                aboutUiState = AboutUiState.Ready(emptyList()),
                                stageMode = NowPlayingStageMode.Compact,
                                presentation = NowPlayingPresentation.Phone,
                            )
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        stage.frames(SongFrames)
        for (i in 1 until songs.size) {
            stage.frame { index = i } // skip next
            stage.frames(SongFrames - 1)
        }
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; ${songs.size} songs")
    }

    private companion object {
        const val SongFrames = 54
    }
}
