package com.gpo.yoin.ui.library

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchFoldingTest {

    @Test
    fun should_stripDiacriticsAndFoldBarredLetters_when_foldingLatinAndExtendedCharacters() {
        assertEquals("thien duong", foldForLibrarySearch("Thiên Đường"))
        assertEquals("d", foldForLibrarySearch("Đ"))
        assertEquals("d", foldForLibrarySearch("đ"))
        assertEquals("oyvind", foldForLibrarySearch("Øyvind"))
        assertEquals("lodz", foldForLibrarySearch("Łódź"))
        assertEquals("h", foldForLibrarySearch("Ħ"))
        assertEquals("h", foldForLibrarySearch("ħ"))
        assertEquals("naive resume", foldForLibrarySearch("Naïve Résumé"))
        assertEquals("ελλαδα", foldForLibrarySearch("Ελλάδα"))
    }

    @Test
    fun should_preserveKanaVoicingAndHangulSyllables_when_foldingCjkScripts() {
        assertEquals("がっこう", foldForLibrarySearch("がっこう"))
        assertEquals("パン", foldForLibrarySearch("パン"))
        assertEquals("사랑", foldForLibrarySearch("사랑"))
        assertEquals("林俊杰", foldForLibrarySearch("林俊杰"))
    }

    @Test
    fun should_trimAndFold_when_normalisingSearchQuery() {
        assertEquals("bjork", "  Björk \t ".normaliseForSearch())
        assertEquals("", "   ".normaliseForSearch())
    }

    @Test
    fun should_matchOnlyRenderedFieldsAndIgnoreOpaqueIds_when_matchingModels() {
        val artist = Artist(MediaId.spotify("opaqueArtistId999"), "Sigur Rós", null, null)
        assertTrue(artist.matchesSearchToken("sigur ros"))
        assertFalse(artist.matchesSearchToken("opaque"))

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
        assertTrue(album.matchesSearchToken("agætis"))
        assertTrue(album.matchesSearchToken("sigur ros"))
        assertFalse(album.matchesSearchToken("post-rock"))
        assertFalse(album.matchesSearchToken("opaque"))

        val track = Track(
            id = MediaId.spotify("opaqueTrackId999"),
            title = "Svefn-g-englar",
            artist = "Sigur Rós",
            artistId = null,
            album = "Ágætis byrjun",
            albumId = null,
            coverArt = null,
            durationSec = 604,
            trackNumber = 2,
            year = 1999,
            genre = "Ambient",
            userRating = null,
        )
        assertTrue(track.matchesSearchToken("svefn"))
        assertTrue(track.matchesSearchToken("sigur"))
        assertTrue(track.matchesSearchToken("byrjun"))
        assertFalse(track.matchesSearchToken("ambient"))
        assertFalse(track.matchesSearchToken("opaque"))

        val playlist = Playlist(
            id = MediaId.spotify("opaquePlaylistId999"),
            name = "Café Nocturne",
            owner = "Łukasz",
            coverArt = null,
            songCount = 12,
            durationSec = 2400,
        )
        assertTrue(playlist.matchesSearchToken("cafe"))
        assertTrue(playlist.matchesSearchToken("lukasz"))
        assertFalse(playlist.matchesSearchToken("opaque"))

        assertFalse((null as String?).containsSearchToken("a"))
        assertFalse("   ".containsSearchToken(" "))
    }
}
