package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A chart's places aren't its songs' names, a bar parts title from artist, a title broken over two lines is one. */
class ChartNamesTest {

    private fun row(text: String, at: Int, left: Int = 40) = OcrLine(text, left, 100 + at * 60, left + 24 * text.length, 140 + at * 60)

    private fun column(vararg rows: String) = rows.mapIndexed { i, text -> row(text, i) }

    private fun modelText(lines: List<OcrLine>) = YoinInboxPictures.modelText(lines).lines().filter(String::isNotEmpty)

    @Test
    fun should_leaveThePlacesOut_when_aColumnCountsUp() {
        assertEquals(
            listOf("Paper Moonrise", "踊る影法師", "Night Swim", "Harbour 21"),
            modelText(column("1 Paper Moonrise", "2踊る影法師", "3. Night Swim", "4、Harbour 21")),
        )
        assertEquals(listOf("Paper Moonrise", "踊る影法師", "Night Swim"), modelText(column("04 Paper Moonrise", "05 踊る影法師", "#6 Night Swim")))
        assertEquals(
            listOf("Paper Moonrise" to "白瀬ナギ", "踊る影法師" to "水野ハル", "Night Swim" to "The Meridians"),
            RuleSongExtractor.extract(OcrText(column("1 Paper Moonrise - 白瀬ナギ", "2踊る影法師 - 水野ハル", "3 Night Swim - The Meridians"))).map { it.title to it.artist },
        )
    }

    @Test
    fun should_seeTheChart_when_artistsStandBetweenItsRows_orAPlaceStandsAlone() {
        assertEquals(
            listOf("Paper Moonrise", "3 Doors Up", "踊る影法師", "水野ハル", "Night Swim", "The Meridians"),
            modelText(column("1 Paper Moonrise", "3 Doors Up", "2踊る影法師", "水野ハル", "3 Night Swim", "The Meridians")),
        )
        val apart = listOf(row("1", 0), row("Paper Moonrise", 0, left = 120), row("2", 1), row("踊る影法師", 1, left = 120), row("3Night Swim", 2))
        assertEquals("Night Swim", modelText(apart).last())
    }

    @Test
    fun should_keepANumberOfTheTitle() {
        assertEquals(listOf("7 rings"), modelText(column("7 rings")))
        assertEquals(listOf("Paper Moonrise", "踊る影法師", "7 rings", "Night Swim"), modelText(column("1 Paper Moonrise", "2 踊る影法師", "3 7 rings", "4 Night Swim")))
        assertEquals("7 rings", modelText(column("1 Paper Moonrise", "2 踊る影法師", "37 rings", "4 Night Swim"))[2])
        assertEquals(listOf("99 Luftballons", "1979"), modelText(column("99 Luftballons", "1979")))
        assertEquals("99 Luftballons | 1979", modelText(listOf(row("99 Luftballons", 0), row("1979", 0, left = 500))).single())
        assertEquals(listOf("1 Paper Moonrise", "2 Hearts"), modelText(column("1 Paper Moonrise", "2 Hearts")))
        assertEquals(listOf("3 Nights", "Night Swim", "2 Hearts", "1 Thing"), modelText(column("3 Nights", "Night Swim", "2 Hearts", "1 Thing")))
        assertEquals(listOf("1:02", "2:03", "3:04"), modelText(column("1:02", "2:03", "3:04")))
        assertEquals(listOf("1st Light", "2nd Light", "3rd Light"), modelText(column("1st Light", "2nd Light", "3rd Light")))
        // Not one column.
        val apart = listOf(row("1 Paper", 0), row("2 Hearts", 1, left = 400), row("3 Nights", 2, left = 800))
        assertEquals(listOf("1 Paper", "2 Hearts", "3 Nights"), modelText(apart))
    }

    @Test
    fun should_countEachColumnForItself() {
        val two = (0..2).flatMap { listOf(row("${it + 1} Left$it", it), row("${it + 4} Right$it", it, left = 600)) }
        assertEquals(listOf("Left0 | Right0", "Left1 | Right1", "Left2 | Right2"), modelText(two))
    }

    private fun named(line: String, title: String, artist: String? = null): Pair<String, String?> =
        SongNamePrompt.candidates(OcrText(listOf(row(line, 0))), listOf(AiSongName(title, artist, null))).single().let { it.title to it.artist }

