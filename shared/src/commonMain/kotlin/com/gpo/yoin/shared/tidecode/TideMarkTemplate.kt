package com.gpo.yoin.shared.tidecode

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The reader's picture of [TideMark]: its coverage on a fine raster, a coarse and a fine grid of cell means for the
 * search (cell sums come from an integral image, so a cell costs four lookups at any scale), and point templates
 * for the exact fit (softened as an image of the thin drawing is). All in the mark's box coordinates (design
 * units, the box [TideCode.MARK_SIZE] square).
 */
internal object TideMarkTemplate {
    /**
     * The window the search correlates: the drawing plus a little paper all round. On the right it stops just short of
     * the first dots' edge (56.4): with dots inside, a large clean code's own mark scored below single dots.
     */
    const val WIN_X0 = -4.8
    const val WIN_X1 = TideCode.MARK_SIZE + 3.4
    const val WIN_Y0 = 1.2
    const val WIN_Y1 = TideCode.MARK_SIZE - WIN_Y0
    const val WIN_W = WIN_X1 - WIN_X0
    const val WIN_H = WIN_Y1 - WIN_Y0

    /** The mark's centre in its box. */
    const val CX = TideCode.MARK_SIZE / 2
    const val CY = TideCode.MARK_SIZE / 2

    private const val RES = 0.25
    private const val RW = (WIN_W / RES).toInt()
    private const val RH = (WIN_H / RES).toInt()

    /** Coverage (0–1) of each RES × RES raster cell over the window, scanline-filled 4 × 4 supersampled. */
    private val cover: FloatArray by lazy { raster() }

    private fun raster(): FloatArray {
        val ss = 4
        val acc = FloatArray(RW * RH)
        val edges = ArrayList<DoubleArray>()
        for (p in TideMark.OUTLINE) {
            val n = p.size / 2
            for (i in 0 until n) {
                val j = (i + 1) % n
                edges += doubleArrayOf(p[2 * i], p[2 * i + 1], p[2 * j], p[2 * j + 1])
            }
        }
        val xs = DoubleArray(edges.size)
        for (row in 0 until RH * ss) {
            val y = WIN_Y0 + (row + 0.5) / ss * RES
            var k = 0
            for (e in edges) {
                if ((e[1] <= y) != (e[3] <= y)) xs[k++] = e[0] + (y - e[1]) / (e[3] - e[1]) * (e[2] - e[0])
            }
            val cut = xs.copyOf(k).also { it.sort() }
            var i = 0
            while (i + 1 < cut.size) {
                val a = (cut[i] - WIN_X0) / RES * ss
                val b = (cut[i + 1] - WIN_X0) / RES * ss
                for (sx in max(0, a.toInt())..min(RW * ss - 1, b.toInt())) {
                    val c = sx + 0.5
                    if (c >= a && c < b) acc[(row / ss) * RW + sx / ss] += 1f / (ss * ss)
                }
                i += 2
            }
        }
        return acc
    }

    /** Mean coverage over the box-coordinate rectangle [x0, x1) × [y0, y1) of [raster] ([cover] or a blur of it). */
    private fun coverage(raster: FloatArray, x0: Double, y0: Double, x1: Double, y1: Double): Double {
        val i0 = ((x0 - WIN_X0) / RES).toInt()
        val i1 = ((x1 - WIN_X0) / RES).toInt()
        val j0 = ((y0 - WIN_Y0) / RES).toInt()
        val j1 = ((y1 - WIN_Y0) / RES).toInt()
        var s = 0.0
        var n = 0
        for (j in j0 until max(j0 + 1, j1)) {
            for (i in i0 until max(i0 + 1, i1)) {
                n++
                if (i in 0 until RW && j in 0 until RH) s += raster[j * RW + i]
            }
        }
        return s / n
    }

    /** Coverage at a box-coordinate point, bilinear on the raster (0 outside the window). */
    private fun coverageAt(x: Double, y: Double): Double {
        val fx = (x - WIN_X0) / RES - 0.5
        val fy = (y - WIN_Y0) / RES - 0.5
        val i = kotlin.math.floor(fx).toInt()
        val j = kotlin.math.floor(fy).toInt()
        val ax = fx - i
        val ay = fy - j
        fun c(ii: Int, jj: Int): Double = if (ii in 0 until RW && jj in 0 until RH) cover[jj * RW + ii].toDouble() else 0.0
        return (c(i, j) * (1 - ax) + c(i + 1, j) * ax) * (1 - ay) + (c(i, j + 1) * (1 - ax) + c(i + 1, j + 1) * ax) * ay
    }

    /**
     * A cell grid over the window, the mark turned by an angle about its centre: zero-mean, unit-norm values per
     * cell, row-major ([cols] × [rows]).
     */
    class Cells(val cols: Int, val rows: Int, val v: DoubleArray)

