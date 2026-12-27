package com.gpo.yoin.shared.data.plex

import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Signing in at plex.tv and reading the account's servers. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlexAccountClientTest {

    private val requests = mutableListOf<HttpRequestData>()
    private val pin = PlexPin(42, "longcode", expiresInSec = 1800)

    /** Answers with [answers] in turn, the last one for ever. */
    private fun TestScope.account(vararg answers: Pair<HttpStatusCode, String>): PlexAccountClient {
        var next = 0
        val engine = plexEngine { request ->
            requests += request
            val (status, body) = answers[minOf(next++, answers.lastIndex)]
            json(body, status)
        }
        return PlexAccountClient(PlexFixtures.identity, engine)
    }

    private fun ok(body: String) = HttpStatusCode.OK to body
    private val waiting = ok("""{"id":42,"code":"longcode","authToken":null}""")
    private val claimed = ok("""{"id":42,"code":"longcode","authToken":"${PlexFixtures.ACCOUNT_TOKEN}"}""")
    private val gone =
        HttpStatusCode.NotFound to """{"errors":[{"code":1020,"message":"Code not found or expired","status":404}]}"""

    // --------------------------------------------------------------- sign-in

    @Test
    fun should_askForAStrongPin_when_signInStarts() = runTest {
        val pin = account(
            HttpStatusCode.Created to """{"id":42,"code":"longcode","expiresIn":900,"authToken":null,"trusted":false}""",
        ).createPin()
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://plex.tv/api/v2/pins?strong=true", request.url.toString())
        assertEquals("client-1", request.headers["X-Plex-Client-Identifier"])
        assertEquals("Yoin", request.headers["X-Plex-Product"])
        assertTrue("application/json" in request.headers["Accept"].orEmpty())
        assertNull(request.token)
        assertEquals(42, pin.id)
        assertEquals("longcode", pin.code)
        assertEquals(900, pin.expiresInSec)
    }

    @Test
    fun should_refuseTheAnswer_when_thePinHasNoCode() = runTest {
        val e = assertFailsWith<PlexException> { account(ok("""{"id":42}""")).createPin() }
        assertEquals(PlexErrorKind.PARSE, e.kind)
    }

    @Test
    fun should_buildPlexsSignInAddress_when_aPinIsGiven() = runTest {
        val account = account(waiting)
        assertEquals(
            "https://app.plex.tv/auth#?clientID=client-1&code=longcode&context%5Bdevice%5D%5Bproduct%5D=Yoin",
            account.authUrl(pin, null),
        )
        assertTrue(account.authUrl(pin, "https://example.com/plex?a=b").endsWith("&forwardUrl=https%3A%2F%2Fexample.com%2Fplex%3Fa%3Db"))
    }

    @Test
    fun should_returnTheToken_when_theUserSignsInWhilePolling() = runTest {
        val token = account(waiting, waiting, claimed).awaitToken(pin)
        assertEquals(PlexToken(PlexFixtures.ACCOUNT_TOKEN), token)
        assertEquals(3, requests.size)
        assertEquals("/api/v2/pins/42", requests.last().path)
        assertEquals(2_000, currentTime, "once a second")
    }

    @Test
    fun should_keepPolling_when_theNetworkOrPlexFailsForAMoment() = runTest {
        val token = account(
            HttpStatusCode.BadGateway to "<html>",
            HttpStatusCode.TooManyRequests to "{}",
            claimed,
        ).awaitToken(pin)
        assertEquals(PlexFixtures.ACCOUNT_TOKEN, token.value)
        assertEquals(6_000, currentTime, "a second, then five after being told to slow down")
    }

    @Test
    fun should_stopPolling_when_plexRefuses() = runTest {
        val e = assertFailsWith<PlexException> { account(HttpStatusCode.Forbidden to "{}").awaitToken(pin) }
        assertEquals(PlexErrorKind.FORBIDDEN, e.kind)
        assertEquals(1, requests.size)
    }

    @Test
    fun should_sayExpired_when_plexNoLongerKnowsThePin() = runTest {
        val e = assertFailsWith<PlexException> { account(waiting, gone).awaitToken(pin) }
        assertEquals(PlexErrorKind.SIGN_IN_EXPIRED, e.kind)
    }

    @Test
    fun should_sayExpired_when_thePinsTimeIsUp() = runTest {
        val e = assertFailsWith<PlexException> { account(waiting).awaitToken(PlexPin(42, "c", expiresInSec = 5)) }
        assertEquals(PlexErrorKind.SIGN_IN_EXPIRED, e.kind)
        assertEquals(5_000, currentTime)
    }

    @Test
    fun should_stopAsking_when_theUserCancels() = runTest {
        val account = account(waiting)
        val job = launch { account.awaitToken(pin) }
        advanceTimeBy(2_500)
        job.cancelAndJoin()
        val asked = requests.size
        advanceTimeBy(10_000)
        assertEquals(3, asked)
        assertEquals(asked, requests.size)
        assertTrue(job.isCancelled)
    }

    // --------------------------------------------------------------- account

    @Test
    fun should_readTheUser_when_theTokenIsGood() = runTest {
        val user = account(
            ok(
                """{"id":7,"uuid":"u-7","username":"mira","title":"Mira","email":"mira@example.com",
                   "thumb":"https://plex.tv/users/u-7/avatar","subscription":{"active":false}}""",
            ),
        ).user(PlexToken(PlexFixtures.ACCOUNT_TOKEN))
        assertEquals(PlexUser("u-7", "mira", "Mira", "https://plex.tv/users/u-7/avatar", hasPass = false), user)
        assertEquals("https://plex.tv/api/v2/user", requests.single().url.toString(), "the token stays out of the address")
        assertEquals(PlexFixtures.ACCOUNT_TOKEN, requests.single().token)
    }

    @Test
    fun should_blameTheTokenOnlyFor401_when_theUserCantBeRead() = runTest {
        val token = PlexToken(PlexFixtures.ACCOUNT_TOKEN)
        assertTrue(assertFailsWith<PlexException> { account(HttpStatusCode.Unauthorized to "{}").user(token) }.isAuthFailure)
        listOf(HttpStatusCode.Forbidden, HttpStatusCode.InternalServerError, HttpStatusCode.TooManyRequests).forEach {
            assertFalse(assertFailsWith<PlexException> { account(it to "{}").user(token) }.isAuthFailure, "$it")
        }
    }

    @Test
    fun should_listOnlyMediaServers_when_readingTheResources() = runTest {
        val servers = account(
            ok(
                """[
                {"name":"Attic","product":"Plex Media Server","productVersion":"1.43.6","clientIdentifier":"srv1",
                 "provides":"client, server","owned":true,"accessToken":"tok-attic","futureField":[1],
                 "connections":[
                   {"protocol":"https","address":"192.168.1.20","port":32400,"local":true,"relay":false,"IPv6":false,
                    "uri":"https://192-168-1-20.x.plex.direct:32400"},
                   {"protocol":"https","address":"203.0.113.9","port":20617,"local":false,"relay":false,
                    "uri":"https://203-0-113-9.x.plex.direct:20617/"},
                   {"protocol":"https","address":"198.51.100.4","port":8443,"local":false,"relay":true,
                    "uri":"https://198-51-100-4.x.plex.direct:8443"},
                   {"protocol":"http","local":true}]},
                {"name":"Friend","clientIdentifier":"srv2","provides":"server","owned":"0","accessToken":"tok-friend"},
                {"name":"No token","clientIdentifier":"srv3","provides":"server","accessToken":null},
                {"name":"Phone","clientIdentifier":"ph1","provides":"client,player","accessToken":"tok-phone"},
                {"name":"Odd","clientIdentifier":"x1","provides":"pubsub-server","accessToken":"tok"}]""",
            ),
        ).servers(PlexToken(PlexFixtures.ACCOUNT_TOKEN))
        assertEquals("https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1", requests.single().url.toString())
        assertEquals(listOf("srv1", "srv2"), servers.map { it.id })
        val attic = servers.first()
        assertEquals("Attic", attic.name)
        assertTrue(attic.owned)
        assertEquals(PlexToken("tok-attic"), attic.accessToken)
        assertEquals(
            listOf(
                PlexConnection("https://192-168-1-20.x.plex.direct:32400", PlexConnectionKind.LOCAL),
                PlexConnection("https://203-0-113-9.x.plex.direct:20617", PlexConnectionKind.REMOTE),
                PlexConnection("https://198-51-100-4.x.plex.direct:8443", PlexConnectionKind.RELAY),
            ),
            attic.connections,
        )
        assertFalse(servers[1].owned)
        assertEquals(emptyList(), servers[1].connections)
    }

    @Test
    fun should_keepTokensOutOfTheError_when_theAnswerCantBeRead() = runTest {
        val broken = """[{"name":"Attic","accessToken":"tok-attic","connections":{]"""
        val e = assertFailsWith<PlexException> { account(ok(broken)).servers(PlexToken(PlexFixtures.ACCOUNT_TOKEN)) }
        assertEquals(PlexErrorKind.PARSE, e.kind)
        assertFalse("tok-attic" in e.stackTraceToString(), e.stackTraceToString())
        assertNull(e.cause)
    }

    @Test
    fun should_answerEachCaller_when_twoSignInsRunAtOnce() = runTest {
        val account = account(waiting, waiting, claimed)
        val both = List(2) { async { account.awaitToken(pin) } }.map { it.await().value }
        assertEquals(List(2) { PlexFixtures.ACCOUNT_TOKEN }, both)
    }
}
