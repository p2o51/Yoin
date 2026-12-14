package com.gpo.yoin.shared.openin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The music-link golden vectors (shared/src/commonTest/resources/golden/music-links.json): every link and page
 * [YoinMusicLinkParserTest] and [YoinSpotifyPageParserTest] read, plus a few more shapes, each with what this
 * Kotlin answers, for ports that can't call :shared (HarmonyOS's Dart, lib/data/openin/music_link.dart) to replay.
 */
internal object MusicLinksGolden {

    const val FILE = "shared/src/commonTest/resources/golden/music-links.json"

    private const val ABOUT =
        "Golden vectors for Open in Yoin's link and page parsers (com.gpo.yoin.shared.openin: " +
            "YoinMusicLinkParser, YoinSpotifyPageParser; docs/open-in-yoin.md). Generated from :shared Kotlin by " +
            "MusicLinksGoldenTest (androidHostTest); do not edit by hand. parse: one value read as a link " +
            "(YoinMusicLinkParser.parse); findFirst: the first supported link in a text; a link is its service and " +
            "kind (Kotlin enum names), id, storefront, url and what follows from them (key, canonicalUrl, " +
            "needsRedirectResolution, supportsDirectOpen), null when none. spotifyPages: " +
            "YoinSpotifyPageParser.parse over saved open.spotify.com pages; servicePages: parseServicePage for a " +
            "service and kind; entities: decodeEntities."

