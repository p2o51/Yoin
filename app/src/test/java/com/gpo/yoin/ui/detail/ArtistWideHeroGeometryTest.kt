package com.gpo.yoin.ui.detail

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The >= Medium artist hero keeps its ring clear of the name column (owner 2026-11-30: at Wide the ring, 62dp past
 * a 220dp portrait, ran into "SZA" and its meta line, 56dp away), lines its outer edge up with the section titles
 * below instead of running to ~2dp off the window's edge, and keeps it clear of the top of the page.
 */
class ArtistWideHeroGeometryTest {

    @Test
    fun should_keepTheRingClearOfTheTextAndTheEdges_when_wideOrMedium() {
        for (desktop in listOf(true, false)) {
            val g = artistWideHeroGeometry(desktop)
            assertTrue("$desktop text gap", g.textGap >= g.ringOverhang + 24.dp)
            assertTrue("$desktop top", g.vertical >= g.ringOverhang + 24.dp)
            // The ring's outer edge sits as far in as the section titles (最常播放 / 作品列表).
            val sectionsStart = if (desktop) 48.dp else 24.dp
            assertEquals("$desktop side", sectionsStart.value, (g.inset - g.ringOverhang).value, 0.01f)
        }
    }

    @Test
    fun should_spaceTheHeroAroundTheRing_when_wideOrMedium() {
        val medium = artistWideHeroGeometry(desktop = false)
        assertEquals(180.dp, medium.portrait)
        assertEquals(45.6f, medium.inset.value, 0.01f)
        assertEquals(56.dp, medium.vertical)
        assertEquals(56.dp, medium.textGap)
        val wide = artistWideHeroGeometry(desktop = true)
        assertEquals(220.dp, wide.portrait)
        assertEquals(109.6f, wide.inset.value, 0.01f)
        assertEquals(85.6f, wide.vertical.value, 0.01f)
        assertEquals(85.6f, wide.textGap.value, 0.01f)
    }
}
