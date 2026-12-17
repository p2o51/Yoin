package com.gpo.yoin.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

/** YOI-97: the All page's Inbox section packs a picture found by its words as a 1×2, anything else as one cell. */
class InboxSearchTilesTest {

    @Test
    fun should_packOneCellTilesInOrder_fillingEachRow() {
        assertEquals(listOf(listOf(0, 1, 2), listOf(3)), packInboxTiles(List(4) { false }, columns = 3))
    }

    @Test
    fun should_startTheNextRow_when_aWideTileDoesntFit() {
        // 1 + 1, then the 1×2 can't fit in the last cell of three: it opens the next row.
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3)),
            packInboxTiles(listOf(false, false, true, false), columns = 3),
        )
    }

    @Test
    fun should_giveAWideTileOneCell_when_theGridIsOneColumn() {
        assertEquals(listOf(listOf(0), listOf(1)), packInboxTiles(listOf(true, false), columns = 1))
    }

    @Test
    fun should_packNothing_when_nothingWasFound() {
        assertEquals(emptyList<List<Int>>(), packInboxTiles(emptyList(), columns = 4))
    }
}
