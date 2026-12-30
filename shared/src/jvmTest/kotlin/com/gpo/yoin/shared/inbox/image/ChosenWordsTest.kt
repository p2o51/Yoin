package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** The words a listener picks on a picture for one song ([ImageSongJudge.judgeWords]). */
class ChosenWordsTest {

    private data class Hit(val title: String, val artist: String)

    private val judge = ImageSongJudge()
    private val asked = mutableListOf<String>()

    private suspend fun look(words: String, perLine: List<Int> = emptyList(), read: String = "", library: (String) -> List<Hit>) = judge.judgeWords(
        words = words,
        lineBreaks = perLine,
        readText = read,
        search = { query ->
            asked += query
            library(query)
        },
        titleOf = Hit::title,
        artistOf = Hit::artist,
    )

    @Test
    fun findsTheSongWhicheverWayRoundTheWordsStand() = runTest {
        val ferry = Hit("Night Ferry", "Kiri Ono")
        assertEquals(ImageVerdict.Found, look("Night Ferry Kiri Ono") { listOf(ferry) }.verdict)
        assertEquals(ImageVerdict.Found, look("Kiri Ono Night Ferry") { listOf(ferry) }.verdict)
        assertEquals(listOf("Night Ferry Kiri Ono", "Kiri Ono Night Ferry"), asked)
    }

    @Test
    fun takesTheArtistFromThePicture_whenOnlyATitleIsPicked() = runTest {
        val hits = listOf(Hit("Night Ferry", "Someone Else"), Hit("Night Ferry", "Kiri Ono"))
        val found = look("Night Ferry", read = "Kiri Ono\nNight Ferry") { hits }
        assertEquals(ImageVerdict.Found to hits[1], found.verdict to found.hit)
        assertEquals(ImageVerdict.Review, look("Night Ferry") { hits }.verdict)
    }

    @Test
    fun looksForTheTitleAlone_whenAServiceMatchesEveryWord() = runTest {
        val hit = Hit("微光", "周杰伦")
        val found = look("微光 周杰伦", perLine = listOf(1, 1)) { query -> if (query == "微光") listOf(hit) else emptyList() }
        assertEquals(ImageVerdict.Found, found.verdict)
        assertEquals("微光" to "周杰伦", found.title to found.artist)
    }

    @Test
    fun partsTheWordsWhereTheirLineEnds() = runTest {
        val hit = Hit("Rolling Slow", "The Lamps of May")
        val found = look("Rolling Slow The Lamps of May", perLine = listOf(2, 4)) { query -> if (query == "Rolling Slow") listOf(hit) else emptyList() }
        assertEquals("Rolling Slow" to "The Lamps of May", found.title to found.artist)
    }

    @Test
    fun saysNothingWasFound_whenNothingIsNear() = runTest {
        val none = look("tonight again") { listOf(Hit("Something", "Else")) }
        assertEquals(ImageVerdict.NotFound, none.verdict)
        assertEquals(null, none.hit)
    }
}
