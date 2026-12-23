package com.gpo.yoin.ui.tips

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import com.gpo.yoin.buildYoinImageLoader
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the tips' demo phones (not a check: skipped unless YOIN_RENDER_OUT names a folder). Each
 * tip is laid out as the tip page lays it out (the prose column, 24dp in from the window's sides), its demo
 * played on the test clock, and a frame taken at each of its moments; the frames go side by side into one
 * strip, `<YOIN_RENDER_OUT>/tip-<tip>-<window>-<theme>.png`. A phone window (360dp) and a tablet held
 * upright (800dp, where the phone grows) cover the demo's two sizes; the phone again in Chinese (`phone-zh`) for the
 * stepped demos' captions. YOIN_TIPS (comma-separated tip names)
 * picks a few; every tip in [Moments] otherwise.
 *
 * Nothing runs off the test clock, so every run takes the same frames: the covers load (Coil, no memory cache)
 * and the demos' work beside their frames ([LocalDemoWorkContext]) runs on the composition's own dispatcher, and the demos'
 * Now Playing leaves Focus v15's stage out ([DemoNowPlayingScreen]). On background threads that work landed
 * whenever the thread finished, and the frames after it moved with it (the note's hold ring and its sheet came
 * out a few frames apart from run to run).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*TipDemoRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TipDemoRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("TipDemo")

    @Config(qualifiers = "en-w360dp-h800dp-night-xhdpi")
    @Test fun phoneDark() = render("phone", "dark")

    @Config(qualifiers = "en-w360dp-h800dp-notnight-xhdpi")
    @Test fun phoneLight() = render("phone", "light")

    @Config(qualifiers = "en-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet", "dark")

    @Config(qualifiers = "zh-rCN-w360dp-h800dp-night-xhdpi")
    @Test fun phoneZhDark() = render("phone-zh", "dark")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-notnight-xhdpi")
    @Test fun phoneZhLight() = render("phone-zh", "light")

    @After
    fun resetImageLoader() = SingletonImageLoader.reset()

    private fun render(window: String, theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        val only = System.getenv("YOIN_TIPS")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        val tips = Moments.keys.filter { only == null || it.name in only }
        rule.mainClock.autoAdvance = false
        val context = ApplicationProvider.getApplicationContext<Context>()
        SingletonImageLoader.setUnsafe(
            buildYoinImageLoader(context).newBuilder()
                .coroutineContext(EmptyCoroutineContext)
                // Each cover decoded at the size its own view asks: a shared cache handed one view the bitmap
                // another tip's read (a palette, on a thread of its own) had left there, and its edges came out
                // a little different depending on which read got there first.
                .memoryCache(null)
                .build(),
        )
        var shown by mutableStateOf<HomeBubbleTip?>(null)
        rule.setContent {
            YoinTheme {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = YoinPageWidths.Prose)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .padding(top = 24.dp),
                    ) {
                        val tip = shown
                        if (tip != null) {
                            key(tip) {
                                Box(modifier = Modifier.testTag("demo")) {
                                    CompositionLocalProvider(LocalDemoWorkContext provides EmptyCoroutineContext) {
                                        TipIllustration(tip = tip, playing = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        tips.forEach { tip ->
            shown = null
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(100)
            shown = tip
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
            val frames = mutableListOf<Bitmap>()
            var at = 0L
            Moments.getValue(tip).forEach { ms ->
                rule.mainClock.advanceTimeBy(ms - at)
                at = ms
                val bounds = rule.onNodeWithTag("demo").fetchSemanticsNode().boundsInRoot
                // (the page's root: an own-root demo phone's screen is a second one, drawn in it)
                val root = rule.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
                val left = bounds.left.toInt().coerceIn(0, root.width - 1)
                val top = bounds.top.toInt().coerceIn(0, root.height - 1)
                frames += Bitmap.createBitmap(
                    root,
                    left,
                    top,
                    bounds.width.toInt().coerceAtMost(root.width - left),
                    bounds.height.toInt().coerceAtMost(root.height - top),
                )
            }
            val gap = 12
            val strip = Bitmap.createBitmap(
                frames.sumOf { it.width } + gap * (frames.size - 1),
                frames.maxOf { it.height },
                Bitmap.Config.ARGB_8888,
            )
            Canvas(strip).apply {
                drawColor(if (theme == "dark") 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                var x = 0f
                frames.forEach {
                    drawBitmap(it, x, 0f, null)
                    x += it.width + gap
                }
            }
            // Goldens: the demos of the scrapbook, the rating and the note (the rest stay review only).
            val golden = tip.name in setOf("AlbumAbout", "ClearRating", "LongPressNote")
            val file = File(dir, "tip-${tip.name}-$window-$theme.png")
            Goldens.saveRender(strip, file, "TipDemo/${tip.name}-$window-$theme".takeIf { golden })
        }
    }

    private companion object {
        /** Each demo's moments (ms after it comes up): at rest, the gesture, the answer, back at rest. */
        val Moments: Map<HomeBubbleTip, List<Long>> = mapOf(
            // The stepped demos: a frame on each step (and each of its answers).
            HomeBubbleTip.Inbox to listOf(1_200L, 3_000L, 5_200L, 6_400L, 8_300L, 10_800L, 13_300L, 15_000L, 16_300L, 18_300L, 19_300L),
            HomeBubbleTip.SearchOtherAccount to listOf(1_000L, 2_300L, 3_600L, 5_000L, 6_300L, 8_000L, 9_500L, 11_500L, 13_500L),
            HomeBubbleTip.LibraryLongPress to listOf(1_000L, 1_900L, 2_900L, 4_300L, 5_400L, 6_400L, 7_900L, 9_500L),
            HomeBubbleTip.CancelSeek to listOf(1_000L, 2_600L, 4_200L, 5_400L, 6_600L),
            HomeBubbleTip.FocusGestures to listOf(800L, 3_000L, 4_600L, 6_400L, 7_400L, 9_000L, 10_500L),
            HomeBubbleTip.HeartToPlaylist to listOf(900L, 2_300L, 3_600L, 5_000L, 6_200L, 8_000L),
            HomeBubbleTip.AskAttach to listOf(800L, 2_600L, 3_900L, 5_000L, 6_500L, 8_500L),
            HomeBubbleTip.MemoryLedger to listOf(800L, 2_300L, 4_000L, 5_000L, 6_800L, 9_500L, 11_000L),
            HomeBubbleTip.Labs to listOf(800L, 2_300L, 3_600L, 5_000L, 6_500L),
            HomeBubbleTip.LibraryCollection to listOf(1_500L, 4_200L, 6_300L, 8_900L, 11_800L, 14_800L, 18_800L),
            HomeBubbleTip.MagicSharing to listOf(2_000L, 3_000L, 4_000L, 6_000L, 7_000L, 10_000L, 12_500L, 18_500L, 21_500L, 23_200L, 25_500L),
            HomeBubbleTip.SearchByLink to listOf(800L, 2_000L, 3_800L, 4_500L, 5_300L, 7_000L),
            HomeBubbleTip.OpenInYoin to listOf(800L, 2_100L, 3_000L, 4_300L, 5_600L, 7_300L),
            HomeBubbleTip.DesktopLayout to listOf(1_000L, 2_500L, 4_500L, 7_500L, 10_500L, 14_000L),
            HomeBubbleTip.HomeScreenWidgets to listOf(800L, 2_300L, 3_400L, 4_500L, 8_500L, 12_500L),
            HomeBubbleTip.AlbumLinks to listOf(800L, 2_600L, 3_700L, 4_800L, 5_750L, 7_800L),
            HomeBubbleTip.ShareCards to listOf(800L, 2_000L, 3_200L, 4_350L, 5_600L, 8_200L),
            HomeBubbleTip.LongPressNote to listOf(800L, 2_300L, 3_300L, 4_300L, 5_300L, 7_000L),
            HomeBubbleTip.AlbumArtistLink to listOf(800L, 2_100L, 2_700L, 3_200L, 4_500L, 6_000L),
            HomeBubbleTip.SingMode to listOf(800L, 2_150L, 3_200L, 4_100L, 5_000L, 6_500L),
            HomeBubbleTip.AlbumAbout to listOf(800L, 2_000L, 3_300L, 4_600L, 5_800L, 8_000L),
            HomeBubbleTip.ClearRating to listOf(800L, 1_900L, 3_200L, 4_100L, 5_600L, 7_000L),
        )
    }
}
