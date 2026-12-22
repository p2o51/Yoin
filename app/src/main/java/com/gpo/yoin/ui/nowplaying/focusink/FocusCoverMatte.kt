package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * A cover printed with white or black bars round its picture (a frame, a letterbox): dissolving in Focus, the
 * bars bled into the pool as white smears, and white became one of its inks. Focus shows the picture inside
 * them. Read once per cover, off the main thread; the app's own cover keeps its bars, so the way in and out
 * eases them off and on again with the melt.
 *
 * Bars are taken only where they are plain: near-uniform white or black from the edge, the same on the opposite
 * side, then a clear step into a picture that isn't that colour itself. A white-paper design, a solid cover, one
 * light side: left as they are.
 */

/** The bars' depths as shares of the cover's width / height, up to where the picture is clean of them. */
@Immutable
data class FocusCoverMatte(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val none: Boolean get() = left <= 0f && top <= 0f && right <= 0f && bottom <= 0f

    /** Too wide to crop away: the cover's edges stand inside the bars instead. */
    val wide: Boolean get() = maxOf(maxOf(left, right), maxOf(top, bottom)) > FocusThinMatte

    /** The picture inside the bars (uv: x, y, w, h). */
    val picture: FloatArray get() = floatArrayOf(left, top, 1f - left - right, 1f - top - bottom)

    /** What a settled Focus shows of the cover (uv: x, y, w, h): the picture; past thin bars its middle, undistorted. */
    val window: FloatArray
        get() {
            val p = picture
            if (wide) return p
            val s = min(p[2], p[3])
            return floatArrayOf(p[0] + (p[2] - s) / 2f, p[1] + (p[3] - s) / 2f, s, s)
        }

    /** How far the cover's rect draws in on each side (left, top, right, bottom): wide bars only. */
    val inset: FloatArray get() = if (wide) floatArrayOf(left, top, right, bottom) else FloatArray(4)

    companion object {
        val None = FocusCoverMatte(0f, 0f, 0f, 0f)
    }
}

/** Bars up to this share of a side are cropped away, the picture filling the cover's own rect. */
const val FocusThinMatte = 0.06f

/** Deeper than this a side is no bar any more; a frame on all four sides is a design sooner. */
private const val MaxBar = 0.30f
private const val MaxFrame = 0.20f

/** The wide bars' edges dissolve over this share of the picture's shorter side. */
internal const val FocusMatteFeather = 0.24f

/** An inset this deep has its edge dissolving in full. */
private const val MatteEdgeFull = 0.04f

/** [r] (dp: x, y, w, h) with [inset]'s share [k] of it taken off each side. */
internal fun focusMatteRect(r: FloatArray, inset: FloatArray, k: Float): FloatArray = if (k <= 0f || inset.all { it == 0f }) {
    r
} else {
    floatArrayOf(
        r[0] + r[2] * inset[0] * k,
        r[1] + r[3] * inset[1] * k,
        r[2] * (1f - (inset[0] + inset[2]) * k),
        r[3] * (1f - (inset[1] + inset[3]) * k),
    )
}

/**
 * Where the cover pass samples the cover: uv → x + u·w, y + v·h ([0]..[3]), kept inside [4]..[7] (x0, y0, x1, y1).
 * [k] is how far the bars are off (the melt); [inset] what the shared rect gives up just now (its own cover's
 * bars, or on the way from the last one's), so a picture under a moving edge stays where it is.
 */
internal fun focusMatteSampling(matte: FocusCoverMatte, inset: FloatArray, k: Float): FloatArray {
    val r = focusMatteRect(Whole, inset, k)
    if (matte.none || k <= 0f) return floatArrayOf(r[0], r[1], r[2], r[3], 0f, 0f, 1f, 1f)
    val w = matte.window
    val x0 = w[0] * k
    val y0 = w[1] * k
    val x1 = 1f - (1f - w[0] - w[2]) * k
    val y1 = 1f - (1f - w[1] - w[3]) * k
    return if (matte.wide) {
        floatArrayOf(r[0], r[1], r[2], r[3], x0, y0, x1, y1)
    } else {
        floatArrayOf(x0 + r[0] * (x1 - x0), y0 + r[1] * (y1 - y0), r[2] * (x1 - x0), r[3] * (y1 - y0), x0, y0, x1, y1)
    }
}

