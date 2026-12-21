package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * YOI-146 real-image check (not an assertion, not card UI): the real share-image export (the same
 * [ShareImage] + [recordForExport] the sheet saves), with a 潮汐码 drawn by Android's Canvas on the foot row
 * right after "Yoin" (after the mark on a story, which has no "Yoin"), vertically centred on the mark, at
 * 22 / 16 / 12 dp tall (× a story's zoom), plus the image without a code. Writes
 * the PNGs and one manifest line per image for the recognition bench (docs/tidecode-prototype.md, "Real-image
 * test"). Skipped unless `YOIN_TIDECODE_CARD_DIR` names a directory:
 *
 *     YOIN_TIDECODE_CARD_DIR=$PWD/build/tidecode-real/cards ./gradlew :app:testDebugUnitTest --tests '*TideCodeCardRenders*'
 *
 * `YOIN_TIDECODE_CASES` (comma-separated case names) renders only those; `YOIN_TIDECODE_STORY_BRAND=OwnLine` draws
 * the stories' feet with "From Yoin" on its own line ([StoryBrand]).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h720dp-xhdpi")
class TideCodeCardRenders(
    private val case: String,
) {

    @get:Rule
    val rule = createComposeRule()

    private val outDir: File? = System.getenv("YOIN_TIDECODE_CARD_DIR")?.takeIf { it.isNotBlank() }?.let(::File)

    @Test
    fun render() {
        val dir = outDir
        assumeTrue("set YOIN_TIDECODE_CARD_DIR to render", dir != null)
        dir!!.mkdirs()
        // case = layout-format-tone-theme-seed-lang
        val (layoutName, formatName, toneName, theme, seed, lang) = case.split('-').let {
            Parts(it[0], it[1], it[2], it[3], it[4], it[5])
        }
        val dark = theme == "dark"
        RuntimeEnvironment.setQualifiers("+${if (lang == "zh") "zh-rCN" else "en-rUS"}")
        RuntimeEnvironment.setQualifiers("+${if (dark) "night" else "notnight"}")
        val layout = ShareLayout.valueOf(layoutName)
        val format = LyricsShareFormat.valueOf(formatName)
        val tone = ShareTone.valueOf(toneName)
        val scheme: ColorScheme? = SEEDS[seed]?.let { ExpressiveColorSchemeFactory.fromSeed(it, isDark = dark) }
        val content = ShareRenderTest.longCreditsContent(lang)

        val brand = System.getenv("YOIN_TIDECODE_STORY_BRAND")?.takeIf { it.isNotBlank() }?.let(StoryBrand::valueOf) ?: StoryBrandDefault
        var layer: GraphicsLayer? = null
        var colors: ShareCardColors? = null
        rule.setContent {
            YoinTheme(colorSchemeOverride = scheme, darkTheme = dark) {
                colors = tone.colors(MaterialTheme.colorScheme, layout.tab.role)
                val recording = rememberGraphicsLayer()
                layer = recording
                CompositionLocalProvider(LocalStoryBrand provides brand) {
                    ShareImage(content = content, layout = layout, format = format, tone = tone, exportLayer = recording)
                }
            }
        }
        rule.onRoot().captureToImage()
        val export: ImageBitmap = runBlocking { checkNotNull(layer).toImageBitmap() }
        val c = checkNotNull(colors)

        // Where the foot row is, in the export's pixels.
        val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
        val scale = export.width.toDouble() / (image.right - image.left).value
        // The code goes after "Yoin", or after the mark where the foot has no "Yoin" (a story); its size follows
        // the mark's (a story is zoomed).
        val mark = rule.onNodeWithTag(ShareMarkTag, useUnmergedTree = true).getBoundsInRoot()
        val wordmark = rule.onAllNodesWithTag(ShareWordmarkTag, useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.boundsInRoot }.firstOrNull { it.top < mark.bottom.value * density() && it.bottom > mark.top.value * density() }
        val zoom = (mark.right - mark.left) / FootCodeHeight
        val anchorRight = (wordmark?.let { Dp(it.right / density()) } ?: mark.right).let { (it - image.left).value * scale }
        val rowMid = ((mark.top + mark.bottom) / 2 - image.top).value * scale
        val signLeft = signLeftDp()?.let { (it - image.left).value * scale }

        val base = export.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val stem = case
        write(dir, "$stem--none.png", base)
        val manifest = File(dir, "manifest.csv")
        if (!manifest.exists()) {
            manifest.writeText("file,case,layout,format,tone,theme,seed,lang,id,codeHeightPx,codeX,codeY,codeW,signLeft,fits,ink,card\n")
        }
        fun line(file: String, id: Long, h: Double, x: Double, y: Double, w: Double, fits: Boolean) {
            manifest.appendText(
                listOf(
                    file, case, layoutName, formatName, toneName, theme, seed, lang, id, fmt(h), fmt(x), fmt(y), fmt(w),
                    signLeft?.let(::fmt) ?: "", fits, hex(c.content.toArgb()), hex(c.card.toArgb()),
                ).joinToString(",") + "\n",
            )
        }
        line("$stem--none.png", -1, 0.0, 0.0, 0.0, 0.0, true)
        val rnd = Random(case.hashCode())
        for (heightDp in CODE_HEIGHTS_DP) {
            val h = heightDp * scale * zoom
            val s = h / TideCode.HEIGHT
            val x0 = anchorRight + GAP * s
            val y0 = rowMid - h / 2
            val w = TideCode.WIDTH * s
            val id = rnd.nextLong(0, TideCode.MAX_ID + 1)
            val bmp = base.copy(Bitmap.Config.ARGB_8888, true)
            drawCode(Canvas(bmp), id, x0, y0, s, c.content.toArgb())
            // Fits when the code (plus a quiet gap of 2 design units) ends before the sign starts.
            val fits = signLeft == null || x0 + w + 2 * s <= signLeft
            val file = "$stem--h$heightDp--$id.png"
            write(dir, file, bmp)
            line(file, id, h, x0, y0, w, fits)
        }
    }

    private fun density(): Float = RuntimeEnvironment.getApplication().resources.displayMetrics.density

    private data class Parts(val a: String, val b: String, val c: String, val d: String, val e: String, val f: String)

    /** The left edge of the sign's text (dp in root), null when the foot has no sign. */
    private fun signLeftDp(): Dp? {
        val nodes = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(ShareSignTag), useUnmergedTree = true)
            .fetchSemanticsNodes()
        val sign = nodes.firstOrNull() ?: return null
        var left: Float? = null
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsProperties.Text) != null) {
                val l = n.boundsInRoot.left
                left = if (left == null) l else minOf(left!!, l)
            }
            n.children.forEach(::walk)
        }
        walk(sign)
        // Bounds in px at the test density (xhdpi = 2): back to dp.
        val px = left ?: return null
        return Dp(px / RuntimeEnvironment.getApplication().resources.displayMetrics.density)
    }

    private fun drawCode(canvas: Canvas, id: Long, x0: Double, y0: Double, s: Double, ink: Int) {
        val layout = TideCode.encode(id)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            style = Paint.Style.STROKE
        }
        for (d in layout.dots) {
            canvas.drawCircle((x0 + d.x * s).toFloat(), (y0 + d.y * s).toFloat(), (d.diameter / 2 * s).toFloat(), fill)
        }
        for (r in layout.rings) {
            val cx = (x0 + r.x * s).toFloat()
            val cy = (y0 + r.y * s).toFloat()
            stroke.strokeWidth = (r.stroke * s).toFloat()
            canvas.drawCircle(cx, cy, ((r.outerDiameter - r.stroke) / 2 * s).toFloat(), stroke)
            canvas.drawCircle(cx, cy, (r.dotDiameter / 2 * s).toFloat(), fill)
        }
    }

    private fun write(dir: File, name: String, bmp: Bitmap) {
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun fmt(v: Double) = "%.2f".format(java.util.Locale.ROOT, v)
    private fun hex(argb: Int) = "%08X".format(argb)

    companion object {
        /** The code's height on the image: the foot row's 22 dp (the mark's size), and two smaller options. */
        private val CODE_HEIGHTS_DP = listOf(22, 16, 12)

        /** Gap between "Yoin" and the code, design units (13 px at the PDF's 44 px code). */
        private const val GAP = 13.0

        /** Cover seeds besides the app default: the playing palette follows the cover. */
        private val SEEDS = mapOf(
            "yellow" to 0xFFE0B419.toInt(),
            "pink" to 0xFFD0478F.toInt(),
            "blue" to 0xFF2F5FD0.toInt(),
            "orange" to 0xFFE0702E.toInt(),
        )

        private val TONES = listOf("Soft", "Deep", "Vivid", "Mist", "Paper")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params(): List<Array<Any>> {
            val cases = buildList {
                for (theme in listOf("light", "dark")) {
                    TONES.forEach { add("NoteBig-Card-$it-$theme-default-en") }
                    TONES.forEach { add("AboutQuote-Card-$it-$theme-default-en") }
                    add("AboutReceipt-Story-Mist-$theme-default-en")
                    add("NoteBig-Story-Soft-$theme-default-en")
                }
                for (seed in listOf("yellow", "pink", "blue")) TONES.forEach { add("NoteBig-Card-$it-light-$seed-${if (seed == "pink") "zh" else "en"}") }
                listOf("Soft", "Deep", "Vivid").forEach { add("LyricsClassic-Card-$it-light-orange-zh") }
            }
            val only = System.getenv("YOIN_TIDECODE_CASES")?.takeIf { it.isNotBlank() }?.split(',')
            return (only ?: cases).map { arrayOf<Any>(it) }
        }
    }
}
