package com.gpo.yoin.ui.inbox.image

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The parts of a JPEG no writer at hand makes: IPTC, a motion photo's video, the scans. The rest is [PictureOutTest]'s. */
class PictureLocationTest {

    private fun part(marker: Int, content: ByteArray) =
        byteArrayOf(0xFF.toByte(), marker.toByte(), (content.size + 2 shr 8).toByte(), (content.size + 2).toByte()) + content

    private fun jpeg(vararg parts: ByteArray) = ByteArrayOutputStream().apply {
        write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        parts.forEach(::write)
        write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
    }.toByteArray()

    private val jfif = part(0xE0, "JFIF".toByteArray())
    private val colours = part(0xE2, "ICC_PROFILE\u0000...".toByteArray())

    // Stuffed 0xFF and a restart mark are the picture's own; a second scan follows, as a progressive one has.
    private val scan = part(0xDA, byteArrayOf(1, 2)) + byteArrayOf(5, 0xFF.toByte(), 0, 6, 0xFF.toByte(), 0xD0.toByte(), 7)
    private val table = part(0xC4, byteArrayOf(3))

    @Test
    fun should_keepThePictureAndItsColours_andNothingElse() {
        val taken = jpeg(
            jfif,
            part(0xE1, "Exif..GPS".toByteArray()),
            part(0xE1, "http://ns.adobe.com/xap/1.0/ GPS".toByteArray()),
            colours,
            part(0xE2, "MPF".toByteArray()),
            part(0xED, "Photoshop 3.0 City".toByteArray()),
            scan,
            table,
            scan,
        ) + "ftypmp4 a video, with where it was taken".toByteArray()
        assertArrayEquals(jpeg(jfif, colours, scan, table, scan), PictureLocation.removed(taken))
    }

    @Test
    fun should_sayItCannot_when_theFileIsBroken() {
        val whole = jpeg(jfif, scan)
        assertNull(PictureLocation.removed(whole.copyOf(whole.size - 2)))
        assertNull(PictureLocation.removed("GIF89a".toByteArray()))
        assertNull(PictureLocation.removed(ByteArray(0)))
    }
}
