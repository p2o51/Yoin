package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Rediscover's picks (回响's fallback row on an empty day) as Android chooses them (RediscoverSelection's rules) from the
 * Mac's notes, scores and plays, and the words on their tiles.
 */
class RediscoverTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000L * day
    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome", "http://nd", "demo")

    private fun snap(id: String, album: String?) = TrackSnapshot(id, DesktopSource.SUBSONIC, "Song $id", "Artist", album?.let { "Album $it" }, album, null, album)

    private fun candidate(id: String, last: Long?, notes: Int = 0, rated: Int = 0, avg: Float? = null, total: Int = 10, written: Long? = null) =
        RediscoverCandidate(
            "nav", DesktopSource.SUBSONIC, id, "Album $id", "Artist", null, total, rated,
            if (total > 0) rated.toFloat() / total else 0f, avg, noteCount = notes, lastWrittenAt = written, lastPlayedFromHistoryAt = last,
        )

    @Test
    fun should_bringBackAlbumsWithAMemoryUnplayedFor90Days_scoredFirst() {
        val picks = selectRediscover(
            listOf(
                candidate("recent", now - 10 * day, notes = 1),
                candidate("plain", now - 200 * day),
                candidate("noted", now - 300 * day, notes = 2),
                candidate("scored", now - 100 * day, rated = 7, avg = 8.2f),
                candidate("thin", now - 100 * day, rated = 2, avg = 9.5f),
                candidate("single", now - 400 * day, notes = 1, total = 2),
            ),
            now, excludeAlbumIds = emptySet(),
        )
        // Scored first, then the longest away first.
        assertEquals(listOf("scored", "noted", "thin"), picks.map { it.candidate.albumId })
        assertEquals(8.2f, picks[0].score)
        assertNull(picks[2].score, "under the 60 % coverage gate: no score")
    }

    @Test
    fun should_mixNoteCardsEveryThirdPlace() {
        val listening = (1..6).map { RediscoverPick(candidate("l$it", now - 100 * day, notes = 1), null, now - 100 * day) }
        val notes = (1..3).map { RediscoverPick(candidate("n$it", null, notes = 1, written = 0L), null, 0L, fromNotes = true) }
        val shelf = mixRediscoverShelf(listening, notes)
        assertEquals(listOf("l1", "l2", "n1", "l3", "l4", "n2"), shelf.map { (it as RediscoverPick).candidate.albumId })
    }

    @Test
    fun should_pickFromTheMacsRows_andWordTheTilesAsAndroid() = runBlocking {
        val d = StoreData(
            accounts = listOf(nav), activeAccountId = "nav",
            plays = listOf(
                PlayRecord(snap("s1", "al-1"), "nav", now - 120 * day),
                PlayRecord(snap("s2", "al-1"), "nav", now - 130 * day),
                PlayRecord(snap("s3", "al-2"), "nav", now - 5 * day),
                PlayRecord(snap("s4", null), "nav", now - 400 * day),
            ),
            notes = mapOf("subsonic:s1" to listOf(Note(id = "a", text = "kept", createdAt = now - 120 * day, accountId = "nav"))),
            localRatings = listOf(LocalRating("nav", "subsonic", "s4", 7.5f, 4, needsSync = false, updatedAt = now - 400 * day)),
            // A note from the phone on an album this Mac never played: a note card.
            albumNotes = mapOf("subsonic:album:al-9" to listOf(Note(id = "p", text = "from the phone", createdAt = now - 200 * day, accountId = "nav", title = "Phone Album", artist = "Band"))),
        )
        val shelf = MacRediscover.shelf(d, nav, DesktopSource.SUBSONIC, emptyList(), now)
        assertEquals(setOf("album:al-1", "song:s4", "album:al-9"), shelf.map { it.key }.toSet())
        val al1 = shelf.first { it.key == "album:al-1" }
        assertEquals(1, al1.noteCount)
        assertEquals("4 months away", rediscoverBand(al1, now, RediscoverWords.English))
        val song = shelf.first { it.key == "song:s4" }
        assertEquals(7.5f, song.score)
        assertEquals("1 year away", rediscoverBand(song, now, RediscoverWords.English))
        val phone = shelf.first { it.key == "album:al-9" }
        assertTrue(phone.fromNotes)
        assertEquals("Phone Album", phone.title)
        assertEquals("1 note", rediscoverBand(phone, now, RediscoverWords.English), "a note card says what was kept")
        // Albums Recently Added shows stay off the shelf.
        assertTrue(MacRediscover.shelf(d, nav, DesktopSource.SUBSONIC, emptyList(), now, excludeAlbumIds = setOf("al-1")).none { it.key == "album:al-1" })
    }
}
