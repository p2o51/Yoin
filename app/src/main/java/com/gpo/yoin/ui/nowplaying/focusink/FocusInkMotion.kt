package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.animation.core.SpringSpec
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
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
    /** Sung lines kept above the current one before the oldest dissolves. */
    val history: Int = 1,
    /**
     * How many upcoming lines show (beyond the current one); all that fit by default.
     */
    val ahead: Int = Int.MAX_VALUE,
    /**
     * Where an upcoming line may show down to (its top above this, dp); NaN = the PAUSE row ([row1] +
     * [FocusInkParams.Emerge]). The big-cover layouts run on down to the title (round 7c, 51: "as many
     * lines as fit"); the transport's cut still clears the controls while they show.
     */
    val emergeAt: Float = Float.NaN,
    /** Admit a complete phrase through its own ink animation instead of masking its bottom rows. */
    val wholePhraseEntry: Boolean = false,
    /** The cover's foot (dp) where the lyrics run under it: a leaving line is gone there, whole at [winTop]. NaN = no edge. */
    val topGone: Float = Float.NaN,
    /** One row of the current line (dp), where a line's own block doesn't say (smaller in a short window). */
    val rowDp: Float = (FocusInkParams.FsActive * FocusInkParams.LineHeight).toFloat(),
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
    val stirStrength: Float = 1f,
    val arrival: Float = 0f,
    /** Entering Focus: how far this line has surfaced out of the ink (1 = settled; [focusEntryLines]). */
    val entryOp: Float = 1f,
    /** Beside a cover: how far this line, all its rows, has faded toward the column's top or foot ([focusWholeLines]). */
    val edge: Float = 1f,
    /** 0: the song's own lines (its glyph atlas); 1: the song before's, leaving in a track change ([FocusLyricSwap]). */
    val set: Int = 0,
) {
    /** How much of the line shows, but for its drying ([soak]). */
    val shown: Float get() = opacityIn * entryOp * edge
}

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

/** Where the lines rest around each current line: the window's stack, memoised per current line. */
private class FocusLyricStack(private val n: Int, private val metrics: List<FocusLineMetric>, private val frame: FocusLyricFrame) {
    val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
    val g = FocusInkParams.Gap.toFloat()
    private val oneRow = frame.rowDp
    fun hdp(i: Int) = if (i in 0 until n) metrics[i].heightDp else oneRow
    val currentSlot = frame.history + 1 // slot zero is the line dissolving above the window
    val span = currentSlot + 13
    // Tops through c+12 when line c is current (NaN = not in the window); a few float
    // arrays per frame instead of boxed maps, memoised per c (the entry lookback asks again)
    private val memo = HashMap<Int, FloatArray>(8)
    private val shifts = HashMap<Int, Float>(8)
    fun stackAt(c: Int): FloatArray = memo.getOrPut(c) {
        val out = FloatArray(span) { Float.NaN }
        val y0 = frame.winTop
        fun h(i: Int) = hdp(i) * if (i == c) 1f else sR
        var y = y0
        // Let the first lines climb into the extra tablet slots as they are sung.
        for (slot in 1 until currentSlot) {
            val previous = c + slot - currentSlot
            if (previous < 0 && slot < frame.history) continue
            out[slot] = y
            y += h(previous) + g
        }
        // Long wrapped history may extend into the top fade, never push the current line off screen.
        val overflow = (y + h(c) + g - frame.winBottom).coerceAtLeast(0f).coerceAtMost(y - y0)
        if (frame.edgeFade > 0f && overflow > 0f) {
            for (slot in 1 until currentSlot) out[slot] -= overflow
            y -= overflow
        }
        var i = c
        // (the current line and the next always have their places, however tall the ones before: they go up from there, [room])
        while (i <= c + 12 && (i <= c + 1 || y < frame.winBottom + 60)) {
            out[i - c + currentSlot] = y
            y += h(i) + g
            i++
        }
        out[0] = y0 - g - h(c - currentSlot)
        // YOI-47 (51): the end of the song as Now Playing's list ends it (lyricsEndClampScrollOffsetPx): once
        // the last line is in the window the lines stop where it ends, and the sung line walks on down
        val endK = n - 1 - c + currentSlot
        if (endK in currentSlot until span && !out[endK].isNaN() && !out[currentSlot].isNaN()) {
            // (its last row resting where the column's fade begins: whole, as Now Playing's last line rests above
            // its list's bottom fade)
            // (and where the controls sit over the column, above them: whole whether they show or not)
            val fadeAt = focusLyricFadeLine(frame).let { it[0] - it[1] }
            val aboveControls = if (frame.edgeFade > 0f) Float.MAX_VALUE else frame.row1 - (FocusInkParams.LyricCutGap + FocusInkParams.LyricCutFade).toFloat()
            val winEnd = minOf(fadeAt, frame.winBottom - FocusEndTail, aboveControls).coerceAtLeast(frame.winTop + oneRow)
            var shift = focusEndShift(frame.winTop, winEnd, out[currentSlot], out[endK] + h(n - 1))
            // and never lower than the song's first line sits at its start (a list can't scroll above its top)
            val firstK = currentSlot - c
            if (firstK in 0 until span && !out[firstK].isNaN()) {
                val natural = frame.winTop + oneRow * sR + g
                shift = minOf(shift, (natural - out[firstK]).coerceAtLeast(0f))
            }
            if (shift > 0f) for (k in out.indices) if (!out[k].isNaN()) out[k] += shift
            shifts[c] = shift.coerceAtLeast(0f)
        }
        out
    }
    fun shiftAt(c: Int): Float {
        stackAt(c)
        return shifts[c] ?: 0f
    }

