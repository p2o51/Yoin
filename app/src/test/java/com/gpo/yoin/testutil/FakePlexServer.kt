package com.gpo.yoin.testutil

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.source.plex.PlexHttpClients
import com.gpo.yoin.shared.data.plex.PlexIdentity
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

/**
 * plex.tv and one Plex Media Server in one, with a made-up account and library: two artists, three albums, songs, a
 * playlist. It checks the tokens as they do. Everything it is asked is in [requests].
 */
class FakePlexServer : AutoCloseable {
    class Seen(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val token: String?,
        val range: String?,
        val host: String = "",
    ) {
        override fun toString() = "$method $path $query"
    }

    val requests = CopyOnWriteArrayList<Seen>()

    /** What the server takes now, and what plex.tv says it takes. */
    @Volatile var serverToken = "server-token-1"

    @Volatile var listedToken = "server-token-1"

    @Volatile var accountToken = "account-token-1"

    /** Whether the user finished on Plex's page. */
    @Volatile var signedIn = true

    @Volatile var pinGone = false

    @Volatile var userId = "user-uuid-1"

    @Volatile var servers = listOf(SERVER_ID to "Attic")

    @Volatile var libraries = listOf("3" to "Music")

    /** Files are only sent converted, as over a relay. */
    @Volatile var convertsOnly = false

    /** Answers in place of the fake's own. */
    @Volatile var instead: (Seen) -> MockResponse? = { null }

