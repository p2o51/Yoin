package com.gpo.yoin.data.openin

import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * NetEase Cloud Music / QQ Music playlists and NetEase radio programs read whole (YOI-63): the answers' shapes
 * (trimmed real answers: NetEase's public 热歌榜 chart and a public radio episode; QQ Music's are synthetic in the
 * real shape), and the reader's routes over a [MockWebServer] — v6 then the song batches, the older endpoint when v6
 * fails, and QQ Music's gateway then its web hosts.
 */
class SharedPlaylistReaderTest {

    private lateinit var server: MockWebServer
    private val requests = mutableListOf<String>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ── Answers ─────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_readProgramSongs_asTracks_without_theEpisodeAudio() {
        val program = SharedPlaylistReader.parseNetEaseProgram(fixture("netease_program.json"))

        assertNotNull(program)
        program!!
        assertEquals("Vol.6 Dank Sewers of Setagaya 阴暗潮湿的世田谷下水道", program.title)
        assertEquals("CUPNOODLE MUSIC RADIO", program.owner)
        assertTrue(program.episode)
        assertEquals(YoinMusicLinkService.NetEaseMusic, program.service)
        assertTrue(program.artworkUrl!!.startsWith("https://"))
        assertEquals(20, program.tracks.size)
        assertEquals(20, program.totalTracks)
        val paradise = program.tracks.first { it.title == "Paradise Lost" }
        assertEquals(listOf("坂本龍一"), paradise.artists)
        assertTrue((paradise.durationSec ?: 0) > 60)
        assertTrue(program.tracks.any { it.title == "BABY BLUE" && it.artists == listOf("Fishmans") })
        assertTrue(program.tracks.any { it.title == "出路" && it.artists == listOf("王菲") })
        assertTrue(program.tracks.any { it.title == "Smooth Operator" && it.artists == listOf("Sade") })
        // mainSong (the episode's own audio, as long as the episode) is not one of the songs.
        val mainSong = fixture("netease_program.json")["program"]!!.jsonObject["mainSong"]!!.jsonObject
        val mainTitle = (mainSong["name"] as kotlinx.serialization.json.JsonPrimitive).content
        assertFalse(program.tracks.any { it.title == mainTitle })
    }

    @Test
    fun should_readV6Playlist_withEveryTrackId_andTheTracksItCarries() {
        val (playlist, ids) = SharedPlaylistReader.parseNetEasePlaylist(fixture("netease_playlist_v6.json"))!!

        assertEquals("热歌榜", playlist.title)
        assertEquals("网易云音乐", playlist.owner)
        assertEquals(5, playlist.totalTracks)
        assertEquals(5, ids.size)
        assertEquals(2, playlist.tracks.size)
        assertTrue("cover upgraded to https", playlist.artworkUrl!!.startsWith("https://"))
        assertEquals("海屿你", playlist.tracks[0].title)
        assertTrue(playlist.tracks[0].artists.isNotEmpty())
        assertNotNull(playlist.tracks[0].album)
        assertTrue((playlist.tracks[0].durationSec ?: 0) > 60)
    }

    @Test
    fun should_readLegacyPlaylist_inTheOlderSongShape() {
        val playlist = SharedPlaylistReader.parseNetEaseLegacyPlaylist(fixture("netease_playlist_legacy.json"))!!

        assertEquals("热歌榜", playlist.title)
        assertEquals(listOf("海屿你", "99", "罗生门（Follow）", "我不难过", "愿与愁"), playlist.tracks.map { it.title })
        assertTrue(playlist.tracks.all { it.artists.isNotEmpty() && (it.durationSec ?: 0) > 0 })
    }

    @Test
    fun should_readQqGatewayAnswer() {
        val playlist = SharedPlaylistReader.parseQqGatewayPlaylist(fixture("qq_musicu_dissinfo.json"))!!

        assertEquals("Spring 🍀 synthetic", playlist.title)
        assertEquals("Synthetic curator", playlist.owner)
        assertEquals(YoinMusicLinkService.QQMusic, playlist.service)
        assertEquals(3, playlist.totalTracks)
        assertEquals(listOf("How Sweet", "Smooth Operator", "Ditto"), playlist.tracks.map { it.title })
        assertEquals(listOf("Sade"), playlist.tracks[1].artists)
        assertEquals("Diamond Life", playlist.tracks[1].album)
        assertEquals(298, playlist.tracks[1].durationSec)
    }

    @Test
    fun should_readQqWebAnswer_unescapingItsText_inEitherSongShape() {
        val playlist = SharedPlaylistReader.parseQqWebPlaylist(fixture("qq_fcg_cdinfo.json"))!!

        assertEquals("Spring 🍀˖ synthetic & more", playlist.title)
        assertEquals("A synthetic playlist\nfor tests", playlist.description)
        assertEquals(listOf("Smooth Operator", "出路"), playlist.tracks.map { it.title })
        assertEquals(listOf("王菲"), playlist.tracks[1].artists)
        assertEquals("寓言", playlist.tracks[1].album)
    }

