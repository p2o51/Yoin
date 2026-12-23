package com.gpo.yoin.ui.library

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The saved-library scope: which saved rows a query finds. */
class LibrarySearchFoldingTest {

    private fun track(title: String, artist: String, album: String = "") = Track(
        id = MediaId.spotify("opaqueTrackId999"), title = title, artist = artist, artistId = null, album = album,
        albumId = null, coverArt = null, durationSec = 604, trackNumber = 2, year = 1999, genre = "Ambient", userRating = null,
    )

    private fun Track.isFoundBy(query: String) = matchesSearchToken(query.normaliseForSearch())

    @Test
    fun should_findTheSavedSong_when_titleAndArtistAreTypedTogether() {
        val lights = track("Blinding Lights", "The Weeknd", "After Hours")
        assertTrue(lights.isFoundBy("blinding lights weeknd"))
        assertTrue(lights.isFoundBy("weeknd  after blinding"))
        assertFalse(lights.isFoundBy("blinding lights adele"))
        assertTrue(track("七里香", "周杰倫").isFoundBy("七里香 周杰倫"))
        assertTrue(track("アイドル", "YOASOBI").isFoundBy("アイドル yoasobi"))
        assertTrue(track("七里香", "周杰倫").isFoundBy("周杰伦七里香"))
    }

    @Test
    fun should_findTheSavedSong_when_scriptWidthOrApostropheDiffers() {
        assertTrue(track("晴天", "周杰倫").isFoundBy("周杰伦"))
        assertTrue(track("晴天", "周杰伦").isFoundBy("周杰倫"))
        assertTrue(track("アイドル", "YOASOBI").isFoundBy("ＹＯＡＳＯＢＩ"))
        listOf("don't start now", "don’t start now", "dont start now").forEach {
            assertTrue(it, track("Don’t Start Now", "Dua Lipa").isFoundBy(it))
        }
    }

    @Test
    fun should_dropAccentsAndStrokes_when_matchingLatinLetters() {
        assertTrue(track("Thiên Đường", "Ø").isFoundBy("thien duong"))
        assertTrue(track("Naïve Résumé", "Øyvind Łódź").isFoundBy("naive oyvind lodz"))
        assertTrue(track("Ελλάδα", "x").isFoundBy("ελλαδα"))
    }

    @Test
    fun should_keepLettersOfTheirOwn_when_matchingKanaAndHangul() {
        assertFalse(track("がっこう", "x").isFoundBy("かっこう"))
        assertFalse(track("パン", "x").isFoundBy("ハン"))
        assertFalse(track("각", "x").isFoundBy("가"))
        assertTrue(track("사랑", "x").isFoundBy("사랑"))
    }

    @Test
    fun should_notFindEverything_when_aCommonShortWordIsTyped() {
        assertFalse(track("Blinding", "The Bends", "Weekends").isFoundBy("in the end"))
        assertTrue(track("In the End", "Linkin Park").isFoundBy("in the end"))
        assertFalse(track("Anything", "Anyone").isFoundBy("   "))
    }

    @Test
    fun should_matchOnlyRenderedFieldsAndIgnoreOpaqueIds_when_matchingModels() {
        val artist = Artist(MediaId.spotify("opaqueArtistId999"), "Sigur Rós", null, null)
        assertTrue(artist.matchesSearchToken("sigur ros".normaliseForSearch()))
        assertFalse(artist.matchesSearchToken("opaque".normaliseForSearch()))

        val album = Album(
            id = MediaId.spotify("opaqueAlbumId999"),
            name = "Ágætis byrjun",
            artist = "Sigur Rós",
            artistId = MediaId.spotify("hiddenArtistId"),
            coverArt = null,
            songCount = 10,
            durationSec = 4200,
            year = 1999,
            genre = "Post-Rock",
        )
        assertTrue(album.matchesSearchToken("agætis".normaliseForSearch()))
        assertTrue(album.matchesSearchToken("byrjun sigur".normaliseForSearch()))
        assertFalse(album.matchesSearchToken("post-rock".normaliseForSearch()))
        assertFalse(album.matchesSearchToken("opaque".normaliseForSearch()))

        val track = track("Svefn-g-englar", "Sigur Rós", "Ágætis byrjun")
        assertTrue(track.isFoundBy("svefn"))
        assertTrue(track.isFoundBy("sigur"))
        assertTrue(track.isFoundBy("byrjun"))
        assertFalse(track.isFoundBy("ambient"))
        assertFalse(track.isFoundBy("opaque"))

        val playlist = Playlist(
            id = MediaId.spotify("opaquePlaylistId999"),
            name = "Café Nocturne",
            owner = "Łukasz",
            coverArt = null,
            songCount = 12,
            durationSec = 2400,
        )
        assertTrue(playlist.matchesSearchToken("cafe".normaliseForSearch()))
        assertTrue(playlist.matchesSearchToken("lukasz".normaliseForSearch()))
        assertFalse(playlist.matchesSearchToken("opaque".normaliseForSearch()))
    }
}
