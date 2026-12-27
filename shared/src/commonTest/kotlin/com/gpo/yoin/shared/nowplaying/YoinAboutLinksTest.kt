package com.gpo.yoin.shared.nowplaying

import kotlin.test.Test
import kotlin.test.assertEquals

/** The same cases as HarmonyOS's genius_link_test.dart. */
class YoinAboutLinksTest {
    private fun urls(title: String, artist: String?, language: String = "en") =
        YoinAboutLinks.forSong(title, artist, language).associate { it.id to it.url }

    private val sunny = "%E6%99%B4%E5%A4%A9"
    private val jay = "%E5%91%A8%E6%9D%B0%E4%BC%A6"

    @Test
    fun should_showThreeSitesInOrder_when_aSongHasATitle() {
        assertEquals(listOf("Genius", "Wikipedia", "WhoSampled"), YoinAboutLinks.forSong("Karma Police", "Radiohead", "en").map { it.name })
        assertEquals(listOf("Genius", "维基百科", "WhoSampled"), YoinAboutLinks.forSong("Karma Police", "Radiohead", "zh-CN").map { it.name })
    }

    @Test
    fun should_searchTitleAndFirstArtist_when_theSongIsWestern() {
        val en = urls("Karma Police (Remastered)", "Radiohead feat. Someone")
        assertEquals("https://genius.com/search?q=Karma%20Police%20Radiohead", en["genius"])
        assertEquals("https://en.wikipedia.org/w/index.php?search=Karma%20Police%20Radiohead", en["wikipedia"])
        assertEquals("https://www.whosampled.com/search/?q=Karma%20Police%20Radiohead", en["whosampled"])
        assertEquals("https://zh.wikipedia.org/w/index.php?search=Karma%20Police%20Radiohead", urls("Karma Police", "Radiohead", "zh")["wikipedia"])
    }

    @Test
    fun should_useTheChineseWikipediaAndTheTitleAlone_when_theSongIsChinese() {
        val links = urls("晴天", "周杰伦")
        assertEquals("https://zh.wikipedia.org/w/index.php?search=$sunny%20$jay", links["wikipedia"])
        assertEquals("https://www.whosampled.com/search/?q=$sunny", links["whosampled"])
        assertEquals("https://www.whosampled.com/search/?q=$sunny%20Jay%20Chou", urls("晴天", "Jay Chou")["whosampled"])
    }

    @Test
    fun should_keepTheAppsWikipedia_when_theSongIsJapaneseOrKorean() {
        for ((title, artist) in listOf("夜に駆ける" to "YOASOBI", "感電" to "ヨルシカ", "봄날" to "BTS")) {
            assertEquals("https://en.wikipedia.org", urls(title, artist)["wikipedia"]?.substringBefore("/w/"), title)
        }
    }

    @Test
    fun should_haveNoLinks_when_thereIsNoTitle() {
        assertEquals(emptyList(), YoinAboutLinks.forSong("  ", "Radiohead", "en"))
    }
}
