package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.runtime.Immutable
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/*
 * The live pool uses focusCoverInk. For the static compatibility renderer we retain
 * Focus v15's colours, once per track (owner's prototype yoin-focus-v15.html, `palette()` and
 * `palTarget()`): k-means (7) on the cover at 40×40 in OKLab; the most chromatic big cluster is the
 * primary, three more inks are picked by share × chroma, at least 22° of hue (or 0.2 of lightness)
 * apart; their lightness ORDER is kept and they are placed in a band the lyrics read on (light
 * .81–.93, dark .33–.50), and the pool gives each ink about its share of the cover. The accent ink
 * is the cover's primary at the far end of the tone scale (deep on light paper, bright on dark;
 * black / white for a black-and-white cover). Text, paper and pigment roles come off the primary hue.
 *
 * Pure Kotlin, JVM-tested (FocusInkPaletteTest).
 */

/** What Focus reads off one cover. Built off the main thread with the cover's other colours. */
@Immutable
class FocusInkSource(
    /** 40×40 ARGB, row-major: the cover sampled bilinearly at each cell's centre (the prototype's `drawImage`). */
    val sample40: IntArray,
    /** 32×32 ARGB: the cover at 36² with 2 px cut off each side, Gaussian-blurred (σ 1.2 px). */
    val small32: IntArray,
    /** Mean relative luminance of the cover's top 8% (the status bar's scrim and icons). */
    val topLuminance: Float,
) {
    companion object {
        const val SampleSize = 40
        const val SmallSize = 32

        /** Reads [pixels] (ARGB, [width] × [height]). Null when there is nothing to read. */
        fun from(pixels: IntArray, width: Int, height: Int): FocusInkSource? {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return null
            // The prototype downsizes with canvas drawImage, a bilinear sample at each cell's centre
            // (not an average): its palette depends on that, so this does the same.
            val w = width.toFloat()
            val h = height.toFloat()
            val sample = bilinearResample(pixels, width, height, 0f, 0f, w, h, SampleSize, SampleSize)
            val s36 = bilinearResample(pixels, width, height, 0f, 0f, w, h, 36, 36)
            val blurred = gaussianBlur(s36, 36, 36, 1.2)
            val small = IntArray(SmallSize * SmallSize) { i -> blurred[(i / SmallSize + 2) * 36 + (i % SmallSize + 2)] }
            val stripH = max(1, (height * 0.08).toInt())
            val top = bilinearResample(pixels, width, height, 0f, 0f, width.toFloat(), stripH.toFloat(), 16, 2)
            val topLum = top.sumOf { relativeLuminance(argbToRgb(it)) } / top.size
            return FocusInkSource(sample, small, topLum.toFloat())
        }
    }
}

/** One palette per artwork. In the live pool, dark is the paper polarity, independent of system appearance. */
@Immutable
class FocusInkPalette(
    val dark: Boolean,
    /** No colour worth the name (max cluster chroma < .04). */
    val mono: Boolean,
    val primaryHue: Double,
    val primaryChroma: Double,
    /** The pool's four inks in OKLab, biggest share first. */
    val area: List<DoubleArray>,
    /** Cumulative shares of the first three inks (the pool's band edges). */
    val cum: DoubleArray,
    /** The accent ink, OKLab. */
    val accent: DoubleArray,
    val base: Rgb,
    val paper: Rgb,
    val lyricActive: Rgb,
    val lyricRest: Rgb,
    val title: Rgb,
    val dim: Rgb,
    val pigment: Rgb,
    val pigmentRim: Rgb,
    /** 32×32 ARGB: the blurred cover ([FocusInkSource.small32]) and the same pressed into the band. */
    val small: IntArray,
    val band: IntArray,
    /** Confidence that the perimeter is a uniform paper colour. */
    val solid: Float = 0f,
) {
    /** The paper the words turn to over deep ink (v14 adapt). */
    val inverse: Rgb get() = if (dark) base else paper

    /** Light theme: the pool's mean lightness (whiter paper under a black-and-white cover's black ink). */
    val lightMean: Double get() = 0.872 + if (mono) 0.06 * min(1.0, FocusInkParams.Acc * 2) else 0.0

    /** Dark theme: the pool's mean lightness. */
    val darkMean: Double get() = FocusInkParams.DarkL - if (mono) 0.12 * min(1.0, FocusInkParams.Acc * 2) else 0.0

    /** The pool's colour over a cover that is under water (a track change). */
    val water: Rgb get() = linearOf(area[0])

    private fun linearOf(lab: DoubleArray): Rgb {
        val l = labToLinear(lab[0], lab[1], lab[2])
        return doubleArrayOf(linearToSrgb(l[0]), linearToSrgb(l[1]), linearToSrgb(l[2]))
    }
}

