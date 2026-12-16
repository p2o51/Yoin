package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.auth.LoopbackRedirect
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.shared.sync.SyncTransportException
import java.net.URI
import java.net.URLDecoder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test

class GoogleAuthTest {
    private val google = FakeGoogleServer()
    private val oauth = GoogleOAuthClient(tokenUrl = "${google.base}/token", authorizeBase = "${google.base}/authorize")

    @After
    fun tearDown() = google.close()

    /** Signs in the way the browser and macOS would: follow the authorize URL, hand the redirect back. */
    private fun browserFor(signIn: () -> GoogleSignIn, rewrite: (String) -> String = { it }): (String) -> Unit = { url ->
        Thread { signIn().handleCallback(rewrite(FakeGoogleServer.follow(url))) }.start()
    }

    @Test
    fun should_askForDriveAppDataOnlyWithPkce_when_buildingTheAuthorizeUrl() {
        val url = URI(oauth.authorizeUrl("challenge-123", "state-xyz"))
        val q = url.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        assertEquals(GoogleAuthConfig.CLIENT_ID, q["client_id"])
        assertEquals("com.googleusercontent.apps.747031130557-jc008vcot35888b7aj057fptkhd8lnkt:/oauthredirect", q["redirect_uri"])
        assertEquals("https://www.googleapis.com/auth/drive.appdata", q["scope"])
        assertEquals("S256", q["code_challenge_method"])
        assertEquals("challenge-123", q["code_challenge"])
        assertEquals("state-xyz", q["state"])
        assertEquals("code", q["response_type"])
        assertFalse("client_secret" in q)
    }

    @Test
    fun should_parseOnlyGooglesRedirect_when_aUrlArrives() {
        val code = GoogleCallback.parse("${GoogleAuthConfig.REDIRECT_URI}?state=s1&code=4%2F0Abc&scope=x")
        assertEquals(GoogleCallback.Code("4/0Abc", "s1"), code)
        assertEquals(GoogleCallback.Error("access_denied", "s2"), GoogleCallback.parse("${GoogleAuthConfig.REDIRECT_URI}?error=access_denied&state=s2"))
        assertNull(GoogleCallback.parse("yoin://auth/spotify/callback?code=a&state=b"))
        assertNull(GoogleCallback.parse("https://example.com/oauthredirect?code=a"))
    }

    @Test
    fun should_signInAndKeepOnlyTheRefreshToken_when_theBrowserComesBack(): Unit = runBlocking {
        val secrets = InMemorySecretStore()
        lateinit var signIn: GoogleSignIn
        signIn = GoogleSignIn(oauth, browserFor({ signIn }), loopback = false)
        val r = signIn.signIn(timeoutMs = 10_000)
        assertIs<GoogleSignIn.Result.Success>(r)
        val tokens = GoogleTokens(secrets, oauth)
        assertTrue(tokens.signedIn(r.tokens))
        val kept = secrets.get(GoogleAuthConfig.SECRET_ACCOUNT)!!
        assertTrue("rt-1" in kept)
        assertFalse(r.tokens.accessToken in kept, "the access token stays in memory")
        assertEquals(r.tokens.accessToken, tokens.token(), "fresh access token used without a refresh")
        assertEquals(0, google.refreshes.get())
    }

    @Test
    fun should_fail_when_theStateDoesNotMatch(): Unit = runBlocking {
        lateinit var signIn: GoogleSignIn
        signIn = GoogleSignIn(oauth, browserFor({ signIn }) { it.replace(Regex("state=[^&]+"), "state=forged") }, loopback = false)
        val r = signIn.signIn(timeoutMs = 10_000)
        assertIs<GoogleSignIn.Result.Failed>(r)
    }

    @Test
    fun should_fail_when_driveAccessIsUnticked(): Unit = runBlocking {
        google.grantDrive = false
        lateinit var signIn: GoogleSignIn
        signIn = GoogleSignIn(oauth, browserFor({ signIn }), loopback = false)
        val r = signIn.signIn(timeoutMs = 10_000)
        assertEquals(GoogleSignIn.Result.Failed("Google didn't allow Drive access."), r)
    }

    @Test
    fun should_beCancelled_when_theUserCancelsOrDeclines(): Unit = runBlocking {
        val signIn = GoogleSignIn(oauth, {}, loopback = false)
        val pending = async { signIn.signIn(timeoutMs = 10_000) }
        while (!signIn.inProgress) delay(10)
        signIn.handleCallback("${GoogleAuthConfig.REDIRECT_URI}?error=access_denied&state=x")
        assertEquals(GoogleSignIn.Result.Cancelled, pending.await())
    }

    // ------------------------------------------------------------------ loopback (off the Mac)

