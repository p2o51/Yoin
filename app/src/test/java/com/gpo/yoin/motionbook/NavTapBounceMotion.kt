package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.navigation.YoinSection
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
 * Motion book: the floating bar answering taps — the elastic part. The real [YoinChromeGroup] in the
 * portrait-bar form (its YoinButtonGroup: a pressed button widens and the pill gives way on the quick
 * press spring, then the selection reshapes on the soft spatial spring). A scripted finger presses
 * Library (held a beat, so the bulge reads), lets go — the selection moves to Library as the shell
 * would — then does the same on Home. The bar only, on nothing. Not a check: skipped unless
 * YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*NavTapBounceMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavTapBounceMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun tapLight() = record("navtap/navtap_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun tapDark() = record("navtap/navtap_dark_frames")

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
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
        val scheme = MotionStage.coverScheme(MotionSong.cover())
        var section by mutableStateOf(YoinSection.HOME)
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().testTag(MotionStage.StageTag)) {
                            YoinChromeGroup(
                                form = ShellChromeForm.PortraitBar,
                                selectedSection = section,
                                currentTrackId = "motion-${MotionSong.current.key}",
                                currentTrackTitle = MotionSong.Title,
                                currentTrackArtist = MotionSong.Artist,
                                currentTrackCoverArtUrl = MotionSong.CoverUrl,
                                isPlaybackReady = true,
                                connectionErrorMessage = null,
                                playbackProgress = 0.38f,
                                isPlaying = true,
                                onHomeClick = { section = YoinSection.HOME },
                                onNowPlayingClick = {},
                                onLibraryClick = { section = YoinSection.LIBRARY },
                            )
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        fun tap(node: SemanticsNodeInteraction) {
            stage.frame { node.performTouchInput { down(center) } }
            stage.frames(PressFrames)
            stage.frame { node.performTouchInput { up() } }
        }
        stage.frames(HoldFrames)
        tap(rule.onNodeWithContentDescription("Library", useUnmergedTree = true))
        stage.frames(BetweenFrames)
        tap(rule.onNodeWithContentDescription("Home", useUnmergedTree = true))
        stage.frames(AfterFrames)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; $section")
    }

    private companion object {
        const val HoldFrames = 30
        const val PressFrames = 12
        const val BetweenFrames = 45
        const val AfterFrames = 50
    }
}