internal class Cluster(val lab: DoubleArray, val lch: DoubleArray, val n: Double)

/** The prototype's k-means: farthest-point seeding from the middle pixel, 10 rounds, clusters over 1%. */
internal fun kmeans(pts: List<DoubleArray>, k: Int): List<Cluster> {
    fun d2(p: DoubleArray, c: DoubleArray): Double {
        val x = p[0] - c[0]
        val y = p[1] - c[1]
        val z = p[2] - c[2]
        return x * x + y * y + z * z
    }
    val centres = mutableListOf(pts[pts.size / 2].copyOf())
    while (centres.size < k) {
        var best: DoubleArray? = null
        var bd = -1.0
        for (p in pts) {
            var d = Double.POSITIVE_INFINITY
            for (c in centres) d = min(d, d2(p, c))
            if (d > bd) {
                bd = d
                best = p
            }
        }
        centres += best!!.copyOf()
    }
    var cnt = IntArray(k)
    repeat(10) {
        val s = Array(k) { DoubleArray(3) }
        cnt = IntArray(k)
        for (p in pts) {
            var bi = 0
            var bd = Double.POSITIVE_INFINITY
            centres.forEachIndexed { i, c ->
                val d = d2(p, c)
                if (d < bd) {
                    bd = d
                    bi = i
                }
            }
            s[bi][0] += p[0]
            s[bi][1] += p[1]
            s[bi][2] += p[2]
            cnt[bi]++
        }
        centres.forEachIndexed { i, c ->
            if (cnt[i] > 0) {
                c[0] = s[i][0] / cnt[i]
                c[1] = s[i][1] / cnt[i]
                c[2] = s[i][2] / cnt[i]
            }
        }
    }
    return centres.mapIndexed { i, c -> Cluster(c, labToLch(c), cnt[i].toDouble() / pts.size) }.filter { it.n > 0.01 }
}

private class Ink(val lch: DoubleArray, val n: Double)

