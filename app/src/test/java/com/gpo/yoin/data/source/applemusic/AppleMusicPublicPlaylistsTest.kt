package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** An Apple Music playlist read with no account: every page of it, from the link's storefront, no user token sent. */
class AppleMusicPublicPlaylistsTest {
    private lateinit var server: MockWebServer
    private lateinit var playlists: AppleMusicPublicPlaylists
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val routes = mutableMapOf<String, MockResponse>()
    private var refusedInclude = false

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val url = request.requestUrl!!
                    if (refusedInclude && url.queryParameter("include") != null) return MockResponse().setResponseCode(504)
                    return routes[url.encodedPath + (url.queryParameter("offset")?.let { "?$it" } ?: "")]
                        ?: MockResponse().setResponseCode(404)
                }
            }
            start()
        }
        playlists = AppleMusicPublicPlaylists(AppleMusicApiClient({ "developer" }, { null }, baseUrl = server.url("/")))
    }

    @After fun tearDown() = server.shutdown()

    private fun body(json: String) = MockResponse().setBody(json)

    private fun song(id: String) =
        """{"id":"$id","type":"songs","attributes":{"name":"Song $id","artistName":"Artist","isrc":"JP$id","durationInMillis":200000}}"""

    private fun aPlaylistIn(storefront: String) {
        val path = "/v1/catalog/$storefront/playlists/pl.city"
        routes[path] = body("""{"data":[{"id":"pl.city","type":"playlists","attributes":{"name":"City Pop"}}]}""")
        routes["$path/tracks"] = body("""{"data":[${song("1")},${song("2")}],"next":"$path/tracks?offset=2"}""")
        routes["$path/tracks?2"] = body("""{"data":[${song("3")}]}""")
    }

    private val link = YoinMusicLinkParser.parse("https://music.apple.com/jp/playlist/city-pop/pl.city")!!

    @Test fun should_readEveryPage_when_thePlaylistIsPublic() = runTest {
        aPlaylistIn("jp")
        val playlist = playlists.read(link)!!
        assertEquals("City Pop", playlist.name)
        assertEquals(listOf("JP1", "JP2", "JP3"), playlist.tracks.map { it.extras[Track.EXTRA_ISRC] })
        assertTrue(requests.all { it.getHeader("Music-User-Token") == null })
    }

    @Test fun should_askTheUsStorefront_when_theLinksHasNoSuchPlaylist() = runTest {
        aPlaylistIn("us")
        assertEquals(3, playlists.read(link)!!.tracks.size)
    }

    @Test fun should_giveNothing_when_noStorefrontHasIt_orItIsAPersonalMix() = runTest {
        assertNull(playlists.read(link))
        requests.clear()
        assertNull(playlists.read(link.copy(id = "pl.pm-mine")))
        assertTrue(requests.isEmpty())
    }

    @Test fun should_fail_ratherThanGiveAPart_when_aPageCannotBeRead() = runTest {
        aPlaylistIn("jp")
        routes["/v1/catalog/jp/playlists/pl.city/tracks?2"] = MockResponse().setResponseCode(500)
        val failure = runCatching { playlists.read(link) }.exceptionOrNull()
        assertTrue(failure is AppleMusicApiException)
    }

    @Test fun should_neverAskForAlbums_andTakeThemFromTheSongsUrl_when_readingTheSongs() = runTest {
        aPlaylistIn("jp")
        routes["/v1/catalog/jp/playlists/pl.city/tracks"] = body(
            """{"data":[{"id":"9","type":"songs","attributes":{"name":"Song","url":"https://music.apple.com/jp/album/a-b/678?i=9"},""" +
                """"relationships":{"artists":{"data":[{"id":"55","type":"artists"}]}}}]}"""
        )
        val track = playlists.read(link)!!.tracks.single()
        assertEquals("678", track.albumId?.rawId)
        assertEquals("55", track.artistId?.rawId)
        assertEquals("artists", requests.last().requestUrl!!.queryParameter("include"))
    }

    @Test fun should_readTheBareSongs_when_appleRefusesTheirArtists() = runTest {
        aPlaylistIn("jp")
        refusedInclude = true
        assertEquals(listOf("JP1", "JP2", "JP3"), playlists.read(link)!!.tracks.map { it.extras[Track.EXTRA_ISRC] })
        assertNull(requests.last().requestUrl!!.queryParameter("include"))
    }
}
