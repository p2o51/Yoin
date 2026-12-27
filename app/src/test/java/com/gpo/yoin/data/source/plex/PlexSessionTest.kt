package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.shared.data.plex.PlexConnectionKind
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexSessionTest {
    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stored = mutableMapOf("p1" to server.credentials())
    private val renewed = CopyOnWriteArrayList<ProfileCredentials.Plex>()
    private val signedOut = CopyOnWriteArrayList<String>()
    private val sessions = PlexSessions(
        http = server.http,
        scope = scope,
        credentialsOf = { stored[it] },
        onRenewed = { _, credentials -> renewed += credentials },
        onSignedOut = { signedOut += it },
    )
    private val session = sessions.open("p1", stored.getValue("p1"))

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    @Test
    fun should_lookForTheServerOnce_when_manyAskAtTheSameTime() = runBlocking {
        val clients = List(8) { async(Dispatchers.IO) { session.client() } }.awaitAll()

        assertEquals(1, clients.distinct().size)
        assertEquals(1, server.asked("/identity").size)
        // Asked before the token may go anywhere.
        assertEquals(null, server.asked("/identity").single().token)
    }

    @Test
    fun should_readTheServersAgainAndGoOn_when_theServersTokenChanged() = runBlocking {
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"

        val libraries = session.call { it.libraries() }

        assertEquals(listOf("Music"), libraries.map { it.title })
        assertEquals("server-token-2", renewed.single().server.accessToken)
        assertEquals("server-token-2", session.credentials.server.accessToken)
        assertTrue(signedOut.isEmpty())
    }

    @Test
    fun should_waitForTheServer_when_itRefusesTheTokenPlexTvStillGives() = runBlocking {
        // As one just restarted does until it reaches plex.tv: signing in again would bring the same token.
        val token = server.serverToken
        server.serverToken = "another"

        val error = runCatching { session.call { it.libraries() } }.exceptionOrNull() as PlexException

        assertFalse(error.isAuthFailure || error.isAboutTheItem)
        assertTrue(signedOut.isEmpty())
        server.serverToken = token
        assertEquals(listOf("Music"), session.call { it.libraries() }.map { it.title })
    }

    @Test
    fun should_keepTheSignIn_when_plexTvListsNoServerAtAll() = runBlocking {
        server.serverToken = "another"
        server.servers = emptyList()

        failure { session.call { it.libraries() } }

        assertTrue(signedOut.isEmpty())
    }

    @Test
    fun should_sendNothingMore_when_theSignInIsOver() = runBlocking {
        server.serverToken = "another"
        server.accountToken = "another"

        val error = failure { session.call { it.libraries() } }

        assertTrue(error.isAuthFailure)
        assertTrue(session.credentials.revoked)
        // Over is over: nothing more is sent.
        val asked = server.requests.size
        failure { session.call { it.libraries() } }
        assertEquals(asked, server.requests.size)
    }

    @Test
    fun should_keepTheSignIn_when_onlyOneRequestIsRefused() = runBlocking {
        server.instead = { if (it.path == "/:/rate") MockResponse().setResponseCode(401) else null }

        val error = runCatching { session.call { it.rate(FakePlexServer.rawId("301"), 7f) } }.exceptionOrNull()

        assertEquals(PlexErrorKind.FORBIDDEN, (error as? PlexException)?.kind)
        assertTrue(signedOut.isEmpty())
        assertEquals(listOf("Music"), session.call { it.libraries() }.map { it.title })
    }

    @Test
    fun should_endTheSignIn_when_plexTvTurnsTheAccountDown() = runBlocking {
        server.serverToken = "another"
        server.accountToken = "another"

        failure { session.call { it.libraries() } }

        assertEquals(listOf("p1"), signedOut)
    }

    @Test
    fun should_endTheSignIn_when_theServerIsNoLongerTheAccounts() = runBlocking {
        server.serverToken = "another"
        server.servers = listOf("fedcba9876543210" to "Cellar")

        failure { session.call { it.libraries() } }

        assertEquals(listOf("p1"), signedOut)
    }

    @Test
    fun should_keepTheSignIn_when_plexTvCannotBeAsked() = runBlocking {
        server.serverToken = "another"
        server.instead = { if (it.path == "/api/v2/resources") MockResponse().setResponseCode(503) else null }

        failure { session.call { it.libraries() } }

        assertTrue(signedOut.isEmpty())
        assertFalse(session.credentials.revoked)
    }

    @Test
    fun should_askPlexTvForTheAddress_when_noneOfTheKnownOnesAnswers() = runBlocking {
        val moved = stored.getValue("p1").let {
            it.copy(server = it.server.copy(connections = listOf(ProfileCredentials.Plex.Connection("http://127.0.0.1:1", "LOCAL"))))
        }

        val client = sessions.open("p2", moved).client()

        assertEquals(server.url, client.connection.uri)
        assertEquals(server.url, renewed.single().server.connections.single().uri)
    }

    @Test
    fun should_lookForTheServerAgain_when_theNetworkChanged() = runBlocking {
        val before = session.client()
        sessions.onNetworkChanged()
        val after = session.client()

        assertNotSame(before, after)
        assertEquals(2, server.asked("/identity").size)
    }

    @Test
    fun should_goHome_when_itAnswersAgain() = runBlocking {
        val relay = ProfileCredentials.Plex.Connection(server.url.replace("localhost", "127.0.0.1"), "RELAY")
        val away = stored.getValue("p1").let { it.copy(server = it.server.copy(connections = it.server.connections + relay)) }
        var atHome = false
        server.instead = { if (it.path == "/identity" && !atHome && it.host == "localhost") MockResponse().setResponseCode(502) else null }
        var now = 0L
        val sessions = PlexSessions(server.http, scope, { away }, { _, _ -> }, {}, clock = { now })
        val session = sessions.open("p3", away)
        assertEquals(PlexConnectionKind.RELAY, session.client().connection.kind)

        atHome = true
        assertEquals("not at every request", PlexConnectionKind.RELAY, session.client().connection.kind)
        now += 6 * 60_000L

        withTimeout(5_000) { while (session.client().connection.kind != PlexConnectionKind.LOCAL) delay(10) }
    }

    @Test
    fun should_notRepeatAPlay_when_onlyItsAnswerWasLost() = runBlocking {
        session.client()
        server.instead = { if (it.path == "/:/scrobble") MockResponse().setResponseCode(500) else null }

        val error = runCatching { session.call(repeatable = false) { it.scrobble(FakePlexServer.rawId("301")) } }.exceptionOrNull()

        assertTrue(error is PlexException)
        assertEquals(1, server.asked("/:/scrobble").size)
    }

    @Test
    fun should_keepOneSession_untilTheSignInIsAnother() = runBlocking {
        assertSame(session, sessions.open("p1", stored.getValue("p1")))
        assertSame(session, sessions.of("p1"))
        assertNotSame(session, sessions.open("p1", stored.getValue("p1").copy(accountToken = "new")))
    }

    @Test
    fun should_loadACoverWithTheTokenInAHeader_when_asked() {
        val url = PlexUrls.cover("p1", SERVER_ID, "/library/metadata/265/thumb/1", 300)!!

        val response = sessions.imageCalls(OkHttpClient()).newCall(Request.Builder().url(url).build()).execute()

        assertEquals(200, response.code)
        response.close()
        val asked = server.asked("/photo/:/transcode").single()
        assertEquals("server-token-1", asked.token)
        assertEquals("/library/metadata/265/thumb/1", asked.query["url"])
        // What is kept or shown of it names no token and no address.
        val key = PlexUrls.coverCacheKey(url)!!
        listOf(url, key).forEach { assertFalse(it, it.contains("server-token") || it.contains("127.0.0.1")) }
    }

    @Test
    fun should_renewTheToken_when_aCoverIsRefused() {
        server.serverToken = "server-token-2"
        server.listedToken = "server-token-2"
        val url = PlexUrls.cover("p1", SERVER_ID, "/library/metadata/265/thumb/1", 300)!!

        sessions.imageCalls(OkHttpClient()).newCall(Request.Builder().url(url).build()).execute().use {
            assertEquals(200, it.code)
        }
    }

    @Test
    fun should_notFollowARedirect_when_aCoverIsSentElsewhere() {
        FakePlexServer().use { other ->
            server.instead = { seen ->
                if (seen.path == "/photo/:/transcode") {
                    MockResponse().setResponseCode(302).setHeader("Location", other.url + "/photo")
                } else {
                    null
                }
            }
            val url = PlexUrls.cover("p1", SERVER_ID, "/library/metadata/265/thumb/1", 300)!!

            sessions.imageCalls(OkHttpClient()).newCall(Request.Builder().url(url).build()).execute().use {
                assertEquals(302, it.code)
            }
            assertTrue(other.requests.isEmpty())
        }
    }

    private suspend fun failure(block: suspend () -> Unit): PlexException {
        val error = try {
            block()
            null
        } catch (e: PlexException) {
            e
        }
        assertEquals(PlexErrorKind.UNAUTHORIZED, error?.kind)
        return error!!
    }
}
