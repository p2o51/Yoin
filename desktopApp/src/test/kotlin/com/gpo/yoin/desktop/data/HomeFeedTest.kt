package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeFeedTest {
    private fun play(id: String, album: String, at: Long) =
        PlayRecord(TrackSnapshot(id, DesktopSource.SUBSONIC, "T$id", "A", "Album $album", album, null, album), null, at)

    private fun album(id: String, played: String? = null, plays: Int? = null) = LibraryItem(
        id = id, kind = ItemKind.ALBUM, source = DesktopSource.SUBSONIC, title = id, playedAt = played, playCount = plays,
    )

    @Test
    fun memoriesPutMarkedSongsFirstOneCardPerSong() {
        val plays = listOf(play("1", "a", 50), play("2", "a", 40), play("1", "a", 30), play("3", "b", 20))
        val cards = HomeFeed.memories(plays, ratings = mapOf("subsonic:3" to 8.4f), notes = mapOf("subsonic:2" to listOf(Note(text = "n"))))
        assertEquals(listOf("subsonic:2", "subsonic:3", "subsonic:1"), cards.map { it.key })
        assertEquals(8.4f, cards[1].score)
        assertEquals("n", cards[0].note)
    }

    @Test
    fun memoriesAreCapped() {
        val plays = (1..20).map { play("$it", "a", 100L - it) }
        assertEquals(8, HomeFeed.memories(plays, emptyMap(), emptyMap()).size)
    }

    @Test
    fun activitiesGroupLocalPlaysByAlbumThenAddTheServersAndAPlaylist() {
        val t0 = HomeFeed.parseIso("2026-12-03T12:00:00Z")!!
        val plays = listOf(play("1", "a", t0), play("2", "a", t0 - 100), play("3", "b", t0 - 200))
        val pl = LibraryItem("p", ItemKind.PLAYLIST, DesktopSource.SUBSONIC, "P")
        val acts = HomeFeed.activities(plays, listOf(album("c", "2026-12-01T00:00:00Z"), album("a")), listOf(pl), { it })
        assertEquals(listOf("a", "b", "c", "p"), acts.map { it.item.id })
        assertEquals(t0, acts[0].atMs)
    }

    @Test
    fun jumpBackInGivesMarkedAlbumsTheWideCard() {
        val cells = HomeFeed.jumpBackIn(
            frequent = listOf(album("x"), album("y")), recent = listOf(album("y")),
            albumScores = mapOf("subsonic:album:x" to 8f), albumNotes = emptyMap(),
        )
        assertEquals(listOf("y", "x"), cells.map { it.item.id })
        assertTrue(cells.first { it.item.id == "x" }.wide)
    }

    @Test
    fun rediscoverKeepsAlbumsAwayForMonthsLongestFirstAndOnce() {
        val now = HomeFeed.parseIso("2026-12-04T00:00:00Z")!!
        val r = HomeFeed.rediscover(
            listOf(album("old", "2026-01-01T00:00:00Z"), album("new", "2026-11-30T00:00:00Z"), album("mid", "2026-08-01T00:00:00Z"), album("old", "2026-01-01T00:00:00Z")),
            now,
        )
        assertEquals(listOf("old", "mid"), r.map { it.item.id })
        assertEquals(11, r[0].monthsAway)
    }
}
