package com.gpo.yoin.ui.newname

import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.settings.monogramOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-146: the letter cover a name makes (the 新建 sheet's, and every playlist's without artwork). */
class NewNameCoverTest {

    @Test
    fun should_keepTheEmptyCover_when_thereIsNoLetter() {
        assertEquals(0, YoinTokens.LetterCover.tone(""))
        assertEquals(0, YoinTokens.LetterCover.tone(monogramOf("  ")))
        assertEquals(0, YoinTokens.LetterCover.tone(monogramOf("🎧🎧")))
    }

    @Test
    fun should_pickTheSameTone_when_onlyTheCaseOrTheRestOfTheNameDiffers() {
        val tone = YoinTokens.LetterCover.tone(monogramOf("late drives"))
        assertTrue(tone in 1..YoinTokens.LetterCover.TONES)
        assertEquals(tone, YoinTokens.LetterCover.tone(monogramOf("Lost")))
        assertEquals(tone, YoinTokens.LetterCover.tone("l"))
    }

    /** The names :shared's LetterCoverTest, iOS's and the desktop's LetterCover tests assert too. */
    @Test
    fun should_readTheSameLetterAndTone_asTheOtherPlatforms() {
        listOf(
            Triple("late drives", "L", 1),
            Triple("Mornings", "M", 2),
            Triple("night", "N", 3),
            Triple("陈的歌单", "陈", 1),
            Triple("  「夜」", "夜", 1),
            Triple("...And Justice", "A", 2),
            Triple("ßeta", "ß", 2),
            Triple("🎧 Chen", "C", 1),
            Triple("½ price", "P", 2),
            Triple("𠮷野家", "𠮷", 1),
            Triple("𝓁𝑜𝓋𝑒", "𝓁", 3),
            Triple("🎧🎶", "", 0),
            Triple("", "", 0),
        ).forEach { (name, letter, tone) ->
            assertEquals(name, letter, monogramOf(name))
            assertEquals(name, tone, YoinTokens.LetterCover.tone(letter))
        }
    }

    @Test
    fun should_giveNeighbouringLettersDifferentTones() {
        val a = YoinTokens.LetterCover.tone("A")
        val b = YoinTokens.LetterCover.tone("B")
        val c = YoinTokens.LetterCover.tone("C")
        assertNotEquals(a, b)
        assertNotEquals(b, c)
        assertNotEquals(a, c)
        assertTrue(YoinTokens.LetterCover.tone("玉") in 1..YoinTokens.LetterCover.TONES)
    }
}
