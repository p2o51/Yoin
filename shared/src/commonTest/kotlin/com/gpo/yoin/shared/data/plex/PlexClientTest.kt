package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.plex.PlexFixtures.container
import com.gpo.yoin.shared.data.plex.PlexFixtures.id
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Libraries, artists, albums, songs, search, playlists, paging and errors. */
class PlexClientTest {

    private val requests = mutableListOf<HttpRequestData>()
    private val home = PlexConnection(PlexFixtures.HOME, PlexConnectionKind.LOCAL)

    /** Routes a path to a body; anything else is 404. */
    private fun TestScope.client(vararg routes: Pair<String, String>): PlexClient {
        val bodies = routes.toMap()
        return client { request ->
            bodies[request.path]?.let { json(it) } ?: respond("<html>404 Not Found</html>", HttpStatusCode.NotFound)
        }
    }

    private fun TestScope.client(
        connection: PlexConnection = home,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): PlexClient {
        val engine = plexEngine { request ->
            requests += request
            handler(request)
        }
        return PlexClient(PlexFixtures.server(connection), connection, PlexFixtures.identity, engine)
    }

    private fun param(name: String): String? = requests.last().url.parameters[name]

    /** A list of [count] albums, paged as the server pages. */
    private fun TestScope.pagedClient(count: Int, withTotal: Boolean = true): PlexClient = client { request ->
        val start = request.headers["X-Plex-Container-Start"]!!.toInt()
        val size = request.headers["X-Plex-Container-Size"]!!.toInt()
        val items = (start until minOf(start + size, count)).joinToString { """{"ratingKey":"$it","title":"A$it"}""" }
        val total = if (withTotal) """"totalSize":$count,""" else ""
        json(container("""$total"offset":$start,"Metadata":[$items]"""))
    }

    // --------------------------------------------------------------- library

    @Test
    fun should_listOnlyMusic_when_readingLibraries() = runTest {
        val body = container(
            """"Directory":[{"key":"1","type":"movie","title":"Films"},{"key":"3","type":"artist","title":"Music"},
               {"key":4,"type":"artist","title":"Audio plays"}]""",
        )
        val libraries = client("/library/sections/all" to body).libraries()
        assertEquals(listOf(PlexLibrary("3", "Music"), PlexLibrary("4", "Audio plays")), libraries)
        val request = requests.single()
        assertEquals(PlexFixtures.SERVER_TOKEN, request.token)
        assertFalse("Token" in request.url.toString())
        assertTrue("application/json" in request.headers["Accept"].orEmpty())
    }

    @Test
    fun should_mapEveryField_when_aTrackIsRead() = runTest {
        val body = container(""""size":"1","Metadata":[${PlexFixtures.track}]""")
        val track = assertNotNull(client("/library/metadata/301" to body).track(id("301")))
        assertEquals(PlexItemId(PlexFixtures.SERVER_ID, "301", "plex://track/aaa301"), track.id)
        assertEquals(7f, track.rating)
        with(track.song) {
            assertEquals("plex:${id("301")}", ref.key)
            assertEquals(id("301"), id)
            assertEquals("Low Tide", title)
            assertEquals("The Lanterns feat. Mira", artist)
            assertEquals(id("251"), artistId)
            assertEquals("Harbour", album)
            assertEquals(id("265"), albumId)
            assertEquals(3, this.track)
            assertEquals(2, disc)
            assertEquals(242, durationSec)
            assertEquals("/library/metadata/265/thumb/1715112705", coverArtId)
            assertEquals(2014, year)
            assertEquals("Folk", genre)
            assertFalse(starred)
            assertEquals(4, userRating)
            assertEquals("flac", suffix)
            assertEquals(912, bitRate)
            assertEquals(27_600_000L, size)
            assertEquals(4, playCount)
            assertEquals("2023-11-14T22:13:20Z", played)
            assertEquals("2023-04-10T18:42:56Z", created)
            assertEquals(96_000, audio?.samplingRate)
            assertEquals(24, audio?.bitDepth)
            assertNull(audio?.trackGainDb)
        }
    }

