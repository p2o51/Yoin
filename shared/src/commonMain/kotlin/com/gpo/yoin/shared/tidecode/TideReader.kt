package com.gpo.yoin.shared.tidecode

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Reads one image, v2 then v1, for dark ink then light ink.
 *
 * v2 (the mark is the anchor; [readV2]):
 *  a. the mark is searched once for both polarities: at every scale (×1.12 from the smallest code, [TideReadOptions])
 *     a 5 × 4 grid of cell means is correlated with the mark's (upright and turned ±24°), each cell four lookups
 *     in an integral image, whatever the scale; places that pass are scored again on a 10 × 8 grid; the best few
 *     (after non-maximum suppression) go on;
 *  b. per candidate, ink spots only in the region the code can reach from it (not the whole image);
 *  c. the code's direction: the angle whose field box (where the slots would be) holds the most spots;
 *  d. the mark's pose (centre, scale, angle) by hill-climbing its correlation with the mark's point template (the
 *     template softened as an image of the thin line drawing is);
 *  e. the fit grows outwards from the mark's centre over the slots (similarity, affine, then homography), as v1's
 *     does from the rings, from three scales × five turns about the pose (a line drawing's pose is rougher than a
 *     solid shape's), and only the three fits that matched the most dots go on; then the gates: the whole code
 *     inside the image, ≥ MIN_MATCHED dots on slots, the mark still correlates where the final fit puts it, the
 *     gaps are paper; then RS with a tighter budget than v1
 *     ([V2_BUDGET]): v2 tries more candidates per image than v1 (any dark blob can be a mark), so each must pass
 *     a stricter check.
 *
 * v1 (rings), with a small and a large threshold window:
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
internal class TideReader(private val image: TideGray, private val options: TideReadOptions = TideReadOptions.STILL) {
    private val w = image.width
    private val h = image.height
    private val n = w * h
    private val maxDim = max(w, h)

    /** Luma after a [1 2 1]² blur: thresholding sees less noise. */
    private val smooth: IntArray = blur121(image)

    /** Int does: even where a picture's sums go past it, a window's own (the four corners' difference) comes out right. */
    private val integral: IntArray = IntArray((w + 1) * (h + 1)).also { s ->
        var at = 0
        for (y in 0 until h) {
            var row = 0
            var to = (y + 1) * (w + 1) + 1
            for (x in 0 until w) {
                row += smooth[at++]
                s[to] = s[to - w - 1] + row
                to++
            }
        }
    }

    /** Threshold windows: a small one keeps the rings' gaps open when the code is small, a large one for big codes. */
    private val radii = listOf(SMALL_RADIUS, (maxDim / 50).coerceIn(8, 24))

    fun read(): TideCodeReading? {
        // A mostly dark picture more likely carries light ink: try that first (only the order changes).
        val darkPicture = smooth.average() < 80
        val marks = if (options.v2) markCandidates() else emptyList()
        for (light in if (darkPicture) booleanArrayOf(true, false) else booleanArrayOf(false, true)) {
            if (options.v2) readV2(marks.filter { it.light == light }, light)?.let { return it }
            if (options.v1) for (radius in radii) readPolarity(light, radius)?.let { return it }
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
        val gapInk = gapInk(t, light, bits, GAP_POINTS)
        trace?.invoke("  gapInk=${r1(gapInk * 100) / 100}")
        if (gapInk > MAX_GAP_INK) return null
        trace?.invoke("  bits=" + bits.on.joinToString("") { if (it) "1" else "0" })
        // v1: errors only (≤ 2). The erasure tries never made a read on the real-image bench (0 of 4,182 v1 reads,
        // 2026-12-21) but are the likeliest to pass garbage (4 erased: ~1 in 33 000 random words), and now every
        // v2 image is garbage to the v1 pass too.
        val decoded = TideRs.decode(TideCode.bitsToSymbols(bits.on, TideFormat.V1)) ?: return null
        val corners = listOf(
            t.x(0.0, 0.0), t.y(0.0, 0.0), t.x(TideCode.WIDTH, 0.0), t.y(TideCode.WIDTH, 0.0),
            t.x(TideCode.WIDTH, TideCode.HEIGHT), t.y(TideCode.WIDTH, TideCode.HEIGHT),
            t.x(0.0, TideCode.HEIGHT), t.y(0.0, TideCode.HEIGHT),
        )
        return TideCodeReading(TideCode.idOf(decoded.codeword), light, decoded.errors, decoded.erasures, corners, TideFormat.V1)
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
    private fun gapInk(t: TideTransform, light: Boolean, bits: Bits, points: DoubleArray): Double {
        val span = bits.paper - bits.ink
        if (span <= 0) return 1.0
        var inked = 0
        val n = points.size / 2
        for (k in 0 until n) {
            val raw = bilinear(t.x(points[2 * k], points[2 * k + 1]), t.y(points[2 * k], points[2 * k + 1]))
            val v = if (light) 255 - raw else raw
            if ((v - bits.ink) / span < 0.5) inked++
        }
        return inked.toDouble() / n
    }

    // ── v2: the mark is the anchor ─────────────────────────────────────────────────────────────────────

    /** A place that looks like the mark: its centre (image px), px per design unit, ink polarity, angle (rad), score. */
    private class MarkCand(val x: Double, val y: Double, val s: Double, val light: Boolean, val angle: Double, val score: Double)

    /**
     * (a) The mark searched at every scale on cell means; the best [TideReadOptions.maxMarks] per polarity, apart.
     * Scales stop where the whole code (203 units) could no longer lie inside the image at any angle.
     */
    private fun markCandidates(): List<MarkCand> {
        val raw = ArrayList<MarkCand>()
        var s = options.minCodePx / TideCode.HEIGHT
        val sMax = min(min(w / TideMarkTemplate.WIN_W, h / TideMarkTemplate.WIN_H), hypot(w.toDouble(), h.toDouble()) / TideCode.V2_WIDTH)
        while (s <= sMax) {
            scanScale(s, raw)
            s *= SCALE_STEP
        }
        raw.sortByDescending { it.score }
        val kept = ArrayList<MarkCand>()
        var dark = 0
        var lit = 0
        for (c in raw) {
            if (if (c.light) lit >= options.maxMarks else dark >= options.maxMarks) continue
            if (kept.any { it.light == c.light && hypot(it.x - c.x, it.y - c.y) < 0.5 * TideCode.MARK_SIZE * min(it.s, c.s) }) continue
            kept += c
            if (c.light) lit++ else dark++
        }
        trace?.invoke("marks: ${raw.size} raw, kept " + kept.joinToString { "(${r1(it.x)},${r1(it.y)} s${r1(it.s * 100) / 100} ${if (it.light) "L" else "D"} ${r1(it.score * 100) / 100})" })
        return kept
    }

    private fun scanScale(s: Double, out: MutableList<MarkCand>) {
        val winW = TideMarkTemplate.WIN_W * s
        val winH = TideMarkTemplate.WIN_H * s
        val bw = winW.roundToInt()
        val bh = winH.roundToInt()
        if (bw + 2 >= w || bh + 2 >= h) return
        val coarse = TideMarkTemplate.coarse
        val fine = TideMarkTemplate.fine
        val ccx = IntArray(TideMarkTemplate.COARSE_COLS + 1) { (it * winW / TideMarkTemplate.COARSE_COLS).roundToInt() }
        val ccy = IntArray(TideMarkTemplate.COARSE_ROWS + 1) { (it * winH / TideMarkTemplate.COARSE_ROWS).roundToInt() }
        val fcx = IntArray(TideMarkTemplate.FINE_COLS + 1) { (it * winW / TideMarkTemplate.FINE_COLS).roundToInt() }
        val fcy = IntArray(TideMarkTemplate.FINE_ROWS + 1) { (it * winH / TideMarkTemplate.FINE_ROWS).roundToInt() }
        val cv = DoubleArray(TideMarkTemplate.COARSE_COLS * TideMarkTemplate.COARSE_ROWS)
        val fv = DoubleArray(TideMarkTemplate.FINE_COLS * TideMarkTemplate.FINE_ROWS)
        val stride = max(2, (options.coarseStride * winW).roundToInt())
        val half = max(1, stride / 2)
        var by = 0
        while (by + bh < h) {
            var bx = 0
            while (bx + bw < w) {
                val sd = cellMeans(bx, by, ccx, ccy, cv)
                if (sd >= MIN_CELL_SD) {
                    var best = 0.0
                    var bestTurn = -1
                    for (k in coarse.indices) {
                        val c = corr(cv, coarse[k].v, sd)
                        if (abs(c) > abs(best)) {
                            best = c
                            bestTurn = k
                        }
                    }
                    if (abs(best) >= COARSE_MIN) {
                        // Fine: the best turn, at this place and half a stride around it.
                        var fBest = 0.0
                        var fx = bx
                        var fy = by
                        for (dy in -half..half step half) {
                            for (dx in -half..half step half) {
                                val x = bx + dx
                                val y = by + dy
                                if (x < 0 || y < 0 || x + bw >= w || y + bh >= h) continue
                                val fsd = cellMeans(x, y, fcx, fcy, fv)
                                if (fsd < MIN_CELL_SD) continue
                                val c = corr(fv, fine[bestTurn].v, fsd)
                                if (c * best > 0 && abs(c) > abs(fBest)) {
                                    fBest = c
                                    fx = x
                                    fy = y
                                }
                            }
                        }
                        if (abs(fBest) >= FINE_MIN) {
                            out += MarkCand(
                                fx + (TideMarkTemplate.CX - TideMarkTemplate.WIN_X0) * s,
                                fy + (TideMarkTemplate.CY - TideMarkTemplate.WIN_Y0) * s,
                                s,
                                light = fBest > 0,
                                angle = (bestTurn - 1) * TideMarkTemplate.TURN_DEG * PI / 180,
                                score = abs(fBest),
                            )
                        }
                    }
                }
                bx += stride
            }
            by += stride
        }
    }

    /** Fills [out] with the mean of each cell (edges [cx] × [cy] from (x0, y0)); returns the cell means' spread. */
    private fun cellMeans(x0: Int, y0: Int, cx: IntArray, cy: IntArray, out: DoubleArray): Double {
        val cols = cx.size - 1
        val rows = cy.size - 1
        var sum = 0.0
        var sumSq = 0.0
        val stride = w + 1
        for (j in 0 until rows) {
            val ya = y0 + cy[j]
            val yb = y0 + cy[j + 1]
            for (i in 0 until cols) {
                val xa = x0 + cx[i]
                val xb = x0 + cx[i + 1]
                val area = (xb - xa) * (yb - ya)
                val v = if (area <= 0) {
                    smooth[min(h - 1, ya) * w + min(w - 1, xa)].toDouble()
                } else {
                    (integral[yb * stride + xb] - integral[ya * stride + xb] - integral[yb * stride + xa] + integral[ya * stride + xa]).toDouble() / area
                }
                out[j * cols + i] = v
                sum += v
                sumSq += v * v
            }
        }
        val n = out.size
        val variance = (sumSq - sum * sum / n) / n
        return if (variance > 0) sqrt(variance) else 0.0
    }

    /** Correlation of cell means [v] (spread [sd]) with a zero-mean unit-norm template [t]: + for light ink. */
    private fun corr(v: DoubleArray, t: DoubleArray, sd: Double): Double {
        var dot = 0.0
        for (k in v.indices) dot += v[k] * t[k]
        return dot / (sd * sqrt(v.size.toDouble()))
    }

    private fun readV2(cands: List<MarkCand>, light: Boolean): TideCodeReading? {
        for ((rank, c) in cands.withIndex()) {
            readMark(c, light)?.let {
                trace?.invoke("found mark rank=$rank of ${cands.size}")
                return it
            }
        }
        return null
    }

    /** The mark's pose: centre (image px), px per design unit, angle (rad), and its correlation there. */
    private class Pose(val x: Double, val y: Double, val s: Double, val a: Double, val score: Double)

    private fun readMark(c: MarkCand, light: Boolean): TideCodeReading? {
        val s = c.s
        if (s * TideCode.DOT_DIAMETER < MIN_DOT_PX) return null
        // (b) The region the code can reach from this mark (tilted up to ±45°).
        val x0 = (c.x - 40 * s).toInt().coerceAtLeast(0)
        val x1 = (c.x + 210 * s).toInt().coerceAtMost(w)
        val y0 = (c.y - 150 * s).toInt().coerceAtLeast(0)
        val y1 = (c.y + 150 * s).toInt().coerceAtMost(h)
        if (x1 - x0 < 8 || y1 - y0 < 8) return null
        val radii = listOf((1.5 * TideCode.DOT_DIAMETER * s).roundToInt().coerceIn(SMALL_RADIUS, 24), SMALL_RADIUS).distinct()
        var pose: Pose? = null
        for (radius in radii) {
            val spots = roiSpots(light, radius, x0, y0, x1, y1)
            if (pose == null) {
                // (c) the direction the dots run; (d) the mark's pose from there (and from the search's own angle).
                val field = fieldAngle(c, spots)
                val starts = if (field == null || abs(field - c.angle) < 0.05) listOf(c.angle) else listOf(field, c.angle)
                var best: Pose? = null
                for (a in starts) {
                    val p = refine(Pose(c.x, c.y, s, a, 0.0), light)
                    if (best == null || p.score > best.score) best = p
                }
                pose = best!!
                trace?.invoke("mark (${r1(c.x)},${r1(c.y)}) field=${field?.let { r1(it * 180 / PI) }}° → pose (${r1(pose.x)},${r1(pose.y)}) s=${r1(pose.s * 100) / 100} a=${r1(pose.a * 180 / PI)}° score=${r1(pose.score * 100) / 100}")
                if (pose.score < MARK_MIN) return null
            }
            // (e) The fit grown from a few scales and turns about the pose (the line drawing's pose is rougher than a
            // solid shape's: a few degrees off sends the first matches to the wrong slots); only the fits that
            // matched the most dots are read, as many as before the turns.
            val local = SpotIndex(spots)
            val fits = ArrayList<FitV2>(V2_SCALES.size * V2_TURNS.size)
            for (f in V2_SCALES) {
                for (turn in V2_TURNS) fits += growV2(Pose(pose.x, pose.y, pose.s * f, pose.a + turn * PI / 180, pose.score), local)
            }
            fits.sortByDescending { it.matched }
            for (fit in fits.take(V2_SCALES.size)) readFitV2(fit, light)?.let { return it }
        }
        return null
    }

    /** (c) The angle (±48°) whose field box, where the slots would lie, holds the most dot-like spots; null: too few. */
    private fun fieldAngle(c: MarkCand, spots: List<Spot>): Double? {
        val s = c.s
        val dotArea = PI * (TideCode.DOT_DIAMETER / 2 * s) * (TideCode.DOT_DIAMETER / 2 * s)
        val near = spots.filter { sp ->
            (sp.area == 0 || (sp.area >= 0.25 * dotArea && sp.area <= 2.5 * dotArea + 3)) &&
                hypot(sp.x - c.x, sp.y - c.y) in (FIELD_FROM * s)..(FIELD_TO * s)
        }
        if (near.size < 10) return null
        var bestA = 0.0
        var bestN = -1
        var deg = -48
        while (deg <= 48) {
            val a = deg * PI / 180
            val ca = cos(a)
            val sa = sin(a)
            var n = 0
            for (sp in near) {
                val dx = sp.x - c.x
                val dy = sp.y - c.y
                val u = (ca * dx + sa * dy) / s
                val v = (-sa * dx + ca * dy) / s
                if (u in FIELD_FROM..FIELD_TO && abs(v) <= 22.0) n++
            }
            if (n > bestN) {
                bestN = n
                bestA = a
            }
            deg += 2
        }
        if (bestN < 10) return null
        // Finer: the spots in the best box, their mean offset across it turns the angle a little.
        val ca = cos(bestA)
        val sa = sin(bestA)
        var num = 0.0
        var den = 0.0
        for (sp in near) {
            val dx = sp.x - c.x
            val dy = sp.y - c.y
            val u = (ca * dx + sa * dy) / s
            val v = (-sa * dx + ca * dy) / s
            if (u in FIELD_FROM..FIELD_TO && abs(v) <= 22.0) {
                num += v * u
                den += u * u
            }
        }
        return if (den > 0) bestA + kotlin.math.atan(num / den) else bestA
    }

    /** (d) Hill-climbs the pose on [markScore]: position, scale, angle, halving the steps. */
    private fun refine(start: Pose, light: Boolean): Pose {
        var x = start.x
        var y = start.y
        var s = start.s
        var a = start.a
        var best = markScore(x, y, s, a, light)
        var stepPx = max(1.0, s * 2)
        var stepS = 0.04
        var stepA = 3.0 * PI / 180
        repeat(4) {
            var improved = true
            var guard = 0
            while (improved && guard++ < 12) {
                improved = false
                for (k in 0 until 8) {
                    val sign = if (k % 2 == 0) -1 else 1
                    var nx = x
                    var ny = y
                    var ns = s
                    var na = a
                    when (k / 2) {
                        0 -> nx += sign * stepPx
                        1 -> ny += sign * stepPx
                        2 -> ns *= 1 + sign * stepS
                        else -> na += sign * stepA
                    }
                    val sc = markScore(nx, ny, ns, na, light)
                    if (sc > best) {
                        best = sc
                        x = nx
                        y = ny
                        s = ns
                        a = na
                        improved = true
                    }
                }
            }
            stepPx /= 2
            stepS /= 2
            stepA /= 2
        }
        return Pose(x, y, s, a, best)
    }

    /** Correlation of the mark's point template with the image, the mark at this pose (+: it is there in this ink). */
    private fun markScore(x: Double, y: Double, s: Double, a: Double, light: Boolean): Double {
        val ca = cos(a) * s
        val sa = sin(a) * s
        return markScoreBy(s, light) { u, v -> doubleArrayOf(x + ca * u - sa * v, y + sa * u + ca * v) }
    }

    /** As [markScore], the mark where the code's fit [t] puts it. */
    private fun markScore(t: TideTransform, light: Boolean): Double {
        val mx = TideMarkTemplate.CX - TideCode.V2_SHIFT
        val my = TideCode.MARK_TOP + TideMarkTemplate.CY
        val s = t.scaleAt(mx, my)
        return markScoreBy(s, light) { u, v -> doubleArrayOf(t.x(mx + u, my + v), t.y(mx + u, my + v)) }
    }

    /** [at] maps a point relative to the mark's centre (design units) into the image. */
    private inline fun markScoreBy(s: Double, light: Boolean, at: (Double, Double) -> DoubleArray): Double {
        val tpl = TideMarkTemplate.points(max(1.0 / s, TideMarkTemplate.WIN_W / 56))
        var si = 0.0
        var sii = 0.0
        var sti = 0.0
        val m = tpl.v.size
        for (k in 0 until m) {
            val p = at(tpl.x[k] - TideMarkTemplate.CX, tpl.y[k] - TideMarkTemplate.CY)
            if (p[0] < 0 || p[1] < 0 || p[0] >= w || p[1] >= h) return -1.0
            val v = bilinearSmooth(p[0], p[1])
            si += v
            sii += v * v
            sti += tpl.v[k] * v
        }
        val varI = sii - si * si / m
        if (varI <= 1e-6) return -1.0
        val c = sti / sqrt(varI)
        return if (light) c else -c
    }

    /** A fit grown from a mark pose: the transform, how many slots matched a dot, and the pose it started from. */
    private class FitV2(val t: TideTransform, val matched: Int, val pose: Pose)

    /**
     * (e) From one mark pose: the fit grown outwards from the mark's centre over the slots. Coordinates as v1's (v2's
     * slots are v1's + [TideCode.V2_SHIFT]).
     */
    private fun growV2(pose: Pose, spots: SpotIndex): FitV2 {
        val s = pose.s
        val mx = TideMarkTemplate.CX - TideCode.V2_SHIFT
        val my = TideCode.MARK_TOP + TideMarkTemplate.CY
        val ca = cos(pose.a) * s
        val sa = sin(pose.a) * s
        val t0 = TideTransform(doubleArrayOf(ca, -sa, pose.x - (ca * mx - sa * my), sa, ca, pose.y - (sa * mx + ca * my), 0.0, 0.0))
        val cornersX = DoubleArray(4) { t0.x(V2_BOX_X[it], V2_BOX_Y[it]) }
        val cornersY = DoubleArray(4) { t0.y(V2_BOX_X[it], V2_BOX_Y[it]) }
        val pad = 0.25 * TideCode.V2_WIDTH * s
        val minX = cornersX.min() - pad
        val maxX = cornersX.max() + pad
        val minY = cornersY.min() - pad
        val maxY = cornersY.max() + pad
        val dotArea = PI * (TideCode.DOT_DIAMETER / 2 * s) * (TideCode.DOT_DIAMETER / 2 * s)
        val local = LocalSpots(spots.within(minX, maxX, minY, maxY) { c -> c.area <= 6 * dotArea + 4 }, minX, minY, SLOT_SPACING * s)

        val src = listOf(doubleArrayOf(mx, my))
        val dst = listOf(doubleArrayOf(pose.x, pose.y))
        var t = t0
        var matched = 0
        for (stage in GROW_V2.indices) {
            val m = matchesNear(t, local, GROW_REACH, mx, my, GROW_V2[stage])
            t = fitV2(src, dst, m, homography = stage >= 2) ?: t
            matched = m.size
        }
        for (reach in TIGHTEN) {
            val m = matchesNear(t, local, reach, mx, my, -1.0)
            t = fitV2(emptyList(), emptyList(), m, homography = true) ?: t
            matched = m.size
        }
        return FitV2(t, matched, pose)
    }

    /** (e) A grown fit → a reading, or null: the gates, then RS. */
    private fun readFitV2(fit: FitV2, light: Boolean): TideCodeReading? {
        val t = fit.t
        val matched = fit.matched
        val pose = fit.pose
        val mark = markScore(t, light)
        trace?.invoke("hyp v2 (${r1(pose.x)},${r1(pose.y)}) s=${r1(pose.s * 100) / 100} a=${r1(pose.a * 180 / PI)}° matched=$matched mark=${r1(mark * 100) / 100}")
        if (!insideV2(t)) return null
        if (matched < MIN_MATCHED) return null
        if (mark < VERIFY_MIN) return null
        val bits = sample(t, light) ?: return null
        val gapInk = gapInk(t, light, bits, GAP_POINTS_V2)
        trace?.invoke("  gapInk=${r1(gapInk * 100) / 100}")
        if (gapInk > MAX_GAP_INK) return null
        trace?.invoke("  bits=" + bits.on.joinToString("") { if (it) "1" else "0" })
        val word = TideCode.bitsToSymbols(bits.on, TideFormat.V2)
        val symbolConf = DoubleArray(TideRs.N) { sym -> (0 until 5).minOf { bits.conf[5 * sym + it] } }
        val order = (0 until TideRs.N).sortedBy { symbolConf[it] }
        val decoded = TideRs.decode(word, budget = V2_BUDGET)
            ?: TideRs.decode(word, order.take(2).toIntArray(), V2_BUDGET)
            ?: return null
        val corners = ArrayList<Double>(8)
        for (k in 0 until 4) {
            corners += t.x(V2_BOX_X[k], V2_BOX_Y[k])
            corners += t.y(V2_BOX_X[k], V2_BOX_Y[k])
        }
        return TideCodeReading(TideCode.idOf(decoded.codeword), light, decoded.errors, decoded.erasures, corners, TideFormat.V2)
    }

    private fun fitV2(src: List<DoubleArray>, dst: List<DoubleArray>, matched: List<Pair<Int, Spot>>, homography: Boolean): TideTransform? {
        val s = src + matched.map { doubleArrayOf(TideCode.slotX(it.first), TideCode.slotY(it.first)) }
        val d = dst + matched.map { doubleArrayOf(it.second.x, it.second.y) }
        val left = -TideCode.V2_SHIFT
        val right = TideCode.V2_WIDTH - TideCode.V2_SHIFT
        if (homography && s.size >= 12) TideTransform.homography(s, d)?.takeIf { it.isSane(left, right) }?.let { return it }
        if (s.size < 3) return null
        return TideTransform.affine(s, d)?.takeIf { it.isSane(left, right) }
    }

    private fun insideV2(t: TideTransform): Boolean {
        val left = -TideCode.V2_SHIFT
        val right = TideCode.V2_WIDTH - TideCode.V2_SHIFT
        for ((x, y) in listOf(left to 0.0, right to 0.0, right to TideCode.HEIGHT, left to TideCode.HEIGHT)) {
            val px = t.x(x, y)
            val py = t.y(x, y)
            if (px < 0 || py < 0 || px > w || py > h) return false
        }
        return true
    }

    /** As [matches], for the slots within [within] design units of (cx, cy) (all when negative). */
    private fun matchesNear(t: TideTransform, local: LocalSpots, reach: Double, cx: Double, cy: Double, within: Double): List<Pair<Int, Spot>> {
        val out = ArrayList<Pair<Int, Spot>>()
        for (i in 0 until TideCode.SLOT_COUNT) {
            val sx = TideCode.slotX(i)
            val sy = TideCode.slotY(i)
            if (within >= 0 && hypot(sx - cx, sy - cy) > within) continue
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

    /** (b) Ink components and darkness peaks inside [x0, x1) × [y0, y1) only (the threshold as v1's). */
    private fun roiSpots(light: Boolean, radius: Int, x0: Int, y0: Int, x1: Int, y1: Int): List<Spot> {
        val rw = x1 - x0
        val rh = y1 - y0
        val ink = BooleanArray(rw * rh)
        for (y in y0 until y1) {
            val ya = max(0, y - radius)
            val yb = min(h, y + radius + 1)
            for (x in x0 until x1) {
                val xa = max(0, x - radius)
                val xb = min(w, x + radius + 1)
                val sum = integral[yb * (w + 1) + xb] - integral[ya * (w + 1) + xb] -
                    integral[yb * (w + 1) + xa] + integral[ya * (w + 1) + xa]
                val mean = sum.toDouble() / ((xb - xa) * (yb - ya))
                val v = smooth[y * w + x]
                ink[(y - y0) * rw + (x - x0)] = if (light) v > mean + DELTA else v < mean - DELTA
            }
        }
        val out = ArrayList<Spot>()
        val label = BooleanArray(rw * rh)
        val stack = IntArray(rw * rh)
        for (start in 0 until rw * rh) {
            if (!ink[start] || label[start]) continue
            var area = 0
            var sx = 0L
            var sy = 0L
            var sp = 0
            stack[sp++] = start
            label[start] = true
            while (sp > 0) {
                val p = stack[--sp]
                val px = p % rw
                val py = p / rw
                area++
                sx += px
                sy += py
                for (dy in -1..1) {
                    val qy = py + dy
                    if (qy < 0 || qy >= rh) continue
                    for (dx in -1..1) {
                        val qx = px + dx
                        if (qx < 0 || qx >= rw) continue
                        val q = qy * rw + qx
                        if (ink[q] && !label[q]) {
                            label[q] = true
                            stack[sp++] = q
                        }
                    }
                }
            }
            out += Spot(x0 + sx.toDouble() / area + 0.5, y0 + sy.toDouble() / area + 0.5, area)
        }
        fun v(i: Int) = if (light) 255 - smooth[i] else smooth[i]
        for (y in max(1, y0) until min(h - 1, y1)) {
            for (x in max(1, x0) until min(w - 1, x1)) {
                if (!ink[(y - y0) * rw + (x - x0)]) continue
                val i = y * w + x
                val c = v(i)
                var peak = true
                loop@ for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val q = v(i + dy * w + dx)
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
        return out
    }

    /** Asked for thousands of times a picture: away from its border, nothing needs holding in. */
    private fun bilinearSmooth(x: Double, y: Double): Double {
        val u = x - 0.5
        val v = y - 0.5
        if (u >= 0 && v >= 0 && u < w - 1 && v < h - 1) {
            val at = v.toInt() * w + u.toInt()
            val ax = u - u.toInt()
            val ay = v - v.toInt()
            val top = smooth[at] * (1 - ax) + smooth[at + 1] * ax
            val bottom = smooth[at + w] * (1 - ax) + smooth[at + w + 1] * ax
            return top * (1 - ay) + bottom * ay
        }
        val fx = u.coerceIn(0.0, (w - 1).toDouble())
        val fy = v.coerceIn(0.0, (h - 1).toDouble())
        val x0 = fx.toInt().coerceAtMost(w - 2).coerceAtLeast(0)
        val y0 = fy.toInt().coerceAtMost(h - 2).coerceAtLeast(0)
        val ax = (fx - x0).coerceIn(0.0, 1.0)
        val ay = (fy - y0).coerceIn(0.0, 1.0)
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val top = smooth[y0 * w + x0] * (1 - ax) + smooth[y0 * w + x1] * ax
        val bottom = smooth[y1 * w + x0] * (1 - ax) + smooth[y1 * w + x1] * ax
        return top * (1 - ay) + bottom * ay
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

        // v2 (the mark): the search, then the fit and its gates.
        private const val SCALE_STEP = 1.12
        private const val MIN_CELL_SD = 4.0
        private const val COARSE_MIN = 0.5
        private const val FINE_MIN = 0.45
        private const val MARK_MIN = 0.4
        private const val VERIFY_MIN = 0.35
        private const val FIELD_FROM = 34.0
        private const val FIELD_TO = 189.0
        private val V2_SCALES = doubleArrayOf(1.0, 1.05, 0.95)

        /** Turns (degrees) tried about the mark's pose; the fits that match the most dots are read. */
        private val V2_TURNS = doubleArrayOf(0.0, -4.0, 4.0, -8.0, 8.0)

        /** v2's code box in v1's coordinates (the slots' frame): the mark's box first. */
        private val V2_BOX_X = doubleArrayOf(-TideCode.V2_SHIFT, TideCode.V2_WIDTH - TideCode.V2_SHIFT, TideCode.V2_WIDTH - TideCode.V2_SHIFT, -TideCode.V2_SHIFT)
        private val V2_BOX_Y = doubleArrayOf(0.0, 0.0, TideCode.HEIGHT, TideCode.HEIGHT)

        /** Slots within these distances of the mark's centre (design units) join the fit stage by stage. */
        private val GROW_V2 = doubleArrayOf(44.0, 64.0, 89.0, 119.0, 154.0, -1.0)

        /**
         * v2's RS budget, 2·errors + erasures ≤ 3 (v1: 4), and no 4-erasure try: errors ≤ 1, or the 2 least sure
         * symbols erased and no other error. A mark candidate is any blob of the mark's shape, so v2 hands RS more
         * garbage per image than v1's ring pairs; each try must be much less likely to pass by chance.
         */
        const val V2_BUDGET = 3

        /** v2's gap points: as v1's, from the slots alone (no rings, no lead dot), clear of the mark (x ≥ 17). */
        private val GAP_POINTS_V2: DoubleArray by lazy { gapPoints(v2 = true) }

        private fun clearance(x: Double, y: Double, v2: Boolean = false): Double {
            var c = Double.MAX_VALUE
            if (!v2) {
                c = hypot(x - TideCode.ANCHOR_X, y - TideCode.ANCHOR_Y) - TideCode.ANCHOR_DIAMETER / 2
                c = min(c, hypot(x - TideCode.RING_UPPER_X, y - TideCode.RING_UPPER_Y) - TideCode.RING_OUTER_DIAMETER / 2)
                c = min(c, hypot(x - TideCode.RING_LOWER_X, y - TideCode.RING_LOWER_Y) - TideCode.RING_OUTER_DIAMETER / 2)
            }
            for (i in 0 until TideCode.SLOT_COUNT) {
                c = min(c, hypot(x - TideCode.slotX(i), y - TideCode.slotY(i)) - TideCode.DOT_DIAMETER / 2)
            }
            return c
        }

        private fun gapPoints(v2: Boolean = false): DoubleArray {
            val step = 0.5
            val x0 = if (v2) 17.0 else 14.0
            val x1 = if (v2) 172.0 else 170.0
            val nx = ((x1 - x0) / step).toInt() + 1
            val ny = ((43.0 - 1.0) / step).toInt() + 1
            val d = Array(ny) { j -> DoubleArray(nx) { i -> clearance(x0 + i * step, 1.0 + j * step, v2) } }
            val found = ArrayList<DoubleArray>()
            for (j in 1 until ny - 1) {
                for (i in 1 until nx - 1) {
                    val c = d[j][i]
                    if (c < 1.5) continue
                    var peak = true
                    for (dj in -1..1) for (di in -1..1) if ((dj != 0 || di != 0) && d[j + dj][i + di] > c) peak = false
                    if (!peak) continue
                    val x = x0 + i * step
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
                // The pixel and its left neighbour carried along: each is looked up once.
                var here = img.at(0, y)
                var left = here
                val end = y * w + w - 1
                for (i in y * w until end) {
                    val right = img.luma[i + 1].toInt() and 0xFF
                    tmp[i] = left + 2 * here + right
                    left = here
                    here = right
                }
                tmp[end] = left + 3 * here
            }
            val out = IntArray(w * h)
            for (y in 0 until h) {
                val up = if (y > 0) -w else 0
                val down = if (y < h - 1) w else 0
                for (i in y * w until y * w + w) out[i] = (tmp[i + up] + 2 * tmp[i] + tmp[i + down] + 8) shr 4
            }
            return out
        }
    }
}
