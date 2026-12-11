package com.gpo.yoin.shared.openin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YoinTextSongListParserTest {

    private fun pairs(text: String) = YoinTextSongListParser.parse(text).songs.map { it.title to it.artist }

    @Test
    fun should_readTitleThenArtist_when_linesUseSpacedDashes() {
        val list = YoinTextSongListParser.parse("晴天 - 周杰伦\n后来 - 刘若英\n夜曲 - 周杰伦")
        assertEquals(listOf("晴天" to "周杰伦", "后来" to "刘若英", "夜曲" to "周杰伦"), list.songs.map { it.title to it.artist })
        assertTrue(list.songs.all { it.ambiguous })
        assertNull(list.title)
        assertTrue(list.isList)
    }

    @Test
    fun should_dropNumbersBulletsEmojiAndTimes_when_aChatListHasThem() {
        val text = """
            1. 晴天 - 周杰伦 🎵
            2、后来 - 刘若英
            (3) 03:45 富士山下 / 陈奕迅
            • 红豆 - 王菲 https://y.qq.com/n/ryqq/songDetail/123
        """.trimIndent()
        assertEquals(
            listOf("晴天" to "周杰伦", "后来" to "刘若英", "富士山下" to "陈奕迅", "红豆" to "王菲"),
            pairs(text),
        )
    }

    @Test
    fun should_readQuotedTitles_when_theArtistComesBeforeOrAfter() {
        assertEquals(
            listOf("晴天" to "周杰伦", "七里香" to "周杰伦", "Yellow" to "Coldplay"),
            pairs("《晴天》周杰伦\n周杰伦《七里香》\n「Yellow」 - Coldplay"),
        )
    }

    @Test
    fun should_readBy_when_englishLinesSayBy() {
        assertEquals(listOf("Creep" to "Radiohead", "Yellow" to "Coldplay"), pairs("Creep by Radiohead\nYellow by Coldplay"))
    }

    @Test
    fun should_readArtistColonTitle_when_aFullWidthColonSplitsTheLine() {
        assertEquals(listOf("晴天" to "周杰伦", "红豆" to "王菲"), pairs("周杰伦：晴天\n王菲：红豆"))
    }

    @Test
    fun should_keepTheTitleWhole_when_itHasAnUnspacedDashOrAColon() {
        assertEquals(listOf("Spider-Man" to null, "Re:Zero" to null), pairs("Spider-Man\nRe:Zero"))
    }

    @Test
    fun should_splitFullWidthSlashesAndBars_andNotSpaces_onEveryPlatform() {
        // Kotlin/Native's regex once read `(?:：|:\s)` as `(?:：|:|\s)` (iOS split "Re:Zero" and plain spaces).
        assertEquals(listOf("晴天" to "周杰伦", "后来" to "刘若英"), pairs("晴天／周杰伦\n后来｜刘若英"))
        assertEquals(listOf("Re:Zero" to null, "hey listen" to null), pairs("Re:Zero\nhey listen"))
    }

    @Test
    fun should_splitAnUnspacedDash_when_bothSidesAreChinese() {
        assertEquals(listOf("晴天" to "周杰伦", "后来" to "刘若英"), pairs("晴天-周杰伦\n后来-刘若英"))
    }

    @Test
    fun should_swapEveryLine_when_theLeftSidesRepeat() {
        val text = "Radiohead - Creep\nRadiohead - Karma Police\nRadiohead - No Surprises\nPortishead - Glory Box"
        assertEquals(
            listOf("Creep" to "Radiohead", "Karma Police" to "Radiohead", "No Surprises" to "Radiohead", "Glory Box" to "Portishead"),
            pairs(text),
        )
    }

    @Test
    fun should_takeTheFirstLineAsTheName_when_itIsAHeading() {
        val list = YoinTextSongListParser.parse("今晚的歌单：\n晴天 - 周杰伦\n后来 - 刘若英")
        assertEquals("今晚的歌单", list.title)
        assertEquals(2, list.songs.size)
        val plain = YoinTextSongListParser.parse("周末循环\n晴天 - 周杰伦\n后来 - 刘若英\n红豆 - 王菲")
        assertEquals("周末循环", plain.title)
        assertEquals(3, plain.songs.size)
    }

    @Test
    fun should_keepTheFirstTitle_when_everyLineIsANumberedBareTitle() {
        val list = YoinTextSongListParser.parse("1. 晴天\n2. 后来\n3. 红豆")
        assertNull(list.title)
        assertEquals(listOf("晴天", "后来", "红豆"), list.songs.map { it.title })
        assertTrue(list.isList)
    }

    @Test
    fun should_notBeAList_when_theTextIsAChatMessage() {
        assertFalse(YoinTextSongListParser.parse("a note, not a link").isList)
        assertFalse(YoinTextSongListParser.parse("hey listen to these\nthey are so good").isList)
    }

    @Test
    fun should_skipHashtagsAndListWords_when_aPostHasThem() {
        val text = "Setlist:\n#周末歌单#\nCreep - Radiohead\nEncore\nYellow - Coldplay"
        val list = YoinTextSongListParser.parse(text)
        assertEquals("Setlist", list.title)
        assertEquals(listOf("Creep" to "Radiohead", "Yellow" to "Coldplay"), list.songs.map { it.title to it.artist })
    }

    @Test
    fun should_splitOneLine_when_itHoldsTheWholeListWithSeparators() {
        assertEquals(listOf("晴天" to "周杰伦", "红豆" to "王菲"), pairs("晴天 - 周杰伦、红豆 - 王菲"))
    }

    @Test
    fun should_notBeAList_when_theTextHoldsOneSong() {
        assertFalse(YoinTextSongListParser.parse("晴天 - 周杰伦").isList)
        assertFalse(YoinTextSongListParser.parse("   \n  ").isList)
    }

    @Test
    fun should_swapOneSong_when_askedOnTheConfirmPage() {
        val song = YoinTextSongListParser.parse("周杰伦 - 晴天\n刘若英 - 后来").songs.first()
        assertEquals("晴天" to "周杰伦", song.swapped().let { it.title to it.artist })
    }
}