    @Test
    fun should_leaveNulls_when_theServerSendsAlmostNothing() = runTest {
        val body = container(
            """"Metadata":[{"ratingKey":301,"title":"Bare","year":"","viewCount":"n/a","userRating":null,"Media":[]},
               {"title":"No key"}]""",
        )
        val track = assertNotNull(client("/library/metadata/301" to body).track(id("301")))
        assertEquals("301", track.id.ratingKey)
        assertNull(track.id.guid)
        assertNull(track.rating)
        with(track.song) {
            assertEquals("Bare", title)
            listOf(artist, artistId, album, albumId, this.track, disc, durationSec, coverArtId, year, genre, userRating)
                .plus(listOf(suffix, bitRate, size, path, playCount, played, created, audio))
                .forEach { assertNull(it) }
        }
        assertNull(client("/library/metadata/9" to container(""""size":0""")).track(id("9")))
    }

    @Test
    fun should_notLinkTheAlbumArtist_when_theTrackIsBySomeoneElse() = runTest {
        val body = container(
            """"Metadata":[{"ratingKey":"5","originalTitle":"Mira","grandparentTitle":"Various Artists",
               "grandparentRatingKey":"99"}]""",
        )
        val song = assertNotNull(client("/library/metadata/5" to body).track(id("5"))).song
        assertEquals("Mira", song.artist)
        assertNull(song.artistId)
    }

    @Test
    fun should_giveAnAlbumItsSongs_when_theAlbumIsRead() = runTest {
        // The second song has only its own fields: the album's are on the container.
        val children = container(
            """"size":2,"totalSize":2,"offset":0,"parentRatingKey":"265","parentTitle":"Harbour","grandparentRatingKey":
               "251","grandparentTitle":"The Lanterns","parentThumb":"/t/265","Metadata":[${PlexFixtures.track},
               {"ratingKey":"302","type":"track","title":"Ebb","index":4,"duration":60000}]""",
        )
        val album = assertNotNull(
            client(
                "/library/metadata/265" to container(""""Metadata":[${PlexFixtures.album}]"""),
                "/library/metadata/265/children" to children,
            ).album(id("265")),
        )
        with(album.album) {
            assertEquals("Harbour", name)
            assertEquals("The Lanterns", artist)
            assertEquals(id("251"), artistId)
            assertEquals(2, songCount)
            assertEquals(302, durationSec)
            assertEquals("compilation", releaseType)
            assertEquals("2014-07-15", releaseDate)
            assertEquals(listOf("Quay Records"), recordLabels)
            assertEquals("Folk", genre)
            assertEquals(listOf("Low Tide", "Ebb"), songs.map { it.title })
        }
        assertEquals("plex://album/bbb265", album.id.guid)
        val ebb = album.tracks[1]
        assertEquals("The Lanterns", ebb.song.artist)
        assertEquals(id("265"), ebb.song.albumId)
        assertEquals("/t/265", ebb.song.coverArtId)
    }

    @Test
    fun should_keepOnlyTheArtistsAlbums_when_theArtistIsRead() = runTest {
        val other = """{"ratingKey":"900","type":"album","title":"Someone else's","parentRatingKey":"777"}"""
        val artist = assertNotNull(
            client(
                "/library/metadata/251" to container(""""Metadata":[${PlexFixtures.artist}]"""),
                "/library/sections/3/all" to container(""""Metadata":[${PlexFixtures.album},$other]"""),
            ).artist(id("251")),
        )
        assertEquals("9", param("type"))
        assertEquals("251", param("artist.id"))
        assertEquals("The Lanterns", artist.artist.name)
        assertEquals("Lanterns", artist.sortName)
        assertEquals(1, artist.artist.albumCount)
        assertEquals(listOf("Harbour"), artist.artist.albums.map { it.name })
    }

    @Test
    fun should_takeTheChildren_when_theServerCantFilterByArtist() = runTest {
        val artist = "/library/metadata/251" to container(""""Metadata":[${PlexFixtures.artist}]""")
        val children = "/library/metadata/251/children" to container(""""Metadata":[${PlexFixtures.album}]""")
        val nothing = "/library/sections/3/all" to container(""""Metadata":[]""")
        listOf(client(artist, children), client(artist, children, nothing)).forEach { client ->
            assertEquals(listOf("Harbour"), client.artist(id("251"))?.artist?.albums?.map { it.name })
        }
    }

    @Test
    fun should_goByTheFile_when_aSongHasNoTags() = runTest {
        val bare = """{"ratingKey":"9","type":"track","index":-1,"Media":[{"audioCodec":"alac","Part":[{"file":"/m/03 Untitled.m4a"}]}]}"""
        val song = assertNotNull(client("/library/metadata/9" to container(""""Metadata":[$bare]""")).track(id("9"))).song
        assertEquals("03 Untitled", song.title)
        assertNull(song.track)
        assertEquals("audio/alac", song.contentType)
    }

