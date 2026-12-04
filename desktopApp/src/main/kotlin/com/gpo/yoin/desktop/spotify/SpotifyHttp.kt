package com.gpo.yoin.desktop.spotify

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * The Web API's HTTP layer, after Android's `SpotifyHttpTransport.kt` + `SpotifyRateLimitGate.kt` +
 * `SpotifyFailureDetails.kt`: fresh tokens with one coalesced refresh, one retry on 401, a backoff gate
 * fed by 429 Retry-After, and Spotify's own error reason kept (PREMIUM_REQUIRED, NO_ACTIVE_DEVICE).
 */

data class SpotifyRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val contentType: String? = null,
)

data class SpotifyReply(val status: Int, val body: String, val headers: Map<String, String> = emptyMap()) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

/** Sends one request; throws [java.io.IOException] when the service can't be reached. Tests use the real one against a fake server. */
fun interface SpotifyHttp {
    suspend fun send(request: SpotifyRequest): SpotifyReply
}

/** java.net.http (the app's other services use it too; no OkHttp in the desktop app). */
class JdkSpotifyHttp(private val timeout: Duration = Duration.ofSeconds(15)) : SpotifyHttp {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build()

    override suspend fun send(request: SpotifyRequest): SpotifyReply = withContext(Dispatchers.IO) {
        val b = HttpRequest.newBuilder(URI(request.url)).timeout(timeout)
        request.headers.forEach { (k, v) -> b.header(k, v) }
        request.contentType?.let { b.header("Content-Type", it) }
        b.method(request.method, request.body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
        val res = client.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString()).await()
        SpotifyReply(res.statusCode(), res.body().orEmpty(), res.headers().map().mapValues { it.value.firstOrNull().orEmpty() })
    }
}

/** A Web API refusal. [reason] is Spotify's own (`PREMIUM_REQUIRED`, `NO_ACTIVE_DEVICE`, or its message). */
class SpotifyApiException(val status: Int, val reason: String?, val endpoint: String) :
    Exception("Spotify $status on $endpoint${reason?.let { ": $it" } ?: ""}") {
    /** 403 for a free account on the player endpoints (Android `SpotifyConnectFailure.PremiumRequired`). */
    val isPremiumRequired: Boolean get() = status == 403 && reason?.contains("premium", ignoreCase = true) == true

    /** 404 from a player command: no Spotify app or speaker is active to play on. */
    val isNoActiveDevice: Boolean
        get() = status == 404 && (reason == null || reason.contains("device", ignoreCase = true) || reason.contains("NO_ACTIVE", ignoreCase = true))
}

/** 429, or a request held back while the last one's Retry-After runs. */
class SpotifyRateLimitException(val retryAfterMs: Long, val endpoint: String) : Exception("Spotify rate limited ($endpoint); retry after ${retryAfterMs}ms")

/** Spotify couldn't be reached at all. */
class SpotifyUnreachableException(cause: Throwable) : Exception("Spotify can't be reached", cause)

/**
 * Authorized requests for one account. [onTokens] persists a refreshed token (Spotify rotates refresh
 * tokens: it runs even if the caller was cancelled); [onRevoked] runs when the refresh token is dead.
 */
