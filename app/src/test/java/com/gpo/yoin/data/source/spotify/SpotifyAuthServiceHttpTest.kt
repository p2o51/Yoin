package com.gpo.yoin.data.source.spotify

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SpotifyAuthServiceHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var service: SpotifyAuthService

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = OkHttpClient()
        service = SpotifyAuthService(
            httpClient = client,
            authBaseUrl = server.url("/"),
            apiBaseUrl = server.url("/"),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    @Test
    fun should_postAuthorizationCodeFormAndParseTokens_when_exchangingCode() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "access_token": "acc-123",
                      "token_type": "Bearer",
                      "expires_in": 3600,
                      "refresh_token": "ref-456",
                      "scope": "user-read-private user-library-read"
                    }
                    """.trimIndent(),
                ),
        )

        val token = service.exchangeCode(
            code = "auth-code",
            verifier = "pkce-verifier",
            clientId = "client-xyz",
            redirectUri = "yoin://auth/spotify/callback",
        )

        assertEquals("acc-123", token.accessToken)
        assertEquals("Bearer", token.tokenType)
        assertEquals(3600L, token.expiresInSec)
        assertEquals("ref-456", token.refreshToken)
        assertEquals("user-read-private user-library-read", token.scope)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/token", recorded.path)
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("grant_type=authorization_code"))
        assertTrue(body.contains("code=auth-code"))
        assertTrue(body.contains("client_id=client-xyz"))
        assertTrue(body.contains("code_verifier=pkce-verifier"))
        assertTrue(body.contains("redirect_uri=yoin%3A%2F%2Fauth%2Fspotify%2Fcallback"))
    }

    @Test
    fun should_postRefreshTokenFormAndAllowMissingOptionalFields_when_refreshingToken() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"acc-new","expires_in":1800}"""),
        )

        val token = service.refreshToken(refreshToken = "ref-old", clientId = "client-xyz")

        assertEquals("acc-new", token.accessToken)
        assertEquals("Bearer", token.tokenType)
        assertEquals(1800L, token.expiresInSec)
        assertNull(token.refreshToken)
        assertNull(token.scope)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/token", recorded.path)
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("grant_type=refresh_token"))
        assertTrue(body.contains("refresh_token=ref-old"))
        assertTrue(body.contains("client_id=client-xyz"))
    }

    @Test
    fun should_parseInvalidGrantAsRevokedRefreshToken_when_tokenEndpointReturnsOAuthError() {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"error":"invalid_grant","error_description":"Refresh token revoked"}"""),
        )

        try {
            service.refreshToken(refreshToken = "dead-ref", clientId = "client-xyz")
            fail("Expected SpotifyAuthException")
        } catch (error: SpotifyAuthException) {
            assertEquals(400, error.code)
            assertEquals("invalid_grant", error.oauthError)
            assertTrue(error.isRefreshTokenRevoked)
            assertEquals("Refresh token revoked", error.message)
        }

        // When error_description is absent, message falls back to oauth error code.
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"error":"invalid_grant"}"""),
        )
        try {
            service.refreshToken(refreshToken = "dead-ref-2", clientId = "client-xyz")
            fail("Expected SpotifyAuthException")
        } catch (error: SpotifyAuthException) {
            assertTrue(error.isRefreshTokenRevoked)
            assertEquals("invalid_grant", error.message)
        }
    }

    @Test
    fun should_fallBackGracefullyOnNonJson5xx_when_tokenEndpointFailsWithHtml() {
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setBody("<html><body>Service Unavailable</body></html>"),
        )

        try {
            service.refreshToken(refreshToken = "ref-1", clientId = "client-xyz")
            fail("Expected SpotifyAuthException")
        } catch (error: SpotifyAuthException) {
            assertEquals(503, error.code)
            assertNull(error.oauthError)
            assertFalse(error.isRefreshTokenRevoked)
            assertTrue(error.message.orEmpty().contains("503"))
        }
    }

    @Test
    fun should_sendBearerHeaderParseProfileAndThrowOnFailure_when_fetchingMe() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "u-51",
                      "display_name": "Mika",
                      "email": "mika@example.com",
                      "images": [
                        {"url": "https://i.scdn.co/64.jpg", "width": 64, "height": 64},
                        {"url": "https://i.scdn.co/640.jpg", "width": 640, "height": 640},
                        {"url": "https://i.scdn.co/300.jpg", "width": 300, "height": 300}
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val me = service.fetchMe(accessToken = "tok-abc")
        assertEquals("u-51", me.id)
        assertEquals("Mika", me.displayName)
        assertEquals("mika@example.com", me.email)
        assertEquals("https://i.scdn.co/300.jpg", me.avatarUrl)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/v1/me", recorded.path)
        assertEquals("Bearer tok-abc", recorded.getHeader("Authorization"))

        // Non-2xx surfaces SpotifyAuthException with HTTP status code.
        server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
        try {
            service.fetchMe(accessToken = "expired")
            fail("Expected SpotifyAuthException on 401")
        } catch (error: SpotifyAuthException) {
            assertEquals(401, error.code)
            assertFalse(error.isRefreshTokenRevoked)
        }
    }

    @Test
    fun should_selectSmallestSharpAvatarOrFallbackToLargest_when_evaluatingSpotifyMeAvatarUrl() {
        val sharpPick = SpotifyMe(
            id = "u1",
            images = listOf(
                SpotifyImageObject("https://i.scdn.co/64.jpg", width = 64),
                SpotifyImageObject("https://i.scdn.co/120.jpg", width = 120),
                SpotifyImageObject("https://i.scdn.co/300.jpg", width = 300),
            ),
        )
        assertEquals("https://i.scdn.co/120.jpg", sharpPick.avatarUrl)

        val tinyOnly = SpotifyMe(
            id = "u2",
            images = listOf(
                SpotifyImageObject("https://i.scdn.co/32.jpg", width = 32),
                SpotifyImageObject("https://i.scdn.co/64.jpg", width = 64),
            ),
        )
        assertEquals("https://i.scdn.co/64.jpg", tinyOnly.avatarUrl)

        val unknownWidth = SpotifyMe(
            id = "u3",
            images = listOf(SpotifyImageObject("https://i.scdn.co/unknown.jpg", width = null)),
        )
        assertEquals("https://i.scdn.co/unknown.jpg", unknownWidth.avatarUrl)

        val empty = SpotifyMe(id = "u4", images = emptyList())
        assertNull(empty.avatarUrl)
    }
}
