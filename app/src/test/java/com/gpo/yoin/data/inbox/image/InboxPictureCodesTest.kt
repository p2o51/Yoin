package com.gpo.yoin.data.inbox.image

import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.testutil.pngBytes
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
            "tide-1"
        }

        assertEquals(InboxPictureCode.Tide("tide-1"), codes.read(image(pngBytes())))
        assertEquals(4 to 4, seen)
    }

    @Test
    fun `a picture that won't open reads as no code`() = runBlocking {
        var called = false
        val codes = InboxPictureCodes(ApplicationProvider.getApplicationContext()) {
            called = true
            "tide-1"
        }

        assertNull(codes.read(image(null)))
        assertEquals(false, called)
    }
}