    @Test
    fun should_groupByTheServersSortName_when_indexingArtists() = runTest {
        val body = container(
            """"Metadata":[${PlexFixtures.artist},{"ratingKey":"1","title":"4 Winds"},{"ratingKey":"2","title":"alder"},
               {"ratingKey":"3","title":"Lark"}]""",
        )
        val index = client("/library/sections/3/all" to body).artistIndex("3")
        assertEquals("8", param("type"))
        assertEquals(listOf("#", "A", "L"), index.map { it.name })
        assertEquals(listOf("The Lanterns", "Lark"), index.last().artists.map { it.name })
    }

    @Test
    fun should_askForTheOrder_when_listingAlbumsAndSongs() = runTest {
        val client = client("/library/sections/3/all" to container(""""Metadata":[]"""))
        val sorts = PlexAlbumOrder.entries.map { order ->
            client.albums("3", order, 0, 20)
            assertEquals("9", param("type"))
            param("sort")
        }
        assertEquals(
            listOf(
                "addedAt:desc", "lastViewedAt:desc", "viewCount:desc", "userRating:desc", "random", "titleSort",
                "artist.titleSort,titleSort",
            ),
            sorts,
        )
        client.tracks("3", PlexTrackOrder.TITLE, 0, 20)
        assertEquals("10", param("type"))
        assertEquals("titleSort", param("sort"))
    }

    @Test
    fun should_endTheList_when_theRestWasNeverPlayed() = runTest {
        val body = container(
            """"totalSize":50,"offset":0,"Metadata":[{"ratingKey":"1","title":"Played","viewCount":2,"lastViewedAt":9},
               {"ratingKey":"2","title":"Never"}]""",
        )
        val client = client("/library/sections/3/all" to body)
        listOf(PlexAlbumOrder.RECENT, PlexAlbumOrder.FREQUENT).forEach { order ->
            val page = client.albums("3", order, 0, 2)
            assertEquals(listOf("Played"), page.items.map { it.album.name })
            assertNull(page.nextStart)
            assertNull(page.total)
        }
        assertEquals(emptyList(), client.albums("3", PlexAlbumOrder.HIGHEST, 0, 2).items)
        assertEquals(emptyList(), client.tracks("3", PlexTrackOrder.HIGHEST, 0, 2).items)
        assertEquals(2, client.albums("3", PlexAlbumOrder.NEWEST, 0, 2).nextStart)
    }

    // ---------------------------------------------------------------- paging

    @Test
    fun should_pageByHeader_when_aListIsLong() = runTest {
        val client = pagedClient(count = 45)
        val first = client.albums("3", PlexAlbumOrder.NEWEST, 0, 20)
        assertEquals("0", requests.last().headers["X-Plex-Container-Start"])
        assertEquals("20", requests.last().headers["X-Plex-Container-Size"])
        assertEquals(20, first.nextStart)
        assertEquals(45, first.total)
        val last = client.albums("3", PlexAlbumOrder.NEWEST, 40, 20)
        assertEquals(5, last.items.size)
        assertNull(last.nextStart)
        assertNull(client.albums("3", PlexAlbumOrder.NEWEST, 60, 20).nextStart)
    }

    @Test
    fun should_readEveryPage_when_everyArtistIsAskedFor() = runTest {
        listOf(true, false).forEach { withTotal ->
            requests.clear()
            val artists = pagedClient(count = 1_100, withTotal).artistIndex("3").flatMap { it.artists }
            assertEquals(1_100, artists.distinctBy { it.id }.size)
            assertEquals(3, requests.size)
        }
    }

    @Test
    fun should_stop_when_theServerIgnoresPaging() = runTest {
        val items = (1..700).joinToString { """{"ratingKey":"$it","title":"A"}""" }
        val whole = container(""""size":700,"Metadata":[$items]""")
        assertEquals(700, client("/library/sections/3/all" to whole).artistIndex("3").sumOf { it.artists.size })
        assertEquals(1, requests.size)
        // The same first page whatever is asked for.
        val stuck = container(""""offset":0,"totalSize":900,"Metadata":[{"ratingKey":"1","title":"A"}]""")
        assertEquals(1, client("/library/sections/3/all" to stuck).artistIndex("3").sumOf { it.artists.size })
        assertEquals(3, requests.size)
    }

