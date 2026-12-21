package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.nowplaying.LyricsShareFormat
import com.gpo.yoin.ui.nowplaying.PreviewShareContent
import com.gpo.yoin.ui.nowplaying.ShareImage
import com.gpo.yoin.ui.nowplaying.ShareLayout
import com.gpo.yoin.ui.nowplaying.ShareTone
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A mention pill's name sits on the line's baseline (YOI-150): the name inside the pill and the same words
 * as plain text later on the line end on the same pixel row, for Chinese, Latin and mixed names, in a note's
 * body, the share card's note size and a heading (scaled). Measured on the drawn pixels: the line is black,
 * the mention red, and the lowest inked row of the pill's name is compared with that of the plain copy.
 *
 * With YOIN_RENDER_OUT set it also writes the cases (`note-mention-<script>.png`), the share card
 * (`note-mention-share-card.png`) and the measured offsets (`note-mention-offsets.txt`) there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
class NoteMentionBaselineTest {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("NoteMention")

    private class Case(val script: String, val size: String, val style: TextStyle, val heading: Boolean, val name: String) {
        val tag = "$script-$size"
        val scale = if (heading) 1.15f else 1f

        // The plain copy of the name closes the line, so both are drawn by the same font at the same size.
        val text = (if (heading) "# " else "") + "在 [@$name](yoin:track/subsonic:t1) 里 $name"
    }

