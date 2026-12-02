package com.gpo.yoin.data.lyrics

import com.gpo.yoin.data.model.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Every lyric here is made up; the mask shapes are the ones NetEase uses.
class LyricMasksTest {

    @Test
    fun should_findWholeAndPartialMasks_when_lineIsMasked() {
        val line = "you **** b***h, it's ****ing late"
        val masks = LyricMasks.find(line)
        assertEquals(listOf(4, 3, 4), masks.map { it.length })
        assertEquals("b***h", line.substring(masks[1].wordStart, masks[1].wordEnd))
        assertEquals("****ing", line.substring(masks[2].wordStart, masks[2].wordEnd))
    }

    @Test
    fun should_findFullWidthMask_when_chineseLineIsMasked() {
        val masks = LyricMasks.find("我们走在＊＊路上")
        assertEquals(1, masks.size)
        assertEquals(2, masks.single().length)
    }

    @Test
    fun should_findNothing_when_asterisksAreDecoration() {
        assertTrue(LyricMasks.find("***").isEmpty())
        assertTrue(LyricMasks.find("＊＊＊ ＊＊＊").isEmpty())
        assertTrue(LyricMasks.find("~ * ~").isEmpty())
        assertTrue(LyricMasks.find("rain ****************** falls").isEmpty())
        assertTrue(LyricMasks.find("a single * star").isEmpty())
        assertTrue(LyricMasks.find("plain words only").isEmpty())
    }

    @Test
    fun should_skipWord_when_titleIsStyledWithAsterisks() {
        val title = "F**kin' Perfect"
        assertTrue(LyricMasks.find("the f**kin' paint is dry", title).isEmpty())
        assertEquals(1, LyricMasks.find("the ******' paint is dry", title).size)
    }

    @Test
    fun should_acceptWholeWordOrHiddenPart_when_answerFitsMask() {
        val line = "that b***h left"
        val mask = LyricMasks.find(line).single()
        assertEquals("itc", LyricMasks.hiddenPart(line, mask, "bitch"))
        assertEquals("itc", LyricMasks.hiddenPart(line, mask, "itc"))
        assertNull(LyricMasks.hiddenPart(line, mask, "b-tch"))
        assertNull(LyricMasks.hiddenPart(line, mask, "bxxxxxxh"))
        assertNull(LyricMasks.hiddenPart(line, mask, "two words"))
    }

    @Test
    fun should_allowOneOffLength_when_wholeWordMasked() {
        val line = "****** better pay"
        val mask = LyricMasks.find(line).single()
        assertEquals("Bitch", LyricMasks.hiddenPart(line, mask, "Bitch"))
        assertNull(LyricMasks.hiddenPart(line, mask, "ok"))
    }

    @Test
    fun should_restoreEnglishLine_when_otherSourceHasTheWord() {
        val masked = listOf(LyricLine(10_000, "I don't give a **** about the rain"))
        val other = listOf(
            LyricLine(9_400, "Clouds are rolling in"),
            LyricLine(10_300, "I don't give a fuck about the rain"),
        )
        val repair = LyricMasks.repairFrom(masked, other).single()
        assertEquals("I don't give a fuck about the rain", repair.text)
        assertEquals("fuck", repair.fills.single().text)
    }

    @Test
    fun should_restoreFiveStarMaskAndPartialMask_when_lineSplitsDiffer() {
        val masked = listOf(LyricLine(20_000, "slow down, little *****"), LyricLine(30_000, "call that b***h back"))
        val other = listOf(
            LyricLine(19_500, "Wait (hold on), slow down, little bitch, slow down"),
            LyricLine(29_000, "I said call that bitch back tonight"),
        )
        val repairs = LyricMasks.repairFrom(masked, other)
        assertEquals(listOf("slow down, little bitch", "call that bitch back"), repairs.map { it.text })
    }

    @Test
    fun should_restoreChineseLine_when_maskIsFullWidth() {
        val masked = listOf(LyricLine(5_000, "今晚我们走在＊＊的路上"))
        val other = listOf(LyricLine(5_200, "今晚我们走在漆黑的路上"))
        assertEquals("今晚我们走在漆黑的路上", LyricMasks.repairFrom(masked, other).single().text)
    }

    @Test
    fun should_restoreChineseLine_when_twoStarsPerCharacter() {
        val masked = listOf(LyricLine(5_000, "今晚我们走在****的路上"))
        val other = listOf(LyricLine(5_200, "今晚我们走在漆黑的路上"))
        assertEquals("今晚我们走在漆黑的路上", LyricMasks.repairFrom(masked, other).single().text)
    }

    @Test
    fun should_notRestore_when_otherSourceBleepsToo() {
        val masked = listOf(LyricLine(1_000, "slow down, little *****, slow down"))
        assertTrue(LyricMasks.repairFrom(masked, listOf(LyricLine(1_000, "slow down, little -, slow down"))).isEmpty())
        assertTrue(LyricMasks.repairFrom(masked, listOf(LyricLine(1_000, "slow down, little b**ch, slow down"))).isEmpty())
        assertTrue(LyricMasks.repairFrom(masked, listOf(LyricLine(1_000, "slow down, little -, hold on"))).isEmpty())
    }

    @Test
    fun should_notRestore_when_contextIsTooShortOrAnswersDisagree() {
        val short = listOf(LyricLine(1_000, "**** you"))
        assertTrue(LyricMasks.repairFrom(short, listOf(LyricLine(1_000, "fuck you"))).isEmpty())

        val masked = listOf(LyricLine(1_000, "what the **** is going on"))
        val other = listOf(
            LyricLine(1_000, "what the hell is going on"),
            LyricLine(60_000, "what the fuck is going on"),
        )
        // Near-in-time line wins when it alone matches...
        assertEquals("hell", LyricMasks.repairFrom(masked, other).single().fills.single().text)
        // ...but two different answers from the whole song are no answer.
        val far = listOf(LyricLine(50_000, "what the hell is going on"), LyricLine(60_000, "what the fuck is going on"))
        assertTrue(LyricMasks.repairFrom(masked, far).isEmpty())
    }

    @Test
    fun should_notRestore_when_lengthDoesNotFit() {
        val masked = listOf(LyricLine(1_000, "what the **** is going on"))
        val other = listOf(LyricLine(1_000, "what the motherfreaking is going on"))
        assertTrue(LyricMasks.repairFrom(masked, other).isEmpty())
    }

    @Test
    fun should_doNothing_when_nothingIsMasked() {
        val lines = listOf(LyricLine(1_000, "clean line"), LyricLine(2_000, "another one"))
        assertTrue(LyricMasks.repairFrom(lines, listOf(LyricLine(1_000, "clean line"))).isEmpty())
        assertTrue(LyricMasks.repairFrom(listOf(LyricLine(1_000, "a **** line here")), emptyList()).isEmpty())
    }

    @Test
    fun should_keepOtherSourcesCase_when_applyingFills() {
        val line = "****, that's the plan for today"
        val repair = LyricMasks.repairFrom(
            listOf(LyricLine(0, line)),
            listOf(LyricLine(0, "Damn, that's the plan for today")),
        ).single()
        assertEquals("Damn, that's the plan for today", repair.text)
    }
}
