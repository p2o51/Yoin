package com.gpo.yoin.desktop.spotify

import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking

/** PKCE sign-in, token refresh (coalesced, rotated, revoked), 401 retry and the 429 gate, against [FakeSpotifyServer]. */
class SpotifyAuthTest {
    private val server = FakeSpotifyServer()
    private val http = JdkSpotifyHttp()

    @AfterTest
    fun tearDown() = server.close()

    private fun followAuthorize(url: String): String {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        return c.getHeaderField("Location").also { c.disconnect() }
    }

    @Test
    fun should_matchRfc7636Vector_when_makingTheS256Challenge() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", SpotifyPkce.s256Challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val p = SpotifyPkce.generate()
        assertEquals(64, p.verifier.length)
        assertEquals(SpotifyPkce.s256Challenge(p.verifier), p.challenge)
    }

    @Test
    fun should_askAndroidsScopesAndRedirect_when_buildingTheAuthorizeUrl() {
        val url = SpotifyAuthService(http, "https://accounts.example").authorizeUrl("my-client", "chal", "st8")
        val q = URI(url).rawQuery.split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        assertEquals("code", q["response_type"])
        assertEquals("my-client", q["client_id"])
        assertEquals("yoin://auth/spotify/callback", q["redirect_uri"])
        assertEquals("S256", q["code_challenge_method"])
        assertEquals("st8", q["state"])
        assertTrue(q["scope"]!!.split(' ').containsAll(listOf("user-modify-playback-state", "user-read-playback-state", "user-library-modify")))
    }

    @Test
    fun should_readCodeOrError_when_parsingTheCallback() {
        assertEquals(SpotifyCallback.Code("abc", "s1"), SpotifyCallback.parse("yoin://auth/spotify/callback?code=abc&state=s1"))
        assertEquals(SpotifyCallback.Error("access_denied", "s1"), SpotifyCallback.parse("yoin://auth/spotify/callback?error=access_denied&state=s1"))
        assertEquals(null, SpotifyCallback.parse("yoin://auth/other?code=1"))
        assertEquals(null, SpotifyCallback.parse("https://example.com/spotify/callback?code=1"))
    }

    @Test
    fun should_signInWithPkce_when_theCallbackComesBack() = runBlocking {
        lateinit var signIn: SpotifySignIn
        signIn = SpotifySignIn(http, openUrl = { url -> Thread { signIn.handleCallback(followAuthorize(url)) }.start() }, authBase = server.base, apiBase = server.base, loopback = false)
        val r = signIn.signIn("client-123")
        assertIs<SpotifySignIn.Result.Success>(r)
        assertEquals("user1", r.me.id)
        assertEquals("premium", r.me.product)
        assertEquals("rt-1", r.tokens.refreshToken)
        assertEquals("client-123", r.tokens.clientId)
        assertTrue(r.tokens.scopes.contains("user-read-playback-state"))
    }

    @Test
    fun should_refuse_when_theStateDoesNotMatch() = runBlocking {
        lateinit var signIn: SpotifySignIn
        signIn = SpotifySignIn(http, openUrl = { url ->
            Thread { signIn.handleCallback(followAuthorize(url).replace(Regex("state=[^&]+"), "state=forged")) }.start()
        }, authBase = server.base, apiBase = server.base, loopback = false)
        val r = signIn.signIn("client-123")
        assertIs<SpotifySignIn.Result.Failed>(r)
        assertTrue(r.message.contains("state"))
    }

    @Test
    fun should_beCancelled_when_theUserDeclines() = runBlocking {
        lateinit var signIn: SpotifySignIn
        signIn = SpotifySignIn(http, openUrl = { Thread { signIn.handleCallback("yoin://auth/spotify/callback?error=access_denied&state=x") }.start() }, authBase = server.base, apiBase = server.base, loopback = false)
        assertEquals(SpotifySignIn.Result.Cancelled, signIn.signIn("client-123"))
    }

    @Test
    fun should_useTheRegisteredLoopbackRedirect_onEveryOs() {
        assertEquals("http://127.0.0.1:${SpotifyAuthConfig.LOOPBACK_PORT}/callback", SpotifyAuthConfig.LOOPBACK_REDIRECT_URI)
        // YOI-95: the Mac too (yoin:// went to an old iPad build of Yoin); the URL scheme only on request.
        assertTrue(SpotifyAuthConfig.usesLoopback)
        assertEquals(SpotifyAuthConfig.LOOPBACK_REDIRECT_URI, SpotifyAuthConfig.redirectUri, "Settings shows the URI this OS signs in with")
        if (com.gpo.yoin.desktop.DesktopOs.isMac) {
            System.setProperty("yoin.spotify.urlScheme", "1")
            try {
                assertEquals(SpotifyAuthConfig.REDIRECT_URI, SpotifyAuthConfig.redirectUri)
            } finally {
                System.clearProperty("yoin.spotify.urlScheme")
            }
        }
        val url = SpotifyAuthService(http, "https://accounts.example").authorizeUrl("c", "chal", "st8", redirectUri = SpotifyAuthConfig.LOOPBACK_REDIRECT_URI)
        assertTrue("redirect_uri=http%3A%2F%2F127.0.0.1%3A${SpotifyAuthConfig.LOOPBACK_PORT}%2Fcallback" in url, url)
    }

    @Test
    fun should_signInThroughTheLoopbackListener_when_offTheMac() = runBlocking {
        val urls = mutableListOf<String>()
        val signIn = SpotifySignIn(http, openUrl = { url ->
            urls += url
            Thread {
                val redirect = followAuthorize(url)
                assertTrue(com.gpo.yoin.desktop.auth.LoopbackRedirect.isLoopback(redirect), redirect)
                com.gpo.yoin.desktop.auth.LoopbackRedirect.deliver(redirect)
            }.start()
        }, authBase = server.base, apiBase = server.base, loopback = true, loopbackPort = 0)
        val r = signIn.signIn("client-123")
        assertIs<SpotifySignIn.Result.Success>(r)
        assertEquals("user1", r.me.id)
        val redirect = java.net.URLDecoder.decode(Regex("redirect_uri=([^&]+)").find(urls.single())!!.groupValues[1], Charsets.UTF_8)
        assertTrue(Regex("http://127\\.0\\.0\\.1:\\d+/callback").matches(redirect), redirect)
        assertEquals(redirect, server.lastTokenRedirect, "the token request names the same redirect")
    }

    @Test
    fun should_useAnotherPort_when_theRegisteredOneIsTaken() = runBlocking {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { taken ->
            val urls = mutableListOf<String>()
            val signIn = SpotifySignIn(http, openUrl = { url ->
                urls += url
                Thread { com.gpo.yoin.desktop.auth.LoopbackRedirect.deliver(followAuthorize(url)) }.start()
            }, authBase = server.base, apiBase = server.base, loopback = true, loopbackPort = taken.localPort)
            assertIs<SpotifySignIn.Result.Success>(signIn.signIn("client-123"))
            assertTrue(":${taken.localPort}" !in java.net.URLDecoder.decode(urls.single(), Charsets.UTF_8))
        }
    }

    private fun transport(tokens: SpotifyTokens, now: () -> Long = System::currentTimeMillis, onTokens: (SpotifyTokens) -> Unit = {}, onRevoked: () -> Unit = {}) =
        SpotifyTransport(http, SpotifyAuthService(http, server.base), tokens, { onTokens(it) }, { onRevoked() }, now)

    private fun tokens(access: String = "at-1", expiresAt: Long = System.currentTimeMillis() + 3_600_000) =
        SpotifyTokens(access, "rt-1", expiresAt, SpotifyAuthConfig.SCOPES, "client-123")

    @Test
    fun should_refreshOnceForConcurrentCalls_when_theTokenHasExpired() = runBlocking {
        val saved = mutableListOf<SpotifyTokens>()
        val t = transport(tokens(expiresAt = 0), onTokens = { synchronized(saved) { saved += it } })
        val api = SpotifyApi(t, server.base)
        listOf(async { api.me() }, async { api.me() }, async { api.me() }).awaitAll()
        assertEquals(1, server.refreshes.get())
        assertEquals(1, saved.size)
        // Spotify rotated the refresh token: the new one is what's kept.
        assertEquals(server.refreshToken, saved.single().refreshToken)
        assertEquals(server.accessToken, t.tokens.accessToken)
    }

    @Test
    fun should_refreshAndRetryOnce_when_spotifyAnswers401() = runBlocking {
        val t = transport(tokens(access = "stale"))
        assertEquals("user1", SpotifyApi(t, server.base).me().id)
        assertEquals(1, server.refreshes.get())
        assertEquals(2, server.calls("me").size)
    }

    @Test
    fun should_flagTheAccount_when_theRefreshTokenIsRevoked() = runBlocking {
        server.revoked = true
        var revoked = false
        val t = transport(tokens(expiresAt = 0), onRevoked = { revoked = true })
        val e = assertFailsWith<SpotifyAuthException> { SpotifyApi(t, server.base).me() }
        assertTrue(e.isRefreshTokenRevoked)
        assertTrue(revoked)
    }

    @Test
    fun should_holdRequestsForRetryAfter_when_rateLimited() = runBlocking {
        var clock = 1_000_000L
        val t = transport(tokens(expiresAt = Long.MAX_VALUE), now = { clock })
        val api = SpotifyApi(t, server.base)
        server.retryAfterSeconds = 7
        server.rateLimitNext.set(1)
        val e = assertFailsWith<SpotifyRateLimitException> { api.me() }
        assertEquals(7_000, e.retryAfterMs)
        val sent = server.requests.size
        // Within Retry-After nothing goes out.
        clock += 6_000
        assertFailsWith<SpotifyRateLimitException> { api.me() }
        assertEquals(sent, server.requests.size)
        clock += 1_001
        assertEquals("user1", api.me().id)
    }

    @Test
    fun should_keepSpotifysReason_when_aPlayerCommandIsRefused() = runBlocking {
        server.premium = false
        val api = SpotifyApi(transport(tokens()), server.base)
        val e = assertFailsWith<SpotifyApiException> { api.pause("dev-mac") }
        assertTrue(e.isPremiumRequired)
        assertEquals("PUT /v1/me/player/pause", e.endpoint)
    }
}
