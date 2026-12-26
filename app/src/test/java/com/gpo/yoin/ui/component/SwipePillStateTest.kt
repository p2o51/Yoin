package com.gpo.yoin.ui.component

import androidx.compose.animation.core.snap
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipePillStateTest {

    /** A frame every 16 ms of the test's virtual time, for the swipe's animations. */
    private object Frames : MonotonicFrameClock {
        private var nanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(16)
            nanos += 16_000_000L
            return onFrame(nanos)
        }
    }

    private fun swipe(allowStart: Boolean = true) = SwipePillState().apply {
        widthPx = 1_000f
        this.allowStart = allowStart
    }

    @Test
    fun should_springBack_when_aFlingToAddHitsARowThatCannotBeAdded() = runTest {
        val swipe = swipe(allowStart = false)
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

    @Test
    fun should_comeBackDone_when_theRowDoesNotFold() = runTest(Frames) {
        val swipe = swipe()
        var done = 0
        swipe.commit(-1, snap(), snap(), folds = false) { done++ }
        assertEquals(1, done)
        assertEquals(0, swipe.committed)
        assertEquals(0f, swipe.offset.value)
        assertEquals(0f, swipe.collapse.value)
    }

    @Test
    fun should_commitFromTheLineOn_andNotBefore() = runTest {
        val under = swipe()
        under.dragBy(-379f)
        assertEquals(0, under.releaseDirection(0f))
        assertFalse(under.armed)
        val on = swipe()
        on.dragBy(-380f)
        assertEquals(-1, on.releaseDirection(0f))
        assertTrue(on.armedStart)
    }

    @Test
    fun should_commitAFastFling_onlyTheWayTheRowIsPulled() = runTest {
        val swipe = swipe()
        swipe.dragBy(-50f)
        assertEquals(0, swipe.releaseDirection(velocity = -1_400f))
        assertEquals(-1, swipe.releaseDirection(velocity = -1_401f))
        assertEquals(0, swipe.releaseDirection(velocity = 5_000f))
    }

    @Test
    fun should_notPullTowardTheEnd_when_nothingIsThere() = runTest {
        val swipe = swipe().apply { allowEnd = false }
        swipe.dragBy(600f)
        assertEquals(0f, swipe.offset.value)
        assertEquals(0, swipe.releaseDirection(velocity = 5_000f))
        // Pulled out and back past rest: still nothing toward the end.
        swipe.dragBy(-100f)
        swipe.dragBy(400f)
        assertEquals(0f, swipe.offset.value)
    }

    @Test
    fun should_slideThenFoldThenReport_andComeBackAtRest_when_restored() = runTest(Frames) {
        val swipe = swipe()
        var done = 0
        swipe.dragBy(-500f)
        swipe.settle(0f, snap(), snap(), onStart = { done++ }, onEnd = { error("the wrong side") })
        assertEquals(1, done)
        assertEquals(-1_000f, swipe.offset.value)
        assertEquals(1f, swipe.collapse.value)
        assertTrue(swipe.leaving)

        swipe.restore(snap())
        assertEquals(0f, swipe.offset.value)
        assertEquals(0f, swipe.collapse.value)
        assertEquals(0, swipe.committed)
        assertFalse(swipe.leaving)
        // And it can be pulled again.
        swipe.dragBy(-500f)
        assertEquals(-1, swipe.releaseDirection(0f))
    }

    @Test
    fun should_stillFinish_when_theRowGotWiderMidSlide() = runTest(Frames) {
        val swipe = swipe()
        var done = 0
        val sliding = launch { swipe.commit(-1, snap(delayMillis = 100), snap()) { done++ } }
        runCurrent()
        swipe.widthPx = 2_000f
        sliding.join()
        assertEquals(1, done)
    }
}
