package com.gpo.yoin.shared.tidecode

import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The reader fixes from the real-image test (docs/tidecode-prototype.md, "Real-image test"):
 *  - a card full of text has dozens of ring-like letter counters; the code's own rings must still get tried;
 *  - with more ring pairs tried, a candidate whose gaps (between the slots) are inked is turned away before RS.
 */
class TideReaderRobustnessTest {

    private val paper = Color(0xE6, 0xEC, 0xF4)
    private val ink = Color(0x1E, 0x2A, 0x44)

    /**
     * A strip with [decoys] ring pairs like the code's (no dots; drawn 1.5× larger, so they read as crisp ◎ with their
     * centre dots, as letter counters in big text do) above a code [codeHeight] px tall.
     */
    private fun strip(id: Long, codeHeight: Double, decoys: Int, gapInk: Boolean = false): BufferedImage {
        val img = BufferedImage(1000, 260, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = paper
        g.fillRect(0, 0, img.width, img.height)
        val s = codeHeight / TideCode.HEIGHT
        val ringsOnly = TideCode.encode(0L, TideFormat.V1).copy(dots = emptyList())
        // Decoys first in scan order (above the code), each pair far enough from the next not to pair across.
        for (k in 0 until decoys) {
            val x = 20.0 + (k % 12) * 80.0 - TideCode.RING_UPPER_X * 1.5 * s
            val y = 10.0 + (k / 12) * 50.0
            TideLab.drawCode(g, ringsOnly, x, y, 1.5 * s, ink)
        }
        val x0 = 300.0
        val y0 = 200.0
        TideLab.drawCode(g, TideCode.encode(id, TideFormat.V1), x0, y0, s, ink)
        if (gapInk) {
            // Ink in the code's gaps: what a code printed over small text or a texture looks like.
            g.color = ink
            val rnd = Random(id)
            repeat(1500) {
                val dx = 14 + rnd.nextDouble() * 156
                val dy = 1 + rnd.nextDouble() * 42
                g.fill(Ellipse2D.Double(x0 + (dx - 1.5) * s, y0 + (dy - 1.5) * s, 3.0 * s, 3.0 * s))
            }
        }
        g.dispose()
        return img
    }

    private fun readTraced(img: BufferedImage, options: TideReadOptions = TideReadOptions.STILL): Pair<TideCodeReading?, List<String>> {
        val lines = ArrayList<String>()
        TideReader.trace = { lines += it }
        try {
            return TideReader(TideLab.gray(img), options).read() to lines
        } finally {
            TideReader.trace = null
        }
    }

    @Test
    fun should_findTheCodesRings_when_dozensOfLookalikeRingPairsComeFirst() {
        val rnd = Random(146)
        repeat(3) {
            val id = rnd.nextLong(TideCode.MAX_ID + 1)
            val (reading, trace) = readTraced(strip(id, codeHeight = 20.0, decoys = 30))
            assertEquals(id, assertNotNull(reading, "id $id").id)
            // The fix is what read it: more than the 12 pairs the reader used to try came before the code's own.
            val rank = trace.last { it.startsWith("found pair") }.substringAfter("rank=").substringBefore(' ').toInt()
            assertTrue(rank >= 12, "found at rank $rank")
        }
    }

    @Test
    fun should_rejectACandidate_whoseGapsAreInked() {
        val id = 0x2468ACE135L
        // The same code reads without the clutter…
        assertEquals(id, TideCode.decode(TideLab.gray(strip(id, codeHeight = 44.0, decoys = 0)))?.id)
        // …and is refused with ink between its slots, before RS is asked (the v1 pass's candidates: the inked gaps
        // also offer v2 mark candidates, which RS turns away).
        val inked = strip(id, codeHeight = 44.0, decoys = 0, gapInk = true)
        assertNull(TideCode.decode(TideLab.gray(inked)))
        val (reading, trace) = readTraced(inked, TideReadOptions(minCodePx = 14.0, v1 = true, v2 = false))
        assertNull(reading)
        val gaps = trace.filter { it.trimStart().startsWith("gapInk=") }.map { it.substringAfter('=').toDouble() }
        assertTrue(gaps.isNotEmpty() && gaps.all { it > 0.4 }, "gap ink $gaps")
        assertTrue(trace.none { it.trimStart().startsWith("bits=") }, "a candidate reached RS")
    }
}
