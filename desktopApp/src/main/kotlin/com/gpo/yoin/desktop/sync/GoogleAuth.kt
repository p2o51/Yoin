package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.auth.LoopbackRedirect
import com.gpo.yoin.desktop.data.SecretStore
import com.gpo.yoin.desktop.spotify.SpotifyPkce
import com.gpo.yoin.shared.sync.SyncTokenProvider
import com.gpo.yoin.shared.sync.SyncTransportException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Google sign-in for cloud sync on the Mac. Android signs in with Play services and iOS with GoogleSignIn; the Mac
 * app (a JVM app signed as com.gpo.yoin.mac) uses the iOS-type OAuth client "Yoin Mac" of the same Google Cloud
 * project (yoin-510700, so the same appDataFolder as Android and iOS) through a plain Authorization Code + PKCE
 * flow — what GoogleSignIn does underneath: the browser signs in, Google redirects to the client's custom URL scheme
 * (registered in Info.plist next to `yoin`), macOS hands the URL to the app (AWT open-URI handler), the code is
 * swapped for tokens. iOS-type clients have no secret. Scope drive.appdata only, as on Android and iOS.
 *
 * Since YOI-95 the Mac, too, signs in through the loopback redirect below with the Desktop app client when the build has
 * one ([GoogleAuthConfig.usesLoopback]), so sign-in never depends on a URL scheme; tokens kept from "Yoin Mac" keep
 * refreshing through it ([GoogleAuthConfig.clientFor]).
 *
 * Off the Mac (Windows, YOI-80) no URL scheme is registered, so the browser comes back through a loopback redirect
 * (RFC 8252 §7.3, as HarmonyOS does): a one-shot listener on 127.0.0.1 with an OS-assigned port
 * ([com.gpo.yoin.desktop.auth.LoopbackRedirect]), PKCE as on the Mac. Google refuses loopback redirects for iOS-type
 * clients ("The loopback flow has been blocked"), so this needs a "Desktop app" client of the same project, set at
 * build time ([GoogleAuthConfig.desktopClientId]); without one, sign-in on Windows says it isn't set up in this build.
 */
object GoogleAuthConfig {
    /** Public identifier of the iOS-type client for bundle com.gpo.yoin.mac (not a secret). */
    const val CLIENT_ID = "747031130557-jc008vcot35888b7aj057fptkhd8lnkt.apps.googleusercontent.com"

    /** The client's reversed id: the URL scheme Google redirects to. */
    const val URL_SCHEME = "com.googleusercontent.apps.747031130557-jc008vcot35888b7aj057fptkhd8lnkt"
    const val REDIRECT_URI = "$URL_SCHEME:/oauthredirect"

    /** Android `GoogleSyncAuthorizer.SCOPE_DRIVE_APPDATA`, iOS `CloudSync.driveScope`. */
    const val SCOPE_DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    const val DEFAULT_AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    const val DEFAULT_TOKEN_URL = "https://oauth2.googleapis.com/token"

    /**
     * Off the Mac: the "Desktop app" OAuth client (project yoin-510700) that takes loopback redirects. Never committed:
     * `-Dyoin.google.desktopClientId` / `YOIN_GOOGLE_DESKTOPCLIENTID` at run time, else what the build baked into
     * yoin-build.properties (Gradle property `yoin.google.desktopClientId`, env `YOIN_GOOGLE_DESKTOP_CLIENT_ID`, or
     * local.properties). Blank: not set up in this build.
     */
    val desktopClientId: String
        get() = setting("yoin.google.desktopClientId") ?: com.gpo.yoin.desktop.about.BuildInfo.googleDesktopClientId

    /** The Desktop app client's secret (Google issues one and documents it as not confidential for installed apps). */
    val desktopClientSecret: String?
        get() = (setting("yoin.google.desktopClientSecret") ?: com.gpo.yoin.desktop.about.BuildInfo.googleDesktopClientSecret).takeIf { it.isNotBlank() }

