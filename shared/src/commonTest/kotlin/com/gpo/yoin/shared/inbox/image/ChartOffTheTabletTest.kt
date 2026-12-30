package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Charts and posts as ML Kit read them on a Pixel Tablet with no model on it (YOI-226): a bar it takes for a 1, places
 * glued to titles, an artist under each title, a 《 it takes for a parenthesis.
 */
class ChartOffTheTabletTest {

    private fun names(lines: List<OcrLine>) = RuleSongExtractor.extract(OcrText(lines)).filterNot { it.weak }.map { it.title to it.artist }

    private fun column(vararg rows: String) = rows.mapIndexed { i, text -> OcrLine(text, 60, 220 + i * 120, 60 + 30 * text.length, 270 + i * 120) }

    @Test
    fun should_readABarTakenForA1_when_theOtherRowsHaveOne() {
        val chart = column("1Paper Moonrise |白瀨ナギ", "2踊る影法師 |Kohaku", "3満ちる潮|柊そら", "47 Lanterns |NORTH LAMP", "5片道切符|Lumen 44", "6 Citron 1水野八ル", "7白い昼1Grey Heron")
        assertEquals(
            listOf("Paper Moonrise" to "白瀨ナギ", "踊る影法師" to "Kohaku", "満ちる潮" to "柊そら", "7 Lanterns" to "NORTH LAMP", "片道切符" to "Lumen 44", "Citron" to "水野八ル", "白い昼" to "Grey Heron"),
            names(chart),
        )
        // A 1 that is one: no other row has a bar, or it is part of a number or a word.
        assertEquals(emptyList(), names(column("1 夏1Grey", "2 Citron", "3 Postcards")).filter { it.second == "Grey" })
        assertEquals("Studio 1" to "Kohaku", names(column("1 Citron | Nagi", "2 Postcards | Nagi", "3 Studio 1 | Kohaku")).last())
        assertTrue(names(column("1 Citron | Nagi", "2 Postcards | Nagi", "3 Route 12", "4 B1A4")).size == 2)
    }

    /** [rows]: a title with its place, and who sings it below, smaller. */
    private fun stacked(vararg rows: Pair<String, String?>) = rows.flatMapIndexed { i, (title, artist) ->
        val y = 190 + i * 152
        listOfNotNull(OcrLine(title, 60, y, 60 + 30 * title.length, y + 54), artist?.let { OcrLine(it, 60, y + 68, 60 + 22 * it.length, y + 106) })
    }

    @Test
    fun should_readEachRow_when_theArtistStandsUnderTheTitle() {
        val chart = listOf(OcrLine("冬季单曲榜 TOP 20", 60, 50, 640, 116)) +
            stacked("1 Paper Moonrise" to "白瀨ナギ", "2踊る影法師" to "Kohaku", "3満ちる潮" to "|柊そら", "47 Lanterns" to "NORTH LAMP", "5片道切符" to "Lumen 44", "6 Postcards" to null, "7花瓶" to "あおいろ")
        assertEquals(
            listOf("Paper Moonrise" to "白瀨ナギ", "踊る影法師" to "Kohaku", "満ちる潮" to "柊そら", "7 Lanterns" to "NORTH LAMP", "片道切符" to "Lumen 44", "花瓶" to "あおいろ"),
            names(chart),
        )
        // One Latin word nobody is named for is shown once a search finds it.
        assertEquals("Postcards", RuleSongExtractor.extract(OcrText(chart)).single { it.weak && it.title != "冬季单曲榜 TOP 20" }.title)
        assertEquals(listOf(3, 4), RuleSongExtractor.extract(OcrText(chart)).first { it.title == "踊る影法師" }.lines)
    }

    @Test
    fun should_readEachRow_when_thePlacesStandAlone() {
        val chart = listOf("Paper Moonrise" to "白瀬ナギ", "踊る影法師" to "Kohaku", "満ちる潮" to "柊そら").flatMapIndexed { i, (title, artist) ->
            val y = 190 + i * 200
            listOf(OcrLine("${i + 1}", 60, y + 30, 90, y + 90), OcrLine(title, 160, y, 160 + 30 * title.length, y + 54), OcrLine(artist, 160, y + 68, 160 + 22 * artist.length, y + 106))
        }
        assertEquals(listOf("Paper Moonrise" to "白瀬ナギ", "踊る影法師" to "Kohaku", "満ちる潮" to "柊そら"), names(chart))
    }

    @Test
    fun should_takeTheWholeName_when_itIsHanAndKatakana() {
        assertEquals("水野ハル", RuleSongExtractor.artistBefore("下班路上随机到水野ハル", withParticle = true))
        assertEquals("宇多田ヒカル", RuleSongExtractor.artistBefore("推荐宇多田ヒカル", withParticle = true))
        assertEquals("ミナトノオト", RuleSongExtractor.artistBefore("评论区说ミナトノオト", withParticle = true))
        // Where the name begins isn't said: what is surely its own.
        assertEquals("ハル", RuleSongExtractor.artistBefore("今日午后阳光正好水野ハル", withParticle = true))
        assertEquals("白瀨ナギ", RuleSongExtractor.artistBefore("今天单曲循环白瀨ナギ", withParticle = true))
        assertEquals("アイドル", RuleSongExtractor.artistBefore("最高のアイドル", withParticle = false))
    }

    @Test
    fun should_readABrokenTitle_when_itsBracketIsTakenForAParenthesis() {
        val post = listOf(
            OcrLine("下班路上随机到水野ハル的(また明日の駅", 60, 380, 1020, 430),
            OcrLine("で》,前奏一出来直接愣在地铁口。评论区说", 60, 470, 1020, 520),
            OcrLine("ミナトノオト的《夜明けの自転車》也要朴,", 60, 560, 1000, 610),
        )
        assertEquals(setOf("また明日の駅で" to "水野ハル", "夜明けの自転車" to "ミナトノオト"), names(post).toSet())
        assertEquals(emptyList(), names(listOf(OcrLine("よかった(笑", 60, 380, 400, 430), OcrLine("《また明日》", 60, 470, 700, 520))).filter { "笑" in it.first })
    }

    @Test
    fun should_keepTheLinesAngle_onlyWhereThereIsOne() {
        val leaning = OcrLine("糸", 0, 0, 40, 40, angle = 7.5f)
        val straight = OcrLine("糸", 0, 0, 40, 40)
        assertEquals(listOf(leaning, straight), OcrText.decode(OcrText.encode(listOf(leaning, straight))))
        assertEquals("""[{"text":"糸","left":0,"top":0,"right":40,"bottom":40}]""", OcrText.encode(listOf(straight)))
    }

    @Test
    fun should_notTakeASlantedSentence_forATitle() {
        // Photographed at an angle its lines stand in taller boxes than they are.
        val post = listOf(
            OcrLine("微博正文", 400, 60, 600, 110),
            OcrLine("下班路上随机到水野ハル的《また明日の駅", 60, 380, 1020, 480),
            OcrLine("で》,前奏一出来直接愣在地铁口。评论区说", 60, 470, 1020, 570),
            OcrLine("今晚就循环这两首。", 60, 560, 500, 620),
            OcrLine("小鹿乱撞", 60, 700, 260, 745),
            OcrLine("首页", 60, 800, 160, 845),
            OcrLine("转发", 60, 900, 160, 945),
        )
        assertEquals(listOf("また明日の駅で" to "水野ハル"), names(post))
    }
}
