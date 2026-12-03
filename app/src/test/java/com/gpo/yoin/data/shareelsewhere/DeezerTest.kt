package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.MusicLinkResolver
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Deezer (0.6.4): the link card's metadata, the share panel's search, and where its tile goes. */
class DeezerTest {
    private val detour = ShareSubject(
        kind = ShareKind.Track,
        title = "Detour",
        artist = "Kim Petras",
        durationSec = 156,
        isrc = "QM7282619952",
        sourceService = YoinMusicLinkService.Spotify.name,
    )

    private val trackJson = """{"data":[
        {"id":4034974241,"title":"Detour","isrc":"QM7282619952","link":"https://www.deezer.com/track/4034974241",
         "duration":156,"explicit_lyrics":true,"artist":{"name":"Kim Petras"},
         "album":{"title":"Detour","cover_medium":"https://cdn-images.dzcdn.net/images/cover/x/250x250.jpg"}},
        {"id":2,"title":"Detour (Live)","isrc":"QM7282619999","link":"https://www.deezer.com/track/2",
         "duration":170,"artist":{"name":"Kim Petras"},"album":{"title":"Live"}}
    ],"total":2}"""

    private fun searcher(server: MockWebServer) = NetworkShareElsewhereSearcher(
        transport = OkHttpClient(),
        appleMusic = AppleMusicApiClient({ error("not used") }, { null }),
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink) = link
            override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = null
        },
        activeSource = { null },
        storefront = { "jp" },
        deezerBase = server.url("/").toString(),
    )

    @Test
    fun should_searchDeezerByFieldsAndReadItsLinkAndIsrc() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(trackJson))
        server.start()
        try {
            val found = searcher(server).search(YoinMusicLinkService.Deezer, detour, detour.defaultQuery)
            val request = server.takeRequest()
            assertEquals("/search", request.requestUrl!!.encodedPath)
            assertEquals("artist:\"Kim Petras\" track:\"Detour\"", request.requestUrl!!.queryParameter("q"))
            assertEquals("https://www.deezer.com/track/4034974241", found.first().url)
            assertEquals("QM7282619952", found.first().isrc)
            // Through the matcher, the same ISRC is 同版 and the live take another version.
            val ranked = ShareElsewhereMatcher.rank(detour, found)
            assertEquals(ShareMatch.SameRecording, ranked.first().match)
            assertTrue(ranked.last().otherVersion)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun should_fallBackToPlainWords_when_fieldSearchFindsNothing() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":[],"total":0}"""))
        server.enqueue(MockResponse().setBody(trackJson))
        server.start()
        try {
            val found = searcher(server).search(YoinMusicLinkService.Deezer, detour, detour.defaultQuery)
            server.takeRequest()
            assertEquals(detour.defaultQuery, server.takeRequest().requestUrl!!.queryParameter("q"))
            assertEquals(2, found.size)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun should_searchAlbumsAndArtistsOnTheirOwnEndpoints() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"data":[{"title":"THE BOOK","link":"https://www.deezer.com/album/189054902","nb_tracks":9,
                "cover_medium":"https://c/250.jpg","artist":{"name":"YOASOBI"}}]}""",
            ),
        )
        server.enqueue(MockResponse().setBody("""{"data":[{"name":"YOASOBI","link":"https://www.deezer.com/artist/108153772","picture_medium":"https://p/250.jpg"}]}"""))
        server.start()
        try {
            val s = searcher(server)
            val album = s.search(YoinMusicLinkService.Deezer, ShareSubject(kind = ShareKind.Album, title = "THE BOOK", artist = "YOASOBI"), "THE BOOK YOASOBI").single()
            assertEquals("/search/album", server.takeRequest().requestUrl!!.encodedPath)
            assertEquals(9, album.trackCount)
            assertEquals("YOASOBI", album.artist)
            val artist = s.search(YoinMusicLinkService.Deezer, ShareSubject(kind = ShareKind.Artist, title = "YOASOBI"), "YOASOBI").single()
            assertEquals("/search/artist", server.takeRequest().requestUrl!!.encodedPath)
            assertEquals("https://www.deezer.com/artist/108153772", artist.url)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun should_reportRateLimit_when_deezerAnswersQuotaError() {
        val quota = Json.parseToJsonElement("""{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}""").jsonObject
        try {
            NetworkShareElsewhereSearcher.parseDeezer(quota, ShareKind.Track)
            fail("expected the quota to read as a rate limit")
        } catch (_: ShareRateLimitedException) {
        }
    }

    @Test
    fun should_readDeezerApiObjects_forTheLinkCard() {
        fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
        val track = MusicLinkResolver.deezerMetadata(
            YoinMusicLinkKind.Track,
            obj("""{"title":"Harder, Better, Faster, Stronger","isrc":"gbduw0000059","duration":226,"artist":{"name":"Daft Punk"},"album":{"title":"Discovery","cover_big":"https://c/500.jpg"}}"""),
        )!!
        assertEquals("Daft Punk", track.artist)
        assertEquals("Discovery", track.album)
        assertEquals("GBDUW0000059", track.isrc)
        assertEquals(226, track.durationSec)
        val artist = MusicLinkResolver.deezerMetadata(YoinMusicLinkKind.Artist, obj("""{"name":"YOASOBI","picture_big":"https://p/500.jpg"}"""))!!
        assertEquals("YOASOBI", artist.title)
        assertNull(MusicLinkResolver.deezerMetadata(YoinMusicLinkKind.Track, obj("""{"error":{"code":800,"message":"no data"}}""")))
    }

    @Test
    fun should_placeDeezerAfterTheSearchableServices_andFirst_whenAFriendsApp() {
        val all = YoinMusicLinkService.entries.toSet()
        val plain = ShareElsewhereServices.forSubject(detour, all)
        assertEquals(
            listOf(
                YoinMusicLinkService.AppleMusic, YoinMusicLinkService.QQMusic, YoinMusicLinkService.NetEaseMusic,
                YoinMusicLinkService.Deezer, YoinMusicLinkService.Tidal, YoinMusicLinkService.AmazonMusic,
                YoinMusicLinkService.Qobuz, YoinMusicLinkService.LineMusic,
            ),
            plain,
        )
        assertEquals(YoinMusicLinkService.Deezer, ShareElsewhereServices.forSubject(detour, all, friends = listOf(YoinMusicLinkService.Deezer)).first())
        assertEquals("deezer", AggregateLinks.platformKey(YoinMusicLinkService.Deezer))
    }
}
