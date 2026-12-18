package com.gpo.yoin.desktop.spotify

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Spotify sign-in for the Mac, ported from Android's `data/source/spotify/SpotifyAuthConfig.kt` and
 * `SpotifyAuthService.kt`: Authorization Code + PKCE with the user's own Client ID (Android's
 * `AppContainer.spotifyClientIdFlow`; nothing is built in), the same redirect URI and scopes.
 */
object SpotifyAuthConfig {
    /**
     * The URL-scheme redirect (Android's and iOS's; the Mac app still claims `yoin` in Info.plist for other links). The
     * Mac signed in through it until YOI-95; now only with `-Dyoin.spotify.urlScheme` / `YOIN_SPOTIFY_URLSCHEME`.
     */
    const val REDIRECT_URI = "yoin://auth/spotify/callback"

    /**
     * The browser comes back to a one-shot listener on 127.0.0.1 ([com.gpo.yoin.desktop.auth.LoopbackRedirect]) — on
     * Windows since YOI-80 (no URL scheme there) and on the Mac since YOI-95: macOS hands `yoin://` to whichever app
     * claims the scheme, and the old iPad build of Yoin running on the Mac took the callback, so sign-in failed. Spotify
     * only redirects to URIs registered in the Spotify app (developer.spotify.com dashboard, Redirect URIs): add
     * [LOOPBACK_REDIRECT_URI] there (Settings › Add Spotify shows it to copy). Loopback must be the IP literal over http
     * (`localhost` is refused) and the dashboard wants a port, hence a fixed one; if it's taken, any free port is used
     * (Spotify accepts any loopback port in a PKCE request whose path matches a registered loopback URI).
     */
    const val LOOPBACK_PORT = 43819
    const val LOOPBACK_PATH = "/callback"
    const val LOOPBACK_REDIRECT_URI = "http://127.0.0.1:$LOOPBACK_PORT$LOOPBACK_PATH"

    /** The browser comes back through the loopback listener: always, but on the Mac with `-Dyoin.spotify.urlScheme`. */
    val usesLoopback: Boolean get() = !com.gpo.yoin.desktop.DesktopOs.isMac || setting("yoin.spotify.urlScheme") == null

    /** The redirect URI the user registers in their Spotify app on this OS (Settings shows it to copy). */
    val redirectUri: String get() = if (usesLoopback) LOOPBACK_REDIRECT_URI else REDIRECT_URI
    const val DEFAULT_AUTH_BASE = "https://accounts.spotify.com"
    const val DEFAULT_API_BASE = "https://api.spotify.com"

    /**
     * Android's scope list (`SpotifyAuthConfig.SCOPES`), so one Spotify app serves both: the App Remote
     * pair (`app-remote-control`, `streaming`) is asked too, as Android asks it, so a token is good on
     * either platform; the Mac itself plays through the Web API's player endpoints.
     */
    val SCOPES = listOf(
        "user-read-private",
        "user-library-read",
        "user-library-modify",
        "playlist-read-private",
        "playlist-read-collaborative",
        "user-follow-read",
        "user-follow-modify",
        "app-remote-control",
        "streaming",
        "playlist-modify-private",
        "playlist-modify-public",
        "user-modify-playback-state",
        "user-read-playback-state",
        "user-read-recently-played",
    )

    /** What the Mac can't work without: reading the library, and reading and driving playback. */
    val REQUIRED_SCOPES = setOf("user-read-private", "user-modify-playback-state", "user-read-playback-state")

    /** -Dyoin.spotify.authBase / YOIN_SPOTIFY_AUTHBASE: a fake accounts server (development only). */
    fun authBase(): String = setting("yoin.spotify.authBase")?.trimEnd('/') ?: DEFAULT_AUTH_BASE

    /** -Dyoin.spotify.apiBase / YOIN_SPOTIFY_APIBASE: a fake Web API server (development only). */
    fun apiBase(): String = setting("yoin.spotify.apiBase")?.trimEnd('/') ?: DEFAULT_API_BASE

    /** True when either base points at a fake server: nothing reaches Spotify, nor the Spotify app. */
    val isFake: Boolean get() = setting("yoin.spotify.apiBase") != null || setting("yoin.spotify.authBase") != null

    private fun setting(key: String): String? =
        System.getProperty(key) ?: System.getenv(key.replace(".", "_").uppercase())
}

