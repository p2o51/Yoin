package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.InboxPictures
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.ui.inbox.image.ImageLookupTrouble
import com.gpo.yoin.ui.inbox.image.InboxImageViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Inbox card and the opened picture's page say the same thing about how far a picture has got (YOI-97). */
class InboxImageReadingTest {

    private fun row(textState: String, songsState: String = InboxImageRow.SONGS_PENDING, songsJson: String? = null) = InboxImageRow(
        entryId = "e1",
        filePath = "/x.png",
        mimeType = "image/png",
        width = 1080,
        height = 2400,
        sizeBytes = 1L,
        contentHash = "h",
        screenshot = true,
        appName = null,
        textState = textState,
        text = if (textState == InboxImageRow.TEXT_READ) "海阔天空 - Beyond" else null,
        linesJson = null,
        readAt = null,
        songsState = songsState,
        songsJson = songsJson,
        checkedAt = null,
    )

    private fun shown(vararg rows: InboxImageRow) = imageUi(InboxPictures(rows.toList())) { null }!!

    @Test
    fun should_sayLooking_when_theWordsAreReadAndNoSongIsFoundYet() {
        // The Fold: the card said 识别文字 (no songs yet) while the page said 查找歌曲 (the words were read).
        val looking = row(InboxImageRow.TEXT_READ)
        assertEquals(InboxImageReading.Looking, imageReadingOf(looking))
        assertEquals(InboxImageReading.Looking, shown(looking).reading)
    }

    @Test
    fun should_sayReading_onlyWhile_theWordsAreNotReadYet() {
        assertEquals(InboxImageReading.Reading, shown(row(InboxImageRow.TEXT_PENDING)).reading)
        assertTrue(InboxImageReading.Reading.working)
        assertTrue(InboxImageReading.Looking.working)
        assertFalse(InboxImageReading.Done.working)
    }

    @Test
    fun should_sayDone_when_theNamesWereLookedFor() {
        val songs = ImageSong.encode(listOf(ImageSong("haikuo", "海阔天空", "Beyond", ImageSong.NOT_FOUND)))
        val done = row(InboxImageRow.TEXT_READ, InboxImageRow.SONGS_CHECKED, songs)
        assertEquals(InboxImageReading.Done, imageReadingOf(done))
        assertEquals(InboxImageReading.Done, shown(done).reading)
    }

    @Test
    fun should_showTheNamesNotLookedFor_when_noAccountCouldBeAsked() {
        val names = ImageSong.encode(
            listOf(
                ImageSong("haikuo", "海阔天空", "Beyond", ImageSong.UNLOOKED),
                ImageSong("qingtian", "晴天", "周杰伦", ImageSong.UNLOOKED),
            ),
        )
        val unreached = row(InboxImageRow.TEXT_READ, InboxImageRow.SONGS_UNREACHED, names)
        val ui = shown(unreached)
        assertEquals(InboxImageReading.Unreached, ui.reading)
        assertFalse("no spinner: it waits for an account", ui.reading.working)
        assertEquals(listOf("海阔天空", "晴天"), ui.names)
        assertTrue(ui.stickers.isEmpty())
    }

    @Test
    fun should_sayWhyTheNamesWerentLookedFor() {
        assertEquals(ImageLookupTrouble.NoAccount, InboxImageViewModel.lookupTrouble(noAccount = true, needsReconnect = false))
        assertEquals(ImageLookupTrouble.Reconnect, InboxImageViewModel.lookupTrouble(noAccount = false, needsReconnect = true))
        assertEquals(ImageLookupTrouble.Unreachable, InboxImageViewModel.lookupTrouble(noAccount = false, needsReconnect = false))
        assertEquals("signing in again wouldn't help", ImageLookupTrouble.Offline, InboxImageViewModel.lookupTrouble(noAccount = false, needsReconnect = true, offline = true))
    }
}
