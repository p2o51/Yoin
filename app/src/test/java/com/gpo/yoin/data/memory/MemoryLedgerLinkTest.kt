package com.gpo.yoin.data.memory

import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** A release under two linked album ids is one album in the ledger's count (album links, owner 2026-11-29). */
class MemoryLedgerLinkTest {

    private fun album(profile: String, id: String) = MemoryLedgerAlbum(profile, "spotify", id, "Lover", "Taylor Swift", null)

    private fun entry(n: Int, album: MemoryLedgerAlbum) =
        MemoryLedgerEntry(id = "e$n", kind = MemoryLedgerKind.AlbumNote, at = n.toLong(), profileId = album.profileId, album = album, text = "x")

    private val entries = listOf(
        entry(1, album("p1", "al-1")),
        entry(2, album("p1", "al-2")),
        entry(3, album("p1", "al-3")),
        // Another account's al-2 is another album: links are per account.
        entry(4, album("p2", "al-2")),
    )

    @Test
    fun should_countALinkedGroupOnce() {
        val linked = linkedLedgerKeys(
            listOf(
                AlbumLink("p1", "spotify", "al-1", "al-2", "linked", 1L),
                AlbumLink("p1", "spotify", "al-2", "al-9", "removed", 1L),
            ),
        )

        assertEquals(mapOf("p1|spotify|al-1" to "p1|spotify|al-1", "p1|spotify|al-2" to "p1|spotify|al-1"), linked)
        assertEquals(3, memoryLedgerStats(entries) { linked[it.key] ?: it.key }.albums)
        assertEquals(4, memoryLedgerStats(entries).albums)
    }
}
