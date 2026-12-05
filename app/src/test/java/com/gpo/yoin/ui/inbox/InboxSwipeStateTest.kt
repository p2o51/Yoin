package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.snap
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class InboxSwipeStateTest {

    /** A frame every 16 ms of the test's virtual time, for the swipe's animations. */
    private object Frames : MonotonicFrameClock {
        private var nanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16)
            nanos += 16_000_000L
            return onFrame(nanos)
        }
    }

    private fun swipe(allowAdd: Boolean = true) = InboxSwipeState().apply {
        widthPx = 1_000f
        this.allowAdd = allowAdd
    }

    @Test
    fun should_springBack_when_aFlingToAddHitsARowThatCannotBeAdded() = runTest {
        val swipe = swipe(allowAdd = false)
        // dragBy keeps a row that can't be added from going toward the start at all.
        swipe.dragBy(-200f)
        assertEquals(0f, swipe.offset.value)
        assertEquals(0, swipe.releaseDirection(velocity = -5_000f))
        // The same fling on a row that can: it adds.
        val addable = swipe()
        addable.dragBy(-50f)
        assertEquals(-1, addable.releaseDirection(velocity = -5_000f))
    }

    @Test
    fun should_commitPastTheLine_eitherWay() = runTest {
        val add = swipe()
        add.dragBy(-500f)
        assertEquals(-1, add.releaseDirection(0f))
        val archive = swipe()
        archive.dragBy(500f)
        assertEquals(1, archive.releaseDirection(0f))
        val short = swipe()
        short.dragBy(100f)
        assertEquals(0, short.releaseDirection(0f))
    }

    @Test
    fun should_finishOnce_when_tappedTwiceMidSlide() = runTest {
        val swipe = swipe()
        var first = 0
        var second = 0
        // The first tap's slide under way…
        val sliding = launch(Frames) { swipe.commit(-1, snap(), snap()) { first++ } }
        runCurrent()
        assertEquals(-1, swipe.committed)
        // …a second tap (Add again, or Archive) does nothing at all.
        swipe.commit(1, snap(), snap()) { second++ }
        swipe.commit(-1, snap(), snap()) { second++ }
        assertEquals(0, second)
        assertEquals(-1, swipe.committed)
        // A release after that goes nowhere.
        assertEquals(0, swipe.releaseDirection(-5_000f))
        sliding.cancel()
        assertEquals(0, first)
    }
}
