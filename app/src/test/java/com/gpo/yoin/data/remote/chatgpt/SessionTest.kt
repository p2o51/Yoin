package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionTest {
    private val fake = FakeOpenAi()
    private val app = Fixture(fake)

    @Before
    fun signIn() = runBlocking {
        app.signIn()
        fake.requests.clear()
    }

    @After
    fun close() = fake.close()

    private fun refreshes() = fake.requests.count { it.first == "/token" }

    @Test
    fun `refresh saves the rotated token with everything else and survives a restart`() = runBlocking {
        app.refresh()
        assertEquals(
            setOf("grant_type", "client_id", "refresh_token", "resource"),
            fake.requests.single { it.first == "/token" }.second.keys
        )
        val again = app.reopened()
        again.session.load()
        assertEquals(fake.validRefresh, again.session.account.value!!.tokens!!.refresh)
        assertEquals(fake.validAccess, again.session.account.value!!.tokens!!.access)
        again.refresh()
        assertEquals(2, refreshes())
    }

    @Test
    fun `two refreshes at once spend one refresh token`() = runBlocking {
        val refused = fake.validAccess
        listOf(
            async(Dispatchers.IO) { app.session.accessToken(rejected = refused) },
            async(Dispatchers.IO) { app.session.accessToken(rejected = refused) }
        ).awaitAll()
        assertEquals(1, refreshes())
        // The same for requests that find the token about to end.
        app.clock = 58 * 60_000L
        List(8) { async(Dispatchers.IO) { app.session.accessToken() } }.awaitAll()
        assertEquals(2, refreshes())
    }

    @Test
    fun `refreshes before the end, not earlier`() = runBlocking {
        app.session.accessToken()
        assertEquals(0, refreshes())
        app.clock = 56 * 60_000L
        val token = app.session.accessToken()
        assertEquals(fake.validAccess, token)
        assertEquals(1, refreshes())
    }

    @Test
    fun `a refused refresh asks for a new sign-in and doesn't loop`() = runBlocking {
        fake.refreshFailure = FakeOpenAi.json("""{"error":"invalid_grant"}""", 400)
        app.clock = 2 * 3_600_000L
        repeat(3) {
            val e = runCatching { app.ask() }.exceptionOrNull() as SiwcException
            assertTrue(e.loginRequired)
            assertTrue(ChatGptProblem.of(e) in setOf(ChatGptProblem.LoginEnded, ChatGptProblem.NotSignedIn))
        }
        assertEquals(1, refreshes())
        val again = app.reopened()
        again.session.load()
        assertNull(again.session.account.value!!.tokens)
        assertEquals(FakeOpenAi.CLIENT, again.session.account.value!!.clientId)
    }

    @Test
    fun `a refresh that meets a server error or a dead line keeps the login`() = runBlocking {
        fake.refreshFailure = FakeOpenAi.json("oops", 503)
        assertEquals("token_endpoint_error", codeOf { app.refresh() })
        // Still valid for a few minutes: used instead of failing.
        app.clock = 57 * 60_000L
        assertEquals(fake.validAccess, app.session.accessToken())
        fake.refreshFailure = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
        assertEquals("network_io", codeOf { app.refresh() })
        // Each of the three went out once: nothing was resent behind our back.
        assertEquals(3, refreshes())
        fake.refreshFailure = null
        val token = app.refresh()
        assertEquals(fake.validAccess, token)
    }

    @Test
    fun `a 401 is answered by one refresh and one more try`() = runBlocking {
        fake.validAccess = "revoked on the server"
        assertEquals("你好", app.ask())
        assertEquals(1, refreshes())

        fake.api = { FakeOpenAi.json("""{"detail":"SECRET_MESSAGE"}""", 401) }
        fake.requests.clear()
        val e = runCatching { app.ask() }.exceptionOrNull() as SiwcException
        assertEquals(401, e.http)
        assertEquals(1, refreshes())
        assertEquals(2, fake.requests.count { it.first == "/v1/responses" })
        // Still signed in: a 401 alone doesn't prove the login is gone.
        assertTrue(app.session.account.value!!.tokens != null)
    }

    @Test
    fun `the request is the documented one`() = runBlocking {
        fake.bodies.clear()
        app.responses.ask(ChatGptRequest("gpt-6.2-sol", "你\"好"))
        assertEquals(
            """{"model":"gpt-6.2-sol","input":[{"role":"user","content":"你\"好"}],"store":false,"stream":true}""",
            fake.bodies.single()
        )
    }

    @Test
    fun `web search and hard thinking are the only extras`() = runBlocking {
        fake.bodies.clear()
        app.responses.ask(ChatGptRequest("m", "q", webSearch = true, thinkHard = true))
        assertEquals(
            """{"model":"m","input":[{"role":"user","content":"q"}],"tools":[{"type":"web_search"}],""" +
                """"reasoning":{"effort":"high"},"store":false,"stream":true}""",
            fake.bodies.single()
        )
    }

    @Test
    fun `the refused field is known, the server's words are not`() = runBlocking {
        val code = "subscription_sharing_unsupported_capability"
        fake.api = { FakeOpenAi.json("""{"error":{"code":"$code","param":"tools[0].type","message":"SECRET"}}""", 400) }
        val e = runCatching { app.ask() }.exceptionOrNull() as SiwcException
        assertEquals("tools[0].type", e.param)
        assertEquals("$code HTTP 400 request req_test", e.message)
    }

    @Test
    fun `usage limit before and inside the stream`() = runBlocking {
        val limit = "subscription_sharing_usage_limit_exceeded"
        fake.api = { FakeOpenAi.json("""{"error":{"code":"$limit"}}""", 429) }
        val e = runCatching { app.ask() }.exceptionOrNull() as SiwcException
        assertEquals(limit, e.code)
        assertEquals("$limit HTTP 429 request req_test", e.message)
        fake.api = {
            FakeOpenAi.sse(
                FakeOpenAi.delta("一半"),
                """{"type":"response.failed","response":{"error":{"code":"$limit","message":"SECRET_MESSAGE"}}}"""
            )
        }
        assertEquals(limit, codeOf { app.ask() })
        assertEquals(0, refreshes())
        assertEquals(2, fake.requests.count { it.first == "/v1/responses" })
    }

    @Test
    fun `a stream that stops early is not an answer`() = runBlocking {
        fake.api = { FakeOpenAi.sse(FakeOpenAi.delta("没说完")) }
        assertEquals("stream_interrupted", codeOf { app.ask() })
        fake.api = { FakeOpenAi.cut(FakeOpenAi.sse(FakeOpenAi.delta("没".repeat(20_000)), FakeOpenAi.COMPLETED)) }
        assertEquals("stream_interrupted", codeOf { app.ask() })
        fake.api = {
            FakeOpenAi.sse("""{"type":"response.incomplete","response":{"incomplete_details":{"reason":"content_filter"}}}""")
        }
        assertEquals("incomplete_content_filter", codeOf { app.ask() })
        fake.api = { FakeOpenAi.sse("""{"type":"error","code":"server_error"}""") }
        assertEquals("server_error", codeOf { app.ask() })
    }

    @Test
    fun `models are the listed ones in the server's order`() = runBlocking {
        fake.api = {
            FakeOpenAi.json(
                """{"models":[{"slug":"b","display_name":"B","visibility":"list"},""" +
                    """{"slug":"x","display_name":"X","visibility":"hide"},{"slug":"a","visibility":"list"}]}"""
            )
        }
        assertEquals(listOf("b" to "B", "a" to "a"), app.responses.models().map { it.slug to it.name })
    }

    @Test
    fun `sign-out revokes, retries a 503, deletes, keeps the registration`() = runBlocking {
        val refresh = fake.validRefresh
        fake.revokeStatuses += listOf(503, 200)
        assertTrue(app.session.signOut())
        val revocations = fake.requests.filter { it.first == "/revoke" }
        assertEquals(2, revocations.size)
        assertEquals(
            mapOf("token" to refresh, "token_type_hint" to "refresh_token", "client_id" to FakeOpenAi.CLIENT),
            revocations.last().second
        )
        val saved = app.reopened().also { it.session.load() }.session.account.value!!
        assertNull(saved.tokens)
        assertNull(saved.idToken)
        assertEquals(FakeOpenAi.CLIENT, saved.clientId)
    }

    @Test
    fun `sign-out that nobody confirms still deletes`() = runBlocking {
        fake.revokeStatuses += listOf(500, 500, 500)
        assertFalse(app.session.signOut())
        assertNull(app.reopened().also { it.session.load() }.session.account.value!!.tokens)
    }

    @Test
    fun `a file that can't be read is reported, then replaced`() = runBlocking {
        app.file.writeBytes(byteArrayOf(1, 2, 3))
        val again = app.reopened()
        assertEquals("storage_unreadable", codeOf { again.session.load() })
        again.signIn()
        app.reopened().session.load()
    }

    @Test
    fun `no secret in the file's plain bytes, the log or an error`() = runBlocking {
        fake.api = { FakeOpenAi.json("""{"error":{"code":"${fake.validAccess} alex@example.com"}}""", 400) }
        val errors = mutableListOf<String>()
        runCatching { app.ask() }.onFailure { errors += it.stackTraceToString() }
        fake.api = { FakeOpenAi.json("""{"models": REFRESH_SECRET""") }
        runCatching { app.responses.models() }.onFailure { errors += it.stackTraceToString() }
        fake.refreshFailure = FakeOpenAi.json("""{"access_token":"ACCESS_SECRET", broken""")
        runCatching { app.refresh() }.onFailure { errors += it.stackTraceToString() }
        assertEquals(3, errors.size)
        fake.refreshFailure = null
        app.session.signOut()
        val everything = errors + app.log + app.session.account.value.toString() + app.file.readText(Charsets.ISO_8859_1)
        for (line in everything) {
            assertFalse(line, line.contains("SECRET") || line.contains("@example.com"))
        }
    }
}
