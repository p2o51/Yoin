package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.tidecode.TideLab.Background
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The 潮汐码 degradation bench (YOI-146 step 1). The smoke test always runs (a few payloads per condition, asserts
 * the share chain reads and nothing reads wrong). The full matrix runs only with
 * `./gradlew :shared:jvmTest --tests '*TideCodeHarnessTest*' -Pyoin.tidecodeReport=<dir>` and writes
 * results.md + sheets there.
 */
class TideCodeHarnessTest {

    private class Condition(
        val name: String,
        val bg: Background = Background.Plain,
        /** Total scale from the 1000 px card to the decoded image (for the code's final height). */
        val scale: Double = 1.0,
        val codeHeight: Double = 44.0,
        val degrade: (BufferedImage, Random) -> BufferedImage = { img, _ -> img },
    )

    private class Row(val c: Condition, val trials: Int, val ok: Int, val wrong: Int, val fixes: Int, val ms: Double)

    private val lilac = Color(0xD6, 0xB4, 0xFC)
    private val ink = Color(0x2A, 0x1B, 0x4A)

    /** 1000 px card → 1080 px phone screenshot (JPEG 90) → re-shared at 50 % (JPEG 75): code ≈ 24 px tall. */
    private val shareChain: (BufferedImage, Random) -> BufferedImage = { img, _ ->
        TideLab.jpeg(TideLab.resizeArea(TideLab.jpeg(TideLab.resizeBilinear(img, 1.08), 90), 0.5), 75)
    }

    /** The same, with a careless re-share: bilinear shrink with no prefilter, JPEG 60. */
    private val shareChainHard: (BufferedImage, Random) -> BufferedImage = { img, _ ->
        TideLab.jpeg(TideLab.resizeBilinear(TideLab.jpeg(TideLab.resizeBilinear(img, 1.08), 85), 0.5), 60)
    }

