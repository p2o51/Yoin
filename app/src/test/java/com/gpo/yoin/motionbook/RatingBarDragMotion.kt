package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.FavoriteButton
import com.gpo.yoin.ui.nowplaying.NowPlayingRatingBar
import com.gpo.yoin.ui.nowplaying.RatingClearSlot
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
 * Motion book: Now Playing's rating bar, dragged. The phone's real rating column — [NowPlayingRatingBar]
 * (the fill on its spring, the number riding the fill's edge) over [RatingClearSlot] with the heart
 * (held, the heart withdraws into the clear button) — composed as NowPlayingScreen composes it, on
 * nothing. A scripted finger: down on the fill's top, an eased drag up to 9.3, a breath, back down to
 * 8.2, lift (the commit lands the rating as the view model would). One touch event per 60 fps frame;
 * every spring between them runs on 1 ms test frames. Not a check: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*RatingBarDragMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RatingBarDragMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun ratingLight() = record("rating/rating_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun ratingDark() = record("rating/rating_dark_frames")

    private val ratingBar = SemanticsMatcher("the rating bar") {
        it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.let { info -> info.range == 0f..10f } == true
    }

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        val cover = MotionStage.loadBitmap("palette/mock-covers/al1.png")
        var rating by mutableStateOf<Float?>(6.4f)
        val scheme = MotionStage.coverScheme(cover)
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        // Room around the column for the heart's bounce and the clear button's swell.
                        Box(Modifier.testTag(MotionStage.StageTag).padding(horizontal = 20.dp, vertical = 16.dp)) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(YoinTokens.NowPlaying.PHONE_RATING_COLUMN.dp).height(372.dp),
                            ) {
                                val clear = remember { RatingClearTarget() }
                                NowPlayingRatingBar(
                                    songId = "motion-1",
                                    rating = rating,
                                    onRatingCommit = { rating = it },
                                    clear = clear,
                                    onRatingClear = { rating = null },
                                    modifier = Modifier.weight(1f).fillMaxSize(),
                                )
                                Spacer(Modifier.height(YoinTokens.NowPlaying.RATING_TO_HEART_GAP.dp))
                                RatingClearSlot(target = clear, starred = true) {
                                    FavoriteButton(isStarred = true, onClick = {})
                                }
                                Spacer(Modifier.size(6.dp))
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, File(root!!, name))
        val bar = rule.onNode(ratingBar)
        // Fractions of the bar (0 = bottom), as the finger's y in the bar's own px.
        var height = 0f
        bar.performTouchInput { height = this.height.toFloat() }
        fun at(fraction: Float) = height * (1f - fraction)
        fun ease(t: Float) = t * t * (3f - 2f * t)
        fun drag(from: Float, to: Float, frames: Int) {
            for (i in 1..frames) {
                val target = at(from + (to - from) * ease(i / frames.toFloat()))
                stage.frame { bar.performTouchInput { moveTo(Offset(centerX, target), delayMillis = 0) } }
            }
        }

        stage.frames(HoldFrames) // at rest, 6.4
        stage.frame { bar.performTouchInput { down(Offset(centerX, at(0.64f))) } } // on the fill's top
        stage.frames(4)
        drag(0.64f, 0.93f, 42) // 0.7 s up
        stage.frames(15) // a breath at the top
        drag(0.93f, 0.82f, 21) // settle back down
        stage.frames(8)
        stage.frame { bar.performTouchInput { up() } }
        stage.frames(HoldFrames + 6)
        println("motion-book $name: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; rating now $rating")
    }

    private companion object {
        const val HoldFrames = 30
    }
}