private val Whole = floatArrayOf(0f, 0f, 1f, 1f)

/** The layout with the edges that drew in off wide bars dissolving too, [share] of the layout's side depth. */
internal fun FocusInkLayout.withMatte(inset: FloatArray, k: Float, share: Float): FocusInkLayout {
    if (k <= 0f || inset.all { it == 0f }) return this
    val on = FloatArray(4) { (inset[it] * k / MatteEdgeFull).coerceIn(0f, 1f) }
    return copy(
        edges = FloatArray(4) { max(edges[it], on[it] * share) },
        far = FloatArray(4) { far[it] * (1f - on[it]) },
    )
}

/** Reads [argb] ([w] × [h]) for bars. [FocusCoverMatte.None] whenever it isn't plain. */
fun focusCoverMatte(argb: IntArray, w: Int, h: Int): FocusCoverMatte {
    if (w < 32 || h < 32 || argb.size < w * h) return FocusCoverMatte.None
    val bars = Side.entries.map { readBar(argb, w, h, it) }
    val steps = FloatArray(4) { i -> bars[i]?.let { step(argb, w, h, Side.entries[i], it, bars) } ?: 0f }
    val framed = bars.all { it != null && same(it, bars[0]!!) } && steps.all { it >= StepWeak }
    fun pair(a: Int, b: Int): Boolean {
        val p = bars[a] ?: return false
        val q = bars[b] ?: return false
        if (!same(p, q) || max(steps[a], steps[b]) < StepClear || min(steps[a], steps[b]) < StepWeak) return false
        val lo = min(p.depth, q.depth)
        val hi = max(p.depth, q.depth)
        // a frame may stand deeper at its foot (an instant print); two bars alone are a letterbox's, even
        return hi - lo <= 0.01f || lo >= hi * if (framed) 0.25f else 0.6f
    }
    val sides = pair(0, 2)
    val ends = pair(1, 3)
    if (!sides && !ends) return FocusCoverMatte.None
    fun at(i: Int, on: Boolean) = if (on) bars[i]!!.clean else 0f
    val m = FocusCoverMatte(at(0, sides), at(1, ends), at(2, sides), at(3, ends))
    val deepest = maxOf(maxOf(m.left, m.right), maxOf(m.top, m.bottom))
    if (deepest > if (sides && ends) MaxFrame else MaxBar) return FocusCoverMatte.None
    return if (goesOn(argb, w, h, m, bars[if (sides) 0 else 1]!!)) FocusCoverMatte.None else m
}

private enum class Side { Left, Top, Right, Bottom }

/** One side's bar: its colour, its depth, and the depth where the picture is clean of it (shares). */
private class Bar(val light: Boolean, val rgb: IntArray, val depth: Float, val clean: Float)

// White takes more noise (and paper is rarely pure); black is quiet, and dark pictures stand close to it.
private const val LightTol = 20
private const val DarkTol = 12
private const val LightStep = 36
private const val DarkStep = 24

/** The share of the line inside the bar that must have left its colour: plainly on one side, at least partly on the other. */
private const val StepClear = 0.7f
private const val StepWeak = 0.35f

/** At most this share of the picture may be the bar's colour itself. */
private const val PictureOwn = 0.4f

private fun off(p: Int, rgb: IntArray): Int =
    max(abs((p shr 16 and 0xFF) - rgb[0]), max(abs((p shr 8 and 0xFF) - rgb[1]), abs((p and 0xFF) - rgb[2])))

private fun same(a: Bar, b: Bar): Boolean = a.light == b.light && (0..2).all { abs(a.rgb[it] - b.rgb[it]) <= 14 }

/** The pixel [d] in from [side], at [t] (0..1) along it. */
private fun at(argb: IntArray, w: Int, h: Int, side: Side, d: Int, t: Float): Int {
    val along = if (side == Side.Left || side == Side.Right) h else w
    val i = (t * along).toInt().coerceIn(0, along - 1)
    return when (side) {
        Side.Left -> argb[i * w + d]
        Side.Right -> argb[i * w + w - 1 - d]
        Side.Top -> argb[d * w + i]
        Side.Bottom -> argb[(h - 1 - d) * w + i]
    }
}

private const val Along = 160

