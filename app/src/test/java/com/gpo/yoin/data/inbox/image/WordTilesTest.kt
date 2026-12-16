package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.shared.inbox.image.WordTiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 选词搜索's tiles (YOI-97): the platform's ICU word breaker, line by line, noise left out. */
@RunWith(RobolectricTestRunner::class)
class WordTilesTest {

    @Test
    fun should_splitChineseIntoWords_when_lineIsChinese() {
        val tiles = WordTiles.words("今晚就循环周杰伦的晴天")
        val words = tiles.map { it.text }
        assertTrue(words.toString(), words.size >= 4)
        // Every tile is a piece of the line, in order, with nothing lost but marks.
        assertEquals("今晚就循环周杰伦的晴天", words.joinToString(""))
        assertTrue(words.toString(), words.any { it.length >= 2 })
    }

    @Test
    fun should_splitJapaneseByItsOwnRules_when_lineHasKana() {
        assertEquals(WordTiles.JAPANESE, WordTiles.languageOf("夜に駆ける"))
        assertEquals(WordTiles.CHINESE, WordTiles.languageOf("晴天"))
        val tiles = WordTiles.words("YOASOBIの夜に駆ける")
        assertTrue(tiles.toString(), tiles.any { it.text == "YOASOBI" })
        assertEquals("YOASOBIの夜に駆ける", tiles.joinToString("") { it.text })
    }

    @Test
    fun should_leaveOutMarksAndNoise_when_lineHasCountsAndPunctuation() {
        val tiles = WordTiles.words("《晴天》，好听！\n赞 2.1万\n21:06")
        val words = tiles.map { it.text }
        assertFalse(words.toString(), words.any { it.none(Char::isLetterOrDigit) })
        assertFalse(words.toString(), "2.1" in words || "21:06" in words)
        assertTrue(words.toString(), words.any { "晴天" in it })
        // Lines are kept apart: the second line's tiles say so.
        assertTrue(tiles.all { it.line == 0 || it.line == 1 || it.line == 2 })
    }

    @Test
    fun should_giveEachCharacter_when_oneByOne() {
        val tiles = WordTiles.words("米津玄師 Lemon", characters = true)
        assertEquals(listOf("米", "津", "玄", "師", "Lemon"), tiles.map { it.text })
        assertEquals((0 until 5).toList(), tiles.map { it.index })
    }

    @Test
    fun should_joinNeighboursAsWritten_when_tilesPicked() {
        val text = "米津玄師 Lemon\nさよーなら\nまたいつか"
        val tiles = WordTiles.words(text, characters = true)
        // Neighbouring CJK characters join with nothing between them.
        assertEquals("米津玄師", WordTiles.join(text, tiles, WordTiles.range(0, 3)))
        // A space where the text had one.
        assertEquals("米津玄師 Lemon", WordTiles.join(text, tiles, WordTiles.range(0, 4)))
        // Across a line break, Japanese joins straight on (a title split over two lines comes back whole).
        val last = tiles.last().index
        val sayonara = tiles.first { it.text == "さ" }.index
        assertEquals("さよーならまたいつか", WordTiles.join(text, tiles, WordTiles.range(sayonara, last)))
        // Tiles apart get a space.
        assertEquals("米 Lemon", WordTiles.join(text, tiles, setOf(0, 4)))
    }

    @Test
    fun should_coverEitherDirection_when_rangeDragged() {
        assertEquals(setOf(2, 3, 4), WordTiles.range(4, 2))
        assertEquals(setOf(3), WordTiles.range(3, 3))
    }
}
