package com.gpo.yoin.shared.sing

import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Writes and checks Sing's mix golden vectors (shared/src/commonTest/resources/golden/sing-mix.json): the
 * vocal-level curve ([SingGainCurve]), the glide shapes ([SingRampCurve]) and frame-by-frame live mixes
 * ([SingLiveMixCore]: glides, the availability ramp, X − a·(1 − g)·V in float and 16 bits). The Mac's Swift
 * tap replays them (`swift test`, SingMixGoldenTests), so both platforms mix alike.
 *
 * Regenerate after an intentional change:
 * `YOIN_WRITE_SING_GOLDEN=1 ./gradlew :shared:jvmTest --tests '*SingMixGoldenTest*'`.
 */
class SingMixGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
        val out = File(root, FILE)
        val json = render()
        if (System.getenv("YOIN_WRITE_SING_GOLDEN") == "1" || !out.exists()) {
            out.parentFile?.mkdirs()
            out.writeText(json)
        }
        // Windows checkouts may turn the file's line endings into CRLF; compare the text, not the endings.
        assertEquals(out.readText().replace("\r\n", "\n"), json, "$FILE is stale: regenerate with YOIN_WRITE_SING_GOLDEN=1")
    }

    @Test
    fun should_takeTheVocalOutWholly_when_levelIsZeroAndVocalIsTheMix() {
        val core = SingLiveMixCore()
        core.configure(48_000)
        core.setGain(0f)
        var last = 0f
        repeat(48_000) { n ->
            val x = 0.5f * sin(n * 0.01f)
            val s = core.step(want = true, inVocal = true, inSong = true)
            last = if (s == SingLiveMixCore.PASS) x else SingLiveMixCore.mixFloat(x, s, x)
        }
        assertEquals(1f, core.availability)
        assertEquals(0f, last)
    }

    companion object {
        const val FILE = "shared/src/commonTest/resources/golden/sing-mix.json"

        /** Live cases run at this rate: short glides, small files (the arithmetic is rate-free). */
        private const val RATE = 200

        fun render(): String = buildString {
            append("{\n")
            append("  \"about\": \"Sing mix golden vectors, written by SingMixGoldenTest (:shared jvmTest); replayed by the Mac's swift test.\",\n")
            append("  \"version\": 1,\n")
            gainCurve(this)
            curves(this)
            append("  \"liveRate\": ").append(RATE).append(",\n")
            append("  \"constants\": {\"availabilityRampMs\": ").append(SingLiveMixCore.AVAILABILITY_RAMP_MS)
                .append(", \"sliderRampMs\": ").append(SingLiveMixCore.SLIDER_RAMP_MS)
                .append(", \"cutInGlideMs\": ").append(SingLiveMixCore.CUT_IN_GLIDE_MS)
                .append(", \"cutOutGlideMs\": ").append(SingLiveMixCore.CUT_OUT_GLIDE_MS).append("},\n")
            append("  \"live\": [\n")
            val cases = liveCases()
            cases.forEachIndexed { i, case ->
                live(this, case)
                append(if (i < cases.lastIndex) ",\n" else "\n")
            }
            append("  ]\n")
            append("}\n")
        }

        private fun gainCurve(sb: StringBuilder) {
            val positions = (0..100).map { it / 100f } + listOf(0.025f, 0.049f, 0.051f, SingGainCurve.DEFAULT_POSITION)
            val gains = (0..100).map { it / 100f } + listOf(0.001f, 0.047f, SingGainCurve.DEFAULT_GAIN, SingGainCurve.SNAP_LOW_GAIN, SingGainCurve.SNAP_HIGH_GAIN)
            sb.append("  \"gainCurve\": {\n")
            sb.append("    \"rangeDb\": ").append(SingGainCurve.RANGE_DB).append(", \"knee\": ").append(SingGainCurve.KNEE)
                .append(", \"defaultGain\": ").append(f(SingGainCurve.DEFAULT_GAIN))
                .append(", \"defaultPosition\": ").append(f(SingGainCurve.DEFAULT_POSITION))
                .append(", \"snapLowGain\": ").append(f(SingGainCurve.SNAP_LOW_GAIN))
                .append(", \"snapHighGain\": ").append(f(SingGainCurve.SNAP_HIGH_GAIN)).append(",\n")
            sb.append("    \"gainFor\": [").append(positions.joinToString(", ") { "[${f(it)}, ${f(SingGainCurve.gainFor(it))}]" }).append("],\n")
            sb.append("    \"positionFor\": [").append(gains.joinToString(", ") { "[${f(it)}, ${f(SingGainCurve.positionFor(it))}]" }).append("],\n")
            sb.append("    \"snap\": [").append(positions.joinToString(", ") { "[${f(it)}, ${f(SingGainCurve.snap(it))}]" }).append("]\n")
            sb.append("  },\n")
        }

        private fun curves(sb: StringBuilder) {
            val ts = (0..64).map { it / 64f } + listOf(-0.5f, 1.5f, 0.3f, 0.7f)
            sb.append("  \"curves\": {\n")
            SingRampCurve.entries.forEachIndexed { i, curve ->
                sb.append("    \"").append(curve.name).append("\": [")
                sb.append(ts.joinToString(", ") { "[${f(it)}, ${f(curve.evaluate(it))}]" })
                sb.append(if (i < SingRampCurve.entries.lastIndex) "],\n" else "]\n")
            }
            sb.append("  },\n")
        }

        /**
         * One live case: what happens to g at which frame ([events]), and per frame whether V is wanted, in
         * (placed, covered) and in the song, the mix X and the vocal V.
         */
        private class Case(
            val name: String,
            val frames: Int,
            val initialGain: Float,
            val events: Map<Int, Event>,
            val want: (Int) -> Boolean,
            val inVocal: (Int) -> Boolean = { true },
            val inSong: (Int) -> Boolean = { true },
            val vocalShare: Float = 0.6f,
        )

        private sealed interface Event {
            fun json(): String

            data class CutIn(val target: Float) : Event {
                override fun json() = "{\"op\": \"cutIn\", \"target\": ${f(target)}}"
            }

            data class Ramp(val target: Float, val ms: Int, val curve: SingRampCurve) : Event {
                override fun json() = "{\"op\": \"ramp\", \"target\": ${f(target)}, \"ms\": $ms, \"curve\": \"${curve.name}\"}"
            }

            data class Set(val gain: Float) : Event {
                override fun json() = "{\"op\": \"set\", \"gain\": ${f(gain)}}"
            }
        }

        private fun liveCases(): List<Case> = listOf(
            Case(
                name = "cut in from the mix to the default level, V in throughout",
                frames = 260,
                initialGain = 1f,
                events = mapOf(10 to Event.CutIn(SingGainCurve.DEFAULT_GAIN)),
                want = { it >= 10 },
            ),
            Case(
                name = "slider moves: linear 20 ms ramps, then to silence",
                frames = 160,
                initialGain = SingGainCurve.DEFAULT_GAIN,
                events = mapOf(
                    0 to Event.Set(SingGainCurve.DEFAULT_GAIN),
                    40 to Event.Ramp(0.5f, SingLiveMixCore.SLIDER_RAMP_MS, SingRampCurve.Linear),
                    43 to Event.Ramp(0f, SingLiveMixCore.SLIDER_RAMP_MS, SingRampCurve.Linear),
                    100 to Event.Ramp(1f, SingLiveMixCore.SLIDER_RAMP_MS, SingRampCurve.Linear),
                ),
                want = { true },
            ),
            Case(
                name = "Sing off: ease in-out back to the mix",
                frames = 200,
                initialGain = SingGainCurve.DEFAULT_GAIN,
                events = mapOf(5 to Event.Ramp(1f, SingLiveMixCore.CUT_OUT_GLIDE_MS, SingRampCurve.EaseInOut)),
                want = { true },
            ),
            Case(
                name = "a gap in V: the original vocal glides back in and out",
                frames = 200,
                initialGain = 0f,
                events = mapOf(0 to Event.Set(0f)),
                // The caller wants V where it's in for at least the ramp ahead (24 frames at 200 Hz).
                want = { it < 60 - 24 || it >= 120 },
                inVocal = { it < 60 || it >= 120 },
            ),
            Case(
                name = "V not readable while a > 0: a drops to 0 at once",
                frames = 120,
                initialGain = 0.3f,
                events = mapOf(0 to Event.Set(0.3f)),
                want = { it !in 50..79 },
                inVocal = { it !in 50..79 },
            ),
            Case(
                name = "frames outside the song pass through, a keeps ramping",
                frames = 120,
                initialGain = 0f,
                events = mapOf(0 to Event.Set(0f)),
                want = { it >= 0 },
                inSong = { it in 10..99 },
                vocalShare = 1f,
            ),
            Case(
                name = "loud mix: X − s·V clips to full scale",
                frames = 80,
                initialGain = 0f,
                events = mapOf(0 to Event.Set(0f)),
                want = { true },
                vocalShare = -0.9f,
            ),
        )

        private fun mixAt(n: Int, case: Case): FloatArray {
            val amp = if (case.vocalShare < 0f) 0.95f else 0.8f
            val xl = round4(amp * sin(n * 0.37f))
            val xr = round4(amp * cos(n * 0.23f))
            val vl = round4(case.vocalShare * xl)
            val vr = round4(case.vocalShare * xr)
            return floatArrayOf(xl, xr, vl, vr)
        }

        private fun live(sb: StringBuilder, case: Case) {
            val core = SingLiveMixCore()
            core.configure(RATE)
            core.setGain(case.initialGain)
            val x = StringBuilder()
            val v = StringBuilder()
            val out = StringBuilder()
            val out16 = StringBuilder()
            val gains = StringBuilder()
            val avail = StringBuilder()
            val want = StringBuilder()
            val inVocal = StringBuilder()
            val inSong = StringBuilder()
            for (n in 0 until case.frames) {
                when (val e = case.events[n]) {
                    is Event.CutIn -> core.cutIn(e.target)
                    is Event.Ramp -> core.startRamp(e.target, e.ms, e.curve)
                    is Event.Set -> core.setGain(e.gain)
                    null -> Unit
                }
                val w = case.want(n)
                val iv = case.inVocal(n)
                val isg = case.inSong(n)
                want.append(if (w) '1' else '0')
                inVocal.append(if (iv) '1' else '0')
                inSong.append(if (isg) '1' else '0')
                val (xl, xr, vl, vr) = mixAt(n, case).toList()
                val s = core.step(w, iv, isg)
                val ol: Float
                val or: Float
                val ol16: Short
                val or16: Short
                if (s == SingLiveMixCore.PASS) {
                    ol = xl
                    or = xr
                    ol16 = SingLiveMixCore.clip16(xl * 32768f)
                    or16 = SingLiveMixCore.clip16(xr * 32768f)
                } else {
                    ol = SingLiveMixCore.mixFloat(xl, s, vl)
                    or = SingLiveMixCore.mixFloat(xr, s, vr)
                    ol16 = SingLiveMixCore.mix16(xl, s, vl)
                    or16 = SingLiveMixCore.mix16(xr, s, vr)
                }
                val sep = if (n == 0) "" else ", "
                x.append(sep).append(f(xl)).append(", ").append(f(xr))
                v.append(sep).append(f(vl)).append(", ").append(f(vr))
                out.append(sep).append(f(ol)).append(", ").append(f(or))
                out16.append(sep).append(ol16).append(", ").append(or16)
                gains.append(sep).append(f(core.gain))
                avail.append(sep).append(f(core.availability))
            }
            sb.append("    {\n")
            sb.append("      \"name\": \"").append(case.name).append("\",\n")
            sb.append("      \"frames\": ").append(case.frames).append(",\n")
            sb.append("      \"initialGain\": ").append(f(case.initialGain)).append(",\n")
            sb.append("      \"events\": {")
                .append(case.events.entries.sortedBy { it.key }.joinToString(", ") { "\"${it.key}\": ${it.value.json()}" })
                .append("},\n")
            sb.append("      \"want\": \"").append(want).append("\",\n")
            sb.append("      \"inVocal\": \"").append(inVocal).append("\",\n")
            sb.append("      \"inSong\": \"").append(inSong).append("\",\n")
            sb.append("      \"mix\": [").append(x).append("],\n")
            sb.append("      \"vocal\": [").append(v).append("],\n")
            sb.append("      \"gain\": [").append(gains).append("],\n")
            sb.append("      \"availability\": [").append(avail).append("],\n")
            sb.append("      \"out\": [").append(out).append("],\n")
            sb.append("      \"out16\": [").append(out16).append("]\n")
            sb.append("    }")
        }

        private fun round4(v: Float): Float = (v * 10_000f).roundToInt() / 10_000f

        /** A float as the shortest decimal that reads back as the same float. */
        private fun f(v: Float): String = v.toString()

        private fun f(v: Double): String = v.toString()
    }
}
