package com.gpo.yoin.data.inbox

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What a file shared into the Inbox is (YOI-97): its name, else its type, and its bytes over both. Android's own type
 * table calls an .m4a "audio/mpeg" (MimeTypeMap), so an .m4a whose name carries no extension used to be kept as an MP3,
 * and AAC's other types ("audio/mp4a-latm", "audio/aacp") weren't taken at all.
 */
class InboxAudioFormatTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun fixture(name: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("inbox/$name")!!.use { it.readBytes() }

    private fun file(bytes: ByteArray) = File(folder.root, "f${bytes.size}").apply { writeBytes(bytes) }

    @Test
    fun should_readTheFormatFromTheName_before_theType() {
        assertEquals("m4a", InboxAudioFiles.formatOf("Recording 3.M4A", "audio/mpeg"))
        assertEquals("m4a", InboxAudioFiles.formatOf("Book.m4b", null))
        assertEquals("flac", InboxAudioFiles.formatOf("wx_camera_123.flac", "application/octet-stream"))
    }

    @Test
    fun should_takeEveryM4aAndAacType_when_theNameSaysNothing() {
        listOf("audio/mp4", "audio/x-m4a", "audio/m4a", "audio/mp4a-latm", "AUDIO/MP4; codecs=mp4a.40.2").forEach { type ->
            assertEquals(type, "m4a", InboxAudioFiles.formatOf("1000012345", type))
        }
        listOf("audio/aac", "audio/x-aac", "audio/aacp", "audio/aac-adts", "audio/vnd.dlna.adts").forEach { type ->
            assertEquals(type, "aac", InboxAudioFiles.formatOf(null, type))
        }
        assertNull(InboxAudioFiles.formatOf("notes.pdf", "application/pdf"))
    }

    @Test
    fun should_leaveItToTheBytes_when_theTypeMayStillBeAudio() {
        assertTrue(InboxAudioFiles.mayBeAudio(null))
        assertTrue(InboxAudioFiles.mayBeAudio("audio/x-whatever"))
        assertTrue(InboxAudioFiles.mayBeAudio("application/octet-stream"))
        assertTrue(InboxAudioFiles.mayBeAudio("video/mp4"))
        assertFalse(InboxAudioFiles.mayBeAudio("application/pdf"))
        assertFalse(InboxAudioFiles.mayBeAudio("image/jpeg"))
    }

    @Test
    fun should_knowAnM4aByItsBytes_whateverItIsCalled() {
        assertEquals("m4a", InboxAudioFiles.sniff(file(fixture("tiny-aac.m4a"))))
        assertEquals("m4a", InboxAudioFiles.sniff(file(fixture("tiny-aac-fragmented.m4a"))))
    }

    @Test
    fun should_knowTheOtherContainersByTheirBytes() {
        fun bytes(vararg parts: Any): ByteArray = parts.fold(ByteArray(0)) { acc, part ->
            acc + when (part) {
                is String -> part.toByteArray(Charsets.ISO_8859_1)
                is Int -> byteArrayOf(part.toByte())
                is ByteArray -> part
                else -> error(part)
            }
        } + ByteArray(64)
        assertEquals("flac", InboxAudioFiles.sniff(bytes("fLaC")))
        assertEquals("ogg", InboxAudioFiles.sniff(bytes("OggS", ByteArray(24), "\u0001vorbis")))
        assertEquals("opus", InboxAudioFiles.sniff(bytes("OggS", ByteArray(24), "OpusHead")))
        assertEquals("wav", InboxAudioFiles.sniff(bytes("RIFF", ByteArray(4), "WAVE")))
        assertEquals("aac", InboxAudioFiles.sniff(bytes(0xFF, 0xF1, 0x50, 0x80)))
        assertEquals("mp3", InboxAudioFiles.sniff(bytes(0xFF, 0xFB, 0x90, 0x64)))
        assertEquals("mp3", InboxAudioFiles.sniff(bytes("ID3", 4, 0, 0, 0, 0, 0, 0)))
        assertNull(InboxAudioFiles.sniff(bytes("%PDF-1.7")))
        assertNull(InboxAudioFiles.sniff(ByteArray(2048) { it.toByte() }))
    }

    @Test
    fun should_lookPastAnId3Tag_when_aFlacCarriesOne() {
        // An ID3 tag of 32 bytes (a syncsafe size), then FLAC.
        val tagged = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0, 32) + ByteArray(32) + "fLaC".toByteArray() + ByteArray(64)
        assertEquals("flac", InboxAudioFiles.sniff(file(tagged)))
        // An ID3 tag then MPEG frames: an MP3.
        val mp3 = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0, 32) + ByteArray(32) + byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64) + ByteArray(64)
        assertEquals("mp3", InboxAudioFiles.sniff(file(mp3)))
    }
}
