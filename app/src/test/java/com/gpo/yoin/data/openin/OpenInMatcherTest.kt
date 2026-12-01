package com.gpo.yoin.data.openin

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.search.SearchPageBest
import com.gpo.yoin.shared.search.SearchTileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenInMatcherTest {

    @Test
    fun should_omitCurator_when_buildingPlaylistSearchKeyword() {
        val metadata = MusicLinkMetadata(
            kind = YoinMusicLinkKind.Playlist,
            title = "Late Night Drives",
            artist = "Apple Music Pop",
        )

        assertEquals("Late Night Drives", OpenInMatcher.searchKeyword(metadata))
    }

    @Test
    fun should_stripTrackDecorations_when_buildingTrackSearchKeyword() {
        val metadata = MusicLinkMetadata(
            kind = YoinMusicLinkKind.Track,
            title = "Blinding Lights (Deluxe)",
            artist = "The Weeknd feat. Chromeo",
        )

        assertEquals("Blinding Lights The Weeknd", OpenInMatcher.searchKeyword(metadata))
    }

    @Test
    fun should_includeTitleAndArtist_when_buildingAlbumSearchKeyword() {
        val metadata = MusicLinkMetadata(
            kind = YoinMusicLinkKind.Album,
            title = "After Hours",
            artist = "The Weeknd",
        )

        assertEquals("After Hours The Weeknd", OpenInMatcher.searchKeyword(metadata))
    }

    @Test
    fun should_extractUrlSlugOnlyAfterKindSegment_when_metadataIsMissing() {
        val albumWithSlug = YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/1499378108")!!
        val encodedSlug = YoinMusicLinkParser.parse("https://music.apple.com/jp/song/%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B/1489999999")!!
        val applePlaceholder = YoinMusicLinkParser.parse("https://geo.music.apple.com/us/album/_/1499378108")!!
        val noSlug = YoinMusicLinkParser.parse("https://music.apple.com/us/album/1499378108")!!
        val qobuzSlug = YoinMusicLinkParser.parse("https://open.qobuz.com/album/after-hours/0060250883329")!!
        val qobuzLocaleSlug = YoinMusicLinkParser.parse("https://www.qobuz.com/us-en/album/songs-in-the-key-of-life/0060253780968")!!
        val qobuzNoSlug = YoinMusicLinkParser.parse("https://play.qobuz.com/album/0060250883329")!!
        val tidalSlug = YoinMusicLinkParser.parse("https://tidal.com/album/the-ascension/147569387/u")!!
        val tidalNoSlug = YoinMusicLinkParser.parse("https://listen.tidal.com/track/251380837")!!
        val amazonArtist = YoinMusicLinkParser.parse("https://music.amazon.com/artists/B00197K30Y/yoasobi")!!
        val amazonAlbumNoSlug = YoinMusicLinkParser.parse("https://music.amazon.co.jp/albums/B076YSK8CS")!!
        val amazonTrackNoSlug = YoinMusicLinkParser.parse("https://music.amazon.com/tracks/B0C1477R5V")!!
        val spotify = YoinMusicLinkParser.parse("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj")!!

        assertEquals("after hours", OpenInMatcher.offlineKeywordFromLink(albumWithSlug))
        assertEquals("夜に駆ける", OpenInMatcher.offlineKeywordFromLink(encodedSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(applePlaceholder))
        assertNull(OpenInMatcher.offlineKeywordFromLink(noSlug))
        assertEquals("after hours", OpenInMatcher.offlineKeywordFromLink(qobuzSlug))
        assertEquals("songs in the key of life", OpenInMatcher.offlineKeywordFromLink(qobuzLocaleSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(qobuzNoSlug))
        assertEquals("the ascension", OpenInMatcher.offlineKeywordFromLink(tidalSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(tidalNoSlug))
        assertEquals("yoasobi", OpenInMatcher.offlineKeywordFromLink(amazonArtist))
        assertNull(OpenInMatcher.offlineKeywordFromLink(amazonAlbumNoSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(amazonTrackNoSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(spotify))
    }

    @Test
    fun should_rankOriginalAboveCoverAndPinBestMatch_when_metadataIsKnown() {
        val cover = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "cover-1"),
            title = "Blinding Lights The Weeknd",
            artist = "Pancadão GD Som",
            artistId = null,
            album = "Covers",
            albumId = null,
            coverArt = null,
            durationSec = 198,
            trackNumber = 1,
            year = 2021,
            genre = null,
            userRating = null,
        )
        val original = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "real-1"),
            title = "Blinding Lights",
            artist = "The Weeknd",
            artistId = null,
            album = "After Hours",
            albumId = null,
            coverArt = null,
            durationSec = 200,
            trackNumber = 9,
            year = 2020,
            genre = null,
            userRating = null,
        )
        val metadata = MusicLinkMetadata(
            kind = YoinMusicLinkKind.Track,
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationSec = 200,
        )

        val ranking = OpenInMatcher.rankResults(metadata, SearchResults(tracks = listOf(cover, original)))

        assertEquals(listOf("real-1", "cover-1"), ranking.results.tracks.map { it.id.rawId })
        assertEquals(SearchPageBest(SearchTileKind.Song, 0), ranking.pinnedBest)
        assertTrue("song:applemusic:real-1" in ranking.relevantKeys)
        assertFalse("song:applemusic:cover-1" in ranking.relevantKeys)
    }

    @Test
    fun should_rankLocalizedCrossScriptOriginalAboveCover_when_storefrontTranslatesArtistName() {
        val cover = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "cover-1"),
            title = "Blinding Lights The Weeknd",
            artist = "Pancadão GD Som",
            artistId = null,
            album = "Covers",
            albumId = null,
            coverArt = null,
            durationSec = 185,
            trackNumber = 1,
            year = 2021,
            genre = null,
            userRating = null,
        )
        val localizedOriginal = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "real-jp-1"),
            title = "Blinding Lights",
            artist = "ザ・ウィークエンド",
            artistId = null,
            album = "After Hours",
            albumId = null,
            coverArt = null,
            durationSec = 200,
            trackNumber = 9,
            year = 2020,
            genre = null,
            userRating = null,
        )
        val unrelatedLatinCover = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "cover-2"),
            title = "Blinding Lights",
            artist = "Another Latin Artist",
            artistId = null,
            album = "Covers",
            albumId = null,
            coverArt = null,
            durationSec = 200,
            trackNumber = 2,
            year = 2022,
            genre = null,
            userRating = null,
        )
        val metadata = MusicLinkMetadata(
            kind = YoinMusicLinkKind.Track,
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationSec = 200,
        )

        val ranking = OpenInMatcher.rankResults(
            metadata,
            SearchResults(tracks = listOf(cover, unrelatedLatinCover, localizedOriginal)),
        )

        assertEquals(listOf("real-jp-1", "cover-1", "cover-2"), ranking.results.tracks.map { it.id.rawId })
        assertEquals(SearchPageBest(SearchTileKind.Song, 0), ranking.pinnedBest)
        assertTrue("song:applemusic:real-jp-1" in ranking.relevantKeys)
        assertFalse("song:applemusic:cover-1" in ranking.relevantKeys)
        assertFalse("song:applemusic:cover-2" in ranking.relevantKeys)
        assertEquals("Blinding Lights", OpenInMatcher.titleKeyword(metadata))
    }
}
