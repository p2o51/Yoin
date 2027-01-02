package com.gpo.yoin.shared.tidecode

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The 潮汐码 on every target: RS, the layouts, and clean renders read back (YOI-146). v2 (the Yoin mark is the
 * anchor, 51 2026-12-21) is what cards print; v1 (rings + lead dot) is what cards printed before, still read.
 */
class TideCodeTest {

    @Test
    fun should_correctUpToTwoSymbolErrors_and_fillUpToFourErasures() {
        val rnd = Random(146)
        repeat(300) {
            val data = IntArray(TideRs.K) { rnd.nextInt(32) }
            val code = TideRs.encode(data)
            assertTrue(TideRs.syndromes(code).all { it == 0 })
            val positions = (0 until TideRs.N).shuffled(rnd)
            val bad = code.copyOf()
            val errors = rnd.nextInt(3)
            for (p in positions.take(errors)) bad[p] = bad[p] xor (1 + rnd.nextInt(31))
            assertContentEquals(code, TideRs.decode(bad)!!.codeword)
            // Erasures: 4 positions, any values.
            val erased = code.copyOf()
            val f = positions.take(4)
            for (p in f) erased[p] = rnd.nextInt(32)
            assertContentEquals(code, TideRs.decode(erased, f.toIntArray())!!.codeword)
        }
    }

    @Test
    fun should_rejectRatherThanMiscorrect_wordsBeyondTheBudget() {
        val rnd = Random(7)
        // 3–5 symbol errors: no other codeword is within 2 (the distance is 8), so these always fail.
        repeat(1000) {
            val data = IntArray(TideRs.K) { rnd.nextInt(32) }
            val bad = TideRs.encode(data)
            for (p in (0 until TideRs.N).shuffled(rnd).take(3 + rnd.nextInt(3))) bad[p] = bad[p] xor (1 + rnd.nextInt(31))
            assertNull(TideRs.decode(bad))
        }
        // Random words: about 1 in 340 000 lands within 2 of some codeword.
        var accepted = 0
        repeat(5000) { if (TideRs.decode(IntArray(TideRs.N) { rnd.nextInt(32) }) != null) accepted++ }
        assertTrue(accepted <= 1, "accepted $accepted random words")
    }

    @Test
    fun should_spendAtMostTheGivenBudget_when_decodingV2() {
        val rnd = Random(203)
        repeat(300) {
            val code = TideRs.encode(IntArray(TideRs.K) { rnd.nextInt(32) })
            val positions = (0 until TideRs.N).shuffled(rnd)
            val one = code.copyOf().also { it[positions[0]] = it[positions[0]] xor (1 + rnd.nextInt(31)) }
            assertContentEquals(code, TideRs.decode(one, budget = TideReader.V2_BUDGET)!!.codeword)
            // Two errors cost 4: past v2's budget of 3, though v1's 4 would take them.
            val two = one.copyOf().also { it[positions[1]] = it[positions[1]] xor (1 + rnd.nextInt(31)) }
            assertNull(TideRs.decode(two, budget = TideReader.V2_BUDGET))
            assertContentEquals(code, TideRs.decode(two)!!.codeword)
        }
    }

    @Test
    fun should_neverReadOneFormatsBitsAsTheOthers() {
        // The masks differ by a word ≥ 6 symbols from every codeword: one format's bits under the other's mask are
        // past either budget, whatever the ID.
        val rnd = Random(29)
        repeat(2000) {
            val id = rnd.nextLong(TideCode.MAX_ID + 1)
            for ((printed, read) in listOf(TideFormat.V1 to TideFormat.V2, TideFormat.V2 to TideFormat.V1)) {
                val word = TideCode.bitsToSymbols(TideCode.slotBits(id, printed), read)
                assertNull(TideRs.decode(word), "id $id printed $printed read as $read")
            }
            assertEquals(id, TideCode.idOf(TideCode.bitsToSymbols(TideCode.slotBits(id, TideFormat.V2), TideFormat.V2)))
        }
    }

