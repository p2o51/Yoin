package com.gpo.yoin.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The grid ↔ list morph's labels never cross mid-way: they leave early and come back late. */
class LibraryMorphTextTest {

    private val steps = (0..100).map { it / 100f }

    @Test
    fun should_showEachLayoutsLabelsWhole_when_atRest() {
        assertEquals(1f, titleAlpha(0f), 0f)
        assertEquals(1f, titleAlpha(1f), 0f)
        assertEquals(1f, gridOnlyAlpha(0f), 0f)
        assertEquals(0f, listOnlyAlpha(0f), 0f)
        assertEquals(0f, gridOnlyAlpha(1f), 0f)
        assertEquals(1f, listOnlyAlpha(1f), 0f)
    }

    @Test
    fun should_hideEveryLabel_when_theCellsAreMidWay() {
        steps.filter { it in 0.3f..0.7f }.forEach { p ->
            assertEquals("title at $p", 0f, titleAlpha(p), 0f)
            assertEquals("grid subtitle at $p", 0f, gridOnlyAlpha(p), 0f)
            assertEquals("list subtitle at $p", 0f, listOnlyAlpha(p), 0f)
        }
    }

    @Test
    fun should_neverShowBothSubtitles_when_morphingEitherWay() {
        (steps + listOf(-0.1f, 1.1f)).forEach { p ->
            assertTrue("both subtitles at $p", gridOnlyAlpha(p) == 0f || listOnlyAlpha(p) == 0f)
        }
    }

    @Test
    fun should_keepTheWordsAway_when_aCellIsStillWiderThanItsPlace() {
        assertEquals(0f, shrinkingWordsAlpha(shown = 300, own = 116), 0f)
        assertEquals(0f, shrinkingWordsAlpha(shown = 132, own = 116), 0f)
        assertEquals(0.5f, shrinkingWordsAlpha(shown = 107, own = 100), 0.1f)
        assertEquals(1f, shrinkingWordsAlpha(shown = 116, own = 116), 0f)
        assertEquals("growing", 1f, shrinkingWordsAlpha(shown = 80, own = 116), 0f)
    }

    @Test
    fun should_leaveTheGridSooner_thanTheList() {
        assertEquals(0f, titleAlpha(0.15f), 0f)
        assertEquals(0f, gridOnlyAlpha(0.15f), 0f)
        assertTrue(titleAlpha(0.85f) > 0f)
    }

    @Test
    fun should_tellACellTakenInAhead_from_theNextPage() {
        val (one, two) = LibraryFavoritesSection.entries.take(2).map { LibraryCell.Section(it) }
        val seen = SeenCells()
        val head = LibraryCell.Head
        assertFalse("the first cells to load", seen.takesInAhead(listOf(head, one)))
        assertFalse("the next page", seen.takesInAhead(listOf(head, one, two)))
        assertFalse("one goes", seen.takesInAhead(listOf(head, two)))
        val back = listOf(head, one, two)
        assertTrue("one comes in ahead", seen.takesInAhead(back))
        assertFalse("the same list again", seen.takesInAhead(back))
        assertEquals(1, seen.moves)
    }
}
