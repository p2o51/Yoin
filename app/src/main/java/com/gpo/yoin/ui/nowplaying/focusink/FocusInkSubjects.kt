package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * YOI-65 (51 on an unfolded Fold, the two-column Focus): too much of the cover showed on its right, and the
 * ink's edge ran through people — one member half-erased, a four-person cover's rightmost face half there
 * ("half an eye"): uncanny. Where a cover's side dissolves into the pool (two columns, the big cover with the
 * spine), the stage now chooses, once per cover, where that side's edge stands and how wide its dissolve is:
 *
 * - by default a little left of the rect's edge (less of the cover's right side shows);
 * - never through a face: a face is either kept whole or goes wholly into the ink — preferring to pull the
 *   edge left so the face dissolves (faces: Android's own android.media.FaceDetector, frontal faces);
 * - in a quiet stretch of the picture: the dissolve's band sits where the cover has little detail (a column
 *   profile of the cover's edge energy), so a figure without a findable face isn't cut in half either.
 *
 * Where the band has to fit between subjects it gets narrower, and the edge's sideways wander with it, so it
 * can. The look stays the owner's ink edge; only where it stands and its width change, per cover.
 */

/** A face on the cover (uv, 0..1 of the cover's width / height): its centre and half its width. */
data class FocusFace(val cx: Float, val cy: Float, val halfW: Float)

/** What the stage knows of a cover's subjects. [columns]: detail per column, mean 1 (empty = unknown). */
class FocusCoverSubjects(val faces: List<FocusFace>, val columns: FloatArray) {
    companion object {
        val None = FocusCoverSubjects(emptyList(), FloatArray(0))
    }
}

/**
 * Where a dissolving right edge stands ([k], a share of the cover's width: the edge the dissolve is measured
 * from) and how wide its band and wander are ([f], × the layout's).
 */
data class FocusCoverCut(val k: Float, val f: Float) {
    companion object {
        val Full = FocusCoverCut(1f, 1f)
    }
}

/** The edge's default: this share of the cover's width (51: less of the right side than the whole rect). */
const val FocusCutDefault = 0.88f
private const val FocusCutMin = 0.6f
private val FocusCutFeathers = floatArrayOf(1f, 0.85f, 0.7f, 0.55f, 0.4f, 0.3f, 0.25f)
private const val FaceWeight = 3f

/** Losing a face to the ink: a cover's only face is its subject (kept), one of a group may go. */
private const val SoleFaceLoss = 1.5f
private const val GroupFaceLoss = 0.15f
private const val DetailWeight = 0.6f
private const val RightWeight = 1f
private const val LeftWeight = 0.6f
private const val NarrowWeight = 0.6f

/** The cover's opacity at [x] (share of its width) for a right edge at [k] with a dissolve [sD] deep (coverPass's profile). */
internal fun focusCutAlpha(x: Float, k: Float, sD: Float): Float {
    val v = (((k - x) / sD + 0.5f) / 1.5f).coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}

private fun ambiguity(a: Float) = 4f * a * (1f - a)

/**
 * The cut for a cover with [subjects] whose right edge dissolves [sideDepth] deep and wanders [wander]
 * either way (both as shares of the cover's width, at the layout's own feather).
 */
fun focusCoverCut(subjects: FocusCoverSubjects, sideDepth: Float, wander: Float): FocusCoverCut {
    if (sideDepth <= 0f) return FocusCoverCut.Full
    val cols = subjects.columns
    var best = FocusCoverCut(FocusCutDefault, 1f)
    var bestCost = Float.MAX_VALUE
    val floor = 1f - 0.9f * sideDepth - 0.15f
    for (f in FocusCutFeathers) {
        val sD = sideDepth * f
        // the edge wanders about this far either way at a face (the warp's typical reach, not its worst)
        val wm = wander * f * 0.5f
        var ki = 0
        while (true) {
            val k = FocusCutMin + ki * 0.01f
            if (k > 1.0001f) break
            ki++
            var cost = 0f
            val loss = if (subjects.faces.size == 1) SoleFaceLoss else GroupFaceLoss
            for (face in subjects.faces) {
                val x0 = face.cx - face.halfW - wm
                val x1 = face.cx + face.halfW + wm
                var lo = 1f
                var hi = 0f
                var sum = 0f
                for (s in 0..12) {
                    val a = focusCutAlpha(x0 + (x1 - x0) * s / 12f, k, sD)
                    lo = min(lo, a)
                    hi = max(hi, a)
                    sum += a
                }
                // whole or wholly gone, never in between; and a face lost to the ink is a subject lost
                val w = (face.halfW / 0.06f).coerceIn(0.6f, 1.6f)
                cost += FaceWeight * min(1f - lo, hi) * w + loss * (1f - sum / 13f) * w
            }
            if (cols.isNotEmpty()) {
                // the mean detail under the band (1 = the cover's own mean): the band wants a quiet stretch
                var num = 0f
                var den = 0f
                for (c in cols.indices) {
                    val amb = ambiguity(focusCutAlpha((c + 0.5f) / cols.size, k, sD))
                    num += cols[c] * amb
                    den += amb
                }
                if (den > 1e-3f) cost += DetailWeight * (num / den - 1f)
            }
            val d = k - FocusCutDefault
            cost += if (d > 0f) RightWeight * (d / 0.12f) * (d / 0.12f) else LeftWeight * (d / 0.3f) * (d / 0.3f)
            cost += NarrowWeight * ((1f - f) / 0.6f) * ((1f - f) / 0.6f)
            // never much less of the cover whole than the layout's own edge leaves
            val opaque = k - 0.9f * sD
            if (opaque < floor) cost += ((floor - opaque) / 0.2f) * ((floor - opaque) / 0.2f)
            if (cost < bestCost - 1e-5f) {
                bestCost = cost
                best = FocusCoverCut(k, f)
            }
        }
    }
    return best
}

/**
 * The cover's detail per column ([n] columns, mean 1, lightly smoothed): luminance edge energy over the
 * picture's upper four fifths (its foot dissolves into the pool anyway). [argb] is [w] × [h].
 */
fun focusColumnDetail(argb: IntArray, w: Int, h: Int, n: Int = 48): FloatArray {
    if (w < 3 || h < 3 || argb.size < w * h) return FloatArray(0)
    fun lum(p: Int): Float = ((p shr 16 and 0xFF) * 0.299f + (p shr 8 and 0xFF) * 0.587f + (p and 0xFF) * 0.114f) / 255f
    val raw = FloatArray(n)
    val rows = (h * 0.8f).toInt().coerceAtLeast(2)
    for (y in 1 until rows) {
        for (x in 1 until w) {
            val l = lum(argb[y * w + x])
            val e = abs(l - lum(argb[y * w + x - 1])) + abs(l - lum(argb[(y - 1) * w + x]))
            raw[min(n - 1, x * n / w)] += e
        }
    }
    val smooth = FloatArray(n) { i ->
        var s = 0f
        var c = 0
        for (j in max(0, i - 2)..min(n - 1, i + 2)) {
            s += raw[j]
            c++
        }
        s / c
    }
    val mean = smooth.average().toFloat()
    if (mean <= 1e-6f) return FloatArray(0)
    for (i in smooth.indices) smooth[i] /= mean
    return smooth
}
