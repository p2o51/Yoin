package com.gpo.yoin.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import java.util.Random

/**
 * Media3's shuffle order, except that a song put in another's place keeps that place in the order too. The player
 * replaces an entry by adding the new one right after it and then taking the old one out; the default order draws the
 * new one a place at random, so replacing the song playing could leave the rest of the queue behind it, never heard.
 */
@UnstableApi
internal class PlaceKeepingShuffleOrder private constructor(
    /** Queue indices in the order they play. */
    private val order: IntArray,
    private val random: Random,
    /** The entries added last, until anything else changes; null: none. */
    private val added: IntRange? = null,
) : ShuffleOrder {

    constructor(random: Random = Random()) : this(IntArray(0), random)

    private val places = IntArray(order.size).also { places -> order.forEachIndexed { place, index -> places[index] = place } }

    override fun getLength(): Int = order.size

    override fun getNextIndex(index: Int): Int = order.getOrElse(places[index] + 1) { NONE }

    override fun getPreviousIndex(index: Int): Int = order.getOrElse(places[index] - 1) { NONE }

    override fun getLastIndex(): Int = order.lastOrNull() ?: NONE

    override fun getFirstIndex(): Int = order.firstOrNull() ?: NONE

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val next = order.mapTo(ArrayList(order.size + insertionCount)) { if (it >= insertionIndex) it + insertionCount else it }
        repeat(insertionCount) { next.add(random.nextInt(next.size + 1), insertionIndex + it) }
        return PlaceKeepingShuffleOrder(next.toIntArray(), random, insertionIndex until insertionIndex + insertionCount)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val count = indexToExclusive - indexFrom
        val removed = indexFrom until indexToExclusive
        // Just added right behind them, as many as leave: the ones that take their places.
        val replaces = added != null && added.first == indexToExclusive && added.count() == count
        val next = when {
            replaces -> order.filterNot { it in added!! }.map { if (it in removed) it + count else it }
            else -> order.filterNot { it in removed }
        }
        return PlaceKeepingShuffleOrder(next.map { if (it >= indexToExclusive) it - count else it }.toIntArray(), random)
    }

    override fun cloneAndClear(): ShuffleOrder = PlaceKeepingShuffleOrder(IntArray(0), random)

    private companion object {
        const val NONE = androidx.media3.common.C.INDEX_UNSET
    }
}
