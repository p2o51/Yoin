package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * Motion book: the album cover flying to the scrapbook. The phone's real album page —
 * [AlbumDetailScreen] with its scrapbook (page 2) — swiped from the album to the scrapbook: the cover
 * leaves the header and flies with the pager onto the scrapbook's cover (AlbumPageFlight), the bar
 * slides away with page 1. (Opening the album itself has no cover flight in the app: on the phone the
 * album page is its own window, which slides in from 96 dp — DetailEnterIntro — over the shell; that
 * push is a window transition and is not recorded here.) A scripted finger swipes right to left across
 * the track list (a 0.22 s drag, lifted moving); the pager settles on its own spring. The whole phone
 * screen, its page background included (opaque), under 32 / 24 dp system bars. Not a check: skipped
 * unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*AlbumCoverFlightMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumCoverFlightMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun flightLight() = record("flight/flight_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun flightDark() = record("flight/flight_dark_frames")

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
        val scheme = MotionStage.coverScheme(MotionStage.loadBitmap(MotionSong.CoverResource))
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            // The album's own palette (the album window themes itself from its cover).
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) {
                        AlbumDetailScreen(
                            uiState = MotionAlbum.content,
                            onBackClick = {},
                            onSongClick = {},
                            onToggleStar = {},
                            onRetry = {},
                            scrapbook = MotionAlbum.scrapbook,
                        )
                    }
                }
            }
        }
        // The page's own entrance (DetailEnterIntro) and every load settle before the take.
        rule.mainClock.advanceTimeBy(5_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        val page = rule.onNodeWithTag(MotionStage.StageTag)
        var w = 0f
        var h = 0f
        page.performTouchInput {
            w = width.toFloat()
            h = height.toFloat()
        }
        val y = h * 0.62f
        fun ease(t: Float) = t * t * (3f - 2f * t)
        stage.frames(HoldFrames)
        stage.frame { page.performTouchInput { down(Offset(w * 0.82f, y)) } }
        val dragFrames = 13
        for (i in 1..dragFrames) {
            // Eased in, still moving at the lift (a flick, not a stop).
            val t = i / dragFrames.toFloat()
            val x = w * 0.82f - w * 0.5f * (0.6f * t + 0.4f * ease(t))
            stage.frame { page.performTouchInput { moveTo(Offset(x, y - 6f * t), delayMillis = 0) } }
        }
        stage.frame { page.performTouchInput { up() } }
        stage.frames(SettleFrames)
        stage.frames(HoldFrames)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s")
    }

    private companion object {
        const val HoldFrames = 30
        const val SettleFrames = 60
    }
}
