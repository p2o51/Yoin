package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.StreamQuality
import com.gpo.yoin.shared.data.plex.PlexFixtures.HOME
import com.gpo.yoin.shared.data.plex.PlexFixtures.SERVER_TOKEN
import com.gpo.yoin.shared.data.plex.PlexFixtures.container
import com.gpo.yoin.shared.data.plex.PlexFixtures.id
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is asked before a song plays, the address it plays from, and what the server is told; artwork and lyrics. */
class PlexPlaybackTest {

    private val requests = mutableListOf<HttpRequestData>()

    /** Answers with [answers] in turn, the last one for ever. */
    private fun TestScope.client(vararg answers: String): PlexClient {
        var next = 0
        val engine = plexEngine { request ->
            requests += request
            json(answers[minOf(next++, answers.lastIndex)])
        }
        val connection = PlexConnection(HOME, PlexConnectionKind.LOCAL)
        return PlexClient(PlexFixtures.server(connection), connection, PlexFixtures.identity, engine)
    }

    private val directPlay = container(
        """"generalDecisionCode":1000,"generalDecisionText":"Direct play OK.","directPlayDecisionCode":1000,"Metadata":[
           {"ratingKey":"301","Media":[{"Part":[{"decision":"directplay","key":"/library/parts/7/9/file.flac"}]}]}]""",
    )
    private val convert = container(
        """"generalDecisionCode":"1001","generalDecisionText":"Conversion OK.","directPlayDecisionCode":3000,"Metadata":[
           {"ratingKey":"301","Media":[{"Part":[{"decision":"transcode"}]}]}]""",
    )
    private val refused = container(""""generalDecisionCode":2002,"generalDecisionText":"Not enough bandwidth."""")

    private suspend fun PlexClient.play(quality: StreamQuality, sourceKbps: Int? = 912, offsetMs: Long = 0) =
        stream(id("301"), quality, sourceKbps, PlexNetwork.WAN, "session-1", offsetMs)

    // ---------------------------------------------------------------- stream

    @Test
    fun should_playTheFile_when_originalIsAskedForAndAllowed() = runTest {
        val stream = client(directPlay).play(StreamQuality.Original, offsetMs = 30_000)
        val asked = requests.single()
        assertEquals("/music/:/transcode/universal/decision", asked.path)
        with(asked.url.parameters) {
            assertEquals("/library/metadata/301", get("path"))
            assertEquals("1", get("directPlay"))
            assertEquals("1", get("hasMDE"))
            assertEquals("0", get("mediaIndex"))
            assertEquals("0", get("partIndex"))
            assertEquals("wan", get("location"))
            assertEquals("session-1", get("transcodeSessionId"))
            assertNull(get("musicBitrate"))
        }
        assertEquals("$HOME/library/parts/7/9/file.flac", stream.address.url)
        assertEquals(SERVER_TOKEN, stream.address.headers["X-Plex-Token"])
        assertEquals("client-1", stream.address.headers["X-Plex-Client-Identifier"])
        assertEquals("session-1", stream.address.headers["X-Plex-Session-Identifier"])
        assertFalse(stream.transcoded)
        assertNull(stream.bitRateKbps)
        assertEquals(0, stream.startsAtMs, "the player seeks the file itself")
    }

    @Test
    fun should_askForAnMp3_when_theQualityHasACap() = runTest {
        val stream = client(convert).play(StreamQuality.Kbps192, offsetMs = 61_050)
        val asked = requests.single().url.parameters
        assertEquals("0", asked["directPlay"])
        assertEquals("192", asked["musicBitrate"])
        assertEquals("61.050", asked["offset"])
        assertEquals(
            "add-transcode-target(type=musicProfile&context=streaming&protocol=http&container=mp3&audioCodec=mp3" +
                "&replace=true)",
            asked["X-Plex-Client-Profile-Extra"],
        )
        val url = Url(stream.address.url)
        assertEquals("/music/:/transcode/universal/start.mp3", url.encodedPath)
        assertEquals(asked, url.parameters, "the decision is for exactly this address")
        assertFalse(SERVER_TOKEN in stream.address.url)
        assertTrue(stream.transcoded)
        assertEquals(192, stream.bitRateKbps)
        assertEquals(61_050, stream.startsAtMs)
    }

    @Test
    fun should_leaveTheFileAlone_when_itIsAlreadyUnderTheCap() = runTest {
        val stream = client(directPlay).play(StreamQuality.Kbps192, sourceKbps = 160)
        assertEquals("1", requests.single().url.parameters["directPlay"])
        assertFalse(stream.transcoded)
    }

    @Test
    fun should_convertInstead_when_theServerWontSendTheFile() = runTest {
        listOf(convert, refused).forEach { first ->
            requests.clear()
            val stream = client(first, convert).play(StreamQuality.Original, offsetMs = 5_000)
            assertEquals(listOf("1", "0"), requests.map { it.url.parameters["directPlay"] })
            assertTrue(stream.transcoded)
            assertEquals(320, stream.bitRateKbps)
            assertEquals(5_000, stream.startsAtMs)
        }
    }

    @Test
    fun should_lookTheFileUp_when_theDecisionDoesntNameIt() = runTest {
        val yes = container(""""generalDecisionCode":1000,"directPlayDecisionCode":1000""")
        val stream = client(yes, container(""""Metadata":[${PlexFixtures.track}]""")).play(StreamQuality.Original)
        assertEquals("/library/metadata/301", requests.last().path)
        assertEquals("$HOME/library/parts/7/1681152176/file.flac", stream.address.url)
    }

    @Test
    fun should_sayWhy_when_theServerWontPlayItAtAll() = runTest {
        val e = assertFailsWith<PlexException> { client(refused).play(StreamQuality.Original) }
        assertEquals(PlexErrorKind.PLAYBACK_REFUSED, e.kind)
        assertTrue("Not enough bandwidth." in e.message.orEmpty(), e.message)
    }

    @Test
    fun should_carryEverythingOnce_when_thePlayerTakesNoHeaders() = runTest {
        val address = client(convert).play(StreamQuality.Kbps128).address
        val params = Url(address.urlWithToken()).parameters
        assertEquals(listOf(SERVER_TOKEN), params.getAll("X-Plex-Token"))
        assertEquals(listOf("client-1"), params.getAll("X-Plex-Client-Identifier"))
        assertEquals(listOf("session-1"), params.getAll("X-Plex-Session-Identifier"))
        val file = client(directPlay).play(StreamQuality.Original).address
        assertTrue(file.urlWithToken().startsWith("$HOME/library/parts/7/9/file.flac?"))
        assertFalse(SERVER_TOKEN in PlexSecrets.redact(file.urlWithToken()))
    }

    // --------------------------------------------------------------- reports

    @Test
    fun should_reportTheState_when_theTimelineIsSent() = runTest {
        val client = client(container(""""size":0"""))
        assertNull(client.timeline(id("301"), PlexPlayState.PAUSED, 12_345, 241_600, "session-1"))
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/:/timeline", request.path)
        assertEquals("301", request.url.parameters["ratingKey"])
        assertEquals("/library/metadata/301", request.url.parameters["key"])
        assertEquals("paused", request.url.parameters["state"])
        assertEquals("12345", request.url.parameters["time"])
        assertEquals("241600", request.url.parameters["duration"])
        assertEquals("session-1", request.headers["X-Plex-Session-Identifier"])
        assertEquals("client-1", request.headers["X-Plex-Client-Identifier"])
    }

    @Test
    fun should_passOnTheReason_when_theOwnerEndsThePlayback() = runTest {
        val ended = container(""""size":0,"terminationCode":2006,"terminationText":"Go away"""")
        val stop = client(ended).timeline(id("301"), PlexPlayState.PLAYING, 0, 1, "s")
        assertEquals(PlexTermination(2006, "Go away"), stop)
        assertNull(client("").timeline(id("301"), PlexPlayState.STOPPED, 0, 1, "s"))
    }

    @Test
    fun should_putTheChange_when_scrobblingAndRating() = runTest {
        val client = client("")
        client.scrobble(id("301"))
        client.rate(id("301"), 8.7f)
        client.rate(id("301"), null)
        assertEquals(listOf(HttpMethod.Put), requests.map { it.method }.distinct())
        assertEquals(listOf("/:/scrobble", "/:/rate", "/:/rate"), requests.map { it.path })
        assertTrue(requests.all { it.url.parameters["identifier"] == "com.plexapp.plugins.library" })
        assertTrue(requests.all { it.url.parameters["key"] == "301" })
        assertEquals(listOf(null, "9", "-1"), requests.map { it.url.parameters["rating"] })
    }

    // --------------------------------------------------------------- artwork

    @Test
    fun should_buildTheAddress_when_artworkIsAskedFor() = runTest {
        val client = client("")
        val path = "/library/metadata/265/thumb/1715112705"
        val sized = assertNotNull(client.artwork(path, 600))
        val url = Url(sized.url)
        assertEquals("/photo/:/transcode", url.encodedPath)
        assertEquals(path, url.parameters["url"])
        assertEquals("600", url.parameters["width"])
        assertEquals("600", url.parameters["height"])
        assertEquals(mapOf("X-Plex-Token" to SERVER_TOKEN), sized.headers)
        assertEquals("$HOME$path", client.artwork(path, null)?.url)
        assertEquals("plex://${PlexFixtures.SERVER_ID}$path", client.cacheKey(assertNotNull(client.artwork(path, null))))
        listOf(null, "", " ", "thumb/1").forEach { assertNull(client.artwork(it, 600)) }
        assertEquals(0, requests.size)
    }

    @Test
    fun should_keepTheToken_when_thePictureIsOnAnotherHost() = runTest {
        val client = client("")
        val elsewhere = assertNotNull(client.artwork("https://images.example.com/a.jpg", null))
        assertEquals("https://images.example.com/a.jpg", elsewhere.url)
        assertEquals("https://images.example.com/a.jpg", elsewhere.urlWithToken())
        assertTrue(elsewhere.headers.isEmpty())
        assertTrue(assertNotNull(client.artwork("https://images.example.com/a.jpg", 300)).url.startsWith(HOME))
    }

    // ---------------------------------------------------------------- lyrics

    private fun withStreams(vararg streams: String) =
        container(""""Metadata":[{"ratingKey":"301","Media":[{"Part":[{"Stream":[${streams.joinToString()}]}]}]}]""")

    @Test
    fun should_readTheTimedFile_when_theServerHasBoth() = runTest {
        val lyrics = client(
            container(""""Metadata":[${PlexFixtures.track}]"""),
            "\uFEFF[00:01.50]First\n[00:04.00]Second",
        ).lyrics(id("301"))
        assertEquals("/library/streams/13", requests.last().path)
        assertEquals("text/plain, */*", requests.last().headers["Accept"])
        assertEquals(true, lyrics?.synced)
        assertEquals(1_500L, lyrics?.lines?.first()?.timeMs)
        assertEquals("First\nSecond", lyrics?.text)
    }

    @Test
    fun should_readPlainText_when_thereIsOnlyATxt() = runTest {
        val txt = """{"streamType":4,"codec":"txt","key":"/library/streams/12"}"""
        val lyrics = client(withStreams(txt), "First\nSecond").lyrics(id("301"))
        assertEquals(false, lyrics?.synced)
        assertEquals("First\nSecond", lyrics?.text)
    }

    @Test
    fun should_haveNone_when_theyAreLyricFindsOrMissingOrEmpty() = runTest {
        val licensed =
            """{"streamType":4,"format":"lrc","timed":true,"provider":"com.plexapp.agents.lyricfind","key":"/s/1"}"""
        assertNull(client(withStreams(licensed, """{"streamType":2,"key":"/s/2"}""")).lyrics(id("301")))
        assertEquals(1, requests.size)
        assertNull(client(withStreams("""{"streamType":4,"key":"/s/3"}"""), "  ").lyrics(id("301")))
    }

    @Test
    fun should_refuse_when_theLyricsComeInPlexsOwnFormat() = runTest {
        val lrc = """{"streamType":4,"format":"lrc","key":"/s/3"}"""
        listOf(container(""""size":1"""), "<?xml version=\"1.0\"?><MediaContainer/>").forEach { body ->
            val e = assertFailsWith<PlexException> { client(withStreams(lrc), body).lyrics(id("301")) }
            assertEquals(PlexErrorKind.PARSE, e.kind)
        }
    }
}
