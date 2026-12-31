package com.gpo.yoin.data.inbox.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinNavidromeShareParser
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideGray
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * A code read off a photo, a picked picture or the viewfinder (YOI-146), before a picture's text is: a Yoin tide code,
 * then an album's barcode, then a QR code holding a music link, then (once kept) the song names in it ([InboxImages]).
 */
sealed interface InboxPictureCode {
    /** A Yoin tide code (潮汐码) on a share card: the song or album it names ([com.gpo.yoin.data.tidecode.TideCodeLinks]). */
    data class Tide(val content: TideCodeContent) : InboxPictureCode

    /** An album's EAN / UPC, looked up on MusicBrainz as the old scanner's was. */
    data class Barcode(val code: String) : InboxPictureCode

    /** A QR code with a music link in it ([text]: all it says), kept as the link pasted would be. */
    data class Link(val text: String) : InboxPictureCode

    companion object {
        /** The tide code read as [id]; null when it says nothing this Yoin knows: then it is no code. */
        fun tide(id: Long): Tide? = TideCodeContent.read(id)?.let(::Tide)

        /**
         * The code among [values] (what the scanner read, and whether each was a QR code) that Yoin has a use for: an
         * album's barcode, else a QR code with a link Yoin keeps. A QR code that says anything else is no code.
         */
        fun of(values: List<Pair<String, Boolean>>): InboxPictureCode? =
            values.firstNotNullOfOrNull { (value, qr) ->
                value.filter(Char::isDigit).takeIf { !qr && InboxPictureCodes.looksLikeAlbumCode(it) }
            }?.let(::Barcode)
                ?: values.firstOrNull { (value, qr) -> qr && holdsMusicLink(value) }?.let { Link(it.first.trim()) }

        private fun holdsMusicLink(text: String): Boolean =
            YoinMusicLinkParser.containsLink(text) || YoinNavidromeShareParser.findFirst(text) != null
    }
}

/** Reads a tide code off a picture (upright, at most [InboxPictureCodes.MAX_SIDE] on its long side): what it says, or null. */
fun interface TideCodeReader {
    fun read(bitmap: Bitmap): TideCodeContent?

    companion object {
        /** The reader in `:shared` ([TideCode.decode]): any place in the picture, codes from 14 px tall. */
        val Shared = TideCodeReader { bitmap -> TideCode.decode(grayOf(bitmap))?.let { TideCodeContent.read(it.id) } }

        private fun grayOf(bitmap: Bitmap): TideGray {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return TideGray(
                bitmap.width,
                bitmap.height,
                ByteArray(pixels.size) { i ->
                    val c = pixels[i]
                    ((Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000).toByte()
                },
            )
        }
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
 * The codes in a still picture, read on the device: a tide code ([tide]) first, then an album barcode (EAN-13 / EAN-8 /
 * UPC-A / UPC-E) or a QR code with a music link, through ML Kit's barcode model (it comes from Play services). A picture that can't be
 * opened, or a scanner that isn't ready, reads as no code: the picture is kept as a picture.
 */
class InboxPictureCodes(
    private val context: Context,
    private val tide: TideCodeReader = TideCodeReader.Shared,
) : InboxPictureCodeReader {
    private val scanner by lazy { BarcodeScanning.getClient(scannerOptions()) }

    override suspend fun read(image: InboxImages.SharedImage): InboxPictureCode? {
        val bitmap = withContext(Dispatchers.IO) { decode(image) } ?: return null
        try {
            tideCode(bitmap)?.let { return InboxPictureCode.Tide(it) }
            val codes = try {
                scanner.process(InputImage.fromBitmap(bitmap, 0)).await()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                return null
            }
            return InboxPictureCode.of(codes.mapNotNull { code -> code.rawValue?.let { it to (code.format == Barcode.FORMAT_QR_CODE) } })
        } finally {
            bitmap.recycle()
        }
    }

    /** The tide code alone, for a picture whose other codes stay part of it (one shared in). */
    suspend fun tideCode(image: InboxImages.SharedImage): TideCodeContent? {
        val bitmap = withContext(Dispatchers.IO) { decode(image) } ?: return null
        return try {
            tideCode(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /** It goes over the whole picture at several sizes: seconds of work on a slow phone. */
    private suspend fun tideCode(bitmap: Bitmap): TideCodeContent? =
        withContext(Dispatchers.Default) { runCatching { tide.read(bitmap) }.getOrNull() }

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

        /** What the scanner looks for, in a picture and in the viewfinder: albums' barcodes and QR codes. */
        fun scannerOptions(): BarcodeScannerOptions = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_QR_CODE,
            )
            .build()

        /** EAN-13, EAN-8, UPC-A and UPC-E are 8, 12 or 13 digits (UPC-E reads as its 8). */
        fun looksLikeAlbumCode(digits: String): Boolean = digits.length == 8 || digits.length == 12 || digits.length == 13
    }
}
