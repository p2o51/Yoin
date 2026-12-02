package com.gpo.yoin.motionbook

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.navigation.back.OverlayChromeVisibility
import com.gpo.yoin.ui.navigation.back.OverlayPlayerVisibility
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.playerCornerRadiusPx
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Motion book: opening Now Playing from the mini player, and closing it again. The shell's two real
 * ends, wired as YoinNavHost and NowPlayingOverlayHost wire them on the phone: [YoinChromeGroup] (the
 * portrait bar) in [OverlayChromeVisibility] with the shell's enter / exit, and [NowPlayingScreen] in
 * [OverlayPlayerVisibility] (the Expressive rise + fade), both in one [SharedTransitionLayout] so the
 * pill's cover, title and artist morph into the player's (PillMorph.CoverAndText); the host's 50 %
 * scrim and its travel-driven screen corners ([playerCornerRadiusPx]) are re-created around them from
 * the host's own numbers (the host itself needs the view model and the app container). No Home behind:
 * the scrim and the player sit on nothing. A scripted finger taps the pill, holds on the open player,
 * then taps the player's close chevron. Not a check: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*OpenNowPlayingMotion'`
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenNowPlayingMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun openLight() = record("open_np/open_np_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun openDark() = record("open_np/open_np_dark_frames")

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

    /** The player's laid-out offset from its host (NowPlayingOverlayHost's PlayerTravel). */
    private class Travel {
        var host: LayoutCoordinates? = null
        var px by mutableFloatStateOf(0f)

        /** Signed: below its rest is positive, the rise's overshoot above it negative. */
        var y = 0f
        fun update(player: LayoutCoordinates) {
            val host = host?.takeIf { it.isAttached } ?: return
            if (!player.isAttached) return
            val at = host.localPositionOf(player, Offset.Zero)
            px = max(abs(at.x), abs(at.y))
            y = at.y
        }
    }

    private fun stage(dir: File) {
        val cover = MotionStage.loadBitmap(MotionSong.CoverResource)
        val scheme = MotionStage.coverScheme(cover)
        val state = MotionSong.playing()
        var open by mutableStateOf(false)
        val travel = Travel()
        var playerHeightPx = 0
        val baseMs = MotionSong.LineStartMs(5) + 300L
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            val positionMs = MotionStage.playhead(takeStartMs = baseMs)
            YoinTheme(colorSchemeOverride = scheme) {
                MotionStage.ProvideCoverRoom(cover) { ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    SharedTransitionLayout(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) {
                        Box(Modifier.fillMaxSize()) {
                            val navBarBottomPx = WindowInsets.navigationBars.getBottom(LocalDensity.current)
                            // YoinNavHost: the bar, with the portrait form's enter / exit.
                            OverlayChromeVisibility(
                                expanded = open,
                                enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                                    YoinMotion.slideInVertically(role = YoinMotionRole.Standard) { it + navBarBottomPx },
                                exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                                    YoinMotion.slideOutVertically(role = YoinMotionRole.Standard) { it + navBarBottomPx },
                            ) {
                                val barScope = this
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                                    YoinChromeGroup(
                                        form = ShellChromeForm.PortraitBar,
                                        selectedSection = YoinSection.HOME,
                                        currentTrackId = state.songId,
                                        currentTrackTitle = state.songTitle,
                                        currentTrackArtist = state.artist,
                                        currentTrackCoverArtUrl = state.coverArtUrl,
                                        isPlaybackReady = true,
                                        connectionErrorMessage = null,
                                        playbackProgress = positionMs() / MotionSong.DurationMs.toFloat(),
                                        isPlaying = true,
                                        onHomeClick = {},
                                        onNowPlayingClick = { open = true },
                                        onLibraryClick = {},
                                        sharedTransitionScope = this@SharedTransitionLayout,
                                        animatedVisibilityScope = barScope,
                                        morphPillText = true,
                                    )
                                }
                            }
                            // NowPlayingOverlayHost: the scrim, then the player.
                            val scrimAlpha by animateFloatAsState(
                                targetValue = if (open) 0.5f else 0f,
                                animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
                                label = "scrimAlpha",
                            )
                            if (scrimAlpha > 0f) {
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha)))
                            }
                            OverlayPlayerVisibility(
                                expanded = open,
                                modifier = Modifier.fillMaxSize().onPlaced { travel.host = it },
                            ) {
                                Box(
                                    Modifier.fillMaxSize().onGloballyPositioned {
                                        travel.update(it)
                                        playerHeightPx = it.size.height
                                    },
                                ) {
                                    NowPlayingScreen(
                                        uiState = state,
                                        positionMs = positionMs,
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
                                        onDismiss = { open = false },
                                        aboutUiState = AboutUiState.Ready(emptyList()),
                                        stageMode = NowPlayingStageMode.Compact,
                                        presentation = NowPlayingPresentation.Phone,
                                        sharedTransitionScope = this@SharedTransitionLayout,
                                        animatedVisibilityScope = this@OverlayPlayerVisibility,
                                        modifier = Modifier.fillMaxSize().graphicsLayer {
                                            val radiusPx = playerCornerRadiusPx(
                                                travelPx = travel.px,
                                                rampPx = 28.dp.toPx(),
                                                fullRadiusPx = ScreenCorners.radius.toPx(),
                                            )
                                            if (radiusPx > 0f) {
                                                shape = RoundedCornerShape(radiusPx)
                                                clip = true
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                } }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        val samples = mutableListOf<Pair<Long, Float>>()
        fun shoot() {
            stage.frame()
            samples += stage.elapsedMs to travel.y
        }
        fun tap(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
            stage.frame { node.performTouchInput { down(center) } }
            samples += stage.elapsedMs to travel.y
            repeat(4) { shoot() }
            stage.frame { node.performTouchInput { up() } }
            samples += stage.elapsedMs to travel.y
        }
        repeat(HoldFrames) { shoot() }
        tap(rule.onNodeWithText(MotionSong.Title))
        // The lift goes out at the previous frame's time (MotionStage.frame), so the click lands up to a frame earlier.
        val openMs = stage.elapsedMs
        repeat(OpenFrames) { shoot() }
        tap(rule.onNodeWithContentDescription("Close Now Playing"))
        repeat(CloseFrames) { shoot() }

        // The rise, against the Expressive spatial spring it runs on (IntOffset: whole px).
        val spring = TargetBasedAnimation(
            animationSpec = YoinMotion.defaultSpatialSpec<Float>(
                role = YoinMotionRole.Expressive,
                expressiveScheme = MotionScheme.expressive(),
            ),
            typeConverter = Float.VectorConverter,
            initialValue = playerHeightPx.toFloat(),
            targetValue = 0f,
        )
        // From the player's first laid-out frame (before it, it is not composed: offset 0 means absent).
        val rising = samples.filter { it.first > openMs && it.first <= openMs + 1_200L }.dropWhile { it.second == 0f }
        val (startMs, maxError) = (openMs - 17..openMs + 16).map { start ->
            start to rising.maxOf { (t, v) -> abs(v - spring.getValueFromNanos((t - start).coerceAtLeast(0) * 1_000_000L)) }
        }.minBy { it.second }
        File(dir.parentFile, "${dir.name}_timing.csv").printWriter().use { csv ->
            csv.println("frame,time_ms,player_offset_px,spring_px")
            samples.forEachIndexed { i, (t, v) ->
                val expected = when {
                    t < startMs -> Float.NaN
                    t <= openMs + 1_200L -> spring.getValueFromNanos((t - startMs).coerceAtLeast(0) * 1_000_000L)
                    else -> Float.NaN
                }
                csv.println("${i + 1},$t,$v,${if (expected.isNaN()) "" else expected}")
            }
        }
        println(
            "motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; " +
                "open tap released by t=$openMs ms, rise starts t=$startMs ms, spring ${"%.0f".format(spring.durationNanos / 1e6)} ms, " +
                "max |offset − spring| = $maxError px",
        )
        assertTrue("the rise follows the Expressive spatial spring (max error $maxError px)", maxError < 2f)
    }

    private companion object {
        const val HoldFrames = 30
        const val OpenFrames = 90
        const val CloseFrames = 75
    }
}
