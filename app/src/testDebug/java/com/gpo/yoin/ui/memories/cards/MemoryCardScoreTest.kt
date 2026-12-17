package com.gpo.yoin.ui.memories.cards

import com.gpo.yoin.ui.memories.emblem.GrooveKind
import java.time.Instant
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an album card scores (YOI-96 round 4): its own score, else the songs' average past the 60 % gate. */
class MemoryCardScoreTest {

    @Test fun theListenersAlbumScoreWinsOverAnyAverage() {
        assertEquals(7.8f to GrooveKind.Album, cardScore(7.8f, listOf(9f, 9f, 9f, 9f, 9f, 9f), trackCount = 6))
    }

    @Test fun sixtyPercentOfTheSongsScoredShowsTheirAverage() {
        val (score, kind) = cardScore(null, listOf(8f, 9f, 7f, 8f, 8f, 8f), trackCount = 10)
        assertEquals(GrooveKind.Average, kind)
        assertEquals(8f, score!!, 0.0001f)
    }

    @Test fun underSixtyPercentShowsNoScore() {
        val (score, kind) = cardScore(null, listOf(8f, 9f, 7f, 8f, 8f), trackCount = 10)
        assertEquals(GrooveKind.Unrated, kind)
        assertNull(score)
    }

    @Test fun nothingScoredOrNoTrackCountIsNoScore() {
        assertEquals(null to GrooveKind.Unrated, cardScore(null, emptyList(), trackCount = 10))
        assertEquals(null to GrooveKind.Unrated, cardScore(null, listOf(8f), trackCount = 0))
    }

    @Test fun theSamplesHoldAllThreeStatesInDecember() {
        val december = CardsProtoSamples.memories().filter {
            YearMonth.from(Instant.ofEpochMilli(it.at).atZone(CardsProtoSamples.zone)) == YearMonth.of(2026, 12)
        }
        val kinds = december.filterNot(CardMemory::isSingle).map { it.album.albumId to it.scoreKind }.toMap()
        assertEquals(GrooveKind.Album, kinds["al-illit"])
        assertEquals(GrooveKind.Average, kinds["al-newjeans"])
        assertEquals(GrooveKind.Unrated, kinds["al-tuno"])
        // under the gate the card still has the song scored to list
        assertTrue(december.first { it.album.albumId == "al-tuno" }.songs.isNotEmpty())
        // a few songs scored and nothing else: singles, which keep their own song score
        assertTrue(december.any { it.isSingle && it.scoreKind == GrooveKind.Album && it.score == 8.2f })
    }

    @Test fun aTitleOfOnlyDashesFallsBackToTheAlbumName() {
        assertTrue(isRealTitle("一一"))
        assertTrue(!isRealTitle("——"))
        assertTrue(!isRealTitle(" - "))
        val memory = CardsProtoSamples.memories().first().copy(title = "——", titleSource = CardTitleSource.Listener)
        assertEquals(memory.album.name, memory.headline)
    }

    @Test fun aDeckNameWrapsOnlyAfterItsDash() {
        val label = breakAtDashOnly("2024 年 7 月–2025 年 12 月")
        // the only break opportunity is the zero-width space after the dash
        assertEquals(1, label.count { it == '\u200B' })
        assertEquals("2024 年 7 月–", label.substringBefore('\u200B').filterNot { it == '\u2060' }.replace('\u00A0', ' '))
        assertTrue(' ' !in label)
    }
}
