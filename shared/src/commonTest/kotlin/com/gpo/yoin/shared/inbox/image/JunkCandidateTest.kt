package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Junk the rules read off pictures that hold no song (YOI-97): a photo of a keyboard gave "qhe". Keys, rows of keys and
 * vowel-less scraps are dropped; one Latin word with no artist is kept only once a search finds it.
 */
class JunkCandidateTest {

    /** Lines read off a photo, top to bottom; [big] lines are drawn twice as tall (the layout rule's titles). */
    private fun photo(vararg text: String, big: Set<Int> = emptySet()): OcrText {
        var top = 100
        return OcrText(
            text.mapIndexed { i, t ->
                val h = if (i in big) 80 else 40
                OcrLine(t, 40, top, 1000, top + h).also { top += h + 20 }
            },
        )
    }

    private fun titles(text: OcrText) = RuleSongExtractor.extract(text).map { it.title }

    @Test
    fun should_readNothing_fromAPhotoOfAKeyboard() {
        val keyboard = photo(
            "q w e r t y u i o p",
            "a s d f g h j k l",
            "z x c v b n m",
            "QWERTYUIOP",
            "qhe",
            "asdf - hjkl",
            "123 空格 发送",
            big = setOf(4),
        )
        assertEquals(emptyList(), titles(keyboard))
    }

    @Test
    fun should_keepRealNames_besideTheJunk() {
        val post = photo(
            "qhe",
            "Lemon - 米津玄師",
            "《晴天》",
            "MGMT - Kids",
            "xkcd",
        )
        val read = RuleSongExtractor.extract(post).map { it.title to it.artist }
        assertTrue("Lemon" to "米津玄師" in read, read.toString())
        assertTrue("晴天" to null in read, read.toString())
        assertTrue("MGMT" to "Kids" in read, read.toString())
        assertTrue(read.none { it.first == "qhe" || it.first == "xkcd" }, read.toString())
    }

    @Test
    fun should_tellJunkFromNames() {
        listOf("qhe", "qwrt", "asdf", "Zxcv", "q w e", "hjkl", "xkcd", "QWERTY").forEach {
            assertTrue(ImageNoise.isJunk(it), it)
        }
        listOf("Lemon", "MGMT", "BTS", "Qué", "Iraq", "Rhythm", "Up", "晴天", "Bohemian Rhapsody", "M.I.A.", "Qatar").forEach {
            assertFalse(ImageNoise.isJunk(it), it)
        }
    }

    @Test
    fun should_showAWeakNameOnlyOnceASearchFindsIt() {
        val judge = ImageSongJudge()
        val word = SongCandidate("Lemon", null, CandidateRule.Bracketed)
        val big = SongCandidate("Midnight Drive", null, CandidateRule.Layout)
        val named = SongCandidate("Lemon", "米津玄師", CandidateRule.Dash)
        val labeled = SongCandidate("Up", null, CandidateRule.Labeled)
        val han = SongCandidate("晴天", null, CandidateRule.Bracketed)
        assertTrue(word.weak && big.weak)
        assertFalse(named.weak || labeled.weak || han.weak)
        assertFalse(judge.keeps(word, ImageVerdict.NotFound))
        assertFalse(judge.keeps(big, null))
        assertTrue(judge.keeps(word, ImageVerdict.Found))
        assertTrue(judge.keeps(big, ImageVerdict.Review))
        assertTrue(judge.keeps(named, ImageVerdict.NotFound))
        assertTrue(judge.keeps(han, ImageVerdict.NotFound))
    }

    @Test
    fun should_treatHangulGluedToDigitsOrSymbolsAsJunk_unlessASearchFindsIt() {
        // A Korean recognizer's go at "在晴天 - 周杰伦".
        val garbled = RuleSongExtractor.extract(photo("1커 - 몸☆1"))
        assertTrue(garbled.isNotEmpty() && garbled.all { it.weak }, garbled.toString())
        val judge = ImageSongJudge()
        assertFalse(garbled.any { judge.keeps(it, ImageVerdict.NotFound) })
        assertTrue(garbled.all { judge.keeps(it, ImageVerdict.Found) })
        listOf("1커", "몸☆1", "커2", "사|랑").forEach { assertTrue(ImageNoise.isGarbledHangul(it), it) }
        listOf("봄날", "빌려온 고양이", "3월", "2002년", "아이유 (IU)", "Love, 봄!", "晴天", "Lemon").forEach {
            assertFalse(ImageNoise.isGarbledHangul(it), it)
        }
        // A real Korean name with an artist stays strong.
        assertFalse(SongCandidate("봄날", "방탄소년단", CandidateRule.Dash).weak)
        assertTrue(SongCandidate("晴天", "몸☆1", CandidateRule.Dash).weak)
    }
}
