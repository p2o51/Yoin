package com.gpo.yoin.ui.inbox.image

import java.io.ByteArrayOutputStream

/**
 * A picture without what was written into its file beside it: where it was taken (Exif's GPS, XMP, IPTC, a motion photo's
 * video after its end), when and with what. The picture itself, and its colours, stay byte for byte.
 */
internal object PictureLocation {

    /** [bytes] (a JPEG, PNG or WebP) without it; null when they can't be read as one. */
    fun removed(bytes: ByteArray): ByteArray? = runCatching {
        when {
            bytes.starts(0, 0xFF, 0xD8) -> jpeg(bytes)
            bytes.starts(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> png(bytes)
            bytes.starts(0, 'R'.code, 'I'.code, 'F'.code, 'F'.code) && bytes.name(8) == "WEBP" -> webp(bytes)
            else -> null
        }
    }.getOrNull()

    private fun jpeg(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(bytes, 0, 2)
        var at = 2
        while (true) {
            check(bytes.at(at) == 0xFF)
            val marker = bytes.at(at + 1)
            if (marker == 0xFF) {
                at++
                continue
            }
            if (marker == EOI) {
                // What follows is another picture, or a video.
                out.write(bytes, at, 2)
                return out.toByteArray()
            }
            var end = at + 2 + bytes.short(at + 2)
            // The scan runs on until the next marker of its own.
            if (marker == SOS) while (bytes.at(end) != 0xFF || bytes.at(end + 1).let { it == 0 || it in 0xD0..0xD7 }) end++
            check(end <= bytes.size)
            val kept = when (marker) {
                APP1, APP13 -> false
                // The colours stay; the list of the pictures that followed goes with them.
                APP2 -> bytes.name(at + 4, 11) == "ICC_PROFILE"
                else -> true
            }
            if (kept) out.write(bytes, at, end - at)
            at = end
        }
    }

    private fun png(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(bytes, 0, 8)
        var at = 8
        while (true) {
            val end = at + 12 + bytes.int(at)
            check(end in at + 12..bytes.size)
            val name = bytes.name(at + 4)
            if (name !in PNG_NOTES) out.write(bytes, at, end - at)
            if (name == "IEND") return out.toByteArray()
            at = end
        }
    }

    private fun webp(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(bytes, 0, 12)
        val all = 8 + bytes.little(4)
        check(all in 12..bytes.size + 1)
        var at = 12
        var flags = -1
        while (at + 8 <= minOf(all, bytes.size)) {
            val size = bytes.little(at + 4)
            check(size >= 0 && at + 8 + size <= bytes.size)
            val end = minOf(at + 8 + size + size % 2, bytes.size)
            val name = bytes.name(at)
            if (name == "VP8X") flags = out.size() + 8
            if (name != "EXIF" && name != "XMP ") out.write(bytes, at, end - at)
            at = end
        }
        check(out.size() > 12)
        return out.toByteArray().also { kept ->
            // Neither Exif nor XMP is in it, and it is shorter.
            if (flags >= 0) kept[flags] = (kept[flags].toInt() and 0x0C.inv()).toByte()
            for (i in 0..3) kept[4 + i] = (kept.size - 8 shr 8 * i).toByte()
        }
    }

    private const val EOI = 0xD9
    private const val SOS = 0xDA
    private const val APP1 = 0xE1
    private const val APP2 = 0xE2
    private const val APP13 = 0xED
    private val PNG_NOTES = setOf("eXIf", "iTXt", "tEXt", "zTXt", "tIME")

    private fun ByteArray.at(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.starts(at: Int, vararg values: Int) = size >= at + values.size && values.indices.all { at(at + it) == values[it] }
    private fun ByteArray.short(i: Int) = at(i) shl 8 or at(i + 1)
    private fun ByteArray.int(i: Int) = short(i) shl 16 or short(i + 2)
    private fun ByteArray.little(i: Int) = at(i) or (at(i + 1) shl 8) or (at(i + 2) shl 16) or (at(i + 3) shl 24)
    private fun ByteArray.name(i: Int, length: Int = 4) = if (i + length <= size) String(this, i, length, Charsets.ISO_8859_1) else ""
}
