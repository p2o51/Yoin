package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertTrue
import org.junit.Test

/** Focus's keys in the pool's ink: they read on it, their glyphs read on them, and they stay in order. */
class FocusKeyInksTest {

    private fun rgb(argb: Int) = argbToRgb(argb)
    private fun seen(c: Rgb) = rgb(c.toArgb())

    private val palettes: List<Pair<String, FocusInkPalette>> = buildList {
        val steps = listOf(0, 40, 90, 128, 170, 215, 255)
        fun add(name: String, pixel: (Int, Int) -> Int) {
            val data = IntArray(1600) { (0xFF shl 24) or pixel(it % 40, it / 40) }
            add(name to focusCoverInk(FocusInkSource.from(data, 40, 40)!!))
        }
        for (r in steps) for (g in steps) for (b in steps) add("flat $r $g $b") { _, _ -> (r shl 16) or (g shl 8) or b }
        val inks = listOf(0x0b0b10, 0xf5efe0, 0xd9502a, 0x2b3a7a, 0x3f8f5a, 0xe7c04a, 0x8a4a8f, 0x7f7f7f)
        for (a in inks) for (b in inks) if (a != b) {
            add("${a.toString(16)} over ${b.toString(16)}") { x, y -> if ((x - 20) * (x - 20) + (y - 18) * (y - 18) < 150) a else b }
            add("${a.toString(16)} to ${b.toString(16)}") { _, y -> if (y < 20) a else b }
        }
    }

    @Test
    fun everyGlyphReadsOnItsKey_andEveryKeyOnThePaper() {
        for ((name, p) in palettes) {
            val keys = focusKeyInks(p)
            for ((which, key) in listOf("pause" to keys.strong, "next" to keys.middle, "repeat" to keys.quiet)) {
                val glyph = contrastRatio(seen(key.glyph), seen(key.fill))
                val fill = contrastRatio(seen(key.fill), seen(p.paper))
                assertTrue("$name, $which: its glyph has $glyph", glyph >= 4.5)
                assertTrue("$name, $which: it has $fill on the paper", fill >= 1.45)
            }
        }
    }

    @Test
    fun theyAreOneFamily_pauseTheStrongest() {
        for ((name, p) in palettes) {
            val keys = focusKeyInks(p)
            val (strong, middle, quiet) = listOf(keys.strong, keys.middle, keys.quiet).map { contrastRatio(it.fill, p.paper) }
            assertTrue("$name: $strong, $middle, $quiet", strong > middle * 1.4 && middle > quiet * 1.2)
            assertTrue("$name: pause has $strong on the paper", strong >= 3.0)
        }
    }

    @Test
    fun pauseStandsClearOfEveryInkInThePool() {
        val worst = palettes.minBy { (_, p) -> p.area.minOf { contrastRatio(focusKeyInks(p).strong.fill, labToRgb(it)) } }
        val c = worst.second.area.minOf { contrastRatio(focusKeyInks(worst.second).strong.fill, labToRgb(it)) }
        assertTrue("${worst.first}: $c", c >= 2.5)
    }
}
