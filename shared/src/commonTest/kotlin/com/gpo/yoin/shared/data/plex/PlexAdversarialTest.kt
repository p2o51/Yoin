package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.StreamQuality
import com.gpo.yoin.shared.data.plex.PlexFixtures.HOME
import com.gpo.yoin.shared.data.plex.PlexFixtures.SERVER_TOKEN
import com.gpo.yoin.shared.data.plex.PlexFixtures.container
import com.gpo.yoin.shared.data.plex.PlexFixtures.id
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Hostile, broken and unlucky answers from plex.tv and the server. */
class PlexAdversarialTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun TestScope.client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): PlexClient {
        val engine = plexEngine { request ->
            requests += request
            handler(request)
        }
        val connection = PlexConnection(HOME, PlexConnectionKind.LOCAL)
        return PlexClient(PlexFixtures.server(connection), connection, PlexFixtures.identity, engine)
    }

    // ------------------------------------------------------------- the token

    @Test
    fun should_keepTheTokenOnTheServer_when_aSongsFileNamesAnotherHost() = runTest {
        listOf("@evil.example/a.flac", ":x@evil.example/a.flac", "//evil.example/a.flac", "/\\evil.example/a.flac").forEach { key ->
            val part = key.replace("\\", "\\\\")
            val client = client {
                json(
                    container(
                        """"generalDecisionCode":1000,"directPlayDecisionCode":1000,"Metadata":[{"ratingKey":"301",
                           "Media":[{"Part":[{"key":"$part","decision":"directplay"}]}]}]""",
                    ),
                )
            }
            val address = try {
                client.stream(id("301"), StreamQuality.Original, 912, PlexNetwork.LAN, "s", 0).address
            } catch (e: PlexException) {
                null
            }
            if (address != null && SERVER_TOKEN in address.headers.values) {
                assertEquals(Url(HOME).host, Url(address.url).host, "the token goes with $key")
            }
        }
    }

    @Test
    fun should_neverAskAHostileAddress_when_plexTvListsOne() = runTest {
        val hostile = listOf(
            "http://192.168.1.20@evil.example:32400",
            "http://192.168.1.20:32400@evil.example",
            "http://192.168.1.20\\\\@evil.example",
            "http://192.168.1.20.evil.example",
            "HTTP://EVIL.EXAMPLE",
            "http://0xc0a80114:32400",
            "http://3232235796",
            "http://[::ffff:203.0.113.9]:32400",
            "http://192-168-1-20.0123abc.plex.direct.evil.example",
            "http://192-168-1-20.0123abc.plex.direct:32400",
            "http://\u0661\u0669\u0662.168.1.20:32400",
            "javascript:alert(1)",
            "http://192.168.1.20:999999",
        )
        val engine = plexEngine { request ->
            requests += request
            json(PlexFixtures.identityAnswer)
        }
        val server = PlexFixtures.server(*hostile.map { PlexConnection(it, PlexConnectionKind.LOCAL) }.toTypedArray())
        val found = runCatching { PlexConnector(PlexFixtures.identity, engine).connect(server) }

        assertTrue(found.exceptionOrNull() is PlexException, "$found")
        assertEquals(emptyList(), requests.map { it.url.toString() })
    }

    @Test
    fun should_blankTheToken_when_itIsQuotedAnotherWay() {
        listOf(
            "X-Plex-Token='tok-1'",
            """{"X-Plex-Token":["tok-1"]}""",
            """{\"X-Plex-Token\":\"tok-1\"}""",
            "X-Plex-Token=[tok-1]",
            "curl -H 'X-Plex-Token: tok-1'",
            "authToken='tok-1'",
        ).forEach { assertFalse("tok-1" in PlexSecrets.redact(it), PlexSecrets.redact(it)) }
    }

    // --------------------------------------------------------------- answers

    @Test
    fun should_stopAskingForPages_when_theServerSendsTheSameFullPageForEver() = runTest {
        val page = (1..500).joinToString { """{"ratingKey":"$it","type":"track","title":"S"}""" }
        val client = client {
            // Without this the client would never stop.
            if (requests.size > 5) json("", HttpStatusCode.ServiceUnavailable) else json(container(""""size":500,"Metadata":[$page]"""))
        }

        val artists = runCatching { client.artistIndex("3").sumOf { it.artists.size } }

        assertTrue(requests.size <= 2, "asked ${requests.size} times")
        assertEquals(500, artists.getOrNull())
    }

    @Test
    fun should_keepTheRestOfThePage_when_oneItemIsOdd() = runTest {
        val good = """{"ratingKey":"1","type":"track","title":"Good"}"""
        val odd = listOf(
            """null""",
            """{"ratingKey":"2","title":{"tag":"x"}}""",
            """{"ratingKey":"2","title":"T","Genre":"Folk"}""",
            """{"ratingKey":"2","title":"T","Genre":[null]}""",
            """{"ratingKey":"2","title":"T","Media":{"bitrate":320}}""",
            """{"ratingKey":"2","title":"T","Media":[{"Part":[null]}]}""",
        )
        val lost = odd.filter { item ->
            val client = client { json(container(""""totalSize":2,"Metadata":[$good,$item]""")) }
            val titles = runCatching { client.tracks("3", PlexTrackOrder.TITLE, 0, 20).items.map { it.song.title } }
            "Good" !in titles.getOrDefault(emptyList())
        }
        assertEquals(emptyList(), lost, "these cost the whole page")
    }

    @Test
    fun should_readTheTrack_when_numbersComeInEveryShape() = runTest {
        val body = """{"ratingKey":301,"title":1989,"index":"4","duration":"241600.0","year":"","userRating":"NaN",
            "viewCount":99999999999999,"addedAt":-5,"title":"1989","Genre":null,
            "Media":[{"bitrate":"0","audioChannels":"two","Part":[{"key":"/a/f.flac","size":"1e3"}]},
                     {"bitrate":128,"Part":[{"key":"/b/f.mp3"},{"key":"/b/g.mp3"}]}]}"""
        val track = client { json(container(""""Metadata":[$body]""")) }.track(id("301"))!!
        assertEquals("1989", track.song.title)
        assertEquals(id("301"), track.id.rawId)
        assertEquals(4, track.song.track)
        assertEquals(242, track.song.durationSec)
        assertNull(track.song.year)
        assertNull(track.rating)
        assertNull(track.song.bitRate)
        assertNull(track.song.created)
    }

    @Test
    fun should_haveNoLengthNumberOrSize_when_theServerHasNotReadTheFileYet() = runTest {
        val body = """{"ratingKey":"301","title":"New","index":-1,"duration":0,"Media":[{"bitrate":0,"Part":[{"key":"/a/f.flac","size":0}]}]}"""
        val song = client { json(container(""""Metadata":[$body]""")) }.track(id("301"))!!.song
        assertEquals(
            listOf<Any?>(null, null, null, null),
            listOf<Any?>(song.durationSec, song.track, song.bitRate, song.size),
            "duration, number, bit rate, size",
        )
    }
}