    private fun conditions(): List<Condition> = listOf(
        Condition("clean (1000 px card, code 44 px)"),
        Condition("Gaussian blur σ 1.0") { i, _ -> TideLab.blur(i, 1.0) },
        Condition("Gaussian blur σ 1.5") { i, _ -> TideLab.blur(i, 1.5) },
        Condition("Gaussian blur σ 2.0") { i, _ -> TideLab.blur(i, 2.0) },
        Condition("Gaussian blur σ 3.0 (past the limit)") { i, _ -> TideLab.blur(i, 3.0) },
        Condition("JPEG q75") { i, _ -> TideLab.jpeg(i, 75) },
        Condition("JPEG q50") { i, _ -> TideLab.jpeg(i, 50) },
        Condition("JPEG q30") { i, _ -> TideLab.jpeg(i, 30) },
        Condition("JPEG q15") { i, _ -> TideLab.jpeg(i, 15) },
        Condition("share chain: ×1.08 screenshot J90 → 50% J75", scale = 0.54, degrade = shareChain),
        Condition("share chain, careless: bilinear 50% J60", scale = 0.54, degrade = shareChainHard),
        Condition("share chain, then re-shared at 50% again (J75)", scale = 0.27) { i, r ->
            TideLab.jpeg(TideLab.resizeArea(shareChain(i, r), 0.5), 75)
        },
        Condition("share chain, light-on-dark card", Background.Dark, 0.54, degrade = shareChain),
        Condition("share chain, busy cover background", Background.Busy, 0.54, degrade = shareChain),
        Condition("share chain, dot-grid card (10 px quiet zone)", Background.DotGrid, 0.54, degrade = shareChain),
        Condition("light-on-dark card, clean", Background.Dark),
        Condition("busy cover background, clean", Background.Busy),
        Condition("rotate 5° + J90") { i, _ -> TideLab.jpeg(TideLab.tilt(i, 5.0, 0.0, lilac), 90) },
        Condition("rotate 15° + J90") { i, _ -> TideLab.jpeg(TideLab.tilt(i, 15.0, 0.0, lilac), 90) },
        Condition("upside down (180°)") { i, _ -> TideLab.tilt(i, 180.0, 0.0, lilac) },
        Condition("tilt: keystone 15% + rotate 4° + blur 0.8 + J85") { i, _ ->
            TideLab.jpeg(TideLab.blur(TideLab.tilt(i, 4.0, 0.15, lilac), 0.8), 85)
        },
        Condition("tilt: keystone 30% + rotate 8° + J85") { i, _ -> TideLab.jpeg(TideLab.tilt(i, 8.0, 0.30, lilac), 85) },
        Condition("noise σ 8 + J85") { i, r -> TideLab.jpeg(TideLab.noise(i, 8.0, r), 85) },
        Condition("noise σ 16 + J85") { i, r -> TideLab.jpeg(TideLab.noise(i, 16.0, r), 85) },
        Condition("low contrast ×0.4 + J85") { i, _ -> TideLab.jpeg(TideLab.tone(i, 0.4, 0.0), 85) },
        Condition("dark: contrast ×0.7, −70 + J85") { i, _ -> TideLab.jpeg(TideLab.tone(i, 0.7, -70.0), 85) },
        Condition("washed out: contrast ×0.6, +70 + J85") { i, _ -> TideLab.jpeg(TideLab.tone(i, 0.6, 70.0), 85) },
        Condition("gamma 2.2 + J85") { i, _ -> TideLab.jpeg(TideLab.tone(i, 1.0, 0.0, 2.2), 85) },
        Condition("damage: paper-coloured scratch across the code + J85") { i, r ->
            TideLab.jpeg(TideLab.damage(i, TideLab.Damage.Scratch, lilac, ink, r), 85)
        },
        Condition("damage: glare patch over a quarter of the code + J85") { i, r ->
            TideLab.jpeg(TideLab.damage(i, TideLab.Damage.Glare, lilac, ink, r), 85)
        },
        Condition("damage: ink blot over a few slots + J85") { i, r ->
            TideLab.jpeg(TideLab.damage(i, TideLab.Damage.Blot, lilac, ink, r), 85)
        },
        Condition("damage: scratch, then the share chain", scale = 0.54) { i, r ->
            shareChain(TideLab.damage(i, TideLab.Damage.Scratch, lilac, ink, r), r)
        },
        Condition("camera-like: tilt 10%, rot 6°, blur 1.2, noise 6, tone, J80") { i, r ->
            TideLab.jpeg(TideLab.tone(TideLab.noise(TideLab.blur(TideLab.tilt(i, 6.0, 0.10, lilac), 1.2), 6.0, r), 0.85, 10.0, 0.9), 80)
        },
    )

    /** Code height in the decoded image, px → area downscale + J80, and a careless bilinear + J60 variant. */
    private fun sizeSweep(): List<Condition> = listOf(12, 14, 16, 18, 20, 22, 24, 28, 32, 40).flatMap { px ->
        val f = px / 44.0
        listOf(
            Condition("size $px px: area shrink + J80", scale = f) { i, _ -> TideLab.jpeg(TideLab.resizeArea(i, f), 80) },
            Condition("size $px px: blur 0.6, bilinear shrink + J60", scale = f) { i, _ ->
                TideLab.jpeg(TideLab.resizeBilinear(TideLab.blur(i, 0.6), f), 60)
            },
        )
    }

    private fun run(c: Condition, trials: Int, seed: Int): Row {
        val rnd = Random(seed)
        var ok = 0
        var wrong = 0
        var fixes = 0
        var nanos = 0L
        repeat(trials) {
            val id = rnd.nextLong(TideCode.MAX_ID + 1)
            val img = c.degrade(TideLab.card(id, c.bg, rnd, c.codeHeight), rnd)
            val gray = TideLab.gray(img)
            val t0 = System.nanoTime()
            val reading = TideCode.decode(gray)
            nanos += System.nanoTime() - t0
            if (reading != null) {
                if (reading.id == id) {
                    ok++
                    fixes += reading.correctedSymbols + reading.erasedSymbols
                } else {
                    wrong++
                }
            }
        }
        return Row(c, trials, ok, wrong, fixes, nanos / 1e6 / trials)
    }