    @Test
    fun should_keepV2sDotsClearOfTheMark() {
        // The line drawing fills its box's width as the themed icon enlarged 1.7× does: inside the box, nearly as wide.
        val (x0, y0, x1, y1) = TideMark.BOUNDS.toList()
        assertTrue(x0 >= 0 && y0 >= 0 && x1 <= TideCode.MARK_SIZE && y1 <= TideCode.MARK_SIZE, "mark bounds $x0,$y0,$x1,$y1")
        assertTrue(x1 - x0 > 0.95 * TideCode.MARK_SIZE, "mark width ${x1 - x0}")
        for (id in listOf(0L, TideCode.MAX_ID, 0x5555555555L, 123456789L)) {
            val layout = TideCode.encode(id)
            assertEquals(TideCode.V2_WIDTH, layout.width)
            assertTrue(layout.rings.isEmpty())
            val mark = assertNotNull(layout.mark)
            for (d in layout.dots) {
                assertTrue(d.x - d.diameter / 2 >= mark.x + mark.size + 3, "dot at ${d.x} touches the mark")
                assertTrue(d.x + d.diameter / 2 <= layout.width)
            }
        }
    }

    @Test
    fun should_drawTheMarkAsTallAsTheDots_centredOnThem() {
        // 51 (2026-12-22): the mark slightly larger. Its ink spans the dots' own height, never past the code's box.
        val mark = assertNotNull(TideCode.encode(42L).mark)
        val (x0, y0, _, y1) = TideMark.BOUNDS.toList()
        val top = mark.y + y0
        val bottom = mark.y + y1
        val ys = (0 until TideCode.SLOT_COUNT).map { TideCode.slotY(it) }
        val dotsTop = ys.min() - TideCode.DOT_DIAMETER / 2
        val dotsBottom = ys.max() + TideCode.DOT_DIAMETER / 2
        assertTrue(top >= 0 && bottom <= TideCode.HEIGHT, "mark ink y $top–$bottom")
        assertEquals(dotsTop, top, 0.5)
        assertEquals(dotsBottom, bottom, 0.5)
        // It starts at the code's left edge: a card's content edge.
        assertTrue(mark.x + x0 in 0.0..0.6, "mark ink starts at ${mark.x + x0}")
        // The reader looks for it apart from the dots: its window ends before the first dot that can print.
        val firstDot = TideCode.V2_SHIFT + (0 until TideCode.SLOT_COUNT).minOf { TideCode.slotX(it) } - TideCode.DOT_DIAMETER / 2
        assertTrue(mark.x + TideMarkTemplate.WIN_X1 <= firstDot, "window ends at ${TideMarkTemplate.WIN_X1}, dots start at $firstDot")
    }

    @Test
    fun should_keepTheLayoutApartAndInsideTheBox() {
        for (i in 0 until TideCode.SLOT_COUNT) {
            val x = TideCode.slotX(i)
            val y = TideCode.slotY(i)
            assertTrue(x - TideCode.DOT_DIAMETER / 2 >= 0 && x + TideCode.DOT_DIAMETER / 2 <= TideCode.WIDTH)
            assertTrue(y - TideCode.DOT_DIAMETER / 2 >= 0 && y + TideCode.DOT_DIAMETER / 2 <= TideCode.HEIGHT)
            for (j in i + 1 until TideCode.SLOT_COUNT) {
                assertTrue(hypot(x - TideCode.slotX(j), y - TideCode.slotY(j)) >= 8.4, "slots $i and $j")
            }
        }
        // About half the slots print, whatever the ID.
        for (id in listOf(0L, TideCode.MAX_ID, 0x5555555555L, 123456789L)) {
            val printed = TideCode.slotBits(id, TideFormat.V1).count { it }
            assertTrue(printed in 22..53, "id $id prints $printed")
        }
    }

    @Test
    fun should_readBackACleanV2Render_atSeveralSizesAndAngles() {
        val rnd = Random(51)
        // Degrees: v2's finder turns its template ±24° and refines past it; ±20° is the bar, 30–40° a margin.
        for ((height, degrees) in listOf(44.0 to 0.0, 24.0 to 0.0, 60.0 to 7.0, 36.0 to -12.0, 40.0 to 20.0, 40.0 to -20.0, 44.0 to 32.0)) {
            repeat(3) {
                val id = rnd.nextLong(TideCode.MAX_ID + 1)
                val img = TideRaster.render(TideCode.encode(id), height, degrees * PI / 180, paper = 236, ink = 38)
                val reading = assertNotNull(TideCode.decode(img), "h=$height angle=$degrees° id=$id")
                assertEquals(id, reading.id)
                assertEquals(TideFormat.V2, reading.format)
                assertEquals(false, reading.lightInk)
            }
        }
        val id = 0x0123456789L
        val light = TideRaster.render(TideCode.encode(id), 40.0, 0.05, paper = 30, ink = 220)
        val reading = assertNotNull(TideCode.decode(light))
        assertEquals(id, reading.id)
        assertEquals(true, reading.lightInk)
    }

