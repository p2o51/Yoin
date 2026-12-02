package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.util.runSuspendCatching
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Authenticated HTTP transport for Spotify Web API requests.
 *
 * Owns mutable token state with coalesced single-flight refresh, 401 retry-once semantics,
 * per-lane concurrency limiting, rate-limit gate enforcement and backoff recording,
 * cancellation-aware body reads, and typed response decoding / failure mapping.
 */
internal class SpotifyHttpTransport(
    private val httpClient: OkHttpClient,
    private val authService: SpotifyAuthService,
    initialCredentials: ProfileCredentials.Spotify,
    private val clientIdProvider: () -> String,
    private val onCredentialsRefreshed: suspend (ProfileCredentials.Spotify) -> Unit,
    private val onCredentialsRevoked: suspend () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val rateLimitGate: SpotifyRateLimitGate? = null,
    private val rateLimitProfileId: String? = null,
    private val readPermits: Semaphore = SHARED_READ_PERMITS,
    private val builtInClientId: String = SpotifyAuthConfig.FALLBACK_CLIENT_ID,
) {
    /**
     * Controls whether a request waits for a [readPermits] slot. [Control] requests answer
     * direct user actions (device lookup, playback control, likes, playlist mutations) so they
     * bypass background read contention while still honoring the rate-limit gate.
     */
    enum class Lane { Read, Control }

    @Volatile
    private var credentials: ProfileCredentials.Spotify = initialCredentials
    private val refreshMutex = Mutex()

    fun currentCredentials(): ProfileCredentials.Spotify = credentials

    suspend fun <T> getDecoded(
        url: HttpUrl,
        deserializer: KSerializer<T>,
        lane: Lane = Lane.Read,
        blankBody: String? = null,
        acceptLanguage: String? = null,
    ): T = coroutineScope {
        // Keep OkHttp Call cancellation bound through body.string() so stalled reads cancel promptly.
        val reading = AtomicReference<Call?>(null)
        val cancelRead = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                reading.getAndSet(null)?.cancel()
            }
        }
        try {
            ensureNotRateLimited(url.toString())
            val response = executeWithAuthRetry(url.toString(), lane) { accessToken ->
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .apply { if (acceptLanguage != null) header("Accept-Language", acceptLanguage) }
                    .build()
                httpClient.newCall(req).also(reading::set).awaitResponse(::recordRateLimitBackoff)
            }
            response.use {
                if (!it.isSuccessful) {
                    throw it.toSpotifyFailure(url)
                }
                val body = it.body.string().let { text -> if (blankBody != null && text.isBlank()) blankBody else text }
                decodeResponse(deserializer, body, it)
            }
        } catch (error: IOException) {
            // Call.cancel aborts a blocking body read with IOException; preserve coroutine cancellation.
            currentCoroutineContext().ensureActive()
            throw error
        } finally {
            reading.set(null)
            cancelRead.cancel()
        }
    }

    suspend fun executeEmptyBody(method: String, url: HttpUrl, lane: Lane = Lane.Control) {
        ensureNotRateLimited(url.toString())
        executeWithAuthRetry(url.toString(), lane) { accessToken ->
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .method(method, EMPTY_BODY)
                .build()
                .let(httpClient::newCall)
                .awaitResponse(::recordRateLimitBackoff)
        }.use { response ->
            if (!response.isSuccessful) {
                throw response.toSpotifyFailure(url)
            }
        }
    }

    suspend fun <T> executeWithJsonBody(
        method: String,
        url: HttpUrl,
        jsonBody: String?,
        deserializer: KSerializer<T>,
    ): T {
        val response = executeJsonRequest(method, url, jsonBody)
        response.use {
            val body = it.body.string()
            if (!it.isSuccessful) {
                throw it.toSpotifyFailure(url, body)
            }
            return decodeResponse(deserializer, body, it)
        }
    }

    suspend fun executeWithJsonBodyIgnoringResponse(
        method: String,
        url: HttpUrl,
        jsonBody: String?,
    ) {
        executeJsonRequest(method, url, jsonBody).use { response ->
            if (!response.isSuccessful) {
                throw response.toSpotifyFailure(url)
            }
        }
    }

    private suspend fun executeJsonRequest(
        method: String,
        url: HttpUrl,
        jsonBody: String?,
    ): Response {
        ensureNotRateLimited(url.toString())
        val body: RequestBody = jsonBody?.toRequestBody(JSON_MEDIA_TYPE) ?: EMPTY_BODY
        return executeWithAuthRetry(url.toString(), Lane.Control) { accessToken ->
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .method(method, body)
                .build()
                .let(httpClient::newCall)
                .awaitResponse(::recordRateLimitBackoff)
        }
    }

    /**
     * Runs [block] with fresh credentials, force-refreshing and retrying once on HTTP 401.
     * [Lane.Read] holds a [readPermits] permit only for the individual HTTP call, never across
     * token refreshes or multi-page traversals.
     */
    private suspend fun executeWithAuthRetry(
        endpoint: String,
        lane: Lane,
        block: suspend (accessToken: String) -> Response,
    ): Response {
        ensureFreshCredentials()
        val first = executeWithPermit(endpoint, lane) { block(credentials.accessToken) }
        if (first.code != HTTP_UNAUTHORIZED) return first
        first.close()
        forceRefresh()
        return executeWithPermit(endpoint, lane) { block(credentials.accessToken) }
    }

    private suspend fun executeWithPermit(endpoint: String, lane: Lane, call: suspend () -> Response): Response =
        when (lane) {
            Lane.Read -> readPermits.withPermit { executeGated(endpoint, call) }
            Lane.Control -> executeGated(endpoint, call)
        }

    private suspend fun executeGated(endpoint: String, call: suspend () -> Response): Response {
        currentCoroutineContext().ensureActive()
        ensureNotRateLimited(endpoint)
        return call()
    }

    private fun ensureNotRateLimited(endpoint: String) {
        val profileId = rateLimitProfileId ?: return
        val gate = rateLimitGate ?: return
        if (!gate.isBlocked(profileId)) return
        throw SpotifyRateLimitException(
            retryAfterSeconds = (gate.backoffRemainingMs(profileId) / 1_000L).coerceAtLeast(1L),
            endpoint = endpoint,
        )
    }

    private fun recordRateLimitBackoff(response: Response) {
        if (response.code == HTTP_TOO_MANY_REQUESTS) {
            rateLimitProfileId?.let { profileId ->
                rateLimitGate?.recordBackoff(profileId, response.retryAfterSeconds())
            }
        }
    }

    private suspend fun ensureFreshCredentials() = coalescedRefresh(force = false)

    private suspend fun forceRefresh() = coalescedRefresh(force = true)

    private suspend fun coalescedRefresh(force: Boolean) {
        val before = credentials
        if (!force && before.expiresAtEpochMs - now() > REFRESH_BUFFER_MS) return
        refreshMutex.withLock {
            val inside = credentials
            if (inside.accessToken != before.accessToken) return@withLock
            val clientId = clientIdProvider()
            if (clientId.isBlank()) {
                throw SpotifyAuthException(
                    code = 0,
                    message = "Spotify client id is not configured. Open Settings → Spotify.",
                )
            }
            val response = try {
                // NonCancellable: Spotify rotates refresh tokens, so an in-flight refresh must
                // persist its rotated token even if the initiating caller cancels.
                withContext(Dispatchers.IO + NonCancellable) {
                    authService.refreshToken(inside.refreshToken, clientId = clientId)
                }
            } catch (e: SpotifyAuthException) {
                if (e.isRefreshTokenRevoked) {
                    runSuspendCatching { onCredentialsRevoked() }
                }
                throw e
            }
            val refreshed = inside.copy(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken ?: inside.refreshToken,
                expiresAtEpochMs = now() + response.expiresInSec * 1_000,
                scopes = response.scope?.split(' ')?.filter { it.isNotBlank() } ?: inside.scopes,
                clientId = clientId,
                revoked = false,
            )
            credentials = refreshed
            withContext(NonCancellable) { onCredentialsRefreshed(refreshed) }
        }
    }

    private fun Response.toSpotifyFailure(url: HttpUrl, errorBody: String? = null): Throwable {
        if (code == HTTP_TOO_MANY_REQUESTS) {
            return SpotifyRateLimitException(
                retryAfterSeconds = retryAfterSeconds(),
                endpoint = url.toString(),
            )
        }
        val body = errorBody ?: try {
            peekBody(MAX_ERROR_BODY_BYTES).string()
        } catch (_: Exception) {
            null
        }
        return SpotifyAuthException(
            code = code,
            message = "Spotify request failed: $code",
            request = spotifyRequestTemplate(request.method, url),
            reason = spotifyErrorReason(body),
            clientIdKind = clientIdKind(),
        )
    }

    private fun <T> decodeResponse(deserializer: KSerializer<T>, body: String, response: Response): T = try {
        JSON.decodeFromString(deserializer, body)
    } catch (error: SerializationException) {
        throw SpotifyResponseDecodeException(
            request = spotifyRequestTemplate(response.request.method, response.request.url),
            clientIdKind = clientIdKind(),
            cause = error,
        )
    }

    private fun clientIdKind(): SpotifyClientIdKind? =
        credentials.clientId?.let { SpotifyClientIdKind.of(it, builtInClientId) }

    private fun Response.retryAfterSeconds(): Long = header(HEADER_RETRY_AFTER)
        ?.toLongOrNull()
        ?.coerceIn(1L, MAX_RETRY_AFTER_SECONDS)
        ?: DEFAULT_RETRY_AFTER_SECONDS

    companion object {
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HEADER_RETRY_AFTER = "Retry-After"
        private const val MAX_ERROR_BODY_BYTES = 4_096L
        private const val DEFAULT_RETRY_AFTER_SECONDS = 5L
        private const val MAX_RETRY_AFTER_SECONDS = 24L * 60L * 60L
        private const val REFRESH_BUFFER_MS = 60_000L
        private const val MAX_CONCURRENT_READS = 4

        private val EMPTY_BODY = ByteArray(0).toRequestBody()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Process-wide read concurrency cap shared across rebuilt clients. */
        internal val SHARED_READ_PERMITS = Semaphore(MAX_CONCURRENT_READS)

        // encodeDefaults = false omits defaulted optional fields (e.g. description = null) in requests.
        // coerceInputValues = true maps explicit JSON nulls (e.g. `"images": null`) to Kotlin defaults.
        internal val JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}

/** Suspends on an OkHttp [Call], invoking [onResponseReceived] even if the caller already cancelled. */
private suspend fun Call.awaitResponse(onResponseReceived: (Response) -> Unit): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    onResponseReceived(response)
                    if (continuation.isActive) {
                        continuation.resume(response) { _, _, _ -> response.close() }
                    } else {
                        response.close()
                    }
                }

                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            },
        )
    }
