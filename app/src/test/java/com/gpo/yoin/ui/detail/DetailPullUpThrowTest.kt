package com.gpo.yoin.ui.detail

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.ui.experience.RevealState
import com.gpo.yoin.ui.experience.rememberRevealState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Letting go of the pull-up throws the page on at the finger's speed, on one spring. */
@RunWith(RobolectricTestRunner::class)
class DetailPullUpThrowTest {

    @get:Rule
    val rule = createComposeRule()

    private var expanded by mutableStateOf(false)
    private lateinit var reveal: RevealState
    private lateinit var gestures: DetailPullUpGestures

    @Test
    fun should_carryTheFingersSpeedOnOneSpring_when_flickedOpen() {
        show()
        rule.runOnIdle {
            reveal.dragBy(400f, TRAVEL)
            gestures.commit(-3_000f)
        }
        assertTrue(expanded)
        val thrown = frames()

        assertEquals(0f, reveal.fraction, 0f)
        assertNull(reveal.settleTarget)
        val falling = (listOf(0.6f) + thrown).takeWhile { it > 0f }
        // The spring takes one frame to take its start time; from there on it moves on every frame, and the bool
        // recomposing the page doesn't stop it.
        val steps = falling.drop(1).zipWithNext { a, b -> a - b }
        assertTrue("$thrown", steps.size >= 3 && steps.all { it > 0.015f })
        // 3 fractions a second is 0.048 a frame, before the spring adds its own pull.
        assertTrue("$steps", steps.first() >= 0.045f)
    }

    @Test
    fun should_startSlower_when_theFingerStoodStill() {
        show()
        rule.runOnIdle {
            reveal.dragBy(600f, TRAVEL)
            gestures.commit(0f)
        }
        val still = frames()
        rule.runOnIdle {
            expanded = false
            reveal.snapTo(1f)
        }
        frames()
        rule.runOnIdle {
            reveal.dragBy(600f, TRAVEL)
            gestures.commit(-3_000f)
        }
        val thrown = frames()
        assertTrue("$thrown is ahead of $still", thrown[1] < still[1] - 0.025f)
    }

    @Test
    fun should_returnToTheHero_when_aShortPullIsLetGoSlowly() {
        show()
        rule.runOnIdle {
            reveal.dragBy(300f, TRAVEL)
            gestures.commit(-200f)
        }
        assertFalse(expanded)
        assertEquals(1f, reveal.settleTarget)
        frames()
        assertEquals(1f, reveal.fraction, 0f)
    }

    @Test
    fun should_settleToTheList_when_theBoolChangesWithoutARelease() {
        show()
        rule.runOnIdle { expanded = true }
        val opened = frames()
        assertTrue("$opened", opened.any { it > 0.1f && it < 0.9f })
        assertEquals(0f, reveal.fraction, 0f)
    }

    @Test
    fun should_settleToTheList_when_restoredExpandedOverTheHero() {
        expanded = true
        show(settle = false)
        val opened = frames()
        assertTrue("$opened", opened.first() > 0.5f)
        assertEquals(0f, reveal.fraction, 0f)
    }

    private fun show(settle: Boolean = true) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            reveal = rememberRevealState(initialFraction = 1f)
            DetailPullUpReconcile(reveal, expanded)
            gestures = rememberDetailPullUpGestures(
                revealState = reveal,
                listState = rememberLazyListState(),
                travelPx = remember { mutableFloatStateOf(TRAVEL) },
                onExpandedCommit = { expanded = it },
            )
        }
        if (settle) frames()
    }

    private fun frames(): List<Float> = List(60) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        reveal.fraction
    }

    private companion object {
        const val TRAVEL = 1_000f
    }
}
