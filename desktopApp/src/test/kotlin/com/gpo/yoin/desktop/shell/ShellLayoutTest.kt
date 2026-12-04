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
        assertEquals(288f, ShellLayout.compute(960f, false, false).waveWidth, 0.01f)
        assertEquals(432f, ShellLayout.compute(1440f, false, false).waveWidth, 0.01f)
        assertEquals(520f, ShellLayout.compute(2560f, false, false).waveWidth, 0.01f)
    }

    @Test
    fun homeGoesTwoColumnOnlyWhenWide() {
        assertTrue(ShellLayout.homeTwoColumns(1260f))
        assertFalse(ShellLayout.homeTwoColumns(900f))
    }

    @Test
    fun bottomBarFollowsTheCoverAndItsRightGroupFits() {
        assertTrue(ShellLayout.BOTTOM_BAR - ShellLayout.BAR_COVER in 8f..20f, "a little taller than the cover")
        assertFalse(ShellLayout.compute(960f, false, false).barVolumeSlider)
        assertTrue(ShellLayout.compute(1440f, false, false).barVolumeSlider)
        for (w in listOf(960f, 1040f, 1179f, 1180f, 1280f, 1440f, 1728f, 2560f)) {
            val m = ShellLayout.compute(w, false, false)
            val right = ShellLayout.BAR_KEYS * ShellLayout.BAR_KEY + (ShellLayout.BAR_KEYS - 1) * ShellLayout.BAR_KEY_GAP +
                if (m.barVolumeSlider) ShellLayout.BAR_VOLUME_SLIDER + 8f else 0f
            assertTrue(m.barSideWidth >= right, "right group ($right) clears the centre column at $w (side ${m.barSideWidth})")
        }
    }
}
