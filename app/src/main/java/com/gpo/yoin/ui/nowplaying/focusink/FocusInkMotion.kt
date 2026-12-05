package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Focus v15's timing, as the prototype's `frame()` pass 1, `trStep()` and the per-track seeds do it,
 * with the prototype's fixed 4.6 s lines replaced by the song's own line timestamps. Pure Kotlin,
 * JVM-tested (FocusInkMotionTest).
 */

/** The prototype's `ease`: cubic ease-out on 0..1. */
fun focusEase(x: Double): Double = if (x <= 0) 0.0 else if (x >= 1) 1.0 else 1 - (1 - x).pow(3)

/** The prototype's `sstep` (smoothstep). */
fun sstep(a: Double, b: Double, x: Double): Double {
    val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
    return t * t * (3 - 2 * t)
}

/** The prototype's seeded LCG (`rnd`). */
class FocusRandom(seed: Int) {
    private var s: Long = seed.toLong() and 0xFFFFFFFFL

    fun next(): Double {
        s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return s / 4294967296.0
    }
}

/** The prototype's `hashStr` (FNV-1a over code points). */
fun focusHash(s: String): Int {
    var h = 2166136261L.toInt()
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        h = h xor cp
        h *= 16777619
        i += Character.charCount(cp)
    }
    return h
}

/** The cover edge's own shape for one track (`edgeVar`), already folded with [FocusInkParams.EdgeVar]. */
data class FocusEdgeShape(
    val seedX: Float,
    val seedY: Float,
    val undulation: Float,
    val tendrils: Float,
    val depth: Float,
) {
    companion object {
        fun of(trackKey: String): FocusEdgeShape {
            val r = FocusRandom(focusHash("$trackKey:edge:0"))
            val sx = r.next() * 900
            val sy = r.next() * 900
            val und = 0.55 + r.next() * 1.1
            val ten = 0.5 + r.next() * 1.1
            val depth = 0.8 + r.next() * 0.45
            val v = FocusInkParams.EdgeVar
            return FocusEdgeShape(
                seedX = sx.toFloat(),
                seedY = sy.toFloat(),
                undulation = (und * v + (1 - v)).toFloat(),
                tendrils = ((ten * v + (1 - v)) * FocusInkParams.EdgeTen).toFloat(),
                depth = (depth * v + (1 - v)).toFloat(),
            )
        }
    }
}

/** The pool's own seed: stable across track changes in one focus session (`G.seed.s`). */
fun focusPoolSeed(trackKey: String): Pair<Float, Float> {
    val r = FocusRandom(focusHash("$trackKey:0"))
    return (r.next() * 40).toFloat() to (r.next() * 40).toFloat()
}

/** One lyric block's size in dp at the CURRENT line's type size ([FocusInkParams.FsActive]). */
data class FocusLineMetric(val heightDp: Float, val widthDp: Float)

/** Where the lyric window sits (dp, screen coordinates). */
data class FocusLyricFrame(
    /** Top of the window: the line just sung rests here. */
    val winTop: Float,
    /** Bottom of the window (just above the title). */
    val winBottom: Float,
    /** Top of the PAUSE row: a line is shown once its top rises above this (+ [FocusInkParams.Emerge]). */
    val row1: Float,
    val lyricX: Float,
    val lyricWidth: Float,
    /** +1: the pool turns clockwise (phone), so loose ink drifts right. */
    val dir: Float = 1f,
    /**
     * 0..1: the tall two-column window's soft edges — far lines fade by distance ([focusTone]) and the
     * window's top edge fades out (the bottom one is the transport cut).
     */
    val edgeFade: Float = 0f,
    /**
     * How many upcoming lines show (beyond the current one). The big-cover square shows two lines — the
     * one just sung and the current one — so the next line gathers in only when it becomes current.
     */
    val ahead: Int = Int.MAX_VALUE,
)

/** The song's clock for the lyrics: which line is current and when every line started. */
interface FocusSongClock {
    val lineCount: Int

