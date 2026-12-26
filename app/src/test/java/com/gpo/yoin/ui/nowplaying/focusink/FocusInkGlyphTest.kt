package com.gpo.yoin.ui.nowplaying.focusink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The atlas draws the sharp mask per grapheme. A ligature ('tt' in GoogleSansFlex) puts its whole advance
 * on its first char and 0 on the next, which put the second glyph on the following letter ("Let ẗers").
 * The atlas shapes without ligatures/contextual alternates, so per-grapheme drawing matches the shaped row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusInkGlyphTest {

    private val fontDir = File("../ui/core/src/sharedRes/font")
    private val size = 25.6f * 2.625f

    /** The current-line cut: GoogleSansFlexRounded SemiBold (wght 600, ROND 100). */
    private val current: Typeface = Typeface.Builder(File(fontDir, "google_sans_flex_variable.ttf"))
        .setFontVariationSettings("'wght' 600, 'ROND' 100")
        .build()

    /** The rest-line cut: GoogleSansFlex Normal. */
    private val rest: Typeface = Typeface.createFromFile(File(fontDir, "google_sans_flex_400.ttf"))

    private val samples = listOf(
        "Letters",
        "office",
        "affluent",
        "fi fl ffi ffl ft tt",
        "Letters records and ash on linoleum",
        "사랑의 Letters 그리고 office",
        "ありがとう affluent 手紙 Letters",
        "한국어とにほんご fi/fl",
    )

    private fun paint(face: Typeface, features: String?) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = size
        isSubpixelText = true
        isLinearText = true
        fontFeatureSettings = features
    }

    private fun widths(p: Paint, row: String) = FloatArray(row.length).also { p.getTextWidths(row, it) }

    @Test
    fun should_giveEveryInkedGraphemeItsOwnAdvance_when_ligaturesAreOff() {
        for (row in samples) {
            val features = focusAtlasFeatures(row)
            val cur = paint(current, features)
            val rst = paint(rest, features)
            val origins = focusSharpOrigins(row, widths(cur, row), widths(rst, row)) { a, b -> cur.measureText(row, a, b) }
            assertNotNull("'$row' fell back to whole-row drawing", origins)
            origins!!.zipWithNext().forEach { (a, b) ->
                assertTrue("'$row': grapheme at ${b.first} starts before ${a.first}", b.second > a.second)
            }
        }
    }

    @Test
    fun should_placeGraphemesWhereTheShapedRowPutsThem_when_drawnOneByOne() {
        for (row in samples) {
            val cur = paint(current, focusAtlasFeatures(row))
            val origins = focusGlyphOrigins(row, widths(cur, row))
            for ((start, x) in origins) {
                // the shaped row's own prefix width: where this grapheme sits when the row is drawn whole
                val shaped = cur.getRunAdvance(row, 0, row.length, 0, row.length, false, start)
                assertEquals("'$row' @ $start", shaped, x, 0.75f)
            }
            // and the pixels agree: per-grapheme drawing ≈ the row drawn whole (no glyph on top of another)
            val whole = render(row) { c, y -> c.drawText(row, 4f, y, cur) }
            val split = render(row) { c, y ->
                origins.forEachIndexed { g, (start, x) ->
                    val end = origins.getOrNull(g + 1)?.first ?: row.length
                    c.drawText(row, start, end, 4f + x, y, cur)
                }
            }
            val diff = maxColumnDiff(whole, split)
            assertTrue("'$row': per-grapheme drawing differs from the row by $diff", diff < 0.08f)
        }
    }

    @Test
    fun should_fallBackToTheWholeRow_when_aLigatureSwallowsAGrapheme() {
        // the cause of "Let ẗers": with default features 'tt' is one glyph, its advance on the first t
        val cur = paint(current, null)
        val rst = paint(rest, null)
        val row = "Letters"
        val adv = widths(cur, row)
        assertEquals("the t_t ligature: the second t gets no advance", 0f, adv[3], 0f)
        assertNull(focusSharpOrigins(row, adv, widths(rst, row)) { a, b -> cur.measureText(row, a, b) })
        // and drawing it per grapheme anyway reproduces the bug: a glyph lands on its neighbour
        val origins = focusGlyphOrigins(row, adv)
        val whole = render(row) { c, y -> c.drawText(row, 4f, y, cur) }
        val split = render(row) { c, y ->
            origins.forEachIndexed { g, (start, x) ->
                val end = origins.getOrNull(g + 1)?.first ?: row.length
                c.drawText(row, start, end, 4f + x, y, cur)
            }
        }
        assertTrue(maxColumnDiff(whole, split) > 0.08f)
    }

    @Test
    fun should_keepShapingForJoiningScripts_when_choosingFeatures() {
        assertNull(focusAtlasFeatures("مرحبا"))
        assertEquals(FocusAtlasFeatures, focusAtlasFeatures("Letters 사랑 ありがとう"))
    }

    private fun render(row: String, draw: (Canvas, Float) -> Unit): Bitmap {
        val w = (paint(current, null).measureText(row) + 24f).toInt()
        val h = (size * 1.6f).toInt()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it)
            c.drawColor(Color.TRANSPARENT)
            draw(c, size * 1.1f)
        }
    }

    /** The largest per-column ink difference, as a share of the column's ink: a misplaced glyph shows as a column with ink in one and not the other. */
    private fun maxColumnDiff(a: Bitmap, b: Bitmap): Float {
        var worst = 0f
        val maxInk = a.height * 255f
        for (x in 0 until minOf(a.width, b.width)) {
            var d = 0f
            for (y in 0 until a.height) d += kotlin.math.abs(Color.alpha(a.getPixel(x, y)) - Color.alpha(b.getPixel(x, y)))
            worst = maxOf(worst, d / maxInk)
        }
        return worst
    }
}
