package com.gpo.yoin.data.remote.applemusic

import com.gpo.yoin.perf.YoinPerfHttp
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Fetches a signed developer JWT from HTTPS token services; never receives a .p8 key.
 *
 * [endpoints] are one service's addresses, asked in order until one hands out a usable token: any failure of one,
 * no connection, an HTTP error or an answer that is no token, goes on to the next. Only Yoin's own service has more
 * than one; a user's own keeps its single address, no [store], and its token until that expires.
 */
class AppleMusicDeveloperTokenProvider(
    private val endpoints: List<HttpUrl>,
    transport: OkHttpClient = com.gpo.yoin.data.remote.YoinNetworkCore.apiClient,
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
    private val store: AppleMusicDeveloperTokenStore? = null,
    private val timeouts: Timeouts = Timeouts(),
) {
    constructor(
        endpoint: HttpUrl,
        transport: OkHttpClient = com.gpo.yoin.data.remote.YoinNetworkCore.apiClient,
        nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
    ) : this(listOf(endpoint), transport, nowEpochSeconds)

    /**
     * How long an address with another after it may take: a dead one is given up at [connectMillis], one that
     * connects and then stalls at [answerMillis]. All addresses together stay within [totalMillis], what one had
     * before there was a second, so callers' own timeouts still fit.
     */
    class Timeouts(val connectMillis: Long = 4_000, val answerMillis: Long = 8_000, val totalMillis: Long = 20_000)

    private val http = transport.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(timeouts.totalMillis, TimeUnit.MILLISECONDS)
        .apply { YoinPerfHttp.interceptor()?.let(::addInterceptor) } // debug-only timing; never the query
        .build()
    private val quickHttp = http.newBuilder().connectTimeout(timeouts.connectMillis, TimeUnit.MILLISECONDS).build()
    private val mutex = Mutex()
    private var cached: CachedDeveloperToken? = null
    private var storeRead = false
    private var replacedAt: Long? = null

    init {
        require(endpoints.isNotEmpty())
        endpoints.forEach { endpoint ->
            require(endpoint.isHttps || endpoint.host in setOf("localhost", "127.0.0.1", "::1")) {
                "Apple Music token endpoint must use HTTPS"
            }
            require(endpoint.username.isEmpty() && endpoint.password.isEmpty())
        }
    }

    /**
     * The cached token while it has more than [minValiditySeconds] left, else the service's. What the service hands
     * out only has to have more than a minute left: it decides when to sign a new JWT (ours does once its own has
     * five minutes left), so asking again would get the same one, and a short token still serves the request at
     * hand where an error would fail it.
     */
    suspend fun token(minValiditySeconds: Long = 60): String = mutex.withLock {
        if (!storeRead) {
            cached = withContext(Dispatchers.IO) { store?.read() }
            storeRead = true
        }
        cached?.takeIf { it.hasLeft(minValiditySeconds, nowEpochSeconds()) }?.let { return@withLock it.token }
        val fetched = withContext(Dispatchers.IO) { fetch().also { store?.write(it) } }
        cached = fetched
        fetched.token
    }

    /**
     * Apple answered 401 to [rejected]: drops it, here and in the store. True when [token] may now give another one,
     * so the request is worth sending once more. A replacement refused as well within [REPLACE_AGAIN_S] is kept: the
     * fault isn't that one token's, and every request would ask the service again.
     */
    suspend fun reject(rejected: String): Boolean = mutex.withLock {
        if (endpoints.size == 1) return@withLock false
        if (cached?.token != rejected) return@withLock true // a parallel request already dropped it
        val now = nowEpochSeconds()
        if (replacedAt?.let { now - it in 0 until REPLACE_AGAIN_S } == true) return@withLock false
        replacedAt = now
        forget()
        true
    }

    /** Forgets the token, here and in the store. */
    suspend fun clear() = mutex.withLock { forget() }

    private suspend fun forget() {
        cached = null
        storeRead = true
        withContext(Dispatchers.IO) { store?.clear() }
    }

    private suspend fun fetch(): CachedDeveloperToken {
        var failure: IOException? = null
        val startedAt = System.nanoTime()
        endpoints.forEachIndexed { index, endpoint ->
            val last = index == endpoints.lastIndex
            val spent = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            val limit = (timeouts.totalMillis - spent).let { if (last) it else minOf(it, timeouts.answerMillis) }
            try {
                return fetch(endpoint, if (last) http else quickHttp, limit)
            } catch (e: IOException) {
                failure?.let(e::addSuppressed)
                failure = e
            }
        }
        throw checkNotNull(failure)
    }

    private suspend fun fetch(endpoint: HttpUrl, client: OkHttpClient, limitMillis: Long): CachedDeveloperToken {
        val call = client.newCall(Request.Builder().url(endpoint).header("Accept", "application/json").build())
        // Not only the call's own timeout: that one can't interrupt a DNS lookup that hangs.
        val token = withTimeoutOrNull(limitMillis) { call.executeCancellable { it.use(::developerToken) } }
            ?: throw IOException("Developer token service timed out")
        val claims = developerTokenClaims(token)
            ?: throw IOException("Developer token service returned an invalid token")
        val now = nowEpochSeconds()
        // On a clock that runs behind, `exp` alone would keep the token past its end: no longer than its lifetime.
        val expiresAt = claims.issuedAt?.let { minOf(claims.expiresAt, now + claims.expiresAt - it) } ?: claims.expiresAt
        if (expiresAt <= now + 60) throw IOException("Developer token is expired or expires too soon")
        return CachedDeveloperToken(token, fetchedAt = now, expiresAt = expiresAt)
    }

    private fun developerToken(response: Response): String {
        if (response.code != 200) throw IOException("Developer token service unavailable (${response.code})")
        val body = response.body.string()
        return try {
            Json.parseToJsonElement(body).jsonObject["developerToken"]?.jsonPrimitive?.contentOrNull
        } catch (_: IllegalArgumentException) {
            // JSON parser errors may quote the token service's response body.
            throw IOException("Developer token service returned an invalid response")
        } ?: throw IOException("Developer token service returned no token")
    }

    private companion object {
        const val REPLACE_AGAIN_S = 60L
    }
}

private class DeveloperTokenClaims(val issuedAt: Long?, val expiresAt: Long)

/**
 * The `exp` (epoch seconds) of an ES256 developer JWT, or null for anything else. Only a freshness/shape check:
 * Apple verifies the signature.
 */
fun developerTokenExpiry(token: String): Long? = developerTokenClaims(token)?.expiresAt

private fun developerTokenClaims(token: String): DeveloperTokenClaims? = runCatching {
    val parts = token.split('.')
    require(parts.size == 3 && parts.all { it.isNotBlank() })
    val header = Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(parts[0]))).jsonObject
    require(header["alg"]?.jsonPrimitive?.contentOrNull == "ES256")
    val payload = Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(parts[1]))).jsonObject
    DeveloperTokenClaims(
        issuedAt = payload["iat"]?.jsonPrimitive?.longOrNull,
        expiresAt = requireNotNull(payload["exp"]?.jsonPrimitive?.longOrNull),
    )
}.getOrNull()