    /** Start of line [i] in seconds on the song clock (lines are sorted by start). */
    fun startSec(i: Int): Double
}

/** One line's state for this frame — everything its shader pass needs. */
data class FocusLineState(
    val index: Int,
    val rel: Int,
    /** 0 rest .. 1 current (bold, size, colour). */
    val cur: Float,
    /** Draw scale relative to the current size: fsRest/fsActive .. 1. */
    val scale: Float,
    val y: Float,
    val yCenter: Float,
    val soak: Float,
    val start: Float,
    val entry: Float,
    val opacityIn: Float,
    val advX: Float,
    val advY: Float,
    val exitOn: Boolean,
    val trackEntry: Boolean,
    /** R3 flat: how far the ink takes the field's colour (distance hierarchy). */
    val tone: Float,
    val pos: Float,
    /** The line is between two places (a scroll, its exit glide, its entry): not snapped to device pixels. */
    val moving: Boolean = false,
)

/**
 * R3's tone by distance [d] from the line after the current one, as the prototype's steps (.05 up to
 * one line away, .09 at two, .30 from three) but joined linearly between them so a line moving past a
 * step doesn't pop; faded out as the line becomes current ([cur]).
 */
fun focusTone(d: Float, cur: Float, farFade: Float = 0f): Float {
    val t = when {
        d <= 1f -> 0.05f
        d <= 2f -> 0.05f + (0.09f - 0.05f) * (d - 1f)
        d <= 3f -> 0.09f + (0.30f - 0.09f) * (d - 2f)
        // the tall two-column window (Rebecca's review, YOI-31): far lines keep fading into the pool,
        // near bright, far faint (linear, so a line moving past doesn't pop)
        else -> 0.30f + (FarTone - 0.30f) * farFade * ((d - 3f) / FarToneSpan).coerceAtMost(1f)
    }
    return t * (1f - cur.coerceIn(0f, 1f))
}

/** Where [focusTone]'s far fade ends (tone) and over how many lines past the third it gets there. */
const val FarTone = 0.78f
const val FarToneSpan = 4f

/** A leaving line's swell in the pool (`uStir`), in dp. */
data class FocusStir(
    val cx: Float,
    val cy: Float,
    val rx: Float,
    val ry: Float,
    val amp: Float,
    val soak: Float,
    val seed: Float,
)

/** What a track change contributes to the line pass (`trOld` / `trNew` / `trM`). */
data class FocusTrackPhase(val old: Boolean = false, val new: Boolean = false, val m: Float = 0f) {
    companion object {
        val None = FocusTrackPhase()
    }
}

