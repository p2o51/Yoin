package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Focus v15's lyric wrap (the prototype's `buildAtlas` rules). */
class FocusInkTextTest {

    /** 10 dp per character. */
    private val mono = FocusTextMeasure { it.length * 10f }

    @Test
    fun should_reduceOnlyPortraitPhoneType() {
        assertEquals(20.8, focusActiveSize(320f, portraitPhone = true), 0.001)
        assertEquals(18.2, focusActiveSize(320f, true) * FocusInkParams.FsRest / FocusInkParams.FsActive, 0.001)
        assertEquals(22.4, focusActiveSize(320f), 0.001)
        assertEquals(25.6, focusActiveSize(520f), 0.001)
    }

    @Test
    fun should_wrapAtWords_when_theLineHasSpaces() {
        assertEquals(listOf("we let the", "lanterns go"), focusWrap("we let the lanterns go", 110f, mono))
    }

    @Test
    fun should_avoidStrandingAShortFinalWord() {
        assertEquals(listOf("we turn", "the page"), focusWrap("we turn the page", 140f, mono))
    }

    @Test
    fun should_evenEveryRow_when_aThreeRowLineStrandsItsLastWord() {
        // (a 427 dp phone broke it "…past / the cranes and the / sleeping cargo ships": the middle row fell short)
        val rows = focusWrap("I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships", 390f, mono)
        assertEquals(listOf("I watch it drift beyond the", "bridge, past the cranes and", "the sleeping cargo ships"), rows)
    }

    @Test
    fun should_keepTheBreakInsideAWord_when_eveningTheRest() {
        assertEquals(listOf("abcdefghij", "kl mn", "op qr"), focusWrap("abcdefghijkl mn op qr", 100f, mono))
    }

    @Test
    fun should_wrapAtCharacters_when_theLineHasNoSpaces() {
        assertEquals(listOf("把今天折成", "一张薄纸"), focusWrap("把今天折成一张薄纸", 50f, mono))
    }

    @Test
    fun should_avoidStrandingACharacterOrTwo_when_theLineIsChinese() {
        // (a tablet in landscape left "地方" alone on its last row)
        assertEquals(
            listOf("我们把黄昏折成小船，", "顺着河流一直漂到看不见的地方"),
            focusWrap("我们把黄昏折成小船，顺着河流一直漂到看不见的地方", 220f, mono),
        )
        // no comma near the middle: as even as it goes
        assertEquals(listOf("顺着河流一直漂", "到看不见的地方"), focusWrap("顺着河流一直漂到看不见的地方", 120f, mono))
        // three rows stay three, none of them short
        val three = focusWrap("我们把黄昏折成小船顺着河流一直漂到看不见的地方", 110f, mono)
        assertEquals(3, three.size)
        assertTrue("$three", three.all { it.length in 7..8 })
    }

    @Test
    fun should_neverStartARowWithClosingPunctuation() {
        val lines = listOf(
            "慢一点，再慢一点，让这首歌留在桥上。",
            "他说：「灯火一盏一盏熄灭」，只剩下我们！",
            "「夜が明けるまで、ずっと歌っていたい」と、彼女は言った。",
            "ずっとそばにいて、キャンドルのひかりがきえるまで…",
            "我把OK写在窗上（像从前一样），然后say goodbye。",
        )
        for (line in lines) for (chars in 5..24) {
            val rows = focusWrap(line, chars * 10f, mono)
            assertEquals(line.filterNot { it.isWhitespace() }, rows.joinToString("").filterNot { it.isWhitespace() })
            assertTrue("$rows", rows.drop(1).none { it.first() in "，。、！」）…っゃー" })
            assertTrue("$rows", rows.dropLast(1).none { it.last() in "「（" })
            assertTrue("$chars: $rows", rows.all { it.length <= chars })
        }
    }

    @Test
    fun should_evenJapanese_when_itsLastRowIsShort() {
        assertEquals(
            listOf("夜が明けるまで、", "ずっと歌っていたい"),
            focusWrap("夜が明けるまで、ずっと歌っていたい", 150f, mono),
        )
    }

    @Test
    fun should_keepEnglishWordsWhole_when_theyStandAmongChinese() {
        assertEquals(listOf("今晚的harbour", "没有灯也没有人"), focusWrap("今晚的harbour没有灯也没有人", 150f, mono))
        // with spaces, the phrases between them go together
        assertEquals(listOf("晚风 paper", "lanterns 再见"), focusWrap("晚风 paper lanterns 再见", 170f, mono))
    }

    @Test
    fun should_breakAWordWiderThanTheColumn_when_itCannotFit() {
        // the long word fills the row it starts on, then breaks by character
        assertEquals(listOf("ab cd", "efghi", "j"), focusWrap("ab cdefghij", 50f, mono))
    }

    @Test
    fun should_measureTheBlock_when_laidOut() {
        val laid = focusLayoutLines(listOf("one two three", "x"), 80f, 27f, mono)
        assertEquals(2, laid[0].rows.size)
        assertEquals(2 * 27f * FocusInkParams.LineHeight.toFloat(), laid[0].metric.heightDp, 1e-4f)
        assertEquals(1, laid[1].rows.size)
        assertEquals(10f, laid[1].metric.widthDp, 0f)
    }

    @Test
    fun should_holdTheNeighbours_when_choosingAtlasWindows() {
        assertEquals(3..6, focusBoldWindow(4, 20))
        assertEquals(0..2, focusBoldWindow(0, 20))
        assertEquals(IntRange.EMPTY, focusAtlasWindow(emptyList(), 10))
    }
}