/** The tokens one Spotify account keeps in the Keychain (Android `ProfileCredentials.Spotify`). */
@Serializable
data class SpotifyTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochMs: Long,
    val scopes: List<String> = emptyList(),
    val clientId: String,
) {
    fun encode(): String = JSON.encodeToString(serializer(), this)

    /** Granted scopes lack one the Mac needs: sign in again (Android `REQUIRED_SCOPES`). */
    val missingRequiredScopes: Boolean get() = scopes.isNotEmpty() && !scopes.containsAll(SpotifyAuthConfig.REQUIRED_SCOPES)

    // Never in logs or toString output.
    override fun toString() = "SpotifyTokens(expiresAt=$expiresAtEpochMs, scopes=${scopes.size})"

    companion object {
        fun decode(s: String?): SpotifyTokens? = s?.let { runCatching { JSON.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresInSec: Long,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val scope: String? = null,
)

@Serializable
private data class TokenErrorResponse(
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
)

data class PkcePair(val verifier: String, val challenge: String)

object SpotifyPkce {
    private const val VERIFIER_LENGTH = 64
    private const val STATE_LENGTH = 32
    private val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~".toCharArray()

    fun generate(random: SecureRandom = SecureRandom()): PkcePair {
        val verifier = randomString(VERIFIER_LENGTH, random)
        return PkcePair(verifier, s256Challenge(verifier))
    }

    fun state(random: SecureRandom = SecureRandom()): String = randomString(STATE_LENGTH, random)

    /** RFC 7636 §4.2: BASE64URL-NO-PAD(SHA-256(verifier)). */
    fun s256Challenge(verifier: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun randomString(length: Int, random: SecureRandom) = String(CharArray(length) { ALPHABET[random.nextInt(ALPHABET.size)] })
}

/** A sign-in or token failure. [oauthError] `invalid_grant` = the refresh token is dead: sign in again. */
class SpotifyAuthException(val code: Int, message: String, val oauthError: String? = null) : Exception(message) {
    val isRefreshTokenRevoked: Boolean get() = oauthError == "invalid_grant"
}

/** What `yoin://auth/spotify/callback?…` (or the loopback redirect's query) carried. */
sealed interface SpotifyCallback {
    data class Code(val code: String, val state: String) : SpotifyCallback
    data class Error(val error: String, val state: String?) : SpotifyCallback

    companion object {
        /** Null when [uri] isn't Spotify's callback. */
        fun parse(uri: String): SpotifyCallback? {
            val u = runCatching { URI(uri) }.getOrNull() ?: return null
            if (u.scheme != "yoin" || u.host != "auth" || u.path?.startsWith("/spotify/callback") != true) return null
            val q = u.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
                val (k, v) = it.split('=', limit = 2)
                URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
            }
            return fromQuery(q)
        }

        /** The redirect's decoded query: a code, or Spotify's error. */
        fun fromQuery(q: Map<String, String>): SpotifyCallback {
            q["error"]?.let { return Error(it, q["state"]) }
            val code = q["code"] ?: return Error("missing_code", q["state"])
            return Code(code, q["state"].orEmpty())
        }
    }
}

/** The token endpoint and the authorize URL (Android `SpotifyAuthService`). Stateless. */
class SpotifyAuthService(
    private val http: SpotifyHttp,
    private val authBase: String = SpotifyAuthConfig.authBase(),
) {
    fun authorizeUrl(
        clientId: String,
        challenge: String,
        state: String,
        scopes: List<String> = SpotifyAuthConfig.SCOPES,
        redirectUri: String = SpotifyAuthConfig.REDIRECT_URI,
    ): String =
        "$authBase/authorize?" + listOf(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "code_challenge_method" to "S256",
            "code_challenge" to challenge,
            "state" to state,
            "scope" to scopes.joinToString(" "),
        ).joinToString("&") { (k, v) -> "$k=${enc(v)}" }

    suspend fun exchangeCode(code: String, verifier: String, clientId: String, redirectUri: String = SpotifyAuthConfig.REDIRECT_URI): TokenResponse = postToken(
        "grant_type" to "authorization_code",
        "code" to code,
        "redirect_uri" to redirectUri,
        "client_id" to clientId,
        "code_verifier" to verifier,
    )

    suspend fun refresh(refreshToken: String, clientId: String): TokenResponse = postToken(
        "grant_type" to "refresh_token",
        "refresh_token" to refreshToken,
        "client_id" to clientId,
    )

    private suspend fun postToken(vararg form: Pair<String, String>): TokenResponse {
        val reply = try {
            http.send(
                SpotifyRequest(
                    "POST", "$authBase/api/token",
                    body = form.joinToString("&") { (k, v) -> "$k=${enc(v)}" },
                    contentType = "application/x-www-form-urlencoded",
                ),
            )
        } catch (e: java.io.IOException) {
            throw SpotifyAuthException(0, "Spotify can't be reached")
        }
        if (reply.status !in 200..299) {
            val err = runCatching { JSON.decodeFromString(TokenErrorResponse.serializer(), reply.body) }.getOrNull()
            throw SpotifyAuthException(reply.status, err?.errorDescription ?: err?.error ?: "Spotify token endpoint failed: ${reply.status}", err?.error)
        }
        return JSON.decodeFromString(TokenResponse.serializer(), reply.body)
    }

    private fun enc(v: String) = URLEncoder.encode(v, Charsets.UTF_8).replace("+", "%20")
}

internal val JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}
