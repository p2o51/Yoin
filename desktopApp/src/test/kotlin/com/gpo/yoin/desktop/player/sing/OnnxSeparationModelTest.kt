package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.shared.sing.dsp.LyraSingSpec
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * Windows Sing's model (YOI-139): the bundled fp32 ONNX export, checked by its pinned SHA-256 and run on ONNX
 * Runtime's CPU kernels, against reference outputs from Prism's Python onnxruntime 1.32 for the same input. Skipped
 * when the model file isn't there (`-Dyoin.singOnnx`, set by the build). Prints the time per chunk on this machine.
 */
class OnnxSeparationModelTest {
    private val modelFile: File? = System.getProperty("yoin.singOnnx")?.let(::File)?.takeIf { it.isFile }

    @Test
    fun theBundledModelMatchesItsPin() {
        val file = modelFile
        assumeTrue("no Sing ONNX model", file != null)
        assertEquals(OnnxSeparationModel.PINNED_SHA256, MacSeparationModel.sha256(file!!))
    }

    @Test
    fun aModelThatIsntThePinnedOneIsRefused() {
        val dir = Files.createTempDirectory("sing-onnx").toFile()
        try {
            val fake = File(dir, OnnxSeparationModel.FILE_NAME).apply { writeText("not a model") }
            val failure = runCatching { OnnxSeparationModel(fake).ensure() }.exceptionOrNull()
            assertTrue(failure is IOException, "refused: $failure")
            assertTrue(runCatching { OnnxSeparationModel(null).ensure() }.exceptionOrNull() is IOException, "no file: unavailable")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun runsTheModelAsPythonOnnxRuntimeDoes() {
        val file = modelFile
        assumeTrue("no Sing ONNX model", file != null)
        val holder = OnnxSeparationModel(file)
        val model = holder.ensure()
        try {
            assertSame(model, holder.ensure(), "loaded once")
            val input = FloatArray(LyraSingSpec.CHUNK_FLOATS) { i -> (0.05 * abs(sin(i * 0.001)) + 0.01 * cos(i * 0.37)).toFloat() }
            val output = FloatArray(LyraSingSpec.CHUNK_FLOATS)
            model.run(input, output)
            var sum = 0.0
            var sq = 0.0
            for (v in output) {
                assertTrue(v.isFinite())
                sum += v
                sq += v.toDouble() * v
            }
            // Python: onnxruntime 1.32.0, CPUExecutionProvider, the same input (see the formula above).
            assertEquals(14979.583759302623, sum, 14979.58 * 1e-3, "sum")
            assertEquals(24.476349333104526, sqrt(sq), 24.48 * 1e-3, "L2")
            assertEquals(0.004001454915851355, output[1000].toDouble(), 2e-5)
            assertEquals(0.021453017368912697, output[65536].toDouble(), 2e-5)
            assertEquals(0.05167043209075928, output[400000].toDouble(), 2e-5)

            val runs = 5
            val t0 = System.nanoTime()
            repeat(runs) { model.run(input, output) }
            val ms = (System.nanoTime() - t0) / 1e6 / runs
            val songSeconds = LyraSingSpec.DEFAULT_STEP_FRAMES * LyraSingSpec.HOP.toDouble() / LyraSingSpec.CORE_RATE
            println(
                "[OnnxSeparationModelTest] ${System.getProperty("os.name")}, ${Runtime.getRuntime().availableProcessors()} cores, " +
                    "${OnnxSeparationModel.defaultThreads()} threads: warm-up ${holder.warmupMs} ms, " +
                    "${"%.1f".format(ms)} ms/chunk (${"%.1f".format(songSeconds * 1000 / ms)}x real time)",
            )
        } finally {
            holder.close()
        }
    }
}
