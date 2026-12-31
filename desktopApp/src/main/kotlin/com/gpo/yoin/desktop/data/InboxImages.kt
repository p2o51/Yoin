package com.gpo.yoin.desktop.data

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * Screenshots and photos in the Inbox (Android `InboxImages`, YOI-97): each one picked, dropped or pasted is copied into
 * Yoin's own Inbox picture folder ([dir]), made no larger than it needs to be ([MAX_WIDTH], [MAX_PIXELS],
 * [MAX_KEPT_BYTES]) and kept as a picture entry. Decoded with Skia (what Compose draws with), so PNG, JPEG, WebP, GIF and
 * BMP come in as they are; HEIC, HEIF, TIFF and AVIF go through [convert] first (on a Mac ImageIO turns them into a
 * JPEG; elsewhere they are refused as [Imported.Unsupported]). The copy lives as long as an entry refers to it
 * ([sweep]), as an audio file's does. The words in it are read afterwards (InboxPictureReading: on a Mac).
 */
class InboxImageFiles(
    private val dir: Path?,
    /** Writes the picture at the first path as a JPEG at the second; false when it can't. Null: no converter here. */
    private val convert: ((Path, Path) -> Boolean)? = null,
) {
    /** The picture kept, or why not. */
    sealed interface Imported {
        data class Kept(val entry: InboxEntryRecord) : Imported
        data object NotImage : Imported
        data object TooLarge : Imported
        data object Failed : Imported

        /** A kind of picture this computer can't open (HEIC off the Mac). */
        data object Unsupported : Imported
    }

    /** A picture file from this computer ([origin]: picked or dropped). */
    fun import(source: Path, origin: String, now: Long): Imported {
        val name = source.fileName?.toString()
        val size = runCatching { Files.size(source) }.getOrElse { return Imported.Failed }
        if (size > MAX_INPUT_BYTES) return Imported.TooLarge
        val converted = name?.let(::extensionOf) in CONVERTED
        if (converted) return importConverted(source, name, origin, now)
        val bytes = runCatching { Files.readAllBytes(source) }.getOrElse { return Imported.Failed }
        val kept = importBytes(bytes, name, origin, now)
        // A picture Skia can't open by its looks (a HEIC named .jpg): ImageIO may.
        return if (kept == Imported.NotImage && convert != null) importConverted(source, name, origin, now) else kept
    }

    /** [source] turned into a JPEG by [convert], then kept as that. */
    private fun importConverted(source: Path, name: String?, origin: String, now: Long): Imported {
        val convert = convert ?: return Imported.Unsupported
        val temp = runCatching { Files.createTempFile("yoin-picture", ".jpg") }.getOrElse { return Imported.Failed }
        return try {
            if (!convert(source, temp)) return Imported.NotImage
            val bytes = runCatching { Files.readAllBytes(temp) }.getOrElse { return Imported.Failed }
            importBytes(bytes, name, origin, now)
        } finally {
            runCatching { Files.deleteIfExists(temp) }
        }
    }

    /**
     * A picture's encoded bytes ([name] as it came, if it had one: "Screenshot 2026-12-16…" says what it is). A picture
     * pasted from the clipboard is a screenshot (what one copies there, ⇧⌘⌃4); a file keeps Android's rule.
     */
    fun importBytes(bytes: ByteArray, name: String?, origin: String, now: Long): Imported {
        if (bytes.isEmpty()) return Imported.Failed
        if (bytes.size > MAX_INPUT_BYTES) return Imported.TooLarge
        val dir = dir ?: return Imported.Failed
        val image = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return Imported.NotImage
        return image.use { img ->
            if (img.width <= 0 || img.height <= 0) return@use Imported.NotImage
            val format = formatOf(bytes)
            runCatching {
                Files.createDirectories(dir)
                val stem = UUID.randomUUID().toString()
                val fits = img.width <= MAX_WIDTH && img.width.toLong() * img.height <= MAX_PIXELS && bytes.size <= MAX_KEPT_BYTES
                val (file, w, h) = if (fits && format != null) {
                    Triple(dir.resolve("$stem.$format").also { Files.write(it, bytes) }, img.width, img.height)
                } else {
                    val scale = minOf(1.0, MAX_WIDTH.toDouble() / img.width, sqrt(MAX_PIXELS.toDouble() / (img.width.toLong() * img.height)))
                    val tw = (img.width * scale).roundToInt().coerceAtLeast(1)
                    val th = (img.height * scale).roundToInt().coerceAtLeast(1)
                    val png = format == "png"
                    val data = Surface.makeRasterN32Premul(tw, th).use { surface ->
                        Paint().use { paint ->
                            surface.canvas.drawImageRect(
                                img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeWH(tw.toFloat(), th.toFloat()),
                                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), paint, true,
                            )
                        }
                        surface.makeImageSnapshot().use { snap ->
                            snap.encodeToData(if (png) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, JPEG_QUALITY)
                        }
                    } ?: error("not encoded")
                    Triple(dir.resolve("$stem.${if (png) "png" else "jpg"}").also { Files.write(it, data.bytes) }, tw, th)
                }
                val record = InboxImageRecord(
                    fileUrl = file.toUri().toString(), width = w, height = h, contentHash = sha256(bytes),
                    screenshot = (origin == InboxEntries.ORIGIN_PASTED && name == null) ||
                        looksLikeScreenshot(name, format, img.width, img.height),
                )
                Imported.Kept(
                    InboxEntryRecord(
                        kind = InboxEntries.KIND_IMAGE, title = name?.substringBeforeLast('.')?.trim().orEmpty(), artist = "",
                        origin = origin, addedAt = now, image = record,
                    ),
                )
            }.getOrElse { Imported.Failed }
        }
    }

    /** Deletes kept pictures no entry refers to ([referenced]: the entries' file URLs), older than [graceMs]. */
    fun sweep(referenced: Set<String>, now: Long, graceMs: Long = GRACE_MS) {
        val dir = dir?.takeIf { Files.isDirectory(it) } ?: return
        runCatching {
            Files.list(dir).use { files ->
                files.filter { f ->
                    f.toUri().toString() !in referenced && now - Files.getLastModifiedTime(f).toMillis() > graceMs
                }.forEach { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }

    /** Deletes one kept copy. */
    fun delete(fileUrl: String) {
        runCatching { Files.deleteIfExists(Path.of(URI(fileUrl))) }
    }

    /** Whether a kept copy is still there. */
    fun exists(fileUrl: String): Boolean = runCatching { Files.exists(Path.of(URI(fileUrl))) }.getOrDefault(false)

    companion object {
        const val GRACE_MS: Long = 30_000L

        /** The largest picture taken in (Android's). */
        const val MAX_INPUT_BYTES: Long = 40L * 1024 * 1024

        /** Kept no wider than this (Android's: a phone screenshot's width, text still sharp). */
        const val MAX_WIDTH: Int = 1600

        /** Kept no larger than this many pixels (a long scrolling screenshot at 1440 wide fits). */
        const val MAX_PIXELS: Long = 16L * 1024 * 1024

        /** A copy kept as it came is no larger than this. */
        const val MAX_KEPT_BYTES: Long = 12L * 1024 * 1024

        /** Most pictures taken in at once (a drop or a pick of many): the free Inbox holds ten things. */
        const val MAX_AT_ONCE: Int = 10

        private const val JPEG_QUALITY = 90

        /** The kinds Skia decodes, by extension. */
        val EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

        /** The kinds only a converter opens (ImageIO on a Mac): an iPhone's photos, scans. */
        val CONVERTED = setOf("heic", "heif", "hif", "avif", "tif", "tiff")

        /** A picture by its name: one Skia opens, or one a converter may (refused with a message where there's none). */
        fun isImageName(name: String): Boolean = extensionOf(name).let { it in EXTENSIONS || it in CONVERTED }

        private fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

        private val SCREENSHOT_NAMES = listOf("screenshot", "screen_shot", "screen shot", "截屏", "截图", "螢幕截圖", "スクリーンショット", "スクショ", "capture")

        /** By its name ("Screenshot 2026-12-16 at…", "截屏2026-…"), else by its kind and shape (a tall PNG; Android's rule). */
        fun looksLikeScreenshot(name: String?, format: String?, width: Int, height: Int): Boolean {
            val n = name?.lowercase(Locale.ROOT).orEmpty()
            if (SCREENSHOT_NAMES.any { it in n }) return true
            return (format == "png" || format == "webp") && height >= width * 1.6
        }

        /** The format a copy kept as it came is saved as, from its first bytes (null: re-encoded). */
        internal fun formatOf(bytes: ByteArray): String? = when {
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() -> "png"
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "jpg"
            bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
            else -> null
        }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
