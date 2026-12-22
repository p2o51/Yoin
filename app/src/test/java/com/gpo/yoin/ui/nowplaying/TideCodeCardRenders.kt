package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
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
 * [ShareImage] + [recordForExport] the sheet saves) with the v2 潮汐码 the card itself draws ([LocalShareTideCode]:
 * the mark, then its dots: 22 dp tall on a card, 28 dp on a story's backdrop, under the card), [IDS_PER_CASE]
 * IDs a case, plus the image without a code. Writes the PNGs and one manifest line per image for the recognition
 * bench (docs/tidecode-prototype.md, "Real-image test"). Skipped unless `YOIN_TIDECODE_CARD_DIR` names a directory:
 *
 *     YOIN_TIDECODE_CARD_DIR=$PWD/build/tidecode-real/cards ./gradlew :app:testDebugUnitTest --tests '*TideCodeCardRenders*'
 *
 * `YOIN_TIDECODE_CASES` (comma-separated case names) renders only those; `YOIN_TIDECODE_IDS` sets the codes a case;
 * `YOIN_TIDECODE_STORY_BRAND=MarkOnly` draws the stories without "From Yoin" ([StoryBrand]).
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
        var code by mutableStateOf<Long?>(null)
        var layer: GraphicsLayer? = null
        var colors: ShareCardColors? = null
        rule.setContent {
            YoinTheme(colorSchemeOverride = scheme, darkTheme = dark) {
                colors = tone.colors(MaterialTheme.colorScheme, layout.tab.role)
                val recording = rememberGraphicsLayer()
                layer = recording
                CompositionLocalProvider(LocalStoryBrand provides brand, LocalShareTideCode provides code) {
                    ShareImage(content = content, layout = layout, format = format, tone = tone, exportLayer = recording)
                }
            }
        }
        val manifest = File(dir, "manifest.csv")
        if (!manifest.exists()) {
            manifest.writeText("file,case,layout,format,tone,theme,seed,lang,id,codeHeightPx,codeX,codeY,codeW,signLeft,fits,ink,card\n")
        }
        val rnd = Random(case.hashCode())
        val count = System.getenv("YOIN_TIDECODE_IDS")?.toIntOrNull() ?: IDS_PER_CASE
        val ids = listOf<Long?>(null) + List(count) { rnd.nextLong(0, TideCode.MAX_ID + 1) }
        for (id in ids) {
            rule.runOnIdle { code = id }
            rule.onRoot().captureToImage()
            val export: ImageBitmap = runBlocking { checkNotNull(layer).toImageBitmap() }
            val c = checkNotNull(colors)
            val image = rule.onNodeWithTag(ShareImageTag).getBoundsInRoot()
            val scale = export.width.toDouble() / (image.right - image.left).value
            fun px(dp: Dp, origin: Dp) = (dp - origin).value * scale
            val bmp = export.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
            val dpTall = if (format == LyricsShareFormat.Story && rowOnBackdrop()) StoryCodeHeight.value.toInt() else FootCodeHeight.value.toInt()
            val file = if (id == null) "$case--none.png" else "$case--h$dpTall--$id.png"
            write(dir, file, bmp)
            // Where the code is, in the export's pixels; the code's ink is the row's (the backdrop's on a story).
            val box = id?.let { rule.onNodeWithTag(ShareTideCodeTag, useUnmergedTree = true).getBoundsInRoot() }
            val sign = signBoundsDp()
            val fits = box == null || sign == null ||
                box.right <= sign.left || box.bottom <= sign.top || box.top >= sign.bottom
            val ink = if (format == LyricsShareFormat.Story && rowOnBackdrop()) c.onBackdrop else c.content
            manifest.appendText(
                listOf(
                    file, case, layoutName, formatName, toneName, theme, seed, lang, id ?: -1,
                    fmt(box?.let { px(it.bottom, it.top) } ?: 0.0),
                    fmt(box?.let { px(it.left, image.left) } ?: 0.0),
                    fmt(box?.let { px(it.top, image.top) } ?: 0.0),
                    fmt(box?.let { px(it.right, it.left) } ?: 0.0),
                    sign?.let { fmt(px(it.left, image.left)) } ?: "", fits, hex(ink.toArgb()), hex(c.card.toArgb()),
                ).joinToString(",") + "\n",
            )
        }
    }

    private data class Parts(val a: String, val b: String, val c: String, val d: String, val e: String, val f: String)

    private fun rowOnBackdrop(): Boolean =
        rule.onAllNodes(hasTestTag(StoryBrandRowTag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The box of the sign's text (dp in root), null when the foot has no sign. */
    private fun signBoundsDp(): DpRect? {
        val sign = rule.onAllNodes(hasTestTag(ShareSignTag), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
            ?: return null
        var box: Rect? = null
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsProperties.Text) != null) box = box?.union(n.boundsInRoot) ?: n.boundsInRoot
            n.children.forEach(::walk)
        }
        walk(sign)
        // Bounds in px at the test density (xhdpi = 2): back to dp.
        val d = RuntimeEnvironment.getApplication().resources.displayMetrics.density
        return box?.let { DpRect(Dp(it.left / d), Dp(it.top / d), Dp(it.right / d), Dp(it.bottom / d)) }
    }

    private fun Rect.union(o: Rect) = Rect(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))

    private fun write(dir: File, name: String, bmp: Bitmap) {
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun fmt(v: Double) = "%.2f".format(java.util.Locale.ROOT, v)
    private fun hex(argb: Int) = "%08X".format(argb)

    companion object {
        /** Codes a case: a card always prints it at 22 dp and a story's backdrop at 28 dp, so the IDs vary, not the size. */
        private const val IDS_PER_CASE = 3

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
