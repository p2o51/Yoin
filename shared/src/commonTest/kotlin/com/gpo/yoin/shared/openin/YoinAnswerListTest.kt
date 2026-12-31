package com.gpo.yoin.shared.openin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Song lists as an AI, Google Lens or a page writes them (YOI-226). Every song here is invented. */
class YoinAnswerListTest {

    private fun read(text: String) = YoinTextSongListParser.parse(text)
    private fun pairs(text: String) = read(text).songs.map { it.title to it.artist }

    @Test
    fun should_readEverySong_when_aJapaneseAnswerNumbersThem() {
        val text = """
            手書きのリストから読み取ったテキストは以下の通りです。

            1. HARBOUR / 白瀬ナギ
            2. 夜の庭/遠野リツ
            ３．水玉のワルツ／The Paper Lamps
            4. Re - Birth / mono tide
            5. 1/2の月 / 白瀬ナギ

            必要であれば、Spotifyのプレイリスト用に整えることもできます。
        """.trimIndent()
        assertEquals(
            listOf(
                "HARBOUR" to "白瀬ナギ",
                "夜の庭" to "遠野リツ",
                "水玉のワルツ" to "The Paper Lamps",
                "Re - Birth" to "mono tide",
                "1/2の月" to "白瀬ナギ",
            ),
            pairs(text),
        )
        assertNull(read(text).title)
        assertEquals(7, read(text).lines.size)
        assertEquals(listOf(true, false, false, false, false, false, true), read(text).lines.map { it.song == null })
    }

    @Test
    fun should_takeOffMarkdown_when_anEnglishAnswerIsFormatted() {
        val text = """
            Here is the text from the image:

            ## Late Night Drive

            *   **Paper Moonrise** – Nagi Shirase
            *   **Glass Harbour** by *The Paper Lamps* (2019)
            *   **99 Umbrellas** (Mono Tide)
            *   [Slow Tram](https://example.com/x) - Otto Vale: a dreamy tune about the last tram home
            *   `Citron` - Otto Vale [3]

            Let me know if you'd like me to turn this into a playlist!
        """.trimIndent()
        val list = read(text)
        assertEquals("Late Night Drive", list.title)
        assertEquals(
            listOf(
                "Paper Moonrise" to "Nagi Shirase",
                "Glass Harbour" to "The Paper Lamps",
                "99 Umbrellas" to "Mono Tide",
                "Slow Tram" to "Otto Vale",
                "Citron" to "Otto Vale",
            ),
            list.songs.map { it.title to it.artist },
        )
        assertTrue(list.isList)
    }

    @Test
    fun should_leaveTheSentencesOut_when_aChineseAnswerTalks() {
        val text = """
            图片里的手写歌单识别结果如下：
            1、海边的旧电台 - 林小舟
            2、《雨停之前》 - 陈默然
            3、纸飞机航线（Live） - 林小舟
            共识别到 3 首歌，如果你需要，我可以帮你整理成表格。
        """.trimIndent()
        assertEquals(
            listOf("海边的旧电台" to "林小舟", "雨停之前" to "陈默然", "纸飞机航线（Live）" to "林小舟"),
            pairs(text),
        )
        assertNull(read(text).title)
    }

