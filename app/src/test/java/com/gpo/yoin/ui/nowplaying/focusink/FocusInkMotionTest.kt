package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Focus v15's line timing and track change, against the prototype's `frame()` / `trStep()` rules. */
class FocusInkMotionTest {

    /** The prototype's own clock: a line every 4.6 s. */
    private class FixedClock(override val lineCount: Int, val lineSec: Double = 4.6) : FocusSongClock {
        override fun startSec(i: Int) = i * lineSec
    }

    private val clock = FixedClock(20)
    private val metrics = List(20) { FocusLineMetric(heightDp = 27f * 1.24f, widthDp = 200f) }

    /** The prototype's phone (412 × 915): window from 495, PAUSE row at 694. */
    private val frame = FocusLyricFrame(winTop = 495f, winBottom = 808f, row1 = 694f, lyricX = 28f, lyricWidth = 356f)

    private fun at(t: Double, reduced: Boolean = false, track: FocusTrackPhase = FocusTrackPhase.None) =
        focusLineStates(clock, metrics, frame, t, reduced, track)

    @Test
    fun should_keepThreeSungLinesAndTheFullTabletWindow() {
        val tablet = frame.copy(winTop = 90f, winBottom = 735f, row1 = 711f, history = 3, edgeFade = 1f)
        val lines = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 0.2)
        assertTrue(lines.single { it.rel == -4 }.exitOn)
        assertTrue(lines.filter { it.rel in -3..-1 }.count { !it.exitOn } == 3)
        assertTrue(lines.any { it.rel >= 7 })
        val settled = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 2.0)
        assertEquals(90f, settled.single { it.rel == -3 }.y, 0.01f)
        val original = focusLineStates(clock, metrics, tablet.copy(history = 1), clock.startSec(5) + 2.0)
        val step = metrics.first().heightDp * 0.875f + FocusInkParams.Gap.toFloat()
        assertEquals(original.single { it.rel == 0 }.y + 2 * step, settled.single { it.rel == 0 }.y, 0.01f)
    }

    @Test
    fun should_stirAtTheNewLine_evenBeforeAnyLineHasLeft() {
        fun arrival(period: Double, reduced: Boolean = false): List<FocusStir> {
            val lines = focusLineStates(FixedClock(20, period), metrics, frame, .18, reduced)
            return focusStirs(lines, metrics, frame, trackOn = false)
        }
        val opening = arrival(4.0)
        assertEquals(2, opening.size)
        assertTrue(opening.last().cy > opening.first().cy)
        val slow = opening.first()
        assertTrue(slow.amp > 0f)
        assertTrue(slow.cy > frame.winTop)
        assertTrue(arrival(.5).single().amp < slow.amp)
        assertTrue(arrival(4.0, reduced = true).isEmpty())
        assertTrue(focusStirs(at(2.5), metrics, frame, false).isEmpty())
    }

    @Test
    fun should_stirAtTheLowestEnteringPhraseAndVaryTheCurrentOrigin() {
        val lines = at(clock.startSec(5) + .35)
        val current = lines.single { it.rel == 0 }
        val first = lines.first { it.rel == 1 }.copy(entry = .5f, opacityIn = 1f)
        val last = lines.first { it.rel == 2 }.copy(entry = .5f, opacityIn = 1f)
        val stirs = focusStirs(listOf(current, first, last), metrics, frame, false)
        assertEquals(2, stirs.size)
        assertTrue(stirs.last().cy > last.yCenter)
        assertTrue(stirs.last().amp in .01f..stirs.first().amp)
        val other = focusStirs(listOf(current.copy(index = 6)), metrics, frame, false)
        assertTrue(kotlin.math.abs(stirs.first().cx - other.first().cx) > 20f)
        assertTrue(focusStirs(at(4.7, reduced = true), metrics, frame, false).isEmpty())
    }

    @Test
    fun should_limitStirsDuringRapidChangesAndTrackSwaps() {
        for (period in listOf(.35, .6, 1.0, 4.6)) {
            val song = FixedClock(20, period)
            for (step in 1..100) {
                val lines = focusLineStates(song, metrics, frame, period * (4 + step * .05))
                assertTrue(focusStirs(lines, metrics, frame, true).size <= 2)
                assertTrue(focusStirs(lines, metrics, frame, false).size <= if (period < .8) 2 else 3)
            }
        }
    }

    @Test
    fun should_keepDenseLinesContinuous_andLimitOverlappingExits() {
        for (interval in listOf(0.4, 0.6, 0.8, 1.0)) {
            val fast = FixedClock(metrics.size, interval)
            val change = fast.startSec(10)
            val before = focusLineStates(fast, metrics, frame, change - 1e-6).associateBy { it.index }
            val after = focusLineStates(fast, metrics, frame, change)
            for (line in after.filter { it.index in 7..11 }) {
                val previous = before.getValue(line.index)
                assertEquals(previous.y, line.y, 0.001f)
                assertEquals(previous.scale, line.scale, 0.001f)
            }
            assertTrue(after.count { it.exitOn } <= 2)
            assertTrue(after.filter { it.exitOn }.all { it.stirStrength < 1f })
        }
    }

    @Test
    fun should_easeAndSmoothstep_likeThePrototype() {
        assertEquals(0.0, focusEase(0.0), 0.0)
        assertEquals(1.0, focusEase(1.0), 0.0)
        assertEquals(1 - 0.125, focusEase(0.5), 1e-12)
        assertEquals(0.5, sstep(0.0, 1.0, 0.5), 1e-12)
        assertEquals(1.0, sstep(0.0, 0.16, 0.5), 0.0)
    }

    @Test
    fun should_restTheJustSungLineAtTheWindowTop_when_theScrollHasSettled() {
        val lines = at(5 * 4.6 + FocusInkParams.ScrollSec + 0.1)
        val sung = lines.first { it.rel == -1 }
        val current = lines.first { it.rel == 0 }
        assertEquals(495f, sung.y, 0.01f)
        assertEquals(1f, current.cur, 1e-6f)
        assertEquals(1f, current.scale, 1e-6f)
        assertEquals(0f, sung.cur, 1e-6f)
        // the current line sits a rest line + gap under the window top
        val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
        assertEquals(495f + 27f * 1.24f * sR + 13f, current.y, 0.01f)
    }

    @Test
    fun should_bleedTheLeavingLineInPlaceAtOnce_when_aLineChanges() {
        val lines = at(5 * 4.6 + 0.1)
        val leaving = lines.first { it.rel == -2 }
        assertTrue(leaving.exitOn)
        assertEquals((0.1 / FocusInkParams.ExitDur).toFloat(), leaving.soak, 1e-6f)
        assertEquals(sstep(0.0, 0.16, 0.1).toFloat(), leaving.start, 1e-6f)
        // its loose ink rides the pool's current to the right
        assertTrue(leaving.advX > 0f)
        // and it is gone once the soak has run (2.2 s), before the next line leaves
        val later = at(5 * 4.6 + FocusInkParams.ExitDur + 0.05)
        assertTrue(later.none { it.index == leaving.index && it.rel <= -3 })
    }

    @Test
    fun should_gatherTheNewLineOutOfTheInk_when_itRisesBehindThePauseRow() {
        val early = at(5 * 4.6 + 0.1).filter { it.entry > 0f }
        assertEquals(1, early.size)
        val entering = early.single()
        assertTrue(entering.rel >= 1)
        val settled = at(5 * 4.6 + FocusInkParams.EnDur + 0.01).first { it.index == entering.index }
        assertEquals(0f, settled.entry, 0f)
        // nothing below the PAUSE row is drawn
        assertTrue(at(5 * 4.6 + 2.0).all { it.rel < 1 || it.y < frame.row1 + FocusInkParams.Emerge })
    }

    @Test
    fun should_flattenToTheHierarchy_when_r3() {
        val lines = at(5 * 4.6 + 2.0)
        assertEquals(0f, lines.first { it.rel == 0 }.tone, 0f)
        assertEquals(0.05f, lines.first { it.rel == 1 }.tone, 0f)
        // the prototype measures distance from the line after the current one: the just-sung line is 2 away
        assertEquals(0.09f, lines.first { it.rel == -1 }.tone, 0f)
        assertEquals(0.05f, lines.first { it.rel == 2 }.tone, 0f)
        assertEquals(0.09f, lines.first { it.rel == 3 }.tone, 0f)
    }

    @Test
    fun should_showAStillFrame_when_motionIsReduced() {
        val lines = at(5 * 4.6 + 0.05, reduced = true)
        assertEquals(1f, lines.first { it.rel == 0 }.cur, 0f)
        assertTrue(lines.filter { it.rel <= -2 }.all { it.soak == 1f })
        assertTrue(lines.all { it.entry == 0f })
    }

    @Test
    fun should_followRealTimestamps_when_linesAreUneven() {
        val uneven = object : FocusSongClock {
            val starts = doubleArrayOf(0.0, 1.0, 1.5, 6.0, 7.0)
            override val lineCount = starts.size
            override fun startSec(i: Int) = starts[i]
        }
        assertEquals(-1, uneven.lineAt(-0.5))
        assertEquals(2, uneven.lineAt(1.7))
        assertEquals(4, uneven.lineAt(99.0))
        // line 0 left when line 2 started (1.5 s): at 2.0 s it has soaked 0.5 s
        val lines = focusLineStates(uneven, List(5) { metrics[0] }, frame, 2.0)
        assertEquals((0.5 / FocusInkParams.ExitDur).toFloat(), lines.first { it.index == 0 }.soak, 1e-6f)
    }

    @Test
    fun should_letGoThenGather_when_theTrackChanges() {
        val tc = FocusTrackChange()
        tc.request(1)
        assertTrue(tc.begin(reducedMotion = false))
        var swaps = 0
        var t = 0.0
        while (tc.on && t < 5) {
            if (tc.step(1 / 60.0)) {
                swaps++
                assertEquals(FocusInkParams.SwapAt, tc.m, 0.02)
                assertEquals(-0.15f, tc.paletteSpread, 0.01f)
            }
            t += 1 / 60.0
        }
        assertEquals(1, swaps)
        assertEquals(FocusInkParams.TrDur, t, 0.05)
        assertTrue(tc.lingerOn)
        // most of the pool turns in the first ~16% of the linger, the last pockets by its end
        while (tc.linger < FocusInkParams.TrLinger * 0.16) tc.step(1 / 60.0)
        assertEquals(-0.15f + 1.3f * 0.66f, tc.paletteSpread, 0.02f)
        repeat((FocusInkParams.TrLinger * 60).toInt()) { tc.step(1 / 60.0) }
        assertFalse(tc.lingerOn)
        assertEquals(2f, tc.paletteSpread, 0f)
        // the stir settles on its target, critically damped
        assertEquals(FocusInkParams.TrSpin, tc.spin, 1e-3)
    }

    @Test
    fun should_keepTheTypesToneUntilThePoolHasTurned_when_thePaperChangesSides() {
        val tc = FocusTrackChange()
        assertEquals("at rest it is the song's own", 1f, tc.typeTurn, 0f)
        tc.begin(reducedMotion = false)
        while (!tc.step(1 / 60.0)) Unit
        // the frame the covers change hands the pool is still the old song's: so is the type
        assertEquals(0f, tc.typeTurn, 0f)
        assertEquals(0f, tc.lineTurn, 0f)
        var last = 0f
        var turned = Double.NaN
        repeat(120) {
            tc.step(1 / 60.0)
            assertTrue(tc.typeTurn >= last && tc.lineTurn >= tc.typeTurn)
            assertTrue("never in one frame", tc.typeTurn - last < 0.2f)
            // it waits for half the pool, and not for the last pockets
            if (tc.paletteSpread < 0.4f) assertEquals(0f, tc.typeTurn, 0f)
            last = tc.typeTurn
            if (turned.isNaN() && last >= 1f) turned = tc.linger
        }
        assertTrue("turned by $turned s", turned in 0.8..1.3)
        tc.settle()
        assertEquals(1f, tc.typeTurn, 0f)
    }

    @Test
    fun should_staggerTheOldWordsAndTheNew_when_theTrackChanges() {
        val oldPhase = FocusTrackPhase(old = true, m = 0.3f)
        val lines = at(5 * 4.6 + 2.0, track = oldPhase)
        assertTrue(lines.all { it.exitOn })
        // the lines above let go first
        val sung = lines.first { it.rel == -1 }
        val next = lines.first { it.rel == 1 }
        assertTrue(sung.soak > next.soak)
        val newPhase = FocusTrackPhase(new = true, m = 0.8f)
        val gathering = at(0.9, track = newPhase)
        assertTrue(gathering.filter { it.rel >= -1 }.all { it.trackEntry && it.entry > 0f })
    }

    @Test
    fun should_cutWithoutAnimation_when_reducedMotionBeginsAChange() {
        val tc = FocusTrackChange()
        assertTrue(tc.begin(reducedMotion = true))
        assertFalse(tc.on)
        assertEquals(FocusTrackPhase.None, tc.phase)
    }

    @Test
    fun should_hashLikeThePrototype_when_seeding() {
        // FNV-1a over code points, 32-bit, as `hashStr`
        assertEquals(0x811C9DC5.toInt(), focusHash(""))
        assertEquals(0xE40C292C.toInt(), focusHash("a"))
    }

    @Test
    fun should_growTheWetLinesQuad_onTheSideItsInkDrifts() {
        val lines = at(5 * 4.6 + 1.0)
        val leaving = lines.first { it.rel == -2 }
        val box = focusLineBox(leaving, metrics[leaving.index], frame, 2.625f)
        val quad = focusLineQuad(box, leaving)
        assertTrue(quad[2] > box[2] + 48f)
        val still = lines.first { it.rel == 0 }
        val b2 = focusLineBox(still, metrics[still.index], frame, 2.625f)
        assertTrue(focusLineQuad(b2, still).contentEquals(b2))
        assertNull(lines.firstOrNull { it.y > frame.winBottom + 10 })
    }

    @Test
    fun should_keepALineTooTallToWait_offTheTitle_asItBecomesTheCurrentOne() {
        // (a system type of 200 %: eight rows, taller than the window over the title)
        val tall = metrics.toMutableList().also { it[1] = FocusLineMetric(heightDp = 340f, widthDp = 300f) }
        val phone = frame.copy(wholePhraseEntry = true, topGone = 420f)
        val from = clock.startSec(1)
        for (step in 0..200) {
            val line = focusLineStates(clock, tall, phone, from + step * .01).single { it.index == 1 }
            val over = line.y + tall[1].heightDp * line.scale - phone.winBottom
            if (over > 20f) assertTrue("over the title by $over dp at ${step * 10} ms", line.opacityIn < .05f)
        }
        val rest = focusLineStates(clock, tall, phone, from + 2.5).single { it.index == 1 }
        assertEquals(1f, rest.opacityIn, .001f)
        assertTrue(rest.y + tall[1].heightDp <= phone.winBottom)
    }

    @Test
    fun should_showTheCurrentLine_whateverTheHeightOfTheOneBefore() {
        val tall = metrics.toMutableList().also { m -> for (i in 3..5) m[i] = FocusLineMetric(heightDp = 460f, widthDp = 300f) }
        val phone = frame.copy(wholePhraseEntry = true, topGone = 420f)
        for (i in 3..6) {
            // (coming up from under the one before, never down from over the cover)
            val first = (1..150).firstNotNullOf { step ->
                focusLineStates(clock, tall, phone, clock.startSec(i) + step * .01).firstOrNull { it.index == i && it.opacityIn > .05f }
            }
            val line = focusLineStates(clock, tall, phone, clock.startSec(i) + 2.5).single { it.rel == 0 }
            assertEquals(i, line.index)
            assertTrue("${first.y} then ${line.y}", first.y >= line.y - 1f)
            assertEquals(1f, line.opacityIn, .001f)
            assertTrue(line.y + tall[i].heightDp <= phone.winBottom)
        }
    }

    @Test
    fun should_leaveBehindWhatIsReallyInThePool_when_theNextChangeComesEarly() {
        fun inks(l: Double) = Triple(List(4) { doubleArrayOf(l, .01, .02) }, doubleArrayOf(.3, .6, .9), doubleArrayOf(l, 0.0, 0.0))
        val navy = inks(.2)
        val paper = inks(.9)
        // hardly begun: the pool is navy still, whatever song is on by now; done: paper
        assertEquals(.2, focusInksInPool(navy, paper, -.15f).first[0][0], 1e-9)
        assertEquals(.55, focusInksInPool(navy, paper, .5f).first[3][0], 1e-9)
        assertEquals(.9, focusInksInPool(navy, paper, 2f).third[0], 1e-9)
    }
}
