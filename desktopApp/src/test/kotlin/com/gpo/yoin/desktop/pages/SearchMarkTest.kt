package com.gpo.yoin.desktop.pages

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.gpo.yoin.shared.search.SearchFragment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A memory hit's matched words are marked in the row's own ink (readable on primaryContainer in light and dark). */
class SearchMarkTest {
    @Test
    fun theMatchTakesTheRowsInk_onAFaintMarker() {
        val ink = Color(0xFF21005D)
        val marked = markedFragment(SearchFragment("over the harbour", 9..14), ink)
        val span = marked.spanStyles.single()
        assertEquals(9, span.start)
        assertEquals(15, span.end)
        assertEquals(ink, span.item.color)
        assertEquals(FontWeight.Bold, span.item.fontWeight)
        assertEquals(ink.copy(alpha = MARK_ALPHA), span.item.background)
    }

    @Test
    fun noMatch_noMark() {
        assertTrue(markedFragment(SearchFragment("words", IntRange.EMPTY), Color.Black).spanStyles.isEmpty())
        assertTrue(markedFragment(SearchFragment("words", 3..9), Color.Black).spanStyles.isEmpty(), "a range past the text marks nothing")
    }
}

/** The score and the note's second keep tertiary where it reads on the row, else take the row's ink. */
class SearchFigureTest {
    @Test
    fun tertiaryStaysWhereItReads_elseTheRowsInk() {
        val lightRow = Color(0xFFEADDFF)
        val darkGreen = Color(0xFF386A20)
        val ink = Color(0xFF21005D)
        assertEquals(darkGreen, readableOn(darkGreen, lightRow, ink), "light mode unchanged")
        val paleGreen = Color(0xFFC4EBA5)
        val lilacRow = Color(0xFFCBB6F7)
        assertEquals(ink, readableOn(paleGreen, lilacRow, ink), "a pale tint on a light row gives way to the ink")
        assertTrue(contrast(ink, lilacRow) >= MIN_FIGURE_CONTRAST)
    }
}
