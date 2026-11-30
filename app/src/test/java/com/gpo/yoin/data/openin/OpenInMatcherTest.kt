package com.gpo.yoin.data.openin

import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun should_extractUrlSlug_when_metadataIsMissing() {
        val albumWithSlug = YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/1499378108")!!
        val encodedSlug = YoinMusicLinkParser.parse("https://music.apple.com/jp/song/%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B/1489999999")!!
        val noSlug = YoinMusicLinkParser.parse("https://music.apple.com/us/album/1499378108")!!
        val qobuzSlug = YoinMusicLinkParser.parse("https://open.qobuz.com/album/after-hours/0060250883329")!!
        val qobuzNoSlug = YoinMusicLinkParser.parse("https://open.qobuz.com/track/19512572")!!
        val tidalNoSlug = YoinMusicLinkParser.parse("https://tidal.com/browse/track/251380837")!!
        val amazonArtist = YoinMusicLinkParser.parse("https://music.amazon.com/artists/B00197K30Y/yoasobi")!!
        val spotify = YoinMusicLinkParser.parse("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj")!!

        assertEquals("after hours", OpenInMatcher.offlineKeywordFromLink(albumWithSlug))
        assertEquals("夜に駆ける", OpenInMatcher.offlineKeywordFromLink(encodedSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(noSlug))
        assertEquals("after hours", OpenInMatcher.offlineKeywordFromLink(qobuzSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(qobuzNoSlug))
        assertNull(OpenInMatcher.offlineKeywordFromLink(tidalNoSlug))
        assertEquals("yoasobi", OpenInMatcher.offlineKeywordFromLink(amazonArtist))
        assertNull(OpenInMatcher.offlineKeywordFromLink(spotify))
    }
}
