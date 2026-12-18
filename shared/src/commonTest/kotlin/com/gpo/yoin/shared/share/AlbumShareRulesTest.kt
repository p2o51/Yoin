package com.gpo.yoin.shared.share

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The album share sheet's rules (YOI-94): its tabs, the tab it opens on, the tones and the About paragraph's cut. */
class AlbumShareRulesTest {

    @Test
    fun should_offerOnlyTheTabsTheAlbumHas() {
        assertEquals(listOf(AlbumShareTab.About, AlbumShareTab.Review), YoinShareCards.albumTabs("About.", "Good.", false))
        assertEquals(listOf(AlbumShareTab.Review), YoinShareCards.albumTabs(" ", null, true))
        assertEquals(listOf(AlbumShareTab.About), YoinShareCards.albumTabs("About.", "  ", false))
        assertEquals(emptyList(), YoinShareCards.albumTabs(null, null, false))
    }

    @Test
    fun should_openOnTheAskedTab_when_theAlbumHasIt() {
        val both = listOf(AlbumShareTab.About, AlbumShareTab.Review)
        assertEquals(AlbumShareTab.Review, YoinShareCards.albumOpenTab(both, AlbumShareTab.Review))
        assertEquals(AlbumShareTab.Review, YoinShareCards.albumOpenTab(listOf(AlbumShareTab.Review), AlbumShareTab.About))
        assertNull(YoinShareCards.albumOpenTab(emptyList(), AlbumShareTab.About))
    }

    @Test
    fun should_openAboutOnMistAndTheReviewOnSoft_andKeepAPickBothOffer() {
        assertEquals(ShareTone.Mist, YoinShareCards.albumTone(AlbumShareTab.About, null))
        assertEquals(ShareTone.Soft, YoinShareCards.albumTone(AlbumShareTab.Review, null))
        assertEquals(ShareTone.Paper, YoinShareCards.albumTone(AlbumShareTab.Review, ShareTone.Paper))
    }

    @Test
    fun should_keepAShortParagraphWhole() {
        val text = "Frank Ocean 的第二张录音室专辑。"
        assertEquals(text, YoinShareCards.albumAboutExcerpt(text, 400))
    }

    @Test
    fun should_endALongChineseParagraphAtItsLastSentenceInsideTheBudget() {
        val cut = YoinShareCards.albumAboutExcerpt("这是一句十来个字的介绍。".repeat(30), 100)
        assertTrue(cut.endsWith("。"))
        assertEquals(48, cut.length)
    }

    @Test
    fun should_endEnglishAtASentence_notInsideANumber() {
        val text = "It was made in 2016. It strips R&B down to guitar and voice. " + "More words follow here. ".repeat(20)
        assertEquals(
            "It was made in 2016. It strips R&B down to guitar and voice. More words follow here.",
            YoinShareCards.albumAboutExcerpt(text, 90),
        )
    }

    @Test
    fun should_cutAtAWordWithAnEllipsis_when_noSentenceEndsEarlyEnough() {
        val text = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen"
        assertEquals("one two three four five six seven eight…", YoinShareCards.albumAboutExcerpt(text, 40))
    }

    @Test
    fun should_keepWholeParagraphsWhileTheyFit() {
        val text = "First paragraph.\n\nSecond one.\n\n" + "Third, far too long. ".repeat(30)
        assertEquals("First paragraph.\n\nSecond one.", YoinShareCards.albumAboutExcerpt(text, 80))
    }

    @Test
    fun should_countChineseDouble() {
        assertEquals("一二三四五六七八九十。", YoinShareCards.albumAboutExcerpt("一二三四五六七八九十。一二三四五六七八九十。", 30))
    }
}
