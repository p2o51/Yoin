package com.gpo.yoin.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShellLayoutTest {
    @Test
    fun wideWindowKeepsEverythingTheOwnerChose() {
        val m = ShellLayout.compute(1440f, railExpandedWanted = true, panelOpenWanted = true)
        assertTrue(m.railExpanded)
        assertEquals(ShellLayout.RAIL_EXPANDED, m.railWidth)
        assertEquals(ShellLayout.PANEL_WIDE, m.panelWidth)
        assertTrue(m.mainWidth >= ShellLayout.MIN_MAIN)
        assertEquals(ShellLayout.Search.FIELD, m.search)
        assertTrue(m.showGreeting)
    }

    @Test
    fun narrowingCollapsesTheRailFirstThenNarrowsThenClosesThePanel() {
        val a = ShellLayout.compute(1200f, railExpandedWanted = true, panelOpenWanted = true)
        assertFalse(a.railExpanded, "the expanded rail goes first")
        assertEquals(ShellLayout.PANEL_WIDE, a.panelWidth)
        val b = ShellLayout.compute(1000f, railExpandedWanted = true, panelOpenWanted = true)
        assertEquals(ShellLayout.PANEL_NARROW, b.panelWidth, "then the panel narrows")
        val c = ShellLayout.compute(960f, railExpandedWanted = false, panelOpenWanted = true)
        assertFalse(c.panelOpen, "and closes when the main page would fall under its minimum")
        listOf(a, b, c).forEach { assertTrue(it.mainWidth >= ShellLayout.MIN_MAIN, "main ${it.mainWidth} at ${it.windowWidth}") }
    }

    @Test
    fun searchShrinksToARoundIconWhenNarrow() {
        assertEquals(ShellLayout.Search.FIELD, ShellLayout.compute(1400f, false, false).search)
        assertEquals(ShellLayout.Search.COMPACT, ShellLayout.compute(1100f, false, false).search)
        assertEquals(ShellLayout.Search.ICON, ShellLayout.compute(1000f, false, false).search)
        assertEquals(44f, ShellLayout.compute(1000f, false, false).searchWidth)
    }

    @Test
    fun windowNeverMeasuresBelowItsMinimum() {
        val m = ShellLayout.compute(600f, false, false)
        assertEquals(ShellLayout.MIN_WINDOW_W, m.windowWidth)
        assertTrue(m.mainWidth >= ShellLayout.MIN_MAIN)
    }

    @Test
    fun waveFollowsTheWindowWithinItsBounds() {
        assertEquals(200f, ShellLayout.compute(960f, false, false).waveWidth, 0.01f)
        assertEquals(256f, ShellLayout.compute(1280f, false, false).waveWidth, 0.01f)
        assertEquals(288f, ShellLayout.compute(1440f, false, false).waveWidth, 0.01f)
        assertEquals(340f, ShellLayout.compute(2560f, false, false).waveWidth, 0.01f)
    }

    @Test
    fun homeGoesTwoColumnOnlyWhenWide() {
        assertTrue(ShellLayout.homeTwoColumns(1260f))
        assertFalse(ShellLayout.homeTwoColumns(900f))
    }

    @Test
    fun bottomBarFollowsTheCoverAndEverythingFits() {
        assertTrue(ShellLayout.BOTTOM_BAR - ShellLayout.BAR_COVER in 8f..20f, "a little taller than the cover")
        assertEquals(88f, ShellLayout.BAR_BAND, "72 dp room framed 8 dp above and below")
        for (w in listOf(960f, 1000f, 1040f, 1180f, 1280f, 1440f, 1728f, 2560f)) {
            val m = ShellLayout.compute(w, false, false)
            assertTrue(m.barVolumeSlider, "the slider stays at $w")
            assertTrue(m.barTitleWidth >= ShellLayout.BAR_TITLE_MIN, "title keeps room at $w (${m.barTitleWidth})")
            assertTrue(m.barTitleWidth <= ShellLayout.BAR_TITLE_MAX)
            val used = ShellLayout.barFixedWidth(m.waveWidth, m.barVolumeSlider, tools = 4) + m.barTitleWidth + 2 * ShellLayout.BAR_FRAME
            assertTrue(used <= w, "bar fits at $w ($used)")
        }
    }

    @Test
    fun theTopRowsEndGroupNeverRunsUnderWindowsCaptionButtons() {
        val caption = 138f // three 46 dp caption buttons
        for (w in listOf(960f, 1040f, 1180f, 1280f, 1440f, 1920f)) {
            val m = ShellLayout.compute(w, false, false, titleEndInset = caption)
            val half = when (m.search) {
                ShellLayout.Search.FIELD -> (44f + 8f + 420f) / 2
                ShellLayout.Search.COMPACT -> (44f + 8f + 240f) / 2
                ShellLayout.Search.ICON -> (44f + 8f + 44f) / 2
            }
            val end = ShellLayout.TITLE_END_KEYS + (if (m.showGreeting) ShellLayout.TITLE_GREETING else 0f) + caption
            assertTrue(w / 2 - half >= end, "end group fits beside the search at $w (${m.search}, greeting ${m.showGreeting})")
        }
        // The Mac (no inset) keeps its thresholds.
        assertEquals(ShellLayout.Search.FIELD, ShellLayout.compute(1180f, false, false).search)
        assertTrue(ShellLayout.compute(1120f, false, false).showGreeting)
        // Windows keeps the full search field on a 1280 window, the greeting only once there's room.
        assertEquals(ShellLayout.Search.FIELD, ShellLayout.compute(1280f, false, false, titleEndInset = caption).search)
        assertTrue(ShellLayout.compute(1280f, false, false, titleEndInset = caption).showGreeting)
        assertTrue(!ShellLayout.compute(1180f, false, false, titleEndInset = caption).showGreeting)
    }
}
