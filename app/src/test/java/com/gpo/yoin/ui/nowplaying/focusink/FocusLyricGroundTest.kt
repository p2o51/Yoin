package com.gpo.yoin.ui.nowplaying.focusink

import com.gpo.yoin.ui.nowplaying.focusKeysAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The ground under the line being sung: the ink comes up over a cover's foot that would swallow the type. */
class FocusLyricGroundTest {

    private val lh = (FocusInkParams.FsActive * FocusInkParams.LineHeight).toFloat()
    private val frame = FocusLyricFrame(winTop = 442f, winBottom = 813f, row1 = 694f, lyricX = 24f, lyricWidth = 364f, emergeAt = 797f, topGone = 430f)
    private val clock = object : FocusSongClock {
        override val lineCount = 12
        override fun startSec(i: Int) = i * 4.0
    }
    private val metrics = List(clock.lineCount) { FocusLineMetric(heightDp = if (it % 3 == 1) 2 * lh else lh, widthDp = 300f) }

    private fun contrast(a: Double, b: Double) = (max(a, b) + 0.05) / (min(a, b) + 0.05)

    @Test
    fun thePapersInkCarriesTheCurrentLine_onAnyPaper() {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val paper = doubleArrayOf(r / 255.0, g / 255.0, b / 255.0)
            val dark = relativeLuminance(paper) < .18
            // the shader deepens dark type (light type goes lighter) over a ground this near it; the palette's own here
            val ink = if (dark) doubleArrayOf(1.0, .99, .965) else doubleArrayOf(.025, .035, .055)
            val ground = focusSungGround(paper, dark)
            val c = contrast(relativeLuminance(ink), relativeLuminance(ground))
            assertTrue("paper $r $g $b: $c", c >= 4.5)
        }
        // a paper that carries it already is left alone
        val pale = doubleArrayOf(.9, .85, .8)
        assertTrue(focusSungGround(pale, false) === pale)
    }

    @Test
    fun theBedRunsFromTheFirstLine_andFollowsThemWithoutAJump() {
        assertNull(focusInkBed(emptyList(), frame))
        var last: FloatArray? = null
        for (tick in 60..1200) {
            val lines = focusLineStates(clock, metrics, frame, tick / 60.0)
            val current = lines.first { it.rel == 0 }
            val bed = focusInkBed(lines, frame)!!
            assertTrue("starts above it is whole", bed[0] < bed[1])
            if (current.cur > 0.99f) assertTrue("whole under the current line at ${tick / 60.0}", bed[1] <= current.y)
            last?.let { assertTrue("jumps ${bed[1] - it[1]} at ${tick / 60.0}", abs(bed[1] - it[1]) < 12f) }
            last = bed
        }
    }

    @Test
    fun theGroundTakesInBothLines_throughALineChange() {
        var last: FloatArray? = null
        for (tick in 60..1200) {
            val lines = focusLineStates(clock, metrics, frame, tick / 60.0)
            val box = focusSungBox(lines, metrics, emptyList(), frame)!!
            for (l in lines.filter { it.cur > 0.5f && it.opacityIn > 0.5f }) {
                assertTrue(box[1] <= l.y + 1f && box[3] >= l.y + metrics[l.index].heightDp * l.scale - 1f)
            }
            last?.let { assertTrue("jumps at ${tick / 60.0}", abs(box[1] - it[1]) < 12f && abs(box[3] - it[3]) < 12f) }
            last = box
        }
        assertEquals(1f, last!![4], 0.01f)
    }

    @Test
    fun theKeysAreNeverDrawnOverALineOnItsWayOut() {
        val lines = focusLineStates(clock, metrics, frame, 10.0)
        val under = lines.first { it.rel > 0 }.copy(y = 690f, opacityIn = 1f)
        for (step in 0..20) {
            val shown = step / 20f
            val line = focusWholeLines(listOf(under), metrics, frame, shown).single().opacityIn
            assertTrue("keys ${focusKeysAlpha(1f - shown)}, line $line", minOf(line, focusKeysAlpha(1f - shown)) == 0f)
        }
        assertEquals(1f, focusKeysAlpha(0f), 0f)
    }

    @Test
    fun aLineRunUpOntoTheCover_fadesWhole() {
        val lines = focusLineStates(clock, metrics, frame, 10.0)
        val resting = lines.first { it.rel < 0 && !it.exitOn }
        fun at(y: Float) = focusWholeLines(listOf(resting.copy(y = y, opacityIn = 1f)), metrics, frame, 0f).single().opacityIn
        assertEquals(1f, at(442f), 0f)
        assertEquals(0f, at(430f), 0f)
        assertTrue(at(436f) in 0.1f..0.9f)
        // a leaving block of several rows as well: not one row after the other
        val leaving = focusWholeLines(listOf(resting.copy(y = 429f, exitOn = true, opacityIn = 1f)), metrics, frame, 0f).single()
        assertEquals(0f, leaving.opacityIn, 0f)
        // and it takes the bed no further up the cover
        val high = focusInkBed(listOf(resting.copy(y = 200f, opacityIn = 1f), resting.copy(y = 442f, opacityIn = 1f)), frame)!!
        assertTrue("the bed is whole from ${high[1]}", high[1] > 425f)
    }
}
