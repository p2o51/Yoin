package com.gpo.yoin.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShellLayoutTest {
    @Test
    fun wideWindowKeepsEverythingTheOwnerChose() {
        val m = ShellLayout.compute(1440f, libraryOpenWanted = true, panelOpenWanted = true, libraryWidthWanted = 400f)
        assertTrue(m.libraryOpen)
        assertEquals(400f, m.libraryWidth)
        assertEquals(ShellLayout.PANEL_WIDE, m.panelWidth)
        assertTrue(m.mainWidth >= ShellLayout.MIN_MAIN)
        assertEquals(ShellLayout.Search.FIELD, m.search)
        assertEquals(1440f, 8f + m.libraryWidth + 8f + m.mainWidth + 8f + m.panelWidth + 8f, 0.01f)
    }

    @Test
    fun theOpenLibraryIsHeldBetweenItsLeastAndItsShareOfTheWindow() {
        assertEquals(ShellLayout.LIBRARY_MIN_OPEN, ShellLayout.compute(1280f, true, false, 100f).libraryWidth)
        assertEquals(1280f * ShellLayout.LIBRARY_MAX_SHARE, ShellLayout.compute(1280f, true, false, 2000f).libraryWidth, 0.01f)
        val rail = ShellLayout.compute(1280f, false, false, 480f)
        assertFalse(rail.libraryOpen)
        assertEquals(ShellLayout.RAIL_COLLAPSED, rail.libraryWidth)
        assertEquals(1280f, 8f + rail.libraryWidth + 8f + rail.mainWidth + 8f, 0.01f)
    }

    @Test
    fun aDragSnapsToTheRailUnderHalfWay() {
        val max = ShellLayout.compute(1280f, true, false).libraryMaxWidth
        assertEquals(ShellLayout.RAIL_COLLAPSED, ShellLayout.dragWidth(ShellLayout.snapToRail - 1f, max))
        assertEquals(ShellLayout.LIBRARY_MIN_OPEN, ShellLayout.dragWidth(ShellLayout.snapToRail + 1f, max))
        assertEquals(400f, ShellLayout.dragWidth(400f, max))
        assertEquals(max, ShellLayout.dragWidth(5000f, max))
    }

    @Test
    fun narrowingNarrowsThenFoldsTheLibraryThenNarrowsThenClosesThePanel() {
        val a = ShellLayout.compute(1280f, libraryOpenWanted = true, panelOpenWanted = true, libraryWidthWanted = 480f)
        assertTrue(a.libraryOpen)
        assertTrue(a.libraryWidth < 480f, "the open Library narrows first")
        assertEquals(ShellLayout.PANEL_WIDE, a.panelWidth)
        val b = ShellLayout.compute(1200f, libraryOpenWanted = true, panelOpenWanted = true, libraryWidthWanted = 480f)
        assertFalse(b.libraryOpen, "then folds to the rail")
        assertEquals(ShellLayout.PANEL_WIDE, b.panelWidth)
        val c = ShellLayout.compute(1000f, libraryOpenWanted = true, panelOpenWanted = true)
        assertEquals(ShellLayout.PANEL_NARROW, c.panelWidth, "then the panel narrows")
        val d = ShellLayout.compute(960f, libraryOpenWanted = false, panelOpenWanted = true)
        assertFalse(d.panelOpen, "and closes when the main page would fall under its minimum")
        listOf(a, b, c, d).forEach { assertTrue(it.mainWidth >= ShellLayout.MIN_MAIN, "main ${it.mainWidth} at ${it.windowWidth}") }
    }

    @Test
    fun searchPutsItsBestMatchBesideTheSongsOnlyWithRoomForTheirTitles() {
        fun beside(window: Float, library: Boolean, panel: Boolean) = ShellLayout.compute(window, library, panel).mainWidth >= ShellLayout.SEARCH_SIDE_BY_SIDE
        assertFalse(beside(1280f, library = true, panel = true))
        assertTrue(beside(1280f, library = true, panel = false))
        assertTrue(beside(1280f, library = false, panel = true))
        assertTrue(beside(1440f, library = true, panel = true), "the first window's size keeps them side by side")
    }

    @Test
    fun homeIsOneColumnBesideAWideLibraryAndTwoBesideTheRail() {
        assertTrue(ShellLayout.homeTwoColumns(ShellLayout.compute(1280f, false, false).mainWidth))
        assertFalse(ShellLayout.homeTwoColumns(ShellLayout.compute(1280f, true, false, 320f).mainWidth))
        assertFalse(ShellLayout.homeTwoColumns(ShellLayout.compute(1280f, true, false, 480f).mainWidth))
    }

    @Test
    fun theLibraryPanelListsWhatWasPlayedFirstAndFilters() {
        fun item(id: String, kind: com.gpo.yoin.desktop.data.ItemKind, title: String, sub: String? = null) =
            com.gpo.yoin.desktop.data.LibraryItem(id, kind, com.gpo.yoin.desktop.player.DesktopSource.SUBSONIC, title, subtitle = sub)
        val a = item("a", com.gpo.yoin.desktop.data.ItemKind.ALBUM, "Harbor Lights", "Kiri Ono")
        val b = item("b", com.gpo.yoin.desktop.data.ItemKind.ALBUM, "夜航船", "陈绮贞")
        val p = item("p", com.gpo.yoin.desktop.data.ItemKind.PLAYLIST, "夜行")
        val r = item("r", com.gpo.yoin.desktop.data.ItemKind.ARTIST, "Kiri Ono")
        assertEquals(listOf(b, a, p, r), panelItems(listOf(b), listOf(a, b, p, r), PanelFilter.ALL, ""))
        assertEquals(listOf(p), panelItems(listOf(b), listOf(a, p, r), PanelFilter.PLAYLISTS, ""))
        assertEquals(listOf(a, r), panelItems(emptyList(), listOf(a, b, p, r), PanelFilter.ALL, "kiri"), "title or artist")
        assertEquals(listOf(b, p), panelItems(emptyList(), listOf(a, b, p, r), PanelFilter.ALL, "夜"))
    }

    @Test
    fun searchShrinksToAnOvalWhenNarrow() {
        assertEquals(ShellLayout.Search.FIELD, ShellLayout.compute(1400f, false, false).search)
        assertEquals(ShellLayout.Search.COMPACT, ShellLayout.compute(1100f, false, false).search)
        assertEquals(ShellLayout.Search.OVAL, ShellLayout.compute(1000f, false, false).search)
        assertEquals(72f, ShellLayout.compute(1000f, false, false).searchWidth)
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
                ShellLayout.Search.OVAL -> (44f + 8f + ShellLayout.SEARCH_OVAL) / 2
            }
            val end = ShellLayout.TITLE_END_KEYS + caption
            assertTrue(w / 2 - half >= end, "end group fits beside the search at $w (${m.search})")
        }
        // The Mac (no inset) keeps its thresholds.
        assertEquals(ShellLayout.Search.FIELD, ShellLayout.compute(1180f, false, false).search)
        // Windows keeps the full search field on a 1280 window.
        assertEquals(ShellLayout.Search.FIELD, ShellLayout.compute(1280f, false, false, titleEndInset = caption).search)
    }
}
