package com.gpo.yoin.shared.openin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YoinMusicLinkParserTest {

    private fun spotify(kind: YoinMusicLinkKind, id: String, url: String) =
        YoinMusicLink(YoinMusicLinkService.Spotify, kind, id, storefront = null, url = url)

    private fun apple(kind: YoinMusicLinkKind, id: String, storefront: String?, url: String) =
        YoinMusicLink(YoinMusicLinkService.AppleMusic, kind, id, storefront, url)

    // ── Spotify web links ──────────────────────────────────────────────

    @Test
    fun should_readSpotifyTrack_when_linkCarriesSiParameter() {
        val url = "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=a1b2c3d4e5f64789"
        assertEquals(spotify(YoinMusicLinkKind.Track, "0VjIjW4GlUZAMYd2vXMi3b", url), YoinMusicLinkParser.parse(url))
    }

    @Test
    fun should_readEverySpotifyKind_when_pathNamesIt() {
        val cases = mapOf(
            "https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj" to YoinMusicLinkKind.Album,
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=xyz&pt=abc" to YoinMusicLinkKind.Playlist,
            "https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ?si=QWERTY" to YoinMusicLinkKind.Artist,
            "https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp" to YoinMusicLinkKind.Track,
        )
        for ((url, kind) in cases) {
            assertEquals(kind, YoinMusicLinkParser.parse(url)?.kind, url)
            assertEquals(YoinMusicLinkService.Spotify, YoinMusicLinkParser.parse(url)?.service, url)
        }
    }

    @Test
    fun should_skipIntlSegment_when_linkIsLocalised() {
        val de = YoinMusicLinkParser.parse("https://open.spotify.com/intl-de/track/3n3Ppam7vgaVa1iaRUc9Lp?si=1")
        val ja = YoinMusicLinkParser.parse("https://open.spotify.com/intl-ja/album/3GzwPyPZCyrqUTaurTaS23")
        val ptBr = YoinMusicLinkParser.parse("https://open.spotify.com/intl-pt/artist/64tJ2EAv1R6UaZqc4iOCyj")
        assertEquals("3n3Ppam7vgaVa1iaRUc9Lp", de?.id)
        assertEquals(YoinMusicLinkKind.Album, ja?.kind)
        assertEquals(YoinMusicLinkKind.Artist, ptBr?.kind)
    }

    @Test
    fun should_readEmbedAndLegacyUserPlaylist_when_shapesAreOld() {
        assertEquals(
            "0VjIjW4GlUZAMYd2vXMi3b",
            YoinMusicLinkParser.parse("https://open.spotify.com/embed/track/0VjIjW4GlUZAMYd2vXMi3b?utm_source=generator")?.id,
        )
        val legacy = YoinMusicLinkParser.parse("https://open.spotify.com/user/spotify/playlist/37i9dQZF1DXcBWIGoYBM5M")
        assertEquals(YoinMusicLinkKind.Playlist, legacy?.kind)
        assertEquals("37i9dQZF1DXcBWIGoYBM5M", legacy?.id)
        assertEquals("3n3Ppam7vgaVa1iaRUc9Lp", YoinMusicLinkParser.parse("http://play.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp")?.id)
    }

    @Test
    fun should_readLinkWithoutScheme_when_pastedBare() {
        assertEquals(
            "0VjIjW4GlUZAMYd2vXMi3b",
            YoinMusicLinkParser.parse("open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b")?.id,
        )
    }

    @Test
    fun should_rejectSpotifyLink_when_idIsMalformedOrKindUnsupported() {
        assertNull(YoinMusicLinkParser.parse("https://open.spotify.com/track/short"))
        assertNull(YoinMusicLinkParser.parse("https://open.spotify.com/episode/4rOoJ6Egrf8K2IrywzwOMk"))
        assertNull(YoinMusicLinkParser.parse("https://open.spotify.com/show/4rOoJ6Egrf8K2IrywzwOMk"))
        assertNull(YoinMusicLinkParser.parse("https://open.spotify.com/"))
        assertNull(YoinMusicLinkParser.parse("https://spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"))
        assertNull(YoinMusicLinkParser.parse("https://open.spotify.com.evil.example/track/0VjIjW4GlUZAMYd2vXMi3b"))
        assertNull(YoinMusicLinkParser.parse("ftp://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"))
    }

    // ── Spotify URIs and short links ──────────────────────────────────

    @Test
    fun should_readSpotifyUri_when_textIsAUri() {
        assertEquals(
            spotify(YoinMusicLinkKind.Track, "0VjIjW4GlUZAMYd2vXMi3b", "spotify:track:0VjIjW4GlUZAMYd2vXMi3b"),
            YoinMusicLinkParser.parse("spotify:track:0VjIjW4GlUZAMYd2vXMi3b"),
        )
        assertEquals(YoinMusicLinkKind.Album, YoinMusicLinkParser.parse("spotify:album:4yP0hdKOZPNshxUOjY0cZj")?.kind)
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            YoinMusicLinkParser.parse("spotify:user:spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")?.id,
        )
        assertNull(YoinMusicLinkParser.parse("spotify:episode:4rOoJ6Egrf8K2IrywzwOMk"))
    }

    @Test
    fun should_markShortLinkForRedirect_when_hostIsSpotifyLink() {
        val link = YoinMusicLinkParser.parse("https://spotify.link/ZbMi8QkTZDb")
        assertEquals(YoinMusicLinkKind.ShortLink, link?.kind)
        assertEquals("ZbMi8QkTZDb", link?.id)
        assertTrue(link!!.needsRedirectResolution)
        assertEquals("https://spotify.link/ZbMi8QkTZDb", link.canonicalUrl)
        assertEquals(YoinMusicLinkKind.ShortLink, YoinMusicLinkParser.parse("https://spoti.fi/3xYzAbC")?.kind)
        assertEquals(YoinMusicLinkKind.ShortLink, YoinMusicLinkParser.parse("spotify.app.link/AbCd1234?_p=c1")?.kind)
        assertNull(YoinMusicLinkParser.parse("https://spotify.link/"))
    }

    // ── Apple Music ───────────────────────────────────────────────────

    @Test
    fun should_readAppleMusicSong_when_albumLinkHasTrackParameter() {
        val url = "https://music.apple.com/us/album/after-hours/1499378108?i=1499378615"
        assertEquals(apple(YoinMusicLinkKind.Track, "1499378615", "us", url), YoinMusicLinkParser.parse(url))
    }

    @Test
    fun should_readAppleMusicKinds_when_pathNamesThem() {
        assertEquals(
            apple(
                YoinMusicLinkKind.Album,
                "1499378108",
                "us",
                "https://music.apple.com/us/album/after-hours/1499378108",
            ),
            YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/1499378108"),
        )
        val song = YoinMusicLinkParser.parse("https://music.apple.com/gb/song/blinding-lights/1488408568")
        assertEquals(YoinMusicLinkKind.Track, song?.kind)
        assertEquals("gb", song?.storefront)
        val artist = YoinMusicLinkParser.parse("https://music.apple.com/jp/artist/yoasobi/1487953183")
        assertEquals(YoinMusicLinkKind.Artist, artist?.kind)
        assertEquals("1487953183", artist?.id)
        val playlist = YoinMusicLinkParser.parse(
            "https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb",
        )
        assertEquals(YoinMusicLinkKind.Playlist, playlist?.kind)
        assertEquals("pl.f4d106fed2bd41149aaacabb233eb5eb", playlist?.id)
        val userPlaylist = YoinMusicLinkParser.parse("https://music.apple.com/cn/playlist/my-mix/pl.u-mJjJTyKu8Zx1")
        assertEquals("pl.u-mJjJTyKu8Zx1", userPlaylist?.id)
    }

    @Test
    fun should_readAppleMusicLink_when_slugIsUnicodeOrMissing() {
        val unicode = YoinMusicLinkParser.parse("https://music.apple.com/jp/album/夜に駆ける/1487953175?i=1487953184")
        assertEquals(YoinMusicLinkKind.Track, unicode?.kind)
        assertEquals("1487953184", unicode?.id)
        assertEquals("jp", unicode?.storefront)
        val encoded = YoinMusicLinkParser.parse(
            "https://music.apple.com/cn/album/%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B/1487953175",
        )
        assertEquals(YoinMusicLinkKind.Album, encoded?.kind)
        assertEquals("1487953175", YoinMusicLinkParser.parse("https://music.apple.com/album/1487953175")?.id)
        assertNull(YoinMusicLinkParser.parse("https://music.apple.com/album/1487953175")?.storefront)
        assertEquals(
            "1499378615",
            YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/1499378108?l=zh-Hans-CN&i=1499378615")?.id,
        )
    }

    @Test
    fun should_readAppleMusicLink_when_hostIsGeoOrLegacyItunes() {
        val geo = YoinMusicLinkParser.parse("https://geo.music.apple.com/us/album/_/1499378108?i=1499378615&mt=1&app=music")
        assertEquals(YoinMusicLinkKind.Track, geo?.kind)
        val legacy = YoinMusicLinkParser.parse("https://itunes.apple.com/us/album/after-hours/id1499378108?i=1499378615")
        assertEquals(apple(YoinMusicLinkKind.Track, "1499378615", "us", "https://itunes.apple.com/us/album/after-hours/id1499378108?i=1499378615"), legacy)
        val legacyAlbum = YoinMusicLinkParser.parse("https://itunes.apple.com/us/album/after-hours/id1499378108")
        assertEquals(YoinMusicLinkKind.Album, legacyAlbum?.kind)
        assertEquals("1499378108", legacyAlbum?.id)
        val legacyArtist = YoinMusicLinkParser.parse("https://itunes.apple.com/us/artist/the-weeknd/id479756766")
        assertEquals(YoinMusicLinkKind.Artist, legacyArtist?.kind)
    }

    @Test
    fun should_rejectAppleLink_when_notMusicContent() {
        assertNull(YoinMusicLinkParser.parse("https://www.apple.com/apple-music/"))
        assertNull(YoinMusicLinkParser.parse("https://music.apple.com/us/station/the-weeknd-station/ra.479756766"))
        assertNull(YoinMusicLinkParser.parse("https://music.apple.com/us/music-video/blinding-lights/1500952066"))
        assertNull(YoinMusicLinkParser.parse("https://music.apple.com/us/browse"))
        assertNull(YoinMusicLinkParser.parse("https://podcasts.apple.com/us/podcast/x/id1200361736"))
        assertNull(YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/notanid"))
    }

    // ── Canonical form and keys ───────────────────────────────────────

    @Test
    fun should_shareKey_when_linksDifferOnlyInDecoration() {
        val a = YoinMusicLinkParser.parse("https://open.spotify.com/intl-fr/track/0VjIjW4GlUZAMYd2vXMi3b?si=1")!!
        val b = YoinMusicLinkParser.parse("spotify:track:0VjIjW4GlUZAMYd2vXMi3b")!!
        assertEquals(a.key, b.key)
        assertEquals("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b", a.canonicalUrl)
        val song = YoinMusicLinkParser.parse("https://music.apple.com/album/x/1499378108?i=1499378615")!!
        assertEquals("https://music.apple.com/us/song/1499378615", song.canonicalUrl)
    }

    // ── Finding a link in shared text ─────────────────────────────────

    @Test
    fun should_findLink_when_sharedTextWrapsIt() {
        val text = "Check out this song! Blinding Lights by The Weeknd https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=abc"
        assertEquals("0VjIjW4GlUZAMYd2vXMi3b", YoinMusicLinkParser.findFirst(text)?.id)
    }

    @Test
    fun should_findLink_when_cjkPunctuationEndsIt() {
        val text = "听这首：https://music.apple.com/cn/album/after-hours/1499378108?i=1499378615，太好听了。"
        val link = YoinMusicLinkParser.findFirst(text)
        assertEquals("1499378615", link?.id)
        assertEquals("cn", link?.storefront)
        val trailing = "Listen (https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj)."
        assertEquals("4yP0hdKOZPNshxUOjY0cZj", YoinMusicLinkParser.findFirst(trailing)?.id)
    }

    @Test
    fun should_takeFirstLink_when_textHoldsSeveral() {
        val text = "Apple: https://music.apple.com/us/album/after-hours/1499378108 " +
            "Spotify: https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"
        assertEquals(YoinMusicLinkService.AppleMusic, YoinMusicLinkParser.findFirst(text)?.service)
        val uriFirst = "spotify:track:0VjIjW4GlUZAMYd2vXMi3b or https://music.apple.com/us/song/x/1488408568"
        assertEquals(YoinMusicLinkService.Spotify, YoinMusicLinkParser.findFirst(uriFirst)?.service)
    }

    @Test
    fun should_skipUnsupportedLinks_when_aSupportedOneFollows() {
        val text = "https://www.apple.com/music/ and https://open.spotify.com/episode/4rOoJ6Egrf8K2IrywzwOMk " +
            "then https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp"
        assertEquals("3n3Ppam7vgaVa1iaRUc9Lp", YoinMusicLinkParser.findFirst(text)?.id)
    }

    @Test
    fun should_findNothing_when_textHasNoMusicLink() {
        assertNull(YoinMusicLinkParser.findFirst(""))
        assertNull(YoinMusicLinkParser.findFirst("Blinding Lights The Weeknd"))
        assertNull(YoinMusicLinkParser.findFirst("https://www.youtube.com/watch?v=4NRXx6U8ABQ"))
        assertFalse(YoinMusicLinkParser.containsLink("see https://example.com/open.spotify.com"))
        assertTrue(YoinMusicLinkParser.containsLink("https://spotify.link/ZbMi8QkTZDb"))
    }

    @Test
    fun should_findShortLink_when_spotifyAppSharesIt() {
        val text = "Mr. Brightside - The Killers https://spotify.link/ZbMi8QkTZDb"
        val link = YoinMusicLinkParser.findFirst(text)
        assertEquals(YoinMusicLinkKind.ShortLink, link?.kind)
    }

    @Test
    fun should_parseTidalLinks_across_trackAlbumArtistPlaylistAndShort() {
        val track = YoinMusicLinkParser.parse("https://tidal.com/browse/track/147569388?u")
        assertEquals(YoinMusicLinkService.Tidal, track?.service)
        assertEquals(YoinMusicLinkKind.Track, track?.kind)
        assertEquals("147569388", track?.id)
        assertFalse(track?.supportsDirectOpen ?: true)

        val album = YoinMusicLinkParser.parse("https://tidal.com/album/the-ascension/147569387/u")
        assertEquals(YoinMusicLinkKind.Album, album?.kind)
        assertEquals("147569387", album?.id)

        val artist = YoinMusicLinkParser.parse("https://listen.tidal.com/artist/64638")
        assertEquals(YoinMusicLinkKind.Artist, artist?.kind)
        assertEquals("64638", artist?.id)

        val playlist = YoinMusicLinkParser.parse("https://tidal.com/browse/playlist/1b538a7c-4f25-4435-942c-05264f950f49")
        assertEquals(YoinMusicLinkKind.Playlist, playlist?.kind)

        val short = YoinMusicLinkParser.parse("https://link.tidal.com/abc123")
        assertEquals(YoinMusicLinkService.Tidal, short?.service)
        assertEquals(YoinMusicLinkKind.ShortLink, short?.kind)

        val albumContextTrack = YoinMusicLinkParser.parse("https://listen.tidal.com/album/77646169/track/77646170")
        assertEquals(YoinMusicLinkService.Tidal, albumContextTrack?.service)
        assertEquals(YoinMusicLinkKind.Track, albumContextTrack?.kind)
        assertEquals("77646170", albumContextTrack?.id)
        assertEquals("https://tidal.com/browse/track/77646170", albumContextTrack?.canonicalUrl)

        val browseAlbumTrack = YoinMusicLinkParser.parse("https://tidal.com/browse/album/77646169/track/77646170/u")
        assertEquals(YoinMusicLinkKind.Track, browseAlbumTrack?.kind)
        assertEquals("77646170", browseAlbumTrack?.id)
    }

    @Test
    fun should_parseQobuzLinks_across_kindsAndLocaleUrls() {
        val track = YoinMusicLinkParser.parse("https://open.qobuz.com/track/100642716")
        assertEquals(YoinMusicLinkService.Qobuz, track?.service)
        assertEquals(YoinMusicLinkKind.Track, track?.kind)
        assertEquals("100642716", track?.id)

        val album = YoinMusicLinkParser.parse("https://www.qobuz.com/us-en/album/songs-in-the-key-of-life/0060253780968")
        assertEquals(YoinMusicLinkKind.Album, album?.kind)
        assertEquals("0060253780968", album?.id)

        val artist = YoinMusicLinkParser.parse("https://open.qobuz.com/interpreter/stevie-wonder/20856")
        assertEquals(YoinMusicLinkKind.Artist, artist?.kind)
        assertEquals("20856", artist?.id)
    }

    @Test
    fun should_parseQQMusicLinks_including_shortAndMobileLinks() {
        val track = YoinMusicLinkParser.parse("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV")
        assertEquals(YoinMusicLinkService.QQMusic, track?.service)
        assertEquals(YoinMusicLinkKind.Track, track?.kind)
        assertEquals("0039MnYb0qxYhV", track?.id)

        val album = YoinMusicLinkParser.parse("https://i.y.qq.com/n2/m/share/details/album.html?albummid=000MkMni19ClKG")
        assertEquals(YoinMusicLinkKind.Album, album?.kind)
        assertEquals("000MkMni19ClKG", album?.id)

        val artist = YoinMusicLinkParser.parse("https://i.y.qq.com/n2/m/share/details/singer.html?singermid=0025NhlN2yWrP4")
        assertEquals(YoinMusicLinkKind.Artist, artist?.kind)
        assertEquals("0025NhlN2yWrP4", artist?.id)

        val playlist = YoinMusicLinkParser.parse("https://i.y.qq.com/n2/m/share/details/taoge.html?id=7326220501")
        assertEquals(YoinMusicLinkKind.Playlist, playlist?.kind)
        assertEquals("7326220501", playlist?.id)

        val short = YoinMusicLinkParser.findFirst("分享周杰伦的单曲《晴天》: https://c6.y.qq.com/base/fcgi-bin/u?__=HxQt6by2D0bZ")
        assertEquals(YoinMusicLinkService.QQMusic, short?.service)
        assertEquals(YoinMusicLinkKind.ShortLink, short?.kind)
        assertEquals("https://c6.y.qq.com/base/fcgi-bin/u?__=HxQt6by2D0bZ", short?.url)

        val legacySong = YoinMusicLinkParser.parse("https://y.qq.com/n/yqq/song/0039MnYb0qxYhV.html")
        assertEquals(YoinMusicLinkService.QQMusic, legacySong?.service)
        assertEquals(YoinMusicLinkKind.Track, legacySong?.kind)
        assertEquals("0039MnYb0qxYhV", legacySong?.id)

        val legacyTaoge = YoinMusicLinkParser.parse("https://y.qq.com/n/m/detail/taoge/index.html?id=7326220501")
        assertEquals(YoinMusicLinkKind.Playlist, legacyTaoge?.kind)
        assertEquals("7326220501", legacyTaoge?.id)
    }

    @Test
    fun should_parseNetEaseLinks_including_hashRoutesAnd163ShortLinks() {
        val hashSong = YoinMusicLinkParser.findFirst("分享单曲：https://music.163.com/#/song?id=186016")
        assertEquals(YoinMusicLinkService.NetEaseMusic, hashSong?.service)
        assertEquals(YoinMusicLinkKind.Track, hashSong?.kind)
        assertEquals("186016", hashSong?.id)

        val mobileAlbum = YoinMusicLinkParser.parse("https://y.music.163.com/m/album?id=18905")
        assertEquals(YoinMusicLinkKind.Album, mobileAlbum?.kind)
        assertEquals("18905", mobileAlbum?.id)

        val hashArtist = YoinMusicLinkParser.parse("https://music.163.com/#/artist?id=6452")
        assertEquals(YoinMusicLinkKind.Artist, hashArtist?.kind)
        assertEquals("6452", hashArtist?.id)

        val hashPlaylist = YoinMusicLinkParser.parse("https://music.163.com/#/playlist?id=3778678")
        assertEquals(YoinMusicLinkKind.Playlist, hashPlaylist?.kind)
        assertEquals("3778678", hashPlaylist?.id)

        val short = YoinMusicLinkParser.parse("https://163cn.tv/blIYqVsJ")
        assertEquals(YoinMusicLinkService.NetEaseMusic, short?.service)
        assertEquals(YoinMusicLinkKind.ShortLink, short?.kind)
    }

    @Test
    fun should_parseAmazonAndLineMusicLinks_and_ignoreNonMusicShoppingUrls() {
        val amazonTrack = YoinMusicLinkParser.parse("https://music.amazon.com/albums/B01NBTSVDN?trackAsin=B01NBTSVDL&ref=dm_sh")
        assertEquals(YoinMusicLinkService.AmazonMusic, amazonTrack?.service)
        assertEquals(YoinMusicLinkKind.Track, amazonTrack?.kind)
        assertEquals("B01NBTSVDL", amazonTrack?.id)
        assertEquals("com", amazonTrack?.storefront)

        val amazonJpAlbum = YoinMusicLinkParser.parse("https://music.amazon.co.jp/albums/B076YSK8CS")
        assertEquals(YoinMusicLinkKind.Album, amazonJpAlbum?.kind)
        assertEquals("co.jp", amazonJpAlbum?.storefront)
        assertEquals("https://music.amazon.co.jp/albums/B076YSK8CS", amazonJpAlbum?.canonicalUrl)

        assertNull(YoinMusicLinkParser.parse("https://www.amazon.com/dp/B076YSK8CS"))
        assertNull(YoinMusicLinkParser.parse("https://music.amazon.com.co/albums/B076YSK8CS"))

        val lineTrack = YoinMusicLinkParser.findFirst("Listen https://music.line.me/webapp/track/mt000000002737776c")
        assertEquals(YoinMusicLinkService.LineMusic, lineTrack?.service)
        assertEquals(YoinMusicLinkKind.Track, lineTrack?.kind)
        assertEquals("mt000000002737776c", lineTrack?.id)

        val lineLaunch = YoinMusicLinkParser.parse("https://music.line.me/launch?target=track&item=mt000000002737776c")
        assertEquals(YoinMusicLinkService.LineMusic, lineLaunch?.service)
        assertEquals(YoinMusicLinkKind.Track, lineLaunch?.kind)
        assertEquals("mt000000002737776c", lineLaunch?.id)

        val lineAlbum = YoinMusicLinkParser.parse("https://music.line.me/album/mb0000000001740a8f")
        assertEquals(YoinMusicLinkKind.Album, lineAlbum?.kind)
    }

    @Test
    fun should_parsePublicHtmlMeta_across_newServices() {
        val tidal = YoinSpotifyPageParser.parseServicePage(
            YoinMusicLinkService.Tidal,
            YoinMusicLinkKind.Track,
            """<title>Make Me An Offer I Cannot Refuse by Sufjan Stevens on TIDAL</title>
               <meta property="og:title" content="Sufjan Stevens - Make Me An Offer I Cannot Refuse">""",
        )
        assertEquals("Make Me An Offer I Cannot Refuse", tidal.title)
        assertEquals("Sufjan Stevens", tidal.artist)

        val qobuz = YoinSpotifyPageParser.parseServicePage(
            YoinMusicLinkService.Qobuz,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="Songs In The Key Of Life by Stevie Wonder is on Qobuz.com">""",
        )
        assertEquals("Songs In The Key Of Life", qobuz.title)
        assertEquals("Stevie Wonder", qobuz.artist)

        val amazon = YoinSpotifyPageParser.parseServicePage(
            YoinMusicLinkService.AmazonMusic,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="Hard Times – Miko Marks"><meta property="music:duration" content="220">""",
        )
        assertEquals("Hard Times", amazon.title)
        assertEquals("Miko Marks", amazon.artist)
        assertEquals(220, amazon.durationSec)

        val line = YoinSpotifyPageParser.parseServicePage(
            YoinMusicLinkService.LineMusic,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="YES or YES - TWICE"><meta property="og:description" content="LINE MUSICで TWICE 「YES or YES」 を聴こう！">""",
        )
        assertEquals("YES or YES", line.title)
        assertEquals("TWICE", line.artist)
    }

    @Test
    fun should_parseDeezerLinks_acrossKindsLocalesAndShortLinks() {
        val track = YoinMusicLinkParser.parse("https://www.deezer.com/track/4034974241")
        assertEquals(YoinMusicLinkService.Deezer, track?.service)
        assertEquals(YoinMusicLinkKind.Track, track?.kind)
        assertEquals("4034974241", track?.id)
        assertEquals("https://www.deezer.com/track/4034974241", track?.canonicalUrl)

        val localized = YoinMusicLinkParser.parse("https://www.deezer.com/fr/album/189054902?utm_source=deezer")
        assertEquals(YoinMusicLinkKind.Album, localized?.kind)
        assertEquals("189054902", localized?.id)
        assertEquals("https://www.deezer.com/album/189054902", localized?.canonicalUrl)

        val artist = YoinMusicLinkParser.parse("deezer.com/pt-br/artist/108153772")
        assertEquals(YoinMusicLinkKind.Artist, artist?.kind)
        assertEquals("108153772", artist?.id)

        val playlist = YoinMusicLinkParser.parse("https://www.deezer.com/en/playlist/908622995")
        assertEquals(YoinMusicLinkKind.Playlist, playlist?.kind)

        val short = YoinMusicLinkParser.findFirst("listen 🎧 https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs")
        assertEquals(YoinMusicLinkService.Deezer, short?.service)
        assertTrue(short?.needsRedirectResolution == true)
        assertEquals("https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs", short?.url)

        val firebase = YoinMusicLinkParser.parse("https://deezer.page.link/AbCd1234")
        assertEquals(YoinMusicLinkKind.ShortLink, firebase?.kind)

        // Not music: a Deezer page without an id, an unknown kind.
        assertNull(YoinMusicLinkParser.parse("https://www.deezer.com/en/"))
        assertNull(YoinMusicLinkParser.parse("https://www.deezer.com/en/show/1234"))
        assertNull(YoinMusicLinkParser.parse("https://www.deezer.com/track/notanid"))
    }

    @Test
    fun should_parseNetEasePlaylistShapes_and_radioPrograms_asPlaylists() {
        val shapes = listOf(
            "https://music.163.com/playlist?id=3778678",
            "https://music.163.com/#/playlist?id=3778678",
            "https://y.music.163.com/m/playlist?id=3778678&userid=1&creatorId=2",
            "music.163.com/m/playlist?id=3778678",
        )
        shapes.forEach { url ->
            val link = YoinMusicLinkParser.parse(url)
            assertEquals(YoinMusicLinkService.NetEaseMusic, link?.service, url)
            assertEquals(YoinMusicLinkKind.Playlist, link?.kind, url)
            assertEquals("3778678", link?.id, url)
            assertEquals("https://music.163.com/playlist?id=3778678", link?.canonicalUrl, url)
            assertEquals(false, link?.isNetEaseProgram, url)
        }
        val programs = listOf(
            "https://y.music.163.com/m/program?app_version=9.6.32&id=3735550455&userid=100&djId=200&dlt=0846",
            "https://music.163.com/program?id=3735550455",
            "https://music.163.com/#/program?id=3735550455",
            "https://music.163.com/m/program?id=3735550455",
        )
        programs.forEach { url ->
            val link = YoinMusicLinkParser.parse(url)
            assertEquals(YoinMusicLinkService.NetEaseMusic, link?.service, url)
            assertEquals(YoinMusicLinkKind.Playlist, link?.kind, url)
            assertEquals("program:3735550455", link?.id, url)
            assertEquals(true, link?.isNetEaseProgram, url)
            // The canonical URL is what the Inbox keeps; it reads back as the same program.
            assertEquals("https://music.163.com/program?id=3735550455", link?.canonicalUrl, url)
            assertEquals(link, YoinMusicLinkParser.parse(link!!.canonicalUrl)?.copy(url = link.url), url)
        }
        // A radio station (dj?id=) is not a program: nothing Yoin reads.
        assertNull(YoinMusicLinkParser.parse("https://music.163.com/#/djradio?id=4018741239"))
    }

    @Test
    fun should_findNetEaseLinks_inShareText() {
        val shared = "分享#CUPNOODLE MUSIC RADIO#的声音《Vol.6 Dank Sewers of Setagaya 阴暗潮湿的世田谷下水道》" +
            "https://163cn.tv/bmKrfCKc (@网易云音乐)"
        val short = YoinMusicLinkParser.findFirst(shared)
        assertEquals(YoinMusicLinkService.NetEaseMusic, short?.service)
        assertEquals(YoinMusicLinkKind.ShortLink, short?.kind)
        assertEquals("https://163cn.tv/bmKrfCKc", short?.url)

        val playlist = YoinMusicLinkParser.findFirst(
            "分享Someone创建的歌单「深夜」: https://y.music.163.com/m/playlist?id=3778678&userid=1 (来自@网易云音乐)",
        )
        assertEquals(YoinMusicLinkKind.Playlist, playlist?.kind)
        assertEquals("3778678", playlist?.id)

        val program = YoinMusicLinkParser.findFirst("听这期：https://music.163.com/#/program?id=3735550455，很好听")
        assertEquals("program:3735550455", program?.id)
    }

    @Test
    fun should_parseQQMusicPlaylistShapes_includingAppSharePages() {
        val shapes = listOf(
            "https://y.qq.com/n/ryqq/playlist/7326220501",
            "https://i.y.qq.com/n2/m/share/details/taoge.html?id=7326220501&hosteuin=abc**",
            "https://y.qq.com/w/taoge.html?id=7326220501",
            // The Android app's share page (synthetic hosteuin).
            "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?platform=11" +
                "&appshare=android_qq&appversion=20090805&hosteuin=oSynthetic0000**&id=7326220501" +
                "&redirecttag=mn.error.getInitialProps.timeout&mnst=503.82&ADTAG=h5_share_personalized_playlist",
            "https://y.qq.com/n3/other/pages/share/playlist/index.html?disstid=7326220501",
        )
        shapes.forEach { url ->
            val link = YoinMusicLinkParser.parse(url)
            assertEquals(YoinMusicLinkService.QQMusic, link?.service, url)
            assertEquals(YoinMusicLinkKind.Playlist, link?.kind, url)
            assertEquals("7326220501", link?.id, url)
            assertEquals("https://y.qq.com/n/ryqq/playlist/7326220501", link?.canonicalUrl, url)
        }
        val shared = YoinMusicLinkParser.findFirst(
            "分享歌单「春日」https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?" +
                "platform=11&hosteuin=oSynthetic0000**&id=7326220501&ADTAG=h5_share_personalized_playlist (@QQ音乐)",
        )
        assertEquals(YoinMusicLinkKind.Playlist, shared?.kind)
        assertEquals("7326220501", shared?.id)

        val short = YoinMusicLinkParser.findFirst("分享歌单「春日」: https://c6.y.qq.com/base/fcgi-bin/u?__=AbCdEf12 (@QQ音乐)")
        assertEquals(YoinMusicLinkKind.ShortLink, short?.kind)
        assertEquals(YoinMusicLinkService.QQMusic, short?.service)
    }
}
