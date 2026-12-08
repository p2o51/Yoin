package com.gpo.yoin.desktop.sync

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
data class GoogleSecret(val refreshToken: String, val scopes: List<String> = emptyList()) {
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

/** What `com.googleusercontent.apps.…:/oauthredirect?…` carried. */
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
            q["error"]?.let { return Error(it, q["state"]) }
            val code = q["code"] ?: return Error("missing_code", q["state"])
            return Code(code, q["state"].orEmpty())
        }
    }
}

/** Google's token endpoint over java.net.http (no secret: an iOS-type client). */
class GoogleOAuthClient(
    private val tokenUrl: String = GoogleAuthConfig.tokenUrl(),
    private val authorizeBase: String = GoogleAuthConfig.authorizeUrl(),
    private val clientId: String = GoogleAuthConfig.CLIENT_ID,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build(),
) {
    fun authorizeUrl(challenge: String, state: String): String = "$authorizeBase?" + listOf(
        "client_id" to clientId,
        "redirect_uri" to GoogleAuthConfig.REDIRECT_URI,
        "response_type" to "code",
        "scope" to GoogleAuthConfig.SCOPE_DRIVE_APPDATA,
        "code_challenge" to challenge,
        "code_challenge_method" to "S256",
        "state" to state,
    ).joinToString("&") { (k, v) -> "$k=${enc(v)}" }

    suspend fun exchangeCode(code: String, verifier: String): GoogleTokenResponse = post(
        "grant_type" to "authorization_code",
        "code" to code,
        "client_id" to clientId,
        "redirect_uri" to GoogleAuthConfig.REDIRECT_URI,
        "code_verifier" to verifier,
    )

    suspend fun refresh(refreshToken: String): GoogleTokenResponse = post(
        "grant_type" to "refresh_token",
        "refresh_token" to refreshToken,
        "client_id" to clientId,
    )

    private suspend fun post(vararg form: Pair<String, String>): GoogleTokenResponse {
        val request = HttpRequest.newBuilder(URI(tokenUrl))
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> "$k=${enc(v)}" }))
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
        if (!secrets.put(GoogleAuthConfig.SECRET_ACCOUNT, GoogleSecret(refresh, scopes).encode())) return false
        access = tokens.accessToken
        expiresAt = now() + tokens.expiresInSec * 1000
        return true
    }

    /** The refresh token kept from an earlier sign-in (a new sign-in that returns none keeps using it). */
    fun refreshToken(): String? = secret()?.refreshToken

    fun signOut() {
        access = null
        expiresAt = 0
        secrets.delete(GoogleAuthConfig.SECRET_ACCOUNT)
    }

    override suspend fun token(): String = lock.withLock {
        access?.takeIf { now() < expiresAt - EARLY_REFRESH_MS }?.let { return@withLock it }
        val refresh = secret()?.refreshToken ?: throw SyncTransportException.Unauthorized("Not signed in to Google")
        val reply = try {
            withContext(Dispatchers.IO) { oauth.refresh(refresh) }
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
            secrets.put(GoogleAuthConfig.SECRET_ACCOUNT, GoogleSecret(reply.refreshToken, secret()?.scopes.orEmpty()).encode())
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
 * redirect ([handleCallback], from the URL-scheme handler), check the state, swap the code for tokens, check that
 * Drive (appDataFolder) access was granted. One sign-in at a time; a new one cancels the old.
 */
class GoogleSignIn(
    private val oauth: GoogleOAuthClient,
    private val openUrl: (String) -> Unit,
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

    suspend fun signIn(timeoutMs: Long = 10 * 60_000L): Result {
        cancel()
        val pkce = SpotifyPkce.generate()
        val p = Pending(SpotifyPkce.state(), pkce.verifier)
        pending = p
        try {
            val url = oauth.authorizeUrl(pkce.challenge, p.state)
            lastAuthorizeUrl = url
            openUrl(url)
            val cb = withTimeoutOrNull(timeoutMs) { p.callback.await() } ?: return Result.Cancelled
            return when (cb) {
                is GoogleCallback.Error ->
                    if (cb.error == "access_denied" || cb.error == "cancelled") Result.Cancelled else Result.Failed("Google sign-in failed: ${cb.error}")
                is GoogleCallback.Code -> {
                    if (cb.state != p.state) return Result.Failed("Google sign-in didn't match (state). Try again.")
                    val tokens = withContext(Dispatchers.IO) { oauth.exchangeCode(cb.code, p.verifier) }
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
            if (pending === p) pending = null
        }
    }

    /** The redirect arrived. True when it was Google's (even one no sign-in waits for). */
    fun handleCallback(uri: String): Boolean {
        val cb = GoogleCallback.parse(uri) ?: return false
        pending?.callback?.complete(cb)
        return true
    }

    fun cancel() {
        pending?.callback?.complete(GoogleCallback.Error("cancelled", null))
        pending = null
    }
}

private val JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
}
