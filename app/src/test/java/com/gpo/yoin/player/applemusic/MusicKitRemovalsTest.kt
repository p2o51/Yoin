package com.gpo.yoin.player.applemusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #727: a song taken out of the queue came back after 2 s when MusicKit reported the removal later than that. */
class MusicKitRemovalsTest {
    private val removals = MusicKitRemovals<String>()

    @Test
    fun should_stayOut_when_musicKitAnswersLate() {
        removals.ask(queueId = 7, item = "Cove", nowMs = 0)
        // Its own queue still lists it: right after the call, past the sheet's 2 s, and later still.
        listOf(0L, 2_100L, 6_000L).forEach { now ->
            assertEquals(emptyList<String>(), removals.observe(currentId = 5, upcomingIds = listOf(6, 7, 8), nowMs = now))
            assertTrue("$now", removals.hides(7))
        }
        // Answered: nothing is left to hide, and nothing comes back.
        assertEquals(emptyList<String>(), removals.observe(currentId = 5, upcomingIds = listOf(6, 8), nowMs = 6_100))
        assertFalse(removals.hides(7))
    }

    @Test
    fun should_comeBackOnce_when_musicKitNeverTakesItOut() {
        removals.ask(queueId = 7, item = "Cove", nowMs = 0)
        val kept = removals.observe(currentId = 5, upcomingIds = listOf(6, 7), nowMs = MUSICKIT_REMOVAL_ANSWER_MS)
        assertEquals(listOf("Cove"), kept)
        assertFalse(removals.hides(7))
        assertEquals(emptyList<String>(), removals.observe(currentId = 5, upcomingIds = listOf(6, 7), nowMs = 20_000))
    }

    @Test
    fun should_showIt_when_itStartedPlayingFirst() {
        removals.ask(queueId = 6, item = "Bell", nowMs = 0)
        assertEquals(listOf("Bell"), removals.observe(currentId = 6, upcomingIds = listOf(7), nowMs = 100))
        assertFalse(removals.hides(6))
    }

    @Test
    fun should_answerEachOnItsOwn_when_severalGo() {
        removals.ask(queueId = 6, item = "Bell", nowMs = 0)
        removals.ask(queueId = 8, item = "Dune", nowMs = 0)
        removals.observe(currentId = 5, upcomingIds = listOf(7, 8), nowMs = 3_000)
        assertFalse(removals.hides(6))
        assertTrue(removals.hides(8))
    }

    @Test
    fun should_forgetThem_when_theQueueIsReplaced() {
        removals.ask(queueId = 6, item = "Bell", nowMs = 0)
        removals.clear()
        assertFalse(removals.hides(6))
        assertEquals(emptyList<String>(), removals.observe(currentId = 5, upcomingIds = listOf(6), nowMs = 60_000))
    }
}
