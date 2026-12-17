package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.shared.sing.dsp.LyraSingSpec
import com.gpo.yoin.shared.sing.dsp.SeparationModel
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Lyra-Sing-Lite for Windows (YOI-139, groundwork: nothing opens it yet): the fp32 ONNX export
 * (desktopApp/sing-model/lyra_sing_lite_fp32.onnx, the model Android's parity test checks against Prism's Python
 * onnxruntime), on ONNX Runtime's CPU kernels. It is bundled with the Windows app only and pinned by its SHA-256
 * ([PINNED_SHA256]), checked once before the first load, as the Mac checks its Core ML zip ([MacSeparationModel]).
 *
 * ONNX Runtime (MIT) is compile-only in the app for now: a build without it on the classpath fails [ensure] with an
 * [IOException], as a build without the model file does, so Sing simply isn't offered.
 *
 * Speed (fp32, one chunk = 1.86 s of song): ~100 ms on 4 threads of an M3 Max, ~370 ms on one, so 5–19× real time.
 */
class OnnxSeparationModel(
    /** The model file; null when the build has none. */
    private val file: File?,
    private val expectedSha256: String = PINNED_SHA256,
    private val threads: Int = defaultThreads(),
) {
    private var model: SeparationModel? = null

    /** What the cache keys its tracks by: another model's vocal is another track. */
    val modelId: String get() = expectedSha256

    /** How long the warm-up prediction took (ms; −1 before), for the log. */
    @Volatile var warmupMs = -1L
        private set

    /** The model, loaded on the first call (its checksum checked first). Throws [IOException] when it can't be. */
    @Synchronized
    fun ensure(): SeparationModel {
        model?.let { return it }
        val source = file?.takeIf { it.isFile } ?: throw IOException("the Sing model isn't in this build")
        val sha = MacSeparationModel.sha256(source)
        if (!sha.equals(expectedSha256, ignoreCase = true)) throw IOException("the bundled Sing model doesn't match its checksum")
        val opened = try {
            OrtModel.open(source, threads)
        } catch (e: LinkageError) {
            throw IOException("ONNX Runtime isn't in this build", e)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("ONNX Runtime could not load the Sing model: ${e.message}", e)
        }
        val t0 = System.nanoTime()
        opened.run(FloatArray(LyraSingSpec.CHUNK_FLOATS), FloatArray(LyraSingSpec.CHUNK_FLOATS))
        warmupMs = (System.nanoTime() - t0) / 1_000_000
        return opened.also { model = it }
    }

    @Synchronized
    fun close() {
        model?.close()
        model = null
    }

    companion object {
        /** SHA-256 of desktopApp/sing-model/lyra_sing_lite_fp32.onnx (lyra-sing-lite artifacts, 2026-11-23). */
        const val PINNED_SHA256 = "e475d5992091378f0eec4c99ea63e4d7b9abca72d3ef4d396f09a864544bf03e"
        const val FILE_NAME = "lyra_sing_lite_fp32.onnx"

        /** The model in the app's resources (`compose.application.resources.dir`/sing), or `-Dyoin.singOnnx`. */
        fun bundledFile(): File? = (
            System.getProperty("yoin.singOnnx")
                ?: System.getProperty("compose.application.resources.dir")?.let { File(it, "sing/$FILE_NAME").path }
            )?.let(::File)

        /** Half the cores, 1–4: the song keeps playing and the UI keeps drawing while the model runs. */
        fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    }
}

/** The ONNX Runtime session (kept apart so nothing loads ONNX Runtime's classes before [OnnxSeparationModel.ensure]). */
private class OrtModel private constructor(
    private val environment: ai.onnxruntime.OrtEnvironment,
    private val session: ai.onnxruntime.OrtSession,
) : SeparationModel {
    private val shape = longArrayOf(1, LyraSingSpec.MODEL_CHANNELS.toLong(), LyraSingSpec.MODEL_BINS.toLong(), LyraSingSpec.CHUNK_FRAMES.toLong())
    private val inputName = session.inputNames.firstOrNull() ?: LyraSingSpec.INPUT_NAME

    /** The input, direct, so the tensor wraps it instead of copying ~2 MB a chunk. */
    private val input: FloatBuffer = ByteBuffer.allocateDirect(LyraSingSpec.CHUNK_FLOATS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    @Volatile private var open = true

    @Synchronized
    override fun run(input: FloatArray, output: FloatArray) {
        check(open) { "model closed" }
        require(input.size == LyraSingSpec.CHUNK_FLOATS && output.size == LyraSingSpec.CHUNK_FLOATS)
        this.input.clear()
        this.input.put(input)
        this.input.rewind()
        ai.onnxruntime.OnnxTensor.createTensor(environment, this.input, shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val out = (result.get(0) as ai.onnxruntime.OnnxTensor).floatBuffer
                out.get(output)
            }
        }
    }

    @Synchronized
    override fun close() {
        if (!open) return
        open = false
        session.close()
    }

    companion object {
        fun open(model: File, threads: Int): OrtModel {
            val environment = ai.onnxruntime.OrtEnvironment.getEnvironment()
            runCatching { environment.setTelemetry(false) }
            val session = ai.onnxruntime.OrtSession.SessionOptions().use { options ->
                options.setOptimizationLevel(ai.onnxruntime.OrtSession.SessionOptions.OptLevel.ALL_OPT)
                options.setIntraOpNumThreads(threads)
                options.setInterOpNumThreads(1)
                environment.createSession(model.absolutePath, options)
            }
            return OrtModel(environment, session)
        }
    }
}
