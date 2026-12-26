@file:OptIn(InternalComposeTracingApi::class)

package com.gpo.yoin.ui

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.math.max

/** [value] now and after each of the next [frames] frames (the clock must not advance by itself). */
internal fun ComposeContentTestRule.framesOf(frames: Int = 60, value: () -> Float): List<Float> = buildList {
    // A state just set by the test reaches the composition only now.
    waitForIdle()
    add(value())
    repeat(frames) {
        mainClock.advanceTimeByFrame()
        add(value())
    }
}

/** How often the composable called [name] is composed while [block] runs. */
internal fun compositionsOf(name: String, block: () -> Unit): Int {
    var count = 0
    Composer.setTracer(
        object : CompositionTracer {
            override fun isTraceInProgress() = true

            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (".$name " in info) count++
            }

            override fun traceEventEnd() = Unit
        },
    )
    try {
        block()
    } finally {
        Composer.setTracer(null)
    }
    return count
}

/** How long the clock has to run until nobody waits for a frame any more: 0 means nothing asks for one now. */
internal fun ComposeContentTestRule.framesStillAskedForMs(): Long {
    val from = mainClock.currentTime
    mainClock.autoAdvance = true
    waitForIdle()
    mainClock.autoAdvance = false
    return mainClock.currentTime - from
}

/** One glide from the first value to the last: under way at once, never back, no jump, and still once it is there. */
internal fun assertGlides(values: List<Float>, travel: Float, maxStep: Float = 0.25f) {
    assertEquals("travel of $values", travel, values.last() - values.first(), 1f)
    val sign = if (travel < 0f) -1f else 1f
    val total = abs(travel)
    values.zipWithNext { a, b ->
        val step = (b - a) * sign
        // A pixel of rounding; the spring's own overshoot is under one.
        assertTrue("goes back by ${-step} in $values", step >= -1f)
        assertTrue("jumps by $step in $values", step <= max(total * maxStep, 1.5f))
    }
    assertTrue("starts late: $values", (values[4] - values[0]) * sign > 0f)
    assertTrue("still moving at the end: $values", values.takeLast(15).all { abs(it - values.last()) < 0.01f })
}
