package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.time.Duration
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Sign in with ChatGPT for open-source apps ("token sharing"), as documented at
 * https://developers.openai.com/siwc/token-sharing-open-source (read 2026-12-30). Nothing in this package
 * touches Android (ChatGptPackageTest), so all of it runs in JVM tests against a local fake server.
 */
data class SiwcConfig(
    /** `agent_name_hint`: "Your app's actual name … Use it consistently across installations". */
    val appName: String,
    val issuer: String = "https://auth.openai.com",
    val authorizeUrl: String = "https://auth.openai.com/api/accounts/authorize",
    val tokenUrl: String = "https://auth.openai.com/api/accounts/oauth/token",
    val discoveryUrl: String = "https://auth.openai.com/.well-known/openid-configuration",
    /** What the discovery document says today; used when it can't be read. */
    val revokeUrl: String = "https://auth.openai.com/api/accounts/oauth/revoke",
    val jwksUrl: String = "https://auth.openai.com/.well-known/jwks.json",
    val apiBase: String = "https://api.openai.com/v1",
    /** The docs' example port. Any other free port is allowed: "only the port may vary". */
    val loopbackPort: Int = 1455,
    /** "The recommended timeout for the sign-in transaction is at least 10 minutes." */
    val signInTimeoutMs: Long = 10 * 60_000L,
    /** Waits between the tries of a revocation that met a network failure or a 5xx. */
    val revokeBackoffMs: List<Long> = listOf(1_000, 3_000)
) {
    companion object {
        /** The registration entry point; never the client id to save or to exchange a code with. */
        const val DYNAMIC_CLIENT = "dynamic_agent_client"
        const val RESOURCE = "https://api.openai.com/v1"
        const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
        const val SCOPES = "openid profile email offline_access resource.invoke $PLAN_SCOPE"
        const val CALLBACK_PATH = "/auth/callback"
    }
}

/**
 * The only exception this package throws. It carries machine-readable codes and never a server's text or a cause:
 * parser and socket messages can quote what they were reading, and that may be a token.
 */
class SiwcException(
    val code: String,
    val http: Int? = null,
    val requestId: String? = null,
    /** The saved login is gone or unusable; only a new sign-in helps. */
    val loginRequired: Boolean = false,
    /** The request's field a 400 is about ("inspect `error.param`"), like `tools[0].type`. */
    val param: String? = null
) : Exception(
    buildString {
        append(code)
        http?.let { append(" HTTP ").append(it) }
        requestId?.let { append(" request ").append(it) }
    }
)

/** Lets through what looks like a code, and nothing long or odd enough to be a secret or an address. */
internal fun safeCode(raw: String?, fallback: String): String =
    raw?.takeIf { it.length in 1..64 && it.matches(Regex("[A-Za-z][A-Za-z0-9_.-]*")) } ?: fallback

internal fun parseObject(text: String): JsonObject? =
    try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }

internal fun JsonElement?.string(name: String): String? =
    ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.contentOrNull

internal class Reply(val status: Int, val body: String, val requestId: String?) {
    val ok get() = status in 200..299

    /** OAuth's `{"error":"code"}`, the API's `{"error":{"code":…}}`, or a body with neither (`{"detail":…}`). */
    fun failure(fallback: String): SiwcException {
        val json = parseObject(body)
        val nested = json?.get("error")
        val raw = nested.string("code") ?: json.string("error") ?: nested.string("type") ?: json.string("code")
        val param = nested.string("param")?.takeIf { it.length <= 64 && it.matches(Regex("[A-Za-z0-9_.\\[\\]]+")) }
        return SiwcException(safeCode(raw, fallback), status, requestId, param = param)
    }
}

/**
 * No redirects, no pooled connections and no silent resending: OkHttp repeating a refresh by itself would spend
 * a rotating token twice.
 */
fun siwcHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
    .connectTimeout(Duration.ofSeconds(15))
    .readTimeout(Duration.ofSeconds(30))
    .callTimeout(Duration.ofSeconds(45))
    .build()

internal fun networkCode(e: IOException): String = when (e) {
    is UnknownHostException -> "network_dns"
    is InterruptedIOException -> "network_timeout"
    is SSLException -> "network_tls"
    is ConnectException -> "network_connect"
    else -> "network_io"
}

/** Runs [request] and hands the response to [read] on OkHttp's thread; cancelling the coroutine cancels the call. */
internal suspend fun <T> OkHttpClient.run(request: Request, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                continuation.resumeWithException(SiwcException(networkCode(e)))

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use(read) }
                result.fold(continuation::resume) { e ->
                    continuation.resumeWithException(
                        when (e) {
                            is SiwcException -> e
                            is IOException -> SiwcException(networkCode(e))
                            else -> SiwcException("internal_${safeCode(e.javaClass.simpleName, "error")}")
                        }
                    )
                }
            }
        })
    }

internal fun Response.toReply(): Reply {
    val source = body.source()
    source.request(MAX_BODY)
    val size = minOf(source.buffer.size, MAX_BODY)
    return Reply(code, source.readUtf8(size), requestId())
}

internal fun Response.requestId(): String? =
    header("x-request-id")?.takeIf { it.length <= 80 && it.matches(Regex("[A-Za-z0-9_-]+")) }

private const val MAX_BODY = 1L shl 20
