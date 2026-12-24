package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Covers printed with white or black bars: Focus finds the picture inside them, and leaves every other cover alone. */
class FocusCoverMatteTest {
    private val size = 600

    /** Drawn art through a real JPEG (quality [q]; null: as drawn). */
    private fun cover(q: Float? = 0.8f, draw: Graphics2D.() -> Unit): IntArray {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            draw()
            dispose()
        }
        val out = if (q == null) {
            img
        } else {
            val bytes = ByteArrayOutputStream()
            val writer = ImageIO.getImageWritersByFormatName("jpg").next()
            writer.output = ImageIO.createImageOutputStream(bytes)
            val param = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = q
            }
            writer.write(null, IIOImage(img, null, null), param)
            writer.dispose()
            ImageIO.read(ByteArrayInputStream(bytes.toByteArray()))
        }
        return IntArray(size * size) { out.getRGB(it % size, it / size) or (0xFF shl 24) }
    }

    private fun Graphics2D.sheet(c: Color) {
        color = c
        fillRect(0, 0, size, size)
    }

    /** A harbour at dusk: a gradient, a pale moon, dark hills. */
    private fun Graphics2D.picture(x: Double, y: Double, w: Double, h: Double) {
        clip = java.awt.geom.Rectangle2D.Double(x, y, w, h)
        paint = GradientPaint(x.toFloat(), y.toFloat(), Color(214, 92, 60), x.toFloat(), (y + h).toFloat(), Color(40, 52, 110))
        fill(java.awt.geom.Rectangle2D.Double(x, y, w, h))
        color = Color(250, 244, 232)
        fill(java.awt.geom.Ellipse2D.Double(x + w * .55, y + h * .2, w * .16, w * .16))
        color = Color(28, 34, 60)
        fill(java.awt.geom.Ellipse2D.Double(x + w * .05, y + h * .75, w * .7, h * .5))
        clip = null
    }

    private fun framed(bar: Color, l: Double, t: Double, r: Double, b: Double, q: Float? = 0.8f) = cover(q) {
        sheet(bar)
        picture(l * size, t * size, (1 - l - r) * size, (1 - t - b) * size)
    }

    private fun read(px: IntArray) = focusCoverMatte(px, size, size)

    private fun assertBars(m: FocusCoverMatte, l: Double, t: Double, r: Double, b: Double) {
        // never short of the bar (a sliver of white), at most a few pixels into the picture
        for ((got, want) in listOf(m.left to l, m.top to t, m.right to r, m.bottom to b)) {
            if (want == 0.0) assertEquals("$m", 0f, got, 0f) else assertTrue("$m: $got for $want", got >= want && got <= want + 0.018)
        }
    }

    @Test
    fun should_findThinWhiteBars_onAllFourSides() {
        for (q in listOf(null, 0.95f, 0.8f, 0.6f)) {
            val m = read(framed(Color.WHITE, .02, .02, .02, .02, q))
            assertBars(m, .02, .02, .02, .02)
            assertTrue("$m", !m.wide)
        }
    }

    @Test
    fun should_findWideBars_andStandInsideThem() {
        val m = read(framed(Color.WHITE, .12, .12, .12, .12))
        assertBars(m, .12, .12, .12, .12)
        assertTrue("$m", m.wide)
        assertArrayEquals(m.picture, m.window, 0f)
    }

    @Test
    fun should_findBlackBars_aboveAndBelow() {
        for (depth in listOf(.03, .125, .22)) assertBars(read(framed(Color.BLACK, .0, depth, .0, depth)), .0, depth, .0, depth)
    }

    @Test
    fun should_findWhiteBars_atTheSidesOnly() {
        for (depth in listOf(.03, .15, .25)) assertBars(read(framed(Color(250, 249, 246), depth, .0, depth, .0)), depth, .0, depth, .0)
    }

    @Test
    fun should_takeUnevenBars_whenRoughlyAlikeOrAWholeFrame() {
        assertBars(read(framed(Color.WHITE, .10, .0, .12, .0)), .10, .0, .12, .0)
        // an instant print: its foot is deeper
        assertBars(read(framed(Color.WHITE, .05, .05, .05, .16)), .05, .05, .05, .16)
    }

    private fun softened(sharp: IntArray) = IntArray(size * size) { i ->
        val x = i % size
        val y = i / size
        fun ch(s: Int): Int {
            var sum = 0
            for (dy in -1..1) for (dx in -1..1) sum += sharp[(y + dy).coerceIn(0, size - 1) * size + (x + dx).coerceIn(0, size - 1)] shr s and 0xFF
            return sum / 9
        }
        (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    @Test
    fun should_takeASoftEdgeWithTheBar() {
        // the picture's edge lands between pixels and is blurred over two of them
        val soft = softened(framed(Color.WHITE, .0407, .0407, .0407, .0407, null))
        assertBars(read(soft), .0407, .0407, .0407, .0407)
    }

    @Test
    fun should_leaveNoTraceOfTheBar_when_theCoverWasScaledUp() {
        // (a small cover with a soft edge on a tablet's stage: past the first step the edge still held a tint of white)
        val n = 1600
        val small = softened(framed(Color.WHITE, .14, .0, .14, .0, null))
        val big = bilinearResample(small, size, size, 0f, 0f, size.toFloat(), size.toFloat(), n, n)
        val m = focusCoverMatte(big, n, n)
        val x = (m.left * n).toInt()
        for (y in listOf(n / 8, n / 3)) {
            for (s in listOf(16, 8, 0)) {
                assertEquals("row $y", (big[y * n + x + 6] shr s and 0xFF).toFloat(), (big[y * n + x] shr s and 0xFF).toFloat(), 4f)
            }
        }
    }

    private fun assertLeftAlone(name: String, px: IntArray) = assertEquals(name, FocusCoverMatte.None, read(px))

    @Test
    fun should_leaveACoverAlone_when_nothingFramesIt() {
        assertLeftAlone("borderless", cover { picture(.0, .0, 600.0, 600.0) })
        assertLeftAlone("solid white", cover { sheet(Color.WHITE) })
        assertLeftAlone("solid black", cover { sheet(Color.BLACK) })
        assertLeftAlone("one light side", framed(Color.WHITE, .12, .0, .0, .0))
        assertLeftAlone("one light top", framed(Color.WHITE, .0, .15, .0, .0))
        assertLeftAlone("sides that differ", framed(Color.WHITE, .08, .0, .24, .0))
        assertLeftAlone(
            "white over, black under",
            cover {
                sheet(Color.WHITE)
                color = Color.BLACK
                fillRect(0, 500, 600, 100)
                picture(.0, 100.0, 600.0, 400.0)
            },
        )
        assertLeftAlone("a coloured frame is the design", framed(Color(196, 30, 40), .08, .08, .08, .08))
    }

    @Test
    fun should_leaveACoverAlone_when_itsPaperIsTheBarsColour() {
        assertLeftAlone(
            "a drawing on white",
            cover {
                sheet(Color.WHITE)
                color = Color(200, 40, 40)
                fillOval(180, 180, 240, 240)
                color = Color.BLACK
                fillRect(80, 60, 300, 26)
            },
        )
        assertLeftAlone(
            "a white sheet with a ruled line",
            cover {
                sheet(Color.WHITE)
                color = Color.BLACK
                stroke = java.awt.BasicStroke(4f)
                drawRect(36, 36, 528, 528)
                fillOval(260, 260, 80, 80)
            },
        )
        assertLeftAlone(
            "words across black",
            cover {
                sheet(Color.BLACK)
                color = Color(230, 200, 60)
                fillRect(40, 270, 520, 60)
            },
        )
        // a square plate in the middle of a white cover: the white is the design
        assertLeftAlone("a plate on white", framed(Color.WHITE, .25, .25, .25, .25))
        assertLeftAlone(
            "a light vignette",
            cover {
                paint = java.awt.RadialGradientPaint(300f, 300f, 420f, floatArrayOf(0f, .75f, 1f), arrayOf(Color(60, 90, 140), Color(230, 232, 236), Color.WHITE))
                fillRect(0, 0, size, size)
            },
        )
    }

    @Test
    fun should_readThePictureOnly_when_thePaletteIsTaken() {
        fun inked(px: IntArray, m: FocusCoverMatte): FocusInkPalette {
            val w = m.window
            val x = (w[0] * size).toInt()
            val y = (w[1] * size).toInt()
            val n = (w[2] * size).toInt()
            return focusCoverInk(FocusInkSource.from(IntArray(n * n) { px[(y + it / n) * size + x + it % n] }, n, n)!!)
        }
        val bare = inked(cover { picture(.0, .0, 600.0, 600.0) }, FocusCoverMatte.None)
        val bars = framed(Color.WHITE, .12, .12, .12, .12)
        val read = inked(bars, read(bars))
        val naive = inked(bars, FocusCoverMatte.None)
        fun far(a: Rgb, b: Rgb) = (0..2).sumOf { kotlin.math.abs(a[it] - b[it]) }
        assertTrue("paper ${far(bare.paper, read.paper)}", far(bare.paper, read.paper) < 0.12)
        assertTrue("(the white used to be the paper: ${far(bare.paper, naive.paper)})", far(bare.paper, naive.paper) > 0.5)
    }

    @Test
    fun should_paintTheBarsOver_when_theBlurredCopiesAreMade() {
        val px = framed(Color.WHITE, .12, .03, .12, .03)
        val m = read(px)
        val filled = focusMatteFilled(px, size, size, m)
        val rim = (0 until size).flatMap { listOf(it, (size - 1) * size + it, it * size, it * size + size - 1) }
        assertTrue(rim.none { i -> listOf(16, 8, 0).all { filled[i] shr it and 0xFF > 225 } })
        assertEquals(px[300 * size + 300], filled[300 * size + 300])
    }

    @Test
    fun should_keepAPlainCoverExactlyAsItWas() {
        for (k in listOf(0f, .37f, 1f)) {
            assertArrayEquals(floatArrayOf(0f, 0f, 1f, 1f, 0f, 0f, 1f, 1f), focusMatteSampling(FocusCoverMatte.None, FloatArray(4), k), 0f)
        }
        val rect = floatArrayOf(0f, 20f, 400f, 400f)
        assertSame(rect, focusMatteRect(rect, FloatArray(4), 1f))
        val layout = FocusInkLayout.phone(411f, 914f)
        assertSame(layout, layout.withMatte(FloatArray(4), 1f, .4f))
    }

    /** Where the screen shows the cover's point ([u], [v]), for the rect and the sampling of one frame. */
    private fun onScreen(u: Float, v: Float, m: FocusCoverMatte, inset: FloatArray, k: Float): Pair<Float, Float> {
        val r = focusMatteRect(floatArrayOf(0f, 0f, 400f, 400f), inset, k)
        val s = focusMatteSampling(m, inset, k)
        return r[0] + (u - s[0]) / s[2] * r[2] to r[1] + (v - s[1]) / s[3] * r[3]
    }

    @Test
    fun should_easeTheBarsOff_withoutMovingThePictureUnderThem_when_theyAreWide() {
        val m = FocusCoverMatte(.12f, 0f, .14f, 0f)
        for (step in 0..20) {
            val k = step / 20f
            val (x, y) = onScreen(.4f, .7f, m, m.inset, k)
            assertEquals(160f, x, 0.01f)
            assertEquals(280f, y, 0.01f)
        }
        // settled: nothing of the bars is left on the sheet, nor within the sampling's reach
        val s = focusMatteSampling(m, m.inset, 1f)
        assertArrayEquals(floatArrayOf(.12f, 0f, .74f, 1f, .12f, 0f, .86f, 1f), s, 1e-5f)
    }

    @Test
    fun should_growThePictureSmoothlyAndEvenly_when_theBarsAreThin() {
        val m = FocusCoverMatte(.05f, .02f, .05f, .02f)
        var last = onScreen(.8f, .2f, m, m.inset, 0f)
        assertEquals(320f, last.first, 0.01f)
        for (step in 1..50) {
            val s = focusMatteSampling(m, m.inset, step / 50f)
            assertEquals("undistorted", s[2], s[3], 1e-5f)
            val now = onScreen(.8f, .2f, m, m.inset, step / 50f)
            assertTrue(kotlin.math.hypot(now.first - last.first, now.second - last.second) < 1.2f)
            last = now
        }
        val s = focusMatteSampling(m, m.inset, 1f)
        assertTrue(s[0] >= .05f && s[1] >= .02f && s[0] + s[2] <= .95001f && s[1] + s[3] <= .98001f)
    }

    @Test
    fun should_holdBothCoversInPlace_when_aBorderedOneGivesWayToAPlainOne() {
        val m = FocusCoverMatte(0f, .15f, 0f, .15f)
        for (step in 0..10) {
            val gliding = m.inset.map { it * (1 - step / 10f) }.toFloatArray()
            for (c in listOf(m, FocusCoverMatte.None)) {
                val (x, y) = onScreen(.5f, .3f, c, gliding, 1f)
                assertEquals(200f, x, 0.01f)
                assertEquals(120f, y, 0.01f)
            }
            // the leaving one never shows its bars again, though the rect opens past them
            assertArrayEquals(floatArrayOf(0f, .15f, 1f, .85f), focusMatteSampling(m, gliding, 1f).copyOfRange(4, 8), 1e-5f)
        }
    }

    @Test
    fun should_dissolveTheSidesThatDrewIn_andOnlyThose() {
        val phone = FocusInkLayout.phone(411f, 914f)
        val m = FocusCoverMatte(.12f, 0f, .12f, 0f)
        val lay = phone.withMatte(m.inset, 1f, .4f)
        assertArrayEquals(floatArrayOf(.4f, 0f, .4f, 1f), lay.edges, 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 0f), lay.far, 0f)
        // and they come up with the melt, from nothing
        assertTrue(phone.withMatte(m.inset, .01f, .4f).edges[0] < .02f)
    }
}
