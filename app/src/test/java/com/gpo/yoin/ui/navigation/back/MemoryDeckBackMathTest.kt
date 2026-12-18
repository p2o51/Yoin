package com.gpo.yoin.ui.navigation.back

import com.gpo.yoin.ui.theme.YoinMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-96: an open deck's back preview reaches its fullest at half the gesture and holds there. */
class MemoryDeckBackMathTest {

    @Test
    fun should_beAtRest_when_theGestureStarts() {
        assertEquals(0f, MemoryDeckBackMath.shrink(0f), 1e-6f)
    }

    @Test
    fun should_beFullyIn_when_theGestureIsHalfWay() {
        assertEquals(1f, MemoryDeckBackMath.shrink(MemoryDeckBackMath.FullAt), 1e-6f)
    }

    @Test
    fun should_hold_when_theGestureGoesPastHalfWay() {
        listOf(0.6f, 0.8f, 1f, 1.2f).forEach { assertEquals(1f, MemoryDeckBackMath.shrink(it), 1e-6f) }
    }

    @Test
    fun should_followTheBackCurve_when_inTheFirstHalf() {
        val quarter = MemoryDeckBackMath.shrink(0.25f)
        assertEquals(YoinMotion.backGestureEasing.transform(0.5f), quarter, 1e-6f)
        // eager early, as the M3 back curve is
        assertTrue(quarter > 0.5f)
        var last = 0f
        for (i in 1..50) {
            val v = MemoryDeckBackMath.shrink(i / 100f)
            assertTrue(v >= last)
            last = v
        }
    }

    @Test
    fun should_clamp_when_progressIsNegative() {
        assertEquals(0f, MemoryDeckBackMath.shrink(-0.1f), 1e-6f)
    }
}
