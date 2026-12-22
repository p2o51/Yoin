package com.gpo.yoin.shared.nowplaying

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The same cases as Android's AboutGeniusLinkTest, iOS's GeniusLinkTests and HarmonyOS's genius_link_test.dart. */
class YoinGeniusLinkTest {
    @Test
    fun should_searchTitleAndFirstArtist_when_buildingTheUrl() {
        assertEquals("https://genius.com/search?q=Harbour%20Lights%20Night%20QA%20Band", YoinGeniusLink.searchUrl("Harbour Lights", "Night QA Band"))
        assertEquals("https://genius.com/search?q=Karma%20Police%20Radiohead", YoinGeniusLink.searchUrl("Karma Police (Remastered)", "Radiohead feat. Someone"))
        assertEquals("https://genius.com/search?q=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6", YoinGeniusLink.searchUrl("晴天", "周杰伦"))
        assertEquals("https://genius.com/search?q=A%26B%2BC", YoinGeniusLink.searchUrl("A&B+C", null))
    }

    @Test
    fun should_keepATitleOfBracketsOnly_when_buildingTheUrl() {
        assertEquals("https://genius.com/search?q=%28Intro%29", YoinGeniusLink.searchUrl("(Intro)", " "))
    }

    @Test
    fun should_haveNoLink_when_thereIsNoTitle() {
        assertNull(YoinGeniusLink.searchUrl("  ", "Radiohead"))
        assertNull(YoinGeniusLink.searchUrl("", null))
    }

    @Test
    fun should_dropEveryTrailingBracket_when_aTitleHasSeveral() {
        assertEquals("OK Computer", YoinGeniusLink.withoutTrailingBrackets("OK Computer (Remastered) [Deluxe]"))
        assertEquals("醜奴兒", YoinGeniusLink.withoutTrailingBrackets("醜奴兒（全景声）"))
        assertEquals("(Sittin' On) the Dock", YoinGeniusLink.withoutTrailingBrackets("(Sittin' On) the Dock"))
    }

    @Test
    fun should_splitCreditedArtists_when_severalAreNamed() {
        assertEquals(listOf("A", "B", "C", "D"), YoinGeniusLink.artistNames("A, B & C feat. D"))
        assertEquals(listOf("Max"), YoinGeniusLink.artistNames("Max"))
        assertEquals(emptyList(), YoinGeniusLink.artistNames(null))
    }
}
