package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator

suspend fun codeOf(block: suspend () -> Unit): String {
    try {
        block()
    } catch (e: SiwcException) {
        return e.code
    }
    fail("expected a failure")
    return ""
}

class SignInTest {
    private val fake = FakeOpenAi()
    private val app = Fixture(fake)

    @After
    fun close() = fake.close()

    private fun tokenCalls() = fake.requests.count { it.first == "/token" }

    @Test
    fun `the challenge is RFC 7636's example`() = assertEquals(
        "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
        SignInAttempt.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
    )

    @Test
    fun `first sign-in sends what the docs list and saves the issued client`() = runBlocking {
        var url = ""
        val browser = fake.browser()
        app.session.signIn(openBrowser = { url = it; browser(it) }, page = { "ok" })

        val sent = url.toHttpUrl()
        assertEquals(
            setOf(
                "client_id", "agent_name_hint", "ext_agent_host_id", "response_type", "redirect_uri", "scope",
                "resource", "state", "nonce", "code_challenge_method", "code_challenge"
            ),
            sent.queryParameterNames
        )
        assertEquals("dynamic_agent_client", sent.queryParameter("client_id"))
        assertEquals("S256", sent.queryParameter("code_challenge_method"))
        assertEquals("https://api.openai.com/v1", sent.queryParameter("resource"))
        assertEquals(
            "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct",
            sent.queryParameter("scope")
        )
        assertEquals("http://127.0.0.1:${app.config.loopbackPort}/auth/callback", sent.queryParameter("redirect_uri"))
        assertTrue(sent.queryParameter("ext_agent_host_id")!!.matches(Regex("urn:uuid:[0-9a-f-]{14}4[0-9a-f-]{21}")))

        val account = app.session.account.value!!
        assertEquals(FakeOpenAi.CLIENT, account.clientId)
        assertTrue(account.tokens!!.planEnabled)
        // Closed afterwards: the port is free again.
        FakeOpenAi.awaitPortFree(app.config.loopbackPort)
    }

    @Test
    fun `a returning sign-in reuses client and host id and hints at the account`() = runBlocking {
        app.signIn()
        val idToken = app.session.account.value!!.idToken
        var first = ""
        var url = ""
        val again = app.reopened()
        again.session.load()
        val browser = fake.browser { it.remove("client_id") }
        again.session.signIn(openBrowser = { url = it; browser(it) }, page = { "ok" })
        val sent = url.toHttpUrl()
        first = java.io.File(app.directory, "host_id").readText()
        assertEquals(FakeOpenAi.CLIENT, sent.queryParameter("client_id"))
        assertEquals(first, sent.queryParameter("ext_agent_host_id"))
        assertEquals(idToken, sent.queryParameter("id_token_hint"))
        assertNull(sent.queryParameter("agent_name_hint"))
        assertNull(sent.queryParameter("prompt"))
    }

    @Test
    fun `another account on the same registration is refused and its tokens revoked`() = runBlocking {
        app.signIn()
        app.session.signOut()
        fake.requests.clear()
        fake.subject = "SUBJECT_SECRET_2"
        assertEquals("account_mismatch", codeOf { app.signIn() })
        assertNull(app.session.account.value!!.tokens)
        assertEquals(1, fake.requests.count { it.first == "/revoke" })
    }

    @Test
    fun `switching accounts registers anew and only then drops the old login`() = runBlocking {
        app.signIn()
        val old = fake.validRefresh
        fake.requests.clear()
        fake.subject = "SUBJECT_SECRET_2"
        // The new account isn't through yet: whatever goes wrong, the old one stays.
        assertEquals("access_denied", codeOf { app.signIn(anotherAccount = true) { it["error"] = "access_denied" } })
        assertEquals(old, app.session.account.value!!.tokens!!.refresh)

        var url = ""
        val browser = fake.browser()
        assertTrue(app.session.signIn(anotherAccount = true, openBrowser = { url = it; browser(it) }, page = { "ok" }))
        assertEquals("dynamic_agent_client", url.toHttpUrl().queryParameter("client_id"))
        assertNull(url.toHttpUrl().queryParameter("id_token_hint"))
        assertEquals("SUBJECT_SECRET_2", app.session.account.value!!.subject)
    }

    @Test
    fun `the address comes from the verified token`() = runBlocking {
        app.signIn()
        assertEquals(FakeOpenAi.EMAIL, app.session.account.value!!.email)
        app.session.signOut()
        assertNull(app.session.account.value!!.email)
    }

    @Test
    fun `state mismatch exchanges nothing`() = runBlocking {
        assertEquals("state_mismatch", codeOf { app.signIn { it["state"] = "other" } })
        assertEquals("state_mismatch", codeOf { app.signIn { it.remove("state") } })
        assertEquals(0, tokenCalls())
        assertNull(app.session.account.value)
    }

