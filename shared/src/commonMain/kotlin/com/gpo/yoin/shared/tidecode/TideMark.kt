package com.gpo.yoin.shared.tidecode

import kotlin.math.max
import kotlin.math.min

/**
 * The Yoin mark as share images draw it, and the v2 潮汐码's anchor: the three fins as solid silhouettes (the
 * notification icon's, res/drawable/ic_stat_yoin.xml: ic_yoin_launcher_foreground fins 1–3, union, gap cuts where a
 * fin passes over the one below). The themed icon's line drawing breaks into sub-pixel lines and dots at 22dp,
 * which neither reads as the logo nor gives the reader a shape to find. The brand groove (~0.2dp at this size) is
 * left out.
 *
 * [PATH] is SVG/VectorDrawable path data in a [VIEWPORT] × [VIEWPORT] box, cropped so the fins' width fills it,
 * centred vertically. Cards draw it as a path (Android and desktop parse it), never through a cached bitmap, so it
 * stays sharp at the export's scale. The reader flattens the same path into its template.
 */
object TideMark {
    const val VIEWPORT = 20.0

    const val PATH: String =
        "M16.726 4.327Q16.707 4.335 16.688 4.343Q16.094 4.585 15.621 5.025Q15.35 5.278 15.138 5.579Q15.121 5.603 15.1 5.625Q15.08 5.648 15.057 5.668Q15.035 5.687 15.01 5.704Q14.985 5.721 14.958 5.735Q14.65 5.894 14.167 6.077Q13.453 6.348 12.548 6.592Q11.781 6.799 11.096 6.93L9.79 7.181Q9.146 7.304 8.639 7.711Q8.609 7.735 8.58 7.76Q8.509 7.82 8.42 7.851Q8.332 7.882 8.238 7.878Q8.144 7.875 8.058 7.838Q7.972 7.801 7.905 7.735Q7.703 7.535 7.49 7.349Q5.908 5.969 4.299 5.769Q3.578 5.68 3.129 5.08Q2.679 4.48 2.765 3.721Q2.851 2.962 3.423 2.489Q3.994 2.016 4.715 2.106Q6.188 2.289 7.612 3.039Q8.711 3.619 9.732 4.509Q10.109 4.838 10.465 5.201Q10.953 4.896 11.433 4.633Q14.279 3.076 16.316 3.3Q16.523 3.322 16.716 3.393Q16.762 3.41 16.804 3.436Q16.846 3.462 16.882 3.495Q16.918 3.528 16.947 3.568Q16.976 3.608 16.997 3.653Q17.017 3.698 17.029 3.745Q17.04 3.793 17.042 3.843Q17.044 3.892 17.036 3.94Q17.029 3.989 17.012 4.035Q16.993 4.085 16.965 4.129Q16.937 4.174 16.9 4.212Q16.863 4.25 16.819 4.279Q16.775 4.308 16.726 4.327ZM16.193 6.73Q16.543 6.022 17.255 5.732Q17.972 5.439 18.692 5.724Q19.076 5.876 19.371 6.171Q19.656 6.455 19.819 6.833Q19.982 7.211 19.998 7.624Q20.015 8.051 19.87 8.455Q19.455 9.617 18.118 10.476Q17.3 11.001 16.068 11.469Q15.351 11.741 14.512 11.987Q14.567 12.195 14.613 12.399Q15.177 14.898 14.334 16.716Q14.154 17.104 13.848 17.385Q13.552 17.657 13.178 17.792Q12.805 17.927 12.413 17.905Q12.007 17.882 11.638 17.693Q11.269 17.504 11.002 17.182Q10.743 16.87 10.615 16.478Q10.486 16.086 10.507 15.673Q10.529 15.246 10.709 14.858Q10.795 14.672 10.802 14.337Q10.811 13.92 10.689 13.378Q10.574 12.869 10.362 12.334Q10.188 11.895 10.005 11.57L9.3 10.319Q9.016 9.814 9.259 9.289Q9.503 8.763 10.072 8.654L11.378 8.403Q12.118 8.261 12.939 8.04Q13.915 7.777 14.699 7.479Q15.547 7.158 16.015 6.857Q16.122 6.788 16.193 6.73ZM5.875 8.024Q5.897 8.03 5.918 8.038Q5.939 8.046 5.959 8.056Q5.979 8.066 5.998 8.077Q6.017 8.089 6.035 8.102Q6.268 8.274 6.504 8.48Q6.94 8.86 7.313 9.297Q7.421 9.424 7.504 9.532Q7.523 9.557 7.535 9.573Q7.536 9.574 7.536 9.576Q7.537 9.577 7.538 9.578Q7.539 9.579 7.54 9.58Q7.541 9.581 7.541 9.582L7.567 9.62Q7.587 9.649 7.603 9.68Q7.619 9.712 7.63 9.745Q7.642 9.779 7.648 9.813Q7.655 9.848 7.656 9.883Q7.684 10.506 7.993 11.055L8.698 12.306Q8.831 12.543 8.968 12.887Q9.137 13.313 9.226 13.709Q9.292 14.004 9.301 14.21Q9.302 14.236 9.301 14.263Q9.299 14.289 9.295 14.315Q9.29 14.341 9.283 14.367Q9.276 14.392 9.266 14.417Q9.04 14.983 9.009 15.597Q8.996 15.857 9.018 16.112Q9.023 16.169 9.015 16.225Q9.007 16.282 8.986 16.336Q8.966 16.389 8.933 16.436Q8.901 16.484 8.859 16.523Q8.629 16.735 8.35 16.875Q7.964 17.069 7.535 17.103Q7.106 17.137 6.696 17.005Q6.272 16.869 5.927 16.573Q5.054 15.822 4.858 14.712Q4.782 14.278 4.797 13.731Q4.807 13.406 4.868 12.777L4.879 12.655Q4.807 12.636 4.431 12.562Q4.015 12.48 3.938 12.458Q3.019 12.195 2.377 11.953Q1.403 11.587 0.885 11.175Q0.521 10.885 0.296 10.475Q0.078 10.078 0.02 9.623Q-0.038 9.168 0.071 8.726Q0.185 8.269 0.464 7.89Q0.948 7.232 1.739 7.099Q2.264 7.011 2.836 7.159Q2.837 7.159 2.839 7.159Q2.84 7.16 2.842 7.16Q2.843 7.161 2.845 7.161Q2.846 7.161 2.848 7.162L5.875 8.024Z"

