package com.gpo.yoin.ui.memories

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import com.gpo.yoin.golden.rootBitmap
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

    @Test
    fun should_keepTheBarsCoverWhole_when_turningForwardInTheDiary() =
        turns(Forward, MemoriesDeckStage(400, 800), diaryOpen = true)

    @Test
    fun should_keepTheBarsCoverWhole_when_turningBackwardInTheDiary() =
        turns(Backward, MemoriesDeckStage(400, 800), diaryOpen = true)

    /**
     * In the diary the covers are up in the bar. The slots of the deck on the right move at 40 % of the page; those
     * of the one on the left stand still (the Home pill would cut them).
     */
    private fun turns(direction: MemoryDeckDirection, stage: MemoriesDeckStage, diaryOpen: Boolean = false) {
        show(stage, diaryOpen)
        val page = width
        val width = if (diaryOpen) page * 0.4f else page
        var checkedInBar = 0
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
            if (diaryOpen) {
                listOfNotNull(
                    read { stage.barCover(0, 1) },
                    read { stage.barCover(1, card) },
                ).forEach { (drawn, whole) ->
                    // past .45 of a page the slot has faded out
                    if (abs(whole.left - rest) < width * 0.45f && whole.left >= 0f) {
                        assertEquals("cut on the left", whole.left, drawn.left, 0.5f)
                        assertEquals("cut on the right", whole.right, drawn.right, 0.5f)
                        checkedInBar++
                    }
                }
            }
            if (new == null) {
                assertEquals("nothing moves until the arriving deck is there", rest, old!!, 0.01f)
                assertTrue("never came", ++frames < 3)
                continue
            }
            if (diaryOpen) {
                val (left, right) = if (direction == Forward) old to new else new to old
                if (left != null) assertEquals("the left one stands still", rest, left, 0.6f)
                if (right != null) travel += if (direction == Forward) rest + width - right else right - rest
            } else {
                travel += sign * (rest + sign * width - new)
            }
            if (old == null) break
            if (!diaryOpen) assertEquals("frame $frames: $old and $new", sign * width, new - old, 0.6f)
            assertTrue("never settled", ++frames < 60)
        }
        assertEquals("lands where the old one was", rest, read { stage.coverLeft(1, card) }!!, 0.01f)
        assertTrue("moves by the third frame: $travel", travel[2] > 1f)
        assertEquals("snaps into place: $travel", travel[travel.size - 2], travel.last(), 0.5f)
        travel.zipWithNext { a, b -> assertTrue("goes back: $travel", b >= a - 1f) }
        assertTrue("overshoots: $travel", travel.max() <= width * 1.005f)
        if (diaryOpen) assertTrue("saw the bar's cover", checkedInBar > 5)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-notnight-mdpi")
    fun should_keepTheBarTextWhole_when_itsPageComesIn() = barTextStaysWhole(Forward)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-notnight-mdpi")
    fun should_keepTheBarTextWhole_when_itsPageLeaves() = barTextStaysWhole(Backward)

    /** The deck right of the page, coming or going: its bar text is never cut where the page starts. */
    private fun barTextStaysWhole(direction: MemoryDeckDirection) {
        width = 1280f
        val stage = MemoriesDeckStage(1280, 800)
        show(stage)
        val rest = read { stage.coverLeft(0, 1) }!!
        val restInk = barInkLeft()!!
        read { stage.turn(1, direction) }
        val seen = mutableListOf<Float>()
        repeat(40) {
            frame()
            val left = read { if (direction == Forward) stage.coverLeft(1, 0) else stage.coverLeft(0, 1) }
            val off = ((left ?: return@repeat) - rest) / width
            // the page's edge is right of the text's start from .17 on; past .36 the text is too faint to find
            if (off !in 0.18f..0.36f) return@repeat
            seen += off
            assertEquals("the text's start, $off off", restInk + 0.4f * off * width, barInkLeft()!!.toFloat(), 3f)
        }
        assertTrue("no frame to look at: $seen", seen.isNotEmpty())
    }

    /** The first column of the bar's text, right of the Home pill: the first hard step in brightness. */
    private fun barInkLeft(): Int? {
        val shot = rule.rootBitmap()
        fun grey(x: Int, y: Int) = shot.getPixel(x, y).let { (it.red + it.green + it.blue) / 3 }
        return (126..600).firstOrNull { x -> (14..50).any { y -> abs(grey(x, y) - grey(x - 1, y)) > 8 } }
    }

    /** Whenever the next deck comes, also in a slide's last frame, it ends in place and alone. */
    @Test
    fun should_endWithTheLastDeckAlone_when_itIsDealtAtAnyFrameOfATurn() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        val rest = read { stage.coverLeft(0, 1) }!!
        var deck = 0
        for (frames in 1..40) {
            read { stage.turn((deck + 1) % 3, Forward) }
            repeat(frames) { frame() }
            deck = (deck + 2) % 3
            read { stage.turn(deck, Backward) }
            repeat(45) { frame() }
            assertEquals("dealt $frames frames in", rest, read { stage.coverLeft(deck, 1) } ?: Float.NaN, 0.01f)
            (0..2).filter { it != deck }.forEach { other ->
                assertNull("$other is still there", read { stage.coverLeft(other, 0) ?: stage.coverLeft(other, 1) })
            }
        }
    }

    @Test
    fun should_askForNoMoreFrames_when_theTurnIsOver() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        read { stage.turn(1, Forward) }
        repeat(3) { frame() }
        assertTrue("the slide itself asks for frames", timeUntilNothingMoves() > 100)
        assertNull("only one deck is left", read { stage.coverLeft(0, 1) })
        assertEquals(0L, timeUntilNothingMoves())
    }

    /** Lets the clock run for as long as anything waits for a frame; how long that was, ms. */
    private fun timeUntilNothingMoves(): Long {
        val from = rule.mainClock.currentTime
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        return rule.mainClock.currentTime - from
    }

    @Test
    fun should_openNothing_when_theLeavingDeckIsTapped() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        val rest = read { stage.coverLeft(0, 1) }!!
        val button = rule.onNodeWithText("Go to album").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { click(button) }
        assertEquals("a card at rest opens", listOf(stage.id(0, 1)), read { stage.opened.toList() })

        read { stage.turn(1, Forward) }
        var taps = 0
        repeat(40) {
            frame()
            val off = (read { stage.coverLeft(0, 1) } ?: return@repeat) - rest
            if (off < -2f && button.x + off > 2f) {
                rule.onRoot().performTouchInput { click(button + Offset(off, 0f)) }
                taps++
            }
        }
        assertTrue("tapped it on its way", taps > 0)
        assertEquals("the leaving deck is out of reach", 1, read { stage.opened.size })
        rule.onRoot().performTouchInput { click(button) }
        assertEquals(stage.id(1, 0), read { stage.opened.last() })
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
        val dotsRest = dotsLeft()
        drag(-12f, 4)
        val pulled = read { stage.coverLeft(0, 1) }!!
        val dotsPulled = dotsLeft()
        assertTrue("the dots lean with it: $dotsRest → $dotsPulled", dotsPulled < dotsRest - 1f)
        assertTrue("the card gives under the finger: $rest → $pulled", pulled < rest - 2f)

        letGo()
        val dots = mutableListOf(dotsPulled)
        val lefts = List(40) {
            frame()
            dots += dotsLeft()
            read { stage.coverLeft(0, 1) }!!
        }
        assertEquals("the pull was too short to turn the deck", emptyList<MemoryDeckDirection>(), stage.asked)
        assertTrue("jumps home: $lefts", abs(lefts[0] - pulled) < (rest - pulled) / 2f)
        lefts.zipWithNext { a, b -> assertTrue("$lefts", b >= a - 0.1f) }
        assertEquals(rest, lefts.last(), 0.01f)
        dots.zipWithNext { a, b ->
            assertTrue("the dots jump: $dots", b >= a - 0.1f && b - a < (dotsRest - dotsPulled) * 0.4f)
        }
        assertEquals(dotsRest, dots.last(), 0.01f)
        assertEquals("nothing moves any more", 0L, timeUntilNothingMoves())
    }

    private fun dotsLeft(): Float =
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .fetchSemanticsNodes().first().positionInRoot.x

    @Test
    fun should_askOncePerDrag_when_theDeckDoesNotCome() {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        pullUntilAsked(stage)
        read { stage.fail() }
        repeat(2) { frame() }

        // the same finger goes on, by more than another trigger
        drag(-12f, 14)
        assertEquals("the drag has had its deck", listOf(Forward), read { stage.asked.toList() })

        letGo()
        repeat(40) { frame() }
        assertEquals("nor does its release ask", listOf(Forward), read { stage.asked.toList() })
        pullUntilAsked(stage, times = 2)
    }

    private fun pullUntilAsked(stage: MemoriesDeckStage, times: Int = 1, dx: Float = -12f) {
        var moves = 0
        while (read { stage.asked.size } < times) {
            drag(dx, 1)
            assertTrue("never asked", ++moves < 40)
        }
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

    @Test
    fun should_pushTheOldDeckOn_when_theArrivingOneIsSwipedForward() = swipedDuringATurn(Forward)

    @Test
    fun should_pushTheOldDeckOn_when_theArrivingOneIsSwipedBackward() = swipedDuringATurn(Backward)

    /** A second flick lands on the arriving deck while it slides in: its pages and the old one never overlap. */
    private fun swipedDuringATurn(direction: MemoryDeckDirection) {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        if (direction == Backward) swipeToFirstCard()
        val sign = if (direction == Forward) 1f else -1f
        // the pages that meet, and the arriving deck's next one
        val old = if (direction == Forward) 1 else 0
        val first = 1 - old
        val rest = read { stage.coverLeft(0, old) }!!
        var deck = 0
        for (framesIn in 4..8) {
            val next = (deck + 1) % 3
            assertEquals("starts at rest", rest, read { stage.coverLeft(deck, old) } ?: Float.NaN, 0.01f)
            read { stage.turn(next, direction) }
            repeat(framesIn) { frame() }
            var swiped = 0
            fun check() {
                val leaving = read { stage.coverLeft(deck, old) } ?: return
                val arriving = read { stage.coverLeft(next, first) } ?: return
                assertEquals("$framesIn frames in: $leaving and $arriving", sign * width, arriving - leaving, 0.6f)
                if (read { stage.coverLeft(next, old) } != null) swiped++
            }
            check()
            repeat(3) {
                drag(-sign * 30f, 1)
                check()
            }
            rule.onRoot().performTouchInput { up() }
            down = false
            repeat(60) {
                frame()
                check()
            }
            assertTrue("swiped while the old deck was there", swiped > 2)
            assertNull("the old deck is gone", read { stage.coverLeft(deck, old) })
            // the swipe took the deck on to the page the next turn starts from
            deck = next
        }
        assertEquals(rest, read { stage.coverLeft(deck, old) }!!, 0.01f)
    }

    private fun swipeToFirstCard() {
        drag(30f, 6)
        rule.onRoot().performTouchInput { up() }
        down = false
        repeat(60) { frame() }
    }

    @Test
    fun should_joinTheSwipedPage_when_dealtForwardUnderTheFinger() = dealtBetweenPages(Forward, held = true)

    @Test
    fun should_joinTheSwipedPage_when_dealtBackwardUnderTheFinger() = dealtBetweenPages(Backward, held = true)

    @Test
    fun should_joinTheSwipedPage_when_dealtForwardAfterTheRelease() = dealtBetweenPages(Forward, held = false)

    @Test
    fun should_joinTheSwipedPage_when_dealtBackwardAfterTheRelease() = dealtBetweenPages(Backward, held = false)

    /** Asked for a deck, then on the way back to the card before when it comes. */
    private fun dealtBetweenPages(direction: MemoryDeckDirection, held: Boolean) {
        val stage = MemoriesDeckStage(400, 800)
        show(stage)
        val sign = if (direction == Forward) 1f else -1f
        val outer = if (direction == Forward) 1 else 0
        val inner = 1 - outer
        if (direction == Backward) swipeToFirstCard()
        val rest = read { stage.coverLeft(0, outer) }!!
        pullUntilAsked(stage, dx = -sign * 12f)
        drag(sign * 20f, 10)
        if (!held) {
            rule.onRoot().performTouchInput { up() }
            down = false
            repeat(3) { frame() }
        }
        val before = read { stage.coverLeft(0, outer) }!!
        assertTrue("between two pages: $before", sign * (before - rest) in width * 0.3f..width * 0.97f)

        read { stage.turn(1, direction) }
        val lefts = mutableListOf(before)
        repeat(60) { i ->
            if (held && i in 1..4) drag(sign * 20f, 1) else frame()
            val leaving = read { stage.coverLeft(0, outer) } ?: return@repeat
            lefts += leaving
            read { stage.coverLeft(1, inner) }?.let {
                assertEquals("frame $i: $leaving and $it", sign * width, it - leaving, 0.6f)
            }
        }
        assertTrue("jumps when the deck comes: $lefts", abs(lefts[1] - before) < width * 0.1f)
        lefts.drop(1).zipWithNext { a, b -> assertTrue("turns round: $lefts", sign * (b - a) <= 1f) }
        assertEquals(rest, read { stage.coverLeft(1, inner) }!!, 0.01f)
        assertNull(read { stage.coverLeft(0, outer) ?: stage.coverLeft(0, inner) })
        assertEquals("one turn per pull", listOf(direction), read { stage.asked.toList() })
    }

    private var down = false

    /** Held still a while first, so the release is no fling. */
    private fun letGo() {
        rule.onRoot().performTouchInput { advanceEventTime(300); move(); up() }
        down = false
    }

    /** [moves] moves of [dx], a frame each, on the finger already down (or put down for the first). */
    private fun drag(dx: Float, moves: Int) {
        if (!down) {
            down = true
            rule.onRoot().performTouchInput {
                down(Offset(width * (if (dx < 0f) 0.8f else 0.2f), height * 0.4f))
                // past the slop
                moveBy(Offset(if (dx < 0f) -24f else 24f, 0f))
            }
            frame()
        }
        repeat(moves) {
            rule.onRoot().performTouchInput { moveBy(Offset(dx, 0f)) }
            frame()
        }
    }
}
