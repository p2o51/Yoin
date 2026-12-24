package com.gpo.yoin.shared.library

import com.gpo.yoin.shared.tokens.YoinTokens
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The letter cover's letter and tone on every platform (this runs on Android's JVM, the desktop's and iOS). The same
 * names are asserted against each app's own call: Android NewNameCoverTest, iOS LetterCoverTests, desktop LetterCoverTest.
 */
class LetterCoverTest {
    private data class Case(val name: String, val letter: String, val tone: Int)

    private val cases = listOf(
        Case("late drives", "L", 1),
        Case("Mornings", "M", 2),
        Case("night", "N", 3),
        Case("陈的歌单", "陈", 1),
        Case("  「夜」", "夜", 1),
        Case("こもれび", "こ", 3),
        Case("노래", "노", 1),
        Case("#7 server", "7", 2),
        Case("...And Justice", "A", 2),
        Case("élodie", "É", 3),
        // A decomposed é: the letter alone, as a code point is read, not a grapheme.
        Case("e\u0301lodie", "E", 3),
        // One code point to one: never "SS", and a digraph's own title case.
        Case("ßeta", "ß", 2),
        Case("\u01C6ungla", "\u01C5", 2),
        Case("ი", "ი", 2),
        Case("🎧 Chen", "C", 1),
        Case("👨‍👩‍👧 3am", "3", 1),
        // Number forms that are not decimal digits are passed over.
        Case("½ price", "P", 2),
        Case("② two", "T", 3),
        Case("٣ nights", "٣", 1),
        // Past the BMP: a rare Han character, styled letters, a script with cases.
        Case("𠮷野家", "𠮷", 1),
        Case("𝓁𝑜𝓋𝑒", "𝓁", 3),
        Case("𐐨x", "𐐀", 2),
        Case("", "", 0),
        Case("  ", "", 0),
        Case("🎧🎶", "", 0),
        Case("❤️", "", 0),
        Case(" · ", "", 0),
    )

    @Test
    fun should_readTheSameLetterAndTone_when_anyPlatformNamesACover() {
        cases.forEach { case ->
            val letter = YoinMonogram.of(case.name)
            assertEquals(case.letter, letter, "letter of \"${case.name}\"")
            assertEquals(case.tone, YoinTokens.LetterCover.tone(letter), "tone of \"${case.name}\"")
        }
    }

    @Test
    fun should_skipTheServiceName_when_titleStartsWithIt() {
        assertEquals("3", YoinMonogram.of("Spotify · 31xyz", "Spotify"))
        assertEquals("A", YoinMonogram.of("Apple Music", "Apple Music"))
        assertEquals("C", YoinMonogram.of("Chen", "Spotify"))
    }

    @Test
    fun should_passOverALoneSurrogate() {
        assertEquals("A", YoinMonogram.of("\uD83Ca"))
        assertEquals("", YoinMonogram.of("\uD83C"))
    }
}
