package com.gpo.yoin.motionbook

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.navigation.back.rememberShellBarChromeMorph
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Motion book: the floating bar's nav → detail morph — what the phone's bar does when a second-level
 * page (an album) opens from Home: `[Home] [pill] [Library]` becomes `[Play ▾] [pill]`.
 *
 * The real shell pieces, nothing re-implemented: [YoinChromeGroup] in the portrait-bar form, posed by
 * [rememberShellBarChromeMorph] — the shell's one owner of that pose — flipped by the session store's
 * `detailChromeActive`, exactly as YoinNavHost wires it (the detail window's bar then fades in over
 * the settled, pixel-identical pose, so this IS the on-screen motion). The stage is only the bar, on
 * nothing: a 60 fps PNG sequence with alpha, at 4× (xxxhdpi), 0.5 s held on each end. A `timing.csv`
 * beside the frames lists each frame's pose and the spring's analytic value, and the test checks they
 * agree. Not a check otherwise: skipped unless YOIN_MOTION_OUT names a folder.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*NavBarMorphMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavBarMorphMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun navbarLight() = record("navbar/navbar_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun navbarDark() = record("navbar/navbar_dark_frames")

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        val (original, loader) = MotionStage.serveCover(CoverResource)
        try {
            stage(File(root!!, name))
        } finally {
            SingletonImageLoader.setUnsafe(original)
            loader.shutdown()
        }
    }

    private fun stage(dir: File) {
        val cover = MotionStage.loadBitmap(CoverResource)
        val store = ExperienceSessionStore()
        var detail by mutableStateOf(false)
        val scheme = MotionStage.coverScheme(cover)
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            // The playing song's palette, as the shell's theme derives it from the cover.
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().testTag(MotionStage.StageTag)) {
                            YoinChromeGroup(
                                form = ShellChromeForm.PortraitBar,
                                selectedSection = YoinSection.HOME,
                                currentTrackId = "motion-1",
                                currentTrackTitle = "Glass Orchard",
                                currentTrackArtist = "The Meridians",
                                currentTrackCoverArtUrl = "https://motion.book/cover.png",
                                isPlaybackReady = true,
                                connectionErrorMessage = null,
                                playbackProgress = 0.38f,
                                isPlaying = true,
                                chromeProgress = rememberShellBarChromeMorph(store, detail),
                                onHomeClick = {},
                                onNowPlayingClick = {},
                                onLibraryClick = {},
                            )
                        }
                    }
                }
            }
        }
        // Palette extraction, the cover's load and every resting spring settle before the first frame.
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        val morph = store.shellBarChromeMorph
        val samples = mutableListOf<Pair<Long, Float>>()
        fun shoot() {
            stage.frame()
            samples += stage.elapsedMs to morph.value
        }
        repeat(HoldFrames) { shoot() }
        // The tap: the shell arms detail chrome (launchDetailFromShell → setDetailChromeActive(true)).
        val tapMs = stage.elapsedMs
        detail = true
        do {
            shoot()
        } while (morph.isRunning || morph.value < 1f)
        repeat(HoldFrames) { shoot() }

        // The spring the shell animates with, evaluated analytically.
        val spring = TargetBasedAnimation(
            animationSpec = YoinMotion.defaultSpatialSpec<Float>(
                role = YoinMotionRole.Standard,
                expressiveScheme = MotionScheme.expressive(),
            ),
            typeConverter = Float.VectorConverter,
            initialValue = 0f,
            targetValue = 1f,
        )
        val springMs = spring.durationNanos / 1_000_000.0
        // The morph's first frame lands a few ms after the tap; find it, then compare every frame.
        val moving = samples.filter { it.first > tapMs }
        val (startMs, maxError) = (tapMs..tapMs + 16).map { start ->
            start to moving.maxOf { (t, v) -> abs(v - spring.getValueFromNanos((t - start).coerceAtLeast(0) * 1_000_000L)) }
        }.minBy { it.second }
        val settleMs = samples.first { it.first > tapMs && it.second >= 1f }.first - startMs
        File(dir.parentFile, "${dir.name}_timing.csv").printWriter().use { csv ->
            csv.println("frame,time_ms,morph,spring")
            samples.forEachIndexed { i, (t, v) ->
                val expected = if (t <= tapMs) 0f else spring.getValueFromNanos((t - startMs).coerceAtLeast(0) * 1_000_000L)
                csv.println("${i + 1},$t,$v,$expected")
            }
        }
        println(
            "motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; " +
                "tap after frame $HoldFrames (t=$tapMs ms), morph starts t=$startMs ms, " +
                "spring duration ${"%.1f".format(springMs)} ms, settled on frame at +$settleMs ms, " +
                "max |frame − spring| = $maxError",
        )
        assertTrue("frames follow the app's spring (max error $maxError)", maxError < 1e-4f)
    }

    private companion object {
        const val HoldFrames = 30
        const val CoverResource = "palette/mock-covers/al1.png"
    }
}
