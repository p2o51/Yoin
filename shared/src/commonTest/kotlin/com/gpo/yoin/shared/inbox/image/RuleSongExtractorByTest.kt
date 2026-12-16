package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "“title” by artist." in a sentence (YOI-97): the title from inside the quotes, the artist without the full stop. */
class RuleSongExtractorByTest {

    private fun lines(vararg text: String) = OcrText(text.mapIndexed { i, t -> OcrLine(t, 40, 100 + i * 60, 1000, 140 + i * 60) })

    private fun read(vararg text: String) = RuleSongExtractor.extract(lines(*text)).map { it.title to it.artist }

    @Test
    fun should_takeTheTitleFromInsideTheQuotes_when_theyAreInTheMiddleOfALine() {
        val found = read("Also try “Winter” by Iris Kade.")
        assertEquals("Winter" to "Iris Kade", found.first(), found.toString())
        assertTrue(found.none { it.first.contains("Also") || it.second == "try" }, found.toString())
    }

    @Test
    fun should_dropTheSentencesLastMark_when_theArtistEndsALine() {
        val found = read(
            "mika: On repeat all week:",
            "“Distant Echo” by Brightwater Collective.",
            "Also try \"Winter\" by Iris Kade!",
            "and 《晴天》 by 周杰伦。",
            "or 「アイドル」 by YOASOBI,",
        )
        assertTrue("Distant Echo" to "Brightwater Collective" in found, found.toString())
        assertTrue("Winter" to "Iris Kade" in found, found.toString())
        assertTrue("晴天" to "周杰伦" in found, found.toString())
        assertTrue("アイドル" to "YOASOBI" in found, found.toString())
    }

    @Test
    fun should_keepInitials_and_plainByLines() {
        assertEquals("Paper Planes" to "M.I.A.", read("“Paper Planes” by M.I.A.").first())
        assertEquals("Paper Planes" to "M.I.A", read("Paper Planes by M.I.A").first())
        assertEquals("Night Ferry" to "Kiri Ono", read("Night Ferry by Kiri Ono.").first())
    }
}
