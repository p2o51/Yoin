package com.gpo.yoin.ui.nowplaying.focusink

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Focus entered in landscape, then turned to portrait (51): the lyric glyphs are drawn at the width and size
 * their rows were measured at, whatever the window has become meanwhile. Drawn at the new, narrower width the
 * old rows lost their ends.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FocusInkTurnGlyphsTest {

    private val pad = FocusInkParams.Pad.toFloat()
    private val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()

    private fun builder(density: Float = 2.625f, size: Float = 25f) =
        FocusInkAtlasBuilder(Typeface.DEFAULT_BOLD, Typeface.DEFAULT, density, size)

    private fun laid(texts: List<String>, width: Float, builder: FocusInkAtlasBuilder) =
        FocusTrackLyrics.laidOut("song", DoubleArray(texts.size) { it * 4.0 }, texts, width, builder)

    private val long = listOf(
        "We fold the evening into boats and send them all the way down where the river goes",
        "我们把黄昏折成小船，顺着河流一直漂到看不见的地方，再慢慢地漂回来",
        "Your name is written on the sail",
    )
    private val short = listOf("Hold on", "慢一点", "Stay")

    /** The rightmost column of [bitmap] with a glyph (its red mask) between rows [top] and [bottom]. */
    private fun rightmostInk(bitmap: Bitmap, top: Int, bottom: Int): Int {
        for (x in bitmap.width - 1 downTo 0) for (y in top until bottom) if (Color.red(bitmap.getPixel(x, y)) > 40) return x
        return -1
    }

    @Test
    fun should_drawEveryRowWhole_atTheWidthItWasMeasuredAt() {
        for ((width, density) in listOf(520f to 2.625f, 363f to 2.625f, 312f to 2f, 700f to 2f)) {
            val b = builder(density)
            val track = laid(long, width, b)
            val atlas = track.buildAtlas(0..2, 0..2)
            for (i in long.indices) {
                val slot = checkNotNull(atlas.slot(i))
                for ((rect, bitmap, scale) in listOf(Triple(slot.regular, atlas.regular, sR), Triple(checkNotNull(slot.bold), checkNotNull(atlas.bold), 1f))) {
                    val k = density * scale
                    assertEquals("line $i at $width: its slot is the column it was laid out in", (width + 2 * pad) * k, rect[2], 0.5f)
                    val ink = rightmostInk(bitmap, rect[1].toInt(), (rect[1] + rect[3]).toInt().coerceAtMost(bitmap.height))
                    val longest = track.layouts[i].rows.maxOf(b.measure::widthDp)
                    assertTrue("line $i at $width is drawn to $ink", ink > 0)
                    // whole: the last glyph of the longest row is there, clear of the texture's edge
                    assertEquals("line $i at $width ends where it was measured to", (pad + longest) * k, ink.toFloat(), 0.06f * longest * k + 3f)
                    assertTrue("line $i at $width runs into the edge of its texture", ink < bitmap.width - 2)
                }
            }
        }
    }

    @Test
    fun should_drawAnew_when_theRowsAreEqualButTheWindowIsNot() {
        val before = laid(short, 520f, builder())
        val narrower = laid(short, 363f, builder())
        val denser = laid(short, 520f, builder(density = 3.5f))
        assertEquals("short lines: the same rows in both", before.layouts, narrower.layouts)
        val asked = FocusAtlasAsk(before, 0..2, 0..2)
        // equal rows are not the same request
        assertNotEquals(asked, FocusAtlasAsk(narrower, 0..2, 0..2))
        assertNotEquals(asked, FocusAtlasAsk(denser, 0..2, 0..2))
        assertEquals(asked, FocusAtlasAsk(before, 0..2, 0..2))
        fun slotWidth(t: FocusTrackLyrics) = checkNotNull(t.buildAtlas(0..2, 0..2).slot(0)).regular[2]
        assertEquals((520f + 2 * pad) * 2.625f * sR, slotWidth(before), 0.5f)
        assertEquals((363f + 2 * pad) * 2.625f * sR, slotWidth(narrower), 0.5f)
        assertEquals((520f + 2 * pad) * 3.5f * sR, slotWidth(denser), 0.5f)
    }
}
