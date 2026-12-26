package com.gpo.yoin.ui.component

import androidx.core.graphics.ColorUtils
import com.gpo.yoin.shared.palette.Palette
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The backdrop colours' HSL maths is shared; it must stay androidx's to the bit, or every card's tint moves. */
@RunWith(RobolectricTestRunner::class)
class HslParityTest {
    @Test
    fun should_matchAndroidx_when_readingHsl() {
        forEachColor { color ->
            val expected = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }
            assertArrayEquals(Integer.toHexString(color), expected, Palette.rgbToHsl(color), 0f)
        }
    }

    @Test
    fun should_matchAndroidx_when_writingHsl() {
        for (hue in 0..720) {
            for (saturation in 0..20) {
                for (lightness in 0..20) {
                    val hsl = floatArrayOf(hue / 2f, saturation / 20f, lightness / 20f)
                    assertEquals(hsl.contentToString(), ColorUtils.HSLToColor(hsl), hslToArgb(hsl))
                }
            }
        }
        forEachColor { color ->
            val hsl = Palette.rgbToHsl(color)
            assertEquals(Integer.toHexString(color), ColorUtils.HSLToColor(hsl), hslToArgb(hsl))
        }
    }

    private fun forEachColor(check: (Int) -> Unit) {
        for (r in 0..255 step 5) for (g in 0..255 step 5) for (b in 0..255 step 5) {
            check((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
        }
    }
}