    @Test
    fun should_readLargeCleanCodes_whoseDotsLookLikeSmallMarks() {
        // A card's own export (88 px) and larger: a printed dot looks a little like a 14 px mark, and there are dozens;
        // the code's mark must still come first.
        val rnd = Random(88)
        for ((height, degrees) in listOf(84.0 to 0.0, 88.0 to 4.0, 120.0 to -5.0, 140.0 to 6.0)) {
            repeat(3) {
                val id = rnd.nextLong(TideCode.MAX_ID + 1)
                val img = TideRaster.render(TideCode.encode(id), height, degrees * PI / 180, paper = 236, ink = 38)
                assertEquals(id, TideCode.decode(img)?.id, "h=$height angle=$degrees°")
            }
        }
    }

    @Test
    fun should_stillReadV1Codes_sharedBeforeV2() {
        val rnd = Random(51)
        for ((height, angle) in listOf(44.0 to 0.0, 30.0 to 0.0, 60.0 to 0.12, 36.0 to -0.2, 44.0 to 3.1)) {
            repeat(3) {
                val id = rnd.nextLong(TideCode.MAX_ID + 1)
                val img = TideRaster.render(TideCode.encode(id, TideFormat.V1), height, angle, paper = 236, ink = 38)
                val reading = assertNotNull(TideCode.decode(img), "h=$height angle=$angle id=$id")
                assertEquals(id, reading.id)
                assertEquals(TideFormat.V1, reading.format)
            }
        }
        val id = 0x0123456789L
        val light = TideRaster.render(TideCode.encode(id, TideFormat.V1), 40.0, 0.05, paper = 30, ink = 220)
        assertEquals(id, assertNotNull(TideCode.decode(light)).id)
    }

    @Test
    fun should_readNothing_from_aBlankOrDottedImage() {
        assertNull(TideCode.decode(TideGray(300, 120, ByteArray(300 * 120) { 200.toByte() })))
        val v1 = TideCode.encode(42L, TideFormat.V1)
        // The rings without the dots: no code.
        val ringsOnly = v1.copy(dots = v1.dots.take(1))
        assertNull(TideCode.decode(TideRaster.render(ringsOnly, 44.0, 0.0, paper = 236, ink = 38)))
        // The mark alone (every card without a code), or with a few dots: no code.
        val v2 = TideCode.encode(42L)
        assertNull(TideCode.decode(TideRaster.render(v2.copy(dots = emptyList()), 44.0, 0.0, paper = 236, ink = 38)))
        assertNull(TideCode.decode(TideRaster.render(v2.copy(dots = v2.dots.take(6)), 44.0, 0.0, paper = 236, ink = 38)))
    }

    @Test
    fun should_confirmAFrameRead_onlyWhenTwoFramesAgree() {
        val a = TideRaster.frame(TideRaster.render(TideCode.encode(1234L), 44.0, 0.0, paper = 236, ink = 38), paper = 236)
        val blank = TideGray(a.width, a.height, ByteArray(a.width * a.height) { 236.toByte() })
        val scanner = TideScanner()
        assertNull(scanner.offer(a), "one frame is not enough")
        val read = assertNotNull(scanner.offer(a))
        assertEquals(1234L, read.id)
        // Corners come back in the frame's coordinates (the scanner reads only its middle band).
        assertTrue(read.corners.filterIndexed { i, _ -> i % 2 == 1 }.all { it > a.height / 4.0 && it < a.height * 3 / 4.0 })
        scanner.reset()
        assertNull(scanner.offer(a))
        assertNull(scanner.offer(blank))
        assertNull(scanner.offer(a), "the third frame looks for v1 codes only")
        assertEquals(1234L, scanner.offer(a)?.id, "two agreeing frames within the window")
        // A v1 code is looked for every few frames, and still confirmed within the window.
        val v1 = TideRaster.frame(TideRaster.render(TideCode.encode(99L, TideFormat.V1), 44.0, 0.0, paper = 236, ink = 38), paper = 236)
        scanner.reset()
        val reads = List(2 * TideScanner.V1_EVERY) { scanner.offer(v1) }
        assertEquals(99L, reads.last()?.id)
    }

