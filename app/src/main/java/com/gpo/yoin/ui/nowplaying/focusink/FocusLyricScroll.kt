package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.animation.core.SpringSpec
import androidx.compose.material3.MotionScheme
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * The lyric stack while the song's clock does not simply run: a finger on the progress bar, a seek (51: the
 * lines moved in steps under the drag, smooth outside Focus). The lines' places come from song time, so a
 * clock that skips seconds between two frames made them skip rows too. Here the stack is carried on the list's
 * own spring toward the line under the finger ([focusLineStates]' `scroll`, in lines), keeping its speed as
 * that line changes, and hands back to the clock once it rests there: the same pose, so nothing moves.
 *
 * It only goes where the glyphs are. A long sweep outruns their drawing: the stack then keeps sliding and takes
 * up the new lines a whole number of rows on, instead of leaving the column empty.
 */
class FocusLyricScroll {
    /** The stack's place (lines) while it is carried. */
    var at = Float.NaN
        private set
    var speed = 0f
        private set
    var on = false
        private set

    /** Lines that started before this (s) take no more part in the ink: the stack was carried past them. */
    var calmBefore = Double.NEGATIVE_INFINITY
        private set

    private var pose = Float.NaN

    fun reset() {
        on = false
        at = Float.NaN
        speed = 0f
        pose = Float.NaN
        calmBefore = Double.NEGATIVE_INFINITY
    }

    /** A tapped line plays from its start ([FocusSeekGlide] moves the lines): the clock's again from [startSec]. */
    fun release(startSec: Double) {
        on = false
        speed = 0f
        calmBefore = startSec
    }

    /** Take the stack where it stands. */
    fun hold() {
        if (on || pose.isNaN()) return
        on = true
        at = pose
        speed = 0f
    }

    /**
     * One frame: the place to draw the stack at, or NaN while the clock carries it. [scrubbing]: a finger is on
     * the progress bar; [jumped]: the song's time just skipped. [held]: the lines whose glyphs are drawn, with
     * [above] and [below] the lines a current one needs round it.
     */
    fun step(
        dt: Double,
        clock: FocusSongClock,
        nowSec: Double,
        scrubbing: Boolean,
        jumped: Boolean,
        reduced: Boolean = false,
        held: IntRange? = null,
        above: Int = 0,
        below: Int = 0,
    ): Float {
        val n = clock.lineCount
        if (n == 0) {
            reset()
            return Float.NaN
        }
        if (scrubbing || jumped) hold()
        if (!on) {
            pose = if (reduced) clock.lineAt(nowSec).toFloat() else focusScrollPose(clock, nowSec, calmBefore)
            return Float.NaN
        }
        val target = clock.lineAt(nowSec).toFloat()
        var lo = -1f
        var hi = n - 1f
        if (held != null && !held.isEmpty()) {
            val first = if (held.first <= 0) -1f else (held.first + above).toFloat()
            val last = if (held.last >= n - 1) n - 1f else (held.last - below).toFloat()
            if (first <= last) {
                lo = first
                hi = last
            }
        }
        val aim = target.coerceIn(lo, hi)
        if (reduced) {
            at = aim
            speed = 0f
        } else {
            skip(aim, lo, hi)
            spring(dt, aim)
        }
        if (!scrubbing && aim == target && abs(at - target) < RestAt && abs(speed) < RestSpeed) {
            on = false
            at = target
            speed = 0f
            pose = target
            calmBefore = nowSec
            return Float.NaN
        }
        return at
    }

    /** Whole rows only: the lines change, their rows' places don't. */
    private fun skip(aim: Float, lo: Float, hi: Float) {
        val lag = at - aim
        if (abs(lag) > MaxLag) at -= sign(lag) * ceil(abs(lag) - MaxLag)
        if (at < lo - 1e-3f) at += ceil(lo - at)
        if (at > hi + 1e-3f) at -= ceil(at - hi)
        if (at < lo - 1e-3f) at = lo
    }

    private fun spring(dt: Double, aim: Float) {
        var left = dt.toFloat().coerceIn(0f, 0.1f)
        val damp = 2f * Damping * sqrt(Stiffness)
        while (left > 1e-6f) {
            val h = min(left, 0.002f)
            speed += (Stiffness * (aim - at) - damp * speed) * h
            at += speed * h
            left -= h
        }
    }

    private companion object {
        private val spec = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard, MotionScheme.expressive()) as? SpringSpec<Float>
        val Stiffness = spec?.stiffness ?: 700f

        // (the list never swings past the line either)
        const val Damping = 1f

        /** The stack is never further behind the finger than this (lines): past it, it skips whole rows. */
        const val MaxLag = 5f
        const val RestAt = 0.002f
        const val RestSpeed = 0.02f
    }
}
