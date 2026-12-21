package com.gpo.yoin.shared.tidecode

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The JVM test bench for the 潮汐码: draws the bottom of a share card with Java2D (anti-aliased, like a Canvas
 * export) and degrades it the way a shared image is degraded. Test-only.
 */
internal object TideLab {
    init {
        System.setProperty("java.awt.headless", "true")
    }

    enum class Background { Plain, Dark, Busy, DotGrid }

    /** Where the last [card] put the code's top-left corner (card px; the code is 44 px tall unless asked). */
    var codeOrigin = 0.0 to 0.0
        private set

    /**
     * Physical damage over the code (card px, code 44 px tall at [codeOrigin]): a paper-coloured scratch across it,
     * a soft glare patch over a quarter of it, or an ink blot over a few slots.
     */
    enum class Damage { Scratch, Glare, Blot }

    fun damage(src: BufferedImage, kind: Damage, paper: Color, ink: Color, rnd: Random): BufferedImage {
        val img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.drawImage(src, 0, 0, null)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val (x0, y0) = codeOrigin
        when (kind) {
            Damage.Scratch -> {
                g.color = paper
                g.stroke = BasicStroke(2.5f)
                val ya = y0 + 6 + rnd.nextDouble() * 32
                val yb = y0 + 6 + rnd.nextDouble() * 32
                g.draw(java.awt.geom.Line2D.Double(x0 + 10, ya, x0 + 170, yb))
            }
            Damage.Glare -> {
                val cx = x0 + 30 + rnd.nextDouble() * 110
                val cy = y0 + 22
                for (k in 12 downTo 1) {
                    g.color = Color(255, 255, 255, 22)
                    val r = 3.0 * k
                    g.fill(Ellipse2D.Double(cx - r, cy - r * 0.7, 2 * r, 1.4 * r))
                }
            }
            Damage.Blot -> {
                g.color = ink
                val cx = x0 + 25 + rnd.nextDouble() * 120
                val cy = y0 + 8 + rnd.nextDouble() * 28
                g.fill(Ellipse2D.Double(cx - 9, cy - 7, 18.0, 14.0))
            }
        }
        g.dispose()
        return img
    }

