package com.gpo.yoin.data.inbox.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A picture as it is kept: its [file], and what is in it. */
internal class PictureCopy(val file: File, val mime: String, val width: Int, val height: Int)

/**
 * Writes [source] to [target] (+ its extension) as it will be kept: as it came when it is a JPEG, PNG or WebP of
 * a sensible size the right way up; else decoded, turned by its EXIF orientation, scaled to fit [InboxImages.MAX_WIDTH] and
 * [InboxImages.MAX_PIXELS], and written as a JPEG. Null when it isn't a picture Android can open.
 */
internal fun normalizePicture(source: File, target: File): PictureCopy? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.absolutePath, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    val mime = bounds.outMimeType?.lowercase(Locale.ROOT)
    val orientation = runCatching {
        ExifInterface(source.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val upright = orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED
    val plain = mime in KEPT_AS_IS
    val fits = w <= InboxImages.MAX_WIDTH && w.toLong() * h <= InboxImages.MAX_PIXELS && source.length() <= InboxImages.MAX_KEPT_BYTES
    if (plain && fits && upright) {
        val ext = KEPT_AS_IS.getValue(mime!!)
        val file = File(target.path + ".$ext")
        if (!source.renameTo(file)) source.copyTo(file, overwrite = true)
        return PictureCopy(file, mime, w, h)
    }
    val scale = minOf(1.0, InboxImages.MAX_WIDTH.toDouble() / w, sqrt(InboxImages.MAX_PIXELS.toDouble() / (w.toLong() * h)))
    var sample = 1
    while (w / (sample * 2) >= w * scale && h / (sample * 2) >= h * scale) sample *= 2
    val decoded = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val tw = (w * scale).roundToInt().coerceAtLeast(1)
    val th = (h * scale).roundToInt().coerceAtLeast(1)
    val matrix = Matrix().apply {
        postScale(tw.toFloat() / decoded.width, th.toFloat() / decoded.height)
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        }
    }
    val out = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    if (out !== decoded) decoded.recycle()
    val file = File(target.path + ".jpg")
    file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    val kept = PictureCopy(file, "image/jpeg", out.width, out.height)
    out.recycle()
    return kept
}

/** [input] into [file], and the SHA-256 of its bytes; null when there are none, or more than [max]. */
internal fun copyHashing(input: InputStream, file: File, max: Long): String? {
    val digest = MessageDigest.getInstance("SHA-256")
    var total = 0L
    file.outputStream().use { output ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > max) return null
            digest.update(buffer, 0, n)
            output.write(buffer, 0, n)
        }
    }
    if (total == 0L) return null
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private const val JPEG_QUALITY = 90

private val KEPT_AS_IS = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp")
