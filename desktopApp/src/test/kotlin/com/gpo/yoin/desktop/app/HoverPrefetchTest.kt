package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class HoverPrefetchTest {
    private fun album(id: String) = LibraryItem(id, ItemKind.ALBUM, DesktopSource.SUBSONIC, "Album $id")

    private class Harness(val scope: TestScope, lastScrollAt: () -> Long = { -10_000L }, val gate: CompletableDeferred<Unit>? = null) {
        val read = mutableListOf<String>()
        val kept = mutableSetOf<String>()
        var inFlight = 0
        var maxInFlight = 0
        val prefetch = HoverPrefetch(
            scope.backgroundScope,
            wanted = { it.kind != ItemKind.SONG && it.id !in kept },
            prefetch = { item ->
                read += item.id
                inFlight++
                maxInFlight = maxOf(maxInFlight, inFlight)
                gate?.await()
                inFlight--
                kept += item.id
            },
            lastScrollAt = lastScrollAt,
            clock = { scope.testScheduler.currentTime },
        )
    }

    @Test
    fun aRestOfTheDwellReadsThePage() = runTest {
        val h = Harness(this)
        h.prefetch.enter(album("1"))
        advanceTimeBy(HoverPrefetch.DWELL_MS - 1)
        runCurrent()
        assertEquals(emptyList(), h.read, "not before the dwell")
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("1"), h.read)
    }

    @Test
    fun passingOverAnItemReadsNothing() = runTest {
        val h = Harness(this)
        // The pointer sweeps across a row of cards, 40 ms on each.
        for (id in listOf("1", "2", "3", "4", "5")) {
            h.prefetch.enter(album(id))
            advanceTimeBy(40)
            h.prefetch.exit(album(id))
        }
        settle()
        assertEquals(emptyList(), h.read)
        assertEquals(0, h.prefetch.pendingCount)
    }

    @Test
    fun noReadWhileScrollingThenOneWhenItStops() = runTest {
        var lastScroll = 0L
        val h = Harness(this, lastScrollAt = { lastScroll })
        h.prefetch.enter(album("1"))
        // The wheel keeps turning for 400 ms with the pointer resting on the card.
        repeat(10) {
            lastScroll = testScheduler.currentTime
            advanceTimeBy(40)
            runCurrent()
        }
        assertEquals(emptyList(), h.read, "held while scrolling")
        advanceTimeBy(HoverPrefetch.SCROLL_QUIET_MS + 1)
        runCurrent()
        assertEquals(listOf("1"), h.read, "read once scrolling has been quiet")
    }

    @Test
    fun scrollingAnItemOutFromUnderThePointerCancelsIt() = runTest {
        var lastScroll = 0L
        val h = Harness(this, lastScrollAt = { lastScroll })
        // Rows slide under a still pointer: each is entered and left while the wheel turns.
        for (id in (1..12).map { "$it" }) {
            lastScroll = testScheduler.currentTime
            h.prefetch.enter(album(id))
            advanceTimeBy(60)
            h.prefetch.exit(album(id))
        }
        settle()
        assertEquals(emptyList(), h.read, "no storm while scrolling")
    }

    @Test
    fun atMostTwoReadsAtATime() = runTest {
        val gate = CompletableDeferred<Unit>()
        val h = Harness(this, gate = gate)
        // Rest on five cards in turn (each long enough), without leaving them: reads queue for a slot.
        for (id in listOf("1", "2", "3", "4", "5")) {
            h.prefetch.enter(album(id))
            advanceTimeBy(HoverPrefetch.DWELL_MS + 10)
            runCurrent()
        }
        assertEquals(HoverPrefetch.MAX_CONCURRENT, h.maxInFlight)
        assertEquals(listOf("1", "2"), h.read)
        gate.complete(Unit)
        settle()
        assertEquals(HoverPrefetch.MAX_CONCURRENT, h.maxInFlight)
        assertEquals(listOf("1", "2", "3", "4", "5"), h.read)
    }

    @Test
    fun leavingWhileQueuedForASlotCancelsTheRead() = runTest {
        val gate = CompletableDeferred<Unit>()
        val h = Harness(this, gate = gate)
        for (id in listOf("1", "2", "3")) {
            h.prefetch.enter(album(id))
            advanceTimeBy(HoverPrefetch.DWELL_MS + 10)
            runCurrent()
        }
        h.prefetch.exit(album("3")) // queued behind 1 and 2
        h.prefetch.exit(album("1")) // on the wire: it finishes into the cache
        gate.complete(Unit)
        settle()
        assertEquals(listOf("1", "2"), h.read)
        assertEquals(setOf("1", "2"), h.kept)
    }

    @Test
    fun theBudgetCapsReadsPerWindow() = runTest {
        val h = Harness(this)
        for (i in 1..(HoverPrefetch.BUDGET + 4)) {
            h.prefetch.enter(album("$i"))
            advanceTimeBy(HoverPrefetch.DWELL_MS + 10)
            runCurrent()
            h.prefetch.exit(album("$i"))
        }
        assertEquals(HoverPrefetch.BUDGET, h.read.size, "no more than the budget in one window")
        advanceTimeBy(HoverPrefetch.BUDGET_WINDOW_MS)
        h.prefetch.enter(album("late"))
        advanceTimeBy(HoverPrefetch.DWELL_MS + 10)
        runCurrent()
        assertEquals("late", h.read.last(), "the budget refills")
    }

    @Test
    fun keptPagesAndSongsAreNeverRead() = runTest {
        val h = Harness(this)
        h.kept += "1"
        h.prefetch.enter(album("1"))
        h.prefetch.enter(album("2").copy(kind = ItemKind.SONG))
        settle()
        assertEquals(emptyList(), h.read)
        assertEquals(0, h.prefetch.startedCount)
    }

    @Test
    fun enteringTheSameItemAgainRestartsTheDwell() = runTest {
        val h = Harness(this)
        h.prefetch.enter(album("1"))
        advanceTimeBy(100)
        h.prefetch.exit(album("1"))
        h.prefetch.enter(album("1"))
        advanceTimeBy(100)
        runCurrent()
        assertEquals(emptyList(), h.read)
        advanceTimeBy(60)
        runCurrent()
        assertEquals(listOf("1"), h.read)
    }

    /** Runs everything due, background work included (advanceUntilIdle stops at foreground idleness). */
    private fun TestScope.settle() {
        repeat(20) {
            advanceTimeBy(1_000)
            runCurrent()
        }
    }
}
