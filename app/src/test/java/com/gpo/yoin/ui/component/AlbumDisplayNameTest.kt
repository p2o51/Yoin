package com.gpo.yoin.ui.component

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Album names on surfaces that don't carry the release's kind (Activities, Jump Back In captions, song rows, Now
 * Playing's "playing from", the queue): Apple Music's " - Single" / " - EP" go (owner 2026-11-27, "girl, get up. -
 * Single" on Home's Activities), other services' names stay as they are.
 */
class AlbumDisplayNameTest {

    @Test
    fun should_dropAppleMusicsKindSuffix_when_theKindIsNotKnown() {
        assertEquals("girl, get up.", albumDisplayName("girl, get up. - Single", MediaId.PROVIDER_APPLE_MUSIC))
        assertEquals("Z", albumDisplayName("Z - EP", MediaId.PROVIDER_APPLE_MUSIC))
        assertEquals("SOS", albumDisplayName("SOS", MediaId.PROVIDER_APPLE_MUSIC))
        // Nothing left: the name stays.
        assertEquals(" - Single", albumDisplayName(" - Single", MediaId.PROVIDER_APPLE_MUSIC))
    }

    @Test
    fun should_keepOtherServicesNames_when_theKindIsNotKnown() {
        assertEquals("Live - EP", albumDisplayName("Live - EP", MediaId.PROVIDER_SUBSONIC))
        assertEquals("Live - EP", albumDisplayName("Live - EP", MediaId.PROVIDER_SPOTIFY))
        assertEquals("Live - EP", albumDisplayName("Live - EP", null))
    }

    @Test
    fun should_followTheKind_when_itIsKnown() {
        assertEquals("Live", albumDisplayName("Live - EP", MediaId.PROVIDER_SUBSONIC, ReleaseType.EP))
        assertEquals("Live - EP", albumDisplayName("Live - EP", MediaId.PROVIDER_APPLE_MUSIC, ReleaseType.Album))
    }

    @Test
    fun should_nameTheAlbumWithoutTheSuffix_when_aSongOrAPlayContextCarriesIt() {
        val song = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1865239527"),
            title = "girl, get up.",
            artist = "Doechii & SZA",
            artistId = null,
            album = "girl, get up. - Single",
            albumId = null,
            coverArt = null,
            durationSec = 188,
            trackNumber = 1,
            year = 2025,
            genre = null,
            userRating = null,
        )
        assertEquals("girl, get up.", song.shownAlbum)
        assertEquals(
            "girl, get up.",
            ActivityContext.Album(albumId = "applemusic:1865239526", albumName = "girl, get up. - Single").shownAlbumName,
        )
        assertEquals(
            "Live - EP",
            ActivityContext.Album(albumId = "subsonic:al-1", albumName = "Live - EP").shownAlbumName,
        )
    }
}