    @Test
    fun should_readTheTotalFromTheHeader_when_theBodyHasNone() = runTest {
        val client = client { _ ->
            respond(
                container(""""Metadata":[{"ratingKey":"1","title":"A"}]"""),
                HttpStatusCode.OK,
                headersOf("X-Plex-Container-Total-Size", "30"),
            )
        }
        val page = client.albums("3", PlexAlbumOrder.NEWEST, 0, 20)
        assertEquals(30, page.total)
        assertEquals(1, page.nextStart, "a server may send less than was asked for")
    }

    // ---------------------------------------------------------------- search

    @Test
    fun should_sortHitsByKind_when_searching() = runTest {
        val body = container(
            """"Hub":[{"type":"artist","more":"0","Directory":[${PlexFixtures.artist}]},
               {"type":"album","more":true,"Metadata":[${PlexFixtures.album},${PlexFixtures.album}]},
               {"type":"track","more":false,"Metadata":[${PlexFixtures.track},
                 {"ratingKey":"8","type":"track","title":"In another library","librarySectionID":12}]},
               {"type":"movie","more":true,"Metadata":[{"ratingKey":"70","title":"Lantern Film"}]}]""",
        )
        val result = client("/hubs/search" to body).search(" lantern ", "3", 10)
        assertEquals("lantern", param("query"))
        assertEquals("3", param("sectionId"))
        assertEquals("10", param("limit"))
        assertEquals(listOf("The Lanterns"), result.artists.map { it.artist.name })
        assertEquals(listOf("Harbour"), result.albums.map { it.album.name })
        assertEquals(listOf("Low Tide"), result.tracks.map { it.song.title })
        assertEquals(listOf(false, true, false), listOf(result.moreArtists, result.moreAlbums, result.moreTracks))
    }

    @Test
    fun should_notAsk_when_theQueryIsBlank() = runTest {
        assertEquals(emptyList(), client().search("  ", "3", 10).tracks)
        assertEquals(0, requests.size)
    }

    @Test
    fun should_findASongAgain_when_itsGuidIsKnown() = runTest {
        val client = client("/library/sections/3/all" to container(""""Metadata":[${PlexFixtures.track}]"""))
        assertEquals("301", client.trackByGuid("plex://track/aaa301", "3")?.id?.ratingKey)
        assertEquals("plex://track/aaa301", param("guid"))
        assertNull(client.trackByGuid("plex://track/other", "3"), "a server that ignores the filter sends any song")
        val asked = requests.size
        assertNull(client.trackByGuid("local://301", "3"))
        assertEquals(asked, requests.size)
    }

    // ------------------------------------------------------------- playlists

    @Test
    fun should_readAudioPlaylists_when_listing() = runTest {
        val body = container(
            """"Metadata":[
               {"ratingKey":"80","type":"playlist","playlistType":"audio","title":"Night","smart":true,"leafCount":2,
                "duration":300000,"composite":"/playlists/80/composite/5","addedAt":1428993345,"updatedAt":1486498661},
               {"ratingKey":"81","type":"playlist","playlistType":"audio","title":"Empty","leafCount":0,
                "composite":"/playlists/81/composite/5"},
               {"ratingKey":"82","type":"playlist","playlistType":"video","title":"Films"}]""",
        )
        val playlists = client("/playlists" to body).playlists()
        assertEquals("15", param("type"))
        assertEquals("audio", param("playlistType"))
        assertEquals(listOf("Night", "Empty"), playlists.map { it.summary.name })
        val night = playlists.first()
        assertTrue(night.smart)
        assertEquals(300, night.summary.durationSec)
        assertEquals("/playlists/80/composite/5", night.summary.coverArtId)
        assertEquals("2017-02-07T20:17:41Z", night.summary.changed)
        assertFalse(night.summary.canWrite)
        assertNull(playlists[1].summary.coverArtId)
    }

    @Test
    fun should_keepOrderAndRepeats_when_aPlaylistIsRead() = runTest {
        val song = """{"ratingKey":"302","type":"track","title":"Ebb"}"""
        val clip = """{"ratingKey":"303","type":"clip","title":"Video"}"""
        val playlist = assertNotNull(
            client(
                "/playlists/80" to container(""""Metadata":[{"ratingKey":"80","type":"playlist","title":"Night","leafCount":4}]"""),
                "/playlists/80/items" to container(""""Metadata":[$song,${PlexFixtures.track},$clip,$song]"""),
            ).playlist(id("80")),
        )
        assertEquals(listOf("Ebb", "Low Tide", "Ebb"), playlist.tracks.map { it.song.title })
        assertEquals(3, playlist.summary.songCount)
    }