    /** The mark's outline in design units: its box is [TideCode.MARK_SIZE] square, (0, 0) the box's top-left. */
    internal val OUTLINE: List<DoubleArray> by lazy { outline(TideCode.MARK_SIZE / VIEWPORT) }

    /** Flattens [PATH] (it uses only M, L, Q and Z, absolute) into polygons, x, y pairs, scaled by [k]. */
    internal fun outline(k: Double, curveSteps: Int = 4): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        var cur = ArrayList<Double>()
        var px = 0.0
        var py = 0.0
        var i = 0
        val s = PATH
        fun number(): Double {
            while (i < s.length && (s[i] == ' ' || s[i] == ',')) i++
            val start = i
            if (i < s.length && (s[i] == '-' || s[i] == '+')) i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return s.substring(start, i).toDouble()
        }
        fun close() {
            if (cur.size >= 6) out += cur.toDoubleArray()
            cur = ArrayList()
        }
        var cmd = 'M'
        while (i < s.length) {
            val c = s[i]
            if (c == ' ' || c == ',') {
                i++
                continue
            }
            if (c.isLetter()) {
                cmd = c
                i++
                if (cmd == 'Z' || cmd == 'z') close()
                continue
            }
            when (cmd) {
                'M' -> {
                    close()
                    px = number()
                    py = number()
                    cur += px * k
                    cur += py * k
                    cmd = 'L'
                }
                'L' -> {
                    px = number()
                    py = number()
                    cur += px * k
                    cur += py * k
                }
                'Q' -> {
                    val cx = number()
                    val cy = number()
                    val x = number()
                    val y = number()
                    for (step in 1..curveSteps) {
                        val t = step.toDouble() / curveSteps
                        val u = 1 - t
                        cur += (u * u * px + 2 * u * t * cx + t * t * x) * k
                        cur += (u * u * py + 2 * u * t * cy + t * t * y) * k
                    }
                    px = x
                    py = y
                }
                else -> error("TideMark.PATH: unexpected command $cmd")
            }
        }
        close()
        return out
    }

    /** The outline's bounds in design units: minX, minY, maxX, maxY. */
    internal val BOUNDS: DoubleArray by lazy {
        var x0 = Double.MAX_VALUE
        var y0 = Double.MAX_VALUE
        var x1 = -Double.MAX_VALUE
        var y1 = -Double.MAX_VALUE
        for (p in OUTLINE) {
            for (j in 0 until p.size / 2) {
                x0 = min(x0, p[2 * j])
                x1 = max(x1, p[2 * j])
                y0 = min(y0, p[2 * j + 1])
                y1 = max(y1, p[2 * j + 1])
            }
        }
        doubleArrayOf(x0, y0, x1, y1)
    }

    /** Whether design point (x, y) (box coordinates) is inside the mark (even–odd over the fins' outlines). */
    internal fun contains(x: Double, y: Double): Boolean {
        var inside = false
        for (p in OUTLINE) {
            val n = p.size / 2
            var j = n - 1
            for (k in 0 until n) {
                val xk = p[2 * k]
                val yk = p[2 * k + 1]
                val xj = p[2 * j]
                val yj = p[2 * j + 1]
                if ((yk > y) != (yj > y) && x < (xj - xk) * (y - yk) / (yj - yk) + xk) inside = !inside
                j = k
            }
        }
        return inside
    }
}
