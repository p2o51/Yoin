package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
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