    val parse = listOf(
        // Spotify web
        "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=a1b2c3d4e5f64789",
        "https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj",
        "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=xyz&pt=abc",
        "https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ?si=QWERTY",
        "https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp",
        "https://open.spotify.com/intl-de/track/3n3Ppam7vgaVa1iaRUc9Lp?si=1",
        "https://open.spotify.com/intl-ja/album/3GzwPyPZCyrqUTaurTaS23",
        "https://open.spotify.com/intl-pt/artist/64tJ2EAv1R6UaZqc4iOCyj",
        "https://open.spotify.com/intl-fr/track/0VjIjW4GlUZAMYd2vXMi3b?si=1",
        "https://open.spotify.com/embed/track/0VjIjW4GlUZAMYd2vXMi3b?utm_source=generator",
        "https://open.spotify.com/user/spotify/playlist/37i9dQZF1DXcBWIGoYBM5M",
        "http://play.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp",
        "open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b",
        "  https://OPEN.SPOTIFY.COM/track/0VjIjW4GlUZAMYd2vXMi3b).  ",
        "https://open.spotify.com/track/short",
        "https://open.spotify.com/episode/4rOoJ6Egrf8K2IrywzwOMk",
        "https://open.spotify.com/show/4rOoJ6Egrf8K2IrywzwOMk",
        "https://open.spotify.com/",
        "https://spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b",
        "https://open.spotify.com.evil.example/track/0VjIjW4GlUZAMYd2vXMi3b",
        "ftp://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b",
        "https://user@open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b",
        "https://open.spotify.com:443/track/0VjIjW4GlUZAMYd2vXMi3b",
        // Spotify URIs and short links
        "spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
        "spotify:album:4yP0hdKOZPNshxUOjY0cZj",
        "spotify:user:spotify:playlist:37i9dQZF1DXcBWIGoYBM5M",
        "spotify:episode:4rOoJ6Egrf8K2IrywzwOMk",
        "SPOTIFY:Track:0VjIjW4GlUZAMYd2vXMi3b?si=1",
        "https://spotify.link/ZbMi8QkTZDb",
        "https://spoti.fi/3xYzAbC",
        "spotify.app.link/AbCd1234?_p=c1",
        "https://spotify.link/",
        "https://spotify.link/ab",
        // Apple Music
        "https://music.apple.com/us/album/after-hours/1499378108?i=1499378615",
        "https://music.apple.com/us/album/after-hours/1499378108",
        "https://music.apple.com/gb/song/blinding-lights/1488408568",
        "https://music.apple.com/jp/artist/yoasobi/1487953183",
        "https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb",
        "https://music.apple.com/cn/playlist/my-mix/pl.u-mJjJTyKu8Zx1",
        "https://music.apple.com/jp/album/夜に駆ける/1487953175?i=1487953184",
        "https://music.apple.com/cn/album/%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B/1487953175",
        "https://music.apple.com/album/1487953175",
        "https://music.apple.com/us/album/after-hours/1499378108?l=zh-Hans-CN&i=1499378615",
        "https://music.apple.com/album/x/1499378108?i=1499378615",
        "https://geo.music.apple.com/us/album/_/1499378108?i=1499378615&mt=1&app=music",
        "https://embed.music.apple.com/US/album/after-hours/1499378108",
        "https://itunes.apple.com/us/album/after-hours/id1499378108?i=1499378615",
        "https://itunes.apple.com/us/album/after-hours/id1499378108",
        "https://itunes.apple.com/us/artist/the-weeknd/id479756766",
        "https://www.apple.com/apple-music/",
        "https://music.apple.com/us/station/the-weeknd-station/ra.479756766",
        "https://music.apple.com/us/music-video/blinding-lights/1500952066",
        "https://music.apple.com/us/browse",
        "https://podcasts.apple.com/us/podcast/x/id1200361736",
        "https://music.apple.com/us/album/after-hours/notanid",
        "https://music.apple.com/us/album/after-hours/1499378108?i=notanid",
        // TIDAL
        "https://tidal.com/browse/track/147569388?u",
        "https://tidal.com/album/the-ascension/147569387/u",
        "https://listen.tidal.com/artist/64638",
        "https://tidal.com/browse/playlist/1b538a7c-4f25-4435-942c-05264f950f49",
        "https://link.tidal.com/abc123",
        "https://listen.tidal.com/album/77646169/track/77646170",
        "https://tidal.com/browse/album/77646169/track/77646170/u",
        "https://tidal.com/browse/track/abc",
        "https://tidal.com/browse/track/1/2/3",
        "https://embed.tidal.com/tracks/147569388",
        // Qobuz
        "https://open.qobuz.com/track/100642716",
        "https://www.qobuz.com/us-en/album/songs-in-the-key-of-life/0060253780968",
        "https://open.qobuz.com/interpreter/stevie-wonder/20856",
        "https://play.qobuz.com/playlist/12345678",
        "https://open.qobuz.com/label/123456",
        // QQ Music
        "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV",
        "https://y.qq.com/n/ryqq_v2/albumDetail/000MkMni19ClKG",
        "https://y.qq.com/n/ryqq/singer/0025NhlN2yWrP4",
        "https://y.qq.com/n/ryqq/playlist/7326220501",
        "https://i.y.qq.com/n2/m/share/details/album.html?albummid=000MkMni19ClKG",
        "https://i.y.qq.com/n2/m/share/details/singer.html?singermid=0025NhlN2yWrP4",
        "https://i.y.qq.com/n2/m/share/details/taoge.html?id=7326220501",
        "https://i.y.qq.com/v8/playsong.html?songmid=0039MnYb0qxYhV",
        "https://i.y.qq.com/v8/playsong.html?songid=102065756",
        "https://i.y.qq.com/n2/m/share/details/album.html?albumid=14536",
        "https://y.qq.com/n/yqq/song/0039MnYb0qxYhV.html",
        "https://y.qq.com/n/yqq/playsquare/7326220501.html",
        "https://y.qq.com/n/m/detail/taoge/index.html?id=7326220501",
        "https://c6.y.qq.com/base/fcgi-bin/u?__=HxQt6by2D0bZ",
        "c6.y.qq.com/base/fcgi-bin/u?__=HxQt6by2D0bZ",
        "https://c6.y.qq.com/base/fcgi-bin/u",
        "https://y.qq.com/n/ryqq/toplist/4",
        // NetEase
        "https://music.163.com/#/song?id=186016",
        "https://music.163.com/song?id=186016&userid=1",
        "https://music.163.com/song/186016",
        "https://y.music.163.com/m/album?id=18905",
        "https://music.163.com/#/artist?id=6452",
        "https://music.163.com/#/playlist?id=3778678",
        "https://music.163.com/#/my/m/music/playlist?id=3778678",
        "https://music.163.com/m/song?id=186016",
        "https://163cn.tv/blIYqVsJ",
        "https://music.163.com/#/song?id=abc",
        "https://music.163.com/#/mv?id=5436712",
        // YOI-63: NetEase radio programs (playlists `program:<id>`) and QQ Music's app share pages.
        "https://music.163.com/program?id=2061034798",
        "https://music.163.com/m/program?id=2061034798&userid=1",
        "https://music.163.com/#/program?id=2061034798",
        "https://music.163.com/program?id=abc",
        "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?id=7326220501",
        "https://i.y.qq.com/n2/m/share/details/taoge.html?id=7326220501&hosteuin=x",
        // Amazon Music
        "https://music.amazon.com/albums/B01NBTSVDN?trackAsin=B01NBTSVDL&ref=dm_sh",
        "https://music.amazon.co.jp/albums/B076YSK8CS",
        "https://music.amazon.de/tracks/B08XYZ1234/some-song",
        "https://music.amazon.com/artists/B000QJPHZ2/the-weeknd",
        "https://music.amazon.co.uk/user-playlists/a1b2c3d4e5f6",
        "https://www.amazon.com/dp/B076YSK8CS",
        "https://music.amazon.com.co/albums/B076YSK8CS",
        "https://music.amazon.com/podcasts/B076YSK8CS",
        // LINE MUSIC
        "https://music.line.me/webapp/track/mt000000002737776c",
        "https://music.line.me/launch?target=track&item=mt000000002737776c",
        "https://music.line.me/album/mb0000000001740a8f",
        "https://music.line.me/launch?target=video&item=mt000000002737776c",
        // Deezer
        "https://www.deezer.com/track/4034974241",
        "https://www.deezer.com/fr/album/189054902?utm_source=deezer",
        "deezer.com/pt-br/artist/108153772",
        "https://www.deezer.com/en/playlist/908622995",
        "https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs",
        "https://link.deezer.com/30ALhUq3CdHvX8Ds6SUGs",
        "https://deezer.page.link/AbCd1234",
        "https://www.deezer.com/en/",
        "https://www.deezer.com/en/show/1234",
        "https://www.deezer.com/track/notanid",
        // Not links
        "",
        "   ",
        "Blinding Lights The Weeknd",
        "https://www.youtube.com/watch?v=4NRXx6U8ABQ",
        "https://example.com/open.spotify.com",
    )

