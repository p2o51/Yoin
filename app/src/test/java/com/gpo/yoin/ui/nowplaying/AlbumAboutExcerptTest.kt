package com.gpo.yoin.ui.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The album About image's paragraph cut (YOI-94 prototype, [albumAboutExcerpt]). */
class AlbumAboutExcerptTest {

    @Test
    fun keepsAShortParagraphWhole() {
        val text = "Frank Ocean 的第二张录音室专辑。" // i18n-allow: test data
        assertEquals(text, albumAboutExcerpt(text))
    }

    @Test
    fun endsALongChineseParagraphAtItsLastSentenceInsideTheBudget() {
        val sentence = "这是一句十来个字的介绍。" // i18n-allow: test data
        val text = sentence.repeat(30)
        val cut = albumAboutExcerpt(text, budget = 100)
        assertTrue(cut.endsWith("。"))
        assertTrue(cut.length <= 50)
        assertTrue(cut.length >= 40)
    }

    @Test
    fun endsALongEnglishParagraphAtASentenceAndNotInsideAnAbbreviation() {
        val text = "It was made in 2016. It strips R&B down to guitar and voice. " + "More words follow here. ".repeat(20)
        val cut = albumAboutExcerpt(text, budget = 90)
        assertEquals("It was made in 2016. It strips R&B down to guitar and voice. More words follow here.", cut)
    }

    @Test
    fun cutsAtAWordWithAnEllipsisWhenNoSentenceEndsEarlyEnough() {
        val text = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen"
        val cut = albumAboutExcerpt(text, budget = 40)
        assertEquals("one two three four five six seven eight…", cut)
    }

    @Test
    fun keepsWholeParagraphsWhileTheyFitAndDropsTheRest() {
        val text = "First paragraph.\n\nSecond one.\n\n" + "Third, far too long. ".repeat(30)
        assertEquals("First paragraph.\n\nSecond one.", albumAboutExcerpt(text, budget = 80))
    }

    @Test
    fun countsChineseCharactersDouble() {
        val text = "一二三四五六七八九十。" + "一二三四五六七八九十。" // i18n-allow: test data
        assertEquals("一二三四五六七八九十。", albumAboutExcerpt(text, budget = 30))
    }
}
