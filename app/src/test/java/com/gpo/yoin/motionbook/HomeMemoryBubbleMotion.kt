package com.gpo.yoin.motionbook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import coil3.SingletonImageLoader
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeEditorialContent
import com.gpo.yoin.ui.home.HomeGreetingAwayLatch
import com.gpo.yoin.ui.home.HomeLayout
import com.gpo.yoin.ui.home.HomeMemoryPill
import com.gpo.yoin.ui.home.InMemoryMemoryBubbleSeenStore
import com.gpo.yoin.ui.home.LocalHomeGreetingOverride
import com.gpo.yoin.ui.home.LocalMemoryBubbleChainChance
import com.gpo.yoin.ui.home.LocalMemoryBubbleChatterDwellMs
import com.gpo.yoin.ui.home.LocalMemoryBubbleIdleMs
import com.gpo.yoin.ui.home.LocalMemoryBubbleSeenStore
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.memories.MemoryScoreKind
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
 * Motion book: the Memories bubble coming out on Home, the greeting sliding away for it, and the
 * bubble flying back into the Memories arrow (the greeting stays away until the time of day moves on,
 * HomeGreetingAwayLatch). Home's real header — [HomeEditorialContent]: the greeting title and the
 * Memories pill's bubble (MemoryBubbleOverlay) — with a memory on the pill and nothing new, so the
 * bubble comes as the idle reminder after 3 s of an untouched Home (no touch involved). Its timers are
 * pinned as the review renders pin them (HomeGreetingSlideRenders: 3 s idle, 2.5 s dwell, no
 * chaining) and the window is focused. Home's cold-open intro plays off camera first; Home's feed is
 * empty (its "No activity yet" card shows under the bubble). Only the header strip is kept (the top
 * 120 dp, status bar included), on nothing. The take is trimmed to the motion with 0.5 s of stillness
 * on each end, and the bubble's still dwell is cut to 1 s (an edit: the frames around it are
 * untouched). Not a check: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*HomeMemoryBubbleMotion'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeMemoryBubbleMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun bubbleLight() = record("bubble/bubble_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun bubbleDark() = record("bubble/bubble_dark_frames")

    private object FocusedWindow : WindowInfo {
        override val isWindowFocused: Boolean get() = true
    }

    private val pill = HomeMemoryPill(
        latest = HomeMemoryPill.Latest(
            sessionId = 7L,
            albumId = MediaId.subsonic("album-1"),
            albumName = MotionSong.Album,
            artistName = MotionSong.Artist,
            coverArtUrl = MotionSong.CoverUrl,
            scoreKind = MemoryScoreKind.ALBUM_RATING,
            scoreText = "8.4",
            writtenAtMillis = System.currentTimeMillis() - 2 * 86_400_000L,
        ),
        noteCount = 3,
        scope = "subsonic|p1",
        // Nothing new: the bubble comes as the idle reminder (3 s of an untouched Home, pinned).
        newsKey = "",
    )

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
        HomeGreetingAwayLatch.awayFor = null
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            MotionStage.SystemBars()
            CompositionLocalProvider(
                LocalMotionProfile provides MotionProfile.Full,
                LocalHomeGreetingOverride provides "The Meridians playing often",
                LocalWindowInfo provides FocusedWindow,
                LocalMemoryBubbleIdleMs provides 3_000L,
                LocalMemoryBubbleChatterDwellMs provides 2_500L,
                LocalMemoryBubbleChainChance provides 0f,
                LocalMemoryBubbleSeenStore provides InMemoryMemoryBubbleSeenStore(),
            ) {
                YoinTheme(colorSchemeOverride = scheme) {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        val controller = rememberStandaloneHomeEditController(HomeLayout.Default)
                        Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) {
                            HomeEditorialContent(
                                activities = emptyList(),
                                editController = controller,
                                memoryPill = pill,
                                onNavigateToSettings = {},
                                onNavigateToMemories = {},
                                onAlbumClick = { _, _ -> },
                                onArtistClick = {},
                                onPlaylistClick = {},
                                onSongClick = {},
                                buildCoverArtUrl = { MotionSong.CoverUrl },
                            )
                        }
                    }
                }
            }
        }
        // Home's cold-open intro, off camera.
        rule.mainClock.advanceTimeBy(IntroMs, ignoreFrameDuration = true)

        val strip = (StripDp * rule.density.density).toInt()
        val width = (412 * rule.density.density).toInt()
        val stage = MotionStage(rule, dir, crop = android.graphics.Rect(0, 0, width, strip))
        stage.frames(TakeFrames)
        val cut = stage.trimStill(keep = HoldFrames, maxStill = MaxStillFrames)
        println(
            "motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s " +
                "(trimmed ${"%.2f".format(cut / 60.0)} s of stillness off the front)",
        )
    }

    private companion object {
        const val HoldFrames = 30
        const val IntroMs = 1_600L
        /**
         * 8 s: the reminder comes 3 s into an untouched Home (sooner when this sandbox already played
         * Home's intro) and is gone ~4.5 s later; the next one (3 s on) stays out of the take.
         */
        const val TakeFrames = 480
        const val StripDp = 120

        /** The bubble's dwell (2.5 s, pinned) is cut to 1 s in the take. */
        const val MaxStillFrames = 60
    }
}
