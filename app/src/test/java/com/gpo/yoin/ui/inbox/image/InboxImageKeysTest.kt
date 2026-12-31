package com.gpo.yoin.ui.inbox.image

import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxPlaylistAccountTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar of an opened picture and the keys under it: what is wanted most, in every state it can be in. */
class InboxImageKeysTest {

    private fun song(state: ImageSongState) = ImageSongUi("k-$state", state, "Citron", "水野ハル", "Citron", "水野ハル", null, false)

    private val words = listOf(OcrLine("Citron", 0, 0, 10, 10))

    private fun account(id: String) = ImageSourceUi(InboxPlaylistAccountTab(id, id, "spotify", isActive = false, canSavePlaylist = true), 1)

    private fun picture(vararg songs: ImageSongState, reading: InboxImageReading = InboxImageReading.Done, lines: List<OcrLine> = words) =
        InboxImageScreenState(loaded = true, pictures = listOf(ImagePictureUi(OnePicture, "/nowhere.png", 100, 200, reading = reading, lines = lines)), reading = reading, songs = songs.map(::song), sources = listOf(account("a"), account("b")), source = "a")

    @Test
    fun should_listenChooseKeepAndAdd_when_songsWereFound() {
        assertEquals(
            listOf(ImageKey.Play, ImageKey.Source, ImageKey.SaveAll, ImageKey.ToPlaylist),
            imageKeys(picture(ImageSongState.Found, ImageSongState.NotFound)),
        )
    }

    @Test
    fun should_offerNoOtherAccount_when_thereIsOnlyOne() {
        assertEquals(
            listOf(ImageKey.Play, ImageKey.SaveAll, ImageKey.ToPlaylist),
            imageKeys(picture(ImageSongState.Found).copy(sources = listOf(account("a")))),
        )
    }

    @Test
    fun should_onlyLookElsewhere_when_noneIsForSure() {
        assertEquals(listOf(ImageKey.Source), imageKeys(picture(ImageSongState.Review)))
        assertEquals(listOf(ImageKey.Source), imageKeys(picture(ImageSongState.Looking)))
        assertTrue(imageKeys(picture()).isEmpty())
    }

    @Test
    fun should_offerNoPlaylists_when_theAccountCannotWriteThem() {
        assertEquals(
            listOf(ImageKey.Play, ImageKey.Source, ImageKey.SaveAll),
            imageKeys(picture(ImageSongState.Found).copy(canAddAll = false)),
        )
    }

    @Test
    fun should_onlyBeDone_while_wordsAreChosen_andNothing_while_oneIsPutRight() {
        val open = picture(ImageSongState.Found)
        assertEquals(listOf(ImageKey.Done), imageKeys(open.copy(words = ImageWordsUi())))
        assertTrue(imageKeys(open.copy(words = ImageWordsUi(target = "k-Found"))).isEmpty())
        assertTrue(imageKeys(open.copy(playlists = ImageListsUi())).isEmpty())
    }

    @Test
    fun should_leadWithWords_orLensWhereThereAreNone_onlyWhileNothingPlays() {
        assertEquals(ImageTool.Words, leadingTool(picture()))
        assertEquals(ImageTool.Words, leadingTool(picture(ImageSongState.NotFound)))
        assertEquals(ImageTool.Lens, leadingTool(picture(reading = InboxImageReading.NoText, lines = emptyList())))
        assertNull(leadingTool(picture(ImageSongState.Found)))
        assertNull("↓ or 完成 is", leadingTool(picture().copy(words = ImageWordsUi())))
    }

    @Test
    fun should_sayThatTheReaderDownloads() {
        assertEquals(listOf(ImageKey.Downloading), imageKeys(picture(reading = InboxImageReading.Downloading, lines = emptyList())))
    }

    @Test
    fun should_offerNothing_while_itIsRead_orGone() {
        assertTrue(imageKeys(picture(reading = InboxImageReading.Reading)).isEmpty())
        assertTrue(imageKeys(InboxImageScreenState(loaded = true, gone = true)).isEmpty())
    }

    // ---- The list ----

    private fun kinds(state: InboxImageScreenState) = rowsOf(state).map { it::class.simpleName }

    @Test
    fun should_listWhatIsKnownAndWhatIsAwaited_andHangTheRest() {
        val open = picture(ImageSongState.Looking, ImageSongState.Found, ImageSongState.Review, ImageSongState.NotFound, ImageSongState.Unlooked)
        assertEquals(listOf("k-Looking", "k-Found", "k-Unlooked"), rowsOf(open).map { (it as ImageRow.Song).song.key })
        assertEquals(listOf("k-Review", "k-NotFound"), open.hanging.map { it.key })
    }

    @Test
    fun should_sayWhyAndHowToGoOn_when_songsCouldNotBeLookedFor() {
        assertEquals(listOf("Song", "Trouble"), kinds(picture(ImageSongState.Unlooked).copy(lookupTrouble = ImageLookupTrouble.Offline)))
        assertEquals(listOf("Unread"), kinds(picture(reading = InboxImageReading.NotRead, lines = emptyList())))
        assertTrue("not while it is read", kinds(picture(reading = InboxImageReading.Looking).copy(lookupTrouble = ImageLookupTrouble.Offline)).isEmpty())
    }

    @Test
    fun should_keepTextsAndLinksOutOfTheSongs() {
        val album = ImageCopiedUi("a", ImageCopiedKind.Album, "Paper Harbour")
        assertEquals(listOf("Song"), kinds(picture(ImageSongState.Found).copy(copied = listOf(album))))
    }

    @Test
    fun should_neverLeaveTheCorrectionEmpty() {
        val now = ImageHitUi("now", "Citron", "水野ハル", null, current = true)
        fun fixing(words: ImageWordsUi) = kinds(picture(ImageSongState.Found).copy(words = words.copy(target = "k-Found", query = "Citron")))
        assertEquals(listOf("Hit", "Seeking"), fixing(ImageWordsUi(running = true, hits = listOf(now))))
        assertEquals(listOf("Hit", "Said"), fixing(ImageWordsUi(hits = listOf(now))))
        assertEquals(listOf("Hit", "Trouble"), fixing(ImageWordsUi(unreached = true, hits = listOf(now))))
        assertEquals("the ones before stand while the next are looked for", listOf("Hit", "Hit"), fixing(ImageWordsUi(running = true, hits = listOf(now, now.copy(key = "b", current = false)))))
    }
}
