package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A picture opened out of its print on the Inbox's wall, and going back into it: one way, both ways (YOI-186). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PagePieceTest {

    @get:Rule
    val rule = createComposeRule()

    private var left by mutableFloatStateOf(0f)
    private lateinit var face: LayoutCoordinates
    private val spot = PagePieceSpot()

    /** The print: white paper, a green mark in the middle of its picture, a fifth of that wide, and a blue strip at its foot. */
    private fun print() = ImageBitmap(PrintPx, PrintPx).also { bitmap ->
        val canvas = Canvas(bitmap)
        val mark = PrintPx * (1 - 2 * Rim) * Mark
        canvas.drawRect(Rect(0f, 0f, PrintPx.toFloat(), PrintPx.toFloat()), Paint().apply { color = Color.White })
        canvas.drawRect(Rect(Offset(PrintPx / 2f, PrintPx / 2f), mark / 2), Paint().apply { color = Color.Green })
        val edge = PrintPx * Rim
        val inside = PrintPx * (1 - 2 * Rim)
        canvas.drawRect(Rect(edge, edge + inside * (1 - Strip), edge + inside, edge + inside), Paint().apply { color = Color.Blue })
    }

    /** A print at the wall's end, leaning, and over it the page with the same picture, [wide] by [tall]. */
    private fun show(wide: Int = 380, tall: Int = 520) {
        val side = minOf(wide, tall)
        val start = (wide - side) / 2
        val piece = PagePiece("a", print(), corner = 0.02f, lean = Lean, rim = Rim, spot = spot)
        rule.setContent {
            Box(Modifier.offset(212.dp, 540.dp).graphicsLayer { rotationZ = Lean }.size(180.dp).pagePieceSpot("a", spot))
            Box(Modifier.fillMaxSize().growsFrom(piece) { left }) {
                Box(
                    Modifier.offset(16.dp, 90.dp).size(wide.dp, tall.dp).onPlaced {
                        face = it
                        piece.face = it
                    }.background(Color.Gray),
                ) {
                    Box(Modifier.offset((start + side * 0.4f).dp, (side * 0.4f).dp).size((side * Mark).dp).background(Color.Green))
                    Box(Modifier.offset(start.dp, (side * (1 - Strip)).dp).size(side.dp, (side * Strip).dp).background(Color.Blue))
                }
            }
        }
        rule.waitForIdle()
    }

    /** The middle and the width of the page's own picture's top square on the screen, [left] of the way back. */
    private fun picture(at: Float): Pair<Offset, Float> {
        left = at
        rule.waitForIdle()
        val side = face.size.width.toFloat()
        return face.localToWindow(Offset(side / 2, side / 2)) to
            (face.localToWindow(Offset(side, side / 2)) - face.localToWindow(Offset(0f, side / 2))).getDistance()
    }

    @Test
    fun the_pages_picture_goes_back_into_its_print_in_even_steps() {
        show()
        val seen = List(21) { picture(it / 20f) }
        val whole = seen.last().first - seen.first().first
        seen.zipWithNext { (a, wide), (b, narrow) ->
            // No step longer or shorter than another: nothing on the way brakes or hurries it.
            assertEquals(whole.x / 20, (b - a).x, 0.5f)
            assertEquals(whole.y / 20, (b - a).y, 0.5f)
            assertTrue("it only gets smaller: $wide $narrow", narrow < wide)
        }
    }

    /** The middle of all the green that is seen, on the page or on the print. */
    private fun mark(at: Float): Offset {
        left = at
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        var sum = Offset.Zero
        var count = 0
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val color = pixels[x, y]
                if (color.green > 0.8f && color.red < 0.3f) {
                    sum += Offset(x.toFloat(), y.toFloat())
                    count++
                }
            }
        }
        return sum / count.toFloat()
    }

    @Test
    fun what_is_seen_of_the_picture_goes_in_even_steps_too() {
        show()
        // The print comes over the page's picture on the way: it must not go at a pace of its own.
        val seen = List(11) { mark(it / 10f) }
        val whole = seen.last() - seen.first()
        seen.zipWithNext { a, b ->
            assertEquals("$seen", whole.x / 10, (b - a).x, 1.5f)
            assertEquals("$seen", whole.y / 10, (b - a).y, 1.5f)
        }
    }

    /** How many pixels of the strip are seen [left] of the way back. */
    private fun strip(at: Float): Int {
        left = at
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        return (0 until pixels.height).sumOf { y ->
            (0 until pixels.width).count { x -> pixels[x, y].let { it.blue > 0.8f && it.red < 0.4f && it.green < 0.4f } }
        }
    }

    /** At its foot a second copy of the picture, beside the print, would show its strip again. */
    private fun assertOnePicture(share: Float) {
        for (at in listOf(0f, 0.1f, 0.25f, 0.4f, 0.55f, 0.65f, 0.75f, 0.9f)) {
            val side = picture(at).second * share
            assertEquals("at $at", side * side * Strip, strip(at).toFloat(), side * 3)
        }
    }

    @Test
    fun one_picture_is_seen_on_the_way_not_two() {
        show()
        assertOnePicture(1f)
    }

    @Test
    fun a_wide_picture_is_one_too() {
        show(wide = 380, tall = 220)
        assertOnePicture(220f / 380)
    }

    @Test
    fun the_white_paper_goes_bit_by_bit_while_the_print_is_whole() {
        val piece = PagePiece("a", print(), corner = 0.02f, lean = Lean, rim = Rim, spot = spot)
        val off = List(101) { piece.paperOff(it / 100f) }
        assertEquals(1f, off.first(), 0f)
        assertEquals(0f, off.last(), 0f)
        // A frame at the quickest is a sixth of the way: never more than half of the paper with it.
        off.zip(off.drop(16)).forEach { (more, less) -> assertTrue("$more $less", more >= less && more - less < 0.5f) }
        // From here down the page's picture comes through it.
        assertEquals(1f, piece.paperOff(piece.landed), 0.001f)
    }

    @Test
    fun the_pages_picture_ends_where_the_print_shows_it() {
        show()
        val (middle, width) = picture(1f)
        val print = checkNotNull(spot.place())
        assertEquals(print.center.x, middle.x, 0.1f)
        assertEquals(print.center.y, middle.y, 0.1f)
        // The print without the paper round it.
        assertEquals(print.width * (1 - 2 * Rim), width, 0.1f)
    }

    @Test
    fun the_open_page_and_the_first_of_the_way_back_look_the_same() {
        show()
        val open = picture(0f)
        val gone = picture(0.0001f)
        assertTrue("$open $gone", (gone.first - open.first).getDistance() < 0.2f && abs(gone.second - open.second) < 0.2f)
    }

    private companion object {
        const val Lean = -2f
        const val Rim = 0.036f
        const val PrintPx = 200
        const val Mark = 0.2f
        const val Strip = 0.1f
    }
}