    @Test
    fun mentionName_sharesTheLineBaseline() {
        val layouts = HashMap<String, TextLayoutResult>()
        rule.setContent {
            YoinTheme {
                Column(Modifier.background(Color.White).padding(16.dp)) {
                    Cases.forEach { case ->
                        NoteMarkupBody(
                            text = case.text,
                            // The line in the pill's weight, so the two copies are the same glyphs.
                            style = case.style.copy(fontWeight = FontWeight.SemiBold),
                            color = { Color.Black },
                            mentionColor = Color.Red,
                            isMentionResolved = { true },
                            interactive = false,
                            onTextLayout = { layouts[case.tag] = it },
                            modifier = Modifier.width(380.dp).padding(vertical = 6.dp).testTag(case.tag),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val report = StringBuilder("case\tpill name bottom - plain bottom (px)\tpill name top - plain top (px)\n")
        val offsets = Cases.map { case ->
            val bitmap = rule.onNodeWithTag(case.tag).captureToImage().asAndroidBitmap()
            val offset = measure(bitmap, checkNotNull(layouts[case.tag]), case)
            report.append("${case.tag}\t${offset.bottom}\t${offset.top}\n")
            case to offset
        }

        out?.let { dir ->
            dir.mkdirs()
            val sheet = rule.onRoot().captureToImage().asAndroidBitmap()
            Goldens.saveRender(sheet, File(dir, "note-mention-all.png"), golden = null)
            Cases.map { it.script }.distinct().forEach { script ->
                val rows = Cases.filter { it.script == script }.map { rule.onNodeWithTag(it.tag).captureToImage().asAndroidBitmap() }
                Goldens.saveRender(stack(rows), File(dir, "note-mention-$script.png"), golden = null)
            }
            File(dir, "note-mention-offsets.txt").writeText(report.toString())
        }

        offsets.forEach { (case, offset) ->
            assertTrue("${case.tag}: the pill's name ends ${offset.bottom}px off the line's ($report)", abs(offset.bottom) <= 1)
        }
    }

    /** The share card of the owner's screenshot (NoteBig, Soft): a pill mid-line in Chinese text. */
    @Test
    fun shareCard_render() {
        val dir = out ?: return
        var layer: GraphicsLayer? = null
        rule.setContent {
            YoinTheme {
                val recording = rememberGraphicsLayer()
                layer = recording
                ShareImage(
                    content = PreviewShareContent.copy(
                        note = PreviewShareContent.note?.copy(
                            content = "王菲 2026 年还在 [@嘿](yoin:track/subsonic:t1) 里「送一片海给你」的时候" + // i18n-allow: test data
                                "那艺娜已经挑个烂的果送给坏情郎了。[@Andromeda](yoin:track/subsonic:t2) 和 " + // i18n-allow: test data
                                "[@夏天 Blue](yoin:album/subsonic:a1) 也一样。", // i18n-allow: test data
                        ),
                    ),
                    layout = ShareLayout.NoteBig,
                    format = LyricsShareFormat.Card,
                    tone = ShareTone.Soft,
                    exportLayer = recording,
                )
            }
        }
        rule.onRoot().captureToImage()
        val image = runBlocking { checkNotNull(layer).toImageBitmap() }
        Goldens.saveRender(image.asAndroidBitmap(), File(dir, "note-mention-share-card.png"), golden = null)
    }

    private data class Offset(val bottom: Int, val top: Int)

    /** Lowest / highest inked rows of the pill's name against the plain copy's, in px (positive: the pill's is lower). */
    private fun measure(bitmap: Bitmap, layout: TextLayoutResult, case: Case): Offset {
        val pill = checkNotNull(layout.placeholderRects.firstOrNull()) { "${case.tag}: no pill" }
        val fontPx = with(rule.density) { case.style.fontSize.toPx() } * case.scale
        // The name starts after the pill's lead, cover and gap (NoteMarkupText's Mention*Em).
        val nameLeft = (pill.left + fontPx * (0.22f + 1f + 0.3f)).toInt() + 2
        val nameRight = pill.right.toInt() - 2
        val text = layout.layoutInput.text.text
        val at = text.lastIndexOf(case.name)
        val boxes = (at until at + case.name.length).map(layout::getBoundingBox)
        val plainLeft = boxes.minOf { it.left }.toInt() + 1
        val plainRight = boxes.maxOf { it.right }.toInt() - 1
        val line = layout.getLineForOffset(at)
        val top = (layout.getLineTop(line) - fontPx / 2).toInt().coerceAtLeast(0)
        val bottom = (layout.getLineBottom(line) + fontPx / 2).toInt().coerceAtMost(bitmap.height)
        val pillGround = android.graphics.Color.green(bitmap.getPixel(nameRight, pill.center.y.toInt()))
        val name = inkRows(bitmap, nameLeft, nameRight, top, bottom, ground = pillGround)
        val plain = inkRows(bitmap, plainLeft, plainRight, top, bottom, ground = 255)
        return Offset(bottom = name.last - plain.last, top = name.first - plain.first)
    }

    /** Rows where some pixel in [left, right) is at least half ink (by the green channel, which both inks zero). */
    private fun inkRows(bitmap: Bitmap, left: Int, right: Int, top: Int, bottom: Int, ground: Int): IntRange {
        val rows = (top until bottom).filter { y ->
            (left until right).any { x -> android.graphics.Color.green(bitmap.getPixel(x, y)) <= ground / 2 }
        }
        check(rows.isNotEmpty()) { "no ink in [$left, $right) × [$top, $bottom)" }
        return rows.first()..rows.last()
    }

    private fun stack(rows: List<Bitmap>): Bitmap {
        val width = rows.maxOf { it.width }
        val sheet = Bitmap.createBitmap(width, rows.sumOf { it.height }, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        canvas.drawColor(android.graphics.Color.WHITE)
        var y = 0f
        rows.forEach {
            canvas.drawBitmap(it, 0f, y, null)
            y += it.height
        }
        return sheet
    }

    private companion object {
        val Note = TextStyle(fontFamily = GoogleSansFlex, fontSize = 16.sp, lineHeight = 24.sp)

        // NoteBigBody's note style.
        val Share = TextStyle(fontFamily = GoogleSansFlex, fontSize = 21.sp, lineHeight = 1.38.em)

        val Cases = listOf("cjk" to "嘿", "latin" to "Andromeda", "mixed" to "夏天 Blue").flatMap { (script, name) -> // i18n-allow: test data
            listOf(
                Case(script, "note", Note, heading = false, name = name),
                Case(script, "share", Share, heading = false, name = name),
                Case(script, "heading", Note, heading = true, name = name),
            )
        }
    }
}
