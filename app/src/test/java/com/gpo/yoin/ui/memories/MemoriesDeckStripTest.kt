package com.gpo.yoin.ui.memories

import androidx.compose.animation.core.spring
import androidx.compose.runtime.BroadcastFrameClock
import com.gpo.yoin.ui.memories.MemoryDeckDirection.Backward
import com.gpo.yoin.ui.memories.MemoryDeckDirection.Forward
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoriesDeckStripTest {
    /**
     * A frame moves the slide first, then composes, and only then runs what waited for the slide's end: a deck
     * dealt in the last frame is on the strip before the old slide tidies up.
     */
    @Test
    fun should_keepTheDealtDeck_when_theSlideBeforeEndsInTheSameFrame() = runTest {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(coroutineContext + Job(coroutineContext[Job]) + clock)
        var now = 0L
        fun send() {
            now += FrameNanos
            clock.sendFrame(now)
        }
        var endedInThatFrame = 0
        for (frames in 1..60) {
            val strip = MemoriesDeckStrip(deck(1, Forward))
            strip.show(deck(2, Forward))
            val first = scope.launch { strip.settle(1f, Spec) }
            runCurrent()
            repeat(frames - 1) {
                send()
                runCurrent()
            }
            val sliding = first.isActive

            send()
            strip.show(deck(3, Backward))
            runCurrent()
            if (sliding && !first.isActive) endedInThatFrame++
            assertEquals("dealt $frames frames in", 3, strip.lead.content.deckRevision)

            scope.launch { strip.settle(strip.lead.slot, Spec) }
            runCurrent()
            repeat(80) {
                send()
                runCurrent()
            }
            assertEquals("dealt $frames frames in", listOf(3), strip.panes.map { it.content.deckRevision })
            assertEquals(0f, strip.offset(strip.lead.slot), 1e-3f)
        }
        assertTrue("one of them met the last frame", endedInThatFrame > 0)
        scope.cancel()
    }

    /** The arriving deck's first frames, a whole page laid out, come late: the slide goes on by a frame's worth. */
    @Test
    fun should_moveOnByOneFrame_when_aFrameOfTheSlideComesLate() = runTest {
        fun slide(late: Boolean): List<Float> {
            val clock = BroadcastFrameClock()
            val scope = CoroutineScope(coroutineContext + Job(coroutineContext[Job]) + clock)
            val strip = MemoriesDeckStrip(deck(1, Forward))
            strip.show(deck(2, Forward))
            scope.launch { strip.settle(1f, Spec) }
            var now = 0L
            val seen = List(10) {
                runCurrent()
                now += if (late && it in 1..2) 120_000_000L else FrameNanos
                clock.sendFrame(now)
                strip.offset(1f)
            }
            scope.cancel()
            return seen.zipWithNext { a, b -> a - b }
        }
        val onTime = slide(late = false).max()
        val late = slide(late = true)
        assertTrue("no leap: $late, on time $onTime", late.max() <= onTime * 1.1f)
    }

    private fun deck(revision: Int, direction: MemoryDeckDirection) =
        MemoriesUiState.Content(memories = emptyList(), deckRevision = revision, deckDirection = direction)

    private companion object {
        const val FrameNanos = 16_000_000L
        val Spec = spring<Float>(dampingRatio = 0.9f, stiffness = 700f)
    }
}