    /** The 1000 px card's bottom strip: title, artist, a lyric line, then mark + "Yoin" + code + sign. */
    fun card(id: Long, bg: Background, rnd: Random, codeHeight: Double = 44.0, withCode: Boolean = true, layout: TideCodeLayout? = null): BufferedImage {
        val w = 1000
        val h = 260
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val ink: Color
        when (bg) {
            Background.Plain -> {
                g.color = Color(0xD6, 0xB4, 0xFC) // the PDF's lilac card
                g.fillRect(0, 0, w, h)
                ink = Color(0x2A, 0x1B, 0x4A)
            }
            Background.Dark -> {
                g.color = Color(0x1E, 0x22, 0x30)
                g.fillRect(0, 0, w, h)
                ink = Color(0xF2, 0xEE, 0xE6)
            }
            Background.Busy -> {
                busy(g, w, h, rnd)
                ink = Color(0x24, 0x1C, 0x30)
            }
            Background.DotGrid -> {
                g.color = Color(0xE8, 0xF4, 0xFA)
                g.fillRect(0, 0, w, h)
                ink = Color(0x23, 0x2B, 0x38)
            }
        }
        g.color = ink
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 40)
        g.drawString("Heart to Heart", 48, 62)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 28)
        g.drawString("Miley", 48, 104)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 30)
        g.drawString("Lyricist   Aaron Shadrow / Jasper Harris   C,XOXO 0:03", 48, 150)

        // The foot row: mark (44 px), "Yoin", 13 px, the code, the sign on the right.
        val rowTop = 182.0
        val markSize = 44.0
        drawMark(g, 48.0, rowTop, markSize, ink)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 34)
        g.drawString("Yoin", 100, (rowTop + 34).toInt())
        val wordEnd = 100 + g.fontMetrics.stringWidth("Yoin")
        val codeX = wordEnd + 13.0
        val codeY = rowTop + (markSize - codeHeight) / 2
        codeOrigin = codeX to codeY
        if (bg == Background.DotGrid) dotGrid(g, w, h, codeX, codeY, codeHeight)
        if (withCode) drawCode(g, layout ?: TideCode.encode(id, TideFormat.V1), codeX, codeY, codeHeight / TideCode.HEIGHT, ink)
        g.color = ink
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 22)
        g.drawString("Written December 7, 2026", 690, (rowTop + 30).toInt())
        g.dispose()
        return img
    }

    fun drawCode(g: Graphics2D, layout: TideCodeLayout, x0: Double, y0: Double, s: Double, ink: Color) {
        g.color = ink
        for (d in layout.dots) {
            g.fill(Ellipse2D.Double(x0 + (d.x - d.diameter / 2) * s, y0 + (d.y - d.diameter / 2) * s, d.diameter * s, d.diameter * s))
        }
        for (r in layout.rings) {
            val ro = r.outerDiameter / 2 * s
            val ri = (r.outerDiameter / 2 - r.stroke) * s
            val cx = x0 + r.x * s
            val cy = y0 + r.y * s
            val ring = Area(Ellipse2D.Double(cx - ro, cy - ro, 2 * ro, 2 * ro))
            ring.subtract(Area(Ellipse2D.Double(cx - ri, cy - ri, 2 * ri, 2 * ri)))
            g.fill(ring)
            val rd = r.dotDiameter / 2 * s
            g.fill(Ellipse2D.Double(cx - rd, cy - rd, 2 * rd, 2 * rd))
        }
    }

    /** A four-petal stand-in for the app mark (it has holes and curves, like the real one). */
    private fun drawMark(g: Graphics2D, x: Double, y: Double, size: Double, ink: Color) {
        val old = g.transform
        g.color = ink
        g.stroke = BasicStroke((size * 0.07).toFloat())
        val cx = x + size / 2
        val cy = y + size / 2
        for (k in 0 until 4) {
            val t = AffineTransform(old)
            t.rotate(k * PI / 2 + PI / 4, cx, cy)
            g.transform = t
            g.draw(Ellipse2D.Double(cx - size * 0.13, cy - size * 0.48, size * 0.26, size * 0.44))
        }
        g.transform = old
    }

    /** Six cover looks, made once (the soft blobs take a wide blur); a card picks one and adds its own shapes. */
    private val covers = HashMap<Int, BufferedImage>()

    /** A blurred-cover look: big soft colour blobs, grain and a few hard shapes. */
    private fun busy(g: Graphics2D, w: Int, h: Int, rnd: Random) {
        val cover = covers.getOrPut(rnd.nextInt(6)) { softCover(w, h, Random(covers.size + 17)) }
        g.drawImage(cover, 0, 0, null)
        // A few crisp light shapes (cover art edges), kept light so the ink stays ≥ 4.5:1.
        repeat(6) {
            g.color = Color(225 + rnd.nextInt(30), 215 + rnd.nextInt(40), 200 + rnd.nextInt(55))
            g.fillRect(rnd.nextInt(w), rnd.nextInt(h), 20 + rnd.nextInt(120), 3 + rnd.nextInt(10))
        }
    }

    private fun softCover(w: Int, h: Int, rnd: Random): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val bg = img.createGraphics()
        bg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        bg.color = Color(200 + rnd.nextInt(40), 170 + rnd.nextInt(60), 150 + rnd.nextInt(80))
        bg.fillRect(0, 0, w, h)
        repeat(26) {
            bg.color = Color(150 + rnd.nextInt(100), 130 + rnd.nextInt(120), 130 + rnd.nextInt(120))
            val r = 30 + rnd.nextInt(140)
            bg.fill(Ellipse2D.Double(rnd.nextDouble() * w - r, rnd.nextDouble() * h - r, 2.0 * r, 1.4 * r))
        }
        bg.dispose()
        val soft = blur(img, 9.0)
        val px = IntArray(w * h)
        soft.getRGB(0, 0, w, h, px, 0, w)
        for (i in px.indices) {
            val n = (rnd.nextDouble() - 0.5) * 22
            px[i] = rgb(r(px[i]) + n, gC(px[i]) + n, b(px[i]) + n)
        }
        soft.setRGB(0, 0, w, h, px, 0, w)
        return soft
    }

    /** The 点阵手账卡 background: grey dot grid, skipped within 10 px of the code (the PDF's quiet zone). */
    private fun dotGrid(g: Graphics2D, w: Int, h: Int, codeX: Double, codeY: Double, codeHeight: Double) {
        val s = codeHeight / TideCode.HEIGHT
        val qx0 = codeX - 10
        val qx1 = codeX + TideCode.WIDTH * s + 10
        val qy0 = codeY - 10
        val qy1 = codeY + codeHeight + 10
        g.color = Color(0xA8, 0xB6, 0xC2)
        var y = 10.0
        while (y < h) {
            var x = 10.0
            while (x < w) {
                if (!(x in qx0..qx1 && y in qy0..qy1)) g.fill(Ellipse2D.Double(x - 2.2, y - 2.2, 4.4, 4.4))
                x += 22.0
            }
            y += 22.0
        }
    }

    // ── degradations ────────────────────────────────────────────────────────────────────────────────

    fun blur(src: BufferedImage, sigma: Double): BufferedImage {
        if (sigma <= 0) return src
        val radius = ceil(3 * sigma).toInt()
        val k = DoubleArray(2 * radius + 1) { exp(-((it - radius) * (it - radius)) / (2 * sigma * sigma)) }
        val sum = k.sum()
        for (i in k.indices) k[i] /= sum
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getRGB(0, 0, w, h, px, 0, w)
        val tr = DoubleArray(w * h)
        val tg = DoubleArray(w * h)
        val tb = DoubleArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var ar = 0.0
                var ag = 0.0
                var ab = 0.0
                for (j in -radius..radius) {
                    val p = px[y * w + (x + j).coerceIn(0, w - 1)]
                    val kv = k[j + radius]
                    ar += kv * r(p)
                    ag += kv * gC(p)
                    ab += kv * b(p)
                }
                tr[y * w + x] = ar
                tg[y * w + x] = ag
                tb[y * w + x] = ab
            }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var ar = 0.0
                var ag = 0.0
                var ab = 0.0
                for (j in -radius..radius) {
                    val q = (y + j).coerceIn(0, h - 1) * w + x
                    val kv = k[j + radius]
                    ar += kv * tr[q]
                    ag += kv * tg[q]
                    ab += kv * tb[q]
                }
                out[y * w + x] = rgb(ar, ag, ab)
            }
        }
        return image(w, h, out)
    }

    /** Area-averaging resize (a good scaler; also what most screenshot downsizing amounts to). */
    fun resizeArea(src: BufferedImage, factor: Double): BufferedImage {
        val w = src.width
        val h = src.height
        val nw = max(1, (w * factor).roundToInt())
        val nh = max(1, (h * factor).roundToInt())
        if (factor >= 1.0) return resizeBilinear(src, factor)
        val px = IntArray(w * h)
        src.getRGB(0, 0, w, h, px, 0, w)
        val out = IntArray(nw * nh)
        val sx = w.toDouble() / nw
        val sy = h.toDouble() / nh
        for (y in 0 until nh) {
            val y0 = y * sy
            val y1 = (y + 1) * sy
            for (x in 0 until nw) {
                val x0 = x * sx
                val x1 = (x + 1) * sx
                var ar = 0.0
                var ag = 0.0
                var ab = 0.0
                var aw = 0.0
                var yy = floor(y0).toInt()
                while (yy < y1 && yy < h) {
                    val wy = min(y1, yy + 1.0) - max(y0, yy.toDouble())
                    var xx = floor(x0).toInt()
                    while (xx < x1 && xx < w) {
                        val wx = min(x1, xx + 1.0) - max(x0, xx.toDouble())
                        val p = px[yy * w + xx]
                        val wt = wx * wy
                        ar += wt * r(p)
                        ag += wt * gC(p)
                        ab += wt * b(p)
                        aw += wt
                        xx++
                    }
                    yy++
                }
                out[y * nw + x] = rgb(ar / aw, ag / aw, ab / aw)
            }
        }
        return image(nw, nh, out)
    }

    /** Plain bilinear resize with no prefilter (what a quick in-app re-share often does; aliases when shrinking). */
    fun resizeBilinear(src: BufferedImage, factor: Double): BufferedImage {
        val nw = max(1, (src.width * factor).roundToInt())
        val nh = max(1, (src.height * factor).roundToInt())
        val inv = doubleArrayOf(src.width.toDouble() / nw, 0.0, 0.0, 0.0, src.height.toDouble() / nh, 0.0, 0.0, 0.0)
        return warp(src, nw, nh, inv, fill = null)
    }

    /**
     * Resamples [src] into a [w]×[h] image through the inverse map [inv] (output pixel → source pixel, a homography
     * with h22 = 1), bilinear; outside the source → [fill] (or the nearest edge).
     */
    fun warp(src: BufferedImage, w: Int, h: Int, inv: DoubleArray, fill: Color?): BufferedImage {
        val sw = src.width
        val sh = src.height
        val px = IntArray(sw * sh)
        src.getRGB(0, 0, sw, sh, px, 0, sw)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val ox = x + 0.5
                val oy = y + 0.5
                val d = inv[6] * ox + inv[7] * oy + 1.0
                val sx = (inv[0] * ox + inv[1] * oy + inv[2]) / d - 0.5
                val sy = (inv[3] * ox + inv[4] * oy + inv[5]) / d - 0.5
                if (fill != null && (sx < -0.5 || sy < -0.5 || sx > sw - 0.5 || sy > sh - 0.5)) {
                    out[y * w + x] = fill.rgb
                    continue
                }
                val cx = sx.coerceIn(0.0, sw - 1.0)
                val cy = sy.coerceIn(0.0, sh - 1.0)
                val x0 = min(cx.toInt(), sw - 2).coerceAtLeast(0)
                val y0 = min(cy.toInt(), sh - 2).coerceAtLeast(0)
                val ax = (cx - x0).coerceIn(0.0, 1.0)
                val ay = (cy - y0).coerceIn(0.0, 1.0)
                val p00 = px[y0 * sw + x0]
                val p10 = px[y0 * sw + min(x0 + 1, sw - 1)]
                val p01 = px[min(y0 + 1, sh - 1) * sw + x0]
                val p11 = px[min(y0 + 1, sh - 1) * sw + min(x0 + 1, sw - 1)]
                fun ch(f: (Int) -> Int) = (f(p00) * (1 - ax) + f(p10) * ax) * (1 - ay) + (f(p01) * (1 - ax) + f(p11) * ax) * ay
                out[y * w + x] = rgb(ch(::r), ch(::gC), ch(::b))
            }
        }
        return image(w, h, out)
    }

    /** Rotates by [degrees] about the centre and tilts: the far (right) edge shrinks to (1 − [keystone]) height. */
    fun tilt(src: BufferedImage, degrees: Double, keystone: Double, fill: Color): BufferedImage {
        val w = src.width
        val h = src.height
        // Forward map: source corners → destination corners, then invert by solving the homography.
        val a = degrees * PI / 180
        val cx = w / 2.0
        val cy = h / 2.0
        val srcPts = listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(w.toDouble(), 0.0), doubleArrayOf(w.toDouble(), h.toDouble()), doubleArrayOf(0.0, h.toDouble()))
        val dstPts = srcPts.map { p ->
            val shrink = 1 - keystone * (p[0] / w)
            val x = p[0] * (1 - keystone * 0.3)
            val y = cy + (p[1] - cy) * shrink
            val rx = cx + (x - cx) * cos(a) - (y - cy) * sin(a)
            val ry = cy + (x - cx) * sin(a) + (y - cy) * cos(a)
            doubleArrayOf(rx, ry)
        }
        return warp(src, w, h, homography4(dstPts, srcPts), fill)
    }

    /** The homography (h22 = 1) taking the 4 points [from] to [to]. */
    private fun homography4(from: List<DoubleArray>, to: List<DoubleArray>): DoubleArray {
        val a = Array(8) { DoubleArray(8) }
        val rhs = DoubleArray(8)
        for (i in 0 until 4) {
            val u = from[i][0]
            val v = from[i][1]
            val x = to[i][0]
            val y = to[i][1]
            a[2 * i] = doubleArrayOf(u, v, 1.0, 0.0, 0.0, 0.0, -u * x, -v * x)
            rhs[2 * i] = x
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, u, v, 1.0, -u * y, -v * y)
            rhs[2 * i + 1] = y
        }
        return TideTransform.solve(a, rhs)!!
    }

    fun jpeg(src: BufferedImage, quality: Int): BufferedImage {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val bytes = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(bytes).use { out ->
            writer.output = out
            val p = writer.defaultWriteParam
            p.compressionMode = ImageWriteParam.MODE_EXPLICIT
            p.compressionQuality = quality / 100f
            writer.write(null, IIOImage(src, null, null), p)
        }
        writer.dispose()
        return ImageIO.read(ByteArrayInputStream(bytes.toByteArray()))
    }

    fun noise(src: BufferedImage, sigma: Double, rnd: Random): BufferedImage = map(src) { v -> v + sigma * gaussian(rnd) }

    /** v' = 255·((v/255 − 0.5)·contrast + 0.5 + brightness/255)^gamma-ish. */
    fun tone(src: BufferedImage, contrast: Double, brightness: Double, gamma: Double = 1.0): BufferedImage = map(src) { v ->
        val c = ((v / 255.0 - 0.5) * contrast + 0.5 + brightness / 255.0).coerceIn(0.0, 1.0)
        255 * c.pow(gamma)
    }

    fun gray(src: BufferedImage): TideGray {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getRGB(0, 0, w, h, px, 0, w)
        val out = ByteArray(w * h) { i ->
            val p = px[i]
            (0.299 * r(p) + 0.587 * gC(p) + 0.114 * b(p)).roundToInt().coerceIn(0, 255).toByte()
        }
        return TideGray(w, h, out)
    }

    private fun map(src: BufferedImage, f: (Double) -> Double): BufferedImage {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getRGB(0, 0, w, h, px, 0, w)
        for (i in px.indices) px[i] = rgb(f(r(px[i]).toDouble()), f(gC(px[i]).toDouble()), f(b(px[i]).toDouble()))
        return image(w, h, px)
    }

    private fun gaussian(rnd: Random): Double {
        val u = rnd.nextDouble().coerceAtLeast(1e-12)
        val v = rnd.nextDouble()
        return sqrt(-2 * kotlin.math.ln(u)) * cos(2 * PI * v)
    }

    private fun image(w: Int, h: Int, px: IntArray): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, w, h, px, 0, w)
        return img
    }

    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun gC(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF
    private fun rgb(r: Double, g: Double, b: Double): Int {
        val ri = r.roundToInt().coerceIn(0, 255)
        val gi = g.roundToInt().coerceIn(0, 255)
        val bi = b.roundToInt().coerceIn(0, 255)
        return (ri shl 16) or (gi shl 8) or bi
    }
}
