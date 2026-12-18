package com.gpo.yoin.ui.memories.decks

import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-96: what becomes a card and what it shows (score, title, quote). */
class MemoryCardsTest {

    private fun album(id: String, name: String = "Album $id") = MemoryLedgerAlbum("p1", "spotify", id, name, "Artist", null)

    private var n = 0

    private fun entry(
        kind: MemoryLedgerKind,
        album: MemoryLedgerAlbum?,
        at: Long,
        text: String? = null,
        track: String? = null,
        songId: String? = null,
        score: Float? = null,
    ) = MemoryLedgerEntry(
        id = "${kind.name}:${n++}",
        kind = kind,
        at = at,
        profileId = "p1",
        album = album,
        text = text,
        trackTitle = track,
        songId = songId,
        score = score,
    )

    private fun tracks(count: Int) = List(count) { "s${it + 1}" }

    private fun score(album: MemoryLedgerAlbum, song: Int, value: Float, at: Long = 10L) =
        entry(MemoryLedgerKind.TrackRating, album, at, track = "Song $song", songId = "s$song", score = value)

    @Test fun theListenersAlbumScoreWinsOverAnyAverage() {
        assertEquals(8.4f to GrooveKind.Album, cardScore(8.4f, listOf(9f, 9f, 9f), 3))
    }

    @Test fun sixtyPercentOfTheSongsScoredShowsTheirAverage() {
        val (value, kind) = cardScore(null, listOf(8.6f, 8.9f, 8.2f, 7.4f), 6)
        assertEquals(GrooveKind.Average, kind)
        assertEquals(8.275f, value!!, 0.001f)
    }

    @Test fun underSixtyPercentOrUnknownTracksShowsNoScore() {
        assertEquals(null to GrooveKind.Unrated, cardScore(null, listOf(8f, 8f), 6))
        assertEquals(null to GrooveKind.Unrated, cardScore(null, listOf(8f), 0))
        assertEquals(null to GrooveKind.Unrated, cardScore(null, emptyList(), 10))
    }

    @Test fun anAlbumWithOnlyAFewSongScoresIsASingleForEach() {
        val a = album("a")
        val cards = buildMemoryCards(listOf(score(a, 1, 8f, at = 1), score(a, 2, 7f, at = 2)), tracksOf = { tracks(10) })
        assertEquals(listOf("Song 2", "Song 1"), cards.map { it.headline })
        assertTrue(cards.all { it.isSingle && it.scoreKind == GrooveKind.Album })
    }

    @Test fun songScoresPastTheGateMakeOneAlbumCardWithTheirAverage() {
        val a = album("a")
        val entries = (1..4).map { score(a, it, 8f) }
        val card = buildMemoryCards(entries, tracksOf = { tracks(6) }).single()
        assertFalse(card.isSingle)
        assertEquals(GrooveKind.Average, card.scoreKind)
        assertEquals(listOf(true, true, true, true, false, false), card.trackRated)
    }

    @Test fun anythingWrittenMakesItAMemoryEvenUnderTheGate() {
        val a = album("a")
        val entries = listOf(
            score(a, 1, 8f),
            entry(MemoryLedgerKind.SongNote, a, 20, text = "the bridge", track = "Song 1", songId = "s1"),
        )
        val card = buildMemoryCards(entries, tracksOf = { tracks(10) }).single()
        assertEquals(GrooveKind.Unrated, card.scoreKind)
        assertEquals("the bridge", card.excerpt!!.text)
        assertFalse(card.excerpt!!.review)
        assertEquals(listOf(CardSong("Song 1", 8f)), card.songs)
    }

    @Test fun theReviewIsQuotedBeforeASongNote() {
        val a = album("a")
        val entries = listOf(
            entry(MemoryLedgerKind.SongNote, a, 30, text = "a note", track = "Song 1"),
            entry(MemoryLedgerKind.Review, a, 20, text = "a review"),
            entry(MemoryLedgerKind.AlbumRating, a, 10, score = 9f),
        )
        val card = buildMemoryCards(entries).single()
        assertEquals("a review", card.excerpt!!.text)
        assertTrue(card.excerpt!!.review)
        assertEquals(9f to GrooveKind.Album, card.score to card.scoreKind)
        assertEquals(30L, card.at)
    }

    @Test fun theTitleIsTheListenersThenYoinsThenTheAlbumName() {
        val a = album("a", "Blue")
        val b = album("b", "Green")
        val c = album("c", "Red")
        val entries = listOf(
            entry(MemoryLedgerKind.Title, a, 3, text = "Mine"),
            entry(MemoryLedgerKind.AlbumRating, a, 3, score = 8f),
            entry(MemoryLedgerKind.AlbumRating, b, 2, score = 8f),
            entry(MemoryLedgerKind.AlbumRating, c, 1, score = 8f),
        )
        val yoin = mapOf(a.key to "Yoin A", b.key to "Yoin B")
        val cards = buildMemoryCards(entries, yoinTitleOf = { yoin[it.key] })
        assertEquals(listOf("Mine", "Yoin B", "Red"), cards.map { it.headline })
        assertEquals(
            listOf(CardTitleSource.Listener, CardTitleSource.Yoin, CardTitleSource.None),
            cards.map { it.titleSource },
        )
    }

    @Test fun aTitleOfOnlyDashesFallsBackToTheAlbumName() {
        val a = album("a", "残月")
        val entries = listOf(
            entry(MemoryLedgerKind.Title, a, 3, text = "——"),
            entry(MemoryLedgerKind.AlbumRating, a, 3, score = 8f),
        )
        val card = buildMemoryCards(entries, yoinTitleOf = { "  " }).single()
        assertNull(card.title)
        assertEquals("残月", card.headline)
        assertFalse(isRealTitle("— · —"))
    }

    @Test fun anEntryWhoseAlbumIsUnknownMakesNoCard() {
        val entries = listOf(entry(MemoryLedgerKind.SongNote, null, 5, text = "lost", track = "Somewhere"))
        assertTrue(buildMemoryCards(entries).isEmpty())
    }

    @Test fun aDeckNameWrapsOnlyAfterItsDash() {
        val label = breakAtDashOnly("2024 年 7 月–2025 年 12 月")
        assertEquals(1, label.count { it == '​' })
        assertTrue(label.substringBefore('​').endsWith("–"))
        assertFalse(label.contains(' '))
    }
}