class SpotifyTransport(
    private val http: SpotifyHttp,
    private val auth: SpotifyAuthService,
    initial: SpotifyTokens,
    private val onTokens: suspend (SpotifyTokens) -> Unit = {},
    private val onRevoked: suspend () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    var tokens: SpotifyTokens = initial
        private set
    private val refreshMutex = Mutex()

    /** Wall-clock ms until which every request is held back (the last 429's Retry-After). */
    @Volatile
    var backoffUntilMs: Long = 0
        private set

    val backoffRemainingMs: Long get() = (backoffUntilMs - now()).coerceAtLeast(0)

    /** Sends [method] [url] with the bearer token; 2xx replies come back, everything else throws. */
    suspend fun call(method: String, url: String, jsonBody: String? = null): SpotifyReply {
        gate(url)
        ensureFresh(force = false)
        var reply = send(method, url, jsonBody)
        if (reply.status == 401) {
            ensureFresh(force = true)
            reply = send(method, url, jsonBody)
        }
        if (reply.status == 429) {
            val ms = retryAfterMs(reply)
            backoffUntilMs = maxOf(backoffUntilMs, now() + ms)
            throw SpotifyRateLimitException(ms, template(method, url))
        }
        if (reply.status !in 200..299) throw SpotifyApiException(reply.status, errorReason(reply.body), template(method, url))
        return reply
    }

    private fun gate(url: String) {
        val left = backoffRemainingMs
        if (left > 0) throw SpotifyRateLimitException(left, template("", url))
    }

    private suspend fun send(method: String, url: String, jsonBody: String?): SpotifyReply = try {
        http.send(
            SpotifyRequest(
                method, url, mapOf("Authorization" to "Bearer ${tokens.accessToken}"), jsonBody,
                contentType = if (jsonBody != null) "application/json" else null,
            ),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: java.io.IOException) {
        throw SpotifyUnreachableException(e)
    }

    private suspend fun ensureFresh(force: Boolean) {
        val before = tokens
        if (!force && before.expiresAtEpochMs - now() > REFRESH_BUFFER_MS) return
        refreshMutex.withLock {
            val inside = tokens
            if (inside.accessToken != before.accessToken) return@withLock
            val response = try {
                withContext(NonCancellable) { auth.refresh(inside.refreshToken, inside.clientId) }
            } catch (e: SpotifyAuthException) {
                if (e.isRefreshTokenRevoked) runCatching { onRevoked() }
                throw e
            }
            val refreshed = inside.copy(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken ?: inside.refreshToken,
                expiresAtEpochMs = now() + response.expiresInSec * 1_000,
                scopes = response.scope?.split(' ')?.filter(String::isNotBlank) ?: inside.scopes,
            )
            tokens = refreshed
            withContext(NonCancellable) { runCatching { onTokens(refreshed) } }
        }
    }

    private fun retryAfterMs(reply: SpotifyReply): Long =
        (reply.header("Retry-After")?.trim()?.toLongOrNull()?.coerceIn(1, MAX_RETRY_AFTER_S) ?: DEFAULT_RETRY_AFTER_S) * 1_000

    companion object {
        const val REFRESH_BUFFER_MS = 60_000L
        private const val DEFAULT_RETRY_AFTER_S = 5L
        private const val MAX_RETRY_AFTER_S = 60L * 60L

        /** `PUT /v1/me/player/play`: the method and path, no query or ids beyond Spotify's collections. */
        fun template(method: String, url: String): String {
            val path = runCatching { URI(url).path }.getOrNull().orEmpty()
            val segs = path.split('/').filter(String::isNotEmpty)
            val ids = setOf("albums", "artists", "playlists", "tracks", "users")
            return "$method /" + segs.mapIndexed { i, s -> if (i > 0 && segs[i - 1] in ids) "{id}" else s }.joinToString("/")
        }

        /** Spotify's reason from `{"error":{"status":403,"message":"…","reason":"PREMIUM_REQUIRED"}}`. */
        fun errorReason(body: String?): String? {
            if (body.isNullOrBlank()) return null
            val error = runCatching { JSON.parseToJsonElement(body) as? JsonObject }.getOrNull()?.get("error")
            return when (error) {
                is JsonObject -> ((error["reason"] as? JsonPrimitive)?.contentOrNull ?: (error["message"] as? JsonPrimitive)?.contentOrNull)
                is JsonPrimitive -> error.contentOrNull
                else -> null
            }?.replace(Regex("\\s+"), " ")?.trim()?.take(160)?.takeIf(String::isNotEmpty)
        }
    }
}
