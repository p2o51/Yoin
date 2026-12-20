package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusCoverInkTest {
    private fun palette(pixel: (Int, Int) -> Long): FocusInkPalette {
        val data = IntArray(1600) { pixel(it % 40, it / 40).toInt() }
        return focusCoverInk(FocusInkSource.from(data, 40, 40)!!)
    }

    @Test
    fun solidLimePaperDoesNotCarryBlackLettering() {
        val ink = palette { x, y -> if (x in 10..29 && y in 14..24) 0xff000000 else 0xff8ace00 }
        assertEquals(1f, ink.solid, .001f)
        assertTrue(!ink.dark)
        assertTrue((ink.area + listOf(ink.accent)).all { labToRgb(it)[1] > .65 })
        assertTrue(contrastRatio(ink.lyricActive, ink.water) >= 4.5)
    }

    @Test
    fun flatSaturatedPaperKeepsLessGrainThanPhotos() {
        val lime = palette { _, _ -> 0xff8ace00 }
        val neutral = palette { _, _ -> 0xffcccccc }
        val texture = focusPaperTexture(lime.solid, lime.water)
        assertTrue(texture in 0.1f..0.2f)
        assertTrue(texture < focusPaperTexture(neutral.solid, neutral.water))
        assertEquals(1f, focusPaperTexture(0f, lime.water), .001f)
    }

    @Test
    fun darkPaperKeepsChromaticDetailsAsInk() {
        val ink = palette { x, y ->
            when {
                x !in 6..33 || y !in 6..33 -> 0xff030303
                x % 3 == 0 -> 0xffffb038
                else -> 0xffec3652
            }
        }
        assertTrue(ink.dark)
        assertTrue(ink.solid > .9f)
        assertTrue(ink.water.max() < .03)
        assertTrue(labToRgb(ink.accent)[0] > .8)
        assertTrue(contrastRatio(ink.lyricActive, ink.water) >= 4.5)
    }

    @Test
    fun blueSkyContinuesPastLargerRedForeground() {
        val ink = palette { x, y -> if (y < 9 || x > 34) 0xff414483 else 0xfffe4024 }
        assertTrue(ink.solid < .1f)
        assertTrue(ink.water[2] > ink.water[0])
        assertTrue(ink.pigment[0] > ink.pigment[2])
    }

    @Test
    fun neutralCoversDoNotInventSaturatedColours() {
        for (colour in listOf(0xff000000, 0xff808080, 0xffffffff)) {
            val ink = palette { _, _ -> colour }
            assertTrue(ink.mono)
            assertTrue(ink.area.all { it.all(Double::isFinite) && labToLch(it)[1] < .02 })
        }
    }
}
