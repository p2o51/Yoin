package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The torn paper seam: a fixed tear per seed, a 1–4dp core, built once per width, opened by scroll. */
class SeamTornTest {
    private val density = Density(2f)

    @Test
    fun should_keepTheCoreBetweenOneAndFourDp_when_sampledAlongTheTear() {
        var narrowest = Float.MAX_VALUE
        var widest = 0f
        for (i in 0..4000) {
            val c = SeamTorn.column(i * .5f, seed = 7)
            assertTrue("face above the seam at $i", c.face >= .5f - 1e-4f)
            assertTrue("core thinner than 1dp at $i: ${c.core}", c.core >= SeamDissolveTokens.TornCoreMin.value - 1e-4f)
            assertTrue("fibres above the paper at $i", c.fibres >= c.paper)
            narrowest = minOf(narrowest, c.core)
            widest = maxOf(widest, c.core)
        }
        // The band swells and pinches across the whole range, not a stroke of constant width.
        assertTrue("narrowest $narrowest", narrowest < 1.6f)
        assertTrue("widest $widest", widest > 3.2f)
        assertTrue(widest <= SeamDissolveTokens.TornCoreMax.value + 1f)
    }

    @Test
    fun should_tearTheSameEdge_when_theSeedIsTheSame() {
        val a = SeamTorn.column(123.4f, seed = 99)
        val b = SeamTorn.column(123.4f, seed = 99)
        assertEquals(a.paper, b.paper, 0f)
        assertEquals(a.face, b.face, 0f)
        val other = (0..50).map { SeamTorn.column(it * 7f, seed = 100).paper }
        val same = (0..50).map { SeamTorn.column(it * 7f, seed = 99).paper }
        assertNotEquals(same, other)
    }

    @Test
    fun should_buildThePathsOnce_when_onlyTheScrollChanges() {
        val edge = SeamTorn.Edge()
        with(SeamTorn) {
            with(density) {
                assertSame(edge, ensure(edge, 824f, seed = 1))
                ensure(edge, 824f, seed = 1)
                ensure(edge, 824f, seed = 1)
                assertEquals(1, edge.builds)
                ensure(edge, 1600f, seed = 1)
                assertEquals(2, edge.builds)
            }
        }
        // Deep enough for the deepest fibre and the shadow, shallow enough to stay a thin band.
        assertTrue(edge.depth > SeamDissolveTokens.TornDepth.value * 2f)
        assertTrue(edge.depth < 24f * 2f)
    }

    @Test
    fun should_openFromAFlatBar_when_scrolledThroughTheReveal() {
        assertEquals(0f, SeamTorn.open(0f, 64f), 0f)
        assertEquals(1f, SeamTorn.open(64f, 64f), 0f)
        assertEquals(1f, SeamTorn.open(Float.POSITIVE_INFINITY, 64f), 0f)
        assertTrue(SeamTorn.open(16f, 64f) > .25f)
    }

    @Test
    fun should_dimTheCore_when_thePaperIsDark() {
        val light = SeamTorn.colors(Color(0xFFF1ECF4), night = false, fibrePx = 240f)
        val dark = SeamTorn.colors(Color(0xFF1D1B20), night = true, fibrePx = 240f)
        assertTrue(light.core.luminance() > .9f)
        assertTrue(dark.core.luminance() in .25f..light.core.luminance() - .3f)
        // Cool, not warm: blue at least red.
        assertTrue(dark.core.blue >= dark.core.red)
        // Unknown face: the night mode decides.
        assertEquals(Color(0xFFA6A9AC), SeamTorn.colors(null, night = true, fibrePx = 240f).core)
    }
}
