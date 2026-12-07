package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.MotionScheme
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * YOI-47 (51): a track change in Focus carries the lyrics as Now Playing's open lyrics do
 * ([com.gpo.yoin.ui.component.LyricsTrackTransition]): the finished song's lines drift up a quarter of the
 * window and dissolve (the slow fade, so they still read while they go), the next song's rise in from a
 * quarter below and come in — both on the same springs, reversed for a step back in the queue. The old
 * lines hold their last playhead. The cover does its own thing meanwhile (or nothing, for the same cover).
 */
internal class FocusLyricSwap {
    /** The song leaving, its glyphs, and where its playhead stopped. */
    var old: FocusTrackLyrics? = null
        private set
    var oldAtlas: FocusInkAtlas? = null
        private set
    var oldSec = 0.0
        private set

    /** The song coming in (its lyrics' key), and the direction (+1 next, −1 back). */
    var inKey: String? = null
        private set
    var dir = 1
        private set

    private var t = Double.NaN
    private var inT = Double.NaN

    /** The old lines still show. */
    val leaving: Boolean get() = old != null && !t.isNaN() && t < outSec

    /** The new song's lines are still rising in (from when their glyphs were ready). */
    fun entering(key: String?): Boolean = key != null && key == inKey && (inT.isNaN() || inT < inSec)

    /** A song change while lines show: [from] leaves (frozen at [fromSec]), the song [toKey] comes in. */
    fun start(from: FocusTrackLyrics?, fromAtlas: FocusInkAtlas?, fromSec: Double, toKey: String?, direction: Int) {
        old = from?.takeIf { it.lineCount > 0 && fromAtlas != null }
        oldAtlas = if (old != null) fromAtlas else null
        oldSec = fromSec
        inKey = toKey
        dir = if (direction < 0) -1 else 1
        t = 0.0
        inT = Double.NaN
    }

    fun clear() {
        old = null
        oldAtlas = null
        inKey = null
        t = Double.NaN
        inT = Double.NaN
    }

    /**
     * One frame; [inReady]: the new song's glyphs are there. Its lines start rising once the old ones have
     * mostly dissolved ([InGate]): 51 「全部向上一起溶解，然后下一首的歌词进来」 — never two legible songs in
     * the same rows (Now Playing's pane slides a whole page apart; the stage's rows coincide).
     */
    fun step(dt: Double, inReady: Boolean) {
        if (!t.isNaN()) t += dt
        if (inKey != null) {
            if (inT.isNaN()) {
                val oldGone = old == null || t.isNaN() || t >= inStartSec
                if (inReady && oldGone) inT = 0.0
            } else {
                inT += dt
            }
        }
        if (!t.isNaN() && t >= outSec) {
            old = null
            oldAtlas = null
        }
        if (!inT.isNaN() && inT >= inSec && old == null) {
            inKey = null
            t = Double.NaN
            inT = Double.NaN
        }
    }

    /** The leaving lines: how far up (share of the window × [dir]) and their alpha. */
    fun outLift(): Float = if (t.isNaN()) 0f else slide.at(t)
    fun outAlpha(): Float = if (t.isNaN()) 1f else 1f - fadeOutK.at(t)

    /** The coming lines: how far below (share of the window × [dir], 1 → 0) and their alpha. */
    fun inDrop(): Float = if (inT.isNaN()) 1f else 1f - slide.at(inT)
    fun inAlpha(): Float = if (inT.isNaN()) 0f else fadeInK.at(inT)

    private class Curve(spec: FiniteAnimationSpec<Float>) {
        private val anim = TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f)
        val sec: Double = anim.durationNanos / 1e9

        fun at(sec: Double): Float =
            if (sec >= this.sec) 1f else anim.getValueFromNanos((sec * 1e9).toLong())
    }

    companion object {
        /** The share of the lyric window a song's lines travel ([LyricsTrackTransition]'s `it / 4`). */
        const val Travel = 0.25f

        private val scheme = MotionScheme.expressive()

        // LyricsTrackTransition's own specs: slide on the expressive spatial spring, the leaving lines on
        // the slow effects fade, the coming ones on the default effects fade
        private val slide = Curve(YoinMotion.defaultSpatialSpec(YoinMotionRole.Expressive, scheme))
        private val fadeOutK = Curve(YoinMotion.slowEffectsSpec(YoinMotionRole.Expressive, scheme))
        private val fadeInK = Curve(YoinMotion.defaultEffectsSpec(YoinMotionRole.Expressive, scheme))
        private val outSec = maxOf(slide.sec, fadeOutK.sec)
        private val inSec = maxOf(slide.sec, fadeInK.sec)

        /** The curves at [sec] s (offline renders): the leaving lift and alpha, the coming drop and alpha. */
        internal fun outLiftAt(sec: Double): Float = slide.at(sec)
        internal fun outAlphaAt(sec: Double): Float = 1f - fadeOutK.at(sec)
        internal fun inDropAt(sec: Double): Float = 1f - slide.at(sec)
        internal fun inAlphaAt(sec: Double): Float = fadeInK.at(sec)
        internal val totalSec: Double get() = inStartSec + inSec

        /** The old lines' alpha below which the new ones begin. */
        const val InGate = 0.15f

        /** When the old lines have faded to [InGate] (s from the change): the new ones start rising then. */
        val inStartSec: Double = run {
            var lo = 0.0
            var hi = fadeOutK.sec
            repeat(40) {
                val mid = (lo + hi) / 2
                if (1f - fadeOutK.at(mid) > InGate) lo = mid else hi = mid
            }
            hi
        }
    }
}

/**
 * The lines one frame draws during a lyric track change (YOI-47, Rebecca): the coming song's only once they
 * show at all, the leaving song's first (they are the ones on screen when the change begins), and neither
 * side taking every slot — the leaving block keeps at least half of [max] while the coming one is in.
 */
internal fun focusSwapLines(own: List<FocusLineState>, leaving: List<FocusLineState>, max: Int): List<FocusLineState> {
    val shown = own.filter { it.opacityIn * it.entryOp > 1e-4f }
    val gone = leaving.filter { it.opacityIn * it.entryOp > 1e-4f }
    if (gone.isEmpty()) return shown.take(max)
    val keepLeaving = gone.take(maxOf(max / 2, max - shown.size))
    return keepLeaving + shown.take(max - keepLeaving.size)
}

