package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.InboxPictureCodes
import com.gpo.yoin.data.recognition.resamplePcm16
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "+" sheet's sources (YOI-146): which pictures lead with their song, album codes, and a file's excerpt. */
class InboxAddSourcesTest {

    @Test
    fun should_leadWithTheSong_onlyForAPhotoOrPickWithOneSureSong() {
        assertTrue(isSongFirst(InboxOrigin.Camera, InboxImageReading.Done, found = 1, review = 0))
        assertTrue(isSongFirst(InboxOrigin.Picked, InboxImageReading.Done, found = 1, review = 0))
        assertFalse("a screenshot shared in stays a picture", isSongFirst(InboxOrigin.Shared, InboxImageReading.Done, 1, 0))
        assertFalse("pasted", isSongFirst(InboxOrigin.Pasted, InboxImageReading.Done, 1, 0))
        assertFalse("several songs", isSongFirst(InboxOrigin.Camera, InboxImageReading.Done, 2, 0))
        assertFalse("one to check as well", isSongFirst(InboxOrigin.Camera, InboxImageReading.Done, 1, 1))
        assertFalse("none", isSongFirst(InboxOrigin.Camera, InboxImageReading.Done, 0, 0))
        assertFalse("still reading", isSongFirst(InboxOrigin.Camera, InboxImageReading.Looking, 1, 0))
    }

    @Test
    fun should_takeOnlyAlbumLengthCodes() {
        assertTrue(InboxPictureCodes.looksLikeAlbumCode("0602445789011"))
        assertTrue(InboxPictureCodes.looksLikeAlbumCode("093624963389"))
        assertTrue(InboxPictureCodes.looksLikeAlbumCode("12345670"))
        assertFalse(InboxPictureCodes.looksLikeAlbumCode("12345"))
        assertFalse(InboxPictureCodes.looksLikeAlbumCode(""))
    }

    @Test
    fun should_resampleAFilesExcerpt_toTheRateSignaturesTake() {
        val samples = ShortArray(441) { (it * 70).toShort() }
        val out = resamplePcm16(samples, from = 44_100, to = 48_000)
        assertEquals(480 * 2, out.size)
        // Little-endian 16-bit, the first sample kept as it was.
        assertEquals(0, out[0].toInt())
        assertEquals(0, out[1].toInt())
        assertEquals(0, resamplePcm16(ShortArray(0), 44_100, 48_000).size)
        assertEquals(10 * 2, resamplePcm16(ShortArray(10) { 1 }, 48_000, 48_000).size)
    }

    @Test
    fun should_readOldWidgetKeysAsTheirNewWays() {
        assertEquals(InboxLaunch.Text, InboxLaunch.parse("Paste"))
        assertEquals(InboxLaunch.Camera, InboxLaunch.parse("Scan"))
        assertEquals(InboxLaunch.Identify, InboxLaunch.parse("Identify"))
    }
}
