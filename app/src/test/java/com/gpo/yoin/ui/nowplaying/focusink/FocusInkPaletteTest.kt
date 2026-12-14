package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focus v15's colours against the owner's prototype: the goldens are what yoin-focus-v15.html's
 * `palette()` computed from the very same 40×40 / 32×32 pixels (focusink/palette-golden.txt).
 */
class FocusInkPaletteTest {

    private class Golden(val key: String) {
        lateinit var sample: IntArray
        lateinit var small: IntArray
        lateinit var edge: DoubleArray
        lateinit var seed: DoubleArray
        val values = HashMap<String, DoubleArray>()
    }

    private val goldens: List<Golden> by lazy {
        val text = javaClass.classLoader!!.getResource("focusink/palette-golden.txt")!!.readText()
        val out = ArrayList<Golden>()
        for (line in text.lines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split(' ')
            when (parts[0]) {
                "cover" -> out += Golden(parts[1])
                "sample" -> out.last().sample = parts.drop(1).map { (0xFF000000.toInt() or it.toInt(16)) }.toIntArray()
                "small" -> out.last().small = parts.drop(1).map { (0xFF000000.toInt() or it.toInt(16)) }.toIntArray()
                "edge" -> out.last().edge = parts.drop(1).map { it.toDouble() }.toDoubleArray()
                "seed" -> out.last().seed = parts.drop(1).map { it.toDouble() }.toDoubleArray()
                else -> out.last().values["${parts[0]} ${parts[1]}"] = parts.drop(2).map { it.toDouble() }.toDoubleArray()
            }
        }
        out
    }

    private fun assertClose(msg: String, expected: DoubleArray, actual: DoubleArray, tol: Double) {
        assertEquals("$msg size", expected.size, actual.size)
        for (i in expected.indices) assertEquals("$msg[$i]", expected[i], actual[i], tol)
    }

    @Test
    fun should_matchThePrototypesPalette_when_givenTheSamePixels() {
        assertTrue(goldens.size >= 4)
        for (g in goldens) {
            val source = FocusInkSource(g.sample, g.small, 0.5f)
            for (theme in listOf("light", "dark")) {
                val p = focusInkPalette(source, dark = theme == "dark")
                val head = g.values.getValue("$theme mono")
                val tag = "${g.key}/$theme"
                assertEquals("$tag mono", head[0] == 1.0, p.mono)
                assertEquals("$tag primary hue", head[1], p.primaryHue, 1e-6)
                assertEquals("$tag primary chroma", head[2], p.primaryChroma, 1e-9)
                assertClose("$tag area", g.values.getValue("$theme area"), p.area.flatMap { it.toList() }.toDoubleArray(), 1e-6)
                assertClose("$tag cum", g.values.getValue("$theme cum"), p.cum, 1e-9)
                assertClose("$tag accent", g.values.getValue("$theme acc"), p.accent, 1e-6)
                assertClose("$tag base", g.values.getValue("$theme base"), p.base, 1e-6)
                assertClose("$tag paper", g.values.getValue("$theme paper"), p.paper, 1e-6)
                assertClose("$tag lyrA", g.values.getValue("$theme lyrA"), p.lyricActive, 1e-6)
                assertClose("$tag lyrR", g.values.getValue("$theme lyrR"), p.lyricRest, 1e-6)
                assertClose("$tag title", g.values.getValue("$theme title"), p.title, 1e-6)
                assertClose("$tag pig", g.values.getValue("$theme pig"), p.pigment, 1e-6)
                assertClose("$tag pigRim", g.values.getValue("$theme pigRim"), p.pigmentRim, 1e-6)
            }
        }
    }

    @Test
    fun should_seedTheEdgeAndThePoolLikeThePrototype_when_keyedByTrack() {
        for (g in goldens) {
            val e = FocusEdgeShape.of(g.key)
            val v = FocusInkParams.EdgeVar
            assertEquals(g.edge[0], e.seedX.toDouble(), 1e-3)
            assertEquals(g.edge[1], e.seedY.toDouble(), 1e-3)
            assertEquals(g.edge[2] * v + (1 - v), e.undulation.toDouble(), 1e-5)
            assertEquals((g.edge[3] * v + (1 - v)) * FocusInkParams.EdgeTen, e.tendrils.toDouble(), 1e-5)
            assertEquals(g.edge[4] * v + (1 - v), e.depth.toDouble(), 1e-5)
            val s = focusPoolSeed(g.key)
            assertEquals(g.seed[0], s.first.toDouble(), 1e-4)
            assertEquals(g.seed[1], s.second.toDouble(), 1e-4)
        }
    }

    @Test
    fun should_keepTheLyricsReadable_when_overThePoolsLightnessFloor() {
        // The readable band clamps the pool to L ≥ .835 (light) / ≤ .44 + (darkL − .30) (dark):
        // the current line's colour must read on the worst of that band.
        for (g in goldens) {
            val source = FocusInkSource(g.sample, g.small, 0.5f)
            val light = focusInkPalette(source, dark = false)
            val floorLight = lch(FocusInkParams.Lmin, 0.0, 0.0)
            assertTrue("${g.key} light ${contrastRatio(light.lyricActive, floorLight)}", contrastRatio(light.lyricActive, floorLight) >= 4.5)
            val dark = focusInkPalette(source, dark = true)
            val ceilDark = lch(0.44 + (dark.darkMean - 0.30), 0.0, 0.0)
            assertTrue("${g.key} dark ${contrastRatio(dark.lyricActive, ceilDark)}", contrastRatio(dark.lyricActive, ceilDark) >= 4.5)
        }
    }

    @Test
    fun should_readAPlainCover_when_built() {
        val white = IntArray(64 * 64) { 0xFFFFFFFF.toInt() }
        val s = FocusInkSource.from(white, 64, 64)!!
        assertEquals(0xFFFFFFFF.toInt(), s.sample40[0])
        assertEquals(1f, s.topLuminance, 1e-4f)
        val p = focusInkPalette(s, dark = false)
        assertTrue(p.mono)
        assertEquals(4, p.area.size)
    }

    @Test
    fun should_roundTripOklab_when_converting() {
        val c = doubleArrayOf(0.2, 0.6, 0.9)
        val back = labToRgb(c.toLab())
        for (i in 0..2) assertEquals(c[i], back[i], 1e-6)
    }
}
