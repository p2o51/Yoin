package com.gpo.yoin.ui.detail

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The >= Medium artist hero keeps its ring clear of the name column, the pane's edge and the header (owner
 * 2026-11-30: at Wide the ring, 62dp past a 220dp portrait, ran into "SZA" and its meta line, 56dp away).
 */
class ArtistWideHeroGeometryTest {

    @Test
    fun should_keepTheRingClearOfTheText_when_wideOrMedium() {
        for (desktop in listOf(true, false)) {
            val g = artistWideHeroGeometry(desktop)
            assertTrue("$desktop text gap", g.textGap >= g.ringOverhang + 24.dp)
            assertTrue("$desktop inset", g.inset >= g.ringOverhang)
            assertTrue("$desktop vertical", g.vertical >= g.ringOverhang)
        }
    }

    @Test
    fun should_keepTheBoardsSpacing_when_theRingAlreadyClearsIt() {
        // Medium (180dp portrait, ring 21.6dp past it): the board's 24 inset and 56 gap, unchanged.
        val medium = artistWideHeroGeometry(desktop = false)
        assertEquals(180.dp, medium.portrait)
        assertEquals(24.dp, medium.inset)
        assertEquals(56.dp, medium.vertical)
        assertEquals(56.dp, medium.textGap)
        // Wide (220dp portrait, ring 61.6dp past it): the gap widens to clear it; the 64 inset already does.
        val wide = artistWideHeroGeometry(desktop = true)
        assertEquals(220.dp, wide.portrait)
        assertEquals(64.dp, wide.inset)
        assertEquals(61.6f, wide.vertical.value, 0.01f)
        assertEquals(85.6f, wide.textGap.value, 0.01f)
    }
}