    // ── always on ───────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_readTheSharedScreenshot_and_neverReadAWrongId() {
        val smoke = listOf(
            conditions().first(),
            conditions().first { it.name.startsWith("share chain: ") },
            conditions().first { it.name.startsWith("share chain, light-on-dark") },
            conditions().first { it.name.startsWith("tilt: keystone 15%") },
        )
        for (c in smoke) {
            val row = run(c, 6, 146)
            assertEquals(0, row.wrong, c.name)
            assertTrue(row.ok >= 5, "${c.name}: ${row.ok}/6")
        }
        // No code on the card: nothing reads.
        val rnd = Random(9)
        repeat(4) { k ->
            val img = shareChain(TideLab.card(0, Background.entries[k], rnd, withCode = false), rnd)
            assertEquals(null, TideCode.decode(TideLab.gray(img)))
        }
    }

    // ── the full report ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun report() {
        val dir = System.getProperty("tidecode.report")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        dir.mkdirs()
        val trials = System.getProperty("tidecode.trials")?.toIntOrNull() ?: 60
        val out = StringBuilder()
        val started = System.nanoTime()

        out.appendLine("## Decode rate per condition ($trials random 40-bit IDs each)\n")
        out.appendLine("| Condition | Code height in decoded image | Read correctly | Wrong ID accepted | RS symbols fixed (avg) | ms / decode |")
        out.appendLine("|---|---|---|---|---|---|")
        conditions().forEachIndexed { i, c -> out.appendLine(line(run(c, trials, 1000 + i))) }

        out.appendLine("\n## Minimum size (plain card, ${trials / 2} IDs each)\n")
        out.appendLine("| Condition | Code height in decoded image | Read correctly | Wrong ID accepted | RS symbols fixed (avg) | ms / decode |")
        out.appendLine("|---|---|---|---|---|---|")
        sizeSweep().forEachIndexed { i, c -> out.appendLine(line(run(c, trials / 2, 2000 + i))) }

        out.appendLine("\n## False reads\n")
        out.appendLine(falseReads(trials))
        out.appendLine("\n_Total bench time: ${"%.0f".format((System.nanoTime() - started) / 1e9)} s (single thread)._")
        File(dir, "results.md").writeText(out.toString())
        println(out)

        sheets(dir)
    }

    private fun line(r: Row): String {
        val h = r.c.codeHeight * r.c.scale
        val fixes = if (r.ok > 0) "%.2f".format(r.fixes.toDouble() / r.ok) else "–"
        return "| ${r.c.name} | ${"%.1f".format(h)} px | ${pct(r.ok, r.trials)} | ${r.wrong} / ${r.trials} | $fixes | ${"%.0f".format(r.ms)} |"
    }

    private fun pct(k: Int, n: Int) = "%.0f%% (%d/%d)".format(100.0 * k / n, k, n)

    private fun falseReads(trials: Int): String {
        val sb = StringBuilder()
        val rnd = Random(77)
        // 1. Cards without a code (wordmark, text, mark, every background), clean and through the share chain.
        var codeless = 0
        var codelessReads = 0
        for (bg in Background.entries) {
            repeat(trials / 2) {
                val card = TideLab.card(0, bg, rnd, withCode = false)
                for (img in listOf(card, shareChain(card, rnd))) {
                    codeless++
                    if (TideCode.decode(TideLab.gray(img)) != null) codelessReads++
                }
            }
        }
        sb.appendLine("- Cards with no code (all four backgrounds, clean + share chain): **$codelessReads reads in $codeless images**.")
        // 2. Decoys: real rings and lead dot, random slots (almost never a codeword) — the worst case for the check.
        var decoyReads = 0
        val decoys = trials * 2
        repeat(decoys) {
            val real = TideCode.encode(0, TideFormat.V1)
            val dots = listOf(real.dots.first()) + (0 until TideCode.SLOT_COUNT).filter { rnd.nextBoolean() }
                .map { TideDot(TideCode.slotX(it), TideCode.slotY(it), TideCode.DOT_DIAMETER) }
            val img = TideLab.card(0, Background.Plain, rnd, layout = real.copy(dots = dots))
            val degraded = if (it % 2 == 0) TideLab.jpeg(img, 80) else shareChain(img, rnd)
            if (TideCode.decode(TideLab.gray(degraded)) != null) decoyReads++
        }
        sb.appendLine("- Decoys (real rings + lead dot, random dots in the slots; half J80, half share chain): **$decoyReads reads in $decoys images**.")
        // 3. The RS check alone: random 15-symbol words through the decoder's three attempts.
        var accepted = 0
        val words = 100_000
        repeat(words) {
            val word = IntArray(TideRs.N) { rnd.nextInt(32) }
            val order = (0 until TideRs.N).shuffled(rnd)
            if (TideRs.decode(word) != null ||
                TideRs.decode(word, order.take(2).toIntArray()) != null ||
                TideRs.decode(word, order.take(4).toIntArray()) != null
            ) {
                accepted++
            }
        }
        sb.appendLine(
            "- RS check alone, random words through the three decode attempts: **$accepted accepted of $words** " +
                "(theory ≈ 4.5 × 10⁻⁵ per located candidate).",
        )
        return sb.toString()
    }

    // ── sheets ──────────────────────────────────────────────────────────────────────────────────────

    private fun sheets(dir: File) {
        val rnd = Random(2026)
        val id = 0x7F92A4C51EL
        val examples = listOf(
            Condition("clean") to { i: BufferedImage, _: Random -> i },
            Condition("Gaussian blur σ 1.5") to { i: BufferedImage, _: Random -> TideLab.blur(i, 1.5) },
            Condition("JPEG q30") to { i: BufferedImage, _: Random -> TideLab.jpeg(i, 30) },
            Condition("share chain → code 24 px", scale = 0.54) to shareChain,
            Condition("share chain, careless → 24 px", scale = 0.54) to shareChainHard,
            Condition("code 16 px, area shrink + J80", scale = 16 / 44.0) to { i: BufferedImage, _: Random ->
                TideLab.jpeg(TideLab.resizeArea(i, 16 / 44.0), 80)
            },
            Condition("light-on-dark, share chain", Background.Dark, 0.54) to shareChain,
            Condition("busy cover, share chain", Background.Busy, 0.54) to shareChain,
            Condition("dot-grid card, share chain", Background.DotGrid, 0.54) to shareChain,
            Condition("scratch + glare (each fixed by RS)") to { i: BufferedImage, r: Random ->
                TideLab.damage(TideLab.damage(i, TideLab.Damage.Scratch, lilac, ink, r), TideLab.Damage.Glare, lilac, ink, r)
            },
            Condition("keystone 30% + rotate 8° + J85") to { i: BufferedImage, _: Random -> TideLab.jpeg(TideLab.tilt(i, 8.0, 0.30, lilac), 85) },
            Condition("camera-like") to { i: BufferedImage, r: Random ->
                TideLab.jpeg(TideLab.tone(TideLab.noise(TideLab.blur(TideLab.tilt(i, 6.0, 0.10, lilac), 1.2), 6.0, r), 0.85, 10.0, 0.9), 80)
            },
            Condition("noise σ 16 + J85") to { i: BufferedImage, r: Random -> TideLab.jpeg(TideLab.noise(i, 16.0, r), 85) },
        )
        val panelW = 520
        val panelH = 170
        val cols = 2
        val rows = (examples.size + 1) / cols
        val sheet = BufferedImage(cols * panelW, rows * panelH, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, sheet.width, sheet.height)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        examples.forEachIndexed { k, (c, degrade) ->
            val img = degrade(TideLab.card(id, c.bg, rnd), rnd)
            val reading = TideCode.decode(TideLab.gray(img))
            // Crop around the code (where it was read, else where the card put it), wordmark included.
            val f = img.width / 1000.0
            val box = reading?.corners?.let { c ->
                val xs = c.filterIndexed { i, _ -> i % 2 == 0 }
                val ys = c.filterIndexed { i, _ -> i % 2 == 1 }
                doubleArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
            } ?: doubleArrayOf(188 * f, 182 * f, 384 * f, 226 * f)
            val bw = box[2] - box[0]
            val cx = (box[0] - 0.95 * bw).toInt().coerceAtLeast(0)
            val cy = ((box[1] + box[3]) / 2 - 0.55 * 0.3 * 2.4 * bw).toInt().coerceAtLeast(0)
            val cw = (2.4 * bw).toInt().coerceAtMost(img.width - cx)
            val ch = (0.3 * 2.4 * bw).toInt().coerceAtMost(img.height - cy)
            val zoom = 470.0 / cw
            val px = (k % cols) * panelW + 25
            val py = (k / cols) * panelH + 8
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
            g.drawImage(img, px, py + 22, px + (cw * zoom).toInt(), py + 22 + (ch * zoom).toInt(), cx, cy, cx + cw, cy + ch, null)
            if (reading != null) {
                val path = Path2D.Double()
                for (i in 0 until 4) {
                    val x = px + (reading.corners[2 * i] - cx) * zoom
                    val y = py + 22 + (reading.corners[2 * i + 1] - cy) * zoom
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.closePath()
                g.color = Color(0, 170, 90)
                g.stroke = BasicStroke(1.5f)
                g.draw(path)
            }
            g.color = Color.BLACK
            g.font = Font(Font.SANS_SERIF, Font.PLAIN, 13)
            val verdict = when {
                reading == null -> "no read"
                reading.id == id -> "read OK (RS fixed ${reading.correctedSymbols + reading.erasedSymbols})"
                else -> "WRONG ID"
            }
            g.drawString("${c.name} — $verdict", px, py + 14)
        }
        g.dispose()
        ImageIO.write(sheet, "png", File(dir, "tidecode_degraded.png"))

        // Anatomy: the code large with every slot marked, and a full clean card strip.
        val s = 4.0
        val big = BufferedImage((TideCode.WIDTH * s + 40).toInt(), (2 * TideCode.HEIGHT * s + 110 + 260 * 0.78 + 20).toInt(), BufferedImage.TYPE_INT_RGB)
        val b = big.createGraphics()
        b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        b.color = Color.WHITE
        b.fillRect(0, 0, big.width, big.height)
        val ink = Color(0x2A, 0x1B, 0x4A)
        TideLab.drawCode(b, TideCode.encode(id, TideFormat.V1), 20.0, 20.0, s, ink)
        // second copy: slots marked (filled = printed for this ID, open = empty slot), symbol groups numbered
        val y2 = TideCode.HEIGHT * s + 60
        TideLab.drawCode(b, TideCode.encode(id, TideFormat.V1), 20.0, y2, s, Color(0xC9, 0xC2, 0xD8))
        b.color = Color(0xD0, 0x30, 0x60)
        b.stroke = BasicStroke(1.2f)
        for (i in 0 until TideCode.SLOT_COUNT) {
            val r = TideCode.DOT_DIAMETER / 2 * s
            b.draw(Ellipse2D.Double(20 + TideCode.slotX(i) * s - r, y2 + TideCode.slotY(i) * s - r, 2 * r, 2 * r))
            if (i % 5 == 0) {
                b.font = Font(Font.SANS_SERIF, Font.PLAIN, 11)
                b.drawString("${i / 5}", (20 + TideCode.slotX(i) * s - 4).toFloat(), (y2 + TideCode.HEIGHT * s + 14).toFloat())
            }
        }
        b.color = Color(0x55, 0x55, 0x55)
        b.font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
        b.drawString("lead dot", 8f, (y2 + TideCode.HEIGHT * s + 30).toFloat())
        b.drawString("75 slots · filled = dot for this ID · numbers = RS symbol (5 slots each)", 120f, (y2 + TideCode.HEIGHT * s + 30).toFloat())
        b.drawString("rings", (20 + TideCode.RING_UPPER_X * s - 10).toFloat(), (y2 + TideCode.HEIGHT * s + 30).toFloat())
        val card = TideLab.card(id, Background.Plain, rnd)
        b.drawImage(card, 20, (2 * TideCode.HEIGHT * s + 110).toInt(), (card.width * 0.78).toInt(), (card.height * 0.78).toInt(), null)
        b.dispose()
        ImageIO.write(big, "png", File(dir, "tidecode_design.png"))
    }

}
