package com.gpo.yoin.ui.inbox.image

import com.gpo.yoin.data.inbox.image.ImagePlace
import com.gpo.yoin.data.inbox.image.ImageSpan
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where words and names are on the picture, from the recognizer's lines. */
class InboxImageWordsTest {
    private val lines = listOf(
        OcrLine("最近在听", 0, 0, 400, 100),
        OcrLine("糸 - 中島みゆき", 100, 200, 900, 300),
        OcrLine("Night Swim", 100, 400, 700, 500),
        OcrLine("by The Meridians", 100, 520, 700, 580),
    )

    private fun tiles(): List<WordTile> {
        val out = ArrayList<WordTile>()
        var start = 0
        lines.forEachIndexed { i, line ->
            for (m in Regex("[\\p{L}\\p{N}]+").findAll(line.text)) {
                out += WordTile(out.size, m.value, start + m.range.first, start + m.range.last + 1, i)
            }
            start += line.text.length + 1
        }
        return out
    }

    @Test
    fun should_shareTheLineOut_byItsLettersWidths() {
        val first = boxOf(lines[0], 0, 2)
        assertEquals(0f, first.left)
        assertEquals("half of four full-width letters", 200f, first.right, .5f)
        val latin = boxOf(OcrLine("mi", 0, 0, 100, 40), 0, 1)
        assertTrue("an m is wider than an i", latin.width > 60f)
    }

    @Test
    fun should_goDownTheLine_when_itIsWrittenThatWay() {
        val box = boxOf(OcrLine("夜に駆ける", 0, 0, 40, 200), 0, 1)
        assertEquals(40f, box.width)
        assertEquals(40f, box.height, .5f)
    }

    @Test
    fun should_keepWordsApart_when_theyTouch() {
        val touching = OcrLine("晚风电台", 0, 0, 400, 100)
        val spots = wordSpots(listOf(touching), listOf(WordTile(0, "晚风", 0, 2, 0), WordTile(1, "电台", 2, 4, 0)))
        assertTrue(spots[0].box.right < spots[1].box.left)
    }

    @Test
    fun should_findTheWordUnderTheFinger_orTheOneBesideIt() {
        val spots = wordSpots(lines, tiles())
        val swim = spots.first { it.text == "Swim" }
        assertEquals(swim, wordAt(spots, swim.box.center.x, swim.box.center.y, 10f))
        assertEquals(swim, wordAt(spots, swim.box.right + 8f, swim.box.center.y, 10f))
        assertNull(wordAt(spots, 2000f, 2000f, 10f))
    }

    @Test
    fun should_markTheTitleWithItsArtist_when_theyStandTogether() {
        assertEquals(listOf(LineSpan(1, 0, lines[1].text.length)), nameSpans(lines, listOf(1), "糸", "中島みゆき"))
    }

    @Test
    fun should_markTheTitleAlone_when_theArtistIsOnAnotherLine() {
        assertEquals(listOf(LineSpan(2, 0, 10)), nameSpans(lines, listOf(2, 3), "night swim", "The Meridians"))
    }

    @Test
    fun should_markOnlyTheName_when_itIsInASentence() {
        val said = listOf(OcrLine("今天一直在听 Night Swim，停不下来", 0, 0, 900, 50))
        val span = nameSpans(said, listOf(0), "Night Swim", null).single()
        assertEquals("Night Swim", said[0].text.substring(span.start, span.end))
    }

    @Test
    fun should_markTitleAndArtistApart_when_aWordStandsBetween() {
        val said = listOf(OcrLine("听 YOASOBI 的《アイドル！》吧", 0, 0, 900, 50))
        val spans = nameSpans(said, listOf(0), "アイドル", "YOASOBI")
        assertEquals(listOf("YOASOBI", "アイドル！"), spans.map { said[0].text.substring(it.start, it.end) })
    }

    @Test
    fun should_markBothLines_when_aTitleIsBroken() {
        val broken = listOf(OcrLine("さよーなら", 0, 0, 100, 20), OcrLine("またいつか！", 0, 30, 100, 50))
        assertEquals(2, nameSpans(broken, listOf(0, 1), "さよーならまたいつか！", null).size)
    }

    @Test
    fun should_markOnlyTheName_when_itGoesOnInTheNextLine() {
        val broken = listOf(OcrLine("听到水野ハル的《また明日の駅", 0, 0, 900, 50), OcrLine("で》，前奏一出来", 0, 60, 900, 110))
        val spans = nameSpans(broken, listOf(0, 1), "また明日の駅で", null)
        assertEquals(listOf("また明日の駅", "で"), spans.map { broken[it.line].text.substring(it.start, it.end) })
    }

    @Test
    fun should_markBothPlaces_when_thePictureNamesItTwice() {
        val twice = listOf(
            OcrLine("听到水野ハル的《また明日の駅", 0, 0, 900, 50),
            OcrLine("で》，前奏一出来", 0, 60, 900, 110),
            OcrLine("また明日の駅で - 水野ハル", 0, 300, 700, 350),
        )
        fun words(spans: List<LineSpan>) = spans.map { twice[it.line].text.substring(it.start, it.end) }
        assertEquals(listOf("また明日の駅", "で", "また明日の駅で - 水野ハル"), words(nameSpans(twice, listOf(0, 1, 2), "また明日の駅で", "水野ハル")))

        val song = ImageSongUi("k", ImageSongState.Found, "また明日の駅で", "水野ハル", "また明日の駅で", "水野ハル", null, false, listOf(2))
        val both = song.copy(also = listOf(ImagePlace("また明日の駅 で", null, listOf(0, 1), listOf(ImageSpan(0, 8, 14), ImageSpan(1, 0, 1))), ImagePlace("また明日の駅で", null, listOf(2))))
        assertEquals("each word once", listOf("また明日の駅で - 水野ハル", "また明日の駅", "で"), words(spansOf(twice, both)))
        assertEquals("nothing to mark for typed words", 1, spansOf(twice, song.copy(also = listOf(ImagePlace("typed")))).size)
    }

    @Test
    fun should_markTheWholeLine_when_theNameWasReadOtherwise() {
        assertEquals(listOf(LineSpan(3, 0, lines[3].text.length)), nameSpans(lines, listOf(3), "Meridian Song", null))
        assertTrue("nothing to go by", nameSpans(lines, emptyList(), "Nowhere", null).isEmpty())
    }

    @Test
    fun should_takeTheNamesOwnWords() {
        val tiles = tiles()
        val words = tilesIn(lines, tiles, listOf(LineSpan(2, 0, 10)))
        assertEquals(listOf("Night", "Swim"), words.map { i -> tiles.first { it.index == i }.text })
    }
}