/** Focus v15's palette of [source] for the [dark] or light theme. */
fun focusInkPalette(source: FocusInkSource, dark: Boolean): FocusInkPalette {
    val pts = source.sample40.map { argbToRgb(it).toLab() }
    val cl = kmeans(pts, 7)
    val maxC = cl.maxOf { it.lch[1] * if (it.n > 0.02) 1.0 else 0.0 }
    val mono = maxC < 0.04
    val prim = cl.filter { it.n > 0.04 }.maxByOrNull { it.lch[1] } ?: cl[0]
    val ranked = cl.sortedByDescending { it.n * (0.25 + it.lch[1] * 6) }
    val inks = mutableListOf(Ink(prim.lch, prim.n))
    val picked = mutableListOf(prim)
    for (q in ranked) {
        if (inks.size >= 4) break
        if (q in picked) continue
        val ok = if (mono) {
            inks.all { kotlin.math.abs(it.lch[0] - q.lch[0]) > 0.06 }
        } else {
            inks.all { hueDistance(it.lch[2], q.lch[2]) > 22 || kotlin.math.abs(it.lch[0] - q.lch[0]) > 0.2 }
        }
        if (ok) {
            inks += Ink(q.lch, q.n)
            picked += q
        }
    }
    val ph = prim.lch[2]
    val pc = prim.lch[1]
    val fill = listOf(
        doubleArrayOf(ph + 40, pc * 0.7),
        doubleArrayOf(ph - 35, pc * 0.6),
        doubleArrayOf(ph + 15, pc * 0.9),
    )
    while (inks.size < 4) {
        val f = fill.getOrElse(inks.size - 1) { fill[0] }
        inks += Ink(doubleArrayOf(prim.lch[0], if (mono) pc else f[1], (f[0] + 360) % 360), 0.0)
    }
    val byL = inks.sortedBy { it.lch[0] }
    val slots = if (dark) doubleArrayOf(0.33, 0.39, 0.44, 0.50) else doubleArrayOf(0.81, 0.85, 0.89, 0.93)
    val cMax = if (dark) 0.13 else 0.10
    val cMin = if (mono) 0.0 else if (dark) 0.05 else 0.04
    val toned = byL.mapIndexed { i, q -> lch(slots[i], min(cMax, max(cMin, q.lch[1])), q.lch[2]) }
    val base = if (dark) lch(0.16, min(0.03, pc * 0.3), ph) else lch(0.965, min(0.014, pc * 0.15), ph)
    // The band version of the blurred cover (the cover's edge colours pressed into the readable band).
    val band = IntArray(source.small32.size) { i ->
        val l = labToLch(argbToRgb(source.small32[i]).toLab())
        val lb = if (dark) min(0.46, max(0.28, l[0] * 0.55)) else min(0.92, max(0.80, 0.78 + l[0] * 0.14))
        lch(lb, min(cMax * 0.8, l[1]), l[2]).toArgb()
    }
    // Watercolour pigment: the most chromatic ink, yellow / olive held back (mud at mid lightness).
    val pg = inks.filter { it.lch[1] > 0.03 }
        .maxByOrNull { it.lch[1] * (if (it.lch[2] > 70 && it.lch[2] < 118) 0.35 else 1.0) * (0.4 + min(1.0, it.n * 4)) }
    val pgH = pg?.lch?.get(2) ?: ph
    val pgC = pg?.lch?.get(1) ?: pc
    val lyrA: Rgb
    val lyrR: Rgb
    val title: Rgb
    val dim: Rgb
    val paper: Rgb
    val pig: Rgb
    val pigRim: Rgb
    if (dark) {
        lyrA = lch(0.93, min(0.10, pc * 0.9), ph)
        lyrR = lch(0.95, min(0.02, pc * 0.2), ph)
        title = lch(0.96, min(0.03, pc * 0.3), ph)
        dim = lch(0.84, min(0.03, pc * 0.3), ph)
        paper = lch(0.15, min(0.03, pc * 0.3), ph)
        pig = lch(0.72, min(0.15, max(0.07, pgC * 1.2)), pgH)
        pigRim = lch(0.84, min(0.12, max(0.06, pgC)), pgH)
    } else {
        lyrA = lch(0.37, min(0.15, pc * 1.2), ph)
        lyrR = lch(0.35, min(0.07, pc * 0.5), ph)
        title = lch(0.22, min(0.05, pc * 0.4), ph)
        dim = lch(0.36, min(0.04, pc * 0.3), ph)
        paper = lch(0.972, min(0.012, pc * 0.1), ph)
        pig = lch(0.66, min(0.16, max(0.08, pgC * 1.3)), pgH)
        pigRim = lch(0.50, min(0.15, max(0.07, pgC * 1.2)), pgH)
    }
    // v3: the toned inks by the share of the cover they cover (the pool keeps that balance).
    val byArea = inks.map { q -> toned[byL.indexOf(q)] to max(0.1, q.n) }.sortedByDescending { it.second }
    val tot = byArea.sumOf { it.second }
    var acc = 0.0
    val cum = byArea.map { acc += it.second / tot; acc }
    // v12 accent ink.
    fun yellow(h: Double) = h > 60 && h < 128
    val candA = cl.filter { it.n > 0.03 && it.lch[1] > 0.04 }
        .maxByOrNull { it.lch[1] * (0.4 + min(1.0, it.n * 4)) * if (yellow(it.lch[2])) 0.3 else 1.0 }
    val aH = candA?.lch?.get(2) ?: ph
    val aC = candA?.lch?.get(1) ?: pc
    val accInk = if (dark) {
        lch(if (mono) 0.94 else 0.80, if (mono) min(0.012, pc) else min(0.16, max(0.09, aC * 1.2)), aH)
    } else {
        lch(
            if (mono) 0.20 else if (yellow(aH)) 0.66 else 0.40,
            if (mono) min(0.012, pc) else min(0.17, max(0.10, aC * 1.3)),
            aH,
        )
    }
    return FocusInkPalette(
        dark = dark,
        mono = mono,
        primaryHue = ph,
        primaryChroma = pc,
        area = byArea.map { it.first.toLab() },
        cum = doubleArrayOf(cum[0], cum[1], cum[2]),
        accent = accInk.toLab(),
        base = base,
        paper = paper,
        lyricActive = lyrA,
        lyricRest = lyrR,
        title = title,
        dim = dim,
        pigment = pig,
        pigmentRim = pigRim,
        small = source.small32,
        band = band,
    )
}

