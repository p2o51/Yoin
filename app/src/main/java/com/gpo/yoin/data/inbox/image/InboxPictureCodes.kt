package com.gpo.yoin.data.inbox.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * A code read off a photo or a picked picture (YOI-146), before its text is: the Inbox's "+" reads a picture in this
 * order — a Yoin tide code, then an album's barcode, then (once kept) the song names in it ([InboxImages]).
 */
sealed interface InboxPictureCode {
    /** A Yoin tide code (潮汐码) on a share card: the short id it carries. */
    data class Tide(val id: String) : InboxPictureCode

    /** An album's EAN / UPC, looked up on MusicBrainz as the old scanner's was. */
    data class Barcode(val code: String) : InboxPictureCode
}

/**
 * Reads a tide code off a picture: the hook for the tide code prototype (draft PR #673, `:shared` `tidecode`), which
 * isn't on main yet. [None] until it is; a reader then decodes [bitmap] (upright, at most [InboxPictureCodes.MAX_SIDE]
 * on its long side) and returns the id it holds, or null.
 */
fun interface TideCodeReader {
    fun read(bitmap: Bitmap): String?

    companion object {
        val None = TideCodeReader { null }
    }
}

/** What a picture's codes say: [read] null when it holds none Yoin knows. */
fun interface InboxPictureCodeReader {
    suspend fun read(image: InboxImages.SharedImage): InboxPictureCode?

    companion object {
        val None = InboxPictureCodeReader { null }
    }
}

/**
 * The codes in a still picture, read on the device: a tide code ([tide]) first, then an album barcode through ML Kit's
 * barcode model (EAN-13 / EAN-8 / UPC-A / UPC-E only; the model comes from Play services). A picture that can't be
 * opened, or a scanner that isn't ready, reads as no code: the picture is kept as a picture.
 */
class InboxPictureCodes(
    private val context: Context,
    private val tide: TideCodeReader = TideCodeReader.None,
) : InboxPictureCodeReader {
    private val scanner by lazy {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build(),
        )
    }

    override suspend fun read(image: InboxImages.SharedImage): InboxPictureCode? {
        val bitmap = withContext(Dispatchers.IO) { decode(image) } ?: return null
        try {
            runCatching { tide.read(bitmap) }.getOrNull()?.takeIf(String::isNotBlank)?.let { return InboxPictureCode.Tide(it) }
            val codes = try {
                scanner.process(InputImage.fromBitmap(bitmap, 0)).await()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                return null
            }
            return codes.firstNotNullOfOrNull { it.rawValue?.filter(Char::isDigit)?.takeIf(::looksLikeAlbumCode) }
                ?.let(InboxPictureCode::Barcode)
        } finally {
            bitmap.recycle()
        }
    }

    /** The picture at most [MAX_SIDE] on its long side (a barcode reads fine there, and memory stays small). */
    private fun decode(image: InboxImages.SharedImage): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // A bounds-only decode always returns null: whether the picture opened is the stream, not its result.
        (image.open() ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        val side = maxOf(bounds.outWidth, bounds.outHeight)
        if (side <= 0) return null
        var sample = 1
        while (side / (sample * 2) >= MAX_SIDE) sample *= 2
        image.open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()

    companion object {
        const val MAX_SIDE = 1600

        /** EAN-13, EAN-8, UPC-A and UPC-E are 8, 12 or 13 digits (UPC-E reads as its 8). */
        fun looksLikeAlbumCode(digits: String): Boolean = digits.length == 8 || digits.length == 12 || digits.length == 13
    }
}
