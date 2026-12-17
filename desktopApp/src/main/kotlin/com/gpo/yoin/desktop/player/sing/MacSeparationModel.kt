package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.shared.sing.dsp.LyraSingSpec
import com.gpo.yoin.shared.sing.dsp.SeparationModel
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Lyra-Sing-Lite for the Mac: the Core ML package iOS ships (iosApp/OnDemandResources/LyraSingLite.mlpackage.zip),
 * bundled in the app's resources and pinned by its SHA-256 ([PINNED_SHA256], the same as iOS's SingModels.swift). On
 * first use the zip is checked, unpacked into [dir] and compiled there by Core ML ([SingNative.openModel]); later
 * launches load the compiled model. One model for the app, opened on the first Sing and kept (Core ML's memory is
 * the model's weights, ~8 MB, and its working buffers).
 */
class MacSeparationModel(
    private val native: SingNative,
    /** The bundled zip; null when the app has none (a build without the Swift library's resources). */
    private val zip: File?,
    private val dir: File,
    private val expectedSha256: String = PINNED_SHA256,
) {
    private var model: SeparationModel? = null

    /** What the cache keys its tracks by: another model's vocal is another track. */
    val modelId: String get() = expectedSha256

    /** The model, loaded on the first call (slow: a check, an unzip and a Core ML compile the very first time). */
    @Synchronized
    fun ensure(): SeparationModel {
        model?.let { return it }
        val source = zip?.takeIf { it.isFile } ?: throw IOException("the Sing model isn't in this build")
        val home = File(dir, expectedSha256.take(16))
        val pkg = File(home, PACKAGE_NAME)
        if (!File(pkg, "Manifest.json").isFile) {
            val sha = sha256(source)
            if (!sha.equals(expectedSha256, ignoreCase = true)) throw IOException("the bundled Sing model doesn't match its checksum")
            // Anything older (another model) goes; the new one is unpacked beside and moved in whole.
            dir.listFiles()?.filter { it != home }?.forEach { it.deleteRecursively() }
            home.mkdirs()
            val tmp = File(home, "$PACKAGE_NAME.unzip")
            tmp.deleteRecursively()
            unzip(source, tmp)
            val unpacked = File(tmp, PACKAGE_NAME).takeIf { it.isDirectory } ?: throw IOException("the Sing model zip has no $PACKAGE_NAME")
            pkg.deleteRecursively()
            if (!unpacked.renameTo(pkg)) throw IOException("could not move the Sing model in")
            tmp.deleteRecursively()
        }
        val opened = native.openModel(pkg, home)
        // Core ML prepares the model for the Neural Engine on its first prediction (seconds, the first time on a Mac):
        // that's done here, with the model, not on the song's first chunk.
        val t0 = System.nanoTime()
        opened.run(FloatArray(LyraSingSpec.CHUNK_FLOATS), FloatArray(LyraSingSpec.CHUNK_FLOATS))
        warmupMs = (System.nanoTime() - t0) / 1_000_000
        return opened.also { model = it }
    }

    /** How long the warm-up prediction took (ms; −1 before), for the log. */
    @Volatile var warmupMs = -1L
        private set

    @Synchronized
    fun close() {
        model?.close()
        model = null
    }

    companion object {
        /** iOS's SingModels.swift `zipSha256` for LyraSingLite.mlpackage.zip. */
        const val PINNED_SHA256 = "be119ab07979f9708c7f1a0212d340d618a2646531f40b18b91b2d52a1cb63f8"
        const val ZIP_NAME = "LyraSingLite.mlpackage.zip"
        const val PACKAGE_NAME = "LyraSingLite.mlpackage"

        /** The zip in the app's resources (`compose.application.resources.dir`), or `-Dyoin.singModelZip`. */
        fun bundledZip(): File? = (
            System.getProperty("yoin.singModelZip")
                ?: System.getProperty("compose.application.resources.dir")?.let { File(it, ZIP_NAME).path }
            )?.let(::File)

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** Unpacks [zip] into [into], refusing entries that would land outside it. */
        internal fun unzip(zip: File, into: File) {
            into.mkdirs()
            val root = into.canonicalFile
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name.startsWith("__MACOSX/")) continue
                    val out = File(root, e.name).canonicalFile
                    if (!out.path.startsWith(root.path + File.separator)) throw IOException("bad entry in the Sing model zip")
                    if (e.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile.mkdirs()
                        out.outputStream().use { z.copyTo(it) }
                    }
                }
            }
        }
    }
}