    private fun desktopClient() = GoogleOAuthClient(
        tokenUrl = "${google.base}/token", authorizeBase = "${google.base}/authorize",
        clientId = "desktop-client.apps.googleusercontent.com", clientSecret = "desktop-secret",
    ).also {
        google.clientId = "desktop-client.apps.googleusercontent.com"
        google.clientSecret = "desktop-secret"
    }

    /** What the browser does off the Mac: follow Google's page to its 302 and GET the loopback listener. */
    private val loopbackBrowser: (String) -> Unit = { url ->
        Thread {
            val redirect = FakeGoogleServer.follow(url)
            assertTrue(LoopbackRedirect.isLoopback(redirect), redirect)
            LoopbackRedirect.deliver(redirect)
        }.start()
    }

    @Test
    fun should_redirectToTheLoopbackListener_when_signingInOffTheMac(): Unit = runBlocking {
        val oauth = desktopClient()
        lateinit var signIn: GoogleSignIn
        val urls = mutableListOf<String>()
        signIn = GoogleSignIn(oauth, { url -> urls += url; loopbackBrowser(url) }, loopback = true)
        val r = signIn.signIn(timeoutMs = 10_000)
        assertIs<GoogleSignIn.Result.Success>(r)
        val q = URI(urls.single()).rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        assertEquals("desktop-client.apps.googleusercontent.com", q["client_id"])
        assertTrue(Regex("http://127\\.0\\.0\\.1:\\d+/").matches(q["redirect_uri"]!!), q["redirect_uri"])
        assertEquals("S256", q["code_challenge_method"])
        assertFalse("client_secret" in q, "the secret never goes to the browser")
        // The listener is gone once the sign-in is over.
        val port = URI(q["redirect_uri"]!!).port
        assertFailsWith<java.io.IOException> { java.net.Socket("127.0.0.1", port).close() }
        // The refresh goes with the Desktop client's secret too.
        val tokens = GoogleTokens(InMemorySecretStore(), oauth)
        tokens.signedIn(r.tokens)
        tokens.invalidate(tokens.token())
        tokens.token()
        assertEquals(1, google.refreshes.get())
    }

    @Test
    fun should_fail_when_theLoopbackStateDoesNotMatch(): Unit = runBlocking {
        val oauth = desktopClient()
        val signIn = GoogleSignIn(oauth, { url ->
            Thread { LoopbackRedirect.deliver(FakeGoogleServer.follow(url).replace(Regex("state=[^&]+"), "state=forged")) }.start()
        }, loopback = true)
        assertEquals(GoogleSignIn.Result.Failed("Google sign-in didn't match (state). Try again."), signIn.signIn(timeoutMs = 10_000))
    }

    @Test
    fun should_beCancelled_when_theBrowserNeverComesBackToTheLoopback(): Unit = runBlocking {
        val signIn = GoogleSignIn(desktopClient(), {}, loopback = true)
        assertEquals(GoogleSignIn.Result.Cancelled, signIn.signIn(timeoutMs = 300))
        assertFalse(signIn.inProgress)
    }

    @Test
    fun should_sayItIsNotSetUp_when_noDesktopClientIsInTheBuild(): Unit = runBlocking {
        var opened = false
        val signIn = GoogleSignIn(GoogleOAuthClient(clientId = ""), { opened = true }, loopback = true)
        assertEquals(GoogleSignIn.Result.Failed(GoogleSignIn.NOT_SET_UP), signIn.signIn(timeoutMs = 1_000))
        assertFalse(opened, "no browser without a client")
    }

    @Test
    fun should_signInOnTheMacThroughLoopback_when_theBuildHasTheDesktopClient() {
        if (!com.gpo.yoin.desktop.DesktopOs.isMac) return
        // YOI-95: with the Desktop app client in the build, the loopback redirect (no URL scheme); else "Yoin Mac".
        System.setProperty("yoin.google.desktopClientId", "desktop-client.apps.googleusercontent.com")
        try {
            assertTrue(GoogleAuthConfig.usesLoopback)
            assertEquals("desktop-client.apps.googleusercontent.com", GoogleAuthConfig.defaultClient().clientId)
            System.setProperty("yoin.google.urlScheme", "1")
            assertFalse(GoogleAuthConfig.usesLoopback, "the URL scheme on request")
            assertEquals(GoogleAuthConfig.CLIENT_ID, GoogleAuthConfig.defaultClient().clientId)
        } finally {
            System.clearProperty("yoin.google.desktopClientId")
            System.clearProperty("yoin.google.urlScheme")
        }
        if (GoogleAuthConfig.desktopClientId.isBlank()) {
            assertFalse(GoogleAuthConfig.usesLoopback)
            assertEquals(GoogleAuthConfig.CLIENT_ID, GoogleAuthConfig.defaultClient().clientId)
        }
    }

