package com.gpo.yoin.shared.tidecode

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * The 潮汐码 real-image bench (YOI-146), step 3 of 3: decode every degraded real share card listed in
 * `<dir>/out/index.csv` (written by `scripts/tidecode/real_pipelines.py`) and write `<dir>/out/results.csv`.
 * Off unless asked for:
 *
 *     ./gradlew :shared:jvmTest --tests '*TideRealImageTest*' -Pyoin.tidecodeReal=$PWD/build/tidecode-real
 *
 * The images are what a receiving app gets (JPEG / WebP-decoded / PNG); each is turned into luma (BT.601) the way
 * a gallery import would, and read whole: the reader has to find the code on the card by itself.
 */
class TideRealImageTest {

    @Test
    fun decodeRealImages() {
        val root = System.getProperty("tidecode.real")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val index = File(root, "out/index.csv").readLines()
        val header = index.first().split(',')
        // -Pyoin.tidecodeOnly=<pipeline prefix>[,…] re-decodes just those pipelines into the existing results.
        val only = System.getProperty("tidecode.only")?.takeIf { it.isNotBlank() }?.split(',')
        val rows = index.drop(1).filter { it.isNotBlank() }.map { line -> header.zip(line.split(',')).toMap() }
            .filter { row -> only == null || only.any { row.getValue("pipeline").startsWith(it) } }
        val threads = System.getProperty("tidecode.threads")?.toIntOrNull() ?: 4
        val pool = Executors.newFixedThreadPool(threads)
        // Per-thread trace: which ring pair or mark (by rank) read, and how many candidates reached the RS check.
        val log = ThreadLocal.withInitial { ArrayList<String>() }
        TideReader.trace = { log.get().add(it) }
        val jobs = rows.map { row ->
            pool.submit(
                Callable {
                    val img = ImageIO.read(File(root, row.getValue("decode")))
                    val gray = TideLab.gray(img)
                    val lines = log.get().also { it.clear() }
                    val t0 = System.nanoTime()
                    val reading = TideCode.decode(gray)
                    val ms = (System.nanoTime() - t0) / 1e6
                    val rank = lines.lastOrNull { it.startsWith("found pair") || it.startsWith("found mark") }?.substringAfter("rank=")?.substringBefore(' ') ?: ""
                    val rsTries = lines.count { it.trimStart().startsWith("bits=") }
                    val gaps = lines.filter { it.trimStart().startsWith("gapInk=") }.joinToString(";") { it.substringAfter('=') }
                    listOf(
                        row.getValue("path"),
                        reading?.id?.toString() ?: "",
                        "%.1f".format(java.util.Locale.ROOT, ms),
                        reading?.correctedSymbols?.toString() ?: "",
                        reading?.erasedSymbols?.toString() ?: "",
                        reading?.corners?.joinToString(" ") { "%.1f".format(java.util.Locale.ROOT, it) } ?: "",
                        rank,
                        rsTries.toString(),
                        gaps,
                        reading?.format?.name ?: "",
                    ).joinToString(",")
                },
            )
        }
        val out = File(root, "out/" + (System.getProperty("tidecode.results")?.takeIf { it.isNotBlank() } ?: "results.csv"))
        val redone = rows.map { it.getValue("path") }.toSet()
        val kept = if (only != null && out.exists()) out.readLines().drop(1).filter { it.substringBefore(',') !in redone } else emptyList()
        out.writeText("path,read,ms,corrected,erased,foundCorners,pairRank,rsTries,gapInk,format\n")
        kept.forEach { out.appendText(it + "\n") }
        var done = 0
        for (job in jobs) {
            out.appendText(job.get() + "\n")
            if (++done % 500 == 0) println("tidecode real: $done/${jobs.size}")
        }
        pool.shutdown()
        TideReader.trace = null
        println("tidecode real: decoded ${jobs.size} images → $out")
    }

    /** Debug aid: `-Pyoin.tidecodeTrace=<image>[,<image>…]` prints the reader's steps for each image. */
    @Test
    fun traceImages() {
        val paths = System.getProperty("tidecode.trace")?.takeIf { it.isNotBlank() } ?: return
        for (path in paths.split(',')) {
            val lines = ArrayList<String>()
            TideReader.trace = { lines += it }
            val reading = try {
                TideCode.decode(TideLab.gray(ImageIO.read(File(path))))
            } finally {
                TideReader.trace = null
            }
            println("== $path → ${reading?.id}")
            lines.forEach { println("  $it") }
        }
    }
}