private inline fun shareAlong(from: Float = 0f, to: Float = 1f, hit: (Float) -> Boolean): Float {
    var n = 0
    for (i in 0 until Along) if (hit(from + (to - from) * (i + 0.5f) / Along)) n++
    return n / Along.toFloat()
}

private fun readBar(argb: IntArray, w: Int, h: Int, side: Side): Bar? {
    val size = if (side == Side.Left || side == Side.Right) w else h
    val rim = (0 until 3 * Along).map { at(argb, w, h, side, it / Along, (it % Along + 0.5f) / Along) }
    val rgb = IntArray(3) { c -> rim.map { it shr (16 - 8 * c) and 0xFF }.sorted()[rim.size / 2] }
    val light = rgb.min() >= 200 && rgb.max() - rgb.min() <= 28
    if (!light && rgb.max() > 44) return null
    val tol = if (light) LightTol else DarkTol
    val limit = (size * MaxBar).toInt() + 1
    var d = 0
    while (d <= limit && shareAlong { off(at(argb, w, h, side, d, it), rgb) <= tol } >= 0.97f) d++
    if (d < 2 || d > limit) return null
    // The picture is clean once most of the line has left the bar's colour for good: past a soft edge, and past
    // the ringing a JPEG block leaves on both sides of it.
    val step = if (light) LightStep else DarkStep
    val reach = d + max(8, (size * 0.015f).toInt())
    var clean = d
    while (clean < reach && shareAlong { off(at(argb, w, h, side, clean, it), rgb) > step } < StepWeak) clean++
    if (clean >= reach) return null
    // A soft edge (a scaled cover's) carries the bar's colour a few pixels on, thinner and thinner: past those too.
    fun far(i: Int): Float {
        var sum = 0
        for (j in 0 until Along) sum += off(at(argb, w, h, side, i, (j + 0.5f) / Along), rgb)
        return sum / Along.toFloat()
    }
    val soft = clean + max(6, size / 100)
    while (clean < soft && far(clean) < 0.96f * (1..4).maxOf { far(clean + it) }) clean++
    return Bar(light, rgb, d / size.toFloat(), (clean + 2) / size.toFloat())
}

/** How much of the line just inside [bar] has left its colour, and still has a little further in (0..1). */
private fun step(argb: IntArray, w: Int, h: Int, side: Side, bar: Bar, bars: List<Bar?>): Float {
    val size = if (side == Side.Left || side == Side.Right) w else h
    // along the picture only: the frame's other sides cross this line at its ends
    val first = if (side == Side.Left || side == Side.Right) Side.Top else Side.Left
    val a = bars[first.ordinal]?.clean ?: 0f
    val b = 1f - (bars[first.ordinal + 2]?.clean ?: 0f)
    val step = if (bar.light) LightStep else DarkStep
    return floatArrayOf(0f, 0.02f, 0.05f).minOf { further ->
        val d = ((bar.clean + further) * size).toInt().coerceAtMost(size / 2)
        shareAlong(a, b) { off(at(argb, w, h, side, d, it), bar.rgb) > step }
    }
}

/** The bars' colour goes on inside: paper, not a matte. */
private fun goesOn(argb: IntArray, w: Int, h: Int, m: FocusCoverMatte, bar: Bar): Boolean {
    val p = m.picture
    val tol = if (bar.light) LightTol else DarkTol
    var own = 0
    for (i in 0 until 48 * 48) {
        val x = ((p[0] + p[2] * (i % 48 + 0.5f) / 48f) * w).toInt().coerceIn(0, w - 1)
        val y = ((p[1] + p[3] * (i / 48 + 0.5f) / 48f) * h).toInt().coerceIn(0, h - 1)
        if (off(argb[y * w + x], bar.rgb) <= tol) own++
    }
    return own > PictureOwn * 48 * 48
}

/** [argb] with the bars painted over by the picture's nearest pixels: its blurred copies then hold none of them. */
internal fun focusMatteFilled(argb: IntArray, w: Int, h: Int, matte: FocusCoverMatte): IntArray {
    val x0 = (matte.left * w).toInt()
    val x1 = w - 1 - (matte.right * w).toInt()
    val y0 = (matte.top * h).toInt()
    val y1 = h - 1 - (matte.bottom * h).toInt()
    return IntArray(w * h) { argb[(it / w).coerceIn(y0, y1) * w + (it % w).coerceIn(x0, x1)] }
}
