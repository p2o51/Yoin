package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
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
 * Review renders of Home's header greeting and the Memories bubble's mark (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder): a frame sequence from a cold open — the intro, the greeting at rest,
 * the mark blooming and the greeting giving way, the bubble flying off — and whether the greeting is back
 * after it. Only the header strip is saved. Files are
 * `<YOIN_RENDER_OUT>/<YOIN_RENDER_TAG>-<size>-<motion>/<NN>-<label>.png`.
 *
 * The idle wait is pinned to 3 s and the chatter dwell to 2.5 s (no chaining), so before and after line up.
 *
 * `YOIN_RENDER_OUT=/path YOIN_RENDER_TAG=after ./gradlew :app:testDebugUnitTest --tests '*HomeGreetingSlideRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeGreetingSlideRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val tag: String = System.getenv("YOIN_RENDER_TAG") ?: "now"

    @Config(qualifiers = "w393dp-h852dp-notnight-xhdpi")
    @Test fun phone() = render("phone-393x852", 393, 852, LongGreeting)

    @Config(qualifiers = "w393dp-h852dp-notnight-xhdpi")
    @Test fun phoneReduced() = render("phone-393x852", 393, 852, LongGreeting, reduced = true)

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletPortrait() = render("tablet-800x1280", 800, 1280, LongGreeting)

    @Config(qualifiers = "w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscape() = render("tablet-1280x800", 1280, 800, LongGreeting)

    @Config(qualifiers = "w880dp-h690dp-notnight-xhdpi")
    @Test fun foldInner() = render("fold-880x690", 880, 690, LongGreeting)

    private fun render(size: String, widthDp: Int, heightDp: Int, greeting: String, reduced: Boolean = false) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        val dir = File(root, "$tag-$size-${if (reduced) "reduced" else "full"}").apply { mkdirs() }
        // Each size is a fresh visit: the greeting up (the sandbox keeps statics between tests).
        HomeGreetingAwayLatch.awayFor = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(
                LocalMotionProfile provides if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full,
                LocalHomeGreetingOverride provides greeting,
                LocalWindowInfo provides FocusedWindow,
                LocalMemoryBubbleIdleMs provides 3_000L,
                LocalMemoryBubbleChatterDwellMs provides 2_500L,
                LocalMemoryBubbleChainChance provides 0f,
            ) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                        val controller = rememberStandaloneHomeEditController(HomeLayout.Default)
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            HomeEditorialContent(
                                activities = emptyList(),
                                editController = controller,
                                onNavigateToSettings = {},
                                onNavigateToMemories = {},
                                onAlbumClick = { _, _ -> },
                                onArtistClick = {},
                                onPlaylistClick = {},
                                onSongClick = {},
                                buildCoverArtUrl = { "" },
                            )
                        }
                    }
                }
            }
        }
        var t = 0L
        var i = 0
        fun shot(label: String) {
            val full = rule.onRoot().captureToImage().asAndroidBitmap()
            val strip = Bitmap.createBitmap(full, 0, 0, full.width, minOf(full.height, StripHeightPx))
            val name = "${i.toString().padStart(3, '0')}-${t}ms-$label.png"
            File(dir, name).outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
            i++
        }
        fun step(ms: Long) {
            rule.mainClock.advanceTimeBy(ms)
            t += ms
        }
        // The intro (once per process; later tests in the same sandbox start at rest).
        while (t < 1_600L) { shot("intro"); step(100L) }
        // At rest, before the mark comes (intro + the 3 s idle).
        // (Only the sandbox's first test plays the intro: the mark comes at about 3 s or 4 s.)
        while (t < 2_500L) step(100L)
        shot("rest")
        while (t < 2_800L) step(100L)
        // The mark blooms, the greeting gives way, the bubble unrolls.
        while (t < 5_300L) { shot("bloom"); step(50L) }
        // The dwell, then it flies back into the arrow (a tip folds back into the title).
        while (t < 6_800L) step(100L)
        while (t < 8_400L) { shot("away"); step(100L) }
        // After it has gone: is the greeting back?
        while (t < 9_000L) step(100L)
        shot("after")
        // The next pulse.
        while (t < 9_600L) step(100L)
        while (t < 11_000L) { shot("next"); step(100L) }
    }

    private object FocusedWindow : WindowInfo {
        override val isWindowFocused: Boolean get() = true
    }

    private companion object {
        const val LongGreeting = "aespa LEMONADE playing often"

        /** The header strip: 160dp at xhdpi. */
        const val StripHeightPx = 320
    }
}