    val findFirst = listOf(
        "Check out this song! Blinding Lights by The Weeknd https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=abc",
        "听这首：https://music.apple.com/cn/album/after-hours/1499378108?i=1499378615，太好听了。",
        "Listen (https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj).",
        "Apple: https://music.apple.com/us/album/after-hours/1499378108 Spotify: https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj",
        "spotify:track:0VjIjW4GlUZAMYd2vXMi3b or https://music.apple.com/us/song/x/1488408568",
        "https://www.apple.com/music/ and https://open.spotify.com/episode/4rOoJ6Egrf8K2IrywzwOMk " +
            "then https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp",
        "",
        "Blinding Lights The Weeknd",
        "https://www.youtube.com/watch?v=4NRXx6U8ABQ",
        "see https://example.com/open.spotify.com",
        "https://spotify.link/ZbMi8QkTZDb",
        "Mr. Brightside - The Killers https://spotify.link/ZbMi8QkTZDb",
        "分享周杰伦的单曲《晴天》: https://c6.y.qq.com/base/fcgi-bin/u?__=HxQt6by2D0bZ",
        "分享单曲：https://music.163.com/#/song?id=186016",
        "Listen https://music.line.me/webapp/track/mt000000002737776c",
        "listen 🎧 https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs",
        "「夜に駆ける」https://music.apple.com/jp/album/夜に駆ける/1487953175?i=1487953184」",
        "<a href=\"https://tidal.com/browse/track/147569388\">TIDAL</a>",
        "'https://open.qobuz.com/track/100642716' and more",
        "Amazon: music.amazon.co.jp/albums/B076YSK8CS?trackAsin=B076YSKX5Q, nice",
        "Two: spotify:user:someone:playlist:37i9dQZF1DXcBWIGoYBM5M then https://www.deezer.com/track/4034974241",
        "OPEN.SPOTIFY.COM/TRACK/0VjIjW4GlUZAMYd2vXMi3b",
        "https://music.163.com/#/song?id=186016　全角空格之后",
    )

    class ServicePage(val name: String, val service: YoinMusicLinkService, val kind: YoinMusicLinkKind, val html: String)