    /**
     * The browser comes back through a loopback listener: always off the Mac; on the Mac (YOI-95) whenever this build
     * has the Desktop app client ([desktopClientId]) — Google takes loopback redirects only for that client type — so
     * sign-in never depends on a URL scheme macOS may hand to another app. Without it the Mac keeps "Yoin Mac" and its
     * URL scheme; `-Dyoin.google.urlScheme` keeps them even with it.
     */
    val usesLoopback: Boolean
        get() = !com.gpo.yoin.desktop.DesktopOs.isMac ||
            (setting("yoin.google.urlScheme") == null && (desktopClientId.isNotBlank() || setting("yoin.google.loopback") != null))

    /**
     * The client this build signs in with: the Desktop app client with the loopback redirect (blank off the Mac when
     * none was set up), else "Yoin Mac" with its URL scheme. Against a fake Google (development) the Mac client id.
     */
    fun defaultClient(): GoogleOAuthClient =
        if (usesLoopback && !isFake) GoogleOAuthClient(clientId = desktopClientId, clientSecret = desktopClientSecret) else GoogleOAuthClient()

    /**
     * The client that refreshes a token kept by an earlier sign-in ([GoogleSecret.clientId]; none recorded = "Yoin Mac"
     * on the Mac, the Desktop app client off it): a refresh token only works with the client it was issued to, so a Mac
     * signed in before YOI-95 keeps syncing through "Yoin Mac" until it signs in again.
     */
    fun clientFor(keptClientId: String?, current: GoogleOAuthClient): GoogleOAuthClient = when {
        keptClientId == null && com.gpo.yoin.desktop.DesktopOs.isMac && current.clientId != CLIENT_ID -> current.withClient(CLIENT_ID, null)
        keptClientId == null || keptClientId == current.clientId -> current
        keptClientId == CLIENT_ID -> current.withClient(CLIENT_ID, null)
        else -> current
    }

    /** Keychain account (service com.gpo.yoin.desktop) of the refresh token. */
    const val SECRET_ACCOUNT = "google-drive-sync"

    /** -Dyoin.google.authBase / YOIN_GOOGLE_AUTHBASE: a fake OAuth server (development only); serves /authorize and /token. */
    fun authorizeUrl(): String = setting("yoin.google.authBase")?.trimEnd('/')?.let { "$it/authorize" } ?: DEFAULT_AUTHORIZE_URL

    fun tokenUrl(): String = setting("yoin.google.authBase")?.trimEnd('/')?.let { "$it/token" } ?: DEFAULT_TOKEN_URL

    /** -Dyoin.google.driveBase: a fake Drive (iosApp/tools/sync/fake_drive.py serves `<base>/drive/v3/`, `<base>/upload/drive/v3/`). */
    fun driveBase(): String? = setting("yoin.google.driveBase")?.let { if (it.endsWith("/")) it else "$it/" }

    /** Either base points at a fake server: nothing reaches Google. */
    val isFake: Boolean get() = setting("yoin.google.authBase") != null || setting("yoin.google.driveBase") != null

    private fun setting(key: String): String? = System.getProperty(key) ?: System.getenv(key.replace(".", "_").uppercase())
}

