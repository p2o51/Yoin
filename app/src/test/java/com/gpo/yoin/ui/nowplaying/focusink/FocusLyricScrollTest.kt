package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Dragging the progress bar in Focus (51: the lyrics moved in steps, the normal list doesn't): the stack slides
 * to the line under the finger, has no jump on release, and never runs ahead of its glyphs.
 */
class FocusLyricScrollTest {

    private val lines = 60
    private val clock = object : FocusSongClock {
        override val lineCount = lines
        override fun startSec(i: Int) = 2.0 + i * 3.2
    }

    // one, two and three rows
    private val metrics = List(lines) { FocusLineMetric(heightDp = 34f * (1 + it % 3), widthDp = 300f) }
    private val frame = FocusLyricFrame(winTop = 400f, winBottom = 760f, row1 = 640f, lyricX = 28f, lyricWidth = 356f)
    private val dt = 1 / 60.0

    /** Plays [sec] (the finger's or the player's time per frame) and returns each frame's lines. */
    private class Run(val clock: FocusSongClock, val metrics: List<FocusLineMetric>, val frame: FocusLyricFrame) {
        val scroll = FocusLyricScroll()
        val frames = ArrayList<List<FocusLineState>>()
        val place = ArrayList<Float>()

        fun step(sec: Double, dt: Double, scrubbing: Boolean, jumped: Boolean = false, reduced: Boolean = false, held: IntRange? = null, old: Boolean = false) {
            val at = if (old) Float.NaN else scroll.step(dt, clock, sec, scrubbing, jumped, reduced, held, above = 2, below = 3)
            frames += focusLineStates(clock, metrics, frame, sec, reduced, scroll = at, calmBefore = scroll.calmBefore)
            place += if (at.isNaN()) focusScrollPose(clock, sec, scroll.calmBefore) else at
        }

        /** The most a line in sight moves between two frames (dp). */
        fun maxStep(from: Int = 1): Float = (from until frames.size).maxOf { f ->
            val was = frames[f - 1].filter { it.seen() }.associateBy { it.index }
            frames[f].filter { it.seen() && it.index in was }.maxOfOrNull { abs(it.y - was.getValue(it.index).y) } ?: 0f
        }

        private fun FocusLineState.seen() = opacityIn * entryOp * (1f - soak) > 0.05f
    }

    private fun run() = Run(clock, metrics, frame)

    /** A drag from [from] to [to] seconds over [frames] frames; the finger reports every other frame. */
    private fun Run.drag(from: Double, to: Double, frames: Int, reduced: Boolean = false, held: (Double) -> IntRange? = { null }, old: Boolean = false) {
        for (f in 0 until frames) {
            val sec = from + (to - from) * ((f / 2) * 2) / (frames - 1)
            step(sec, dt, scrubbing = true, reduced = reduced, held = held(sec), old = old)
        }
    }

    private fun Run.play(from: Double, frames: Int, old: Boolean = false) {
        for (f in 0 until frames) step(from + f * dt, dt, scrubbing = false, old = old)
    }

    @Test
    fun should_slideWithTheFinger_insteadOfSteppingFromLineToLine() {
        for ((from, to) in listOf(20.0 to 90.0, 120.0 to 60.0)) {
            val now = run().apply { play(from - 1, 60); drag(from, to, 110) }
            val before = run().apply { play(from - 1, 60, old = true); drag(from, to, 110, old = true) }
            assertTrue("the clock alone steps ${before.maxStep()} dp", before.maxStep() > 80f)
            assertTrue("$from to $to: a frame moves the lines ${now.maxStep()} dp", now.maxStep() < 36f)
            // and it keeps up: never more than a couple of lines behind
            assertTrue(abs(now.place.last() - clock.lineAt(to)) < 2.5f)
        }
    }

    @Test
    fun should_settleWithoutAJump_andPlayOnFromThere() {
        val r = run()
        r.play(19.0, 60)
        r.drag(20.0, 70.3, 90)
        val released = r.frames.size
        r.play(70.3, 240)
        // it goes on slowing down from the drag's own speed
        assertTrue("after the release a frame moves the lines ${r.maxStep(released)} dp", r.maxStep(released) < 36f)
        assertFalse("the clock has the lines again", r.scroll.on)
        // the handover and the next line's own scroll
        val still = r.frames.size - 180
        assertTrue(r.maxStep(still) < 12f)
        assertEquals(clock.lineAt(70.3 + 239 * dt).toFloat(), r.place.last(), 1f)
    }

    @Test
    fun should_restInExactlyTheClocksPose_when_itHandsBack() {
        val sec = clock.startSec(20) + 1.4
        val r = run()
        r.drag(30.0, sec, 40)
        var f = 0
        while (r.scroll.on && f++ < 300) r.step(sec, dt, scrubbing = false)
        assertFalse(r.scroll.on)
        val carried = r.frames[r.frames.size - 2]
        val own = r.frames.last()
        fun seen(l: List<FocusLineState>) = l.filter { it.opacityIn * it.entryOp * (1f - it.soak) > 0.02f }
        assertEquals(seen(own).map { it.index }, seen(carried).map { it.index })
        for ((a, b) in seen(own).zip(seen(carried))) {
            assertEquals("line ${a.index}", a.y, b.y, 0.5f)
            assertEquals(a.cur, b.cur, 0.02f)
        }
        // a line it was carried past has no exit left to play in the ink
        assertTrue(own.none { it.exitOn && it.soak < 1f })
    }

    @Test
    fun should_makeNoInkOfTheLinesItPasses() {
        val r = run().apply { drag(20.0, 90.0, 80) }
        assertTrue(r.frames.drop(1).all { f -> f.none { it.exitOn || it.entry > 0f } })
    }

    @Test
    fun should_neverLeaveTheLinesWhoseGlyphsAreDrawn_onASweepAcrossTheSong() {
        // the drawing is twelve frames behind the finger
        for ((from, to) in listOf(3.0 to 190.0, 190.0 to 3.0)) {
            val r = run()
            val asked = ArrayDeque<IntRange>()
            var held = clock.lineAt(from).let { (it - 4).coerceAtLeast(0)..(it + 5).coerceAtMost(lines - 1) }
            for (f in 0 until 60) {
                val sec = from + (to - from) * (f / 21.0).coerceAtMost(1.0)
                asked += focusCarriedWindow(clock.lineAt(sec), 2, 3, lines)
                if (asked.size > 12) held = asked.removeFirst()
                r.step(sec, dt, scrubbing = f < 22, jumped = false, held = held)
                val shown = r.frames.last().filter { it.opacityIn * it.entryOp > 0.05f && it.rel in -1..2 }
                assertTrue("frame $f: no lyric", shown.isNotEmpty())
                assertTrue("frame $f: ${shown.map { it.index }} of $held", shown.all { it.index in held })
            }
            assertEquals(clock.lineAt(to).toFloat(), r.place.last(), 0.6f)
        }
    }

    @Test
    fun should_keepTheRowsInPlace_when_itSkipsAhead() {
        val r = run()
        r.step(3.0, dt, scrubbing = false)
        r.step(170.0, dt, scrubbing = true)
        // whole rows: the fraction of a line it was at is still there, so no line sits between two rows
        assertEquals(0f, r.place[1] - r.place[0] - Math.round(r.place[1] - r.place[0]), 0.35f)
        assertTrue(clock.lineAt(170.0) - r.place[1] <= 5.01f)
    }

    @Test
    fun should_cutToTheLine_withReducedMotion() {
        val r = run()
        r.drag(20.0, 60.0, 30, reduced = true)
        for (f in r.frames) assertEquals(1f, f.first { it.rel == 0 }.cur, 0f)
        assertEquals(clock.lineAt(60.0 - 40.0 / 29).toFloat(), r.place.last(), 1f)
    }

    @Test
    fun should_slideToASeekToo_when_theSongJumps() {
        val r = run()
        r.play(30.0, 60)
        val at = r.frames.size
        r.step(80.0, dt, scrubbing = false, jumped = true)
        assertTrue(r.scroll.on)
        r.play(80.0 + dt, 90)
        assertFalse(r.scroll.on)
        // (the first frame may skip whole rows; from then on it is a slide over the last five lines, ~340 dp)
        assertTrue("${r.maxStep(at + 1)} dp", r.maxStep(at + 1) < 80f)
    }
}
