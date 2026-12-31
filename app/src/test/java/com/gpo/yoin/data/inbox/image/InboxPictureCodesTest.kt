package com.gpo.yoin.data.inbox.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.PathParser
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.tidecode.TideMark
import com.gpo.yoin.testutil.pngBytes
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The "+" sheet's picture reading (YOI-146): a picture that opens reaches the code readers. On the device every pick
 * and photo was kept as a plain picture, its barcode never read, because the bounds-only decode (which always returns
 * null) was taken for a picture that couldn't be opened.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxPictureCodesTest {
    private val tide = TideCodeContent(TideCodeKind.Song, 1_440_316_771)

    private fun image(bytes: ByteArray?) = InboxImages.SharedImage(
        name = "pick.png",
        mimeType = "image/png",
        sizeBytes = bytes?.size?.toLong(),
        open = { bytes?.let(::ByteArrayInputStream) },
    )

    @Test
    fun `a picture that opens is decoded and handed to the readers`() = runBlocking {
        var seen: Pair<Int, Int>? = null
        val codes = InboxPictureCodes(ApplicationProvider.getApplicationContext()) { bitmap ->
            seen = bitmap.width to bitmap.height
            tide
        }

        assertEquals(InboxPictureCode.Tide(tide), codes.read(image(pngBytes())))
        assertEquals(4 to 4, seen)
    }

    @Test
    fun `the picture is gone over away from the thread that asked`() = runBlocking {
        val asked = Thread.currentThread()
        var read: Thread? = null
        val codes = InboxPictureCodes(ApplicationProvider.getApplicationContext()) {
            read = Thread.currentThread()
            tide
        }

        codes.read(image(pngBytes()))
        assertNotSame(asked, read)
    }

    @Test
    fun `a picture that won't open reads as no code`() = runBlocking {
        var called = false
        val codes = InboxPictureCodes(ApplicationProvider.getApplicationContext()) {
            called = true
            tide
        }

        assertNull(codes.read(image(null)))
        assertEquals(false, called)
    }

    @Test
    fun `an album's barcode comes before a QR code, whatever the order`() {
        val values = listOf("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC" to true, "0602445789011" to false)
        assertEquals(InboxPictureCode.Barcode("0602445789011"), InboxPictureCode.of(values))
    }

    @Test
    fun `a QR code is only its music link, anything else in one is no code`() {
        val link = "Listen: https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=1"
        assertEquals(InboxPictureCode.Link(link), InboxPictureCode.of(listOf(link to true)))
        assertNull(InboxPictureCode.of(listOf("https://example.com/menu" to true)))
        assertNull(InboxPictureCode.of(listOf("WIFI:S:cafe;T:WPA;P:x;;" to true)))
        assertNull("digits in a QR code are no album", InboxPictureCode.of(listOf("0602445789011" to true)))
        assertNull(InboxPictureCode.of(emptyList()))
    }

    @Test
    fun `a tide code printed on a picture is read`() = runBlocking {
        val codes = InboxPictureCodes(ApplicationProvider.getApplicationContext())
        assertEquals(tide, codes.tideCode(image(tideCodePng(tide.id))))
        assertEquals(InboxPictureCode.Tide(tide), codes.read(image(tideCodePng(tide.id))))
    }

    @Test
    fun `a tide code that says nothing Yoin knows is no code`() = runBlocking {
        val codes = InboxPictureCodes(ApplicationProvider.getApplicationContext())
        // No kind; a kind of a later Yoin.
        for (id in listOf(123_456_789L, (3L shl 35) or 1_440_316_771L)) {
            assertNull(codes.tideCode(image(tideCodePng(id))))
            assertNull(InboxPictureCode.tide(id))
        }
        assertEquals(InboxPictureCode.Tide(tide), InboxPictureCode.tide(tide.id))
    }

    /** The code as a share card prints it, dark on light. */
    private fun tideCodePng(id: Long): ByteArray {
        val layout = TideCode.encode(id)
        val scale = 6.0
        val pad = 60
        val bitmap = Bitmap.createBitmap((layout.width * scale).toInt() + 2 * pad, (layout.height * scale).toInt() + 2 * pad, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(AndroidColor.WHITE) }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK }
        layout.dots.forEach { canvas.drawCircle((pad + it.x * scale).toFloat(), (pad + it.y * scale).toFloat(), (it.diameter * scale / 2).toFloat(), ink) }
        layout.mark?.let { box ->
            val path = PathParser.createPathFromPathData(TideMark.PATH)
            path.fillType = Path.FillType.EVEN_ODD
            val k = (TideMark.scale(box.size) * scale).toFloat()
            path.transform(
                Matrix().apply {
                    setTranslate(-TideMark.ORIGIN_X.toFloat(), -TideMark.ORIGIN_Y.toFloat())
                    postScale(k, k)
                    postTranslate((pad + box.x * scale).toFloat(), (pad + box.y * scale).toFloat())
                },
            )
            canvas.drawPath(path, ink)
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
