package com.gpo.yoin.shared.tidecode

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a tide code's 40 bits say (YOI-246): five bits for the kind, 35 for the number in Apple Music's catalogue. */
class TideCodeContentTest {

    @Test
    fun should_printTheSameId_forever() {
        // Golden: cards already shared carry these. shared/src/commonTest/resources/golden/tide-code-content.json has more.
        assertEquals(35_800_055_139L, TideCodeContent.of(TideCodeKind.Song, "1440316771")?.id)
        assertEquals(41_177_054_639L, TideCodeContent.of(TideCodeKind.Song, "6817316271")?.id)
        assertEquals(70_159_792_535L, TideCodeContent.of(TideCodeKind.Album, "1440315799")?.id)
    }

    @Test
    fun should_readBackWhatWasPrinted_forNumbersOf33BitsAndMore() {
        val rnd = Random(246)
        val numbers = listOf(1L, 1_440_316_771L, 6_817_316_271L, (1L shl 33) + 7, TideCodeContent.MAX_NUMBER) +
            List(500) { rnd.nextLong(1, TideCodeContent.MAX_NUMBER + 1) }
        for (kind in TideCodeKind.entries) {
            for (number in numbers) {
                val printed = TideCodeContent.of(kind, number.toString())!!
                assertTrue(printed.id in 0..TideCode.MAX_ID)
                assertEquals(TideCodeContent(kind, number), TideCodeContent.read(printed.id))
            }
        }
        assertNotEquals(TideCodeContent.of(TideCodeKind.Song, "5")!!.id, TideCodeContent.of(TideCodeKind.Album, "5")!!.id)
    }

    @Test
    fun should_beNoCode_forEveryReservedKind_andForNoNumber() {
        for (tag in (0L..31L) - setOf(1L, 2L)) {
            assertNull(TideCodeContent.read((tag shl 35) or 1_440_316_771L), "kind $tag")
        }
        assertNull(TideCodeContent.read(1L shl 35), "a song without a number")
        assertNull(TideCodeContent.read(2L shl 35), "an album without a number")
        assertNull(TideCodeContent.read(0))
        assertNull(TideCodeContent.read(-1))
        assertNull(TideCodeContent.read(TideCode.MAX_ID + 1))
    }

    @Test
    fun should_printNothing_forWhatIsNoCatalogueNumber() {
        for (raw in listOf("", "0", "00", "-5", "+5", " 5", "i.abc123", "library:i.x", "pl.abc", "12a", "34359738368", "99999999999999999999")) {
            assertNull(TideCodeContent.of(TideCodeKind.Song, raw), "\"$raw\"")
        }
        assertEquals(TideCodeContent.MAX_NUMBER, TideCodeContent.of(TideCodeKind.Song, "34359738367")?.number)
    }
}