    /** The current line [c]'s top and bottom at rest, or null before the song's first line. */
    fun current(c: Int): ClosedFloatingPointRange<Float>? {
        if (c !in 0 until n) return null
        val top = stackAt(c)[currentSlot]
        return if (top.isNaN()) null else top..top + hdp(c)
    }
}

/**
 * Room for the whole current line in a single column: over the title at ease, over the controls while they
 * show. Where it would run past, the lines go up by [lift]; the line before, by then over the cover, steps
 * away ([drop] 0..1); and where even that leaves no room the cover's foot gives way ([coverGive], dp). All
 * zero where the line is whole anyway.
 */
data class FocusLineRoom(val lift: Float = 0f, val drop: Float = 0f, val coverGive: Float = 0f) {
    fun toward(other: FocusLineRoom, t: Float) = FocusLineRoom(
        lift + (other.lift - lift) * t,
        drop + (other.drop - drop) * t,
        coverGive + (other.coverGive - coverGive) * t,
    )

    /** One step of the glide to [target] (the share [k] of what is left), landing on it. */
    fun glide(target: FocusLineRoom, k: Float): FocusLineRoom {
        val next = toward(target, k)
        val left = maxOf(abs(target.lift - next.lift), abs(target.coverGive - next.coverGive))
        return if (left < 0.25f && abs(target.drop - next.drop) < 0.01f) target else next
    }

    companion object {
        val None = FocusLineRoom()
    }
}

/** The current line keeps this much (dp) clear of the shown controls' edge. */
const val FocusDimFade = 6f

/** The other lines step out whole as their foot comes this near (dp) to it (the last row's own leading is below the glyphs). */
private const val FocusLineClear = 10f

/** The controls are only this far (share) in when the lines under them are gone. */
private const val FocusControlsGate = 0.2

/** A current line may reach this far (share) into the fade toward the title and still read as whole. */
private const val FocusCutReach = 0.25f

/** How far the lines have made room for the controls showing by [shown]: ahead of them, so the current one is clear early. */
internal fun focusRoomShare(shown: Float): Float = sstep(0.0, 0.6, shown.toDouble()).toFloat()

private fun FocusLyricStack.room(c: Int, frame: FocusLyricFrame, controlsShown: Float): FocusLineRoom {
    // (two columns: the controls sit beside the lyrics, and the window keeps its own overflow)
    if (frame.edgeFade > 0f || !frame.row1.isFinite()) return FocusLineRoom.None
    val line = current(c) ?: return FocusLineRoom.None
    // as high as a line goes without running onto the cover
    val highest = if (frame.topGone.isFinite()) frame.topGone + FocusLeaveFade else frame.winTop
    val slack = (frame.winTop - highest).coerceAtLeast(0f)
    fun under(limit: Float): FocusLineRoom {
        val lift = line.endInclusive - limit
        if (lift <= 0f) return FocusLineRoom.None
        val drop = sstep(slack.toDouble(), (slack + g).toDouble(), lift.toDouble()).toFloat()
        return FocusLineRoom(lift, drop, (highest - (line.start - lift)).coerceAtLeast(0f))
    }
    val cut = focusLyricCutLine(frame)
    val ease = under(cut[0] - cut[2] * (1f - FocusCutReach))
    if (controlsShown <= 0f) return ease
    val gone = frame.row1 - FocusInkParams.LyricCutGap.toFloat()
    val over = under(minOf(gone - FocusDimFade, cut[0] - cut[2] * (1f - FocusCutReach)))
    return ease.toward(over, focusRoomShare(controlsShown))
}

/** [FocusLineRoom] for the line playing at [nowSec], with the controls showing by [controlsShown]. */
fun focusLineRoom(
    clock: FocusSongClock,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    nowSec: Double,
    controlsShown: Float,
): FocusLineRoom {
    val n = clock.lineCount
    if (n == 0 || metrics.size < n) return FocusLineRoom.None
    return FocusLyricStack(n, metrics, frame).room(clock.lineAt(nowSec), frame, controlsShown)
}

/** From a line's start to the next one's (s); the last line has all the time there is. */
private fun FocusSongClock.interval(k: Int): Double =
    if (k in 0 until lineCount - 1) (startSec(k + 1) - startSec(k)).coerceAtLeast(0.001) else Double.POSITIVE_INFINITY

/** Seconds since line [k] started at [nowSec]; a line that started before [calmBefore] did so long ago. */
private fun FocusSongClock.since(k: Int, nowSec: Double, calmBefore: Double): Double {
    if (k < 0 || lineCount == 0) return nowSec + 1e3
    val start = startSec(k.coerceAtMost(lineCount - 1))
    return if (start < calmBefore) 1e3 else nowSec - start
}

/** How far (0..1) the stack has scrolled on to the line playing at [nowSec]. */
private fun FocusSongClock.scrolled(nowSec: Double, calmBefore: Double): Double {
    val idx = lineAt(nowSec)
    val span = interval(idx)
    val progress = (max(0.0, since(idx, nowSec, calmBefore)) / min(span, FocusInkParams.ScrollSec)).coerceIn(0.0, 1.0)
    // Finish each move before the next timestamp. Dense passages approach a continuous scroll.
    val cadence = sstep(0.45, 1.3, span)
    return progress + (focusEase(progress) - progress) * cadence
}

/**
 * Where the stack stands at [nowSec], in lines: i = line i rests as the current one, i − 0.4 = it has 40 % of
 * its scroll to go. [FocusLyricScroll] takes over from here.
 */
