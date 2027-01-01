package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.pages.BoardRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YOI-250's measures as numbers, for the HarmonyOS twin to be held to the same. */
class RoomsAndFocusRulesTest {
    @Test
    fun keysBelongToTheEdgeThePointerIsAt() {
        assertEquals(FocusEdges.Edge.TOP, FocusEdges.at(0f, 900f))
        assertEquals(FocusEdges.Edge.TOP, FocusEdges.at(68f, 900f))
        assertNull(FocusEdges.at(69f, 900f))
        assertNull(FocusEdges.at(811f, 900f))
        assertEquals(FocusEdges.Edge.BOTTOM, FocusEdges.at(812f, 900f))
        assertEquals(3_000L, FocusEdges.STAY_MS)
    }

    @Test
    fun titleAndArtistShareALineOnlyWhenBothAreWhole() {
        assertTrue(FocusTitleRule.oneLine(200f, 80f, 300f))
        assertFalse(FocusTitleRule.oneLine(200f, 80.5f, 300f))
        assertTrue(FocusTitleRule.height(true) < FocusTitleRule.height(false))
    }

    @Test
    fun theBoardLeavesOutWhatThePageShows() {
        assertEquals(BoardRule(cover = false, review = false, released = false), BoardRule.of(1_000f, beside = true, reviewed = true, reviewCut = false))
        assertEquals(BoardRule(cover = false, review = true, released = true), BoardRule.of(720f, beside = false, reviewed = true, reviewCut = true))
        assertEquals(BoardRule(cover = true, review = false, released = true), BoardRule.of(719f, beside = false, reviewed = false, reviewCut = true))
    }

    @Test
    fun theTopRowsFanShowsEachCoverOnce() {
        assertEquals(listOf("a", "b", "c"), MemoriesStack.covers(listOf("a", null, "a", "b", "c", "d")))
        assertEquals(emptyList(), MemoriesStack.covers(listOf(null)))
        assertEquals(0f, MemoriesStack.lean(0))
    }

    @Test
    fun theSungLineStandsOnItsSeatWhateverItsRowIs() {
        // Words 40 tall with 10 above them: their middle is 30 down the row, and stays there when a translation opens below.
        assertEquals(30, LyricsSeatRule.scrollOffset(half = 30f, off = 0f))
        assertEquals(-70, LyricsSeatRule.scrollOffset(half = 30f, off = 100f))
        assertEquals(0, LyricsSeatRule.roomHeight(48, 0f, 1f))
        assertEquals(24, LyricsSeatRule.roomHeight(48, 0.5f, 1f))
        assertEquals(48, LyricsSeatRule.roomHeight(48, 1.02f, 1f), "never over its own height")
        assertEquals(0f, LyricsSeatRule.ink(LyricsSeatRule.INK_FROM))
        assertEquals(1f, LyricsSeatRule.ink(1f))
        // (line, top, height) against the seat at 0: the row that covers it, else the nearest.
        assertEquals(5, LyricsSeatRule.heldRow(listOf(Triple(4, -90, 60), Triple(5, -30, 60), Triple(6, 30, 60))))
        assertEquals(1, LyricsSeatRule.heldRow(listOf(Triple(1, 20, 60), Triple(2, 80, 60))))
        assertNull(LyricsSeatRule.heldRow(emptyList()))
    }
}
