package com.gpo.yoin.ui.memories

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.ui.memories.MemoryDeckDirection.Backward
import com.gpo.yoin.ui.memories.MemoryDeckDirection.Forward
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A deck turn slides whole decks a page width apart, and the card gives under the pull that asks for one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-notnight-mdpi")
class MemoriesDeckTurnTest {

    @get:Rule
    val rule = createComposeRule()

    private var width = 400f

    private fun show(stage: MemoriesDeckStage, diaryOpen: Boolean = false, reduced: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent { stage.Content(diaryOpen, reduced) }
        repeat(30) { frame() }
    }

    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun <T> read(block: () -> T): T = rule.runOnIdle(block)

    @Test
    fun should_keepTheDecksOnePageApart_when_turningForward() = turns(Forward, MemoriesDeckStage(400, 800))

    @Test
    fun should_keepTheDecksOnePageApart_when_turningBackward() = turns(Backward, MemoriesDeckStage(400, 800))

    @Test
    @Config(qualifiers = "w1280dp-h800dp-notnight-mdpi")
    fun should_keepTheDecksOnePageApart_when_theMemoryIsASpread() {
        width = 1280f
        turns(Forward, MemoriesDeckStage(1280, 800))
    }

    private fun turns(direction: MemoryDeckDirection, stage: MemoriesDeckStage) {
        show(stage)
        val rest = read { stage.coverLeft(0, 1) }!!
        val sign = if (direction == Forward) 1f else -1f
        val card = if (direction == Forward) 0 else 1

        read { stage.turn(1, direction) }
        val travel = mutableListOf<Float>()
        var frames = 0
        while (true) {
            frame()
            val old = read { stage.coverLeft(0, 1) }
            val new = read { stage.coverLeft(1, card) }
            rule.onAllNodesWithContentDescription("Home").assertCountEquals(1)
            if (new == null) {
                assertEquals("nothing moves until the arriving deck is there", rest, old!!, 0.01f)
                assertTrue("never came", ++frames < 3)
                continue
            }
            travel += sign * (rest + sign * width - new)
            if (old == null) break
            assertEquals("frame $frames: $old and $new", sign * width, new - old, 0.6f)
            assertTrue("never settled", ++frames < 60)
        }
        assertEquals("lands where the old one was", rest, read { stage.coverLeft(1, card) }!!, 0.01f)
        assertTrue("moves by the third frame: $travel", travel[2] > 1f)
        assertEquals("snaps into place: $travel", travel[travel.size - 2], travel.last(), 0.5f)
        travel.zipWithNext { a, b -> assertTrue("goes back: $travel", b >= a - 1f) }
        assertTrue("overshoots: $travel", travel.max() <= width * 1.005f)
    }

    @Test
    fun should_goOnFromWhereItIs_when_caughtByTheNextTurn() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        read { stage.turn(1, Forward) }
        repeat(6) { frame() }
        val before = read { stage.coverLeft(1, 0) }!!
        frame()
        val at = read { stage.coverLeft(1, 0) }!!
        val step = abs(at - before)

