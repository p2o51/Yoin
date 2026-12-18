package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.shared.sing.SingRampCurve
import com.gpo.yoin.shared.sing.dsp.SeparationModel
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.sin

/** A song in memory, decoded the way the Swift decoder does it: from any place, mono twice, (end, 0) at the end. */
class FakeSong(val rate: Int = 44_100, seconds: Double = 30.0, val estimated: Long? = null) {
    val frames = (rate * seconds).toInt()
    val samples = FloatArray(frames) { i ->
        val t = i.toDouble() / rate
        (0.3 * sin(2 * PI * 220 * t) + 0.2 * sin(2 * PI * 330 * t + 0.4) * sin(2 * PI * 0.5 * t)).toFloat()
    }
}

class FakeSingNative(private val songs: Map<String, FakeSong> = emptyMap()) : SingNative {
    val opens = mutableListOf<Pair<String, Long>>()
    val binds = mutableListOf<Triple<Long, String, Int>>()
    val marks = mutableListOf<Triple<Long, Int, Int>>()
    val levels = mutableListOf<String>()
    @Volatile var isArmed = false
        private set
    @Volatile var bound = false
    var models = 0
    private var nextId = 1L

    /** Each model call: the vocal is half the mix (anything goes, as long as it's deterministic). */
    override fun openModel(packageDir: File, compiledDir: File): SeparationModel {
        models++
        return object : SeparationModel {
            override fun run(input: FloatArray, output: FloatArray) {
                for (i in input.indices) output[i] = input[i] * 0.5f
            }
        }
    }

    @Synchronized
    override fun openDecoder(fileUri: String, startMs: Long): SingDecoderHandle {
        opens += fileUri to startMs
        val song = songs.entries.firstOrNull { fileUri.endsWith(it.key) }?.value ?: throw IOException("no such file")
        return object : SingDecoderHandle {
            override val sampleRate = song.rate
            override val estimatedFrames = song.estimated ?: song.frames.toLong()
            private var at = (startMs * song.rate / 1000).coerceAtMost(song.frames.toLong()).toInt()

            override fun read(left: FloatArray, right: FloatArray, max: Int): Pair<Long, Int> {
                val n = minOf(max, song.frames - at)
                if (n <= 0) return song.frames.toLong() to 0
                System.arraycopy(song.samples, at, left, 0, n)
                System.arraycopy(song.samples, at, right, 0, n)
                val start = at.toLong()
                at += n
                return start to n
            }

            override fun close() {}
        }
    }

    @Synchronized
    override fun bind(item: String, track: File, sampleRate: Int, frames: Int): Long {
        val id = nextId++
        binds += Triple(id, item, frames)
        bound = true
        return id
    }

    @Synchronized
    override fun markReady(id: Long, from: Int, to: Int) {
        marks += Triple(id, from, to)
    }

    override fun unbind() {
        bound = false
    }

    override fun setArmed(on: Boolean) {
        isArmed = on
    }

    @Synchronized
    override fun setLevel(gain: Float, rampMs: Int, curve: SingRampCurve, cutIn: Boolean) {
        levels += "${"%.2f".format(gain)}/$rampMs/$curve${if (cutIn) "/cutIn" else ""}"
    }

    override fun status(): Int = if (bound) 1 else 0

    override fun describe(): String? = null

    /** The frames marked ready for bind [id], merged. */
    @Synchronized
    fun markedFrames(id: Long): Int {
        val set = com.gpo.yoin.shared.sing.dsp.IntervalSet()
        marks.filter { it.first == id }.forEach { set.add(it.second, it.third) }
        return set.ranges().sumOf { it.second - it.first }
    }
}