    // ---------------------------------------------------------------- errors

    @Test
    fun should_nameTheFailure_when_theServerRefuses() = runTest {
        val expected = mapOf(
            HttpStatusCode.Unauthorized to PlexErrorKind.UNAUTHORIZED,
            HttpStatusCode.Forbidden to PlexErrorKind.FORBIDDEN,
            HttpStatusCode.NotFound to PlexErrorKind.NOT_FOUND,
            HttpStatusCode.TooManyRequests to PlexErrorKind.RATE_LIMITED,
            HttpStatusCode.InternalServerError to PlexErrorKind.HTTP,
            HttpStatusCode.ServiceUnavailable to PlexErrorKind.HTTP,
            HttpStatusCode.Found to PlexErrorKind.HTTP,
        )
        expected.forEach { (status, kind) ->
            val e = assertFailsWith<PlexException> { client { respond("<html></html>", status) }.track(id("301")) }
            assertEquals(kind, e.kind, "$status")
            assertEquals(status.value, e.httpStatus)
            assertEquals(status.value >= 500 || status.value == 429, e.isTransient, "$status")
        }
    }

    @Test
    fun should_sayMaintenance_when_theServerIsStartingUp() = runTest {
        val body = """{"Response":{"code":503,"state":"databaseMigration","title":"Maintenance","status":"…"}}"""
        val e = assertFailsWith<PlexException> {
            client { json(body, HttpStatusCode.ServiceUnavailable) }.libraries()
        }
        assertEquals(PlexErrorKind.MAINTENANCE, e.kind)
        assertTrue(e.isTransient)
    }

    @Test
    fun should_sayTimeout_when_theServerNeverAnswers() = runTest {
        val e = assertFailsWith<PlexException> { client { awaitCancellation() }.libraries() }
        assertEquals(PlexErrorKind.TIMEOUT, e.kind)
        assertNull(e.httpStatus)
    }

    @Test
    fun should_sayParse_when_theAnswerIsntPlexs() = runTest {
        listOf("<html>sign in</html>", "", "[]", """{"other":1}""").forEach { body ->
            val e = assertFailsWith<PlexException>(body) { client { respond(body) }.libraries() }
            assertEquals(PlexErrorKind.PARSE, e.kind, body)
            assertEquals(200, e.httpStatus)
        }
    }

    @Test
    fun should_keepTheTokenOutOfTheError_when_theEngineQuotesIt() = runTest {
        val client = client { request -> throw IllegalStateException("bad value ${request.token} in ${request.headers}") }
        val e = assertFailsWith<PlexException> { client.libraries() }
        assertEquals(PlexErrorKind.NETWORK, e.kind)
        assertFalse(PlexFixtures.SERVER_TOKEN in e.stackTraceToString(), e.stackTraceToString())
        assertTrue("bad value REDACTED" in e.message.orEmpty(), e.message)
    }

    @Test
    fun should_notFollow_when_theServerRedirectsElsewhere() = runTest {
        val client = client { respond("", HttpStatusCode.Found, headersOf("Location", "https://elsewhere.example.com/")) }
        assertFailsWith<PlexException> { client.libraries() }
        assertEquals(1, requests.size, "a redirect would take the token along")
    }

    @Test
    fun should_sendNothing_when_theAddressIsPublicPlainHttp() = runTest {
        val open = PlexConnection("http://203.0.113.9:32400", PlexConnectionKind.REMOTE)
        val client = client(open) { json(container("")) }
        val e = assertFailsWith<PlexException> { client.libraries() }
        assertEquals(PlexErrorKind.INSECURE_ADDRESS, e.kind)
        assertEquals(0, requests.size)
        assertNull(client.artwork("/library/metadata/265/thumb/1", 300))
        val lan = PlexConnection("http://192.168.1.20:32400", PlexConnectionKind.LOCAL)
        client(lan) { json(container("")) }.libraries()
        assertEquals(PlexFixtures.SERVER_TOKEN, requests.single().token)
    }

    @Test
    fun should_refuse_when_theIdIsAnotherServers() = runTest {
        val client = client()
        listOf("ffff_301", "301", "").forEach { foreign ->
            val e = assertFailsWith<PlexException>(foreign) { client.track(foreign) }
            assertEquals(PlexErrorKind.WRONG_SERVER, e.kind)
        }
        assertEquals(0, requests.size)
    }
}
