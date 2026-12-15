package com.gpo.yoin.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShellLayoutTest {
    @Test
    fun wideWindowKeepsEverythingTheOwnerChose() {
        val m = ShellLayout.compute(1440f, libraryExpandedWanted = true, panelOpenWanted = true)
        assertTrue(m.libraryExpanded)
        assertEquals(ShellLayout.COMPACT_HOME_MAX, m.compactHomeWidth, "compact Home beside the expanded Library")
        assertEquals(ShellLayout.PANEL_WIDE, m.panelWidth)
        assertEquals(m.libraryWidth, m.mainWidth, "the Library is the large room")
        assertTrue(m.mainWidth >= ShellLayout.MIN_MAIN)
        assertEquals(ShellLayout.Search.FIELD, m.search)
        assertFalse(m.showGreeting, "the greeting moves into compact Home")
        // The rooms add up: gap, Library, gap, compact Home, gap, panel, gap.
        assertEquals(1440f, 8f + m.libraryWidth + 8f + m.compactHomeWidth + 8f + m.panelWidth + 8f, 0.01f)
    }

    @Test
    fun collapsedIsHomeLargeBesideTheRail() {
        val m = ShellLayout.compute(1280f, libraryExpandedWanted = false, panelOpenWanted = false)
        assertFalse(m.libraryExpanded)
        assertEquals(ShellLayout.RAIL_COLLAPSED, m.railWidth)
        assertEquals(m.pageWidth, m.mainWidth)
        assertEquals(1280f, 8f + m.railWidth + 8f + m.mainWidth + 8f, 0.01f)
        assertTrue(m.showGreeting)
    }

    @Test
    fun compactHomeIsReadableAtEveryWidth() {
        assertEquals(ShellLayout.COMPACT_HOME_MIN, ShellLayout.compute(960f, true, false).compactHomeWidth, "the minimum window keeps it")
        assertEquals(307.2f, ShellLayout.compute(1280f, true, false).compactHomeWidth, 0.01f)
        assertEquals(ShellLayout.COMPACT_HOME_MAX, ShellLayout.compute(2560f, true, false).compactHomeWidth)
        listOf(960f, 1280f, 1440f, 2560f).forEach { w ->
            val m = ShellLayout.compute(w, true, false)
            assertTrue(m.libraryWidth >= ShellLayout.MIN_MAIN, "Library ${m.libraryWidth} at $w")
        }
    }

    @Test
    fun narrowingNarrowsThePanelThenCompactHomeStepsAsideThenThePanelCloses() {
        val a = ShellLayout.compute(1200f, libraryExpandedWanted = true, panelOpenWanted = true)
        assertEquals(ShellLayout.PANEL_NARROW, a.panelWidth, "the panel narrows first")
        assertTrue(a.compactHomeWidth > 0)
        val b = ShellLayout.compute(1120f, libraryExpandedWanted = true, panelOpenWanted = true)
        assertEquals(0f, b.compactHomeWidth, "then compact Home steps aside")
        assertTrue(b.panelOpen, "the owner's panel stays")
        assertTrue(b.showGreeting, "the greeting is back in the top row")
        listOf(a, b).forEach { assertTrue(it.mainWidth >= ShellLayout.MIN_MAIN, "main ${it.mainWidth} at ${it.windowWidth}") }
    }

    @Test
    fun narrowingCollapsedNarrowsThenClosesThePanel() {
        val a = ShellLayout.compute(1200f, libraryExpandedWanted = false, panelOpenWanted = true)
        assertEquals(ShellLayout.PANEL_WIDE, a.panelWidth)
        val b = ShellLayout.compute(1000f, libraryExpandedWanted = false, panelOpenWanted = true)
        assertEquals(ShellLayout.PANEL_NARROW, b.panelWidth, "the panel narrows")
        val c = ShellLayout.compute(960f, libraryExpandedWanted = false, panelOpenWanted = true)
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
}
