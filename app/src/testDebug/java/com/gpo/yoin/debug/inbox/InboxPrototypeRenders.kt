package com.gpo.yoin.debug.inbox

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the Inbox prototype (claude/inbox-explore; not a check: skipped unless YOIN_RENDER_OUT names
 * a folder). Every screen on a phone in Chinese, light and dark (`inbox-phone-<theme>-<screen>.png`); the list,
 * the full Inbox (dissolving oldest row, red mark), the full page and the empty state on a tablet, light and dark
 * (`inbox-tablet-<theme>-<screen>.png`), the list scrolled to its capacity footnote (`*-list-end.png`), plus the phone's full pair in English (`inbox-phone-en-light-*.png`); and
 * the add-to-library pull as a frame strip (`inbox-motion-swipe-*.png`, stitched into `inbox-motion-swipe-strip.png`).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxPrototypeRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxPrototypeRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var screen by mutableStateOf(InboxProtoScreen.List)
    private var full by mutableStateOf(false)
    private lateinit var scope: CoroutineScope
    private lateinit var swipes: (String) -> InboxSwipeState

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = renderScreens("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = renderScreens("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = renderScreens("tablet", "light", 800, 1280, TabletScreens)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = renderScreens("tablet", "dark", 800, 1280, TabletScreens)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscapeLight() = renderScreens("tablet-land", "light", 1280, 800, listOf(InboxProtoScreen.Full))

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneEnglishLight() = renderScreens("phone-en", "light", 412, 915, listOf(InboxProtoScreen.Full, InboxProtoScreen.FullPage))

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneMotionLight() = renderSwipe("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneMotionDark() = renderSwipe("dark")

    private fun renderScreens(
        frame: String,
        theme: String,
        width: Int,
        height: Int,
        screens: List<InboxProtoScreen> = InboxProtoScreen.entries,
    ) {
        val dir = setUp() ?: return
        setContent(width, height)
        for (shown in screens) {
            screen = shown
            settle()
            capture(dir, "inbox-$frame-$theme-${shown.name.lowercase()}")
            if (shown == InboxProtoScreen.List) {
                // The list's end: the small capacity footnote under the last row.
                rule.onNode(hasScrollToIndexAction()).performScrollToIndex(state.store.entries.value.size)
                settle()
                capture(dir, "inbox-$frame-$theme-list-end")
            }
        }
    }

    /**
     * The pull: three frames of the drag (short of the line, nearly there, past it: the pill turns accent and the
     * icon pops to "added"), then the release, frame by frame — the row slides off, the pill fills, the row folds
     * and the rows under it come up.
     */
    private fun renderSwipe(theme: String) {
        val dir = setUp() ?: return
        screen = InboxProtoScreen.List
        setContent(412, 915, expandNone = true)
        settle()
        val swipe = swipes("e1")
        val frames = mutableListOf<Pair<String, Bitmap>>()
        fun shoot(label: String) {
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "inbox-motion-swipe-$theme-$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            frames += label to bitmap
        }
        shoot("0-rest")
        val width = swipe.widthPx
        for ((label, fraction) in listOf("1-pull-15" to 0.15f, "2-pull-32" to 0.32f, "3-pull-45-armed" to 0.45f, "4-pull-58" to 0.58f)) {
            rule.runOnIdle { scope.launch { swipe.offset.snapTo(-width * fraction) } }
            advance(420)
            shoot(label)
        }
        val slide = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive, expressiveScheme = MotionScheme.expressive())
        val fold = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard, expressiveScheme = MotionScheme.expressive())
        rule.runOnIdle { scope.launch { swipe.commit(slide, fold) { state.store.addToLibrary("e1") } } }
        var elapsed = 0L
        for (at in ReleaseFramesMs) {
            advance(at - elapsed)
            elapsed = at
            shoot("5-release-${at.toString().padStart(3, '0')}ms")
        }
        strip(dir, "inbox-motion-swipe-$theme-strip", frames)
    }

    private lateinit var state: InboxPrototypeState

    private fun setContent(width: Int, height: Int, expandNone: Boolean = false) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val cover: (String, Int) -> String? = { name, seed -> InboxCovers.url(context, name, seed) }
        LocalInspection.still = true
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    scope = rememberCoroutineScope()
                    key(screen, full) {
                        swipes = rememberInboxSwipeStates()
                        state = androidx.compose.runtime.remember {
                            inboxPrototypeState(screen, cover, full).also { if (expandNone) it.expandedId = null }
                        }
                        InboxProtoContent(screen, state, swipes)
                    }
                }
            }
        }
    }

    private fun setUp(): File? {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        return dir
    }

    private fun advance(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(left, 16L)
            rule.mainClock.advanceTimeBy(step)
            left -= step
        }
        rule.waitForIdle()
    }

    private fun settle() {
        // Covers come off the image loader's own threads, and the doodle draws itself in over ~3 s.
        repeat(10) {
            advance(500)
            Thread.sleep(60)
        }
        advance(2_000)
    }

    private fun capture(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The frames side by side, each cropped to the rows the gesture moves and labelled. */
    private fun strip(dir: File, name: String, frames: List<Pair<String, Bitmap>>) {
        val first = frames.first().second
        val top = (first.height * 0.11f).toInt()
        val bottom = (first.height * 0.52f).toInt()
        val scale = 0.42f
        val cellW = (first.width * scale).toInt()
        val cellH = ((bottom - top) * scale).toInt()
        val labelH = 44
        val gap = 12
        val perRow = 7
        val rows = (frames.size + perRow - 1) / perRow
        val outBitmap = Bitmap.createBitmap(perRow * (cellW + gap) + gap, rows * (cellH + labelH + gap) + gap, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)
        canvas.drawColor(android.graphics.Color.rgb(32, 32, 36))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
        }
        frames.forEachIndexed { i, (label, bitmap) ->
            val x = gap + (i % perRow) * (cellW + gap)
            val y = gap + (i / perRow) * (cellH + labelH + gap)
            canvas.drawText(label, x.toFloat(), (y + 30).toFloat(), text)
            canvas.drawBitmap(bitmap, Rect(0, top, bitmap.width, bottom), Rect(x, y + labelH, x + cellW, y + labelH + cellH), paint)
        }
        File(dir, "$name.png").outputStream().use { outBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val TabletScreens = listOf(InboxProtoScreen.List, InboxProtoScreen.Full, InboxProtoScreen.FullPage, InboxProtoScreen.Empty)
        val ReleaseFramesMs = listOf(16L, 64L, 128L, 192L, 288L, 400L, 520L, 640L, 800L, 1_000L)
    }
}