/** Index of the line playing at [nowSec] (−1 before the first). */
fun FocusSongClock.lineAt(nowSec: Double): Int {
    var lo = 0
    var hi = lineCount - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        if (startSec(mid) <= nowSec) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

/**
 * The prototype's pass 1: where every lyric line sits and what it is doing at song time [nowSec].
 * [metrics] per line; [reducedMotion] = a static frame (no glides, every exit already gone).
 */
fun focusLineStates(
    clock: FocusSongClock,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    nowSec: Double,
    reducedMotion: Boolean = false,
    track: FocusTrackPhase = FocusTrackPhase.None,
): List<FocusLineState> {
    val n = clock.lineCount
    if (n == 0 || metrics.size < n) return emptyList()
    val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
    val g = FocusInkParams.Gap.toFloat()
    val oneRow = (FocusInkParams.FsActive * FocusInkParams.LineHeight).toFloat()
    fun hdp(i: Int) = if (i in 0 until n) metrics[i].heightDp else oneRow
    // tops of lines c−2 .. c+12 when line c is current (NaN = not in the window); a few float
    // arrays per frame instead of boxed maps, memoised per c (the entry lookback asks again)
    val memo = HashMap<Int, FloatArray>(8)
    fun stackAt(c: Int): FloatArray = memo.getOrPut(c) {
        val out = FloatArray(StackSpan) { Float.NaN }
        val y0 = frame.winTop
        fun h(i: Int) = hdp(i) * if (i == c) 1f else sR
        var y = y0
        out[1] = y
        y += h(c - 1) + g
        var i = c
        while (i <= c + 12 && y < frame.winBottom + 60) {
            out[i - c + 2] = y
            y += h(i) + g
            i++
        }
        out[0] = y0 - g - h(c - 2)
        out
    }
    fun FloatArray.at(c: Int, i: Int): Float {
        val k = i - c + 2
        return if (k in 0 until StackSpan) this[k] else Float.NaN
    }
    val idx = clock.lineAt(nowSec)
    fun since(k: Int): Double = if (k < 0) nowSec + 1e3 else nowSec - clock.startSec(k.coerceAtMost(n - 1))
    val into = max(0.0, since(idx))
    val e = if (reducedMotion) 1.0 else focusEase(into / FocusInkParams.ScrollSec)
    val a = stackAt(idx - 1)
    val b = stackAt(idx)
    val ca = idx - 1
    val xd = FocusInkParams.ExitDur
    val emerge = frame.row1 + FocusInkParams.Emerge.toFloat()
    val out = ArrayList<FocusLineState>(16)
    // the oldest line still soaking: lines leave when the line two after them starts
    var first = idx - 2
    while (first - 1 >= 0 && since(first + 1) < xd && idx - first < 12) first--
    for (i in first..idx + 12) {
        if (i < 0 || i >= n) continue
        val rel = i - idx
        var ya = a.at(ca, i)
        var yb = b.at(idx, i)
        val tsince = if (rel <= -2) since(i + 2) else 0.0
        if (rel <= -3) {
            if (tsince >= xd) continue
            val rest = frame.winTop - g - hdp(i) * sR
            ya = rest
            yb = rest
        }
        if (ya.isNaN() && yb.isNaN()) continue
        val cur = when (rel) {
            0 -> e
            -1 -> 1 - e
            else -> 0.0
        }
        val sc = sR + (1 - sR) * cur
        var y = when {
            ya.isNaN() -> yb + 30 * (1 - e)
            yb.isNaN() -> ya - 30 * e
            else -> ya + (yb - ya) * e
        }.toFloat()
        if (rel == -2 && !ya.isNaN() && !yb.isNaN()) {
            val x = if (reducedMotion) 1.0 else min(1.0, into / FocusInkParams.LeaveGlideSec)
            y = (ya + (yb - ya) * (1 - (1 - x) * (1 - x))).toFloat()
        }
        var enP = 0.0
        var opIn = 1.0
        if (rel > frame.ahead) continue
        if (rel >= 1) {
            val inNow = !yb.isNaN() && yb < emerge
            val wasIn = !ya.isNaN() && ya < emerge
            if (!inNow) continue
            var age = Double.POSITIVE_INFINITY
            if (!wasIn) {
                age = into
            } else {
                for (m in 1..2) {
                    val sb = stackAt(idx - m).at(idx - m, i)
                    val sa = stackAt(idx - m - 1).at(idx - m - 1, i)
                    if (!sb.isNaN() && sb < emerge && !(!sa.isNaN() && sa < emerge)) {
                        age = since(idx - m)
                        break
                    }
                }
            }
            if (!reducedMotion && age < FocusInkParams.EnDur) {
                val x = age / FocusInkParams.EnDur
                enP = (1 - sstep(0.0, 1.0, x)).pow(1.3)
                opIn = sstep(0.0, 0.25, x)
            }
        } else if (rel == 0 && frame.ahead == 0 && idx >= 1 && !reducedMotion && into < FocusInkParams.EnDur) {
            // no line waits below: the new current one gathers out of the pool as it becomes current
            // (the prototype's entry, which otherwise runs while a line is still upcoming)
            val x = into / FocusInkParams.EnDur
            enP = (1 - sstep(0.0, 1.0, x)).pow(1.3)
            opIn = sstep(0.0, 0.25, x)
        }
        var soak = if (rel <= -2) (if (reducedMotion) 1.0 else min(1.0, tsince / xd)) else 0.0
        var start = if (rel <= -2) (if (reducedMotion) 1.0 else sstep(0.0, 0.16, tsince)) else 0.0
        var exitOn = rel <= -2
        var trEn = false
        val stg = ((rel + 1) * 0.09).coerceIn(0.0, 0.45)
        val trM = track.m.toDouble()
        if (track.old && trM > 0) {
            soak = max(soak, sstep(stg, stg + 0.55, trM))
            start = max(start, sstep(0.0, 0.12, trM))
            exitOn = true
        } else if (track.new && rel >= -1) {
            enP = max(enP, sstep(0.0, 1 - stg, trM).pow(1.2))
            opIn = min(opIn, 1 - sstep(0.3, 1.0, trM))
            trEn = true
        }
        var advX = 0.0
        var advY = 0.0
        if (exitOn && !reducedMotion) {
            advX = frame.dir * FocusInkParams.ExitDrift * (1 - (1 - soak) * (1 - soak))
            advY = 10 * soak
        }
        if (enP > 0) {
            advX = frame.dir * FocusInkParams.EnDrift * enP
            advY = 16 * enP
        }
        val yc = y + hdp(i) * sc.toFloat() / 2
        val pos = (i - (idx - 1 + e)).toFloat()
        val tone = focusTone(abs(pos - 1), cur.toFloat(), frame.edgeFade)
        val moving = e < 1.0 || (rel == -2 && into < FocusInkParams.LeaveGlideSec) || enP > 0 || ya.isNaN() != yb.isNaN()
        if (y > frame.winBottom + 10) continue
        out += FocusLineState(
            index = i, rel = rel, cur = cur.toFloat(), scale = sc.toFloat(), y = y, yCenter = yc,
            soak = soak.toFloat(), start = start.toFloat(), entry = enP.toFloat(), opacityIn = opIn.toFloat(),
            advX = advX.toFloat(), advY = advY.toFloat(), exitOn = exitOn, trackEntry = trEn, tone = tone, pos = pos,
            moving = moving && !reducedMotion,
        )
    }
    return out
}

/** The swells the leaving lines stir in the pool (up to three; two while a track change stirs the third). */
fun focusStirs(
    lines: List<FocusLineState>,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    trackOn: Boolean,
): List<FocusStir> {
    val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
    val leaving = lines.filter { it.rel <= -2 }.takeLast(if (trackOn) 2 else 3)
    val size = FocusInkParams.StirSize.toFloat()
    return leaving.map { l ->
        val m = metrics[l.index]
        val hw = max(60f, m.widthDp * sR / 2)
        FocusStir(
            cx = frame.lyricX + hw + l.advX * 0.6f,
            cy = l.yCenter + l.advY,
            rx = (hw + 30) * size,
            ry = (m.heightDp * sR / 2 + 34) * size,
            amp = (FocusInkParams.Stir * sstep(0.0, 0.12, l.soak.toDouble()) * (1.0 - l.soak).pow(1.4)).toFloat(),
            soak = l.soak,
            seed = (((l.index % 97) + 97) % 97) * 3.7f,
        )
    }
}

/**
 * R3's line box (dp, screen): the glyph block padded by [FocusInkParams.Pad]. A line at rest sits on
 * whole device pixels (crisp, like normal text); a moving one is not snapped, so it glides without
 * one-pixel steps.
 */
fun focusLineBox(line: FocusLineState, metric: FocusLineMetric, frame: FocusLyricFrame, density: Float): FloatArray {
    val pad = FocusInkParams.Pad.toFloat()
    val s = line.scale
    val x = frame.lyricX - pad * s
    val y = line.yCenter - metric.heightDp * s / 2 - pad * s
    val bx = if (line.moving) x else (x * density).roundToInt() / density
    val by = if (line.moving) y else (y * density).roundToInt() / density
    return floatArrayOf(bx, by, (frame.lyricWidth + 2 * pad) * s, (metric.heightDp + 2 * pad) * s)
}

/**
 * The quad a line draws in. A wet line: its padded box grown on the side its loose ink drifts to. A
 * still line: just its text (a few dp of margin), not the padded box — the glyphs are all there is.
 */
fun focusLineQuad(box: FloatArray, line: FocusLineState, metric: FocusLineMetric? = null, frame: FocusLyricFrame? = null): FloatArray {
    if (!(line.exitOn || line.entry > 0f)) {
        if (metric == null || frame == null) return box
        val s = line.scale
        val pad = FocusInkParams.Pad.toFloat() * s
        val w = (kotlin.math.min(metric.widthDp, frame.lyricWidth) + 8f) * s
        return floatArrayOf(box[0] + pad - 4f * s, box[1] + pad - 6f * s, w, metric.heightDp * s + 12f * s)
    }
    val advL = max(0f, -line.advX) * 1.55f + if (line.advX < 0) 48f else 0f
    val advR = max(0f, line.advX) * 1.55f
    return floatArrayOf(box[0] - 10 - advL, box[1] - 26, box[2] + 10 + advL + advR + 48, box[3] + 56)
}

/**
 * A track change in focus (`TR`, `trStep`): nothing is a timeline, everything chases. The covers
 * sink / rise over [FocusInkParams.TrDur] (the words and the inks change hands at
 * [FocusInkParams.SwapAt]); the old cover's colours linger in the pool for
 * [FocusInkParams.TrLinger]; the pool is stirred by a critically damped spin.
 */
class FocusTrackChange {
    var on = false
        private set
    var m = 0.0
        private set
    var swapped = false
        private set

    /** Seconds since the inks changed hands (the old colours' linger clock). */
    var linger = 0.0
        private set
    var lingerOn = false
        private set
    var spin = 0.0
        private set
    private var spinTarget = 0.0
    private var spinV = 0.0
    private var queued = false
    private var slow = false

    /** A change toward a new track was asked for ([dir] +1 next, −1 previous). */
    fun request(dir: Int) {
        spinTarget += dir.coerceIn(-1, 1) * FocusInkParams.TrSpin
    }

    /** The new track is ready: start (or hurry the running change and follow it). Reduced motion cuts. */
    fun begin(reducedMotion: Boolean, slowly: Boolean = false): Boolean {
        if (on) {
            queued = true
            return false
        }
        slow = slowly
        if (reducedMotion) {
            on = false
            swapped = false
            m = 0.0
            return true
        }
        on = true
        m = 0.0
        swapped = false
        return true
    }

    /** Advances [dt] seconds; returns true on the frame the words and inks change hands. */
    fun step(dt: Double): Boolean {
        var swappedNow = false
        if (lingerOn) {
            linger += dt
            if (linger >= FocusInkParams.TrLinger) lingerOn = false
        }
        if (on) {
            m += dt / (FocusInkParams.TrDur * (if (slow) 2.4 else 1.0) * (if (queued) 0.35 else 1.0))
            if (!swapped && m >= FocusInkParams.SwapAt) {
                swapped = true
                swappedNow = true
                linger = 0.0
                lingerOn = true
            }
            if (m >= 1) {
                on = false
                m = 0.0
                swapped = false
                queued = false
            }
        }
        val k = 12.0
        spinV += (k * (spinTarget - spin) - 2 * sqrt(k) * spinV) * dt
        spin += spinV * dt
        return swappedNow
    }

    /** Cut straight to the end (reduced motion, or leaving focus). */
    fun settle() {
        on = false
        m = 0.0
        swapped = false
        queued = false
        lingerOn = false
    }

    /** The phase the line pass reads. */
    val phase: FocusTrackPhase
        get() = when {
            !on -> FocusTrackPhase.None
            !swapped -> FocusTrackPhase(old = true, m = min(1.0, m / FocusInkParams.SwapAt).toFloat())
            else -> {
                val rest = (m - FocusInkParams.SwapAt) / (1 - FocusInkParams.SwapAt)
                FocusTrackPhase(new = true, m = (1 - rest).toFloat())
            }
        }

    /**
     * How far the new inks have spread through the pool (`uPalMix.x`): most of it in the first
     * second or so, pockets of the old colours to the end; 2 = done.
     */
    val paletteSpread: Float
        get() {
            if (!lingerOn) return 2f
            val x = min(1.0, linger / FocusInkParams.TrLinger)
            return (-0.15 + 1.3 * if (x < 0.16) x / 0.16 * 0.66 else 0.66 + (x - 0.16) / 0.84 * 0.34).toFloat()
        }

    /** The cover's sinking stir in the pool (`uStirK[2].x`). */
    val waveAmp: Float get() = if (on) (FocusInkParams.TrWave * sin(PI * m)).toFloat() else 0f
}

/** The six layers' turn so far (`uNatA`), wrapped to 2π: first warp, second warp, bands, lightness. */
fun focusNaturalAngles(fieldTimeSec: Double, spin: Double, dir: Float): FloatArray {
    val th = ((2 * PI / FocusInkParams.NatRev) * fieldTimeSec + spin) * dir
    val d = FocusInkParams.NatDiff
    fun w(x: Double) = (x % (2 * PI)).toFloat()
    return floatArrayOf(w(th * (1 - 0.45 * d)), w(th * (1 + 0.35 * d)), w(th), w(th * (1 - 0.25 * d)))
}

/** Exponential chase toward a target over [tau] seconds (the paper / text colours on a track change). */
fun chase(dt: Double, tau: Double): Double = 1 - exp(-dt / tau)

/** Slots in one stack: lines c−2 .. c+12. */
private const val StackSpan = 15

/**
 * The focus transition, all on the STAGE's progress [e] (0 rest → 1 focus; see [FocusInkHandoff]),
 * so it turns round mid-way without a seam (docs/FOCUS-V15.md, "Enter and exit"):
 *  - the cover is the shared element: it moves from the app cover's resting rect to its focus rect
 *    along e, a card (the app's 16 dp corners) until it meets the screen edges (e .6 → .98);
 *  - the pool bleeds out of the cover's rect with an inky front between e .04 and .88 (draining back
 *    the same way on exit);
 *  - the cover's edge melts into the pool between e .2 and .85;
 *  - the app's lyric list steps aside at once (e 0 → .06, two or three frames: its own focus pose —
 *    the enlarged list — never shows) and the ink lyrics come in between e .35 and 1, at the focus
 *    list's top.
 */
data class FocusTransition(
    val melt: Float,
    val cornerPx: Float,
    val lyricsAlpha: Float,
    val appListAlpha: Float,
    val reveal: FloatArray,
)

/** The hand-off between the app's list and the ink lyrics, on the stage's progress e. */
const val ListOutTo = 0.35
const val LyricsInFrom = 0.20
const val LyricsInTo = 0.65

fun focusTransition(e: Float, density: Float, widthPx: Float, heightPx: Float, poolIn: Float = 1f): FocusTransition {
    val x = e.coerceIn(0f, 1f).toDouble()
    // the pool bleeds in with e — and, if its first texture arrives late, from where the cover is then
    val reach = (sstep(0.04, 0.88, x) * poolIn).toFloat()
    return FocusTransition(
        melt = sstep(0.2, 0.85, x).toFloat(),
        cornerPx = 16f * density * (1f - sstep(0.6, 0.98, x).toFloat()),
        // overlaps the app list's hand-off (out over e 0 → .35, [focusHandover]): no empty frames between
        lyricsAlpha = (sstep(LyricsInFrom, LyricsInTo, x) * poolIn).toFloat(),
        appListAlpha = 1f - sstep(0.0, 0.06, x).toFloat(),
        reveal = if (x >= 0.995 && poolIn >= 0.999f) {
            floatArrayOf(1e6f, 0f, 1f)
        } else {
            // the front's wobble grows with it: at rest nothing shows outside the cover
            val wobble = 54f * density * (reach * 3f).coerceAtMost(1f)
            floatArrayOf(reach * kotlin.math.hypot(widthPx, heightPx) * 1.05f, wobble, 40f * density * (reach * 3f).coerceIn(0.05f, 1f))
        },
    )
}

/**
 * The stage's own progress. The app's focus spring is fast (~¼ s) and moves the app's own layout to
 * its focus pose; the stage follows the spring's DIRECTION on a slower, velocity-continuous spring
 * (critically damped, settles in ~0.6 s), so the cover, the ink and the lyrics have time to move
 * while the app's controls and title keep their spring. A reversal mid-way turns the stage round
 * from where it is. It also latches what the transition runs between: the app cover's resting rect
 * (taken while the app is at rest) and the focus list's top (taken while the app is in focus), so
 * the app's own in-between poses never show through.
 */
class FocusInkHandoff {
    var e = 0f
        private set
    private var v = 0f
    private var target = 0f
    private var lastApp = 0f

    /** The app cover's rect at rest (dp, x y w h), the stage's start and end. */
    var restCover: FloatArray? = null
        private set

    /** The app list's top in focus (dp), where the ink lyrics hand off. */
    var focusLyricsTop = Float.NaN
        private set

    val active: Boolean get() = e > 0.001f || target > 0f

    /** One frame: [appFocus] the app's focus progress; returns the stage's. */
    fun step(appFocus: Float, dt: Double, reduced: Boolean, appCover: FloatArray?, appLyricsTop: Float): Float {
        val a = appFocus.coerceIn(0f, 1f)
        target = when {
            a >= 0.999f -> 1f
            a <= 0.001f -> 0f
            a > lastApp + 1e-4f -> 1f
            a < lastApp - 1e-4f -> 0f
            else -> target
        }
        lastApp = a
        if (a <= 0.001f && appCover != null) restCover = appCover.copyOf()
        if (a >= 0.999f && !appLyricsTop.isNaN()) focusLyricsTop = appLyricsTop
        if (reduced) {
            e = target
            v = 0f
            return e
        }
        val w = HandoffOmega
        val h = dt.toFloat().coerceIn(0f, 0.05f)
        // semi-implicit critically damped spring
        v += (w * w * (target - e) - 2f * w * v) * h
        e += v * h
        if (e <= 0f) {
            e = 0f
            if (v < 0f) v = 0f
        } else if (e >= 1f) {
            e = 1f
            if (v > 0f) v = 0f
        }
        if (abs(target - e) < 0.0015f && abs(v) < 0.01f) {
            e = target
            v = 0f
        }
        return e
    }

    private companion object {
        /** rad/s: settles (to 1 %) in about 0.75 s — heavier than round 4's 8 (the owner's "viscous"). */
        const val HandoffOmega = 6.5f
    }
}

/** Who draws what on one frame: the stage, or the app's own cover and lyric list. */
data class FocusHandover(val drawing: Boolean, val coverOwned: Float, val lyricsOwned: Float, val poolActive: Boolean)

/**
 * The hand-over for stage progress [e]: from the first frame the stage moves it draws, and owns the
 * cover (if its art is ready — it is prepared at rest) and the lyric list (as the transition says);
 * at rest the app draws its own.
 */
fun focusHandover(
    e: Float,
    artReady: Boolean,
    hasLyrics: Boolean,
    glyphsFailed: Boolean,
    poolReady: Boolean,
): FocusHandover {
    val drawing = e > 0.001f && artReady
    // Rebecca's review (YOI-31): the app's list fades out over the stage's e 0 → .35 while the ink lyrics
    // fade in over .20 → .65 ([focusTransition]), so the two overlap and the lyric area is never empty;
    // on the way out the same in reverse. (Until round 5 the list left by app focus .1 and the ink
    // only arrived at .35: a frame or two with no lyrics at all.)
    val list = 1f - sstep(0.0, ListOutTo, e.coerceIn(0f, 1f).toDouble()).toFloat()
    return FocusHandover(
        drawing = drawing,
        coverOwned = if (drawing) 1f else 0f,
        lyricsOwned = if (drawing && hasLyrics && !glyphsFailed) 1f - list else 0f,
        poolActive = drawing && poolReady,
    )
}
