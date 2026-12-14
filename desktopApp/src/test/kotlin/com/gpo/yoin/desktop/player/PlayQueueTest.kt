package com.gpo.yoin.desktop.player

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The queue model's rules, as Android's Media3QueueController applies them. */
class PlayQueueTest {
    private var id = 100L
    private fun t(n: String) = DesktopTrack(n, DesktopSource.SUBSONIC, n, "A", streamUrl = "http://x/$n")
    private fun q(vararg names: String, at: Int = 0) = PlayQueue.of(names.map(::t), at) { id++ }
    private fun added(vararg names: String) = names.map { QueueEntry(id++, t(it), queued = true) }
    private val PlayQueue.names get() = entries.map { it.track.id }

    @Test
    fun playNextGoesRightAfterTheCurrentSongAndTheLastOneAddedPlaysFirst() {
        var p = q("a", "b", "c", at = 0)
        p = p.insert(p.insertionIndex(next = true), added("x"))
        p = p.insert(p.insertionIndex(next = true), added("y"))
        assertEquals(listOf("a", "y", "x", "b", "c"), p.names)
        assertEquals(0, p.index)
    }

    @Test
    fun addToQueueGoesAfterWhatTheUserAddedBeforeTheRest() {
        var p = q("a", "b", "c", at = 0)
        p = p.insert(p.insertionIndex(next = false), added("x"))
        p = p.insert(p.insertionIndex(next = false), added("y"))
        p = p.insert(p.insertionIndex(next = true), added("z"))
        p = p.insert(p.insertionIndex(next = false), added("w"))
        assertEquals(listOf("a", "z", "x", "y", "w", "b", "c"), p.names)
    }

    @Test
    fun addToQueueOnTheLastSongIsTheEnd() {
        val p = q("a", "b", at = 1)
        assertEquals(2, p.insertionIndex(next = false))
        assertEquals(2, p.insertionIndex(next = true))
    }

    @Test
    fun removeKeepsTheCurrentSongAndRefusesIt() {
        val p = q("a", "b", "c", "d", at = 2)
        assertFalse(p.canRemove(2))
        val behind = p.removeAt(0)
        assertEquals(listOf("b", "c", "d"), behind.names)
        assertEquals("c", behind.current?.track?.id)
        val ahead = p.removeAt(3)
        assertEquals(2, ahead.index)
    }

    @Test
    fun moveIsMedia3sMoveMediaItemAmongUpcomingSongs() {
        val p = q("a", "b", "c", "d", "e", at = 1)
        assertEquals(listOf("a", "b", "d", "e", "c"), p.move(2, 4).names)
        assertEquals(listOf("a", "b", "e", "c", "d"), p.move(4, 2).names)
        assertFalse(p.canMove(1, 3), "the current song stays")
        assertFalse(p.canMove(2, 0), "nothing moves behind the current song")
        assertEquals(1, p.move(2, 4).index)
    }

    @Test
    fun clearTakesOnlyTheUserAddedSongsStillToPlay() {
        var p = q("a", "b", "c", at = 1)
        p = p.insert(p.insertionIndex(next = false), added("x", "y"))
        p = p.insert(0, added("old")) // a user-added song behind the current one stays
        assertEquals(listOf(4, 3), p.queuedAfterCurrent())
        p.queuedAfterCurrent().forEach { p = p.removeAt(it) }
        assertEquals(listOf("old", "a", "b", "c"), p.names)
        assertEquals("b", p.current?.track?.id)
    }

    @Test
    fun entryIdsAreStableAndTheSameSongTwiceIsTwoEntries() {
        var p = q("a", "b", at = 0)
        p = p.insert(1, added("b"))
        val ids = p.entries.map { it.id }
        assertEquals(3, ids.toSet().size)
        assertEquals(ids[2], p.move(2, 1).entries[1].id)
    }

    @Test
    fun whileShuffledEditsJoinTheOriginalOrderNextToTheirNeighbour() {
        var p = q("a", "b", "c", "d", at = 1).shuffled(Random(3))
        assertEquals("b", p.current?.track?.id)
        assertEquals(0, p.index)
        assertFalse(p.canMove(1, 2), "no reordering while shuffled (Android)")
        p = p.insert(p.insertionIndex(next = true), added("x"))
        assertEquals("x", p.entries[1].track.id, "Play next plays next, shuffled or not")
        val gone = p.entries[2].track.id
        p = p.removeAt(2)
        val back = p.unshuffled()
        assertNull(back.original)
        assertEquals(listOf("a", "b", "x", "c", "d").filter { it != gone }, back.names)
        assertEquals("b", back.current?.track?.id)
    }

    @Test
    fun shuffleKeepsWhatTheUserQueuedRightAfterTheCurrentSong() {
        // a plays; Play next x, then Add to queue y: Next in queue is x, y.
        var p = q("a", "b", "c", "d", "e", at = 0)
        p = p.insert(p.insertionIndex(next = true), added("x"))
        p = p.insert(p.insertionIndex(next = false), added("y"))
        for (seed in 0 until 20) {
            val s = p.shuffled(Random(seed))
            assertEquals(listOf("a", "x", "y"), s.names.take(3), "seed $seed: the queued songs stay next, in order")
            assertEquals(setOf("b", "c", "d", "e"), s.names.drop(3).toSet())
            assertEquals(listOf("a", "x", "y", "b", "c", "d", "e"), s.unshuffled().names)
        }
        // Songs queued before the current one (already played) are dealt out like the rest.
        val later = p.copy(index = 3).shuffled(Random(1))
        assertEquals("b", later.current?.track?.id)
        assertEquals(6, later.entries.drop(1).size)
    }

    @Test
    fun shuffleStartsWithTheCurrentSongAndUnshuffleRestores() {
        val p = q("a", "b", "c", "d", "e", at = 3)
        val s = p.shuffled(Random(1))
        assertEquals("d", s.entries.first().track.id)
        assertTrue(s.original != null)
        val u = s.copy(index = 2).unshuffled()
        assertEquals(p.names, u.names)
        assertEquals(s.entries[2].id, u.current?.id)
    }
}
