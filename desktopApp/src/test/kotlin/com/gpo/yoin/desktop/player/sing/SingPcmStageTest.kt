package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.player.FakePcmDeck
import com.gpo.yoin.desktop.player.GaplessVlcBackend
import com.gpo.yoin.desktop.player.RecordingOutput
import com.gpo.yoin.desktop.player.VlcBackend
import com.gpo.yoin.shared.sing.SingAlignExecutor
import com.gpo.yoin.shared.sing.SingLiveMixCore
import com.gpo.yoin.shared.sing.SingRampCurve
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Windows Sing's vocal removal in the gapless player (YOI-139): [SingPcmStage] inside [GaplessVlcBackend], with fake
 * libVLC decks and a recording output, and its arithmetic against the shared golden vectors (sing-mix.json), which
 * Android's mixer and the Mac's tap also follow.
 *
 * The song is noise (non-periodic, so it can only align at one place) with V = X: at vocal level 0 what's left once the
 * vocal is out is silence, at level g it's g·X.
 */
class SingPcmStageTest {
    private val a = FakePcmDeck("a")
    private val b = FakePcmDeck("b")
    private val out = RecordingOutput()
    private val stage = SingPcmStage(SingAlignExecutor.INLINE)
    private val backend = GaplessVlcBackend(a, b, out, startWriter = false, stage = stage)

    private val song = noise(SONG_FRAMES, seed = 7)
    private val track = SingVocalTrack.inMemory(RATE, SONG_FRAMES).also { t ->
        val l = FloatBuffer.wrap(FloatArray(SONG_FRAMES) { song[2 * it] / 32768f })
        val r = FloatBuffer.wrap(FloatArray(SONG_FRAMES) { song[2 * it + 1] / 32768f })
        t.writeReference(l, r)
        t.writeVocal(0, SONG_FRAMES, l, r)
    }

    private fun pumpAll() {
        var n = 0
        while (backend.pump()) check(++n < 10_000) { "the writer never settles" }
    }

    /** Opens "A" at [startMs] and feeds the song's frames from [fromFrame] in chunks, [frames] of them. */
    private fun play(startMs: Long = 0, fromFrame: Int = (startMs * RATE / 1000).toInt(), frames: Int, deck: FakePcmDeck = a, mrl: String = "A") {
        backend.load(mrl, startMs, play = true)
        deck.format(RATE, 2)
        deck.fire(VlcBackend.Event.PLAYING)
        feed(deck, fromFrame, frames)
    }

    private fun feed(deck: FakePcmDeck, fromFrame: Int, frames: Int) {
        var at = fromFrame
        val end = fromFrame + frames
        while (at < end) {
            val n = minOf(CHUNK, end - at)
            deck.pcm(*IntArray(2 * n) { song[2 * at + it] })
            pumpAll()
            at += n
        }
    }

    private fun played(): IntArray = out.samples().toIntArray()