        read { stage.turn(2, Backward) }
        var last = at
        repeat(50) { i ->
            frame()
            val first = read { stage.coverLeft(1, 0) }
            val third = read { stage.coverLeft(2, 1) }!!
            assertNull("the deck it replaces is gone at once", read { stage.coverLeft(0, 1) })
            if (first != null) {
                assertEquals("frame $i", -width, third - first, 0.6f)
                if (i < 2) assertTrue("jumps from $last to $first (was going $step a frame)", abs(first - last) <= step + 2f)
                last = first
            }
        }
        assertNull(read { stage.coverLeft(1, 0) })
    }

    @Test
    fun should_waitWithTheAward_until_theDeckIsInPlace() {
        val stage = MemoriesDeckStage(400, 800, rated = true)
        val awarded = mutableListOf<String>()
        stage.awards.debugLog = { line -> if (line.startsWith("award")) awarded += line }
        show(stage)
        awarded.clear()

        val rest = read { stage.coverLeft(0, 1) }!!
        read { stage.turn(1, Forward) }
        repeat(60) {
            frame()
            val left = read { stage.coverLeft(1, 0) } ?: (rest + width)
            if (abs(left - rest) > width * 0.08f) assertEquals(emptyList<String>(), awarded)
        }
        assertEquals(listOf("award · ${stage.id(1, 0)}"), awarded)
    }

    @Test
    fun should_notRecomposeTheCards_when_sliding() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        read { stage.turn(1, Forward) }
        repeat(3) { frame() }
        val before = read { stage.coverCompositions }
        repeat(6) { frame() }
        assertTrue("still sliding", read { stage.coverLeft(0, 1) } != null)
        assertEquals(before, read { stage.coverCompositions })
    }

    @Test
    fun should_standStill_when_motionIsReduced() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage, reduced = true)
        val rest = read { stage.coverLeft(0, 1) }!!
        read { stage.turn(1, Forward) }
        repeat(40) {
            frame()
            read { stage.coverLeft(1, 0) }?.let { assertEquals(rest, it, 0.01f) }
        }
        assertEquals(rest, read { stage.coverLeft(1, 0) }!!, 0.01f)
        assertNull(read { stage.coverLeft(0, 1) })
    }

    @Test
    fun should_goBackFromWhereItWasLeft_when_thePullIsLetGo() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        val rest = read { stage.coverLeft(0, 1) }!!
        drag(-12f, 4)
        val pulled = read { stage.coverLeft(0, 1) }!!
        assertTrue("the card gives under the finger: $rest → $pulled", pulled < rest - 2f)

        // held still a while, so the release is no fling
        rule.onRoot().performTouchInput { advanceEventTime(300); move(); up() }
        val lefts = List(40) {
            frame()
            read { stage.coverLeft(0, 1) }!!
        }
        assertEquals("the pull was too short to turn the deck", emptyList<MemoryDeckDirection>(), stage.asked)
        assertTrue("jumps home: $lefts", abs(lefts[0] - pulled) < (rest - pulled) / 2f)
        lefts.zipWithNext { a, b -> assertTrue("$lefts", b >= a - 0.1f) }
        assertEquals(rest, lefts.last(), 0.01f)
    }

    @Test
    fun should_setOffFromThePulledPlace_when_theNextDeckIsReady() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        val rest = read { stage.coverLeft(0, 1) }!!
        val lefts = mutableListOf<Float>()
        while (read { stage.asked.isEmpty() }) {
            drag(-12f, 1)
            lefts += read { stage.coverLeft(0, 1) }!!
            assertTrue("never asked: $lefts", lefts.size < 40)
        }
        assertTrue("about 24dp at the trigger: $lefts", rest - lefts.last() in 18f..25f)

        // it is held there while the deck loads
        repeat(5) { frame() }
        assertEquals(lefts.last(), read { stage.coverLeft(0, 1) }!!, 0.5f)

        read { stage.turn(1, Forward) }
        var last = read { stage.coverLeft(0, 1) }!!
        repeat(8) {
            frame()
            val old = read { stage.coverLeft(0, 1) }!!
            assertTrue("goes home before it goes out: $last → $old", old <= last + 0.1f)
            read { stage.coverLeft(1, 0) }?.let { assertEquals(width, it - old, 0.6f) }
            last = old
        }
        assertTrue("on its way: $last", last < rest - width / 4f)
        assertEquals("one turn per pull", listOf(Forward), stage.asked)
    }

    private var down = false

    /** [moves] moves of [dx], a frame each, on the finger already down (or put down for the first). */
    private fun drag(dx: Float, moves: Int) {
        if (!down) {
            down = true
            rule.onRoot().performTouchInput {
                down(Offset(width * 0.8f, height * 0.4f))
                // past the slop
                moveBy(Offset(-24f, 0f))
            }
            frame()
        }
        repeat(moves) {
            rule.onRoot().performTouchInput { moveBy(Offset(dx, 0f)) }
            frame()
        }
    }
}
