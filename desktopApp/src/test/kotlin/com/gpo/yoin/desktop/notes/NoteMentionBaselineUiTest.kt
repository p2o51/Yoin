package com.gpo.yoin.desktop.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A mention pill's name sits on the line's baseline (YOI-150, Android NoteMentionBaselineTest): the name inside
 * the pill and the same words as plain text closing the line end on the same pixel row, for Chinese, Latin and
 * mixed names, in a note's body, a larger body and a heading (scaled). Measured on the drawn pixels: the line is
 * black, the mention red, and the lowest inked row of the pill's name is compared with that of the plain copy.
 * The cases (`note-mention-<script>.png`) and the offsets (`note-mention-offsets.txt`) go to `yoin.shots`/notes.
 */
@OptIn(ExperimentalTestApi::class)
class NoteMentionBaselineUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots", "notes")

    private class Case(val script: String, val size: String, val style: (Typography) -> TextStyle, val heading: Boolean, val name: String) {
        val tag = "case-$script-$size"
        val scale = if (heading) 1.15f else 1f

        // The plain copy of the name closes the line, so both are drawn by the same font at the same size.
        val text = (if (heading) "# " else "") + "在 [@$name](yoin:track/subsonic:t1) $name" // i18n-allow: test data
    }

    @Test
    fun mentionName_sharesTheLineBaseline() = runDesktopComposeUiTest(WIDTH * SCALE.toInt(), 1400 * SCALE.toInt()) {
        val cases = Cases
        val fontSp = HashMap<String, Float>()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                    Column(Modifier.background(Color.White).padding(16.dp)) {
                        cases.forEach { case ->
                            val style = case.style(MaterialTheme.typography)
                            fontSp[case.tag] = style.fontSize.value
                            NoteMarkupText(
                                text = case.text,
                                // The line in the pill's weight, so the two copies are the same glyphs.
                                style = style.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.Black,
                                mentionColor = Color.Red,
                                interactive = false,
                                modifier = Modifier.width((WIDTH - 32).dp).padding(vertical = 6.dp).testTag(case.tag),
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        val sheet = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()

        val report = StringBuilder("case\tpill name bottom - plain bottom (px)\tpill name top - plain top (px)\n")
        val offsets = cases.map { case ->
            val text = onNodeWithTag(case.tag, useUnmergedTree = true).getBoundsInRoot().px()
            val pill = onNode(hasTestTag(NoteMarkupTags.pill(0)) and hasAnyAncestor(hasTestTag(case.tag)), useUnmergedTree = true)
                .getBoundsInRoot().px()
            val fontPx = checkNotNull(fontSp[case.tag]) * SCALE * case.scale
            // The name starts after the pill's lead, cover and gap (NoteMarkupView's *_EM).
            val nameLeft = (pill.left + fontPx * (0.22f + 1f + 0.3f)).toInt() + 2
            val top = (pill.top - fontPx).toInt().coerceAtLeast(text.top.toInt())
            val bottom = (pill.bottom + fontPx).toInt().coerceAtMost(text.bottom.toInt())
            val pillGround = green(sheet.getRGB(pill.right.toInt() - 3, ((pill.top + pill.bottom) / 2).toInt()))
            val name = inkRows(sheet, nameLeft, pill.right.toInt() - 2, top, bottom, ground = pillGround)
            val plain = inkRows(sheet, pill.right.toInt() + 2, text.right.toInt(), top, bottom, ground = 255)
            val offset = (name.last - plain.last) to (name.first - plain.first)
            report.append("${case.tag}\t${offset.first}\t${offset.second}\n")
            case to offset
        }

        shots.mkdirs()
        ImageIO.write(sheet, "png", File(shots, "note-mention-all.png"))
        cases.map { it.script }.distinct().forEach { script ->
            val rows = cases.filter { it.script == script }.map { onNodeWithTag(it.tag, useUnmergedTree = true).getBoundsInRoot().px() }
            val y0 = rows.minOf { it.top }.toInt()
            val y1 = rows.maxOf { it.bottom }.toInt()
            ImageIO.write(sheet.getSubimage(0, y0, sheet.width, y1 - y0), "png", File(shots, "note-mention-$script.png"))
        }
        File(shots, "note-mention-offsets.txt").writeText(report.toString())
        println(report)

        offsets.forEach { (case, offset) ->
            assertTrue(abs(offset.first) <= 1, "${case.tag}: the pill's name ends ${offset.first}px off the line's ($report)")
        }
    }

    private class Px(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private fun DpRect.px() = Px(left.value * SCALE, top.value * SCALE, right.value * SCALE, bottom.value * SCALE)

    private fun green(argb: Int) = (argb shr 8) and 0xFF

    /** Rows where some pixel in [left, right) is at least half ink (by the green channel, which both inks zero). */
    private fun inkRows(image: BufferedImage, left: Int, right: Int, top: Int, bottom: Int, ground: Int): IntRange {
        val rows = (top until bottom).filter { y -> (left until right).any { x -> green(image.getRGB(x, y)) <= ground / 2 } }
        check(rows.isNotEmpty()) { "no ink in [$left, $right) x [$top, $bottom)" }
        return rows.first()..rows.last()
    }

    private companion object {
        const val SEED = 0xFF6750A4.toInt()
        const val SCALE = 2f
        const val WIDTH = 420

        // The notes' body (stickies, clippings, the right panel) and the album note's larger body (AlbumRating).
        val Body: (Typography) -> TextStyle = { it.bodyMedium }
        val Large: (Typography) -> TextStyle = {
            it.bodyLarge.copy(fontSize = 15.sp, lineHeight = 1.55.em, letterSpacing = 0.sp)
        }

        val Cases = listOf("cjk" to "嘿", "latin" to "Andromeda", "mixed" to "夏天 Blue").flatMap { (script, name) -> // i18n-allow: test data
            listOf(
                Case(script, "note", Body, heading = false, name = name),
                Case(script, "large", Large, heading = false, name = name),
                Case(script, "heading", Body, heading = true, name = name),
            )
        }
    }
}
