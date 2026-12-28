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

/** An opened picture going back into its print on the Inbox's wall (YOI-186). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PagePieceTest {

    @get:Rule
    val rule = createComposeRule()

    private var left by mutableFloatStateOf(0f)
    private lateinit var face: LayoutCoordinates
    private val spot = PagePieceSpot()

    /** The print: white paper, and a green mark in the middle of its picture, a fifth of that wide. */
    private fun print() = ImageBitmap(PrintPx, PrintPx).also { bitmap ->
        val canvas = Canvas(bitmap)
        val mark = PrintPx * (1 - 2 * Rim) * Mark
        canvas.drawRect(Rect(0f, 0f, PrintPx.toFloat(), PrintPx.toFloat()), Paint().apply { color = Color.White })
        canvas.drawRect(Rect(Offset(PrintPx / 2f, PrintPx / 2f), mark / 2), Paint().apply { color = Color.Green })
    }

    /** A print at the wall's end, leaning, and over it the page with the same picture, taller than it is wide. */
    private fun show(home: Boolean) {
        val piece = PagePiece("a", print(), corner = 0.02f, lean = Lean, rim = Rim, spot = spot)
        rule.setContent {
            Box(Modifier.offset(212.dp, 540.dp).graphicsLayer { rotationZ = Lean }.size(180.dp).pagePieceSpot("a", spot))
            Box(Modifier.fillMaxSize().growsFrom(piece, home = { home }) { left }) {
                Box(
                    Modifier.offset(16.dp, 90.dp).size(380.dp, 520.dp).onPlaced {
                        face = it
                        piece.face = it
                    }.background(Color.Gray),
                ) { Box(Modifier.offset(152.dp, 152.dp).size(380.dp * Mark).background(Color.Green)) }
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
        show(home = true)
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
        show(home = true)
        // The print comes over the page's picture on the way: it must not go at a pace of its own.
        val seen = List(11) { mark(it / 10f) }
        val whole = seen.last() - seen.first()
        seen.zipWithNext { a, b ->
            assertEquals("$seen", whole.x / 10, (b - a).x, 1.5f)
            assertEquals("$seen", whole.y / 10, (b - a).y, 1.5f)
        }
    }

    @Test
    fun the_pages_picture_ends_where_the_print_shows_it() {
        show(home = true)
        val (middle, width) = picture(1f)
        val print = checkNotNull(spot.place())
        assertEquals(print.center.x, middle.x, 0.1f)
        assertEquals(print.center.y, middle.y, 0.1f)
        // The print without the paper round it.
        assertEquals(print.width * (1 - 2 * Rim), width, 0.1f)
    }

    @Test
    fun the_open_page_and_the_first_of_the_way_back_look_the_same() {
        show(home = true)
        val open = picture(0f)
        val gone = picture(0.0001f)
        assertTrue("$open $gone", (gone.first - open.first).getDistance() < 0.2f && abs(gone.second - open.second) < 0.2f)
    }

    private companion object {
        const val Lean = -2f
        const val Rim = 0.036f
        const val PrintPx = 200
        const val Mark = 0.2f
    }
}