    val spotifyPages = listOf(
        "TRACK_MR_BRIGHTSIDE" to SpotifyPageFixtures.TRACK_MR_BRIGHTSIDE,
        "TRACK_STAY" to SpotifyPageFixtures.TRACK_STAY,
        "TRACK_YORU_NI_KAKERU" to SpotifyPageFixtures.TRACK_YORU_NI_KAKERU,
        "ALBUM_AFTER_HOURS" to SpotifyPageFixtures.ALBUM_AFTER_HOURS,
        "ARTIST_THE_WEEKND" to SpotifyPageFixtures.ARTIST_THE_WEEKND,
        "PLAYLIST_TODAYS_TOP_HITS" to SpotifyPageFixtures.PLAYLIST_TODAYS_TOP_HITS,
        "title tag only" to """
            <html><head>
            <title>Mr. Brightside - Song, Lyrics, and Music Video by The Killers | Spotify</title>
            </head></html>
        """.trimIndent(),
        "artist from description" to """
            <meta content="Blinding Lights" property="og:title">
            <meta property='og:description' content='The Weeknd &amp; Friends · After Hours · Song · 2020'>
            <meta property="og:type" content="music.song">
        """.trimIndent(),
        "not Spotify" to "<html><body>Not found</body></html>",
        "plain description" to """
            <meta property="og:title" content="Levitating">
            <meta name="description" content="Listen to Levitating on Spotify. Song · Dua Lipa · 2020">
            <meta property="og:description" content="Listen to Levitating on Spotify. Song · Dua Lipa · 2020">
            <meta property="og:image" content="http://i.scdn.co/image/abc">
        """.trimIndent(),
        "playlist title suffix" to """
            <title>Today’s Top Hits | Spotify Playlist</title>
            <meta property="og:description" content="Playlist · Spotify · 50 items · 33.5M saves">
        """.trimIndent(),
    )

