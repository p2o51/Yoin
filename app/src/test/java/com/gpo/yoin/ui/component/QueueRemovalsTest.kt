package com.gpo.yoin.ui.component

import androidx.compose.animation.core.snap
import androidx.compose.runtime.MonotonicFrameClock
import com.gpo.yoin.ui.nowplaying.QueueItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue may move while a removed row folds: what goes to the player is that entry, where it is by then. */
class QueueRemovalsTest {

    /** A frame every 16 ms of the test's virtual time, for the swipe's animations. */
    private object Frames : MonotonicFrameClock {
        private var nanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16)
            nanos += 16_000_000L
            return onFrame(nanos)
        }
    }

    private val removed = mutableListOf<Pair<Int, String>>()
    private val removals = QueueRemovals()

    private fun row(index: Int, entry: String, song: String = "s-$entry") =
        QueueRow(index, QueueItem(songId = song, title = song, artist = "A", coverArtUrl = null, entryId = entry))

    /** [row] let go past the line: it slides, folds, and asks for its removal. */
    private fun TestScope.swipeAway(row: QueueRow, held: () -> Boolean = { false }) = launch(Frames) {
        val swipe = removals[row.item].apply { widthPx = 1_000f }
        swipe.commit(-1, snap(), snap()) {
            launch {
                removals.finish(row.item, held, snap()) { index, item -> removed += index to item.entryId }
            }
        }
    }

    @Test
    fun should_sendTheCurrentIndex_when_theQueueMovedDuringTheFold() = runTest {
        val gone = row(4, "d")
        removals.update(listOf(row(2, "b"), row(3, "c"), gone))
        swipeAway(gone)
        runCurrent()
        assertTrue(removals.leaving(gone.item))
        assertEquals(emptyList<Pair<Int, String>>(), removed)

        // Mid-fold a song is put next, and everything after it moves on by one.
        removals.update(listOf(row(2, "new"), row(3, "b"), row(4, "c"), row(5, "d")))
        advanceTimeBy(1_000)

        assertEquals(listOf(5 to "d"), removed)
    }

    @Test
    fun should_removeNothing_when_theSongStartedPlayingDuringTheFold() = runTest {
        val gone = row(1, "b")
        removals.update(listOf(gone, row(2, "c")))
        swipeAway(gone)
        runCurrent()

        // b plays now: it isn't among what is still to play, and c is not the one to go.
        removals.update(listOf(row(2, "c")))
        advanceTimeBy(5_000)

        assertEquals(emptyList<Pair<Int, String>>(), removed)
    }

    @Test
    fun should_removeTheSwipedOne_when_theSameSongIsQueuedTwice() = runTest {
        val first = row(1, "e1", song = "same")
        val second = row(3, "e2", song = "same")
        removals.update(listOf(first, row(2, "b"), second))
        swipeAway(second)
        advanceTimeBy(1_000)

        assertEquals(listOf(3 to "e2"), removed)
        assertFalse(removals.leaving(first.item))
    }

    @Test
    fun should_removeNeitherTheNeighbour_when_entriesAreKnownByPlaceAlone() = runTest {
        // No ids of their own: "i2" is whatever plays third.
        val gone = row(2, "i2", song = "b")
        removals.update(listOf(row(1, "i1", song = "a"), gone, row(3, "i3", song = "c")))
        swipeAway(gone)
        runCurrent()

        removals.update(listOf(row(1, "i1", song = "b"), row(2, "i2", song = "c")))
        advanceTimeBy(5_000)

        assertEquals(emptyList<Pair<Int, String>>(), removed)
        // And the song that took its place shows as any other.
        assertFalse(removals.leaving(row(2, "i2", song = "c").item))
    }

    @Test
    fun should_bringTheRowBackAtRest_when_thePlayerKeepsIt() = runTest {
        val gone = row(1, "b")
        removals.update(listOf(gone))
        swipeAway(gone)
        advanceTimeBy(1_000)
        assertEquals(listOf(1 to "b"), removed)
        assertTrue(removals.leaving(gone.item))

        advanceTimeBy(QueueRemovalAnswerMs + 500)

        val swipe = removals[gone.item]
        assertFalse(removals.leaving(gone.item))
        assertEquals(0f, swipe.offset.value)
        assertEquals(0f, swipe.collapse.value)
        // Asked again, it goes again.
        swipeAway(gone)
        advanceTimeBy(1_000)
        assertEquals(listOf(1 to "b", 1 to "b"), removed)
    }

    @Test
    fun should_stayFolded_when_aLateListStillHasTheRow() = runTest {
        val gone = row(1, "b")
        removals.update(listOf(gone, row(2, "c")))
        swipeAway(gone)
        advanceTimeBy(1_000)

        // Out, back in (MusicKit's own queue catching up), out for good: the row never blinks.
        removals.update(listOf(row(1, "c")))
        removals.update(listOf(gone, row(2, "c")))
        assertTrue(removals.leaving(gone.item))
        removals.update(listOf(row(1, "c")))
        advanceTimeBy(5_000)

        assertEquals(1, removed.size)
        assertFalse(removals.leaving(gone.item))
    }

    @Test
    fun should_removeBoth_when_twoRowsGoOneAfterTheOther() = runTest {
        val b = row(1, "b")
        val d = row(3, "d")
        removals.update(listOf(b, row(2, "c"), d))
        swipeAway(b)
        advanceTimeBy(100)
        swipeAway(d)
        advanceTimeBy(60)
        assertEquals(listOf(1 to "b"), removed)
        removals.update(listOf(row(1, "c"), row(2, "d")))
        advanceTimeBy(1_000)

        assertEquals(listOf(1 to "b", 2 to "d"), removed)
    }

    @Test
    fun should_waitForTheHeldRow_beforeTheListChangesUnderIt() = runTest {
        val gone = row(1, "b")
        val held = androidx.compose.runtime.mutableStateOf(true)
        removals.update(listOf(gone, row(2, "c")))
        swipeAway(gone) { held.value }
        advanceTimeBy(1_000)
        assertEquals(emptyList<Pair<Int, String>>(), removed)

        held.value = false
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        runCurrent()

        assertEquals(listOf(1 to "b"), removed)
    }

    @Test
    fun should_sendWhatStillFolds_once_when_theSheetCloses() = runTest {
        val b = row(1, "b")
        val d = row(3, "d")
        removals.update(listOf(b, row(2, "c"), d))
        val slides = listOf(swipeAway(b), swipeAway(d))
        runCurrent()

        val remove = { index: Int, item: QueueItem -> removed += index to item.entryId }
        removals.flush(remove)
        slides.forEach { it.cancel() }
        removals.flush(remove)

        // From the end: removing d first leaves b's index as it was.
        assertEquals(listOf(3 to "d", 1 to "b"), removed)
    }

    @Test
    fun should_countOnlyRowsWithHeight_when_aHeldRowPassesAFoldedOne() {
        val gone = setOf(3)
        val slot = { from: Int, steps: Int -> queueDropSlot(from, steps, last = 5) { it in gone } }

        assertEquals(1, slot(1, 0))
        assertEquals(2, slot(1, 1))
        assertEquals(4, slot(1, 2))
        assertEquals(2, slot(4, -1))
        assertEquals(5, slot(1, 9))
        assertEquals(0, slot(4, -9))
    }
}
