package com.gpo.yoin.shared.tidecode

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

/** The 潮汐码 prototype on every target: RS, the layout, and a clean render read back (YOI-146 step 1). */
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
            val printed = TideCode.slotBits(id).count { it }
            assertTrue(printed in 22..53, "id $id prints $printed")
        }
    }

    @Test
    fun should_readBackACleanRender_atSeveralSizesAndAngles() {
        val rnd = Random(51)
        for ((height, angle) in listOf(44.0 to 0.0, 30.0 to 0.0, 60.0 to 0.12, 36.0 to -0.2, 44.0 to 3.1)) {
            repeat(4) {
                val id = rnd.nextLong(TideCode.MAX_ID + 1)
                val img = TideRaster.render(TideCode.encode(id), height, angle, paper = 236, ink = 38)
                val reading = assertNotNull(TideCode.decode(img), "h=$height angle=$angle id=$id")
                assertEquals(id, reading.id)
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
    fun should_readNothing_from_aBlankOrDottedImage() {
        assertNull(TideCode.decode(TideGray(300, 120, ByteArray(300 * 120) { 200.toByte() })))
        val layout = TideCode.encode(42L)
        // The rings without the dots: no code.
        val ringsOnly = layout.copy(dots = layout.dots.take(1))
        assertNull(TideCode.decode(TideRaster.render(ringsOnly, 44.0, 0.0, paper = 236, ink = 38)))
    }
}

/** A tiny supersampled rasteriser for the common tests (the JVM harness draws with Java2D instead). */
internal object TideRaster {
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
        for (d in layout.dots) if (hypot(x - d.x, y - d.y) <= d.diameter / 2) return true
        for (r in layout.rings) {
            val dist = hypot(x - r.x, y - r.y)
            if (dist <= r.dotDiameter / 2) return true
            if (dist <= r.outerDiameter / 2 && dist >= r.outerDiameter / 2 - r.stroke) return true
        }
        return false
    }
}
