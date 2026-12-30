package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals

/** Two songs of one title on a picture are two songs. */
class SharedTitleTest {

    private fun row(text: String, at: Int) = OcrLine(text, 40, 100 + at * 80, 700, 140 + at * 80)

    @Test
    fun keepsBoth_whenTheirArtistsDiffer() {
        val names = RuleSongExtractor.extract(OcrText(listOf(row("花火 - aiko", 0), row("海辺 - みづき", 1), row("花火 - 三浦大知", 2))))
        assertEquals(listOf("aiko", "みづき", "三浦大知"), names.map { it.artist })
        assertEquals(3, names.map { it.key }.distinct().size)
        // As every name was kept until now.
        assertEquals("花火", names.first().key)
    }

    @Test
    fun keepsOne_whenItIsTheSameNameReadTwice() {
        val twice = listOf(
            SongCandidate("Lemon", "米津玄師", CandidateRule.Dash, listOf(0)),
            SongCandidate("lemon", "米津", CandidateRule.Possessive, listOf(3)),
            SongCandidate("Lemon", null, CandidateRule.Bracketed, listOf(5)),
            SongCandidate("Lemon", "Someone", CandidateRule.By, listOf(0)),
        )
        // Each place it is named at is one of its own.
        assertEquals(listOf(twice.first().copy(lines = listOf(0, 3, 5))), twice.distinctSongs())
    }
}
