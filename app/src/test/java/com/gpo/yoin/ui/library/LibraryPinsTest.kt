package com.gpo.yoin.ui.library

import com.gpo.yoin.ui.component.FastScrollSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Pinned first in the order pinned, the rest as they were, and the fast scroller's sections past them (YOI-162). */
class LibraryPinsTest {

    @Test
    fun should_putThePinnedFirstInTheOrderPinned_when_theListHasThem() {
        assertEquals(listOf("d", "b", "a", "c", "e"), LibraryPins(listOf("d", "b")).first(LETTERS) { it })
    }

    @Test
    fun should_leaveTheListAlone_when_nothingPinnedIsInIt() {
        assertSame(LETTERS, LibraryPins.None.first(LETTERS) { it })
        assertSame(LETTERS, LibraryPins(listOf("gone")).first(LETTERS) { it })
    }

    @Test
    fun should_skipAPinWhoseItemIsGone_when_othersArePinned() {
        assertEquals(listOf("e", "a", "b", "c", "d"), LibraryPins(listOf("gone", "e")).first(LETTERS) { it })
    }

    @Test
    fun should_startTheSectionsPastThePinned_when_theSortHasSections() {
        val sorted = LibraryPins(listOf("d", "b")).pinnedFirst(LETTERS, { it }) { rest ->
            assertEquals(listOf("a", "c", "e"), rest)
            LibraryIndex.Sorted(rest, rest.mapIndexed { index, letter -> FastScrollSection(letter.uppercase(), index) })
        }

        assertEquals(listOf("d", "b", "a", "c", "e"), sorted.items)
        assertEquals(
            listOf(
                FastScrollSection(RecentsLabel.Pinned.key, 0),
                FastScrollSection("A", 2),
                FastScrollSection("C", 3),
                FastScrollSection("E", 4),
            ),
            sorted.sections,
        )
    }

    @Test
    fun should_addNoSection_when_theSortHasNoneOrNothingIsPinned() {
        val bare = LibraryPins(listOf("d")).pinnedFirst(LETTERS, { it }) { LibraryIndex.Sorted(it, emptyList()) }
        assertEquals(emptyList<FastScrollSection>(), bare.sections)

        val sections = listOf(FastScrollSection("A", 0))
        val unpinned = LibraryPins.None.pinnedFirst(LETTERS, { it }) { LibraryIndex.Sorted(it, sections) }
        assertEquals(sections, unpinned.sections)
    }

    private companion object {
        val LETTERS = listOf("a", "b", "c", "d", "e")
    }
}
