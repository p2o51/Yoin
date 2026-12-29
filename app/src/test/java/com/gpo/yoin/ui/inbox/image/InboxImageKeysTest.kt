package com.gpo.yoin.ui.inbox.image

import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.ui.inbox.InboxImageReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar of an opened picture: what is wanted most comes first, in every state it can be in. */
class InboxImageKeysTest {

    private fun song(state: ImageSongState) = ImageSongUi("k-$state", state, "Lemon", "米津玄師", "Lemon", "米津玄師", null, null, false, emptyList())

    private val words = listOf(OcrLine("Lemon", 0, 0, 10, 10))

    private fun picture(vararg songs: ImageSongState, reading: InboxImageReading = InboxImageReading.Done, lines: List<OcrLine> = words) =
        InboxImageScreenState(loaded = true, reading = reading, lines = lines, songs = songs.map(::song))

    @Test
    fun should_listenKeepAndAdd_when_songsWereFound() {
        assertEquals(
            listOf(ImageKey.Play, ImageKey.SaveAll, ImageKey.ToPlaylist, ImageKey.Archive),
            imageKeys(picture(ImageSongState.Found, ImageSongState.NotFound)),
        )
    }

    @Test
    fun should_onlyListen_when_noneIsSureYet() {
        assertEquals(listOf(ImageKey.Play, ImageKey.Archive), imageKeys(picture(ImageSongState.Review)))
    }

    @Test
    fun should_offerNoPlaylists_when_theAccountCannotWriteThem() {
        assertEquals(
            listOf(ImageKey.Play, ImageKey.SaveAll, ImageKey.Archive),
            imageKeys(picture(ImageSongState.Found).copy(canAddAll = false)),
        )
    }

    @Test
    fun should_pickWords_when_noneWasFound() {
        val keys = listOf(ImageKey.PickWords, ImageKey.Lens, ImageKey.Archive)
        assertEquals(keys, imageKeys(picture()))
        assertEquals(keys, imageKeys(picture(ImageSongState.NotFound)))
    }

    @Test
    fun should_leadWithLens_when_thereAreNoWords() {
        assertEquals(listOf(ImageKey.Lens, ImageKey.TypeWords, ImageKey.Archive), imageKeys(picture(reading = InboxImageReading.NoText, lines = emptyList())))
    }

    @Test
    fun should_leadWithTheWayOn_when_noAccountCouldBeAsked() {
        val asked = picture(ImageSongState.Unlooked, reading = InboxImageReading.Unreached)
        fun first(trouble: ImageLookupTrouble) = imageKeys(asked.copy(lookupTrouble = trouble)).first()
        assertEquals(ImageKey.AddAccount, first(ImageLookupTrouble.NoAccount))
        assertEquals(ImageKey.Reconnect, first(ImageLookupTrouble.Reconnect))
        assertEquals(ImageKey.LookAgain, first(ImageLookupTrouble.Unreachable))
    }

    @Test
    fun should_keepWhatNeedsNoReader_while_itDownloads() {
        assertEquals(listOf(ImageKey.Downloading, ImageKey.Lens, ImageKey.Archive), imageKeys(picture(reading = InboxImageReading.Downloading, lines = emptyList())))
    }

    @Test
    fun should_offerNothing_while_itIsRead_orGone() {
        assertTrue(imageKeys(picture(reading = InboxImageReading.Reading)).isEmpty())
        assertTrue(imageKeys(InboxImageScreenState(loaded = true, gone = true)).isEmpty())
    }

    @Test
    fun should_readAgain_when_theResultsWereCleared() {
        assertEquals(ImageKey.Reread, imageKeys(picture(reading = InboxImageReading.NotRead, lines = emptyList())).first())
    }
}
