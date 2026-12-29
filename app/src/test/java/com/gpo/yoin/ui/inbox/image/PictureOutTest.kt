package com.gpo.yoin.ui.inbox.image

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** 保存图片, 分享图片: the picture leaves the app as it is kept, not a byte of it changed. */
@RunWith(RobolectricTestRunner::class)
class PictureOutTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The gallery: one picture, as it was put there. */
    class Gallery : ContentProvider() {
        val values = mutableListOf<ContentValues>()
        var deleted = 0
        lateinit var file: File

        override fun onCreate() = true
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            this.values += ContentValues(values)
            return Uri.withAppendedPath(uri, "1")
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int {
            this.values += ContentValues(values)
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 1.also { deleted++ }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE)

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
    }

    private val bytes = ByteArray(40_000) { (it * 31).toByte() }
    private fun picture() = folder.newFile("kept.webp").apply { writeBytes(bytes) }

    @Test
    fun should_saveItToTheGallery_byteForByte_andShowItOnlyOnceItIsThere() = runTest {
        val gallery = Robolectric.setupContentProvider(Gallery::class.java, MediaStore.AUTHORITY)
        gallery.file = File(folder.root, "saved")

        assertTrue(PictureOut.save(context, picture(), "image/webp"))

        assertArrayEquals(bytes, gallery.file.readBytes())
        val first = gallery.values.first()
        assertEquals("image/webp", first.getAsString(MediaStore.Images.Media.MIME_TYPE))
        assertTrue(first.getAsString(MediaStore.Images.Media.DISPLAY_NAME).endsWith(".webp"))
        assertEquals("Pictures/Yoin", first.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
        assertEquals(listOf(1, 0), gallery.values.map { it.getAsInteger(MediaStore.Images.Media.IS_PENDING) })
        assertEquals(0, gallery.deleted)
    }

    @Test
    fun should_leaveNothingBehind_when_itCannotBeSaved() = runTest {
        val gallery = Robolectric.setupContentProvider(Gallery::class.java, MediaStore.AUTHORITY)
        gallery.file = File(folder.root, "saved")
        assertFalse(PictureOut.save(context, File(folder.root, "gone.png"), "image/png"))
        assertEquals(1, gallery.deleted)
    }

    /** The share itself is [GoogleLensTest]'s: the same intent, the permission to read with it. */
    @Test
    fun should_handOutACopy_byteForByte() {
        val copy = PictureOut.copy(context, picture(), "image/webp", "yoin-picture")!!
        assertEquals("yoin-picture.webp", copy.name)
        assertEquals("where the provider hands out from", "shared", copy.parentFile!!.name)
        assertArrayEquals(bytes, copy.readBytes())
    }

    @Test
    fun should_shareNothing_when_thePictureIsGone() {
        assertNull(PictureOut.shareIntent(context, File(folder.root, "gone.png"), "image/png"))
    }
}
