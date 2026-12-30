package com.gpo.yoin.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Test

@UnstableApi
class PlaceKeepingShuffleOrderTest {

    @Test
    fun should_giveTheNewSongTheOldOnesPlace_when_oneIsReplaced() {
        for (seed in 0L until 40L) {
            val order = PlaceKeepingShuffleOrder(Random(seed)).cloneAndInsert(0, 9)
            for (at in 0 until 9) {
                // Added right behind it, then the old one goes: the indices are the same songs' again.
                val replaced = order.cloneAndInsert(at + 1, 1).cloneAndRemove(at, at + 1)
                assertEquals(order.played(), replaced.played())
            }
        }
    }

    @Test
    fun should_keepEverySongOnce_when_theQueueIsEditedOtherwise() {
        val order = PlaceKeepingShuffleOrder(Random(7)).cloneAndInsert(0, 6)
        val rest = order.played().filter { it != 2 }.map { if (it > 2) it - 1 else it }

        assertEquals(rest, order.cloneAndRemove(2, 3).played())
        assertEquals((0..8).toList(), order.cloneAndInsert(3, 3).played().sorted())
        // One added elsewhere isn't what takes the removed one's place.
        assertEquals((0..5).toList(), order.cloneAndInsert(6, 1).cloneAndRemove(0, 1).played().sorted())
        assertEquals(0, order.cloneAndClear().length)
    }

    @Test
    fun should_walkBothWays_when_askedForTheNextAndThePrevious() {
        val order = PlaceKeepingShuffleOrder(Random(3)).cloneAndInsert(0, 5)
        val back = generateSequence(order.lastIndex) { order.getPreviousIndex(it).takeIf { i -> i != C.INDEX_UNSET } }.toList()

        assertEquals(order.played().reversed(), back)
        assertEquals(C.INDEX_UNSET, PlaceKeepingShuffleOrder().firstIndex)
    }

    private fun ShuffleOrder.played(): List<Int> =
        generateSequence(firstIndex.takeIf { it != C.INDEX_UNSET }) { getNextIndex(it).takeIf { i -> i != C.INDEX_UNSET } }.toList()
}
