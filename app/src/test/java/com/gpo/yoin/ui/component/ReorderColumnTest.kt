package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.assertAtRest
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Letting a row go, and picking one up while rows are still on their way: nothing jumps. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h600dp-mdpi")
class ReorderColumnTest {

    @get:Rule
    val rule = createComposeRule()

    private var order by mutableStateOf(listOf("a", "b", "c"))
    private val lifted = mutableMapOf<String, Boolean>()
    private var decided = 0
    private var composed = 0

    private fun open() {
        rule.setContent {
            YoinTheme {
                ReorderColumn(
                    keys = order,
                    onMove = { from, to -> order = order.toMutableList().apply { add(to, removeAt(from)) } },
                    onReordered = { decided++ },
                ) { index, held, modifier, handleModifier ->
                    val key = order[index]
                    SideEffect {
                        lifted[key] = held
                        composed++
                    }
                    ReorderSegment(index == 0, index == order.lastIndex, held, modifier.testTag("row-$key")) {
                        Row(Modifier.height(60.dp)) {
                            Box(handleModifier.size(60.dp).testTag("handle-$key"))
                            Text(key)
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun top(key: String) = rule.onNodeWithTag("row-$key").getUnclippedBoundsInRoot().top.value

    private fun touch(key: String, block: TouchInjectionScope.() -> Unit) =
        rule.onNodeWithTag("handle-$key").performTouchInput(block)

    /** Drags [key] down by [frames] moves, one every two frames, and checks that no row ever jumps. */
    private fun drag(key: String, frames: Int, byPx: Float = 8f) {
        touch(key) { down(center) }
        var before = order.associateWith(::top)
        repeat(frames) {
            touch(key) { moveBy(Offset(0f, byPx)) }
            rule.mainClock.advanceTimeByFrame()
            val now = order.associateWith(::top)
            assertCalm(before, now, "drag of $key, move $it")
            before = now
        }
    }

    /** A row making way does 10 px a frame at most; a jump is the 62 px of a slot. */
    private fun assertCalm(before: Map<String, Float>, now: Map<String, Float>, where: String) = now.forEach { (row, y) ->
        assertTrue("$where: $row went from ${before[row]} to $y at once", abs(y - before.getValue(row)) <= 24f)
    }

    @Test
    fun a_row_let_go_between_two_slots_glides_on_and_is_no_longer_lifted() {
        open()
        drag("a", frames = 12)
        assertEquals(listOf("b", "a", "c"), order)
        assertEquals(true, lifted["a"])
        val released = top("a")
        assertTrue("let go off its slot: $released", abs(released - Slot) > 5f)
        touch("a") { up() }
        assertEquals(1, decided)
        var before = order.associateWith(::top)
        val path = List(60) {
            rule.mainClock.advanceTimeByFrame()
            val now = order.associateWith(::top)
            assertCalm(before, now, "settle, frame $it")
            if (it == 1) assertEquals("lands at once, not after the glide", false, lifted["a"])
            before = now
            now.getValue("a")
        }
        assertTrue("goes on the way the finger went: $path", path.take(4).max() > released)
        assertTrue("but not far: $path", path.max() < released + 16f)
        assertEquals(Slot, path.last(), 0f)
        assertEquals(0f, top("b"), 0f)
        rule.assertAtRest()
    }

    @Test
    fun a_row_that_rested_under_the_finger_goes_straight_home() {
        open()
        drag("a", frames = 12)
        val released = top("a")
        touch("a") {
            advanceEventTime(200)
            up()
        }
        val path = List(30) {
            rule.mainClock.advanceTimeByFrame()
            top("a")
        }
        assertTrue("no throw from a still finger: $released $path", path.max() <= released + 0.5f)
    }

    @Test
    fun a_row_grabbed_again_on_its_way_home_stays_where_it_is_drawn() {
        open()
        drag("a", frames = 12)
        touch("a") { up() }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        drag("a", frames = 6)
        assertEquals(true, lifted["a"])
        touch("a") { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf(0f, Slot, Slot * 2), order.map(::top))
    }

    @Test
    fun another_row_grabbed_meanwhile_leaves_the_first_one_gliding() {
        open()
        drag("a", frames = 12)
        touch("a") { up() }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        // b is still making way, a still landing.
        drag("b", frames = 14, byPx = 3f)
        assertEquals(true, lifted["b"])
        assertEquals(false, lifted["a"])
        assertEquals("a is home by now, though b is held", Slot, top("a"), 0f)
        touch("b") { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf(0f, Slot, Slot * 2), order.map(::top))
    }

    @Test
    fun the_glide_home_composes_no_row() {
        open()
        drag("a", frames = 12)
        touch("a") { up() }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val after = composed
        repeat(40) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(after, composed)
        assertFalse(lifted.values.any { it })
    }

    /** Frames from letting a segment go until it has its own colour again. */
    private fun framesTinted(profile: MotionProfile): Int {
        held = true
        this.profile = profile
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(2_000)
        fun color() = rule.onNodeWithTag("segment").captureToImage().toPixelMap()[200, 30]
        val lifted = color()
        held = false
        Snapshot.sendApplyNotifications()
        val seen = List(60) {
            rule.mainClock.advanceTimeByFrame()
            color()
        }
        assertNotEquals(lifted, seen.last())
        return seen.indexOf(seen.last())
    }

    private var held by mutableStateOf(true)
    private var profile by mutableStateOf(MotionProfile.Full)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun under_reduced_motion_the_lifted_colour_does_not_wait_for_a_glide() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalMotionProfile provides profile) {
                    ReorderSegment(first = true, last = true, lifted = held, modifier = Modifier.testTag("segment")) {
                        Box(Modifier.height(60.dp))
                    }
                }
            }
        }
        val gliding = framesTinted(MotionProfile.Full)
        val still = framesTinted(MotionProfile.AdaptiveReduced)
        assertTrue("sooner without a glide: $still, with one $gliding", still < gliding)
    }

    private companion object {
        /** A 60 dp row and the 2 dp gap. */
        const val Slot = 62f
    }
}
