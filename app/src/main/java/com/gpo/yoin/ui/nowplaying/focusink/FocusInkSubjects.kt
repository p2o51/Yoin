package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * YOI-65 (51 on an unfolded Fold, the two-column Focus): too much of the cover showed on its right, and the
 * ink's edge ran through people — one member half-erased, a group's rightmost face half there: uncanny.
 * Where a cover's side dissolves into the pool (two columns, the big cover with the spine) the dissolve is
 * now a narrow band at the cover's outer edge (see [FocusWideBand]); the cover's faces (Android's own
 * android.media.FaceDetector, frontal faces, read once per cover) and its column detail only shift where
 * that band sits, so a face near the edge is kept whole rather than cut.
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
 * from), how wide its band and wander are ([f], × the layout's), and the bottom edge's dissolve depth
 * ([bottom], a share of the cover's height; NaN = the layout's own).
 */
data class FocusCoverCut(val k: Float, val f: Float, val bottom: Float = Float.NaN) {
    companion object {
        val Full = FocusCoverCut(1f, 1f)
    }
}

/*
 * YOI-65, device check (少女時代 "THE BEST", nine in a row): a wide dissolve band (~40 % of the cover) always
 * leaves someone half there, whatever face detection says. So on wide layouts the band is NARROW, fixed and
 * generic: the right and bottom dissolves take only the cover's outer [FocusWideBand], and at least
 * [FocusWideClear] of it stays fully clear. Faces and detail may only shift where that narrow band sits.
 */

/** Only widen the wash where the enlarged tablet print extends into the lyric column. */
internal fun focusRightBand(subjects: FocusCoverSubjects, lyricLeft: Float, side: Float, edge: Float): Float {
    if (!lyricLeft.isFinite() || side <= lyricLeft || side <= 0f) return FocusWideBand
    val overlap = 1f - lyricLeft / side
    val faceEnd = subjects.faces.maxOfOrNull { it.cx + it.halfW } ?: 0f
    return minOf(FocusWideBand + overlap, edge - faceEnd).coerceIn(FocusWideBand, 0.36f)
}

/** The wide layouts' dissolve band: this share of the cover's width (right) / height (bottom). */
const val FocusWideBand = 0.11f

/** At least this share of the cover stays fully clear (no dissolve at all) on wide layouts. */
const val FocusWideClear = 0.85f

/** The band's edge by default (the dissolve runs from [FocusCutDefault] − band to about the rect's edge). */
const val FocusCutDefault = FocusWideClear + FocusWideBand

private const val FaceWeight = 3f
private const val DetailWeight = 0.6f
private const val ShiftWeight = 0.4f

/** The cover's opacity at [x] (share of its width) for a right edge at [k] with a dissolve [sD] deep (coverPass's profile). */
internal fun focusCutAlpha(x: Float, k: Float, sD: Float): Float {
    val v = (((k - x) / sD + 0.5f) / 1.5f).coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}

private fun ambiguity(a: Float) = 4f * a * (1f - a)

/**
 * Where the narrow band ([band], a share of the cover's width) stands for a cover with [subjects]: from
 * [FocusCutDefault] up to the rect's edge (never left of it — the clear share is kept), shifted off a face
 * that would sit in it and toward a quiet stretch. The band's width never changes. [k] of the result is the
 * edge the band is measured from; its fully clear part ends at k − band.
 */
fun focusCoverCut(subjects: FocusCoverSubjects, band: Float = FocusWideBand): FocusCoverCut {
    if (band <= 0f) return FocusCoverCut.Full
    val cols = subjects.columns
    val kMin = FocusWideClear + band
    var best = kMin
    var bestCost = Float.MAX_VALUE
    var k = kMin
    while (k <= 1.0001f) {
        var cost = 0f
        for (face in subjects.faces) {
            val x0 = face.cx - face.halfW
            val x1 = face.cx + face.halfW
            var lo = 1f
            var hi = 0f
            for (s in 0..12) {
                val a = focusCutAlpha(x0 + (x1 - x0) * s / 12f, k, band)
                lo = min(lo, a)
                hi = max(hi, a)
            }
            cost += FaceWeight * min(1f - lo, hi) * (face.halfW / 0.06f).coerceIn(0.6f, 1.6f)
        }
        if (cols.isNotEmpty()) {
            var num = 0f
            var den = 0f
            for (c in cols.indices) {
                val amb = ambiguity(focusCutAlpha((c + 0.5f) / cols.size, k, band))
                num += cols[c] * amb
                den += amb
            }
            if (den > 1e-3f) cost += DetailWeight * (num / den - 1f)
        }
        cost += ShiftWeight * ((k - kMin) / band) * ((k - kMin) / band)
        if (cost < bestCost - 1e-5f) {
            bestCost = cost
            best = k
        }
        k += 0.005f
    }
    return FocusCoverCut(best, 1f)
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