    val songBytes = ByteArray(40_000) { (it % 251).toByte() }
    val mp3Bytes = ByteArray(9_000) { (it % 7).toByte() }

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        start()
    }

    val url: String = server.url("/").toString().trimEnd('/')

    val http = PlexHttpClients(
        identity = PlexIdentity("client-1", "9.9", "Android", "17", "Test Tablet", "Test Tablet"),
        api = OkHttpClient(),
        media = OkHttpClient(),
        images = OkHttpClient(),
        plexTv = url.toHttpUrl(),
    )

    fun credentials(token: String = serverToken) = ProfileCredentials.Plex(
        accountToken = accountToken,
        userId = userId,
        userName = "Mira",
        server = ProfileCredentials.Plex.Server(
            id = SERVER_ID,
            name = "Attic",
            owned = true,
            accessToken = token,
            connections = listOf(ProfileCredentials.Plex.Connection(url, "LOCAL")),
        ),
        libraryId = "3",
        libraryTitle = "Music",
    )

    fun asked(path: String): List<Seen> = requests.filter { it.path == path }

    override fun close() = server.shutdown()

    private fun answer(request: RecordedRequest): MockResponse {
        val url = request.requestUrl!!
        val seen = Seen(
            request.method!!,
            url.encodedPath,
            url.queryParameterNames.associateWith { url.queryParameter(it).orEmpty() },
            request.getHeader("X-Plex-Token"),
            request.getHeader("Range"),
            url.host,
        )
        requests += seen
        instead(seen)?.let { return it }
        return when {
            seen.path.startsWith("/api/v2/") -> plexTv(seen)
            seen.path == "/identity" -> json(container(""""machineIdentifier":"$SERVER_ID""""))
            seen.token != serverToken -> MockResponse().setResponseCode(401)
            else -> media(seen, request)
        }
    }

    private fun plexTv(seen: Seen): MockResponse = when (seen.path.removePrefix("/api/v2/")) {
        "pins" -> json("""{"id":77,"code":"pin-code","expiresIn":1800,"authToken":null}""")
        "pins/77" -> when {
            pinGone -> MockResponse().setResponseCode(404)
            signedIn -> json("""{"id":77,"code":"pin-code","authToken":"$accountToken"}""")
            else -> json("""{"id":77,"code":"pin-code","authToken":null}""")
        }
        "user" -> ofAccount(seen) { """{"uuid":"$userId","username":"mira","title":"Mira"}""" }
        "resources" -> ofAccount(seen) {
            servers.joinToString(",", "[", "]") { (id, name) ->
                """{"name":"$name","clientIdentifier":"$id","provides":"server","owned":true,
                    "accessToken":"$listedToken","connections":[{"uri":"$url","local":true,"relay":false}]}"""
            }
        }
        else -> MockResponse().setResponseCode(404)
    }

    private fun ofAccount(seen: Seen, body: () -> String): MockResponse =
        if (seen.token == accountToken) json(body()) else MockResponse().setResponseCode(401)

    private fun media(seen: Seen, request: RecordedRequest): MockResponse = when (val path = seen.path) {
        "/library/sections/all" -> json(
            container(libraries.joinToString(",", """"Directory":[""", "]") { """{"key":"${it.first}","type":"artist","title":"${it.second}"}""" }),
        )
        "/library/sections/3/all" -> page(
            request,
            when (seen.query["type"]) {
                "8" -> ARTISTS
                "9" -> ALBUMS.filter { seen.query["artist.id"] == null || it.contains(""""parentRatingKey":"${seen.query["artist.id"]}"""") }
                else -> SONGS
            },
        )
        "/library/metadata/265/children" -> page(request, SONGS)
        "/playlists" -> page(request, listOf(PLAYLIST))
        "/playlists/900" -> page(request, listOf(PLAYLIST))
        "/playlists/900/items" -> page(request, SONGS)
        "/hubs/search" -> json(container(""""Hub":[{"type":"track","more":"0","Metadata":[${SONGS[0]}]},{"type":"album","Metadata":[${ALBUMS[0]}]}]"""))
        "/library/streams/13" -> MockResponse().setBody("[00:01.00]The tide goes out\n[00:05.00]The tide comes in\n")
        "/photo/:/transcode", "/library/metadata/265/thumb/1" ->
            MockResponse().setHeader("Content-Type", "image/png").setBody("a picture")
        "/library/parts/7/1/file.flac" -> bytes(songBytes, seen.range)
        "/music/:/transcode/universal/start.mp3" -> MockResponse().setChunkedBody(Buffer().write(mp3Bytes), 1_000)
        "/music/:/transcode/universal/decision" -> json(
            if (seen.query["directPlay"] == "1" && !convertsOnly) {
                container(
                    """"generalDecisionCode":1000,"directPlayDecisionCode":1000,"Metadata":[{"ratingKey":"301",
                       "Media":[{"Part":[{"key":"/library/parts/7/1/file.flac","decision":"directplay"}]}]}]""",
                )
            } else if (seen.query["directPlay"] == "1") {
                container(""""generalDecisionCode":1001,"directPlayDecisionCode":3000""")
            } else {
                container(""""generalDecisionCode":1001,"transcodeDecisionCode":1001""")
            },
        )
        "/:/rate", "/:/scrobble" -> MockResponse()
        else -> path.removePrefix("/library/metadata/").let { key ->
            (ARTISTS + ALBUMS + SONGS).firstOrNull { it.contains(""""ratingKey":"$key"""") && !path.endsWith("/children") }
                ?.let { json(container(""""Metadata":[$it]""")) }
        } ?: MockResponse().setResponseCode(404)
    }

    private fun page(request: RecordedRequest, items: List<String>): MockResponse {
        val start = request.getHeader("X-Plex-Container-Start")?.toInt() ?: 0
        val size = request.getHeader("X-Plex-Container-Size")?.toInt() ?: items.size
        val some = items.drop(start).take(size)
        return json(container(""""offset":$start,"totalSize":${items.size},"size":${some.size},"Metadata":[${some.joinToString(",")}]"""))
    }

    private fun bytes(all: ByteArray, range: String?): MockResponse {
        val from = range?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        val until = range?.substringAfter('-')?.toIntOrNull()?.plus(1) ?: all.size
        val part = Buffer().write(all, from, until - from)
        val response = MockResponse().setHeader("Accept-Ranges", "bytes").setBody(part)
        return if (range == null) {
            response
        } else {
            response.setResponseCode(206).setHeader("Content-Range", "bytes $from-${until - 1}/${all.size}")
        }
    }

    private fun container(inner: String) = """{"MediaContainer":{$inner}}"""

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    companion object {
        const val SERVER_ID = "0123456789abcdef"

        fun rawId(ratingKey: String) = "${SERVER_ID}_$ratingKey"

        private val ARTISTS = listOf(
            """{"ratingKey":"251","type":"artist","title":"The Lanterns","titleSort":"Lanterns","librarySectionID":3}""",
            """{"ratingKey":"252","type":"artist","title":"Mira Vale","titleSort":"Vale","librarySectionID":3}""",
        )

        private fun album(key: String, title: String, artist: String, played: Int) =
            """{"ratingKey":"$key","type":"album","title":"$title","parentRatingKey":"$artist","parentTitle":"The Lanterns",
                "year":2014,"thumb":"/library/metadata/$key/thumb/1","leafCount":2,"addedAt":1681152176,
                "viewCount":$played${if (played > 0) ""","lastViewedAt":1700000000""" else ""},"librarySectionID":3}"""

        private val ALBUMS = listOf(album("265", "Harbour", "251", 9), album("266", "Low Season", "251", 0), album("267", "Vale", "252", 0))

        private fun song(key: String, title: String, index: Int) =
            """{"ratingKey":"$key","type":"track","title":"$title","index":$index,"parentIndex":1,"parentRatingKey":"265",
                "parentTitle":"Harbour","grandparentRatingKey":"251","grandparentTitle":"The Lanterns",
                "parentThumb":"/library/metadata/265/thumb/1","duration":240000,"userRating":7.0,"librarySectionID":3,
                "Media":[{"bitrate":912,"audioChannels":2,"container":"flac","Part":[{"key":"/library/parts/7/1/file.flac",
                "size":40000,"container":"flac","Stream":[{"streamType":2,"codec":"flac","samplingRate":96000,"bitDepth":24},
                {"streamType":4,"codec":"lrc","format":"lrc","timed":"1","key":"/library/streams/13"}]}]}]}"""

        private val SONGS = listOf(song("301", "Low Tide", 1), song("302", "High Water", 2))

        private const val PLAYLIST =
            """{"ratingKey":"900","type":"playlist","title":"Evening","playlistType":"audio","leafCount":2,"smart":"0"}"""
    }
}
