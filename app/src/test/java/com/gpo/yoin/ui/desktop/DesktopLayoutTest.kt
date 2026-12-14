package com.gpo.yoin.ui.desktop

import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.home.HomeMemoryPill
import com.gpo.yoin.ui.home.HomeWidgetCard
import com.gpo.yoin.ui.home.HomeWidgetTarget
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.home.memoryDeckAngle
import com.gpo.yoin.ui.home.memoryDeckCards
import com.gpo.yoin.ui.memories.MemoryScoreKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLayoutTest {

    @Test
    fun should_useDesktopShell_when_autoInADesktopWindowOfAtLeast960x600() {
        assertTrue(useDesktopShell(DesktopLayoutMode.Auto, desktopWindow = true, width = 960.dp, height = 600.dp))
        assertFalse(useDesktopShell(DesktopLayoutMode.Auto, desktopWindow = true, width = 959.dp, height = 800.dp))
        assertFalse(useDesktopShell(DesktopLayoutMode.Auto, desktopWindow = true, width = 1280.dp, height = 599.dp))
        assertFalse(useDesktopShell(DesktopLayoutMode.Auto, desktopWindow = false, width = 1280.dp, height = 800.dp))
    }

    @Test
    fun should_keepTheBar72Tall_and_dropTheVolumeSliderBeforeTheTitle_when_theWindowNarrows() {
        // Owner 2026-12-04: a little taller than the 56dp cover, not a two-tier block.
        assertEquals(72.dp, DesktopShellMetrics.BarHeight)
        assertTrue(DesktopShellMetrics.BarHeight > DesktopShellMetrics.BarCoverSize)
        // Bar v3e (prototype dkBar3): the wave is 20 % of the window, 200–340dp.
        assertEquals(256.dp, desktopBarLayout(1280.dp, showDevices = true).waveWidth)
        assertEquals(200.dp, desktopBarLayout(960.dp, showDevices = true).waveWidth)
        assertEquals(340.dp, desktopBarLayout(1920.dp, showDevices = true).waveWidth)
        // 1280: everything, the title at its most.
        val wide = desktopBarLayout(1280.dp, showDevices = true)
        assertTrue(wide.volumeSlider)
        assertEquals(DesktopShellMetrics.BarTitleMax, wide.titleWidth)
        // 1000 (the Mac's narrow render) and 960, the shell's least: the slider still fits.
        assertTrue(desktopBarLayout(1000.dp, showDevices = true).volumeSlider)
        val narrow = desktopBarLayout(960.dp, showDevices = true)
        assertTrue(narrow.volumeSlider)
        assertTrue(narrow.titleWidth >= DesktopShellMetrics.BarTitleMin)
        // Everything fits the bar at every width.
        for (window in listOf(960, 1000, 1280, 1440, 1920)) {
            val m = desktopBarLayout(window.dp, showDevices = true)
            val used = desktopBarFixedWidth(m.waveWidth, m.volumeSlider, tools = 4) + m.titleWidth + 12.dp
            assertTrue("$window: $used", used <= window.dp - DesktopShellMetrics.Gap * 2)
        }
        // Narrower still (a bar alone in a test): the slider gives way before the title.
        val tight = desktopBarLayout(900.dp, showDevices = true)
        assertFalse(tight.volumeSlider)
        assertTrue(tight.titleWidth > 0.dp)
    }

    @Test
    fun should_useDesktopShell_when_onAndBigEnough_evenOutsideADesktopWindow() {
        assertTrue(useDesktopShell(DesktopLayoutMode.On, desktopWindow = false, width = 1280.dp, height = 800.dp))
        assertFalse(useDesktopShell(DesktopLayoutMode.On, desktopWindow = false, width = 800.dp, height = 1280.dp))
        assertFalse(useDesktopShell(DesktopLayoutMode.Off, desktopWindow = true, width = 1920.dp, height = 1080.dp))
    }

    @Test
    fun should_beADesktopWindow_when_framedOrOnADesktopOsWithItsKeyboard() {
        assertTrue(isDesktopWindow(desktopOs = false, keyboardHidden = false, captionBarTop = 80))
        assertTrue(isDesktopWindow(desktopOs = true, keyboardHidden = false, captionBarTop = 0))
        // A 2-in-1 folded into tablet mode: full screen, no frame, keyboard away.
        assertFalse(isDesktopWindow(desktopOs = true, keyboardHidden = true, captionBarTop = 0))
        // A tablet: no caption bar, no desktop OS, whatever keyboard is attached.
        assertFalse(isDesktopWindow(desktopOs = false, keyboardHidden = false, captionBarTop = 0))
    }

    @Test
    fun should_narrowThePanel_when_theStageWouldGoBelowItsMinimum() {
        assertEquals(360.dp, desktopPanelWidth(1280.dp))
        assertEquals(292.dp, desktopPanelWidth(960.dp))
        assertEquals(1180.dp, desktopStageWidth(1280.dp, 0f))
        assertEquals(812.dp, desktopStageWidth(1280.dp, 1f))
        assertEquals(560.dp, desktopStageWidth(960.dp, 1f))
    }

    @Test
    fun should_centreTheTitleRowOnTheCaptionBar_when_theWindowHasOne() {
        val (top, height, rooms) = desktopTitleRow(48.dp)
        assertEquals(0.dp, top)
        assertEquals(48.dp, height)
        assertEquals(54.dp, rooms)
        val (bareTop, bareHeight, bareRooms) = desktopTitleRow(0.dp)
        assertEquals(6.dp, bareTop)
        assertEquals(44.dp, bareHeight)
        assertEquals(56.dp, bareRooms)
    }

    @Test
    fun should_shrinkSearchToAKey_when_theRowIsNarrow() {
        assertEquals(460.dp, desktopSearchWidth(1904.dp))
        assertNull(desktopSearchWidth(600.dp))
    }

    @Test
    fun should_listRecentPagesThenPlaylists_when_buildingTheRail() {
        val activities = listOf(
            activity(1, ActivityEntityType.ALBUM, "a1"),
            activity(2, ActivityEntityType.SONG, "s1"),
            activity(3, ActivityEntityType.PLAYLIST, "p1"),
            activity(4, ActivityEntityType.ALBUM, "a1"),
        )
        val playlists = listOf(
            playlist("p1"),
            playlist("p2"),
        )
        val items = desktopRailItems(activities, playlists, buildCoverArtUrl = { "cover/$it" })
        assertEquals(listOf("subsonic:a1", "subsonic:p1", "subsonic:p2"), items.map { it.key })
        assertEquals(DesktopRailItem.Kind.Playlist, items.last().kind)
        assertEquals("cover/p2", items.last().coverUrl)
    }

    @Test
    fun should_fanTheHandAlternately_when_cardsGoDeeper() {
        assertEquals(0f, memoryDeckAngle(0))
        assertEquals(-9f, memoryDeckAngle(1))
        assertEquals(9f, memoryDeckAngle(2))
        assertEquals(-18f, memoryDeckAngle(3))
    }

    @Test
    fun should_dealTheLatestMemoryFirst_when_buildingTheHand() {
        val pill = HomeMemoryPill(
            latest = latest(1),
            noteCount = 0,
            recall = listOf(latest(2), latest(1), latest(3), latest(4), latest(5), latest(6)),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), memoryDeckCards(pill).map { it.sessionId })
        assertTrue(memoryDeckCards(null).isEmpty())
    }

    @Test
    fun should_openTheRail_only_when_theStageKeepsItsMinimum() {
        assertEquals(280.dp, desktopRailWidth(1280.dp, expanded = true, panelOpen = false))
        assertEquals(76.dp, desktopRailWidth(1000.dp, expanded = true, panelOpen = true))
        assertEquals(280.dp, desktopRailWidth(1440.dp, expanded = true, panelOpen = true))
        assertEquals(76.dp, desktopRailWidth(1920.dp, expanded = false, panelOpen = false))
    }

    @Test
    fun should_dealJumpBackInCovers_when_thePillHasNoMemoriesYet() {
        val cards = listOf(
            HomeWidgetCard(
                stableId = "s",
                entityType = MemoryEntityType.ALBUM,
                title = "t",
                subtitle = "a",
                coverArtUrl = "memory",
                target = HomeWidgetTarget.MemoryFocus(9L),
            ),
        ) + (1..4).map { i ->
            HomeWidgetCard(
                stableId = "c$i",
                entityType = MemoryEntityType.ALBUM,
                title = "t",
                subtitle = "a",
                coverArtUrl = "cover$i",
                target = HomeWidgetTarget.AlbumDetail("subsonic:c$i"),
            )
        }
        val hand = memoryDeckCards(null, cards)
        assertEquals(listOf(9L, null, null), hand.map { it.sessionId })
        assertEquals(listOf("memory", "cover1", "cover2"), hand.map { it.coverUrl })
    }

    private fun activity(id: Long, type: ActivityEntityType, entity: String) = ActivityEvent(
        id = id,
        entityType = type.name,
        actionType = ActivityActionType.PLAYED.name,
        entityId = entity,
        title = entity,
        subtitle = "",
        coverArtId = null,
        albumId = null,
        timestamp = 1_000L - id,
    )

    private fun playlist(raw: String) = Playlist(
        id = MediaId("subsonic", raw),
        name = raw,
        owner = null,
        coverArt = CoverRef.SourceRelative(raw),
        songCount = null,
        durationSec = null,
    )

    private fun latest(id: Long) = HomeMemoryPill.Latest(
        sessionId = id,
        albumId = MediaId("subsonic", "m$id"),
        albumName = "Album $id",
        artistName = null,
        coverArtUrl = null,
        scoreKind = MemoryScoreKind.NONE,
        scoreText = null,
    )
}
