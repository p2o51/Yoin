package com.gpo.yoin.ui.nowplaying

import androidx.activity.BackEventCompat
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHandoff
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The back gesture on the stage (Focus's card and the expanded page): follow the finger, hand its speed on. */
class StageBackPreviewFollowTest {

    private var now = 1_000L

    private fun event(progress: Float) = BackEventCompat(progress * 900f, 800f, progress, BackEventCompat.EDGE_LEFT)

    /** A finger at [perEvent] gesture progress per 16 ms event, [events] of them, then [rest] ms still. */
    private fun finger(from: Float, perEvent: Float, events: Int, rest: Long = 0, cancel: Boolean = false) = flow {
        for (i in 0 until events) {
            emit(event((from + perEvent * i).coerceIn(0f, 1f)))
            now += 16
        }
        now += rest
        if (cancel) throw CancellationException("cancelled")
    }

    @Test
    fun thePoseIsTheEasedGesture_fromTheFirstEvent() = runBlocking {
        val back = StageBackPreview()
        val seen = mutableListOf<Float>()
        assertTrue(back.follow(finger(0f, 0.05f, 11), { now }) { seen += back.progress.value })
        for ((i, pose) in seen.withIndex()) assertEquals(YoinMotion.backGestureEasing.transform(0.05f * i), pose, 1e-4f)
        assertTrue("the first events show: $seen", seen[1] > 0.05f)
    }

    @Test
    fun aMovingFingerHandsItsSpeedOn_aRestingOneNone() = runBlocking {
        val back = StageBackPreview()
        back.follow(finger(0f, 0.04f, 10), { now })
        assertTrue("moving in: ${back.releaseSpeed}", back.releaseSpeed > 0.5f)
        back.progress.snapTo(0f)
        back.follow(finger(0f, 0.04f, 10, rest = 200), { now })
        assertEquals(0f, back.releaseSpeed, 0f)
    }

    @Test
    fun aCancel_keepsThePoseAndTheFingersWayBack() = runBlocking {
        val back = StageBackPreview()
        back.progress.snapTo(0f)
        runCatching { back.follow(finger(0.6f, -0.04f, 10, cancel = true), { now }) }
        assertTrue("held where it was let go: ${back.progress.value}", back.progress.value > 0.1f)
        assertTrue("on its way back: ${back.releaseSpeed}", back.releaseSpeed < -0.5f)
        // one clock: the ink itself never left Focus, only the card moves
        val ink = FocusInkHandoff().apply { repeat(200) { step(1f, 1 / 60.0, false, null, Float.NaN) } }
        repeat(30) { assertEquals(1f, ink.step(1f, 1 / 60.0, false, null, Float.NaN), 0f) }
    }

    @Test
    fun caughtOnItsWayHome_itGoesOnFromThere() = runBlocking {
        val back = StageBackPreview()
        back.progress.snapTo(0.5f)
        val seen = mutableListOf<Float>()
        back.follow(finger(0f, 0.05f, 8), { now }) { seen += back.progress.value }
        assertEquals(0.5f, seen.first(), 1e-4f)
        assertTrue(seen.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun aBackWithNoProgress_movesNothing() = runBlocking {
        val back = StageBackPreview()
        assertFalse(back.follow(emptyFlow(), { now }))
        assertEquals(0f, back.progress.value, 0f)
        assertEquals(0f, back.releaseSpeed, 0f)
    }
}
