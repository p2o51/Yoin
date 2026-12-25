package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.shell.PanelFilter
import com.gpo.yoin.desktop.shell.panelItems
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Library's two filter fields match names as Search does: accents, letter width and the order of words don't matter. */
class LibraryMatchTest {
    private val lemonade = LibraryItem("a", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Lemonade", "Beyoncé")
    private val harbor = LibraryItem("b", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")
    private val contents = LibraryContents(emptyList(), listOf(lemonade, harbor), emptyList(), emptyList(), emptyList(), SearchHits())

    private fun fullScreen(query: String) = libraryCells(contents, LibraryFilter.ALL, query, null).map { it.id }

    private fun panel(query: String) = panelItems(emptyList(), contents.albums, PanelFilter.ALL, query).map { it.id }

    @Test
    fun accentsAreOptional() {
        assertEquals(listOf("a"), fullScreen("beyonce"))
        assertEquals(listOf("a"), panel("beyonce"))
    }

    @Test
    fun fullWidthLettersArePlainOnes() {
        assertEquals(listOf("b"), fullScreen("ｈａｒｂｏｒ"))
        assertEquals(listOf("b"), panel("ｈａｒｂｏｒ"))
    }

    @Test
    fun wordsMeetAnyOfTheNamesInAnyOrder() {
        assertEquals(listOf("b"), fullScreen("ono harbor"))
        assertEquals(listOf("b"), panel("ono harbor"))
    }
}
