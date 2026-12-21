package com.gpo.yoin.shared.tidecode

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Reads one image, for dark ink then light ink, with a small and a large threshold window:
 *  1. adaptive threshold (local mean minus DELTA) → ink components (8-connected), the paper regions they enclose
 *     (4-connected "holes"), and darkness peaks (dots that ran together still have one peak each);
 *  2. ring candidates = roundish holes inside an ink component (the ◎ rings; letter counters and the mark's holes
 *     also pass, the later steps throw those out);
 *  3. each plausible ring pair (the best MAX_PAIRS: a card's text has dozens of ring-like letter counters, which can
 *     outrank a small code's own rings) → a similarity, then the fit grows leftwards: match the slots near the rings
 *     to dots, refit (affine, then homography), reach further; this follows shear and perspective;
 *  4. gates: the lead dot where the fit puts it, the whole code inside the image, ≥ MIN_MATCHED dots on slots;
 *  5. sample each slot's centre; dot / paper by a global split refined against nearby slots' class levels; then the
 *     gaps between the slots must be paper (≤ MAX_GAP_INK of them inked), which turns away text and texture;
 *  6. RS(15, 8): errors only, then the 2 and 4 least sure symbols erased; the first clean decode wins.
 */
internal class TideReader(private val image: TideGray) {
    private val w = image.width
    private val h = image.height
    private val n = w * h
    private val maxDim = max(w, h)

    /** Luma after a [1 2 1]² blur: thresholding sees less noise. */
    private val smooth: IntArray = blur121(image)
    private val integral: LongArray = LongArray((w + 1) * (h + 1)).also { s ->
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) {
                row += smooth[y * w + x]
                s[(y + 1) * (w + 1) + x + 1] = s[y * (w + 1) + x + 1] + row
            }
        }
    }

    /** Threshold windows: a small one keeps the rings' gaps open when the code is small, a large one for big codes. */
    private val radii = listOf(SMALL_RADIUS, (maxDim / 50).coerceIn(8, 24))

    fun read(): TideCodeReading? {
        // A mostly dark picture more likely carries light ink: try that first (only the order changes).
        val darkPicture = smooth.average() < 80
        for (light in if (darkPicture) booleanArrayOf(true, false) else booleanArrayOf(false, true)) {
            for (radius in radii) readPolarity(light, radius)?.let { return it }
        }
        return null
    }

    // ── 1–2: components and ring candidates ─────────────────────────────────────────────────────────────

    private class Comp(val label: Int) {
        var area = 0
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        var sumX = 0L
        var sumY = 0L
        val cx get() = sumX.toDouble() / area + 0.5
        val cy get() = sumY.toDouble() / area + 0.5

        fun add(x: Int, y: Int) {
            area++
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            sumX += x
            sumY += y
        }

        fun contains(o: Comp, margin: Int): Boolean =
            minX + margin <= o.minX && minY + margin <= o.minY && maxX - margin >= o.maxX && maxY - margin >= o.maxY
    }

    private class Ring(val x: Double, val y: Double, val diameter: Double, val score: Double)

    private fun readPolarity(light: Boolean, radius: Int): TideCodeReading? {
        val ink = BooleanArray(n)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h, y + radius + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w, x + radius + 1)
                val sum = integral[y1 * (w + 1) + x1] - integral[y0 * (w + 1) + x1] -
                    integral[y1 * (w + 1) + x0] + integral[y0 * (w + 1) + x0]
                val mean = sum.toDouble() / ((x1 - x0) * (y1 - y0))
                val v = smooth[y * w + x]
                ink[y * w + x] = if (light) v > mean + DELTA else v < mean - DELTA
            }
        }
        val inkLabel = IntArray(n) { -1 }
        val comps = ArrayList<Comp>()
        val stack = IntArray(n)
        for (start in 0 until n) {
            if (!ink[start] || inkLabel[start] >= 0) continue
            val c = Comp(comps.size)
            comps += c
            var sp = 0
            stack[sp++] = start
            inkLabel[start] = c.label
            while (sp > 0) {
                val p = stack[--sp]
                val px = p % w
                val py = p / w
                c.add(px, py)
                for (dy in -1..1) {
                    val qy = py + dy
                    if (qy < 0 || qy >= h) continue
                    for (dx in -1..1) {
                        val qx = px + dx
                        if (qx < 0 || qx >= w) continue
                        val q = qy * w + qx
                        if (ink[q] && inkLabel[q] < 0) {
                            inkLabel[q] = c.label
                            stack[sp++] = q
                        }
                    }
                }
            }
        }

        val rings = ArrayList<Ring>()
        val seen = BooleanArray(n)
        val adjacent = IntArray(MAX_ADJACENT)
        for (start in 0 until n) {
            if (ink[start] || seen[start]) continue
            val hole = Comp(-1)
            var border = false
            var adjCount = 0
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            while (sp > 0) {
                val p = stack[--sp]
                val px = p % w
                val py = p / w
                hole.add(px, py)
                if (px == 0 || py == 0 || px == w - 1 || py == h - 1) border = true
                for (k in 0 until 4) {
                    val qx = px + DX4[k]
                    val qy = py + DY4[k]
                    if (qx < 0 || qy < 0 || qx >= w || qy >= h) continue
                    val q = qy * w + qx
                    if (ink[q]) {
                        val l = inkLabel[q]
                        if (adjCount < MAX_ADJACENT && (0 until adjCount).none { adjacent[it] == l }) adjacent[adjCount++] = l
                    } else if (!seen[q]) {
                        seen[q] = true
                        stack[sp++] = q
                    }
                }
            }
            if (border) continue
            ringOf(hole, comps, adjacent, adjCount)?.let { rings += it }
        }
        trace?.invoke("light=$light radius=$radius rings=${rings.size}: " + rings.joinToString { "(${r1(it.x)},${r1(it.y)} d${r1(it.diameter)} s${it.score})" })
        if (rings.size < 2) return null
        val spots = ArrayList<Spot>(comps.size * 2)
        for (c in comps) spots += Spot(c.cx, c.cy, c.area)
        peaks(ink, light, spots)
        return tryPairs(rings, SpotIndex(spots), light)
    }

    /**
     * A spot where a dot may be: an ink component's centroid, or (area 0) a local darkness peak of the smoothed
     * image. Small codes' dots run together into one component; their peaks stay apart.
     */
    private class Spot(val x: Double, val y: Double, val area: Int)

    /** Spots bucketed on a coarse grid, so each hypothesis looks only at the spots near it (many ring pairs are tried). */
    private inner class SpotIndex(spots: List<Spot>) {
        private val cols = (w + CELL - 1) / CELL
        private val rows = (h + CELL - 1) / CELL
        private val cells = arrayOfNulls<ArrayList<Spot>>(cols * rows)

        init {
            for (sp in spots) {
                val cx = (sp.x / CELL).toInt().coerceIn(0, cols - 1)
                val cy = (sp.y / CELL).toInt().coerceIn(0, rows - 1)
                (cells[cy * cols + cx] ?: ArrayList<Spot>().also { cells[cy * cols + cx] = it }) += sp
            }
        }

        fun within(minX: Double, maxX: Double, minY: Double, maxY: Double, keep: (Spot) -> Boolean): List<Spot> {
            val out = ArrayList<Spot>()
            val x0 = (minX / CELL).toInt().coerceIn(0, cols - 1)
            val x1 = (maxX / CELL).toInt().coerceIn(0, cols - 1)
            val y0 = (minY / CELL).toInt().coerceIn(0, rows - 1)
            val y1 = (maxY / CELL).toInt().coerceIn(0, rows - 1)
            for (cy in y0..y1) {
                for (cx in x0..x1) {
                    for (sp in cells[cy * cols + cx] ?: continue) {
                        if (sp.x in minX..maxX && sp.y in minY..maxY && keep(sp)) out += sp
                    }
                }
            }
            return out
        }
    }

    private fun peaks(ink: BooleanArray, light: Boolean, out: MutableList<Spot>) {
        fun v(i: Int) = if (light) 255 - smooth[i] else smooth[i]
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                if (!ink[i]) continue
                val c = v(i)
                var peak = true
                loop@ for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val q = v(i + dy * w + dx)
                        // strict against later neighbours, non-strict against earlier ones: one peak per plateau
                        if (q < c || (q == c && (dy > 0 || (dy == 0 && dx > 0)))) {
                            peak = false
                            break@loop
                        }
                    }
                }
                if (!peak) continue
                val l = v(i - 1).toDouble()
                val r = v(i + 1).toDouble()
                val u = v(i - w).toDouble()
                val d = v(i + w).toDouble()
                val ox = if (l + r - 2 * c > 0) 0.5 * (l - r) / (l + r - 2 * c) else 0.0
                val oy = if (u + d - 2 * c > 0) 0.5 * (u - d) / (u + d - 2 * c) else 0.0
                out += Spot(x + 0.5 + ox.coerceIn(-0.5, 0.5), y + 0.5 + oy.coerceIn(-0.5, 0.5), 0)
            }
        }
    }

    private fun ringOf(hole: Comp, comps: List<Comp>, adjacent: IntArray, adjCount: Int): Ring? {
        val bw = hole.maxX - hole.minX + 1
        val bh = hole.maxY - hole.minY + 1
        if (hole.area < 3 || bw < 2 || bh < 2) return null
        if (max(bw, bh) > maxDim / 3) return null
        if (max(bw, bh).toDouble() / min(bw, bh) > 2.5) return null
        if (hole.area.toDouble() / (bw * bh) < 0.3) return null
        var encloser: Comp? = null
        var dot = false
        val bx = (hole.minX + hole.maxX + 1) / 2.0
        val by = (hole.minY + hole.maxY + 1) / 2.0
        // The filled hole (paper + anything inside it, e.g. the centre dot): its centroid is the ring's centre.
        var area = hole.area.toDouble()
        var sumX = hole.sumX + 0.5 * hole.area
        var sumY = hole.sumY + 0.5 * hole.area
        for (i in 0 until adjCount) {
            val c = comps[adjacent[i]]
            if (c.contains(hole, 1)) {
                if (encloser == null || c.area < encloser.area) encloser = c
            } else if (hole.contains(c, 0)) {
                area += c.area
                sumX += c.sumX + 0.5 * c.area
                sumY += c.sumY + 0.5 * c.area
                if (hypot(c.cx - bx, c.cy - by) < 0.15 * (bw + bh)) dot = true
            }
        }
        val outer = encloser ?: return null
        var cx = sumX / area
        var cy = sumY / area
        val d = 2 * sqrt(area / PI)
        var score = 1.0
        if (dot) score += 1.0
        val ow = (outer.maxX - outer.minX + 1).toDouble() / bw
        val oh = (outer.maxY - outer.minY + 1).toDouble() / bh
        if (ow in 1.2..2.4 && oh in 1.2..2.4) {
            // An isolated ring: its stroke's centroid is more precise still (many more pixels).
            score += 1.0
            cx = (cx + outer.cx) / 2
            cy = (cy + outer.cy) / 2
        }
        return Ring(cx, cy, d, score)
    }

    // ── 3–6: hypotheses ────────────────────────────────────────────────────────────────────────────────

    private class RingPair(val a: Ring, val b: Ring, val score: Double)

    private fun tryPairs(rings: List<Ring>, comps: SpotIndex, light: Boolean): TideCodeReading? {
        val designQ = RING_DISTANCE / RING_INNER
        val pairs = ArrayList<RingPair>()
        for (i in rings.indices) {
            for (j in i + 1 until rings.size) {
                val a = rings[i]
                val b = rings[j]
                if (max(a.diameter, b.diameter) / min(a.diameter, b.diameter) > 1.8) continue
                val q = hypot(a.x - b.x, a.y - b.y) / ((a.diameter + b.diameter) / 2)
                if (q < designQ * 0.6 || q > designQ * 1.8) continue
                pairs += RingPair(a, b, a.score + b.score - 2 * abs(ln(q / designQ)))
            }
        }
        pairs.sortByDescending { it.score }
        for ((k, p) in pairs.take(MAX_PAIRS).withIndex()) {
            (readAt(p.a, p.b, comps, light) ?: readAt(p.b, p.a, comps, light))?.let {
                trace?.invoke("found pair rank=$k of ${pairs.size}")
                return it
            }
        }
        return null
    }

    private fun readAt(upper: Ring, lower: Ring, comps: SpotIndex, light: Boolean): TideCodeReading? {
        val t0 = TideTransform.similarity(
            TideCode.RING_UPPER_X, TideCode.RING_UPPER_Y, TideCode.RING_LOWER_X, TideCode.RING_LOWER_Y,
            upper.x, upper.y, lower.x, lower.y,
        )
        val s = hypot(upper.x - lower.x, upper.y - lower.y) / RING_DISTANCE
        if (s * TideCode.DOT_DIAMETER < MIN_DOT_PX) return null

        // Dot candidates near the code (by the similarity, with room for tilt).
        val cornersX = doubleArrayOf(t0.x(0.0, 0.0), t0.x(TideCode.WIDTH, 0.0), t0.x(TideCode.WIDTH, TideCode.HEIGHT), t0.x(0.0, TideCode.HEIGHT))
        val cornersY = doubleArrayOf(t0.y(0.0, 0.0), t0.y(TideCode.WIDTH, 0.0), t0.y(TideCode.WIDTH, TideCode.HEIGHT), t0.y(0.0, TideCode.HEIGHT))
        val pad = 0.25 * TideCode.WIDTH * s
        val minX = cornersX.min() - pad
        val maxX = cornersX.max() + pad
        val minY = cornersY.min() - pad
        val maxY = cornersY.max() + pad
        val dotArea = PI * (TideCode.DOT_DIAMETER / 2 * s) * (TideCode.DOT_DIAMETER / 2 * s)
        val local = LocalSpots(comps.within(minX, maxX, minY, maxY) { c -> c.area <= 6 * dotArea + 4 }, minX, minY, SLOT_SPACING * s)

        val src = ArrayList<DoubleArray>()
        val dst = ArrayList<DoubleArray>()
        src += doubleArrayOf(TideCode.RING_UPPER_X, TideCode.RING_UPPER_Y)
        dst += doubleArrayOf(upper.x, upper.y)
        src += doubleArrayOf(TideCode.RING_LOWER_X, TideCode.RING_LOWER_Y)
        dst += doubleArrayOf(lower.x, lower.y)

        // Grow the fit leftwards from the rings: the similarity is right near the rings, so match the slots there
        // first, refit, and reach further each stage. This follows a tilt's shear and perspective, which two close
        // rings alone can't pin down.
        var t = t0
        var matched = 0
        for (stage in GROW_FROM.indices) {
            val m = matches(t, local, GROW_REACH, GROW_FROM[stage])
            t = fit(src, dst, m, homography = stage >= 2) ?: t
            matched = m.size
        }
        for (reach in TIGHTEN) {
            val m = matches(t, local, reach)
            t = fit(src, dst, m, homography = true) ?: t
            matched = m.size
        }
        // The lead dot is always printed: none where the fit puts it, no code.
        val ax = t.x(TideCode.ANCHOR_X, TideCode.ANCHOR_Y)
        val ay = t.y(TideCode.ANCHOR_X, TideCode.ANCHOR_Y)
        val sa = t.scaleAt(TideCode.ANCHOR_X, TideCode.ANCHOR_Y)
        val anchorArea = PI * (TideCode.ANCHOR_DIAMETER / 2 * sa) * (TideCode.ANCHOR_DIAMETER / 2 * sa)
        val anchor = local.all
            .filter { (it.area == 0 || (it.area >= 0.3 * anchorArea && it.area <= 4 * anchorArea + 4)) && hypot(it.x - ax, it.y - ay) < ANCHOR_REACH * sa }
            .minByOrNull { hypot(it.x - ax, it.y - ay) }
        trace?.invoke(
            "hyp upper=(${r1(upper.x)},${r1(upper.y)}) lower=(${r1(lower.x)},${r1(lower.y)}) s=${r1(s * 100) / 100} " +
                "matched=$matched anchor=${anchor != null}",
        )
        if (anchor == null) return null
        src += doubleArrayOf(TideCode.ANCHOR_X, TideCode.ANCHOR_Y)
        dst += doubleArrayOf(anchor.x, anchor.y)
        t = fit(src, dst, matches(t, local, TIGHTEN.last()), homography = true) ?: t

        // Gates before RS, so background clutter rarely reaches the check: the whole code in the image, and
        // enough printed dots exactly where the fitted transform puts slots.
        if (!inside(t)) return null
        if (matched < MIN_MATCHED) return null
        val bits = sample(t, light) ?: return null
        val gapInk = gapInk(t, light, bits)
        trace?.invoke("  gapInk=${r1(gapInk * 100) / 100}")
        if (gapInk > MAX_GAP_INK) return null
        trace?.invoke("  bits=" + bits.on.joinToString("") { if (it) "1" else "0" })
        val word = TideCode.bitsToSymbols(bits.on)
        val symbolConf = DoubleArray(TideRs.N) { sym -> (0 until 5).minOf { bits.conf[5 * sym + it] } }
        val order = (0 until TideRs.N).sortedBy { symbolConf[it] }
        val decoded = TideRs.decode(word)
            ?: TideRs.decode(word, order.take(2).toIntArray())
            ?: TideRs.decode(word, order.take(4).toIntArray())
            ?: return null
        val corners = listOf(
            t.x(0.0, 0.0), t.y(0.0, 0.0), t.x(TideCode.WIDTH, 0.0), t.y(TideCode.WIDTH, 0.0),
            t.x(TideCode.WIDTH, TideCode.HEIGHT), t.y(TideCode.WIDTH, TideCode.HEIGHT),
            t.x(0.0, TideCode.HEIGHT), t.y(0.0, TideCode.HEIGHT),
        )
        return TideCodeReading(TideCode.idOf(decoded.codeword), light, decoded.errors, decoded.erasures, corners)
    }

    /** The fixed points ([src] → [dst]: rings, lead dot) plus [matched] slot dots → homography or affine. */
    private fun fit(src: List<DoubleArray>, dst: List<DoubleArray>, matched: List<Pair<Int, Spot>>, homography: Boolean): TideTransform? {
        val s = src + matched.map { doubleArrayOf(TideCode.slotX(it.first), TideCode.slotY(it.first)) }
        val d = dst + matched.map { doubleArrayOf(it.second.x, it.second.y) }
        if (homography && s.size >= 12) TideTransform.homography(s, d)?.takeIf { it.isSane() }?.let { return it }
        return TideTransform.affine(s, d)?.takeIf { it.isSane() }
    }

    private fun inside(t: TideTransform): Boolean {
        for ((x, y) in listOf(0.0 to 0.0, TideCode.WIDTH to 0.0, TideCode.WIDTH to TideCode.HEIGHT, 0.0 to TideCode.HEIGHT)) {
            val px = t.x(x, y)
            val py = t.y(x, y)
            if (px < 0 || py < 0 || px > w || py > h) return false
        }
        return true
    }

    /** Slots with a dot-sized blob within [reach] (× slot spacing) of where [t] puts them, and that blob. */
    private fun matches(t: TideTransform, local: LocalSpots, reach: Double, fromX: Double = -1.0): List<Pair<Int, Spot>> {
        val out = ArrayList<Pair<Int, Spot>>()
        for (i in 0 until TideCode.SLOT_COUNT) {
            val sx = TideCode.slotX(i)
            if (sx < fromX) continue
            val sy = TideCode.slotY(i)
            val px = t.x(sx, sy)
            val py = t.y(sx, sy)
            val si = t.scaleAt(sx, sy)
            val area = PI * (TideCode.DOT_DIAMETER / 2 * si) * (TideCode.DOT_DIAMETER / 2 * si)
            val r = reach * SLOT_SPACING * si
            var best: Spot? = null
            var bestD = r
            local.near(px, py, r) { c ->
                if (c.area > 0 && (c.area < 0.25 * area || c.area > 2.5 * area + 3)) return@near
                val d = hypot(c.x - px, c.y - py)
                if (d < bestD) {
                    bestD = d
                    best = c
                }
            }
            best?.let { out += i to it }
        }
        return out
    }

    /** One hypothesis's spots on a fine grid (about a slot spacing per cell): each slot looks at its own cells only. */
    private class LocalSpots(val all: List<Spot>, private val x0: Double, private val y0: Double, cellSize: Double) {
        private val cell = max(2.0, cellSize)
        private val cols: Int
        private val rows: Int
        private val cells: Array<ArrayList<Spot>?>

        init {
            var mx = 0
            var my = 0
            for (sp in all) {
                mx = max(mx, ((sp.x - x0) / cell).toInt())
                my = max(my, ((sp.y - y0) / cell).toInt())
            }
            cols = mx + 1
            rows = my + 1
            cells = arrayOfNulls(cols * rows)
            for (sp in all) {
                val k = ((sp.y - y0) / cell).toInt().coerceIn(0, rows - 1) * cols + ((sp.x - x0) / cell).toInt().coerceIn(0, cols - 1)
                (cells[k] ?: ArrayList<Spot>().also { cells[k] = it }) += sp
            }
        }

        inline fun near(x: Double, y: Double, r: Double, visit: (Spot) -> Unit) {
            val cx0 = ((x - r - x0) / cell).toInt().coerceAtLeast(0)
            val cx1 = ((x + r - x0) / cell).toInt().coerceAtMost(cols - 1)
            val cy0 = ((y - r - y0) / cell).toInt().coerceAtLeast(0)
            val cy1 = ((y + r - y0) / cell).toInt().coerceAtMost(rows - 1)
            for (cy in cy0..cy1) for (cx in cx0..cx1) cells[cy * cols + cx]?.forEach(visit)
        }
    }

    private class Bits(val on: BooleanArray, val conf: DoubleArray, val ink: Double, val paper: Double)

    /** Each slot's darkness against its neighbourhood's light (paper) and dark (ink) levels. */
    private fun sample(t: TideTransform, light: Boolean): Bits? {
        val count = TideCode.SLOT_COUNT
        val v = DoubleArray(count)
        for (i in 0 until count) {
            val sx = TideCode.slotX(i)
            val sy = TideCode.slotY(i)
            val px = t.x(sx, sy)
            val py = t.y(sx, sy)
            val r = SAMPLE_RADIUS * TideCode.DOT_DIAMETER * t.scaleAt(sx, sy)
            var sum = bilinear(px, py)
            for (k in 0 until 6) {
                val a = k * PI / 3
                sum += bilinear(px + r * cos(a), py + r * sin(a))
            }
            val value = sum / 7
            v[i] = if (light) 255 - value else value
        }
        // Two classes (dot / paper), each with its own level that may drift across the code (gradients, a busy
        // cover): start from one global split, then judge each slot against the nearby slots' class means.
        val on = BooleanArray(count)
        val sorted = v.copyOf().also { it.sort() }
        val split = otsu(sorted)
        for (i in 0 until count) on[i] = v[i] < split
        val conf = DoubleArray(count)
        val spans = DoubleArray(count)
        var inkAll = 0.0
        var paperAll = 0.0
        repeat(3) {
            inkAll = mean(v, on, true) ?: return null
            paperAll = mean(v, on, false) ?: return null
            val next = BooleanArray(count)
            for (i in 0 until count) {
                var ink = 0.0
                var inkW = 0.0
                var paper = 0.0
                var paperW = 0.0
                for (j in 0 until count) {
                    val dx = TideCode.slotX(j) - TideCode.slotX(i)
                    val dy = TideCode.slotY(j) - TideCode.slotY(i)
                    val wt = exp(-(dx * dx + dy * dy) / (2 * LEVEL_SIGMA * LEVEL_SIGMA))
                    if (on[j]) {
                        ink += wt * v[j]
                        inkW += wt
                    } else {
                        paper += wt * v[j]
                        paperW += wt
                    }
                }
                // A class with little weight nearby leans on its global mean.
                val lo = (ink + inkAll * PRIOR) / (inkW + PRIOR)
                val hi = (paper + paperAll * PRIOR) / (paperW + PRIOR)
                spans[i] = hi - lo
                val z = if (hi - lo < 4) 0.5 else (v[i] - lo) / (hi - lo)
                next[i] = z < 0.5
                conf[i] = abs(z - 0.5)
            }
            next.copyInto(on)
        }
        spans.sort()
        if (spans[count / 2] < MIN_CONTRAST) return null
        return Bits(on, conf, inkAll, paperAll)
    }

    /**
     * The share of the code's gaps (design points ≥ 1.7 units from every dot, ring and the lead dot) that look like
     * ink. A real code's gaps are paper; a hypothesis that landed on text or a picture has ink between its "slots".
     */
    private fun gapInk(t: TideTransform, light: Boolean, bits: Bits): Double {
        val span = bits.paper - bits.ink
        if (span <= 0) return 1.0
        var inked = 0
        val n = GAP_POINTS.size / 2
        for (k in 0 until n) {
            val raw = bilinear(t.x(GAP_POINTS[2 * k], GAP_POINTS[2 * k + 1]), t.y(GAP_POINTS[2 * k], GAP_POINTS[2 * k + 1]))
            val v = if (light) 255 - raw else raw
            if ((v - bits.ink) / span < 0.5) inked++
        }
        return inked.toDouble() / n
    }

    private fun mean(v: DoubleArray, on: BooleanArray, cls: Boolean): Double? {
        var sum = 0.0
        var k = 0
        for (i in v.indices) {
            if (on[i] == cls) {
                sum += v[i]
                k++
            }
        }
        return if (k == 0) null else sum / k
    }

    /** Otsu's split of sorted values: the threshold that best separates them into two groups. */
    private fun otsu(sorted: DoubleArray): Double {
        val total = sorted.sum()
        var left = 0.0
        var best = -1.0
        var split = sorted[sorted.size / 2]
        for (k in 1 until sorted.size) {
            left += sorted[k - 1]
            val n0 = k.toDouble()
            val n1 = (sorted.size - k).toDouble()
            val m0 = left / n0
            val m1 = (total - left) / n1
            val between = n0 * n1 * (m0 - m1) * (m0 - m1)
            if (between > best) {
                best = between
                split = (sorted[k - 1] + sorted[k]) / 2
            }
        }
        return split
    }

    private fun bilinear(x: Double, y: Double): Double {
        val fx = (x - 0.5).coerceIn(0.0, (w - 1).toDouble())
        val fy = (y - 0.5).coerceIn(0.0, (h - 1).toDouble())
        val x0 = fx.toInt().coerceAtMost(w - 2).coerceAtLeast(0)
        val y0 = fy.toInt().coerceAtMost(h - 2).coerceAtLeast(0)
        val ax = (fx - x0).coerceIn(0.0, 1.0)
        val ay = (fy - y0).coerceIn(0.0, 1.0)
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val top = image.at(x0, y0) * (1 - ax) + image.at(x1, y0) * ax
        val bottom = image.at(x0, y1) * (1 - ax) + image.at(x1, y1) * ax
        return top * (1 - ay) + bottom * ay
    }

    companion object {
        /** Test hook: the reader's steps, as text. */
        internal var trace: ((String) -> Unit)? = null

        private fun r1(v: Double): Double = (v * 10).roundToLong() / 10.0

        private const val DELTA = 10
        private const val SMALL_RADIUS = 4
        private const val MAX_ADJACENT = 16
        private const val MAX_PAIRS = 48
        private const val MAX_GAP_INK = 0.4
        private const val CELL = 32
        private const val MIN_DOT_PX = 1.3
        private const val MIN_CONTRAST = 10.0
        private const val ANCHOR_REACH = 4.0
        private val GROW_FROM = doubleArrayOf(130.0, 90.0, 50.0, -1.0)
        private const val GROW_REACH = 0.42
        private val TIGHTEN = doubleArrayOf(0.35, 0.28)
        private const val MIN_MATCHED = 12
        private const val SLOT_SPACING = 8.4
        private const val LEVEL_SIGMA = 18.0
        private const val SAMPLE_RADIUS = 0.3
        private const val PRIOR = 0.5
        private val DX4 = intArrayOf(1, -1, 0, 0)
        private val DY4 = intArrayOf(0, 0, 1, -1)

        private val RING_DISTANCE = hypot(TideCode.RING_LOWER_X - TideCode.RING_UPPER_X, TideCode.RING_LOWER_Y - TideCode.RING_UPPER_Y)
        private const val RING_INNER = TideCode.RING_OUTER_DIAMETER - 2 * TideCode.RING_STROKE

        /**
         * Gap points (x, y pairs, design units): local maxima of the clearance from all ink (≥ 1.5 units; 116 points,
         * the closest 1.7 units from a dot's edge), ≥ 3 apart, inside the dot field.
         */
        private val GAP_POINTS: DoubleArray by lazy { gapPoints() }

        private fun clearance(x: Double, y: Double): Double {
            var c = hypot(x - TideCode.ANCHOR_X, y - TideCode.ANCHOR_Y) - TideCode.ANCHOR_DIAMETER / 2
            c = min(c, hypot(x - TideCode.RING_UPPER_X, y - TideCode.RING_UPPER_Y) - TideCode.RING_OUTER_DIAMETER / 2)
            c = min(c, hypot(x - TideCode.RING_LOWER_X, y - TideCode.RING_LOWER_Y) - TideCode.RING_OUTER_DIAMETER / 2)
            for (i in 0 until TideCode.SLOT_COUNT) {
                c = min(c, hypot(x - TideCode.slotX(i), y - TideCode.slotY(i)) - TideCode.DOT_DIAMETER / 2)
            }
            return c
        }

        private fun gapPoints(): DoubleArray {
            val step = 0.5
            val nx = ((170.0 - 14.0) / step).toInt() + 1
            val ny = ((43.0 - 1.0) / step).toInt() + 1
            val d = Array(ny) { j -> DoubleArray(nx) { i -> clearance(14.0 + i * step, 1.0 + j * step) } }
            val found = ArrayList<DoubleArray>()
            for (j in 1 until ny - 1) {
                for (i in 1 until nx - 1) {
                    val c = d[j][i]
                    if (c < 1.5) continue
                    var peak = true
                    for (dj in -1..1) for (di in -1..1) if ((dj != 0 || di != 0) && d[j + dj][i + di] > c) peak = false
                    if (!peak) continue
                    val x = 14.0 + i * step
                    val y = 1.0 + j * step
                    // Inside the dot field: at least 3 slots around it.
                    val near = (0 until TideCode.SLOT_COUNT).count { hypot(x - TideCode.slotX(it), y - TideCode.slotY(it)) < 9.5 }
                    if (near >= 3) found += doubleArrayOf(x, y, c)
                }
            }
            found.sortByDescending { it[2] }
            val kept = ArrayList<DoubleArray>()
            for (p in found) if (kept.none { hypot(it[0] - p[0], it[1] - p[1]) < 3.0 }) kept += p
            return DoubleArray(kept.size * 2) { if (it % 2 == 0) kept[it / 2][0] else kept[it / 2][1] }
        }

        private fun blur121(img: TideGray): IntArray {
            val w = img.width
            val h = img.height
            val tmp = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val l = img.at(max(0, x - 1), y)
                    val r = img.at(min(w - 1, x + 1), y)
                    tmp[y * w + x] = l + 2 * img.at(x, y) + r
                }
            }
            val out = IntArray(w * h)
            for (y in 0 until h) {
                val up = max(0, y - 1)
                val dn = min(h - 1, y + 1)
                for (x in 0 until w) out[y * w + x] = (tmp[up * w + x] + 2 * tmp[y * w + x] + tmp[dn * w + x] + 8) / 16
            }
            return out
        }
    }
}
