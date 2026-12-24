package com.gpo.yoin.ui.theme

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.TakingTurns
import com.gpo.yoin.ui.component.takesTurns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [YoinMotion.outThenIn]: never two contents to be seen at once, and hardly a moment with none. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w100dp-h40dp-mdpi")
class OutThenInTest {

    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableIntStateOf(0)

    /** Each content is a black block in a place of its own; [turns]: they fade by [takesTurns]. */
    private fun open(turns: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                AnimatedContent(
                    targetState = shown,
                    transitionSpec = { if (turns) TakingTurns else YoinMotion.outThenIn(200) },
                    label = "test",
                ) { at ->
                    Box((if (turns) takesTurns(200, reduced = false) else Modifier).fillMaxSize()) { Box(Modifier.offset(x = (at * 30).dp).size(20.dp).background(Color.Black)) }
                }
            }
        }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
    }

    /** How much each of the three shows (0..1), frame by frame. */
    private fun frames(count: Int): List<List<Float>> = List(count) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        // Twice: a layer made in this very frame only shows in the second.
        rule.onRoot().captureToImage()
        val map = rule.onRoot().captureToImage().toPixelMap()
        List(3) { 1f - map[it * 30 + 10, 10].red }
    }

    private fun assertOneAtATime(seen: List<List<Float>>, faint: Float = 0.02f) = seen.forEach { frame ->
        assertTrue("two at once: $frame in $seen", frame.sortedDescending()[1] < faint)
    }

    @Test
    fun one_goes_and_the_next_comes_without_a_wait() {
        open()
        shown = 1
        val seen = frames(20)
        assertOneAtATime(seen)
        assertEquals(1f, seen.last()[1], 0.01f)
        assertTrue("nothing there: $seen", seen.count { it.max() < 0.1f } <= 1)
    }

    private fun turnBackInAnyFrame(faint: Float) {
        for (after in 1..12) {
            shown = 1
            val there = frames(after)
            shown = 0
            val back = frames(24)
            assertOneAtATime(there + back, faint)
            assertEquals("after $after frames", 1f, back.last()[0], 0.02f)
        }
    }

    @Test
    fun turned_back_at_any_moment_the_two_hardly_touch() {
        open()
        turnBackInAnyFrame(faint = 0.12f)
    }

    @Test
    fun taking_turns_they_never_do() {
        open(turns = true)
        shown = 1
        val seen = frames(20)
        assertOneAtATime(seen)
        assertTrue("nothing there: $seen", seen.count { it.max() < 0.1f } <= 1)
        shown = 0
        frames(24)
        turnBackInAnyFrame(faint = 0.02f)
    }

    @Test
    fun a_third_one_on_the_way_waits_its_turn() {
        open()
        for (after in 1..12) {
            shown = 1
            val there = frames(after)
            shown = 2
            val on = frames(24)
            assertOneAtATime(there + on)
            assertEquals(1f, on.last()[2], 0.01f)
            shown = 0
            frames(24)
        }
    }
}
