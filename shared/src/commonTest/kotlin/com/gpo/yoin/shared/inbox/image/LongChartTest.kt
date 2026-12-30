package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A top 20 or 30 comes in whole (YOI-226), though a model names twelve songs at most. */
class LongChartTest {

    private val titles = listOf(
        "Paper Moonrise", "踊る影法師", "満ちる潮", "Lantern Tide", "片道切符", "Citron Rain", "白い昼", "Glass Orchard", "花瓶の底", "Velvet Compass",
        "眠らない駅", "Salt Meridian", "透明な手紙", "Copper Sky", "夏の余白", "Winter Arcade", "青い栞", "Hollow Sparrow", "遠い灯台", "Quiet Engine",
        "砂の時計", "Marble Avenue", "雨粒の地図", "Ivory Static", "夜の温室", "Northern Thread", "風の住所", "Silver Hallway", "影の図書館", "Last Harbor",
    )
    private val artists = listOf("白瀬ナギ", "Kohaku", "柊そら", "North Lamp", "Lumen", "水野ハル", "Grey Heron")

    private fun songs(count: Int) = titles.take(count).mapIndexed { i, title -> title to artists[i % artists.size] }

    private fun heading(count: Int) = OcrLine("冬季单曲榜 TOP $count", 60, 50, 640, 116)

    /** Each song a row: its place, its title and its artist on one line. */
    private fun oneLine(count: Int, mark: String = " | ") = listOf(heading(count)) +
        songs(count).mapIndexed { i, (title, artist) -> OcrLine("${i + 1} $title$mark$artist", 60, 220 + i * 90, 900, 270 + i * 90) }

    /** Each song's artist under its title, smaller. */
    private fun stacked(count: Int, place: (Int) -> String = { "${it + 1} " }) = songs(count).flatMapIndexed { i, (title, artist) ->
        val y = 190 + i * 152
        listOf(OcrLine(place(i) + title, 60, y, 60 + 30 * title.length, y + 54), OcrLine(artist, 60, y + 68, 60 + 22 * artist.length, y + 106))
    }

    private fun byRules(lines: List<OcrLine>) = YoinInboxPictures.rules(lines).filterNot { it.weak }.map { it.title to it.artist }

    /** What is kept when a model names [songs]. */
    private fun byModel(lines: List<OcrLine>, songs: List<Pair<String, String>>) =
        YoinInboxPictures.candidates(lines, YoinInboxPictures.tidy(songs.map { (title, artist) -> AiSongName(title, artist, null) }))

    @Test
    fun should_readEveryRow_when_itIsATop20Or30() {
        for (count in listOf(20, 30)) {
            assertEquals(songs(count).toSet(), byRules(oneLine(count)).toSet(), "bars, $count")
            assertEquals(songs(count).toSet(), byRules(oneLine(count, " - ")).toSet(), "dashes, $count")
            assertEquals(songs(count).toSet(), byRules(listOf(heading(count)) + stacked(count)).toSet(), "stacked, $count")
        }
    }

    @Test
    fun should_keepTheChartWhole_when_otherNamesAreReadBesideIt() {
        val post = listOf(OcrLine("下班路上随机到米津玄師的《さよーならまたいつか！》", 60, 0, 900, 40))
        val read = YoinInboxPictures.rules(post + oneLine(30, " - "))
        assertEquals(30, read.size)
        assertEquals(songs(30).toSet(), read.map { it.title to it.artist }.toSet())
    }

    @Test
    fun should_askAModelForTwelve_andLookForThirty() {
        assertEquals(30, YoinInboxPictures.maxCandidates)
        assertEquals(12, YoinInboxPictures.maxModelSongs)
        assertTrue("at most 12." in SongNamePrompt.systemInstruction())
        assertEquals(12, SongNamePrompt.tidy(songs(20).map { AiSongName(it.first, it.second, null) }).size)
    }

    @Test
    fun should_keepTheRowsTheRulesRead_when_aModelStopsAtTwelve() {
        for (chart in listOf(oneLine(20), oneLine(20, " - "), listOf(heading(20)) + stacked(20))) {
            val kept = byModel(chart, songs(12))
            assertEquals(songs(20), kept.map { it.title to it.artist })
            assertTrue(kept.none { it.doubtful })
        }
    }

    @Test
    fun should_putARowTheModelSkippedInItsPlace() {
        val named = songs(9).filterIndexed { i, _ -> i != 4 }
        assertEquals(songs(9), byModel(oneLine(9), named).map { it.title to it.artist })
    }

    @Test
    fun should_keepTheRowsWithoutPlaces_when_aModelStopsAtTwelve() {
        val plain = songs(20).mapIndexed { i, (title, artist) -> OcrLine("$title - $artist", 60, 220 + i * 90, 900, 270 + i * 90) }
        assertEquals(songs(20), byModel(plain, songs(12)).map { it.title to it.artist })
        assertEquals(songs(20), byModel(stacked(20) { "" }, songs(12)).map { it.title to it.artist })
    }

    @Test
    fun should_tellRowsApart_when_theirTitlesAreNearlyTheSame() {
        val takes = (0 until 14).map { "Night Sketch ${'A' + it}" to "Kohaku" }
        val chart = takes.mapIndexed { i, (title, artist) -> OcrLine("${i + 1}. $title | $artist", 60, 220 + i * 90, 900, 270 + i * 90) }
        assertEquals(takes, byModel(chart, takes.take(12)).map { it.title to it.artist })
    }

    @Test
    fun should_leaveTheRulesNamesOut_when_theyAreNoRowsOfTheModelsList() {
        // A numbered list of something else: the model names the one song of the post.
        val post = listOf(OcrLine("今天听了《Lemon》", 60, 20, 700, 70)) +
            listOf("早起跑步", "买牛奶", "修自行车").mapIndexed { i, todo -> OcrLine("${i + 1}. $todo", 60, 220 + i * 90, 400, 270 + i * 90) }
        assertEquals(listOf("Lemon"), byModel(post, listOf("Lemon" to "米津玄師")).map { it.title })
        // It names none: none.
        assertEquals(emptyList(), byModel(oneLine(20), emptyList()))
    }
}
