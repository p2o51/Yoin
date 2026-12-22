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
