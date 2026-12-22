package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.MotionScheme
import com.gpo.yoin.ui.nowplaying.focusBackReleaseVelocity
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The owner's back rule (YOI-65, `.claude/skills/predictive-back`): while the finger is down a surface
 * only moves a small preview, about the first 20% of its motion; the rest plays after release.
 */
class FocusBackPreviewTest {

    private fun inFocus() = FocusInkHandoff().apply { repeat(200) { step(1f, 1 / 60.0, false, null, Float.NaN) } }

    private val lines = (-2..12).map { rank ->
        FocusLineState(
            index = rank + 2, rel = rank, cur = if (rank == 0) 1f else 0f, scale = 1f,
            y = 120f + rank * 42f, yCenter = 136f + rank * 42f, soak = 0f, start = 0f, entry = 0f,
            opacityIn = 1f, advX = 0f, advY = 0f, exitOn = rank < -1, trackEntry = false, tone = 0f, pos = 0f,
        )
    }

    @Test
    fun clockDoesNotAdvanceToAnotherLyricWhenThePlayerStalls() {
        val clock = object : FocusSongClock {
            override val lineCount = 5
            override fun startSec(i: Int) = i * 2.0
        }
        assertEquals(1.2, clock.interpolatedTime(1.0, 1.2), 0.0001)
        assertEquals(0, clock.lineAt(clock.interpolatedTime(1.95, 9.0)))
        assertEquals(1, clock.lineAt(clock.interpolatedTime(2.0, 2.1)))
    }

    @Test
    fun committedExitMovesTheBlockToTheMeasuredRowAndHandsItOffOnce() {
        var center = 136f
        var alpha = 1f
        for (i in 100 downTo 0) {
            val en = focusEntry(i / 100f, outward = true)
            val shifted = focusReturnLines(lines, en.lyricReturnProgress()) { 320f + it * 42f }
            val current = shifted.first { it.rel == 0 }
            assertTrue(current.yCenter >= center)
            assertEquals(42f, shifted.first { it.rel == 1 }.yCenter - current.yCenter, 0.001f)
            center = current.yCenter
            val ho = focusHandover(en.e, true, true, false, true, outward = true)
            assertTrue(ho.lyricsOwned <= alpha)
            alpha = ho.lyricsOwned
            if (i <= 32) assertEquals(320f, center, 0.001f)
            assertEquals(lines, focusReturnLines(lines, en.lyricReturnProgress()) { Float.NaN })
        }
        assertEquals(0f, alpha, 0f)
    }

    /**
     * Tablet check at 640 x 360 dp: the list ended after the next line, Focus showed two more; its rows further
     * apart, that next line slid over the one after it on the way back.
     */
    @Test
    fun linesTheListHasNoRowForKeepTheirDistanceOnTheWayBack() {
        val order = lines.sortedBy { it.rel }
        val rows = order.map { it.rel }.filter { it in -1..1 }.associateWith { 180f + it * 84f }
        for (step in 1..10) {
            val shifted = focusReturnLines(lines, step / 10f) { rows[it] ?: Float.NaN }.sortedBy { it.rel }
            for ((above, below) in shifted.zipWithNext()) {
                assertTrue("rel ${below.rel} came too near at $step", below.yCenter - above.yCenter >= 42f - 0.001f)
            }
        }
    }

    @Test
    fun theListTakesOverOnlyAfterTheLinesHaveLanded() {
        for (i in 100 downTo 0) {
            val en = focusEntry(i / 100f, outward = true)
            if (focusReturnInkShare(en.e) < 1f) assertEquals(1f, en.lyricReturnProgress(), 0f)
        }
    }

    private val dt = 1 / 60.0

    private fun FocusInkHandoff.run(focus: Float, frames: Int, hz: Int = 60) =
        List(frames) { step(focus, 1.0 / hz, false, null, Float.NaN) }