    /** RMS of played frames [from, to) (both channels). */
    private fun rms(samples: IntArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in 2 * from until 2 * to) sum += samples[i].toDouble() * samples[i]
        return sqrt(sum / (2 * (to - from)))
    }

    private fun songRms(from: Int, to: Int): Double = rms(song, from, to)

    @Test
    fun withoutSingEverySampleIsAsItWas() {
        // Not armed, or armed without a song bound, or another song bound: bit for bit what libVLC gave.
        play(frames = 4_000)
        stage.setArmed(true)
        feed(a, 4_000, 4_000)
        stage.bind("other", track)
        feed(a, 8_000, 4_000)
        assertTrue(song.copyOfRange(0, 2 * 12_000).contentEquals(played()))
        assertEquals(1, stage.status(), "bound, never engaged")
    }

    @Test
    fun takesTheVocalOutOnceAlignedAndRampedIn() {
        stage.setLevel(0f, 0, SingRampCurve.Linear)
        stage.setArmed(true)
        stage.bind("A", track)
        play(frames = 24_000)
        val p = played()
        // Before the stretch is placed (skip + capture) the song plays untouched.
        val placedBy = (SingPcmStage.SKIP_MS + SingPcmStage.CAPTURE_MS) * RATE / 1000
        assertTrue(song.copyOfRange(0, 2 * placedBy).contentEquals(p.copyOfRange(0, 2 * placedBy)))
        // Then a glides in over 120 ms and the vocal is out: silence but for 16-bit rounding.
        val outFrom = placedBy + CHUNK + SingLiveMixCore.AVAILABILITY_RAMP_MS * RATE / 1000
        for (i in 2 * outFrom until p.size) assertTrue(abs(p[i]) <= 2, "sample $i: ${p[i]}")
        assertTrue(songRms(outFrom, 24_000) > 3_000)
        assertEquals(3, stage.status(), "bound and engaged")
        assertTrue(stage.framesEngaged > 0)
    }

    @Test
    fun aSeekThatLandsOffIsPlacedByTheAligner() {
        // The engine seeks to 1 s, libVLC's first samples come from 37 frames later: the backend's count is off by 37.
        stage.setLevel(0f, 0, SingRampCurve.Linear)
        stage.setArmed(true)
        stage.bind("A", track)
        play(startMs = 1_000, fromFrame = RATE + 37, frames = 16_000)
        val p = played()
        val outFrom = (SingPcmStage.SKIP_MS + SingPcmStage.CAPTURE_MS + SingLiveMixCore.AVAILABILITY_RAMP_MS) * RATE / 1000 + CHUNK
        for (i in 2 * outFrom until p.size) assertTrue(abs(p[i]) <= 2, "sample $i: ${p[i]}")
        assertTrue("offset 37" in stage.describe(), stage.describe())
    }

    @Test
    fun aSeekStartsANewStretchPlacedAfresh() {
        stage.setLevel(0f, 0, SingRampCurve.Linear)
        stage.setArmed(true)
        stage.bind("A", track)
        play(frames = 8_000)
        val before = played().size
        backend.seek(2_000)
        a.flushed()
        feed(a, 2 * RATE, 8_000)
        val p = played().copyOfRange(before, played().size)
        val placedBy = (SingPcmStage.SKIP_MS + SingPcmStage.CAPTURE_MS) * RATE / 1000
        // Right after the seek: as it is (not aligned yet), then out again.
        assertTrue(song.copyOfRange(2 * 2 * RATE, 2 * (2 * RATE + placedBy)).contentEquals(p.copyOfRange(0, 2 * placedBy)))
        val outFrom = placedBy + CHUNK + SingLiveMixCore.AVAILABILITY_RAMP_MS * RATE / 1000
        for (i in 2 * outFrom until p.size) assertTrue(abs(p[i]) <= 2, "sample $i after the seek: ${p[i]}")
    }

    @Test
    fun cutInGlidesFromTheMixToTheLevel() {
        // Sing turned on: the first take-out starts at the mix (g = 1) and eases down to 12 % over 950 ms.
        stage.setArmed(true)
        stage.bind("A", track)
        stage.setLevel(0.12f, SingLiveMixCore.SLIDER_RAMP_MS, SingRampCurve.Linear, cutIn = true)
        play(frames = 24_000)
        val p = played()
        val engagedAt = (SingPcmStage.SKIP_MS + SingPcmStage.CAPTURE_MS) * RATE / 1000 + CHUNK
        // Just after engaging, out = g·X with g near 1.
        val early = rms(p, engagedAt, engagedAt + 200) / songRms(engagedAt, engagedAt + 200)
        assertTrue(early > 0.9, "early ratio $early")
        // After the glide: out = 0.12·X.
        val glideEnd = engagedAt + SingLiveMixCore.CUT_IN_GLIDE_MS * RATE / 1000 + 400
        val late = rms(p, glideEnd, 24_000) / songRms(glideEnd, 24_000)
        assertEquals(0.12, late, 0.005)
    }

    @Test
    fun theNextSongPlaysAsItIsWhenOnlyTheFirstIsBound() {
        stage.setLevel(0f, 0, SingRampCurve.Linear)
        stage.setArmed(true)
        stage.bind("A", track)
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format(RATE, 2)
        a.fire(VlcBackend.Event.PLAYING)
        feed(a, 0, 8_000)
        a.drained()
        pumpAll()
        val handedAt = played().size
        b.format(RATE, 2)
        b.fire(VlcBackend.Event.PLAYING)
        feed(b, 0, 4_000)
        val p = played()
        assertTrue(song.copyOfRange(0, 2 * 4_000).contentEquals(p.copyOfRange(handedAt, p.size)), "B as libVLC gave it")
    }

    @Test
    fun aVolumeBelowFullScalesAfterTheVocalIsOut() {
        // ReplayGain / the app's volume apply after the stage: the take-out works on the decoded scale V was made at.
        stage.setLevel(0.5f, 0, SingRampCurve.Linear)
        stage.setArmed(true)
        stage.bind("A", track)
        backend.setVolume(50)
        play(frames = 16_000)
        val p = played()
        val from = 8_000
        val ratio = rms(p, from, 16_000) / songRms(from, 16_000)
        assertEquals(0.25, ratio, 0.005)
    }

    @Test
    fun theStageMixesAsTheGoldenVectorsSay() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
        val golden = Json.parseToJsonElement(File(root, "shared/src/commonTest/resources/golden/sing-mix.json").readText()).jsonObject
        val rate = golden.getValue("liveRate").jsonPrimitive.int
        val cases = golden.getValue("live").jsonArray
        assertTrue(cases.size >= 7)
        val frame = ShortArray(2)
        for (c in cases.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val frames = c.getValue("frames").jsonPrimitive.int
            val events = c.getValue("events").jsonObject
            val want = c.getValue("want").jsonPrimitive.content
            val inVocal = c.getValue("inVocal").jsonPrimitive.content
            val inSong = c.getValue("inSong").jsonPrimitive.content
            fun floats(key: String) = c.getValue(key).jsonArray.map { it.jsonPrimitive.float }
            val mix = floats("mix")
            val vocal = floats("vocal")
            val gain = floats("gain")
            val availability = floats("availability")
            val out16 = c.getValue("out16").jsonArray.map { it.jsonPrimitive.int }
            val core = SingLiveMixCore()
            core.configure(rate)
            core.setGain(c.getValue("initialGain").jsonPrimitive.float)
            for (n in 0 until frames) {
                (events[n.toString()] as? JsonObject)?.let { e ->
                    when (e.getValue("op").jsonPrimitive.content) {
                        "cutIn" -> core.cutIn(e.getValue("target").jsonPrimitive.float)
                        "ramp" -> core.startRamp(
                            e.getValue("target").jsonPrimitive.float,
                            e.getValue("ms").jsonPrimitive.int,
                            SingRampCurve.valueOf(e.getValue("curve").jsonPrimitive.content),
                        )
                        "set" -> core.setGain(e.getValue("gain").jsonPrimitive.float)
                    }
                }
                val xl = mix[2 * n]
                val xr = mix[2 * n + 1]
                val scale = core.step(want[n] == '1', inVocal[n] == '1', inSong[n] == '1')
                val mixed = SingPcmStage.mixFrame(scale, xl, xr, vocal[2 * n], vocal[2 * n + 1], stereo = true, out = frame)
                val l = if (mixed) frame[0].toInt() else SingLiveMixCore.clip16(xl * 32768f).toInt()
                val r = if (mixed) frame[1].toInt() else SingLiveMixCore.clip16(xr * 32768f).toInt()
                assertEquals(gain[n], core.gain, "$name: gain at $n")
                assertEquals(availability[n], core.availability, "$name: availability at $n")
                assertEquals(out16[2 * n], l, "$name: left at $n")
                assertEquals(out16[2 * n + 1], r, "$name: right at $n")
            }
        }
    }

    companion object {
        private const val RATE = 8_000
        private const val SONG_FRAMES = 4 * RATE
        private const val CHUNK = 400

        /** Interleaved stereo 16-bit noise, ±8000, from a fixed seed. */
        fun noise(frames: Int, seed: Long): IntArray {
            var x = seed
            return IntArray(2 * frames) {
                x = (x * 6364136223846793005L + 1442695040888963407L)
                ((x ushr 33) % 16_001 - 8_000).toInt()
            }
        }
    }
}