    val servicePages = listOf(
        ServicePage(
            "TIDAL track",
            YoinMusicLinkService.Tidal,
            YoinMusicLinkKind.Track,
            """<title>Make Me An Offer I Cannot Refuse by Sufjan Stevens on TIDAL</title>
               <meta property="og:title" content="Sufjan Stevens - Make Me An Offer I Cannot Refuse">""",
        ),
        ServicePage(
            "TIDAL track, og:title only",
            YoinMusicLinkService.Tidal,
            YoinMusicLinkKind.Track,
            """<title>TIDAL</title><meta property="og:title" content="Sufjan Stevens - Make Me An Offer I Cannot Refuse">""",
        ),
        ServicePage(
            "TIDAL artist",
            YoinMusicLinkService.Tidal,
            YoinMusicLinkKind.Artist,
            """<title>Sufjan Stevens on TIDAL</title><meta property="og:image" content="https://resources.tidal.com/images/a.jpg">""",
        ),
        ServicePage(
            "Qobuz album",
            YoinMusicLinkService.Qobuz,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="Songs In The Key Of Life by Stevie Wonder is on Qobuz.com">""",
        ),
        ServicePage(
            "Qobuz artist",
            YoinMusicLinkService.Qobuz,
            YoinMusicLinkKind.Artist,
            """<title>Stevie Wonder | Qobuz</title>""",
        ),
        ServicePage(
            "Amazon track",
            YoinMusicLinkService.AmazonMusic,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="Hard Times – Miko Marks"><meta property="music:duration" content="220">""",
        ),
        ServicePage(
            "Amazon album, hyphen",
            YoinMusicLinkService.AmazonMusic,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="Our Country - Miko Marks">""",
        ),
        ServicePage(
            "Amazon placeholder",
            YoinMusicLinkService.AmazonMusic,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="Amazon Music">""",
        ),
        ServicePage(
            "LINE track",
            YoinMusicLinkService.LineMusic,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="YES or YES - TWICE"><meta property="og:description" content="LINE MUSICで TWICE 「YES or YES」 を聴こう！">""",
        ),
        ServicePage(
            "LINE album, dash only",
            YoinMusicLinkService.LineMusic,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="Formula of Love - TWICE">""",
        ),
        ServicePage(
            "QQ song page",
            YoinMusicLinkService.QQMusic,
            YoinMusicLinkKind.Track,
            """<title>晴天 - 周杰伦 - 单曲 - 网络歌曲 - QQ音乐-千万正版音乐海量无损曲库新歌热歌天天畅听的高品质音乐平台！</title>""",
        ),
        ServicePage(
            "NetEase song page",
            YoinMusicLinkService.NetEaseMusic,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="晴天"><meta property="og:music:artist" content="周杰伦"><meta property="og:music:album" content="叶惠美"><meta property="og:image" content="http://p1.music.126.net/x.jpg">""",
        ),
        ServicePage(
            "NetEase placeholder",
            YoinMusicLinkService.NetEaseMusic,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="网易云音乐">""",
        ),
        ServicePage(
            "Deezer page",
            YoinMusicLinkService.Deezer,
            YoinMusicLinkKind.Track,
            """<meta property="og:title" content="Espresso"><meta property="og:image" content="https://cdn-images.dzcdn.net/images/cover/x/500x500.jpg">""",
        ),
        ServicePage(
            "Deezer placeholder",
            YoinMusicLinkService.Deezer,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="Deezer">""",
        ),
        ServicePage(
            "Apple Music page",
            YoinMusicLinkService.AppleMusic,
            YoinMusicLinkKind.Album,
            """<meta property="og:title" content="After Hours by The Weeknd on Apple Music">""",
        ),
        ServicePage(
            "Spotify through parseServicePage",
            YoinMusicLinkService.Spotify,
            YoinMusicLinkKind.Track,
            SpotifyPageFixtures.TRACK_MR_BRIGHTSIDE,
        ),
    )

    val entities = listOf(
        "Tom &amp; Jerry&#39;s &#x201C;Song&#8221;",
        "a &bogus; b",
        "no entities",
        "&lt;b&gt; &quot;q&quot; &apos;a&apos; &nbsp;x",
        "&#128512; &#x1F600; &#99999999;",
    )

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT))).append(",\n")
        append("  \"parse\": [\n")
        parse.forEachIndexed { i, value ->
            val vector = JsonObject(mapOf("input" to JsonPrimitive(value), "link" to linkJson(YoinMusicLinkParser.parse(value))))
            append("    ").append(encode(vector)).append(if (i == parse.lastIndex) "\n" else ",\n")
        }
        append("  ],\n  \"findFirst\": [\n")
        findFirst.forEachIndexed { i, text ->
            val vector = JsonObject(mapOf("input" to JsonPrimitive(text), "link" to linkJson(YoinMusicLinkParser.findFirst(text))))
            append("    ").append(encode(vector)).append(if (i == findFirst.lastIndex) "\n" else ",\n")
        }
        append("  ],\n  \"spotifyPages\": [\n")
        spotifyPages.forEachIndexed { i, (name, html) ->
            val vector = JsonObject(
                mapOf(
                    "name" to JsonPrimitive(name),
                    "html" to JsonPrimitive(html),
                    "meta" to metaJson(YoinSpotifyPageParser.parse(html)),
                ),
            )
            append("    ").append(encode(vector)).append(if (i == spotifyPages.lastIndex) "\n" else ",\n")
        }
        append("  ],\n  \"servicePages\": [\n")
        servicePages.forEachIndexed { i, page ->
            val vector = JsonObject(
                mapOf(
                    "name" to JsonPrimitive(page.name),
                    "service" to JsonPrimitive(page.service.name),
                    "kind" to JsonPrimitive(page.kind.name),
                    "html" to JsonPrimitive(page.html),
                    "meta" to metaJson(YoinSpotifyPageParser.parseServicePage(page.service, page.kind, page.html)),
                ),
            )
            append("    ").append(encode(vector)).append(if (i == servicePages.lastIndex) "\n" else ",\n")
        }
        append("  ],\n  \"entities\": [\n")
        entities.forEachIndexed { i, text ->
            val vector = JsonObject(
                mapOf("input" to JsonPrimitive(text), "decoded" to JsonPrimitive(YoinSpotifyPageParser.decodeEntities(text))),
            )
            append("    ").append(encode(vector)).append(if (i == entities.lastIndex) "\n" else ",\n")
        }
        append("  ]\n}\n")
    }

    private fun linkJson(link: YoinMusicLink?): JsonElement = link?.let {
        JsonObject(
            mapOf(
                "service" to JsonPrimitive(it.service.name),
                "kind" to JsonPrimitive(it.kind.name),
                "id" to JsonPrimitive(it.id),
                "storefront" to (it.storefront?.let(::JsonPrimitive) ?: JsonNull),
                "url" to JsonPrimitive(it.url),
                "key" to JsonPrimitive(it.key),
                "canonicalUrl" to JsonPrimitive(it.canonicalUrl),
                "needsRedirectResolution" to JsonPrimitive(it.needsRedirectResolution),
                "supportsDirectOpen" to JsonPrimitive(it.supportsDirectOpen),
            ),
        )
    } ?: JsonNull

    private fun metaJson(meta: YoinSpotifyPageMeta): JsonElement = JsonObject(
        mapOf(
            "title" to (meta.title?.let(::JsonPrimitive) ?: JsonNull),
            "artist" to (meta.artist?.let(::JsonPrimitive) ?: JsonNull),
            "album" to (meta.album?.let(::JsonPrimitive) ?: JsonNull),
            "owner" to (meta.owner?.let(::JsonPrimitive) ?: JsonNull),
            "durationSec" to (meta.durationSec?.let(::JsonPrimitive) ?: JsonNull),
            "imageUrl" to (meta.imageUrl?.let(::JsonPrimitive) ?: JsonNull),
            "ogType" to (meta.ogType?.let(::JsonPrimitive) ?: JsonNull),
        ),
    )

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
