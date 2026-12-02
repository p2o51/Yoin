package com.gpo.yoin.motionbook

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingStageProgress
import com.gpo.yoin.ui.nowplaying.StageCoverTag
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingStageProgress
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Motion book: entering Focus and leaving it. The phone's real [NowPlayingScreen] at rest (Compact) with
 * a stage progress driven exactly as NowPlayingOverlayHost drives it (the reconcile effect: detail and
 * immersive each animate to the stage mode on YoinMotion.stageSettleSpring), and the cover's room
 * (LocalCoverField / LocalCoverDarkScheme, as the app root provides them) so the background's Focus
 * field draws. A scripted finger taps the cover (→ Immersive: the cover grows, the rating column and the
 * chrome step away, the lyrics re-flow under it), stays in Focus while the playhead runs on, then taps
 * the cover again to come back. The whole phone screen, background included (opaque), under 32 / 24 dp
 * system bars. `timing.csv` lists the stage's immersive progress per frame beside the spring's analytic
 * value. Not a check otherwise: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*EnterFocusMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnterFocusMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun focusLight() = record("focus/focus_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun focusDark() = record("focus/focus_dark_frames")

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
        val state = MotionSong.playing()
        var mode by mutableStateOf(NowPlayingStageMode.Compact)
        var page by mutableStateOf(NowPlayingDetailPage.Lyrics)
        lateinit var progress: NowPlayingStageProgress
        val baseMs = MotionSong.LineStartMs(5) + 300L
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        val clockStart = rule.mainClock.currentTime
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            YoinTheme(colorSchemeOverride = scheme) {
                MotionStage.ProvideCoverRoom(cover) {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        progress = rememberNowPlayingStageProgress(NowPlayingStageMode.Compact)
                        // NowPlayingOverlayHost's reconcile effect.
                        LaunchedEffect(mode, progress) {
                            launch {
                                progress.animateDetailTo(
                                    if (mode == NowPlayingStageMode.Expanded) 1f else 0f,
                                    YoinMotion.stageSettleSpring(),
                                )
                            }
                            launch {
                                progress.animateImmersiveTo(
                                    if (mode == NowPlayingStageMode.Immersive) 1f else 0f,
                                    YoinMotion.stageSettleSpring(),
                                )
                            }
                        }
                        Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) {
                            NowPlayingScreen(
                                uiState = state,
                                positionMs = { baseMs + (rule.mainClock.currentTime - clockStart - 2_000L).coerceAtLeast(0L) },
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
                                stageMode = mode,
                                stageProgress = progress,
                                detailPage = page,
                                onStageModeChange = { mode = it },
                                onDetailPageChange = { page = it },
                                presentation = NowPlayingPresentation.Phone,
                            )
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        val samples = mutableListOf<Pair<Long, Float>>()
        fun shoot(input: (() -> Unit)? = null) {
            stage.frame(input)
            samples += stage.elapsedMs to progress.immersive
        }
        val coverNode = rule.onNodeWithTag(StageCoverTag, useUnmergedTree = true)
        fun tap(): Long {
            shoot { coverNode.performTouchInput { down(center) } }
            repeat(4) { shoot() }
            shoot { coverNode.performTouchInput { up() } }
            return stage.elapsedMs
        }
        repeat(HoldFrames) { shoot() }
        val enterMs = tap()
        repeat(FocusFrames) { shoot() }
        check(mode == NowPlayingStageMode.Immersive) { "the tap did not enter Focus" }
        val leaveMs = tap()
        repeat(LeaveFrames) { shoot() }

        // The way in, against the stage's settle spring.
        val spring = TargetBasedAnimation(
            animationSpec = YoinMotion.stageSettleSpring<Float>(),
            typeConverter = Float.VectorConverter,
            initialValue = 0f,
            targetValue = 1f,
        )
        val entering = samples.filter { it.first > enterMs && it.first < leaveMs - 100 }
        val (startMs, maxError) = (enterMs - 20..enterMs + 16).map { start ->
            start to entering.maxOf { (t, v) ->
                abs(v - spring.getValueFromNanos((t - start).coerceAtLeast(0) * 1_000_000L).coerceIn(0f, 1f))
            }
        }.minBy { it.second }
        File(dir.parentFile, "${dir.name}_timing.csv").printWriter().use { csv ->
            csv.println("frame,time_ms,immersive,spring")
            samples.forEachIndexed { i, (t, v) ->
                val expected = when {
                    t < startMs -> "0.0"
                    t < leaveMs - 100 -> spring.getValueFromNanos((t - startMs).coerceAtLeast(0) * 1_000_000L).coerceIn(0f, 1f).toString()
                    else -> ""
                }
                csv.println("${i + 1},$t,$v,$expected")
            }
        }
        println(
            "motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; " +
                "enter tap released t=$enterMs ms (spring from t=$startMs, ${"%.0f".format(spring.durationNanos / 1e6)} ms), " +
                "leave tap released t=$leaveMs ms, max |immersive − spring| = $maxError",
        )
        assertTrue("Focus follows the stage spring (max error $maxError)", maxError < 1e-3f)
    }

    private companion object {
        const val HoldFrames = 30
        const val FocusFrames = 120
        const val LeaveFrames = 75
    }
}
