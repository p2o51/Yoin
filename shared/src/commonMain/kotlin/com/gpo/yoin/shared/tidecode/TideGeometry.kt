package com.gpo.yoin.shared.tidecode

import kotlin.math.abs
import kotlin.math.sqrt

/** A plane projective map design → image, h22 = 1 (an affine map has h20 = h21 = 0). */
internal class TideTransform(private val h: DoubleArray) {
    fun x(dx: Double, dy: Double): Double = (h[0] * dx + h[1] * dy + h[2]) / (h[6] * dx + h[7] * dy + 1.0)

    fun y(dx: Double, dy: Double): Double = (h[3] * dx + h[4] * dy + h[5]) / (h[6] * dx + h[7] * dy + 1.0)

    /** Image pixels per design unit around (dx, dy). */
    fun scaleAt(dx: Double, dy: Double): Double {
        val e = 1.0
        val ax = x(dx + e, dy) - x(dx, dy)
        val ay = y(dx + e, dy) - y(dx, dy)
        val bx = x(dx, dy + e) - x(dx, dy)
        val by = y(dx, dy + e) - y(dx, dy)
        return sqrt(abs(ax * by - ay * bx))
    }

    /** False when the code box ([left]..[right] × 0..44) folds over or its far side goes behind the camera. */
    fun isSane(left: Double = 0.0, right: Double = TideCode.WIDTH): Boolean {
        val xs = doubleArrayOf(left, right, right, left)
        val ys = doubleArrayOf(0.0, 0.0, TideCode.HEIGHT, TideCode.HEIGHT)
        var sign = 0
        for (i in 0 until 4) {
            val w = h[6] * xs[i] + h[7] * ys[i] + 1.0
            if (w <= 0.05) return false
            val j = (i + 1) % 4
            val k = (i + 2) % 4
            val ux = x(xs[j], ys[j]) - x(xs[i], ys[i])
            val uy = y(xs[j], ys[j]) - y(xs[i], ys[i])
            val vx = x(xs[k], ys[k]) - x(xs[j], ys[j])
            val vy = y(xs[k], ys[k]) - y(xs[j], ys[j])
            val cross = ux * vy - uy * vx
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    companion object {
        /** The similarity taking design (a, b) to image (p, q). */
        fun similarity(ax: Double, ay: Double, bx: Double, by: Double, px: Double, py: Double, qx: Double, qy: Double): TideTransform {
            val dx = bx - ax
            val dy = by - ay
            val ex = qx - px
            val ey = qy - py
            val d2 = dx * dx + dy * dy
            // complex s = e / d
            val sr = (ex * dx + ey * dy) / d2
            val si = (ey * dx - ex * dy) / d2
            val tx = px - (sr * ax - si * ay)
            val ty = py - (si * ax + sr * ay)
            return TideTransform(doubleArrayOf(sr, -si, tx, si, sr, ty, 0.0, 0.0))
        }

        /** Least-squares affine map from ≥ 3 point pairs (src design → dst image). */
        fun affine(src: List<DoubleArray>, dst: List<DoubleArray>): TideTransform? {
            if (src.size < 3) return null
            val ata = Array(3) { DoubleArray(3) }
            val atu = DoubleArray(3)
            val atv = DoubleArray(3)
            for (i in src.indices) {
                val row = doubleArrayOf(src[i][0], src[i][1], 1.0)
                for (r in 0 until 3) {
                    for (c in 0 until 3) ata[r][c] += row[r] * row[c]
                    atu[r] += row[r] * dst[i][0]
                    atv[r] += row[r] * dst[i][1]
                }
            }
            val a = solve(Array(3) { ata[it].copyOf() }, atu) ?: return null
            val b = solve(Array(3) { ata[it].copyOf() }, atv) ?: return null
            return TideTransform(doubleArrayOf(a[0], a[1], a[2], b[0], b[1], b[2], 0.0, 0.0))
        }

        /** Least-squares homography (normalised DLT, h22 = 1) from ≥ 6 point pairs. */
        fun homography(src: List<DoubleArray>, dst: List<DoubleArray>): TideTransform? {
            val n = src.size
            if (n < 6) return null
            val ns = normaliser(src)
            val nd = normaliser(dst)
            val ata = Array(8) { DoubleArray(8) }
            val atb = DoubleArray(8)
            for (i in 0 until n) {
                val x = (src[i][0] - ns[0]) * ns[2]
                val y = (src[i][1] - ns[1]) * ns[2]
                val u = (dst[i][0] - nd[0]) * nd[2]
                val v = (dst[i][1] - nd[1]) * nd[2]
                val r1 = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * u, -y * u)
                val r2 = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * v, -y * v)
                for (r in 0 until 8) {
                    for (c in 0 until 8) ata[r][c] += r1[r] * r1[c] + r2[r] * r2[c]
                    atb[r] += r1[r] * u + r2[r] * v
                }
            }
            val g = solve(ata, atb) ?: return null
            // Undo the normalisation: H = Nd⁻¹ · G · Ns
            val gm = doubleArrayOf(g[0], g[1], g[2], g[3], g[4], g[5], g[6], g[7], 1.0)
            val nsm = doubleArrayOf(ns[2], 0.0, -ns[2] * ns[0], 0.0, ns[2], -ns[2] * ns[1], 0.0, 0.0, 1.0)
            val ndInv = doubleArrayOf(1 / nd[2], 0.0, nd[0], 0.0, 1 / nd[2], nd[1], 0.0, 0.0, 1.0)
            val m = mul3(ndInv, mul3(gm, nsm))
            if (abs(m[8]) < 1e-12) return null
            return TideTransform(DoubleArray(8) { m[it] / m[8] })
        }

        /** (mean x, mean y, scale) so the points sit around 0 at mean distance √2. */
        private fun normaliser(p: List<DoubleArray>): DoubleArray {
            val mx = p.sumOf { it[0] } / p.size
            val my = p.sumOf { it[1] } / p.size
            val d = p.sumOf { sqrt((it[0] - mx) * (it[0] - mx) + (it[1] - my) * (it[1] - my)) } / p.size
            return doubleArrayOf(mx, my, if (d > 1e-9) sqrt(2.0) / d else 1.0)
        }

        private fun mul3(a: DoubleArray, b: DoubleArray): DoubleArray = DoubleArray(9) { i ->
            val r = i / 3
            val c = i % 3
            a[3 * r] * b[c] + a[3 * r + 1] * b[3 + c] + a[3 * r + 2] * b[6 + c]
        }

        /** Gaussian elimination with partial pivoting; null when singular. Overwrites [a]. */
        fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
            val n = b.size
            val rhs = b.copyOf()
            for (col in 0 until n) {
                var p = col
                for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[p][col])) p = r
                if (abs(a[p][col]) < 1e-12) return null
                if (p != col) {
                    val t = a[p]
                    a[p] = a[col]
                    a[col] = t
                    val tb = rhs[p]
                    rhs[p] = rhs[col]
                    rhs[col] = tb
                }
                for (r in col + 1 until n) {
                    val f = a[r][col] / a[col][col]
                    if (f == 0.0) continue
                    for (c in col until n) a[r][c] -= f * a[col][c]
                    rhs[r] -= f * rhs[col]
                }
            }
            val x = DoubleArray(n)
            for (r in n - 1 downTo 0) {
                var s = rhs[r]
                for (c in r + 1 until n) s -= a[r][c] * x[c]
                x[r] = s / a[r][r]
            }
            return x
        }
    }
}
