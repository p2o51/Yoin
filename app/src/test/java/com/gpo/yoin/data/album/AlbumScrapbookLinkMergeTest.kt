package com.gpo.yoin.data.album

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.albumabout.AlbumAboutContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A linked copy's records laid onto this album's tracks ([mergeLinkedScrapbook]); nothing is ever written. */
class AlbumScrapbookLinkMergeTest {

    private fun t(raw: String) = MediaId("spotify", raw)

    private val link = AlbumScrapbookLinked(
        albumId = t("al-2"),
        albumName = "Lover",
        tracks = emptyList(),
        trackMap = mapOf(t("o1") to t("t1"), t("o2") to t("t2")),
    )

    @Test
    fun should_layScoresNotesAndPlaysOnThisAlbumsTracks() {
        val own = AlbumScrapbookData(
            ratings = mapOf(t("t1") to 9f),
            notes = mapOf(t("t1") to listOf(AlbumScrapbookNote("n-own", "mine", 10L, 5L))),
            playCounts = mapOf(t("t1") to 1),
            plays = AlbumScrapbookPlays(count = 1, firstPlayedAt = 100L, lastPlayedAt = 100L),
            ownHasRecords = true,
        )
        val theirs = AlbumScrapbookData(
            ratings = mapOf(t("o1") to 3f, t("o2") to 7f, t("o9") to 5f),
            notes = mapOf(
                t("o1") to listOf(AlbumScrapbookNote("n-1", "early", 5L, 1L)),
                t("o9") to listOf(AlbumScrapbookNote("n-9", "bonus", null, 1L)),
            ),
            playCounts = mapOf(t("o1") to 2, t("o2") to 4),
            plays = AlbumScrapbookPlays(count = 6, firstPlayedAt = 50L, lastPlayedAt = 90L),
        )

        val merged = mergeLinkedScrapbook(own, listOf(link to theirs))

        // This album's score wins; the other copy's fills a track without one; an unmapped track stays out.
        assertEquals(mapOf(t("t1") to 9f, t("t2") to 7f), merged.ratings)
        assertEquals(listOf("n-1", "n-own"), merged.notes.getValue(t("t1")).map { it.id })
        assertFalse(merged.notes.containsKey(t("o9")))
        assertEquals(mapOf(t("t1") to 3, t("t2") to 4), merged.playCounts)
        assertEquals(AlbumScrapbookPlays(count = 7, firstPlayedAt = 50L, lastPlayedAt = 100L), merged.plays)
        assertEquals(listOf(t("al-2")), merged.linked)
        assertTrue(merged.ownHasRecords)
    }

    @Test
    fun should_putBothCopiesAlbumNotesTogether_oldestFirst_andFillTheAboutAndTitle() {
        val own = AlbumScrapbookData(
            albumNotes = listOf(AlbumScrapbookAlbumNote("a-own", "here", updatedAt = 30L, createdAt = 30L)),
        )
        val about = AlbumAboutContent(blurb = "Their paragraph", generated = true)
        val theirs = AlbumScrapbookData(
            albumNotes = listOf(AlbumScrapbookAlbumNote("a-theirs", "there", updatedAt = 40L, createdAt = 10L)),
            albumAbout = about,
            memoryTitleUser = "Summer",
        )

        val merged = mergeLinkedScrapbook(own, listOf(link to theirs))

        assertEquals(listOf("a-theirs", "a-own"), merged.albumNotes.map { it.id })
        assertEquals("a-theirs", merged.albumNote?.id)
        assertEquals(about, merged.albumAbout)
        assertEquals("Summer", merged.memoryTitleUser)
        assertFalse(merged.ownHasRecords)
    }

    @Test
    fun should_changeNothing_when_notLinked() {
        val own = AlbumScrapbookData(ratings = mapOf(t("t1") to 9f))

        assertEquals(own, mergeLinkedScrapbook(own, emptyList()))
    }

    @Test
    fun should_countOnlyTheListenersOwnRecords() {
        assertFalse(AlbumScrapbookData.Empty.hasListenerRecords())
        assertTrue(AlbumScrapbookData(plays = AlbumScrapbookPlays(count = 1)).hasListenerRecords())
        assertTrue(AlbumScrapbookData(ratings = mapOf(t("t1") to 0f)).hasListenerRecords())
        // The album's About is the AI's, not the listener's.
        assertFalse(AlbumScrapbookData(albumAbout = AlbumAboutContent(blurb = "x", generated = true)).hasListenerRecords())
    }
}
