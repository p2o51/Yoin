package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.app.addAllHeader
import com.gpo.yoin.desktop.app.pictureTracks
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.inbox.image.OcrLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The Inbox's search on desktop (YOI-97): the field finds entries by name and pictures by the words read in them (the
 * same reading as Android's full-text index), with the line that holds them; and 全部收进歌单 takes a picture's songs as
 * the account in use has them, leaving out what it hasn't got.
 */
class InboxSearchTest {
    private val now = 1_800_000_000_000L

    private fun line(text: String) = OcrLine(text, 0, 0, 100, 10)

    private fun picture(id: String, vararg lines: String, songs: List<InboxImageSongRecord> = emptyList(), state: String = InboxEntries.STATE_INBOX) =
        InboxEntryRecord(
            id = id, kind = InboxEntries.KIND_IMAGE, title = "", artist = "", addedAt = now, state = state,
            image = InboxImageRecord("file:/tmp/$id.png", 10, 20, id, songs = songs, textState = InboxImageRecord.TEXT_READ, lines = lines.map(::line)),
        )

    private fun song(id: String, title: String, artist: String) =
        InboxEntryRecord(id = id, kind = InboxEntries.KIND_SONG, title = title, artist = artist, addedAt = now)

    private val all = listOf(
        picture("weibo", "今天循环 周杰伦的《晴天》", "Bohemian Rhapsody - Queen"),
        picture("photo", "Night Ferry", songs = listOf(InboxImageSongRecord("nav", DesktopSource.SUBSONIC, "t1", "Lemon", "米津玄師"))),
        song("ajala", "Ajala", "Ezra Collective"),
        picture("old", "晴天 live", state = InboxEntries.STATE_ARCHIVED),
    )

    @Test
    fun should_findAPicture_byTheWordsReadInIt_inAnyScript() {
        assertEquals(listOf("weibo"), InboxEntries.search(all, "晴天").map { it.id })
        assertEquals(listOf("weibo"), InboxEntries.search(all, "bohem QUEEN").map { it.id })
        assertTrue(InboxEntries.search(all, "晴朗").isEmpty())
        assertTrue(InboxEntries.search(all, "hemian").isEmpty())
        // Its songs and the entries' own names find them too.
        assertEquals(listOf("photo"), InboxEntries.search(all, "米津").map { it.id })
        assertEquals(listOf("ajala"), InboxEntries.search(all, "ezra").map { it.id })
        assertTrue(InboxEntries.search(all, " ").isEmpty())
        // The archive's search reads the words too.
        assertEquals(listOf("old"), InboxEntries.searchArchived(all, "晴天").map { it.id })
    }

    @Test
    fun should_showTheLineThatHoldsTheWords_lit() {
        val snippet = InboxEntries.snippet(all[0], "晴天")!!
        assertEquals("晴天", snippet.text.substring(snippet.highlight))
        val latin = InboxEntries.snippet(all[0], "bohem")!!
        assertEquals("Bohem", latin.text.substring(latin.highlight))
        // Found by a song's name, not its words: no line to show.
        assertNull(InboxEntries.snippet(all[1], "米津"))
        assertNull(InboxEntries.snippet(all[2], "ajala"))
    }

    @Test
    fun should_takeEachSongAsTheAccountInUseHasIt_andLeaveOutWhatItHasnt() = runBlocking {
        val lib = object : MusicLibrary by NoLibrary {
            val asked = mutableListOf<String>()
            override suspend fun search(query: String): SearchHits {
                asked += query
                return if ("Bohemian" in query) {
                    SearchHits(songs = listOf(TrackItem(DesktopTrack("n-bo", DesktopSource.SUBSONIC, "Bohemian Rhapsody", "Queen"))))
                } else {
                    // Something by that name, but not the song: the judge says no.
                    SearchHits(songs = listOf(TrackItem(DesktopTrack("n-x", DesktopSource.SUBSONIC, "Sunny Day", "Someone Else"))))
                }
            }
        }
        val songs = listOf(
            InboxImageSongRecord("nav", DesktopSource.SUBSONIC, "t1", "晴天", "周杰伦"),
            InboxImageSongRecord("spotify", DesktopSource.SPOTIFY_CONNECT, "sp1", "Bohemian Rhapsody", "Queen"),
            InboxImageSongRecord("spotify", DesktopSource.SPOTIFY_CONNECT, "sp2", "Lemon", "米津玄師"),
        )
        val found = pictureTracks(lib, "nav", songs, "周杰伦的《晴天》\nBohemian Rhapsody - Queen\nLemon 米津玄師")
        assertEquals(listOf("t1", "n-bo"), found.tracks.map { it.track.id })
        assertEquals(1, found.missing)
        // The popover's header counts what goes in, not what the picture had; with nothing left out, as it was.
        val saved = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.ENGLISH)
        try {
            assertEquals("2 songs to add", addAllHeader(found, "3 songs found"))
            assertEquals("3 songs found", addAllHeader(found.copy(missing = 0), "3 songs found"))
        } finally {
            java.util.Locale.setDefault(saved)
        }
        // The song already in this account isn't searched for again.
        assertEquals(listOf("Bohemian Rhapsody Queen", "Lemon 米津玄師"), lib.asked)
    }
}