    @Test
    fun should_refreshAMacTokenThroughItsOwnClient_afterSwitchingToTheDesktopClient(): Unit = runBlocking {
        val desktop = desktopClient()
        // A refresh token kept from "Yoin Mac" (before YOI-95 no client was recorded; on the Mac that means Yoin Mac).
        google.clientId = GoogleAuthConfig.CLIENT_ID
        google.clientSecret = null
        val secrets = InMemorySecretStore()
        val recorded = if (com.gpo.yoin.desktop.DesktopOs.isMac) null else GoogleAuthConfig.CLIENT_ID
        secrets.put(GoogleAuthConfig.SECRET_ACCOUNT, GoogleSecret("rt-1", listOf(GoogleAuthConfig.SCOPE_DRIVE_APPDATA), recorded).encode())
        val tokens = GoogleTokens(secrets, desktop)
        assertTrue(tokens.token().startsWith("at-"), "refreshed with Yoin Mac's client id, no secret")
        assertEquals(1, google.refreshes.get())
        assertNull(tokens.refreshToken(), "a new sign-in with the Desktop client doesn't reuse Yoin Mac's refresh token")

        // A sign-in with the Desktop client records it, and refreshes through it.
        google.clientId = "desktop-client.apps.googleusercontent.com"
        google.clientSecret = "desktop-secret"
        assertTrue(tokens.signedIn(GoogleTokenResponse("at-x", expiresInSec = 0, refreshToken = "rt-1", scope = GoogleAuthConfig.SCOPE_DRIVE_APPDATA)))
        assertEquals("desktop-client.apps.googleusercontent.com", GoogleSecret.decode(secrets.get(GoogleAuthConfig.SECRET_ACCOUNT))!!.clientId)
        tokens.token()
        assertEquals(2, google.refreshes.get())
        assertEquals("rt-1", tokens.refreshToken())
    }

    @Test
    fun should_refresh_when_theAccessTokenExpiredOrWasRejected(): Unit = runBlocking {
        val secrets = InMemorySecretStore()
        var now = 1_000_000L
        val tokens = GoogleTokens(secrets, oauth) { now }
        // A sign-in whose access token is already about to expire.
        tokens.signedIn(GoogleTokenResponse("at-old", expiresInSec = 30, refreshToken = "rt-1", scope = GoogleAuthConfig.SCOPE_DRIVE_APPDATA))
        val fresh = tokens.token()
        assertEquals(1, google.refreshes.get())
        assertEquals(fresh, tokens.token(), "cached until it nears expiry")
        tokens.invalidate(fresh) // Drive said 401
        val again = tokens.token()
        assertEquals(2, google.refreshes.get())
        assertTrue(again != fresh)
        now += 3_600_000
        tokens.token()
        assertEquals(3, google.refreshes.get())
    }

    @Test
    fun should_keepTheRotatedRefreshToken_when_googleRotatesIt(): Unit = runBlocking {
        google.returnRefreshOnRefresh = true
        val secrets = InMemorySecretStore()
        val tokens = GoogleTokens(secrets, oauth)
        tokens.signedIn(GoogleTokenResponse("at-old", expiresInSec = 0, refreshToken = "rt-1"))
        tokens.token()
        assertEquals("rt-2", GoogleSecret.decode(secrets.get(GoogleAuthConfig.SECRET_ACCOUNT))!!.refreshToken)
        tokens.invalidate(tokens.token())
        tokens.token()
        assertEquals(2, google.refreshes.get(), "the rotated token works")
    }

    @Test
    fun should_forgetTheSignIn_when_googleRevokedIt(): Unit = runBlocking {
        val secrets = InMemorySecretStore()
        val tokens = GoogleTokens(secrets, oauth)
        tokens.signedIn(GoogleTokenResponse("at-old", expiresInSec = 0, refreshToken = "rt-1"))
        google.revoked = true
        assertFailsWith<SyncTransportException.Unauthorized> { tokens.token() }
        assertNull(secrets.get(GoogleAuthConfig.SECRET_ACCOUNT))
        assertFalse(tokens.signedIn)
    }

    @Test
    fun should_reportNetwork_when_googleCantBeReached(): Unit = runBlocking {
        val tokens = GoogleTokens(InMemorySecretStore(), GoogleOAuthClient(tokenUrl = "http://127.0.0.1:1/token"))
        tokens.signedIn(GoogleTokenResponse("at", expiresInSec = 0, refreshToken = "rt"))
        assertFailsWith<SyncTransportException.Network> { tokens.token() }
        assertNotNull(tokens.refreshToken(), "a network failure keeps the sign-in")
    }
}
