package com.gpo.yoin.desktop.mac

import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordBreaker
import java.nio.file.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The Inbox's pictures on the Mac (YOI-97 on desktop), through the Swift library (mac/YoinMacPlayer TextReading.swift):
 * the words in a picture read with Vision (on this Mac: nothing generated, nothing uploaded), macOS's word breaks for
 * 选词, and HEIC / HEIF / TIFF turned into a JPEG with ImageIO. Every call blocks: never on the UI thread. A library
 * built before these calls existed throws on the first one, which counts as "not here".
 */
class MacPictures(private val lib: YoinMacLib) {

    @Serializable
    private data class Read(val width: Int = 0, val height: Int = 0, val lines: List<Line> = emptyList())

    @Serializable
    private data class Line(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val confidence: Double = 1.0,
    )

    /** The lines Vision reads in [languages] (BCP 47, most wanted first); null when it couldn't read the picture. */
    fun read(path: Path, languages: List<String>): List<OcrLine>? {
        val raw = lib.takeString(lib.yoin_text_read(path.toAbsolutePath().toString(), languages.joinToString(","))) ?: return null
        val read = runCatching { json.decodeFromString(Read.serializer(), raw) }.getOrNull() ?: return null
        return read.lines.map { OcrLine(it.text, it.left, it.top, it.right, it.bottom, it.confidence.toFloat()) }
    }

    /** macOS's word breaker (CFStringTokenizer: ICU's dictionaries, like Android's BreakIterator). */
    val wordBreaker = WordBreaker { line, language ->
        val raw = runCatching { lib.takeString(lib.yoin_text_words(line, language)) }.getOrNull().orEmpty()
        raw.lineSequence().mapNotNull { piece ->
            val (a, b) = piece.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
            val start = a.toIntOrNull() ?: return@mapNotNull null
            val end = b.toIntOrNull() ?: return@mapNotNull null
            (start to end).takeIf { start in 0 until end && end <= line.length }
        }.toList()
    }

    /** [source] written as a JPEG at [target], upright, its longer side at most [maxPixel]. */
    fun toJpeg(source: Path, target: Path, maxPixel: Int = 4096): Boolean =
        runCatching { lib.yoin_image_to_jpeg(source.toAbsolutePath().toString(), target.toAbsolutePath().toString(), maxPixel) == 0 }
            .getOrDefault(false)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** The Mac's, when the Swift library is here and has these calls; else null (Windows, an older library). */
        val instance: MacPictures? by lazy {
            val lib = YoinMac.lib ?: return@lazy null
            val probe = runCatching { lib.takeString(lib.yoin_text_words("a", "")) }
            if (probe.isSuccess) MacPictures(lib) else null
        }
    }
}
