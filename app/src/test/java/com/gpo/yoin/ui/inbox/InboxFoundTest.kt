package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * YOI-97: the Inbox has no search of its own; what Library's search finds in it ([inboxSearch]) is the All page's
 * Inbox section — listed entries first, then archived ones, a picture found by its words with the line they're on.
 */
class InboxFoundTest {

    private fun row(id: String, title: String = "", artist: String = "", kind: InboxKind = InboxKind.Song, app: String? = null) =
        InboxRowUi(
            id = id,
            kind = kind,
            title = title,
            artist = artist,
            album = null,
            coverUrl = null,
            origin = InboxOrigin.Shared,
            originService = app,
            listedAt = 0L,
            accounts = emptyList(),
        )

    @Test
    fun should_findNothing_when_theQueryIsBlank() {
        assertNull(inboxSearch("  ", listOf(row("a", "Paper Moon")), emptyList(), emptyMap()))
    }

    @Test
    fun should_listListedEntriesFirst_then_archivedOnes_markedAsSuch() {
        val listed = listOf(row("a", "Paper Moon", "Tommy heavenly6"), row("b", "Idol", "YOASOBI"))
        val archived = listOf(row("c", "Paper Moon", "Nat King Cole"), row("a", "Paper Moon", "Tommy heavenly6"))

        val found = inboxSearch(" paper moon ", listed, archived, emptyMap())!!

        assertEquals("paper moon", found.query)
        assertEquals(listOf("a", "c"), found.rows.map { it.id })
        assertEquals(setOf("c"), found.archivedIds)
        assertTrue(found.snippets.isEmpty())
    }

    @Test
    fun should_findAPictureByItsWords_with_theLineTheyreOn() {
        val picture = row("img", kind = InboxKind.Image, app = "微博")
        val words = mapOf<String, String?>("img" to "晚风吹过的耳机\n冬天单曲循环这首\nさよーならまたいつか！")

        val found = inboxSearch("循环", listOf(picture, row("b", "Idol")), emptyList(), words)!!

        assertEquals(listOf("img"), found.rows.map { it.id })
        val snippet = found.snippets.getValue("img")
        assertTrue(snippet.text.contains("循环"))
    }

    @Test
    fun should_beEmpty_when_nothingHoldsTheWords() {
        val found = inboxSearch("Blue Rev", listOf(row("a", "Paper Moon")), emptyList(), emptyMap())!!
        assertTrue(found.isEmpty)
    }
}
