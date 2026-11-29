package com.gpo.yoin.ui.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Focus's melting cover (FocusMelt.kt): the edge colours, the readable solid and the fade's geometry. */
class FocusMeltTest {

    private fun cover(size: Int, at: (x: Int, y: Int) -> Int): IntArray =
        IntArray(size * size) { i -> at(i % size, i / size) }

    private fun channelsClose(expected: Int, actual: Int, slack: Int = 3) {
        for (shift in intArrayOf(16, 8, 0)) {
            val e = (expected shr shift) and 0xFF
            val a = (actual shr shift) and 0xFF
            assertTrue("channel ${shift / 8}: expected $e, got $a", kotlin.math.abs(e - a) <= slack)
        }
    }

    @Test
    fun should_readTheBottomStrip_when_theTopIsAnotherColour() {
        val red = 0xFFE8452C.toInt()
        val blue = 0xFF2E7BD6.toInt()
        val pixels = cover(200) { _, y -> if (y < 150) blue else red }
        channelsClose(red, coverEdgeColor(pixels, 200, 200, CoverSide.Bottom))
    }

    @Test
    fun should_skipTheLastPixels_when_theCoverHasAHairline() {
        val cream = 0xFFF5E6D0.toInt()
        // A 2px black scan line along the very bottom.
        val pixels = cover(200) { _, y -> if (y >= 198) 0xFF000000.toInt() else cream }
        channelsClose(cream, coverEdgeColor(pixels, 200, 200, CoverSide.Bottom))
    }

    @Test
    fun should_takeTheDominantColour_when_theStripHasAFewSpecks() {
        val green = 0xFF2F8F4E.toInt()
        val pixels = cover(200) { x, y -> if (y > 185 && x % 10 == 0) 0xFFFFFFFF.toInt() else green }
        channelsClose(green, coverEdgeColor(pixels, 200, 200, CoverSide.Bottom))
    }

    @Test
    fun should_readEachSide_when_theSidesDiffer() {
        val left = 0xFF101010.toInt()
        val right = 0xFFF0F0F0.toInt()
        val pixels = cover(200) { x, _ -> if (x < 100) left else right }
        val edges = coverEdgesOf(pixels, 200, 200)
        channelsClose(left, edges.left)
        channelsClose(right, edges.right)
        assertEquals(edges.right, edges.of(FocusMeltEdge.End, rtl = false))
        assertEquals(edges.left, edges.of(FocusMeltEdge.End, rtl = true))
    }

    @Test
    fun should_keepTheEdges_when_theFieldJourneys() {
        val pixels = cover(48) { _, y -> if (y < 40) 0xFF3A6EA5.toInt() else 0xFFE8452C.toInt() }
        val field = requireNotNull(buildCoverField(pixels, 48, 48))
        assertEquals(field.edges.bottom, field.journeyed().edges.bottom)
    }

    @Test
    fun should_keepBodyContrast_when_theEdgeIsTooDeepForLightText() {
        val texts = intArrayOf(0xFF8E3A2F.toInt(), 0xFF1D1B20.toInt(), 0xFF49454F.toInt())
        val solid = meltReadable(0xFF000000.toInt(), texts, dark = false)
        texts.forEach { assertTrue(contrastRatio(it, solid) >= MeltTextContrast - 0.01f) }
    }

    @Test
    fun should_deepenTheSolid_when_aBrightEdgeMeetsDarkTheme() {
        val texts = intArrayOf(0xFFFFB4A8.toInt(), 0xFFE6E0E9.toInt(), 0xFFCAC4D0.toInt())
        val solid = meltReadable(0xFFF7F7F4.toInt(), texts, dark = true)
        texts.forEach { assertTrue(contrastRatio(it, solid) >= MeltTextContrast - 0.01f) }
    }

    @Test
    fun should_leaveTheEdgeAlone_when_itAlreadyReads() {
        val pale = 0xFFF5E6D0.toInt()
        assertEquals(pale, meltReadable(pale, intArrayOf(0xFF1D1B20.toInt()), dark = false))
    }

    @Test
    fun should_reachInWithTheSpring_when_motionIsFull() {
        assertEquals(1f, meltFadeStart(0f, reduced = false), 1e-6f)
        assertEquals(MeltFadeStart, meltFadeStart(1f, reduced = false), 1e-6f)
    }

    @Test
    fun should_standAtFullLength_when_motionIsReduced() {
        assertEquals(MeltFadeStart, meltFadeStart(0.1f, reduced = true), 1e-6f)
        assertEquals(MeltFadeStart, meltFadeStart(1f, reduced = true), 1e-6f)
    }

    @Test
    fun should_fadeTheCoverOut_when_itReachesTheEdge() {
        assertEquals(1f, meltCoverAlpha(0f), 1e-6f)
        assertEquals(0f, meltCoverAlpha(1f), 1e-6f)
        // The solid is in before the cover is mostly gone: the room never shows through the fade.
        for (i in 1..9) {
            val t = i / 10f
            val roomThrough = (1f - meltPoolRampIn(t)) * (1f - meltCoverAlpha(t))
            assertTrue("room shows ${"%.2f".format(roomThrough)} at $t", roomThrough < 0.12f)
        }
    }
}
