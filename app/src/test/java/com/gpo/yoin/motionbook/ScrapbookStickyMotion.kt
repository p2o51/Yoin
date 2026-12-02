package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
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
 * Motion book: dropping a sticky note on the album's scrapbook. The phone's real album page —
 * [AlbumDetailScreen] on its scrapbook (page 2, swiped to off camera) — and a scripted finger tapping
 * bare paper: the page scrolls to its top and the album-note sticky opens there as an editor (StickyPile:
 * the pile grows on the default spatial spring, the editor tilts in). The editor takes focus as on a
 * device; Robolectric shows no keyboard, so the page does not move up for one. The whole phone screen,
 * its page background included (opaque), under 32 / 24 dp system bars. Not a check: skipped unless
 * YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*ScrapbookStickyMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScrapbookStickyMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun stickyLight() = record("sticky/sticky_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun stickyDark() = record("sticky/sticky_dark_frames")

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

        val page = rule.onNodeWithTag(MotionStage.StageTag)
        var w = 0f
        var h = 0f
        page.performTouchInput {
            w = width.toFloat()
            h = height.toFloat()
        }
        // To the scrapbook, off camera.
        page.performTouchInput { swipeLeft(startX = w * 0.85f, endX = w * 0.15f, durationMillis = 200) }
        rule.mainClock.advanceTimeBy(2_500L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        stage.frames(HoldFrames)
        val at = Offset(w * TapX, h * TapY)
        stage.frame { page.performTouchInput { down(at) } }
        stage.frames(4)
        stage.frame { page.performTouchInput { up() } }
        stage.frames(SettleFrames)
        stage.frames(HoldFrames)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s")
    }

    private companion object {
        const val HoldFrames = 30
        const val SettleFrames = 54

        /** Bare paper on the scrapbook's first screen, right of the empty album-note sticky (fractions of the page). */
        const val TapX = 0.75f
        const val TapY = 0.36f
    }
}