fun focusScrollPose(clock: FocusSongClock, nowSec: Double, calmBefore: Double = Double.NEGATIVE_INFINITY): Float =
    (clock.lineAt(nowSec) - 1 + clock.scrolled(nowSec, calmBefore)).toFloat()

/**
 * The prototype's pass 1: where every lyric line sits and what it is doing at song time [nowSec].
 * [metrics] per line; [reducedMotion] = a static frame (no glides, every exit already gone); [controlsShown]
 * 0..1 = how much the controls show over the column ([FocusLineRoom]). A finite [scroll] ([focusScrollPose]'s
 * lines) carries the stack instead of the clock: it slides, lines come and go at its ends by fading, and none
 * of the ink's own entries and exits run. Lines that started before [calmBefore] (s) have finished theirs.
 * [whole] = false: the caller still moves the lines, and then runs [focusWholeLines] itself.
 */
fun focusLineStates(
    clock: FocusSongClock,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    nowSec: Double,
    reducedMotion: Boolean = false,
    track: FocusTrackPhase = FocusTrackPhase.None,
    controlsShown: Float = 0f,
    scroll: Float = Float.NaN,
    calmBefore: Double = Double.NEGATIVE_INFINITY,
    whole: Boolean = true,
): List<FocusLineState> {
    val n = clock.lineCount
    if (n == 0 || metrics.size < n) return emptyList()
    val carried = !scroll.isNaN()
    val stack = FocusLyricStack(n, metrics, frame)
    val sR = stack.sR
    val g = stack.g
    val currentSlot = stack.currentSlot
    fun hdp(i: Int) = stack.hdp(i)
    fun stackAt(c: Int) = stack.stackAt(c)
    fun shiftAt(c: Int) = stack.shiftAt(c)
    fun FloatArray.at(c: Int, i: Int): Float {
        val k = i - c + currentSlot
        return if (k in 0 until stack.span) this[k] else Float.NaN
    }
    val idx = if (carried) ceil(scroll - 1e-4f).toInt().coerceIn(-1, n - 1) else clock.lineAt(nowSec)
    fun since(k: Int): Double = if (carried) 1e3 else clock.since(k, nowSec, calmBefore)
    val into = max(0.0, since(idx))
    fun interval(k: Int): Double = clock.interval(k)
    val span = interval(idx)
    val glideSec = min(span, FocusInkParams.LeaveGlideSec)
    val cadence = sstep(0.45, 1.3, span)
    val e = when {
        carried -> (scroll - (idx - 1)).toDouble().coerceIn(0.0, 1.0)
        reducedMotion -> 1.0
        else -> clock.scrolled(nowSec, calmBefore)
    }
    val a = stackAt(idx - 1)
    val b = stackAt(idx)
    val ca = idx - 1
    // the whole current line keeps its room, moving over with the scroll
    val room = stack.room(ca, frame, controlsShown).toward(stack.room(idx, frame, controlsShown), e.toFloat())
    val xd = FocusInkParams.ExitDur
    val emerge = if (frame.emergeAt.isNaN()) frame.row1 + FocusInkParams.Emerge.toFloat() else frame.emergeAt
    val out = ArrayList<FocusLineState>(16)
    // the oldest line still soaking: the next line pushes it out of the history
    var first = idx - currentSlot
    while (first - 1 >= 0 && since(first + currentSlot - 1) < xd && idx - first < 12) first--
    for (i in first..idx + 12) {
        if (i < 0 || i >= n) continue
        val rel = i - idx
        var ya = a.at(ca, i)
        var yb = b.at(idx, i)
        val tsince = if (rel <= -currentSlot) since(i + currentSlot) else 0.0
        // Keep the exit tied to its own start, even after another line becomes current.
        val exitDuration = if (rel <= -currentSlot) min(xd, interval(i + currentSlot) * 1.5) else xd
        if (rel < -currentSlot) {
            if (tsince >= exitDuration) continue
            // (above the window's lines as they sit — lower at the song's end, where they have stopped)
            val glide = if (reducedMotion) 1.0 else sstep(0.0, 1.0, into / glideSec)
            val sh = shiftAt(idx - 1) + (shiftAt(idx) - shiftAt(idx - 1)) * glide.toFloat()
            val rest = frame.winTop + sh - g - hdp(i) * sR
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
        if (rel == -currentSlot && !carried && !ya.isNaN() && !yb.isNaN()) {
            val x = if (reducedMotion) 1.0 else min(1.0, into / glideSec)
            y = (ya + (yb - ya) * (1 - (1 - x) * (1 - x))).toFloat()
        }
        var enP = 0.0
        var opIn = 1.0
        if (rel > frame.ahead) continue
        if (rel >= 1) {
            val limit = if (frame.wholePhraseEntry) emerge - hdp(i) * sR else emerge
            val inNow = yb < limit
            val wasIn = ya < limit
            if (!inNow) continue
            var age = Double.POSITIVE_INFINITY
            if (carried) {
                if (!wasIn) opIn = e
            } else if (!wasIn) {
                age = into
            } else {
                for (m in 1..2) {
                    val sb = stackAt(idx - m).at(idx - m, i)
                    val sa = stackAt(idx - m - 1).at(idx - m - 1, i)
                    if (sb < limit && !(sa < limit)) {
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
            if (frame.wholePhraseEntry) {
                // While scrolling, keep the entire incoming block together until it clears the title.
                opIn *= sstep(0.0, FocusTitleRunOn.toDouble(), (frame.winBottom - y - hdp(i) * sR).toDouble())
            }
        } else if (rel == 0 && frame.ahead == 0 && idx >= 1 && !reducedMotion && into < FocusInkParams.EnDur) {
            // no line waits below: the new current one gathers out of the pool as it becomes current
            // (the prototype's entry, which otherwise runs while a line is still upcoming)
            val x = into / FocusInkParams.EnDur
            enP = (1 - sstep(0.0, 1.0, x)).pow(1.3)
            opIn = sstep(0.0, 0.25, x)
        } else if (rel == 0 && frame.wholePhraseEntry && !(ya < emerge - hdp(i) * sR)) {
            // A line too tall to wait above the title becomes the current one from out of sight: it shows as it
            // clears the title on its way up, never across it (and in any case once it has come to rest).
            val clear = frame.winBottom - (y - room.lift) - hdp(i) * sc.toFloat()
            opIn = max(sstep(0.0, FocusTitleRunOn.toDouble(), clear.toDouble()), sstep(0.9, 1.0, e))
        }
        val leaves = rel <= -currentSlot && !carried
        var soak = if (leaves) (if (reducedMotion) 1.0 else min(1.0, tsince / exitDuration)) else 0.0
        var start = if (leaves) (if (reducedMotion) 1.0 else sstep(0.0, 0.16, tsince)) else 0.0
        var exitOn = leaves
        // carried, the topmost line fades as it goes: at the end of its slide it is as gone as an exit
        if (carried && rel == -currentSlot) opIn *= 1 - e
        var trEn = false
        val stg = ((rel + 1) * 0.09).coerceIn(0.0, 0.45)
        val trM = track.m.toDouble()
        if (track.old && trM > 0) {
            soak = max(soak, sstep(stg, stg + 0.55, trM))
            start = max(start, sstep(0.0, 0.12, trM))
            exitOn = true
        } else if (track.new && rel >= -frame.history) {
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
        if (rel < 0) opIn *= 1 - stack.room(i + 1, frame, controlsShown).drop * (if (rel == -1) e else 1.0)
        y -= room.lift
        val yc = y + hdp(i) * sc.toFloat() / 2
        val pos = (i - (idx - 1 + e)).toFloat()
        val tone = focusTone(abs(pos - 1), cur.toFloat(), frame.edgeFade)
        val moving = e < 1.0 || (rel == -currentSlot && into < glideSec) || enP > 0 || ya.isNaN() != yb.isNaN()
        if (y > frame.winBottom + 10) continue
        out += FocusLineState(
            index = i, rel = rel, cur = cur.toFloat(), scale = sc.toFloat(), y = y, yCenter = yc,
            soak = soak.toFloat(), start = start.toFloat(), entry = enP.toFloat(), opacityIn = opIn.toFloat(),
            advX = advX.toFloat(), advY = advY.toFloat(), exitOn = exitOn, trackEntry = trEn, tone = tone, pos = pos,
            moving = moving && !reducedMotion,
            stirStrength = if (exitOn) sstep(0.5, 1.5, interval(i + currentSlot)).toFloat() else cadence.toFloat(),
            arrival = if (rel == 0 && !reducedMotion) min(1.0, into / min(span, 1.65)).toFloat() else 0f,
        )
    }
    return if (whole) focusWholeLines(out, metrics, frame.withRoom(room), controlsShown) else out
}

/**
 * The lines where they are drawn, after every move (the scroll, a seek's glide, a track change). In a single
 * column a line that would cross the shown controls' edge, or run up onto the cover, fades as a whole and is never
 * sliced through its glyphs. It is gone before the controls have come in over it, and back only as they leave.
 * Beside a cover the column's own ends do the same ([focusColumnEdge]).
 */
fun focusWholeLines(
    lines: List<FocusLineState>,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    controlsShown: Float,
): List<FocusLineState> {
    if (frame.edgeFade > 0f) {
        return lines.map { l -> metrics.getOrNull(l.index)?.let { l.copy(edge = focusColumnEdge(l, it, frame)) } ?: l }
    }
    val limit = frame.row1 - FocusInkParams.LyricCutGap.toFloat()
    fun gate(end: Double) = if (limit.isFinite()) sstep(0.0, end, controlsShown.toDouble()) else 0.0
    val gate = gate(FocusControlsGate)
    // (the current line is on its way clear by then: it thins as it passes, and is never away)
    val sungGate = gate(0.7)
    val highest = if (frame.topGone.isFinite()) minOf(frame.winTop, frame.topGone + FocusLeaveFade) else Float.NaN
    return lines.map { l ->
        val m = metrics.getOrNull(l.index) ?: return@map l
        var k = 1.0
        if (gate > 0.0) {
            val spare = (limit - (l.y + m.heightDp * l.scale)).toDouble()
            // the one sung comes up (or stays) as soon as it is off the keys, the others once well clear of them
            val sung = sstep(-FocusInkParams.LyricCutGap * 0.7, 0.0, spare)
            val other = sstep(0.0, FocusLineClear.toDouble(), spare)
            k = 1 - (gate + (sungGate - gate) * l.cur) * (1 - (other + (sung - other) * l.cur))
        }
        // (the current one has its room, the cover's foot gives way — not once its song is leaving; a leaving line
        // goes with its own first row)
        if ((l.rel != 0 || l.set == 1) && highest.isFinite()) {
            val from = if (l.exitOn) frame.topGone else highest - FocusLeaveFade
            val to = if (l.exitOn) frame.winTop else highest
            k *= sstep(from.toDouble(), to.toDouble(), l.y.toDouble())
        }
        if (k >= 1.0) l else l.copy(opacityIn = (l.opacityIn * k).toFloat())
    }
}

/**
 * How much of [line] the two-column window's ends leave: its long fade toward the foot, taken where the last row
 * stands and laid over the whole line, so a wrapped line whose last row has no room goes with it; and at the top
 * the same by the first row. The current line keeps out of the long fades: it is there once all of it is in the
 * window, whose top it may stand a gap over (the stack lifts it for its last row's sake).
 */
private fun focusColumnEdge(line: FocusLineState, metric: FocusLineMetric, frame: FocusLyricFrame): Float {
    val height = metric.heightDp * line.scale
    val foot = line.y + height
    val inside = sstep(0.0, FocusEdgeIn.toDouble(), (frame.winBottom - foot).toDouble())
    val (gone, length) = focusLyricFadeLine(frame)
    val lastRow = foot - minOf(height, frame.rowDp * line.scale) / 2
    val down = 1 - sstep((gone - length).toDouble(), gone.toDouble(), lastRow.toDouble())
    val top = (frame.winTop - LyricTopFadeGap).coerceAtLeast(0f)
    val up = sstep(top.toDouble(), (top + LyricTopFade).coerceAtMost(frame.winTop).toDouble(), line.y.toDouble())
    val other = down * inside * up
    // (one taller than the window has nowhere to be whole: it stays)
    val sung = if (metric.heightDp > frame.winBottom - frame.winTop) {
        1.0
    } else {
        val whole = (frame.winTop - FocusInkParams.Gap.toFloat() - 2f).coerceAtLeast(top + 1f)
        inside * sstep(top.toDouble(), whole.toDouble(), line.y.toDouble())
    }
    return (other + (sung - other) * line.cur).toFloat()
}

/** A line is wholly there this far (dp) inside the column's foot: less than the current one always rests from it. */
private const val FocusEdgeIn = 8f

/** The new line is the main disturbance. Older ink diffuses more gently above it. */
fun focusStirs(
    lines: List<FocusLineState>,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    trackOn: Boolean,
): List<FocusStir> {
    val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
    val current = lines.firstOrNull { it.rel == 0 }
    val arrival = current?.takeIf { it.arrival > 0f && it.arrival < 1f }
    // A wrapped block may reveal several phrases together. Give only the lowest one a swell.
    val incoming = lines.lastOrNull { it.rel > 0 && it.entry > 0f && !it.trackEntry && it.opacityIn > 0f }
    val budget = if (trackOn || (current != null && current.stirStrength < .5f)) 2 else 3
    val size = FocusInkParams.StirSize.toFloat()
    val stirs = ArrayList<FocusStir>(3)
    if (arrival != null) {
        val metric = metrics[arrival.index]
        val width = metric.widthDp.coerceAtLeast(64f)
        val phase = arrival.arrival.toDouble()
        val envelope = sstep(0.0, .24, phase) * (1 - sstep(.24, 1.0, phase))
        // A stable origin per phrase, including when seeking back into the same line.
        val origin = (arrival.index * 0.618034f + 0.19f) % 1f
        val drift = (0.5f - origin) * 0.6f * arrival.arrival
        val lift = sin(arrival.index * 2.17).toFloat()
        stirs += FocusStir(
            cx = frame.lyricX + width * (0.08f + origin * .84f + drift),
            cy = arrival.yCenter + (lift * 32f - 18f * arrival.arrival) * frame.dir,
            rx = width * (.55f + .14f * origin) + 32f,
            ry = metric.heightDp * .6f + 58f + lift * 12f,
            amp = (envelope * (.34 + 1.4 * arrival.stirStrength)).toFloat(),
            soak = arrival.arrival,
            seed = (arrival.index % 97) * 3.7f,
        )
    }
    if (incoming != null && incoming.stirStrength >= .5f) {
        val metric = metrics[incoming.index]
        val progress = 1f - incoming.entry
        val width = metric.widthDp * incoming.scale
        val origin = (incoming.index * .381966f + .31f) % 1f
        val envelope = incoming.opacityIn * 4f * progress * (1f - progress)
        stirs += FocusStir(
            cx = frame.lyricX + width * (.15f + .7f * origin) + incoming.advX * .35f,
            cy = incoming.yCenter + 18f * incoming.entry,
            rx = width * .42f + 24f,
            ry = metric.heightDp * incoming.scale * .45f + 32f,
            amp = .68f * envelope * incoming.stirStrength,
            soak = progress,
            seed = (incoming.index % 97) * 3.7f + 1.8f,
        )
    }
    val leaving = lines.filter { it.exitOn && it.soak < 1f }.takeLast(budget - stirs.size)
    for (l in leaving) {
        val m = metrics[l.index]
        val hw = max(60f, m.widthDp * sR / 2)
        stirs += FocusStir(
            cx = frame.lyricX + hw + l.advX * 0.6f,
            cy = l.yCenter + l.advY,
            rx = (hw + 30) * size,
            ry = (m.heightDp * sR / 2 + 34) * size,
            amp = (l.stirStrength * FocusInkParams.Stir * .32 * sstep(0.0, 0.12, l.soak.toDouble()) * (1.0 - l.soak).pow(1.4)).toFloat(),
            soak = l.soak,
            seed = (((l.index % 97) + 97) % 97) * 3.7f,
        )
    }
    return stirs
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

    /**
     * How far the type has turned with the pool, where a dark paper follows a light one or the other way round: it
     * stays the old song's until the new inks have come up under it (0..1; the lines a little before the title).
     */
    val typeTurn: Float get() = if (lingerOn) sstep(0.45, 0.6, paletteSpread.toDouble()).toFloat() else 1f
    val lineTurn: Float get() = if (lingerOn) sstep(0.3, 0.45, paletteSpread.toDouble()).toFloat() else 1f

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

/** Where the song's last line rests above the window's bottom (dp): clear of the long fade's faintest part. */
const val FocusEndTail = 56f

/**
 * How far down (dp) the window's lines go so the song's last row ends at [winEnd] — Now Playing's end clamp
 * ([com.gpo.yoin.ui.nowplaying.lyricsEndClampScrollOffsetPx]) in the stage's terms: the current row's top
 * [rowTop] seated below [winTop], the last row's bottom at [endBottom]. 0 while the song runs on below.
 */
fun focusEndShift(winTop: Float, winEnd: Float, rowTop: Float, endBottom: Float): Float {
    val k = 100f
    val seat = -((rowTop - winTop) * k).roundToInt()
    val clamp = com.gpo.yoin.ui.nowplaying.lyricsEndClampScrollOffsetPx(
        viewportPx = ((winEnd - winTop) * k).roundToInt(),
        contentPaddingTopPx = 0,
        targetToEndBottomPx = ((endBottom - rowTop) * k).roundToInt(),
        endTailPx = 0,
    )
    return (seat - minOf(seat, clamp)) / k
}

/**
 * The press, spreading pigment and staggered lyric reveal share a reversible progress value.
 * [tau] is the reference time used by the artwork, independent of the duration of the transition.
 */
data class FocusEntry(
    val e: Float,
    val tau: Float,
    val reduced: Boolean,
    val chrome: Float,
    val oldLyrics: Float,
    val sink: Float,
    val fray: Float,
    val melt: Float,
    val damp: Float,
    val geo: Float,
    val soak: Float,
    val ink: Float,
    val spin: Float,
    val stir: Float,
    /** Leaving Focus (its own curve: no press, fray or soak; the pool stays under the cover until it drains). */
    val outward: Boolean = false,
) {
    /** Under way (the settled Focus and the app at rest draw nothing of it). */
    val on: Boolean get() = e < 0.9999f

    /** How far line [rank] (|rel|) has condensed: current first, then its neighbours (staggered by rank). */
    fun lyr(rank: Int): Float = sstep(0.18 + 0.06 * rank, 0.66 + 0.06 * rank, e.toDouble()).toFloat()
}

/** The script's own time scale (s): [FocusEntry.tau] is e × this independently of playback speed. */
const val FocusEntryRefSec = 0.9

/** Entry / reduced-motion durations (s); the exit runs on a spring ([FocusInkHandoff]). */
const val FocusEntrySec = 0.52
const val FocusReducedSec = 0.35

/** quintic smootherstep */
fun smoother(x: Float): Float = x * x * x * (x * (x * 6f - 15f) + 10f)

/** The cover starts home at the exit's own speed and eases to a stop on the resting card. */
internal fun focusExitPose(x: Float): Float = x * x * (2f - x)

/**
 * The phases for progress [e]. Every phase has a single ease
 * placed on e and overlapping its neighbours (no double S, no dead plateau): the cover sinks over e .04–.80
 * while the melt, the damp and the colour ink run with it and the lines condense over .25–.75 (the app's
 * list leaving over .10–.45, so the two cross). [outward]: leaving — the cover starts home on the first
 * frame, and the press, the fray and the soak wave never replay.
 */
fun focusEntry(e: Float, reduced: Boolean = false, outward: Boolean = false): FocusEntry {
    val x = e.coerceIn(0f, 1f)
    fun s(a: Double, b: Double) = sstep(a, b, x.toDouble()).toFloat()
    return FocusEntry(
        e = x,
        tau = (x * FocusEntryRefSec).toFloat(),
        reduced = reduced,
        chrome = s(0.0, 0.33),
        oldLyrics = s(0.12, 0.50),
        sink = if (outward) 0f else s(0.0, 0.12) * (1f - s(0.14, 0.45)),
        fray = if (outward) 0f else s(0.02, 0.35),
        melt = s(0.03, 0.55),
        // Out, both fronts draw back with e itself: a second ease on the spring took half the way in one frame.
        damp = if (outward) (x / 0.85f).coerceAtMost(1f) else s(0.03, 0.75),
        geo = if (outward) focusExitPose(x) else s(0.08, 0.82),
        soak = if (outward) 0f else kotlin.math.sin(Math.PI * s(0.10, 0.60)).toFloat(),
        ink = if (outward) x else s(0.10, 0.92),
        spin = (0.22 * (s(0.15, 0.95) - 1f)).toFloat(),
        stir = kotlin.math.sin(Math.PI * s(0.20, 0.95)).toFloat(),
        outward = outward,
    )
}

/** The cover's rect now (dp, x y w h): the card, pressed in a little, then sinking along the heavy S. */
fun focusEntryRect(rest: FloatArray, full: FloatArray, en: FocusEntry): FloatArray {
    val g = if (en.reduced) 1f else en.geo
    var x = rest[0] + (full[0] - rest[0]) * g
    var y = rest[1] + (full[1] - rest[1]) * g
    var w = rest[2] + (full[2] - rest[2]) * g
    var h = rest[3] + (full[3] - rest[3]) * g
    if (!en.reduced) {
        // touching the water: it yields inward and down — it never scales up first
        val k = 1f - 0.018f * en.sink
        x += w * (1f - k) / 2f
        y += h * (1f - k) / 2f + 3.5f * en.sink
        w *= k
        h *= k
    }
    return floatArrayOf(x, y, w, h)
}

/**
 * The two fronts (dp from the cover's rect): the damp one and the colour ink ~.2 s behind it, each going
 * as far as the farthest screen corner (+120 dp). [poolIn] holds the ink back while the pool's first
 * texture is still on its way.
 */
fun focusEntryFronts(en: FocusEntry, coverNow: FloatArray, widthDp: Float, heightDp: Float, poolIn: Float = 1f): FloatArray {
    // the shader's distance: from the cover's rect, rounded toward a bloom from its centre (round 7b)
    val cx = coverNow[0] + coverNow[2] / 2f
    val cy = coverNow[1] + coverNow[3] / 2f
    var dMax = 0f
    for ((px, py) in arrayOf(0f to 0f, widthDp to 0f, 0f to heightDp, widthDp to heightDp)) {
        val dx = maxOf(coverNow[0] - px, 0f, px - coverNow[0] - coverNow[2])
        val dy = maxOf(coverNow[1] - py, 0f, py - coverNow[1] - coverNow[3])
        val qRect = kotlin.math.hypot(dx, dy)
        val qRound = kotlin.math.hypot(px - cx, py - cy) - 0.5f * maxOf(coverNow[2], coverNow[3])
        dMax = maxOf(dMax, qRect + (maxOf(qRect, qRound) - qRect) * 0.65f)
    }
    // past the farthest corner by the front's own feather and its lobes' widest swing
    dMax += 120f + 190f
    return floatArrayOf(-40f + en.damp * dMax, -80f + en.ink * poolIn * (dMax + 40f))
}

/**
 * Entering Focus, the lines: they don't fade in as a block — each condenses out of the ink, the current
 * line first, its neighbours ~.1 s apart; lines already leaving at the top come in late. Nothing surfaces
 * before the colour ink has reached it ([inkFront], dp below the cover's foot): the words come out of the
 * ink, not out of the dry room. Reduced motion: all of them with e.
 */
fun focusEntryLines(lines: List<FocusLineState>, en: FocusEntry, coverNow: FloatArray, inkFront: Float, dir: Float): List<FocusLineState> {
    // Back previews must not run the staggered reveal in reverse. In a tall column
    // that made the last few rows disappear and pop back on cancellation.
    if (!en.on || en.outward) return lines
    val foot = coverNow[1] + coverNow[3]
    return lines.map { l ->
        when {
            en.reduced -> l.copy(entryOp = en.e)
            l.exitOn -> l.copy(entryOp = sstep(0.55, 0.9, en.e.toDouble()).toFloat())
            else -> {
                val g = en.lyr(kotlin.math.abs(l.rel))
                val gather = (1f - g).toDouble().pow(1.2).toFloat()
                val dl = maxOf(0f, l.yCenter - foot)
                // the front delays a line only a little: past e .25–.42 it comes up wherever it is
                val reached = maxOf(sstep((dl - 90f).toDouble(), (dl + 40f).toDouble(), inkFront.toDouble()), sstep(0.25, 0.42, en.e.toDouble())).toFloat()
                val op = sstep(0.0, 0.3, g.toDouble()).toFloat() * reached
                if (gather > l.entry) {
                    l.copy(
                        entry = gather,
                        advX = dir * FocusInkParams.EnDrift.toFloat() * gather,
                        advY = 16f * gather,
                        trackEntry = true,
                        moving = true,
                        entryOp = op,
                    )
                } else {
                    l.copy(entryOp = op)
                }
            }
        }
    }
}

/**
 * Keep the same path when interrupted, including a second reversal during a spring return.
 * Only change between the entry and exit paths at their common endpoints.
 */
class FocusInkHandoff {
    var e = 0f
        private set
    private var v = 0f
    private var target = 0f
    private var lastApp = 0f
    private var exitPath = false

    fun entry(reduced: Boolean): FocusEntry = focusEntry(e, reduced, outward = exitPath)

    /** The app cover's rect at rest (dp, x y w h), the stage's start and end. */
    var restCover: FloatArray? = null
        private set

    /** The app list's top in focus (dp), where the ink lyrics hand off. */
    var focusLyricsTop = Float.NaN
        private set

    /** The window changed under the stage: its latched places are the old window's. The progress goes on. */
    fun relayout() {
        restCover = null
        focusLyricsTop = Float.NaN
    }

    val active: Boolean get() = e > 0.001f || target > 0f

    /** Heading into Focus (or staying there). */
    val inward: Boolean get() = target >= 1f

    /**
     * One frame: [appFocus] the app's focus progress; returns the stage's. In over [FocusEntrySec]; out on the
     * spring the player's other stages settle on, whatever asked for it (a back gesture's release, 3-button
     * back, a tap on the cover). A back gesture's preview is not here: it moves the finished picture.
     */
    fun step(
        appFocus: Float,
        dt: Double,
        reduced: Boolean,
        appCover: FloatArray?,
        appLyricsTop: Float,
    ): Float {
        val a = appFocus.coerceIn(0f, 1f)
        if (e == 1f) exitPath = true
        if (e == 0f) exitPath = false
        target = when {
            a >= 0.999f -> 1f
            a <= 0.001f -> 0f
            a > lastApp + 1e-4f -> 1f
            a < lastApp - 1e-4f -> 0f
            else -> target
        }
        lastApp = a
        // latched only where the app's own layout is settled: at rest before the stage moves, in focus once
        // it has arrived (the app's layout now rides the stage's clock, so in between it moves)
        if (a <= 0.001f && e <= 0f && appCover != null) restCover = appCover.copyOf()
        if (a >= 0.999f && e >= 1f && !appLyricsTop.isNaN()) focusLyricsTop = appLyricsTop
        // Keep the ink and type on the same clock, carrying velocity across a reversal.
        val h = dt.toFloat().coerceIn(0f, 0.05f)
        if (target <= 0f && !reduced) {
            leave(h.coerceAtMost(FocusExitMaxStep))
        } else {
            val sign = if (target > e) 1f else if (target < e) -1f else 0f
            val rate = sign / (if (reduced) FocusReducedSec else FocusEntrySec).toFloat()
            v += (rate - v) * (1f - kotlin.math.exp(-h / 0.04f))
            e += v * h
        }
        if (e >= 1f && target >= 1f) {
            e = 1f
            v = 0f
        } else if (e <= FocusExitRest && target <= 0f) {
            // home; the stage lets go once the app's own cover has arrived under it
            e = if (a > AppHome && !reduced) HoldAtRest else 0f
            v = 0f
        }
        e = e.coerceIn(0f, 1f)
        return e
    }

    /** The exit's spring over [dt] s, from the speed it has (an entry caught half-way turns round). */
    private fun leave(dt: Float) {
        val damp = 2f * exitDamping * sqrt(exitStiffness)
        var left = dt
        while (left > 1e-6f) {
            val h = min(left, 0.001f)
            v += (-exitStiffness * e - damp * v) * h
            e += v * h
            left -= h
        }
    }

    private companion object {
        private val spec = YoinMotion.stageSettleSpring<Float>() as? SpringSpec<Float>
        val exitStiffness = spec?.stiffness ?: 700f
        val exitDamping = spec?.dampingRatio ?: 0.85f
    }
}

/** The most (s) one late frame may move the exit: its first frames can take 100 ms, in which the spring is half-way home. */
internal const val FocusExitMaxStep = 0.02f

/** Closer to rest than this, the app's own player has taken over (the cover is within a pixel of its place). */
private const val FocusExitRest = 0.004f

/** The app's focus progress at which its cover stands still. */
private const val AppHome = 0.004f
private const val HoldAtRest = 1e-4f

/** Leaving, the lyrics go home with the cover from the first frame, and are there before the list takes over. */
internal fun FocusEntry.lyricReturnProgress(): Float =
    if (!outward || reduced) 0f else 1f - sstep(0.40, 1.0, e.toDouble()).toFloat()

/**
 * Each line lands on its row in the list. A line the list has no row for (Focus shows more of them where its type
 * is smaller) goes with its neighbour toward the current one: following the current line, it was run over by it.
 */
internal inline fun focusReturnLines(
    lines: List<FocusLineState>,
    progress: Float,
    center: (Int) -> Float,
): List<FocusLineState> {
    if (progress <= 0f) return lines
    if (lines.none { it.rel == 0 }) return lines
    if (!center(0).isFinite()) return lines
    val moves = lines.associate { it.rel to center(it.rel) - it.yCenter }
    return lines.map { line ->
        var rel = line.rel
        while (rel != 0 && moves[rel]?.isFinite() != true) rel += if (rel > 0) -1 else 1
        val dy = moves.getValue(rel) * progress
        line.copy(y = line.y + dy, yCenter = line.yCenter + dy, moving = true)
    }
}

// Hand the lines to the list only once they have landed on its rows (lyricReturnProgress is 1 from
// e .40 down). The two layouts wrap and size a line differently, so they take turns: the ink is all but gone
// before the list can be read, and neither is more than a trace where they pass.
internal fun focusReturnInkShare(e: Float): Float = sstep(0.18, 0.40, e.toDouble()).toFloat()

/** How much of the app's list shows on the way out, after [focusReturnInkShare] has let go. */
internal fun focusReturnListShare(e: Float): Float = 1f - sstep(0.06, 0.26, e.toDouble()).toFloat()

/** Interpolate between player ticks, but never sing a new line on a stalled player. */
internal fun FocusSongClock.interpolatedTime(reported: Double, estimate: Double): Double {
    val next = lineAt(reported) + 1
    val limit = if (next < lineCount) startSec(next) - 0.0001 else Double.POSITIVE_INFINITY
    return minOf(estimate, reported + 0.35, limit)
}

/** Who draws what on one frame: the stage, or the app's own cover and lyric list ([listShown] of it). */
data class FocusHandover(
    val drawing: Boolean,
    val coverOwned: Float,
    val lyricsOwned: Float,
    val listShown: Float,
    val poolActive: Boolean,
)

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
    reduced: Boolean = false,
    outward: Boolean = false,
): FocusHandover {
    val drawing = e > 1e-5f && artReady
    // The app's lyric list leaves in the first half of the entry while the ink lines
    // condense out of the ink behind it ([focusEntryLines]); reduced motion: a plain cross-fade with e
    val ink = when {
        outward -> focusReturnInkShare(e)
        reduced -> e.coerceIn(0f, 1f)
        else -> focusEntry(e).oldLyrics
    }
    val owned = if (drawing && hasLyrics && !glyphsFailed) ink else 0f
    return FocusHandover(
        drawing = drawing,
        coverOwned = if (drawing) 1f else 0f,
        lyricsOwned = owned,
        listShown = if (outward && drawing && hasLyrics && !glyphsFailed) focusReturnListShare(e) else 1f - owned,
        poolActive = drawing && poolReady,
    )
}
