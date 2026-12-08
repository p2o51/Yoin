package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.LibraryContents

import com.gpo.yoin.desktop.data.HomeFeed
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.JumpCell
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.ported.component.ratingAt
import com.gpo.yoin.desktop.ported.component.ratingLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PagesLogicTest {
    private fun item(id: String, kind: ItemKind = ItemKind.ALBUM, title: String = id) = LibraryItem(id, kind, DesktopSource.SUBSONIC, title)

    @Test
    fun libraryFiltersAreViewsOverOneCollection() {
        val c = LibraryContents(
            recent = listOf(item("b")), albums = listOf(item("a"), item("b")), artists = listOf(item("x", ItemKind.ARTIST)),
            playlists = listOf(item("p", ItemKind.PLAYLIST)), songs = emptyList(), favorites = SearchHits(),
        )
        val seen = LibrarySorting.lastSeen(emptyMap(), emptyMap(), c.recent)
        assertEquals(listOf("b", "a", "p", "x"), libraryCells(c, LibraryFilter.ALL, "", LibrarySort.Recents, seen).map { it.id })
        assertEquals(listOf("a", "b"), libraryCells(c, LibraryFilter.ALBUMS, "", LibrarySort.Alphabetical).map { it.id })
        assertEquals(listOf("p"), libraryCells(c, LibraryFilter.PLAYLISTS, "", LibrarySort.Recents).map { it.id })
        assertEquals(listOf("x"), libraryCells(c, LibraryFilter.ALL, "X", LibrarySort.Recents).map { it.id })
        assertEquals(emptyList(), libraryCells(c, LibraryFilter.INBOX, "", null))
    }

    @Test
    fun albumScoreIsTheMeanOfItsRatedSongs() {
        fun t(id: String) = TrackItem(DesktopTrack(id, DesktopSource.SUBSONIC, id, "a"))
        val tracks = listOf(t("1"), t("2"), t("3"))
        assertEquals(8f, albumScore(tracks, mapOf("subsonic:1" to 7f, "subsonic:2" to 9f)))
        assertNull(albumScore(tracks, emptyMap()))
    }

    @Test
    fun jumpRowsNeverLeaveAWideCardHangingOffTheEnd() {
        fun cell(id: String, wide: Boolean) = JumpCell(item(id), null, null, null, wide)
        val rows = packJumpRows(listOf(cell("a", true), cell("b", true), cell("c", false), cell("d", true), cell("e", false)), cols = 4)
        assertEquals(listOf(listOf(2, 2), listOf(1, 2, 1)), rows.map { r -> r.map { it.second } })
        val tail = packJumpRows(listOf(cell("a", false), cell("b", false), cell("c", false), cell("d", true)), cols = 4)
        assertEquals(listOf(listOf(1, 1, 1, 1)), tail.map { r -> r.map { it.second } }, "a wide cell in the last column becomes a cover")
    }

    @Test
    fun theHeldHeartsBarMapsHeightToScore() {
        assertEquals(10f, ratingAt(0f, 200f))
        assertEquals(0f, ratingAt(200f, 200f))
        assertEquals(5f, ratingAt(100f, 200f))
        assertEquals(0f, ratingAt(260f, 200f), "below the bar is 0.0, a score")
        assertEquals("10", ratingLabel(10f))
        assertEquals("7.4", ratingLabel(7.44f))
        assertNull(ratingLabel(null))
    }

    @Test
    fun searchFindsNotesByTheirWords() {
        val hits = searchNotes("kick", mapOf("subsonic:1" to listOf(com.gpo.yoin.desktop.data.Note(atMs = 72_000, text = "the kick finally lands"))), { "Morning Static" })
        assertEquals("Morning Static", hits.single().title)
        assertEquals(72_000L, hits.single().atMs)
        assertEquals(emptyList(), searchNotes(" ", emptyMap(), { null }))
        HomeFeed.parseIso("bad")
    }

    @Test
    fun activitiesFirstCardIsWiderButTheSecondKeepsItsTitle() {
        assertEquals(400, activitiesSecondWidth(1000, 300), "3 : 2 when the title fits")
        assertEquals(460, activitiesSecondWidth(1000, 460), "widens to its title")
        assertEquals(500, activitiesSecondWidth(1000, 900), "never past half")
    }
}