    /** The search's grids: coarse and fine, the mark upright and turned ±[TURN_DEG]. Index [turn] + 1. */
    const val COARSE_COLS = 5
    const val COARSE_ROWS = 4
    const val FINE_COLS = 10
    const val FINE_ROWS = 8
    const val TURN_DEG = 24

    val coarse: List<Cells> by lazy { listOf(-TURN_DEG, 0, TURN_DEG).map { cells(COARSE_COLS, COARSE_ROWS, it) } }
    val fine: List<Cells> by lazy { listOf(-TURN_DEG, 0, TURN_DEG).map { cells(FINE_COLS, FINE_ROWS, it) } }

    private fun cells(cols: Int, rows: Int, angleDeg: Int): Cells {
        val a = angleDeg * kotlin.math.PI / 180
        val c = cos(a)
        val s = sin(a)
        val cw = WIN_W / cols
        val ch = WIN_H / rows
        val sub = 6
        val v = DoubleArray(cols * rows) { k ->
            val i = k % cols
            val j = k / cols
            var sum = 0.0
            for (sy in 0 until sub) {
                for (sx in 0 until sub) {
                    // A point of the upright window; the mark under it is the turned mark: sample it turned back.
                    val x = WIN_X0 + (i + (sx + 0.5) / sub) * cw - CX
                    val y = WIN_Y0 + (j + (sy + 0.5) / sub) * ch - CY
                    sum += coverageAt(CX + c * x + s * y, CY - s * x + c * y)
                }
            }
            sum / (sub * sub)
        }
        normalise(v)
        return Cells(cols, rows, v)
    }

    /** A point template on a grid of design units over the window: points (box coordinates) and values. */
    class Points(val x: DoubleArray, val y: DoubleArray, val v: DoubleArray)

    /** Template steps: 0.4 units × 1.1^k (each table entry built once, on first use, thread-safely). */
    private const val STEPS = 40
    private val pointTable: Array<Lazy<Points>> = Array(STEPS) { k -> lazy { buildPoints(0.4 * pow11(k)) } }

    private fun pow11(k: Int): Double {
        var v = 1.0
        repeat(k) { v *= 1.1 }
        return v
    }

    /**
     * The window sampled about every [step] units (the nearest table step): each value its square's coverage, the
     * coverage first blurred by [BLUR] × the step. The mark is a thin line drawing (~1.5 units); an image of it is
     * softened by the camera or the resize about as much as a pixel, and a template that is not softened alike
     * correlates poorly with it once it is a few pixels tall.
     */
    fun points(step: Double): Points {
        var k = 0
        while (k < STEPS - 1 && 0.4 * pow11(k) * 1.05 < step) k++
        return pointTable[k].value
    }

    /** The point template's blur, × its step (a step is a pixel up to codes ~48 px tall). */
    private const val BLUR = 0.8

    private fun buildPoints(st: Double): Points {
        val blurred = blurred(BLUR * st)
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        val vs = ArrayList<Double>()
        var y = WIN_Y0 + st / 2
        while (y < WIN_Y1) {
            var x = WIN_X0 + st / 2
            while (x < WIN_X1) {
                xs += x
                ys += y
                vs += coverage(blurred, x - st / 2, y - st / 2, x + st / 2, y + st / 2)
                x += st
            }
            y += st
        }
        val v = vs.toDoubleArray()
        normalise(v)
        return Points(xs.toDoubleArray(), ys.toDoubleArray(), v)
    }

    /** [cover] blurred by a Gaussian of [sigma] design units (separable, edges as paper). */
    private fun blurred(sigma: Double): FloatArray {
        val r = (3 * sigma / RES).toInt()
        if (r < 1) return cover
        val k = DoubleArray(2 * r + 1) { (((it - r) * RES) / sigma).let { d -> exp(-d * d / 2) } }
        val sum = k.sum()
        for (i in k.indices) k[i] /= sum
        val rows = FloatArray(RW * RH)
        for (j in 0 until RH) {
            for (i in 0 until RW) {
                var a = 0.0
                for (t in -r..r) if (i + t in 0 until RW) a += k[t + r] * cover[j * RW + i + t]
                rows[j * RW + i] = a.toFloat()
            }
        }
        val out = FloatArray(RW * RH)
        for (j in 0 until RH) {
            for (i in 0 until RW) {
                var a = 0.0
                for (t in -r..r) if (j + t in 0 until RH) a += k[t + r] * rows[(j + t) * RW + i]
                out[j * RW + i] = a.toFloat()
            }
        }
        return out
    }

    private fun normalise(v: DoubleArray) {
        val m = v.average()
        var nn = 0.0
        for (i in v.indices) {
            v[i] -= m
            nn += v[i] * v[i]
        }
        val norm = sqrt(nn)
        if (norm > 0) for (i in v.indices) v[i] /= norm
    }
}