/** What the Keychain keeps for Google: the refresh token and the scopes it carries, never the access token. */
@Serializable
data class GoogleSecret(
    val refreshToken: String,
    val scopes: List<String> = emptyList(),
    /** The OAuth client the refresh token was issued to (null: from before YOI-95, see [GoogleAuthConfig.clientFor]). */
    val clientId: String? = null,
) {
    fun encode(): String = JSON.encodeToString(serializer(), this)

    override fun toString() = "GoogleSecret(scopes=${scopes.size})"

    companion object {
        fun decode(s: String?): GoogleSecret? = s?.let { runCatching { JSON.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

@Serializable
data class GoogleTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSec: Long = 3600,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val scope: String? = null,
) {
    override fun toString() = "GoogleTokenResponse(expiresIn=$expiresInSec, refresh=${refreshToken != null})"
}

@Serializable
private data class GoogleTokenError(
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
)

/** [oauthError] `invalid_grant`: the refresh token was revoked or expired — sign in again. */
class GoogleAuthException(val code: Int, message: String, val oauthError: String? = null) : Exception(message) {
    val isRevoked: Boolean get() = oauthError == "invalid_grant"
    val isNetwork: Boolean get() = code == 0
}

/** What `com.googleusercontent.apps.…:/oauthredirect?…` (or the loopback redirect's query) carried. */
sealed interface GoogleCallback {
    data class Code(val code: String, val state: String) : GoogleCallback
    data class Error(val error: String, val state: String?) : GoogleCallback

    companion object {
        /** Null when [uri] isn't the sign-in redirect. */
        fun parse(uri: String): GoogleCallback? {
            val u = runCatching { URI(uri) }.getOrNull() ?: return null
            if (!u.scheme.equals(GoogleAuthConfig.URL_SCHEME, ignoreCase = true) || u.path?.startsWith("/oauthredirect") != true) return null
            val q = u.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
                val (k, v) = it.split('=', limit = 2)
                URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
            }
            return fromQuery(q)
        }

        /** The redirect's decoded query: a code, or Google's error. */
        fun fromQuery(q: Map<String, String>): GoogleCallback {
            q["error"]?.let { return Error(it, q["state"]) }
            val code = q["code"] ?: return Error("missing_code", q["state"])
            return Code(code, q["state"].orEmpty())
        }
    }
}

/**
 * Google's token endpoint over java.net.http. The Mac's iOS-type client has no secret; the Desktop app client used off
 * the Mac sends [clientSecret]. [redirectUri] is the URL scheme's on the Mac, the loopback listener's off it.
 */
class GoogleOAuthClient(
    private val tokenUrl: String = GoogleAuthConfig.tokenUrl(),
    private val authorizeBase: String = GoogleAuthConfig.authorizeUrl(),
    val clientId: String = GoogleAuthConfig.CLIENT_ID,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build(),
    private val clientSecret: String? = null,
) {
    /** A client id is set (off the Mac it comes from the build; see [GoogleAuthConfig.desktopClientId]). */
    val isConfigured: Boolean get() = clientId.isNotBlank()

    /** The same endpoints and HTTP client for another OAuth client (a token kept from another client's sign-in). */
    fun withClient(clientId: String, clientSecret: String?) = GoogleOAuthClient(tokenUrl, authorizeBase, clientId, http, clientSecret)

    fun authorizeUrl(challenge: String, state: String, redirectUri: String = GoogleAuthConfig.REDIRECT_URI): String = "$authorizeBase?" + listOf(
        "client_id" to clientId,
        "redirect_uri" to redirectUri,
        "response_type" to "code",
        "scope" to GoogleAuthConfig.SCOPE_DRIVE_APPDATA,
        "code_challenge" to challenge,
        "code_challenge_method" to "S256",
        "state" to state,
    ).joinToString("&") { (k, v) -> "$k=${enc(v)}" }

    suspend fun exchangeCode(code: String, verifier: String, redirectUri: String = GoogleAuthConfig.REDIRECT_URI): GoogleTokenResponse = post(
        "grant_type" to "authorization_code",
        "code" to code,
        "client_id" to clientId,
        "redirect_uri" to redirectUri,
        "code_verifier" to verifier,
    )

    suspend fun refresh(refreshToken: String): GoogleTokenResponse = post(
        "grant_type" to "refresh_token",
        "refresh_token" to refreshToken,
        "client_id" to clientId,
    )

    private suspend fun post(vararg form: Pair<String, String>): GoogleTokenResponse {
        val fields = form.toList() + listOfNotNull(clientSecret?.takeIf { it.isNotBlank() }?.let { "client_secret" to it })
        val request = HttpRequest.newBuilder(URI(tokenUrl))
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "$k=${enc(v)}" }))
            .build()
        val reply = try {
            http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw GoogleAuthException(0, "Couldn't reach Google")
        }
        if (reply.statusCode() !in 200..299) {
            val err = runCatching { JSON.decodeFromString(GoogleTokenError.serializer(), reply.body()) }.getOrNull()
            throw GoogleAuthException(reply.statusCode(), err?.errorDescription ?: err?.error ?: "Google token endpoint: ${reply.statusCode()}", err?.error)
        }
        return try {
            JSON.decodeFromString(GoogleTokenResponse.serializer(), reply.body())
        } catch (e: IllegalArgumentException) {
            throw GoogleAuthException(reply.statusCode(), "Google sent a token reply Yoin can't read")
        }
    }

    private fun enc(v: String) = URLEncoder.encode(v, Charsets.UTF_8).replace("+", "%20")
}