    @Test
    fun should_partTitleAndArtist_atABarOrASlash() {
        assertEquals("Paper Moonrise" to "白瀬ナギ", named("Paper Moonrise |白瀬ナギ", "Paper Moonrise |白瀬ナギ"))
        assertEquals("Paper Moonrise" to "白瀬ナギ", named("Paper Moonrise｜白瀬ナギ", "Paper Moonrise｜白瀬ナギ", "白瀬ナギ"))
        assertEquals("Paper Moonrise" to "白瀬ナギ", named("白瀬ナギ | Paper Moonrise", "白瀬ナギ | Paper Moonrise", "白瀬ナギ"))
        assertEquals("Paper Moonrise" to "Nagi", named("Paper Moonrise / Nagi", "Paper Moonrise / Nagi"))
        assertEquals("踊る影法師" to "水野ハル", named("踊る影法師/水野ハル", "踊る影法師/水野ハル"))
        assertEquals("Paper Moonrise" to "白瀬ナギ", named("Paper Moonrise/白瀬ナギ", "Paper Moonrise/白瀬ナギ"))
        assertEquals("Paper Moonrise" to null, named("Paper Moonrise |", "Paper Moonrise |"))
        // A name with one in it.
        assertEquals("AC/DC Live" to null, named("AC/DC Live", "AC/DC Live"))
        assertEquals("Fall / Winter" to "Nagi", named("Fall / Winter - Nagi", "Fall / Winter", "Nagi"))
        assertEquals("24/7" to "Nagi", named("24/7 - Nagi", "24/7", "Nagi"))
        assertTrue(SongNamePrompt.candidates(OcrText(listOf(row("Paper Moonrise |白瀬ナギ", 0))), listOf(AiSongName("Paper Moonrise |白瀬ナギ", null, null))).single().swappable)
    }

    @Test
    fun should_partThemInTheRules_too() {
        fun rules(line: String) = RuleSongExtractor.extract(OcrText(listOf(row(line, 0)))).map { it.title to it.artist }
        assertEquals(listOf<Pair<String, String?>>("Paper Moonrise" to "白瀬ナギ"), rules("Paper Moonrise |白瀬ナギ"))
        assertEquals(listOf<Pair<String, String?>>("踊る影法師" to "水野ハル"), rules("踊る影法師｜水野ハル"))
        assertEquals(listOf<Pair<String, String?>>("Paper Moonrise" to "白瀬ナギ"), rules("Paper Moonrise /白瀬ナギ"))
        assertEquals(emptyList(), rules("AC/DC Live"))
        assertEquals(emptyList(), rules("推荐 | 关注"))
    }

    @Test
    fun should_notTakeAChartsFirstRow_forWhoSingsItsHeading() {
        val chart = listOf(OcrLine("本周热歌榜", 40, 20, 340, 82)) + column("1 Paper Moonrise |白瀬ナギ", "2 踊る影法師 |水野ハル", "3 Night Swim |Nagi")
        val names = RuleSongExtractor.extract(OcrText(chart))
        assertTrue(names.first { it.title == "本周热歌榜" }.weak, "shown only if a search finds it")
        assertEquals(listOf("Paper Moonrise", "踊る影法師", "Night Swim"), names.filterNot { it.weak }.map { it.title })
    }

    private val post = OcrText(
        listOf(
            OcrLine("昨日ずっと聴いてた「また明日の駅", 40, 100, 1000, 140),
            OcrLine("で」がよかった", 40, 150, 400, 190),
            OcrLine("また明日の駅で - 水野ハル", 40, 400, 700, 440),
        ),
    )

    @Test
    fun should_readATitleBrokenOverTwoLines_asOne() {
        val song = SongNamePrompt.candidates(post, listOf(AiSongName("また明日の駅 で", null, null), AiSongName("また明日の駅で", "水野ハル", null))).single()
        assertEquals("また明日の駅で", song.title)
        assertEquals("水野ハル", song.artist)
        assertEquals(listOf(0, 1, 2), song.lines)
    }

    @Test
    fun should_keepTheSpace_when_theTitleHasOne() {
        val stacked = OcrText(listOf(OcrLine("踊る影法師", 40, 100, 400, 140), OcrLine("水野ハル", 40, 150, 300, 190)))
        assertEquals("踊る影法師 水野ハル", SongNamePrompt.candidates(stacked, listOf(AiSongName("踊る影法師 水野ハル", null, null))).single().title)
        val latin = listOf(OcrLine("Also try “Paper", 40, 100, 1000, 140), OcrLine("Moonrise” tonight", 40, 150, 500, 190))
        assertTrue("Paper Moonrise" in RuleSongExtractor.extract(OcrText(latin)).map { it.title })
    }

    @Test
    fun should_goOnInTheNextLine_only_when_itIsRunningText() {
        val text = post.text
        val tiles = WordTiles.words(text, characters = true)
        fun joined(from: String, to: String, lines: List<OcrLine>, all: String, of: List<WordTile>): Boolean {
            val a = of.last { it.start < all.indexOf(from) + from.length && it.end > all.indexOf(from) }
            val b = of.first { it.start >= all.indexOf(to) }
            return WordTiles.goesOn(lines, all, of, setOf(a.index), setOf(b.index))
        }
        assertTrue(joined("また明日の駅", "で」", post.lines, text, tiles))
        val stacked = listOf(OcrLine("踊る影法師", 40, 100, 400, 140), OcrLine("水野ハル", 40, 150, 300, 190))
        val said = OcrText(stacked).text
        val whole = WordTiles.words(said, characters = true)
        assertTrue(!WordTiles.goesOn(stacked, said, whole, whole.filter { it.line == 0 }.map { it.index }.toSet(), whole.filter { it.line == 1 }.map { it.index }.toSet()))
    }
}
