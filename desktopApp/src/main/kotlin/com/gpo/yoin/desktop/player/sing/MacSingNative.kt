package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.mac.YoinMac
import com.gpo.yoin.desktop.mac.YoinMacLib
import com.gpo.yoin.desktop.mac.takeString
import com.gpo.yoin.shared.sing.SingRampCurve
import com.gpo.yoin.shared.sing.dsp.SeparationModel
import java.io.File
import java.io.IOException

/**
 * What Sing needs from libYoinMacPlayer (mac/YoinMacPlayer/Sources/YoinMacPlayer/Sing, Exports.swift's Sing section):
 * Lyra-Sing-Lite on Core ML, a decoder for the song's file, and the live tap on the AV engine's items, which reads the
 * vocal track this side writes and takes the vocal out of what plays. A seam: tests pass a fake.
 */
interface SingNative {
    /** Compiles (once, into [compiledDir]) and loads the `.mlpackage` at [packageDir]. Throws when Core ML can't. */
    fun openModel(packageDir: File, compiledDir: File): SeparationModel

    /** A decoder for the local file [fileUri] (`file:`; AVAssetReader reads no network URL) from [startMs] on. */
    fun openDecoder(fileUri: String, startMs: Long): SingDecoderHandle

    /**
     * Binds the song the AV engine plays as [item] (its queue URL) to the vocal track [track] ([sampleRate], [frames]):
     * the tap of that item reads it from now on, nothing ready until [markReady]. Returns the bind's id.
     */
    fun bind(item: String, track: File, sampleRate: Int, frames: Int): Long

    /** Frames [from, to) of bind [id]'s track are written (whole blocks count); ignored once another song is bound. */
    fun markReady(id: Long, from: Int, to: Int)

    fun unbind()

    /** Sing on: the AV engine's items carry the live tap (the ones already queued too). */
    fun setArmed(on: Boolean)

    /**
     * The vocal level: the gain heads for [gain] over [rampMs] along [curve]. [cutIn]: the next tap to take the vocal out
     * starts at 1 (the mix) and glides down (Sing just turned on, or a new song).
     */
    fun setLevel(gain: Float, rampMs: Int, curve: SingRampCurve, cutIn: Boolean = false)

    /** Bit 0: a song is bound; bit 1: its tap has taken the vocal out. */
    fun status(): Int

    /** The playing item's tap, for the log (blocking up to a second); null when there's no answer. */
    fun describe(): String?
}

/** One open decoder ([SingNative.openDecoder]). */
interface SingDecoderHandle : AutoCloseable {
    val sampleRate: Int

    /** The song's length as the file says (frames), −1 when it doesn't. */
    val estimatedFrames: Long

    /**
     * Up to [max] frames into [left]/[right] (mono comes twice). Returns (first frame, count); count 0 at the end of the
     * stream, the first frame then being where the song ends. Throws [IOException] when the file can't be read.
     */
    fun read(left: FloatArray, right: FloatArray, max: Int): Pair<Long, Int>
}

/** [SingNative] over the Swift library. */
class JnaSingNative(private val lib: YoinMacLib) : SingNative {
    override fun openModel(packageDir: File, compiledDir: File): SeparationModel {
        val handle = lib.yoin_sing_model_open(packageDir.absolutePath, compiledDir.absolutePath, COMPUTE_ALL)
        if (handle <= 0) throw IOException("Core ML could not load the Sing model")
        return object : SeparationModel {
            @Volatile private var open = true

            override fun run(input: FloatArray, output: FloatArray) {
                check(open) { "model closed" }
                val r = lib.yoin_sing_model_run(handle, input, output)
                if (r != 0) throw IOException("Core ML prediction failed ($r)")
            }

            override fun close() {
                if (!open) return
                open = false
                lib.yoin_sing_model_close(handle)
            }
        }
    }

    override fun openDecoder(fileUri: String, startMs: Long): SingDecoderHandle {
        val handle = lib.yoin_sing_decoder_open(fileUri, startMs)
        if (handle <= 0) throw IOException("the song's file can't be decoded")
        return object : SingDecoderHandle {
            override val sampleRate: Int = lib.yoin_sing_decoder_rate(handle)
            override val estimatedFrames: Long = lib.yoin_sing_decoder_estimated_frames(handle)
            private val start = LongArray(1)

            override fun read(left: FloatArray, right: FloatArray, max: Int): Pair<Long, Int> {
                val n = lib.yoin_sing_decoder_read(handle, left, right, minOf(max, left.size, right.size), start)
                if (n < 0) throw IOException("decoding failed")
                return start[0] to n
            }

            override fun close() = lib.yoin_sing_decoder_close(handle)
        }
    }

    override fun bind(item: String, track: File, sampleRate: Int, frames: Int): Long {
        val id = lib.yoin_sing_bind(item, track.absolutePath, sampleRate, frames.toLong())
        if (id <= 0) throw IOException("the vocal track could not be bound ($id)")
        return id
    }

    override fun markReady(id: Long, from: Int, to: Int) = lib.yoin_sing_mark_ready(id, from.toLong(), to.toLong())

    override fun unbind() = lib.yoin_sing_unbind()

    override fun setArmed(on: Boolean) = lib.yoin_sing_set_armed(if (on) 1 else 0)

    override fun setLevel(gain: Float, rampMs: Int, curve: SingRampCurve, cutIn: Boolean) =
        lib.yoin_sing_set_level(gain, rampMs, curve.ordinal, if (cutIn) 1 else 0)

    override fun status(): Int = lib.yoin_sing_status()

    override fun describe(): String? = lib.takeString(lib.yoin_sing_describe(1))

    companion object {
        /** MLComputeUnits.all: the Neural Engine, the GPU and the CPU, as Core ML sees fit. */
        private const val COMPUTE_ALL = 0

        /** The Swift library's, when it's loaded and has the Sing calls (an older build doesn't). */
        fun loadOrNull(): JnaSingNative? {
            val lib = YoinMac.lib ?: return null
            return try {
                lib.yoin_sing_status()
                JnaSingNative(lib)
            } catch (e: UnsatisfiedLinkError) {
                System.err.println("[Sing] libYoinMacPlayer has no Sing calls: ${e.message}")
                null
            }
        }
    }
}
