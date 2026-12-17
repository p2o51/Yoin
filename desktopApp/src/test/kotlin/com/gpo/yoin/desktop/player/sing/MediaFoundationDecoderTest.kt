package com.gpo.yoin.desktop.player.sing

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * Windows Sing's decoder (YOI-139), on the Windows CI runner (skipped elsewhere): Media Foundation decodes a 1.5 s
 * stereo chirp (44.1 kHz, 16-bit; non-periodic, so a misplaced buffer can't match by accident) as WAV (written here),
 * FLAC, MP3 and AAC (desktopApp/src/test/resources/audio/sing-chirp.*, made from the same samples with ffmpeg;
 * sing-chirp-seektable.flac is the same FLAC with a SEEKTABLE block, one point per frame, as `flac` writes).
 *
 * - Lossless: every sample, at the frame it's placed at, equals the source (to 1 LSB), from the start and after a
 *   seek: what [SingFileDecoder] relies on to decode from the listener's place.
 * - Lossy: the length is the source's give or take the encoder's delay and padding, and the content lines up with
 *   the source within that delay (the live tap's aligner absorbs the rest).
 */
class MediaFoundationDecoderTest {
    private val dir: File = Files.createTempDirectory("sing-mf").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun assumeWindows() {
        assumeTrue("Media Foundation is Windows'", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        assertTrue(MediaFoundationDecoder.isAvailable, "Media Foundation should start on Windows")
    }

    private fun fixture(name: String): File {
        val out = File(dir, name)
        javaClass.getResourceAsStream("/audio/$name")!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }

    /** Decodes from [startMs] to the end: (first frame, left, right), placements checked contiguous. */
    private fun decode(file: File, startMs: Long = 0, uri: Boolean = true): Triple<Long, FloatArray, FloatArray> {
        val d = MediaFoundationDecoder.open(if (uri) file.toURI().toASCIIString() else file.path, startMs)
        d.use {
            assertEquals(RATE, d.sampleRate)
            val left = FloatArray(1 shl 12)
            val right = FloatArray(1 shl 12)
            val outL = ArrayList<Float>()
            val outR = ArrayList<Float>()
            var first = -1L
            var next = -1L
            while (true) {
                val (start, n) = d.read(left, right, left.size)
                if (n == 0) {
                    if (next >= 0) assertEquals(next, start, "the end is where the last buffer ended")
                    break
                }
                if (first < 0) first = start else assertEquals(next, start, "buffers follow one another")
                next = start + n
                for (i in 0 until n) {
                    outL += left[i]
                    outR += right[i]
                }
            }
            return Triple(first, outL.toFloatArray(), outR.toFloatArray())
        }
    }

    @Test
    fun losslessFilesDecodeSampleExactFromAnywhere() {
        assumeWindows()
        val wav = File(dir, "sing-chirp.wav").apply { writeBytes(wav()) }
        for (file in listOf(wav, fixture("sing-chirp.flac"), fixture("sing-chirp-seektable.flac"))) {
            val d = MediaFoundationDecoder.open(file.toURI().toASCIIString(), 0)
            val estimated = d.estimatedFrames
            d.close()
            assertTrue(abs(estimated - FRAMES) <= 2, "${file.name}: estimated $estimated frames, is $FRAMES")

            val (first, l, r) = decode(file)
            assertEquals(0L, first, file.name)
            assertEquals(FRAMES, l.size, "${file.name}: every frame, no padding")
            assertMatches(file.name, 0L, l, r)

            for (startMs in listOf(500L, 1000L, 1234L)) {
                val (at, sl, sr) = decode(file, startMs)
                val target = startMs * RATE / 1000
                // At or before the wanted frame (a frame after it when the ms falls between two: 1234 ms is 54 419.4).
                // MF's FLAC source didn't seek in either FLAC on the runner (with or without a SEEKTABLE): it starts
                // from 0, or refuses (decoded from 0 then), still placed exactly, so the decoder only does more work.
                val earliest = if (file.extension == "flac") 0L else target - RATE / 2
                println("[MediaFoundationDecoderTest] ${file.name} from $startMs ms: first frame $at for $target")
                assertTrue(at in earliest..(target + 1), "${file.name} from $startMs ms: first frame $at for $target")
                assertEquals(FRAMES - at.toInt(), sl.size, "${file.name} from $startMs ms: on to the end")
                assertMatches("${file.name} from $startMs ms", at, sl, sr)
            }
        }
    }

    @Test
    fun lossyFilesDecodeWholeAndLineUp() {
        assumeWindows()
        for (name in listOf("sing-chirp.mp3", "sing-chirp.m4a")) {
            val (first, l, _) = decode(fixture(name))
            assertEquals(0L, first, name)
            assertTrue(abs(l.size - FRAMES) <= MAX_CODEC_DELAY, "$name: ${l.size} frames for $FRAMES")
            val (lag, corr) = bestLag(l, 0)
            println("[MediaFoundationDecoderTest] $name: ${l.size} frames, lag $lag frames, correlation ${"%.4f".format(corr)}")
            assertTrue(corr > 0.95, "$name: correlation $corr at lag $lag")
            assertTrue(abs(lag) <= MAX_CODEC_DELAY, "$name: lag $lag")

            val (at, sl, _) = decode(fixture(name), 1000)
            assertTrue(at in (RATE / 2L)..RATE.toLong() + MAX_CODEC_DELAY, "$name from 1 s: first frame $at")
            val (seekLag, seekCorr) = bestLag(sl, at)
            println("[MediaFoundationDecoderTest] $name from 1 s: placed at $at, lag $seekLag, correlation ${"%.4f".format(seekCorr)}")
            assertTrue(seekCorr > 0.95, "$name from 1 s: correlation $seekCorr")
        }
    }

    @Test
    fun aPathWithNonAsciiCharactersOpens() {
        assumeWindows()
        val sub = File(dir, "歌 ソング").apply { mkdirs() }
        val file = File(sub, "曲.flac")
        fixture("sing-chirp.flac").copyTo(file)
        val (_, l, r) = decode(file)
        assertEquals(FRAMES, l.size)
        assertMatches("non-ASCII", 0, l, r)
        assertEquals(FRAMES, decode(file, uri = false).second.size, "a plain path too")
    }

    @Test
    fun aFileThatIsntAudioIsRefused() {
        assumeWindows()
        val junk = File(dir, "junk.flac").apply { writeText("not audio at all") }
        assertTrue(runCatching { MediaFoundationDecoder.open(junk.toURI().toASCIIString(), 0) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { MediaFoundationDecoder.open(File(dir, "missing.mp3").path, 0) }.exceptionOrNull() is IOException)
    }

    @Test
    fun integerPcmConvertsToFloat() {
        // Not Windows-only: the 24-bit path for a decoder that offers no float.
        val b = byteArrayOf(0x00, 0x00, 0x80.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x7F)
        assertEquals(-1f, MediaFoundationDecoder.pcmSample(b, 0, 3))
        assertEquals((0x7FFFFF / 8388608.0).toFloat(), MediaFoundationDecoder.pcmSample(b, 3, 3))
    }

    @Test
    fun aFlacFileStatesItsOwnLength() {
        // Not Windows-only: read from the file, as Media Foundation's stated FLAC length can be wrong.
        val flac = fixture("sing-chirp.flac")
        assertEquals(FRAMES.toLong(), MediaFoundationDecoder.flacFrames(flac, RATE))
        assertEquals(null, MediaFoundationDecoder.flacFrames(flac, 48_000), "another rate")
        val tagged = File(dir, "tagged.flac")
        // A 20-byte ID3v2.4 tag in front, as some taggers write.
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 20) + ByteArray(20)
        tagged.writeBytes(id3 + flac.readBytes())
        assertEquals(FRAMES.toLong(), MediaFoundationDecoder.flacFrames(tagged, RATE), "after an ID3 tag")
        for (other in listOf(fixture("sing-chirp.mp3"), fixture("sing-chirp.m4a"))) {
            assertEquals(null, MediaFoundationDecoder.flacFrames(other, RATE), other.name)
        }
        assertEquals(null, MediaFoundationDecoder.flacFrames(File(dir, "missing.flac"), RATE))
    }

    private fun assertMatches(what: String, first: Long, l: FloatArray, r: FloatArray) {
        var worst = 0f
        var at = -1
        for (i in l.indices) {
            val n = (first + i).toInt()
            val dl = abs(l[i] - left(n) / 32768f)
            val dr = abs(r[i] - right(n) / 32768f)
            if (maxOf(dl, dr) > worst) {
                worst = maxOf(dl, dr)
                at = n
            }
        }
        assertTrue(worst <= 1.5f / 32768f, "$what: off by ${worst * 32768} LSB at frame $at")
    }

    /** The lag (frames) at which [decoded], placed at [first], best matches the source's left channel, and how well. */
    private fun bestLag(decoded: FloatArray, first: Long): Pair<Int, Double> {
        var best = -2.0
        var bestLag = 0
        val from = 2_000
        val count = minOf(decoded.size - from - MAX_CODEC_DELAY, RATE / 2)
        for (lag in -MAX_CODEC_DELAY..MAX_CODEC_DELAY) {
            var xy = 0.0
            var xx = 0.0
            var yy = 0.0
            for (i in from until from + count) {
                val src = (first + i - lag).toInt()
                if (src < 0 || src >= FRAMES) continue
                val x = decoded[i].toDouble()
                val y = left(src) / 32768.0
                xy += x * y
                xx += x * x
                yy += y * y
            }
            val c = if (xx > 0 && yy > 0) xy / sqrt(xx * yy) else 0.0
            if (c > best) {
                best = c
                bestLag = lag
            }
        }
        return bestLag to best
    }

    private fun wav(): ByteArray {
        val data = ByteBuffer.allocate(44 + FRAMES * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + FRAMES * 4).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(RATE).putInt(RATE * 4).putShort(4).putShort(16)
        data.put("data".toByteArray()).putInt(FRAMES * 4)
        for (n in 0 until FRAMES) data.putShort(left(n).toShort()).putShort(right(n).toShort())
        return data.array()
    }

    companion object {
        private const val RATE = 44_100
        private const val FRAMES = 66_150

        /** Encoder delay and padding the lossy files may carry (LAME ~1105 + padding, AAC 1024 + padding). */
        private const val MAX_CODEC_DELAY = 3_000

        /** The fixtures' samples (as the Python script that made them: floor(x + 0.5)). */
        fun left(n: Int): Int {
            val t = n.toDouble() / RATE
            return Math.floor(0.4 * 32767 * sin(2 * PI * (200 * t + 300 * t * t)) + 0.5).toInt()
        }

        fun right(n: Int): Int {
            val t = n.toDouble() / RATE
            return Math.floor(0.28 * 32767 * sin(2 * PI * (500 * t + 100 * t * t) + 0.3) + 0.5).toInt()
        }
    }
}