/**
 * Access tokens for the signed-in Google account (scope drive.appdata), refreshed before they expire and after a 401
 * ([invalidate]); one refresh at a time. A revoked refresh token ([GoogleAuthException.isRevoked]) is forgotten and
 * reported as [SyncTransportException.Unauthorized], which the sync core shows as "Signed out of Google".
 */
class GoogleTokens(
    private val secrets: SecretStore,
    private val oauth: GoogleOAuthClient,
    /** The client that refreshes a kept token, by the client it was issued to ([GoogleAuthConfig.clientFor]). */
    private val clientFor: (String?) -> GoogleOAuthClient = { GoogleAuthConfig.clientFor(it, oauth) },
    private val now: () -> Long = System::currentTimeMillis,
) : SyncTokenProvider {
    private val lock = Mutex()

    @Volatile private var access: String? = null

    @Volatile private var expiresAt: Long = 0

    /** A refresh token is kept on this Mac. */
    val signedIn: Boolean get() = secret() != null

    private fun secret(): GoogleSecret? = GoogleSecret.decode(secrets.get(GoogleAuthConfig.SECRET_ACCOUNT))

    /** A sign-in finished: keep the refresh token (the Keychain) and the access token (memory). False when the Keychain refused it. */
    fun signedIn(tokens: GoogleTokenResponse, previousRefresh: String? = null): Boolean {
        val refresh = tokens.refreshToken ?: previousRefresh ?: return false
        val scopes = tokens.scope?.split(' ')?.filter(String::isNotBlank).orEmpty()
        if (!secrets.put(GoogleAuthConfig.SECRET_ACCOUNT, GoogleSecret(refresh, scopes, oauth.clientId).encode())) return false
        access = tokens.accessToken
        expiresAt = now() + tokens.expiresInSec * 1000
        return true
    }

    /**
     * The refresh token kept from an earlier sign-in (a new sign-in that returns none keeps using it) — only one issued
     * to this sign-in's client: another client's can't be refreshed by it.
     */
    fun refreshToken(): String? = secret()?.takeIf { clientFor(it.clientId).clientId == oauth.clientId }?.refreshToken

    fun signOut() {
        access = null
        expiresAt = 0
        secrets.delete(GoogleAuthConfig.SECRET_ACCOUNT)
    }

    override suspend fun token(): String = lock.withLock {
        access?.takeIf { now() < expiresAt - EARLY_REFRESH_MS }?.let { return@withLock it }
        val kept = secret() ?: throw SyncTransportException.Unauthorized("Not signed in to Google")
        val refresh = kept.refreshToken
        val reply = try {
            withContext(Dispatchers.IO) { clientFor(kept.clientId).refresh(refresh) }
        } catch (e: GoogleAuthException) {
            if (e.isRevoked) {
                signOut()
                throw SyncTransportException.Unauthorized("Google sign-in expired")
            }
            if (e.isNetwork) throw SyncTransportException.Network(e.message ?: "Couldn't reach Google")
            throw SyncTransportException.Server(e.code, e.message ?: "Google token refresh failed")
        }
        // Google may rotate the refresh token; keep the newest.
        if (reply.refreshToken != null && reply.refreshToken != refresh) {
            secrets.put(GoogleAuthConfig.SECRET_ACCOUNT, GoogleSecret(reply.refreshToken, kept.scopes, kept.clientId).encode())
        }
        access = reply.accessToken
        expiresAt = now() + reply.expiresInSec * 1000
        reply.accessToken
    }

    override suspend fun invalidate(token: String) {
        lock.withLock { if (access == token) { access = null; expiresAt = 0 } }
    }

    companion object {
        /** Refresh a minute before Google's expiry. */
        const val EARLY_REFRESH_MS = 60_000L
    }
}