    @Test
    fun should_readTheColumns_when_theAnswerIsATable() {
        val text = """
            以下のリストです。
            | No. | アーティスト | 曲名 | 年 |
            |:---|:---|:---|---:|
            | 1 | 白瀬ナギ | **夜の庭** | 2019 |
            | 2 | The Paper Lamps | Glass Harbour | 2021 |
        """.trimIndent()
        assertEquals(listOf("夜の庭" to "白瀬ナギ", "Glass Harbour" to "The Paper Lamps"), pairs(text))
        assertFalse(read(text).songs.any { it.ambiguous })
        assertTrue(read(text).isList)
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale"),
            pairs("#\tSong\tArtist\n1\tGlass Harbour\tThe Paper Lamps\n2\tCitron\tOtto Vale"),
        )
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale"),
            pairs("1\tGlass Harbour\tThe Paper Lamps\t3:12\n2\tCitron\tOtto Vale\t4:01"),
        )
    }

    @Test
    fun should_readLabels_when_titleAndArtistAreNamed() {
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "水玉のワルツ" to "遠野リツ"),
            pairs("曲名：夜の庭　アーティスト：白瀬ナギ\n曲名：水玉のワルツ　アーティスト：遠野リツ"),
        )
        val text = """
            1. **Glass Harbour**
               - Artist: The Paper Lamps
               - Album: Tidewater
               - Released: 2021
            2. **Citron**
               - Artist: Otto Vale
               - Album: Peel
        """.trimIndent()
        assertEquals(listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale"), pairs(text))
        assertTrue(read(text).isList)
        assertEquals(
            listOf("海边的旧电台" to "林小舟", "雨停之前" to "陈默然"),
            pairs("歌名：海边的旧电台\n歌手：林小舟\n\n歌名：雨停之前\n歌手：陈默然"),
        )
    }

    @Test
    fun should_turnThemRound_when_aLineNamesTheOrder() {
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "水玉のワルツ" to "遠野リツ"),
            pairs("アーティスト / 曲名\n白瀬ナギ / 夜の庭\n遠野リツ / 水玉のワルツ"),
        )
        val told = read("（曲名 / アーティスト名）\n1. 夜の庭 / 白瀬ナギ\n2. 夜の庭 / 遠野リツ\n3. 夜の庭 / 林小舟")
        assertEquals(listOf("白瀬ナギ", "遠野リツ", "林小舟"), told.songs.map { it.artist })
        assertEquals(3, told.songs.size)
    }

    @Test
    fun should_takeTheLineUnder_when_theArtistStandsThere() {
        val text = "1. Glass Harbour\nThe Paper Lamps\n2. Citron\nOtto Vale\n3. 夜の庭\n白瀬ナギ"
        assertEquals(listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale", "夜の庭" to "白瀬ナギ"), pairs(text))
        assertEquals(3, read(text).lines.size)
        assertEquals("1. Glass Harbour\nThe Paper Lamps", read(text).lines.first().text)
    }

    @Test
    fun should_leaveWhatIsSaidUnderASongOut_when_theArtistStandsAboveIt() {
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale", "Slow Tram" to "Mono Tide"),
            pairs(
                "**1. Glass Harbour**\nThe Paper Lamps\nA tender song about ships.\n\n**2. Citron**\nOtto Vale\nBright and sour.\n\n" +
                    "**3. Slow Tram**\nMono Tide\nThe last tram home.",
            ),
        )
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale"),
            pairs("* **Glass Harbour**\n    * The Paper Lamps\n* **Citron**\n    * Otto Vale"),
        )
    }

    @Test
    fun should_leaveTheLeadInOut_when_itWasWrappedOntoTwoLines() {
        val list = read("手書きのメモから読み取ったテキストは以下の通りで\nす。\n1. 夜の庭 / 白瀬ナギ\n2 .水玉のワルツ/99匹の羊\n3. Hey!? / k-27")
        assertNull(list.title)
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "水玉のワルツ" to "99匹の羊", "Hey!?" to "k-27"),
            list.songs.map { it.title to it.artist },
        )
    }

    @Test
    fun should_splitAtTheComma_when_aHeaderLineSaysSo() {
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "Citron" to "Otto Vale"),
            pairs("Title, Artist\nGlass Harbour, The Paper Lamps\nCitron, Otto Vale"),
        )
    }

    @Test
    fun should_joinTheLines_when_theSlashEndsOne() {
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "夜の庭" to "白瀬ナギ"),
            pairs("1. Glass Harbour /\nThe Paper Lamps\n2. 夜の庭\n/ 白瀬ナギ"),
        )
    }

    @Test
    fun should_cutAtTheNumbers_when_theListCameOnOneLine() {
        assertEquals(
            listOf("Glass Harbour" to "The Paper Lamps", "夜の庭" to "白瀬ナギ", "Citron" to "Otto Vale"),
            pairs("以下の通りです。 1. Glass Harbour / The Paper Lamps 2. 夜の庭/白瀬ナギ 3. Citron / Otto Vale"),
        )
    }

    @Test
    fun should_readOtherNumbers_when_theyAreCircledOrRanks() {
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "Citron" to "Otto Vale"),
            pairs("① 夜の庭 / 白瀬ナギ\n② Citron / Otto Vale"),
        )
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "水玉のワルツ" to "遠野リツ"),
            pairs("第1位：夜の庭 / 白瀬ナギ\n第2位「水玉のワルツ」遠野リツ"),
        )
        assertEquals(listOf("夜の庭", "水玉のワルツ", "Citron"), pairs("1曲目 夜の庭\n2曲目 水玉のワルツ\n3曲目 Citron").map { it.first })
    }

    @Test
    fun should_keepTheTitlesNumber_when_theLineHasItsOwn() {
        assertEquals(
            listOf("99 Umbrellas" to "Mono Tide", "7 Bridges" to "Otto Vale"),
            pairs("1. 99 Umbrellas - Mono Tide\n2. 7 Bridges - Otto Vale"),
        )
    }

    @Test
    fun should_readBareTitles_when_headingsAndTalkStandAroundThem() {
        val text = "AI による概要\n**Side A**\n1. 夜の庭\n2. Citron\n**Side B**\n3. 水玉のワルツ\n4. Let Me Know\nもっと見る"
        assertEquals(listOf("夜の庭", "Citron", "水玉のワルツ", "Let Me Know"), pairs(text).map { it.first })
        assertTrue(read(text).isList)
    }

    @Test
    fun should_splitAtWideSpaces_when_mostLinesHaveOne() {
        assertEquals(
            listOf("夜の庭" to "白瀬ナギ", "Glass Harbour" to "The Paper Lamps"),
            pairs("1. 夜の庭　白瀬ナギ\n2. Glass Harbour　The Paper Lamps"),
        )
    }

    @Test
    fun should_keepSlashesInNames_when_noChineseStandsNextToThem() {
        assertEquals(listOf("Rain" to "AB/CD", "N/A" to null), pairs("Rain - AB/CD\nN/A"))
    }

    @Test
    fun should_readAnotherWay_when_askedForAnotherRule() {
        val text = "1. 白瀬ナギ / 夜の庭\n2. The Paper Lamps / Glass Harbour"
        assertEquals("白瀬ナギ" to "夜の庭", pairs(text).first())
        val turned = YoinTextSongListParser.parse(text, YoinTextSongRule.ArtistFirst)
        assertEquals("夜の庭" to "白瀬ナギ", turned.songs.first().let { it.title to it.artist })
        val whole = YoinTextSongListParser.parse(text, YoinTextSongRule.WholeLine)
        assertEquals("白瀬ナギ / 夜の庭" to null, whole.songs.first().let { it.title to it.artist })
        assertEquals("夜の庭", YoinTextSongListParser.parseLine("3) 夜の庭/白瀬ナギ", YoinTextSongRule.Auto)?.title)
    }

    @Test
    fun should_readAHundred_when_theListIsLong() {
        val text = (1..100).joinToString("\n") { "$it. Song number $it / Band ${it % 7}" }
        assertEquals(100, read(text).songs.size)
        assertEquals("Song number 100" to "Band 2", pairs(text).last())
    }
}