    @Test
    fun `denied, foreign issuer, missing or foreign client id`() = runBlocking {
        assertEquals("access_denied", codeOf { app.signIn { it.remove("code"); it["error"] = "access_denied" } })
        assertEquals("issuer_mismatch", codeOf { app.signIn { it["iss"] = "https://evil.example" } })
        assertEquals("registration_incomplete", codeOf { app.signIn { it.remove("client_id") } })
        assertEquals("registration_incomplete", codeOf { app.signIn { it["client_id"] = SiwcConfig.DYNAMIC_CLIENT } })
        assertEquals(0, tokenCalls())
        app.signIn()
        assertEquals("client_id_mismatch", codeOf { app.signIn { it["client_id"] = "oaiapp_other" } })
        assertEquals(1, tokenCalls())
    }

    @Test
    fun `a busy port moves the callback to another one`() = runBlocking {
        ServerSocket(app.config.loopbackPort, 1, InetAddress.getByName("127.0.0.1")).use { app.signIn() }
        assertNotEquals(app.config.loopbackPort, fake.redirectUri.toHttpUrl().port)
        assertEquals("/auth/callback", fake.redirectUri.toHttpUrl().encodedPath)
        assertTrue(app.session.account.value!!.tokens != null)
    }

    @Test
    fun `nobody comes back - the time limit closes the port`() = runBlocking {
        app.config = app.config.copy(signInTimeoutMs = 300)
        assertEquals("sign_in_timeout", codeOf { app.session.signIn(openBrowser = {}, page = { "" }) })
        FakeOpenAi.awaitPortFree(app.config.loopbackPort)
    }

    @Test
    fun `a failed exchange keeps the issued client id for the next try`() = runBlocking {
        assertEquals("invalid_grant", codeOf { app.signIn { it["code"] = "stale" } })
        val again = app.reopened()
        again.session.load()
        assertEquals(FakeOpenAi.CLIENT, again.session.account.value!!.clientId)
        assertNull(again.session.account.value!!.tokens)
        again.signIn()
        assertTrue(again.session.account.value!!.tokens != null)
    }

    @Test
    fun `ID tokens that don't hold up`() = runBlocking {
        val cases: Map<String, (MutableMap<String, String>) -> Unit> = mapOf(
            "id_token_issuer" to { it["iss"] = "\"https://evil.example\"" },
            "id_token_audience" to { it["aud"] = "\"oaiapp_other\"" },
            "id_token_expiry" to { it["exp"] = "1000" },
            "id_token_nonce" to { it["nonce"] = "\"old\"" },
            "id_token_subject" to { it.remove("sub") }
        )
        for ((code, change) in cases) {
            fake.idTokenClaims = change
            assertEquals(code, codeOf { app.signIn() })
            assertNull(app.session.account.value!!.tokens)
        }
        fake.idTokenClaims = {}
        fake.signWith = KeyPairGenerator.getInstance("RSA").run { initialize(2048); generateKeyPair() }
        assertEquals("id_token_signature", codeOf { app.signIn() })
    }

    @Test
    fun `sign-in without the plan permission stays signed in and asks nothing`() = runBlocking {
        fake.scope = "openid profile email"
        app.signIn()
        assertFalse(app.session.account.value!!.tokens!!.planEnabled)
        assertEquals("plan_not_enabled", codeOf { app.ask() })
        assertEquals(0, fake.requests.count { it.first.startsWith("/v1") })
    }

    @Test
    fun `a second sign-in at the same time is turned away`() = runBlocking {
        val first = async(Dispatchers.IO) { codeOf { app.session.signIn(openBrowser = {}, page = { "" }) } }
        while (app.log.none { "browser open" in it }) kotlinx.coroutines.delay(5)
        assertEquals("sign_in_in_progress", codeOf { app.signIn() })
        first.cancel()
    }

    @Test
    fun `the listener ignores strays and silent connections and answers one callback`() = runBlocking {
        val server = LoopbackServer.open(app.config.loopbackPort)
        val callback = async(Dispatchers.IO) { server.await { "page" } }
        val base = "http://127.0.0.1:${server.port}"
        Socket("127.0.0.1", server.port).use {
            assertEquals(404, FakeOpenAi.get("$base/favicon.ico").first)
            // A foreign name pointed at 127.0.0.1.
            Socket("127.0.0.1", server.port).use { foreign ->
                foreign.getOutputStream().write("GET /auth/callback?code=x HTTP/1.1\r\nHost: evil.example\r\n\r\n".toByteArray())
                assertTrue(foreign.getInputStream().readBytes().decodeToString().startsWith("HTTP/1.1 400"))
            }
            assertEquals(200 to "page", FakeOpenAi.get("$base/auth/callback?state=a%20b&code=c"))
        }
        assertEquals(mapOf("state" to "a b", "code" to "c"), callback.await())
        // Refused, or turned away by the accept that was still waiting when the listener closed.
        val again = runCatching { FakeOpenAi.get("$base/auth/callback?code=again").first }.getOrNull()
        assertTrue("answered $again", again == null || again == 410)
    }

    @Test
    fun `the listener can't be reached through the network address`() {
        val outside = NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }.firstOrNull { it is java.net.Inet4Address }
        org.junit.Assume.assumeTrue(outside != null)
        LoopbackServer.open(0).use { server ->
            assertTrue(runCatching { Socket().connect(java.net.InetSocketAddress(outside, server.port), 1000) }.isFailure)
        }
    }

    @Test
    fun `a parameter sent twice is malformed`() = assertNull(LoopbackServer.parseQuery("state=a&state=b"))
}