/** Samples the [sw] × [sh] window at ([sx], [sy]) of [pixels] bilinearly at the centres of a [dw] × [dh] grid. */
internal fun bilinearResample(
    pixels: IntArray,
    width: Int,
    height: Int,
    sx: Float,
    sy: Float,
    sw: Float,
    sh: Float,
    dw: Int,
    dh: Int,
): IntArray {
    val out = IntArray(dw * dh)
    fun px(x: Int, y: Int) = pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
    for (gy in 0 until dh) {
        val fy = sy + (gy + 0.5f) * sh / dh - 0.5f
        val y0 = kotlin.math.floor(fy).toInt()
        val ty = fy - y0
        for (gx in 0 until dw) {
            val fx = sx + (gx + 0.5f) * sw / dw - 0.5f
            val x0 = kotlin.math.floor(fx).toInt()
            val tx = fx - x0
            val a = px(x0, y0)
            val b = px(x0 + 1, y0)
            val c = px(x0, y0 + 1)
            val d = px(x0 + 1, y0 + 1)
            fun ch(shift: Int): Int {
                val top = ((a shr shift) and 0xFF) * (1 - tx) + ((b shr shift) and 0xFF) * tx
                val bottom = ((c shr shift) and 0xFF) * (1 - tx) + ((d shr shift) and 0xFF) * tx
                return (top * (1 - ty) + bottom * ty + 0.5f).toInt().coerceIn(0, 255)
            }
            out[gy * dw + gx] = (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
    return out
}

/** A separable Gaussian blur of [pixels] ([w] × [h] ARGB, opaque), edges clamped. */
internal fun gaussianBlur(pixels: IntArray, w: Int, h: Int, sigma: Double): IntArray {
    val r = kotlin.math.ceil(sigma * 3).toInt()
    val k = DoubleArray(2 * r + 1) { exp(-((it - r) * (it - r)) / (2 * sigma * sigma)) }
    val ks = k.sum()
    fun pass(src: IntArray, horizontal: Boolean): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        var cr = 0.0
        var cg = 0.0
        var cb = 0.0
        for (j in -r..r) {
            val p = if (horizontal) src[y * w + (x + j).coerceIn(0, w - 1)] else src[(y + j).coerceIn(0, h - 1) * w + x]
            val wt = k[j + r]
            cr += ((p shr 16) and 0xFF) * wt
            cg += ((p shr 8) and 0xFF) * wt
            cb += (p and 0xFF) * wt
        }
        (0xFF shl 24) or ((cr / ks + 0.5).toInt().coerceIn(0, 255) shl 16) or
            ((cg / ks + 0.5).toInt().coerceIn(0, 255) shl 8) or (cb / ks + 0.5).toInt().coerceIn(0, 255)
    }
    return pass(pass(pixels, true), false)
}
