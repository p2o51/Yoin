package com.gpo.yoin.ui.detail

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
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
    private var layout by mutableIntStateOf(0)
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

    @Test
    fun should_land_when_theLayoutIsSwappedRightAfterARelease() {
        show()
        rule.runOnIdle {
            reveal.dragBy(400f, TRAVEL)
            gestures.commit(-3_000f)
        }
        swapLayoutMidFlight()
        frames()
        assertEquals(0f, reveal.fraction, 0f)
        assertNull(reveal.settleTarget)
    }

    /** The bool doesn't change here, so nothing but the release's own spring can bring the page back. */
    @Test
    fun should_returnToTheHero_when_theLayoutIsSwappedDuringASnapBack() {
        show()
        rule.runOnIdle {
            reveal.dragBy(400f, TRAVEL)
            gestures.commit(0f)
        }
        assertFalse(expanded)
        swapLayoutMidFlight()
        frames()
        assertEquals(1f, reveal.fraction, 0f)
        assertNull(reveal.settleTarget)
    }

    /** The pages drop the list a hair before the end, and the release with it: the pull itself has to commit. */
    @Test
    fun should_commitTheHero_when_theFingerPullsTheListAllTheWayDown() {
        for (pulled in listOf(999.5f, 1_000f, 1_400f)) {
            expanded = true
            if (!::reveal.isInitialized) show() else frames()
            assertEquals(0f, reveal.fraction, 0f)
            rule.runOnIdle {
                gestures.listConnection.onPreScroll(Offset(0f, 900f), NestedScrollSource.UserInput)
                assertTrue("still on its way", expanded)
                gestures.listConnection.onPreScroll(Offset(0f, pulled - 900f), NestedScrollSource.UserInput)
                assertFalse("pulled $pulled", expanded)
            }
            frames()
            assertEquals(1f, reveal.fraction, 0f)
            assertNull(reveal.settleTarget)
        }
    }

    /** Two frames into the settle the gesture's layout goes and another takes its place; the screen stays. */
    private fun swapLayoutMidFlight() {
        frames(2)
        assertTrue("${reveal.fraction}", reveal.fraction > 0.05f && reveal.fraction < 0.95f)
        val before = gestures
        rule.runOnIdle { layout++ }
        frames(1)
        assertTrue(gestures !== before)
    }

    private fun show(settle: Boolean = true) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            reveal = rememberRevealState(initialFraction = 1f)
            DetailPullUpReconcile(reveal, expanded)
            key(layout) {
                gestures = rememberDetailPullUpGestures(
                    revealState = reveal,
                    listState = rememberLazyListState(),
                    travelPx = remember { mutableFloatStateOf(TRAVEL) },
                    onExpandedCommit = { expanded = it },
                )
            }
        }
        if (settle) frames()
    }

    private fun frames(count: Int = 60): List<Float> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        reveal.fraction
    }

    private companion object {
        const val TRAVEL = 1_000f
    }
}