/**
 * The sign-in round trip: open Google's consent page in the browser with a fresh PKCE pair and state, wait for the
 * redirect, check the state, swap the code for tokens, check that Drive (appDataFolder) access was granted. On the Mac
 * the redirect comes through the URL-scheme handler ([handleCallback]); with [loopback] (off the Mac) a
 * [LoopbackRedirect] on 127.0.0.1 takes it, for [LoopbackRedirect.SIGN_IN_TIMEOUT_MS]. One sign-in at a time; a new
 * one cancels the old.
 */
class GoogleSignIn(
    private val oauth: GoogleOAuthClient,
    private val openUrl: (String) -> Unit,
    private val loopback: Boolean = GoogleAuthConfig.usesLoopback,
) {
    sealed interface Result {
        data class Success(val tokens: GoogleTokenResponse) : Result
        data class Failed(val message: String) : Result
        data object Cancelled : Result
    }

    private class Pending(val state: String, val verifier: String) {
        val callback = CompletableDeferred<GoogleCallback>()
    }

    @Volatile private var pending: Pending? = null

    /** The authorize URL of the sign-in under way (tests and the dev hook follow it instead of a browser). */
    @Volatile
    var lastAuthorizeUrl: String? = null
        private set

    val inProgress: Boolean get() = pending != null

    suspend fun signIn(timeoutMs: Long = if (loopback) LoopbackRedirect.SIGN_IN_TIMEOUT_MS else 10 * 60_000L): Result {
        cancel()
        if (!oauth.isConfigured) return Result.Failed(NOT_SET_UP)
        val pkce = SpotifyPkce.generate()
        val p = Pending(SpotifyPkce.state(), pkce.verifier)
        pending = p
        var listener: LoopbackRedirect? = null
        try {
            if (loopback) {
                listener = try {
                    LoopbackRedirect.open(path = "/") { q -> p.callback.complete(GoogleCallback.fromQuery(q)) }
                } catch (e: java.io.IOException) {
                    return Result.Failed("Yoin couldn't wait for Google's sign-in page (${e.message}). Try again.")
                }
            }
            val redirectUri = listener?.redirectUri ?: GoogleAuthConfig.REDIRECT_URI
            val url = oauth.authorizeUrl(pkce.challenge, p.state, redirectUri)
            lastAuthorizeUrl = url
            openUrl(url)
            val cb = withTimeoutOrNull(timeoutMs) { p.callback.await() } ?: return Result.Cancelled
            return when (cb) {
                is GoogleCallback.Error ->
                    if (cb.error == "access_denied" || cb.error == "cancelled") Result.Cancelled else Result.Failed("Google sign-in failed: ${cb.error}")
                is GoogleCallback.Code -> {
                    if (cb.state != p.state) return Result.Failed("Google sign-in didn't match (state). Try again.")
                    val tokens = withContext(Dispatchers.IO) { oauth.exchangeCode(cb.code, p.verifier, redirectUri) }
                    val granted = tokens.scope?.split(' ').orEmpty()
                    // Google's consent screen lets the user untick Drive: then there's nothing to sync with (iOS copy).
                    if (tokens.scope != null && GoogleAuthConfig.SCOPE_DRIVE_APPDATA !in granted) {
                        return Result.Failed("Google didn't allow Drive access.")
                    }
                    Result.Success(tokens)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GoogleAuthException) {
            return Result.Failed(if (e.isNetwork) "Couldn't reach Google. Try again in a moment." else e.message ?: "Google sign-in failed")
        } finally {
            listener?.close()
            if (pending === p) pending = null
        }
    }

    /** The redirect arrived through the URL scheme (the Mac). True when it was Google's (even one no sign-in waits for). */
    fun handleCallback(uri: String): Boolean {
        val cb = GoogleCallback.parse(uri) ?: return false
        pending?.callback?.complete(cb)
        return true
    }

    fun cancel() {
        pending?.callback?.complete(GoogleCallback.Error("cancelled", null))
        pending = null
    }

    companion object {
        /** Off the Mac without a Desktop app client in the build ([GoogleAuthConfig.desktopClientId]). */
        const val NOT_SET_UP = "Google Drive sign-in isn't set up in this build of Yoin."
    }
}

private val JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
}
