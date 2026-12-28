package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/** Answers in the shapes developer.plex.tv shows, with made-up servers, people and music. */
internal object PlexFixtures {
    const val SERVER_ID = "0123456789abcdef"
    const val HOME = "https://192-168-1-20.0123abc.plex.direct:32400"
    const val SERVER_TOKEN = "server-token-5678"
    const val ACCOUNT_TOKEN = "account-token-1234"

    val identity = PlexIdentity("client-1", "9.9", "Android", "17", "Test Tablet", "客厅 Tablet")

    fun server(vararg connections: PlexConnection) =
        PlexServer(SERVER_ID, "Attic", true, "1.43.6", PlexToken(SERVER_TOKEN), connections.toList())

    fun id(ratingKey: String) = "${SERVER_ID}_$ratingKey"

    fun container(inner: String) = """{"MediaContainer":{$inner}}"""

    val identityAnswer = container(""""size":0,"claimed":true,"machineIdentifier":"$SERVER_ID","version":"1.43.6"""")

    /** Track 301 of album 265, by an artist other than the album's, with a sidecar `.lrc`. */
    val track = """
        {"ratingKey":"301","key":"/library/metadata/301","guid":"plex://track/aaa301","type":"track",
         "title":"Low Tide","originalTitle":"The Lanterns feat. Mira","index":3,"parentIndex":2,
         "parentRatingKey":"265","parentTitle":"Harbour","grandparentRatingKey":"251",
         "grandparentTitle":"The Lanterns","parentThumb":"/library/metadata/265/thumb/1715112705",
         "parentYear":2014,"duration":241600,"userRating":7.0,"viewCount":"4","lastViewedAt":1700000000,
         "addedAt":1681152176,"librarySectionID":3,"Genre":[{"tag":"Folk"}],
         "Media":[{"id":1,"bitrate":912,"audioChannels":2,"audioCodec":"flac","container":"flac",
           "Part":[{"id":7,"key":"/library/parts/7/1681152176/file.flac","size":27600000,"container":"flac",
             "file":"/music/The Lanterns/Harbour/03 Low Tide.flac",
             "Stream":[{"id":11,"streamType":2,"codec":"flac","samplingRate":96000,"bitDepth":24,"channels":2},
                       {"id":12,"streamType":4,"codec":"txt","format":"txt","key":"/library/streams/12"},
                       {"id":13,"streamType":4,"codec":"lrc","format":"lrc","timed":"1","key":"/library/streams/13"}]}]}]}
    """.trimIndent()

    val album = """
        {"ratingKey":"265","key":"/library/metadata/265/children","guid":"plex://album/bbb265","type":"album",
         "title":"Harbour","parentRatingKey":"251","parentTitle":"The Lanterns","studio":"Quay Records","year":2014,
         "thumb":"/library/metadata/265/thumb/1715112705","originallyAvailableAt":"2014-07-15 00:00:00",
         "leafCount":2,"addedAt":1681152176,"viewCount":9,"lastViewedAt":1700000000,"librarySectionID":"3",
         "Format":[{"tag":"Album"}],"Subformat":[{"tag":"Compilation"}],"Genre":[{"tag":"Folk"},{"tag":"Rock"}]}
    """.trimIndent()

    val artist = """
        {"ratingKey":"251","key":"/library/metadata/251/children","guid":"plex://artist/ccc251","type":"artist",
         "title":"The Lanterns","titleSort":"Lanterns","librarySectionID":3,
         "thumb":"/library/metadata/251/thumb/1716801576"}
    """.trimIndent()
}

/**
 * A MockEngine on the test's own clock: with the default one the clock runs ahead while an answer is on its way, and
 * every timeout fires at once.
 */
internal fun TestScope.plexEngine(
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
): MockEngine = MockEngine(
    MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(testScheduler)
        addHandler(handler)
    },
)

internal fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK): HttpResponseData =
    respond(body, status, headersOf("Content-Type", "application/json"))

/** The path as sent, without the query. */
internal val HttpRequestData.path: String get() = url.encodedPath

internal val HttpRequestData.token: String? get() = headers["X-Plex-Token"]
