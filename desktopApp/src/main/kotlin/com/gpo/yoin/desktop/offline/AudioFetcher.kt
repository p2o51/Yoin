package com.gpo.yoin.desktop.offline

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

/** Fetches one song's stream into a file. */
fun interface AudioFetcher {
    /**
     * Writes [url]'s body to [dest] (replacing it), calling [onProgress] with the bytes so far and the length when the
     * server gives one. Returns the response's content type. Throws on an HTTP error, a Subsonic error reply (JSON or
     * XML where audio was asked for) or a dropped connection; a cancelled coroutine stops at the next chunk.
     */
    suspend fun fetch(url: String, dest: Path, onProgress: (bytes: Long, total: Long?) -> Unit): String?
}

/** [AudioFetcher] over the JDK's HTTP client (the desktop app's own: no extra dependency). */
class JdkAudioFetcher : AudioFetcher {
    /** Made on the first fetch: an app (or a test) that never downloads starts no HTTP client. */
    private val client: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }

    override suspend fun fetch(url: String, dest: Path, onProgress: (bytes: Long, total: Long?) -> Unit): String? {
        val request = HttpRequest.newBuilder(URI(url)).GET().timeout(Duration.ofMinutes(10)).build()
        // Interruptible: a cancelled download (removed, or the app quitting) drops the request at once instead of
        // holding a download slot until the server answers, then writing the part file a new download may be using.
        val response = runInterruptible { client.send(request, HttpResponse.BodyHandlers.ofInputStream()) }
        val type = response.headers().firstValue("Content-Type").orElse(null)
        response.body().use { body ->
            if (response.statusCode() !in 200..299) throw IOException("HTTP ${response.statusCode()}")
            // Subsonic answers an error (no such song, not allowed) as a JSON or XML document with 200.
            val t = type?.substringBefore(';')?.trim()?.lowercase()
            if (t != null && (t.endsWith("/json") || t.endsWith("/xml") || t.startsWith("text/"))) throw IOException("Not audio: $t")
            val total = response.headers().firstValueAsLong("Content-Length").orElse(-1L).takeIf { it > 0 }
            Files.newOutputStream(dest).use { out ->
                val buf = ByteArray(64 * 1024)
                var bytes = 0L
                var lastReport = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = body.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    bytes += n
                    if (bytes - lastReport >= REPORT_EVERY || (total != null && bytes >= total)) {
                        lastReport = bytes
                        onProgress(bytes, total)
                    }
                }
                onProgress(bytes, total)
                if (bytes == 0L) throw IOException("Empty stream")
            }
        }
        return type
    }

    private companion object {
        const val REPORT_EVERY = 256L * 1024
    }
}
