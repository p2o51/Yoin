package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The pre-baked paper tiles: the right size, centred, and seamless where they repeat. */
class FocusInkTilesTest {

    private fun r(c: Int) = (c shr 16) and 0xFF

    @Test
    fun should_bakeTriangularGrainAroundMidGrey() {
        val t = focusGrainTile()
        assertEquals(GrainTileSize * GrainTileSize, t.size)
        val mean = t.sumOf { r(it) } / t.size.toDouble()
        assertEquals(127.5, mean, 4.0)
    }

    @Test
    fun should_repeatTheGranulationWithoutASeam() {
        val t = focusGranTile()
        val n = GranTileSize
        assertEquals(n * n, t.size)
        // across the wrap the pattern steps no more than it does inside the tile
        var inside = 0.0
        var across = 0.0
        for (y in 0 until n) {
            inside += abs(r(t[y * n + n / 2]) - r(t[y * n + n / 2 - 1]))
            across += abs(r(t[y * n]) - r(t[y * n + n - 1]))
        }
        assertTrue("seam $across vs $inside", across < inside * 2.5 + n)
    }
}
