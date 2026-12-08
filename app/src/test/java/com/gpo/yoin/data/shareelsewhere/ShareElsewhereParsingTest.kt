package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ShareElsewhereParsingTest {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun should_readSongs_when_qqSearchAnswers() {
        val root = json(
            """{"code":0,"data":{"song":{"list":[{"mid":"003WFMXk4O5ywc","title":"夜に駆ける (向夜晚奔去)","name":"夜に駆ける",
            "interval":261,"singer":[{"name":"YOASOBI"}],"album":{"mid":"002k2G8Z0j3wcO","title":"夜に駆ける"}}]}}}""",
        )
        val song = NetworkShareElsewhereSearcher.parseQq(root, ShareKind.Track).single()
        assertEquals("夜に駆ける (向夜晚奔去)", song.title)
        assertEquals("YOASOBI", song.artist)
        assertEquals(261, song.durationSec)
        assertEquals("https://y.qq.com/n/ryqq/songDetail/003WFMXk4O5ywc", song.url)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000002k2G8Z0j3wcO.jpg", song.artworkUrl)
    }

    @Test
    fun should_readAlbumsAndSingers_when_qqSearchAnswers() {
        val albums = json(
            """{"data":{"album":{"list":[{"albumMID":"000ogWqe3MoI5y","albumName":"THE BOOK","singerName":"YOASOBI",
            "publicTime":"2021-01-06","song_count":9}]}}}""",
        )
        val album = NetworkShareElsewhereSearcher.parseQq(albums, ShareKind.Album).single()
        assertEquals(2021, album.year)
        assertEquals(9, album.trackCount)
        assertEquals("https://y.qq.com/n/ryqq/albumDetail/000ogWqe3MoI5y", album.url)
        val singers = json("""{"data":{"singer":{"list":[{"singerMID":"001Erp1x1jDOoQ","singerName":"YOASOBI"}]}}}""")
        assertEquals("https://y.qq.com/n/ryqq/singer/001Erp1x1jDOoQ", NetworkShareElsewhereSearcher.parseQq(singers, ShareKind.Artist).single().url)
    }

    /** shc.y.qq.com's album answer keeps the old keys even with new_json=1 (captured 2026-12-07, trimmed). */
    @Test
    fun should_readOldFormatAlbums_when_shcAnswersAlbumSearch() {
        val root = json(
            """{"code":0,"data":{"album":{"curnum":1,"curpage":1,"list":[{"albumID":8220,"albumMID":"000MkMni19ClKG",
            "albumName":"叶惠美","albumName_hilight":"<em>叶惠美</em>",
            "albumPic":"http://y.gtimg.cn/music/photo_new/T002R180x180M000000MkMni19ClKG_5.jpg","publicTime":"2003-07-31",
            "singerID":4558,"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦",
            "singer_list":[{"id":4558,"mid":"0025NhlN2yWrP4","name":"周杰伦"}],"song_count":11,"type":0}],"totalnum":47},
            "keyword":"叶惠美","tab":8},"subcode":0}""",
        )
        val album = NetworkShareElsewhereSearcher.parseQq(root, ShareKind.Album).single()
        assertEquals("叶惠美", album.title)
        assertEquals("周杰伦", album.artist)
        assertEquals(2003, album.year)
        assertEquals(11, album.trackCount)
        assertEquals("https://y.qq.com/n/ryqq/albumDetail/000MkMni19ClKG", album.url)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000000MkMni19ClKG.jpg", album.artworkUrl)
    }

    @Test
    fun should_readOldFormatSongsAndNewFormatAlbums() {
        val songs = json(
            """{"data":{"song":{"list":[{"songmid":"0039MnYb0qxYhV","songname":"晴天","albummid":"000MkMni19ClKG",
            "albumname":"叶惠美","interval":269,"singer":[{"name":"周杰伦"}]}]}}}""",
        )
        val song = NetworkShareElsewhereSearcher.parseQq(songs, ShareKind.Track).single()
        assertEquals("晴天", song.title)
        assertEquals("叶惠美", song.album)
        assertEquals("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV", song.url)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000000MkMni19ClKG.jpg", song.artworkUrl)
        val albums = json(
            """{"data":{"album":{"list":[{"mid":"000MkMni19ClKG","title":"叶惠美","singer":[{"name":"周杰伦"}],
            "time_public":"2003-07-31"}]}}}""",
        )
        val album = NetworkShareElsewhereSearcher.parseQq(albums, ShareKind.Album).single()
        assertEquals("周杰伦", album.artist)
        assertEquals(2003, album.year)
        assertEquals("https://y.qq.com/n/ryqq/albumDetail/000MkMni19ClKG", album.url)
    }

    /** The musicu.fcg gateway's singer answer (captured 2026-12-07, trimmed); 2001 is its "not now". */
    @Test
    fun should_readGatewaySingers_and_refuseGateway2001() {
        val root = json(
            """{"code":0,"ts":1796654156226,"req_1":{"code":0,"data":{"body":{"album":{"list":[]},"singer":{"list":[
            {"albumNum":43,"singerID":4558,"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦",
            "singerName_hilight":"<em>周杰伦</em>","singerPic":"http://y.gtimg.cn/music/photo_new/T001R150x150M0000025NhlN2yWrP4_11.jpg",
            "songNum":1012}]},"song":{"list":[]}},"meta":{}}}}""",
        )
        val singer = NetworkShareElsewhereSearcher.parseQqGateway(root, ShareKind.Artist)!!.single()
        assertEquals("周杰伦", singer.title)
        assertEquals("https://y.qq.com/n/ryqq/singer/0025NhlN2yWrP4", singer.url)
        assertEquals(emptyList<ShareCandidate>(), NetworkShareElsewhereSearcher.parseQqGateway(root, ShareKind.Track))
        val refused = json("""{"code":0,"req_1":{"code":2001,"data":{"body":{"singer":{"list":[]}}}}}""")
        assertNull(NetworkShareElsewhereSearcher.parseQqGateway(refused, ShareKind.Artist))
    }

    @Test
    fun should_readSongs_when_netEaseCloudSearchAnswers() {
        val root = json(
            """{"result":{"songs":[{"id":1409311773,"name":"夜に駆ける","ar":[{"name":"YOASOBI"}],
            "al":{"name":"夜に駆ける","picUrl":"http://p1.music.126.net/x.jpg"},"dt":261013}]},"code":200}""",
        )
        val song = NetworkShareElsewhereSearcher.parseNetEase(root, ShareKind.Track).single()
        assertEquals("https://music.163.com/song?id=1409311773", song.url)
        assertEquals(261, song.durationSec)
        assertEquals("https://p1.music.126.net/x.jpg?param=300y300", song.artworkUrl)
    }

    @Test
    fun should_readNothing_when_netEaseAnswersWithoutResult() {
        assertTrue(NetworkShareElsewhereSearcher.parseNetEase(json("""{"code":-462}"""), ShareKind.Track).isEmpty())
    }

    @Test
    fun should_readAppleCatalogAlbums() {
        val page = json(
            """{"results":{"albums":{"data":[{"id":"1","attributes":{"name":"THE BOOK","artistName":"YOASOBI",
            "url":"https://music.apple.com/jp/album/the-book/1","releaseDate":"2021-01-06","trackCount":9,
            "artwork":{"url":"https://is1/{w}x{h}bb.{f}"}}}]}}}""",
        )
        val album = NetworkShareElsewhereSearcher.parseAppleCatalog(page, "albums", ShareKind.Album).single()
        assertEquals("https://music.apple.com/jp/album/the-book/1", album.url)
        assertEquals("https://is1/300x300bb.jpg", album.artworkUrl)
        assertEquals(2021, album.year)
    }

    @Test
    fun should_readSongLinkApiAnswer() {
        val links = OdesliHttpClient.parseApi(
            """{"pageUrl":"https://song.link/s/3dPt","linksByPlatform":{"tidal":{"url":"https://listen.tidal.com/track/1"},
            "amazonMusic":{"url":"https://music.amazon.com/albums/B0?trackAsin=B1"}}}""",
        )!!
        assertEquals("https://song.link/s/3dPt", links.pageUrl)
        assertEquals("https://listen.tidal.com/track/1", links.urlFor(YoinMusicLinkService.Tidal))
        assertNull(links.urlFor(YoinMusicLinkService.QQMusic))
    }

    @Test
    fun should_readSongLinkPageData() {
        val html = """<html><head></head><body><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":
            {"pageUrl":"https://song.link/s/3dPt","entityData":{"isrc":"JPP301900716"},"sections":[{"sectionId":"art"},
            {"links":[{"platform":"spotify","url":"https://open.spotify.com/track/3dPt"},{"platform":"appleMusic"},
            {"platform":"tidal","url":"https://listen.tidal.com/track/1"}]}]}}}}</script></body></html>"""
        val links = OdesliHttpClient.parsePage(html)!!
        assertEquals("https://song.link/s/3dPt", links.pageUrl)
        assertEquals(setOf("spotify", "tidal"), links.platforms.keys)
        assertEquals("JPP301900716", links.isrc)
    }

    @Test
    fun should_buildSongLinkPageWithoutNetwork_when_sourceIsSpotifyOrApple() {
        assertEquals("https://song.link/s/3dPtXHP0oXQ4HCWHsOA9js", AggregateLinkClient.pageUrlFor("https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js", ShareKind.Track))
        assertEquals("https://album.link/i/1440857781", AggregateLinkClient.pageUrlFor("https://music.apple.com/us/album/in-between-dreams/1440857781", ShareKind.Album))
        assertNull(AggregateLinkClient.pageUrlFor("https://open.spotify.com/artist/64t", ShareKind.Artist))
        assertNull(AggregateLinkClient.pageUrlFor("https://music.163.com/song?id=1", ShareKind.Track))
    }

    @Test
    fun should_fallBackToPage_when_apiIsRetired() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"statusCode":401,"code":"PUBLIC_API_ACCESS_DEPRECATED"}"""))
        server.enqueue(
            MockResponse().setBody(
                """<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"pageUrl":"https://song.link/s/x",
                "sections":[{"links":[{"platform":"tidal","url":"https://listen.tidal.com/track/1"}]}]}}}}</script>""",
            ),
        )
        server.enqueue(MockResponse().setBody("""<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"pageUrl":"https://song.link/s/y"}}}}</script>"""))
        server.start()
        try {
            val client = OdesliHttpClient(OkHttpClient(), apiBase = server.url("/v1-alpha.1/links").toString(), pageBase = server.url("/").toString())
            val links = client.links("https://open.spotify.com/track/x", ShareKind.Track, "jp")!!
            assertEquals("https://song.link/s/x", links.pageUrl)
            val api = server.takeRequest()
            assertEquals("JP", api.requestUrl!!.queryParameter("userCountry"))
            assertEquals("/https://open.spotify.com/track/x", server.takeRequest().path)
            // Retired for the rest of the process: the next read goes straight to the page.
            assertEquals("https://song.link/s/y", client.links("https://open.spotify.com/track/y", ShareKind.Track, "jp")!!.pageUrl)
            assertEquals(3, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun should_throwRateLimited_when_songLinkAnswers429() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(429))
        server.start()
        try {
            val client = OdesliHttpClient(OkHttpClient(), apiBase = server.url("/links").toString(), pageBase = server.url("/").toString())
            try {
                client.links("https://open.spotify.com/track/x", ShareKind.Track, "jp")
                fail("expected a rate limit")
            } catch (_: AggregateRateLimitedException) {
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun should_encodeQueryAndShareText() {
        assertEquals(
            "https://music.apple.com/jp/search?term=%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B%20YOASOBI",
            ShareElsewhereServices.webSearchUrl(YoinMusicLinkService.AppleMusic, "夜に駆ける YOASOBI", "jp"),
        )
        assertEquals("夜に駆ける — YOASOBI\nhttps://x", ShareElsewhereServices.shareText("夜に駆ける", "YOASOBI", "https://x"))
        assertEquals("夜に駆ける — YOASOBI", ShareElsewhereServices.shareText("夜に駆ける", "YOASOBI", null))
    }

    @Test
    fun should_searchBareTitleAndLeadArtist_when_defaultQuery() {
        val subject = ShareSubject(kind = ShareKind.Track, title = "Song (feat. B) - Remastered 2011", artist = "A, B")
        assertEquals("Song A", subject.defaultQuery)
        assertEquals("THE BOOK YOASOBI", ShareSubject(kind = ShareKind.Album, title = "THE BOOK", artist = "YOASOBI").defaultQuery)
    }
}