    /** The spring the Expanded page collapses on ([YoinMotion.stageSettleSpring]), sampled per frame. */
    private fun stageSpring(hz: Int = 60): List<Float> {
        val a = TargetBasedAnimation(YoinMotion.stageSettleSpring(), Float.VectorConverter, 1f, 0f)
        return (1..hz).map { a.getValueFromNanos(it * 1_000_000_000L / hz) }
    }

    @Test
    fun theExitRunsOnTheSpringTheExpandedPageCollapsesOn() {
        for (hz in listOf(60, 90, 120)) {
            val exit = inFocus().run(0f, hz / 2, hz)
            for ((f, x) in exit.withIndex()) assertEquals("$hz Hz, frame $f", stageSpring(hz)[f].coerceAtLeast(0f), x, 0.02f)
            assertEquals(0f, exit.last(), 0f)
        }
    }

    @Test
    fun theExitMovesFromItsFirstFrame_andNeverJumps() {
        val h = inFocus()
        var last = h.entry(false).geo
        val steps = List(30) {
            h.step(0f, dt, false, null, Float.NaN)
            (last - h.entry(false).geo).also { _ -> last = h.entry(false).geo }
        }
        assertTrue("first frame ${steps[0]}", steps[0] > 0.05f)
        assertTrue("home in a third of a second, going one way", last == 0f && steps.all { it >= 0f })
        assertTrue("largest step ${steps.max()}", steps.max() < 0.3f)
        // the lyrics start with the cover, not after it
        assertTrue(focusEntry(0.97f, outward = true).lyricReturnProgress() > 0f)
    }

    @Test
    fun anEntryCaughtHalfWay_turnsRoundAtItsOwnSpeed() {
        for (hz in listOf(60, 90, 120)) {
            val h = FocusInkHandoff()
            val inward = h.run(1f, hz / 4, hz)
            val speed = inward.last() - inward[inward.size - 2]
            val out = h.run(0f, hz, hz)
            // at the turn the speed changes by no more than the spring's own pull over a frame
            val turn = out[0] - inward.last()
            assertTrue("$hz Hz: $speed then $turn", abs(turn - speed) < 0.6f * 60f / hz * 0.3f + 0.02f)
            assertEquals(0f, out.last(), 0f)
        }
    }

    @Test
    fun leavingCaughtHalfWay_comesBackInWithoutAJump() {
        val h = inFocus()
        h.run(0f, 6)
        val back = h.run(1f, 60)
        assertEquals(1f, back.last(), 0f)
        assertTrue(back.zipWithNext().all { (a, b) -> abs(b - a) < 0.12f })
    }

    @Test
    fun aFlickHandsItsSpeedOver_butOnlyWithinReason() {
        assertEquals(3f, focusBackReleaseVelocity(3f), 0f)
        assertEquals(-3f, focusBackReleaseVelocity(-3f), 0f)
        assertEquals(0f, focusBackReleaseVelocity(Float.NaN), 0f)
        // the card shrinks on at the finger's speed and turns home: never far past the preview's depth
        for (v in listOf(4f, 200f)) {
            val a = TargetBasedAnimation(YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard, MotionScheme.expressive()), Float.VectorConverter, 0.9f, 0f, focusBackReleaseVelocity(v))
            val path = listOf(0.9f) + (1..30).map { a.getValueFromNanos(it * 1_000_000_000L / 60) }
            // no faster over the first frame than the finger went, and no jump the other way
            assertTrue("$v: ${path[1] - path[0]}", path[1] - path[0] in -0.03f..focusBackReleaseVelocity(v) / 60f)
            assertTrue("$v: at most ${path.max()}", path.max() < 1.15f)
            assertEquals(0f, path.last(), 0.02f)
        }
    }

    @Test
    fun reducedMotion_crossFadesOverItsOwnTime() {
        val h = inFocus()
        val out = List(24) { h.step(0f, dt, true, null, Float.NaN) }
        assertEquals(0f, out.last(), 0.01f)
        assertTrue(out[10] > 0.4f)
    }
}