    @Test
    fun should_readNothing_from_errorAnswers() {
        assertNull(SharedPlaylistReader.parseNetEaseProgram(json("""{"code":404,"msg":"not found"}""")))
        assertNull(SharedPlaylistReader.parseNetEasePlaylist(json("""{"code":-447}""")))
        assertNull(SharedPlaylistReader.parseQqGatewayPlaylist(json("""{"code":0,"req":{"code":2001}}""")))
        assertNull(SharedPlaylistReader.parseQqWebPlaylist(json("""{"code":0,"cdlist":[]}""")))
    }

    // ── Routes ──────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_fetchTheRestOfAV6Playlist_inSongBatches_inPlaylistOrder() = runBlocking {
        serve { path ->
            when {
                path.startsWith("/api/v6/playlist/detail") -> ok(text("netease_playlist_v6.json"))
                path.startsWith("/api/v3/song/detail") -> ok(text("netease_song_detail.json"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        val playlist = reader().read(YoinMusicLinkParser.parse("https://music.163.com/#/playlist?id=3778678")!!)

        assertNotNull(playlist)
        assertEquals(listOf("海屿你", "99", "罗生门（Follow）", "我不难过", "愿与愁"), playlist!!.tracks.map { it.title })
        assertTrue(requests.any { it.startsWith("POST /api/v3/song/detail") })
        assertFalse("the older endpoint isn't needed", requests.any { it.contains("/api/playlist/detail") })
    }

    @Test
    fun should_fallBackToTheOlderEndpoint_when_v6Fails() = runBlocking {
        serve { path ->
            when {
                path.startsWith("/api/v6/playlist/detail") -> MockResponse().setResponseCode(500)
                path.startsWith("/api/playlist/detail") -> ok(text("netease_playlist_legacy.json"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        val playlist = reader().read(YoinMusicLinkParser.parse("https://y.music.163.com/m/playlist?id=3778678")!!)

        assertEquals(5, playlist?.tracks?.size)
    }

    @Test
    fun should_readTheTitleAlone_when_tracksArentWanted() = runBlocking {
        serve { path ->
            if (path.startsWith("/api/v6/playlist/detail")) ok(text("netease_playlist_v6.json")) else MockResponse().setResponseCode(404)
        }
        val playlist = reader().read(YoinMusicLinkParser.parse("https://music.163.com/playlist?id=3778678")!!, withTracks = false)

        assertEquals("热歌榜", playlist?.title)
        assertFalse(requests.any { it.contains("/song/detail") })
    }

    @Test
    fun should_readAProgram() = runBlocking {
        serve { path ->
            if (path == "/api/dj/program/detail?id=3735550455") ok(text("netease_program.json")) else MockResponse().setResponseCode(404)
        }
        val link = YoinMusicLinkParser.parse("https://y.music.163.com/m/program?id=3735550455&userid=1")!!
        val program = reader().read(link)

        assertEquals(20, program?.tracks?.size)
        assertEquals(true, program?.episode)
    }

    @Test
    fun should_tryQqWebHosts_when_theGatewayFails_andStartWithTheRouteThatLastAnswered() = runBlocking {
        serve { path ->
            when {
                path.startsWith("/gw/") -> MockResponse().setResponseCode(500)
                path.startsWith("/web/") && path.contains("disstid=7326220501") -> ok(text("qq_fcg_cdinfo.json"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        val reader = reader()
        val link = YoinMusicLinkParser.parse("https://i.y.qq.com/n2/m/share/details/taoge.html?id=7326220501")!!

        assertEquals(2, reader.read(link)?.tracks?.size)
        assertTrue(requests.first().startsWith("POST /gw/cgi-bin/musicu.fcg"))
        requests.clear()
        assertEquals(2, reader.read(link)?.tracks?.size)
        assertTrue("the web route that answered goes first", requests.first().startsWith("GET /web/"))
    }

    @Test
    fun should_readQqGatewayFirst() = runBlocking {
        serve { path -> if (path.startsWith("/gw/")) ok(text("qq_musicu_dissinfo.json")) else MockResponse().setResponseCode(404) }
        val link = YoinMusicLinkParser.parse("https://y.qq.com/n/ryqq/playlist/7326220501")!!

        assertEquals(3, reader().read(link)?.tracks?.size)
        assertEquals(1, requests.size)
    }

    @Test
    fun should_readNothing_when_everyRouteFails_orTheLinkIsNoPlaylist() = runBlocking {
        serve { MockResponse().setResponseCode(500) }
        assertNull(reader().read(YoinMusicLinkParser.parse("https://y.qq.com/n/ryqq/playlist/7326220501")!!))
        assertNull(reader().read(YoinMusicLinkParser.parse("https://music.163.com/song?id=186016")!!))
        assertNull(reader().read(YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!))
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────────────────────────

    private fun reader() = SharedPlaylistReader(
        transport = OkHttpClient(),
        netEaseBase = server.url("/").toString().trimEnd('/'),
        qqGatewayBases = listOf(server.url("/gw").toString()),
        qqWebBases = listOf(server.url("/web").toString()),
    )

    private fun serve(answer: (String) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                synchronized(requests) { requests += "${request.method} $path" }
                return answer(path)
            }
        }
    }

    private fun ok(body: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)

    private fun text(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("sharedplaylist/$name")) { name }.readText()

    private fun fixture(name: String): JsonObject = json(text(name))

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
}