    @Test
    fun should_readACodeNearTheEdge_whenTheScannerTakesTheWholeFrame() {
        val code = TideRaster.render(TideCode.encode(1234L), 44.0, 0.0, paper = 236, ink = 38)
        val luma = ByteArray(code.width * code.height * 6) { 236.toByte() }
        code.luma.copyInto(luma, code.width * code.height * 5)
        val low = TideGray(code.width, code.height * 6, luma)
        val middle = TideScanner()
        assertNull(List(4) { middle.offer(low) }.last(), "below the middle half")
        val whole = TideScanner(reticle = 1.0)
        assertNull(whole.offer(low))
        val read = assertNotNull(whole.offer(low))
        assertEquals(1234L, read.id)
        assertTrue(read.corners.filterIndexed { i, _ -> i % 2 == 1 }.all { it > code.height * 5.0 }, "in the frame's own coordinates")
    }

    @Test
    fun should_readBothTheMiddleAndTheEdge_whenTheScannerTakesTurns() {
        val code = TideRaster.render(TideCode.encode(1234L), 44.0, 0.0, paper = 236, ink = 38)
        fun at(row: Int): TideGray {
            val luma = ByteArray(code.width * code.height * 7) { 236.toByte() }
            code.luma.copyInto(luma, code.width * code.height * row)
            return TideGray(code.width, code.height * 7, luma)
        }
        val turns = { TideScanner(reticle = 1.0, middleToo = true) }
        val middle = turns()
        assertEquals(listOf(null, 1234L), List(2) { middle.offer(at(3))?.id }, "either turn sees the middle")
        for (edge in listOf(0, 6)) {
            val scanner = turns()
            val reads = List(2 * TideScanner.V1_EVERY) { scanner.offer(at(edge)) }
            // Frames 1 and 4 look at all of it; the other four don't.
            assertEquals(listOf(4), reads.indices.filter { reads[it] != null }, "at $edge")
            assertEquals(1234L, reads[4]?.id)
            assertTrue(reads[4]!!.corners.filterIndexed { i, _ -> i % 2 == 1 }.all { it > code.height * edge && it < code.height * (edge + 1) })
        }
    }
}

/** A tiny supersampled rasteriser for the common tests (the JVM harness draws with Java2D instead). */
internal object TideRaster {
    /** [img] in the middle of a camera-like frame three times its height, [paper] around it. */
    fun frame(img: TideGray, paper: Int): TideGray {
        val h = img.height * 3
        val out = ByteArray(img.width * h) { paper.toByte() }
        img.luma.copyInto(out, img.width * img.height)
        return TideGray(img.width, h, out)
    }

    fun render(layout: TideCodeLayout, height: Double, angle: Double, paper: Int, ink: Int): TideGray {
        val s = height / layout.height
        val margin = 0.5 * height
        val c = cos(angle)
        val sn = sin(angle)
        val w = ((abs(c) * layout.width + abs(sn) * layout.height) * s + 2 * margin).toInt() + 1
        val h = ((abs(sn) * layout.width + abs(c) * layout.height) * s + 2 * margin).toInt() + 1
        val cx = w / 2.0
        val cy = h / 2.0
        val out = ByteArray(w * h)
        val ss = 3
        for (py in 0 until h) {
            for (px in 0 until w) {
                var hits = 0
                for (sy in 0 until ss) {
                    for (sx in 0 until ss) {
                        val ix = px + (sx + 0.5) / ss - cx
                        val iy = py + (sy + 0.5) / ss - cy
                        // image → design (inverse rotation about the code's centre)
                        val dx = (c * ix + sn * iy) / s + layout.width / 2
                        val dy = (-sn * ix + c * iy) / s + layout.height / 2
                        if (inked(layout, dx, dy)) hits++
                    }
                }
                val a = hits.toDouble() / (ss * ss)
                out[py * w + px] = (paper + (ink - paper) * a).toInt().toByte()
            }
        }
        return TideGray(w, h, out)
    }

    private fun inked(layout: TideCodeLayout, x: Double, y: Double): Boolean {
        layout.mark?.let { m ->
            val k = TideCode.MARK_SIZE / m.size
            if (TideMark.contains((x - m.x) * k, (y - m.y) * k)) return true
        }
        for (d in layout.dots) if (hypot(x - d.x, y - d.y) <= d.diameter / 2) return true
        for (r in layout.rings) {
            val dist = hypot(x - r.x, y - r.y)
            if (dist <= r.dotDiameter / 2) return true
            if (dist <= r.outerDiameter / 2 && dist >= r.outerDiameter / 2 - r.stroke) return true
        }
        return false
    }
}
