package com.gpo.yoin.ui.inbox.image

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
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
import org.robolectric.annotation.GraphicsMode

/** 保存图片: as it is kept, not a byte of it changed. 分享图片: the same picture, without where it was taken. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
    fun should_handOutACopyOfItsOwn_eachTime() {
        val shared = File(context.cacheDir, "shared/pictures")
        val first = PictureOut.copy(shared, "a", painted("a.png", Bitmap.CompressFormat.PNG, Color.RED))!!
        val was = first.readBytes()
        val again = PictureOut.copy(shared, "a", File(folder.root, "a.png"))!!
        val other = PictureOut.copy(shared, "b", painted("b.png", Bitmap.CompressFormat.PNG, Color.BLUE))!!

        assertEquals("a file each", 3, setOf(first.path, again.path, other.path).size)
        assertArrayEquals("what the first app was handed is still that", was, first.readBytes())
        assertFalse(other.readBytes().contentEquals(was))
        assertTrue(first.name.startsWith("Yoin-") && first.name.endsWith(".png"))
    }

    @Test
    fun should_sayNothingOfWhereItWasTaken_inWhatIsShared_andKeepItInWhatIsSaved() = runTest {
        val gallery = Robolectric.setupContentProvider(Gallery::class.java, MediaStore.AUTHORITY)
        @Suppress("DEPRECATION")
        val kinds = listOf("jpg" to Bitmap.CompressFormat.JPEG, "png" to Bitmap.CompressFormat.PNG, "webp" to Bitmap.CompressFormat.WEBP)
        kinds.forEach { (kind, format) ->
            val taken = painted("taken.$kind", format, Color.GREEN)
            taken.writeBytes(withPlace(kind, taken.readBytes()))
            assertTrue("$kind: there to begin with", ExifInterface(taken.path).getLatLong(FloatArray(2)))

            val handed = PictureOut.copy(File(context.cacheDir, "shared/pictures"), "a", taken)!!
            assertEquals(kind, handed.extension)
            val written = handed.readText(Charsets.ISO_8859_1)
            assertFalse("$kind: Exif", "MM\u0000\u002A" in written)
            assertFalse("$kind: in words", "a place" in written)
            if (kind == "webp") assertEquals("only the colours said to be there", 0x20, handed.readBytes()[20].toInt())
            val picture = BitmapFactory.decodeFile(handed.path)
            val before = BitmapFactory.decodeFile(taken.path)
            assertTrue("$kind: the same picture", picture.sameAs(before))

            gallery.file = File(folder.root, "saved.$kind")
            assertTrue(PictureOut.save(context, taken, "image/$kind"))
            assertArrayEquals("$kind: saved as it was", taken.readBytes(), gallery.file.readBytes())
        }
    }

    @Test
    fun should_shareNothing_when_thePictureIsGone_orIsNone() = runTest {
        assertNull(PictureOut.shareIntent(context, "a", File(folder.root, "gone.png")))
        assertNull(PictureOut.shareIntent(context, "a", folder.newFile("none.png").apply { writeText("no picture") }))
        assertTrue("nothing left of it", File(context.cacheDir, "shared/pictures/a").listFiles().orEmpty().isEmpty())
    }

    /** [picture] with a place in its Exif, and one in words, as a camera writes them. */
    private fun withPlace(kind: String, picture: ByteArray): ByteArray {
        val tiff = ByteBuffer.allocate(128).apply {
            put("MM".toByteArray()).putShort(42).putInt(8)
            // One entry: where the GPS ones are.
            putShort(1).putShort(0x8825.toShort()).putShort(4).putInt(1).putInt(26).putInt(0)
            putShort(4)
            putShort(1).putShort(2).putInt(2).put("N\u0000\u0000\u0000".toByteArray())
            putShort(2).putShort(5).putInt(3).putInt(80)
            putShort(3).putShort(2).putInt(2).put("E\u0000\u0000\u0000".toByteArray())
            putShort(4).putShort(5).putInt(3).putInt(104)
            putInt(0)
            listOf(35, 36, 0, 139, 42, 0).forEach { putInt(it).putInt(1) }
        }.array()
        val words = "a place".toByteArray()
        fun jpeg(content: ByteArray) = ByteBuffer.allocate(4 + content.size).putShort(0xFFE1.toShort()).putShort((content.size + 2).toShort()).put(content).array()
        fun png(name: String, content: ByteArray): ByteArray {
            val named = name.toByteArray() + content
            return ByteBuffer.allocate(named.size + 8).putInt(content.size).put(named).putInt(CRC32().apply { update(named) }.value.toInt()).array()
        }
        fun webp(name: String, content: ByteArray) =
            ByteBuffer.allocate(8 + content.size + content.size % 2).order(ByteOrder.LITTLE_ENDIAN).put(name.toByteArray()).putInt(content.size).put(content).array()
        return when (kind) {
            "jpg" -> picture.copyOf(2) + jpeg("Exif\u0000\u0000".toByteArray() + tiff) + jpeg("http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + words) +
                picture.drop(2).toByteArray()
            // Behind the header, which comes first.
            "png" -> picture.copyOf(33) + png("eXIf", tiff) + png("tEXt", words) + picture.drop(33).toByteArray()
            else -> {
                val parts = picture.drop(12).toByteArray() + webp("EXIF", tiff) + webp("XMP ", words)
                // The colours are in it already, so it begins with what is: Exif and XMP too now.
                parts[8] = (parts[8].toInt() or 0x0C).toByte()
                ByteBuffer.allocate(12 + parts.size).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(4 + parts.size)
                    .put("WEBP".toByteArray()).put(parts).array()
            }
        }
    }

    private fun painted(name: String, format: Bitmap.CompressFormat, color: Int): File = File(folder.root, name).apply {
        val bitmap = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        outputStream().use { bitmap.compress(format, 90, it) }
    }
}
