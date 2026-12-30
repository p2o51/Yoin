package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.AlbumSavedState
import com.gpo.yoin.player.queueableSongs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailMenuTest {

    @Test
    fun should_nameTheProvidersApp_when_theLinkIsTheirs() {
        assertEquals("Open in Spotify", openInLabel("https://open.spotify.com/album/abc"))
        assertEquals("Open in Apple Music", openInLabel("https://music.apple.com/jp/album/123"))
        assertNull(openInLabel("https://example.com/album/1"))
        assertNull(openInLabel(null))
    }

    @Test
    fun should_linkTheAlbumThePageShows_when_itWasOpenedFromTheListenersOwnLibrary() {
        val own = "applemusic:library:l.copy"
        assertEquals(own, albumLinkId(own, AlbumDetailUiState.Loading))
        val page = AlbumDetailUiState.Content(
            albumId = "applemusic:1440857781",
            albumName = "Blue Rev",
            artistName = "Alvvays",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = null,
            songCount = null,
            totalDuration = null,
            songs = emptyList(),
        )
        assertEquals("applemusic:1440857781", albumLinkId(own, page))
    }

    @Test
    fun should_sayWhatTheServiceCanDo_when_theLibraryRowIsBuilt() {
        assertEquals(AlbumLibraryRow.Remove, albumLibraryRow(AlbumSavedState.Saved, removable = true))
        assertEquals(AlbumLibraryRow.InLibrary, albumLibraryRow(AlbumSavedState.Saved, removable = false))
        assertEquals(AlbumLibraryRow.Save, albumLibraryRow(AlbumSavedState.NotSaved, removable = false))
        assertEquals(AlbumLibraryRow.Saving, albumLibraryRow(AlbumSavedState.Saving, removable = false))
        assertNull(albumLibraryRow(AlbumSavedState.Unknown, removable = false))
        assertNull(albumLibraryRow(AlbumSavedState.Unsupported, removable = false))
        // Only these two act.
        assertEquals(listOf(AlbumLibraryRow.Save, AlbumLibraryRow.Remove), AlbumLibraryRow.entries.filter { it.acts })
    }

    @Test
    fun should_putTheLinkUnderTheTitle_when_sharingAPageWithALink() {
        assertEquals(
            "Album – Artist\nhttps://open.spotify.com/album/abc",
            detailShareText("Album – Artist", "https://open.spotify.com/album/abc"),
        )
        assertEquals("Album – Artist", detailShareText("Album – Artist", null))
    }

    @Test
    fun should_countTheSongs_when_confirmingAQueueAction() {
        assertEquals("Added 12 songs to the queue", queuedMessage(12, next = false))
        assertEquals("1 song will play next", queuedMessage(1, next = true))
    }

    @Test
    fun should_leaveImportsOutOfTheQueue_when_aPageMixesThem() {
        val playable = track(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440857781"))
        val tracks = listOf(import("a"), playable, import("b"))

        assertEquals(listOf(playable), queueableSongs(tracks))
    }

    @Test
    fun should_hideQueueActions_when_theAlbumHasNoPlayableSongs() {
        val unavailable = AlbumSong("applemusic:library:i.a", "Track", "Artist", 1, 180, false, isUnavailable = true)
        val album = AlbumDetailUiState.Content(
            albumId = "applemusic:library:l.a",
            albumName = "Language",
            artistName = "Artist",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = null,
            songCount = 22,
            totalDuration = null,
            songs = List(22) { unavailable.copy(id = "applemusic:library:i.$it") }
        )

        assertFalse(album.hasQueueableSongs())
        assertFalse(album.copy(songs = emptyList()).hasQueueableSongs())
        assertTrue(album.copy(songs = album.songs + unavailable.copy(isUnavailable = false)).hasQueueableSongs())
    }

    @Test
    fun should_sayNothing_when_thePageHasNoSongsYet() {
        assertNull(queueableSongs(emptyList()))
    }

    private fun import(id: String) = track(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "library:i.$id"))

    private fun track(id: MediaId) = Track(
        id = id,
        title = "Track $id",
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = 180,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null
    )
}
