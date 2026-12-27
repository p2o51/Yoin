package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.subsonic.platformHttpEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.DeserializationStrategy
import kotlin.coroutines.cancellation.CancellationException

internal class PlexReply(
    val status: Int,
    val text: String,
    val path: String,
    /** Paging as the headers tell it; the body usually says the same. */
    val offset: Int? = null,
    val totalSize: Int? = null,
) {
    /** The parser's own message quotes the answer, which can hold tokens: it is not passed on. */
    fun <T> read(serializer: DeserializationStrategy<T>): T = try {
        PlexJson.decodeFromString(serializer, text)
    } catch (e: Throwable) {
        throw notPlex()
    }

    fun container(): ContainerDto = read(EnvelopeDto.serializer()).container ?: throw notPlex()

    fun notPlex() = PlexException(PlexErrorKind.PARSE, "Not a Plex answer from $path", status)
}

/** The one place a request leaves from: Plex's headers, the no-token-over-http rule, and errors without secrets. */
internal class PlexHttp(private val identity: PlexIdentity, engine: HttpClientEngine?) {

    private val http = HttpClient(engine ?: platformHttpEngine()) {
        expectSuccess = false
        // A redirect would carry X-Plex-Token to wherever it points.
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
        }
    }

    suspend fun send(
        method: HttpMethod,
        url: String,
        token: PlexToken?,
        headers: Map<String, String> = emptyMap(),
        accept: String = "application/json",
        timeoutMs: Long? = null,
    ): PlexReply {
        val path = PlexAddressRules.pathAndQuery(url)?.substringBefore('?').orEmpty().ifEmpty { "/" }
        if (token != null && !PlexAddressRules.mayCarryToken(url)) {
            throw PlexException(PlexErrorKind.INSECURE_ADDRESS, "No token over plain http outside the local network")
        }
        val reply = try {
            val response = http.request(url) {
                this.method = method
                identity.headers.forEach { (name, value) -> header(name, value) }
                headers.forEach { (name, value) -> header(name, value) }
                header("Accept", accept)
                token?.let { header(PlexSecrets.TOKEN, it.value) }
                timeoutMs?.let {
                    timeout {
                        connectTimeoutMillis = it
                        requestTimeoutMillis = it
                    }
                }
            }
            PlexReply(
                status = response.status.value,
                text = response.bodyAsText(),
                path = path,
                offset = response.headers["X-Plex-Container-Start"]?.toIntOrNull(),
                totalSize = response.headers["X-Plex-Container-Total-Size"]?.toIntOrNull(),
            )
        } catch (e: Throwable) {
            // Ours to stop, or Ktor stopping itself over a timeout: only the first is a cancellation.
            if (e is CancellationException) currentCoroutineContext().ensureActive()
            throw networkFailure(e, path, token)
        }
        if (reply.status !in 200..299) throw httpFailure(reply)
        return reply
    }

    fun close() = http.close()

    private fun networkFailure(e: Throwable, path: String, token: PlexToken?): PlexException {
        if (generateSequence(e) { it.cause }.take(MAX_CAUSES).any(::isTimeout)) {
            return PlexException(PlexErrorKind.TIMEOUT, "No answer in time from $path")
        }
        val said = e.message ?: e::class.simpleName ?: "Network error"
        val clean = token?.value?.takeIf { it.isNotEmpty() }?.let { said.replace(it, "REDACTED") } ?: said
        return PlexException(PlexErrorKind.NETWORK, clean)
    }

    private fun isTimeout(e: Throwable): Boolean =
        e is HttpRequestTimeoutException || e is ConnectTimeoutException || e is SocketTimeoutException

    private fun httpFailure(reply: PlexReply): PlexException {
        val kind = when (reply.status) {
            // 498: a token that ran out, as Plex's newer short-lived ones do.
            401, 498 -> PlexErrorKind.UNAUTHORIZED
            403 -> PlexErrorKind.FORBIDDEN
            404 -> PlexErrorKind.NOT_FOUND
            429 -> PlexErrorKind.RATE_LIMITED
            // The documented start-up answer; a proxy's 503 has no such body.
            503 -> if ("Maintenance" in reply.text) PlexErrorKind.MAINTENANCE else PlexErrorKind.HTTP
            else -> PlexErrorKind.HTTP
        }
        return PlexException(kind, "HTTP ${reply.status} from ${reply.path}", reply.status)
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val REQUEST_TIMEOUT_MS = 30_000L
        const val MAX_CAUSES = 5
    }
}

internal fun plexQuery(params: List<Pair<String, String>>): String =
    params.joinToString("&") { (name, value) -> name.encodeURLParameter() + "=" + value.encodeURLParameter() }
