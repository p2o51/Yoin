package com.gpo.yoin.desktop.auth

import java.io.IOException
import java.io.InputStream
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OAuth's loopback redirect (RFC 8252 §7.3) for sign-ins off the Mac (YOI-80). The Mac app gets the browser back
 * through URL schemes in its Info.plist (`yoin://`, Google's reversed client id); Windows registers none, so there
 * the browser is sent back to `http://127.0.0.1:<port><path>` and this one-shot listener takes the code (or error)
 * from it, answers with a small "you can close this tab" page and hands the query to [onRedirect] (once).
 * HarmonyOS does the same for Google Drive (harmony/lib/data/sync/auth/google_oauth.dart).
 *
 * Only 127.0.0.1 is bound (never all interfaces). Requests for other paths, or without `code` / `error` (a favicon,
 * a preconnect that sends nothing), get a 404 and the listener keeps waiting. Each connection is read on its own
 * daemon thread with a short timeout, so an idle browser connection can't hold up the real redirect. [close] stops it
 * (the sign-in finished, timed out or was cancelled).
 */
class LoopbackRedirect private constructor(
    private val server: ServerSocket,
    /** The path the redirect URI names ("/" for Google, "/callback" for Spotify). */
    val path: String,
    private val onRedirect: (Map<String, String>) -> Unit,
) : AutoCloseable {
    private val delivered = AtomicBoolean(false)

    @Volatile private var closed = false

    val port: Int get() = server.localPort

    /** What goes into the authorize request (and the token exchange) as `redirect_uri`. */
    val redirectUri: String get() = uri(port, path)

    init {
        Thread({ acceptLoop() }, "yoin-oauth-loopback").apply { isDaemon = true }.start()
    }

    private fun acceptLoop() {
        while (!closed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                break
            }
            Thread({ serve(socket) }, "yoin-oauth-loopback-conn").apply { isDaemon = true }.start()
        }
    }

    private fun serve(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = READ_TIMEOUT_MS
                val line = readRequestHead(s.getInputStream()) ?: return
                val request = parseRequestLine(line)
                val ours = request != null && request.path == path && ("code" in request.query || "error" in request.query)
                // Hand the code over before writing the page: a browser that drops the socket early must not lose it.
                if (ours && delivered.compareAndSet(false, true)) {
                    runCatching { onRedirect(request!!.query) }
                }
                val out = s.getOutputStream()
                out.write(if (ours) response(200, "OK", PAGE) else response(404, "Not Found", "Not found"))
                out.flush()
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
    }

    /** A request line's path and decoded query (`GET /callback?code=…&state=… HTTP/1.1`). */
    data class Request(val method: String, val path: String, val query: Map<String, String>)

    companion object {
        /** How long one browser connection may take to send its request head. */
        const val READ_TIMEOUT_MS = 10_000

        /** How long a loopback sign-in waits for the browser before it gives up. */
        const val SIGN_IN_TIMEOUT_MS = 5 * 60_000L

        private const val MAX_HEAD_BYTES = 16 * 1024

        private val LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        fun uri(port: Int, path: String): String = "http://127.0.0.1:$port$path"

        /**
         * Starts listening on 127.0.0.1:[port] (0: a port the OS picks). With [fallbackToAnyPort], a taken [port] falls
         * back to an OS-assigned one (Spotify accepts any loopback port for PKCE requests whose path is registered).
         * Throws [IOException] when nothing could be bound.
         */
        fun open(
            port: Int = 0,
            path: String = "/",
            fallbackToAnyPort: Boolean = false,
            onRedirect: (Map<String, String>) -> Unit,
        ): LoopbackRedirect {
            require(path.startsWith("/")) { "path must start with /" }
            val server = try {
                bind(port)
            } catch (e: BindException) {
                if (port == 0 || !fallbackToAnyPort) throw e
                bind(0)
            }
            return LoopbackRedirect(server, path, onRedirect)
        }

        private fun bind(port: Int): ServerSocket = ServerSocket().apply {
            // No SO_REUSEADDR: on Windows it would let another process share the port.
            reuseAddress = false
            try {
                bind(InetSocketAddress(LOOPBACK, port), 8)
            } catch (e: IOException) {
                close()
                throw e
            }
        }

        /** Whether [url] is a loopback redirect this listener could take (dev hooks and tests deliver it with a GET). */
        fun isLoopback(url: String): Boolean = url.startsWith("http://127.0.0.1:")

        /** Development and tests only: what a browser does with a loopback redirect — a GET. The page's status code. */
        fun deliver(url: String): Int {
            val c = URI(url).toURL().openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 5_000
            c.readTimeout = 5_000
            return try {
                c.responseCode
            } finally {
                c.disconnect()
            }
        }

        /** The request line of a request head (up to the blank line); null if the browser sent nothing. */
        internal fun readRequestHead(input: InputStream): String? {
            var total = 0
            var firstLine: String? = null
            val line = StringBuilder()
            while (total < MAX_HEAD_BYTES) {
                val b = input.read()
                if (b < 0) break
                total++
                if (b != '\n'.code) {
                    line.append(b.toChar())
                    continue
                }
                val l = line.toString().trimEnd('\r')
                line.setLength(0)
                if (firstLine == null) firstLine = l else if (l.isEmpty()) break
            }
            return (firstLine ?: line.toString()).takeIf { it.isNotBlank() }
        }

        /** `GET /callback?code=a&state=b HTTP/1.1` → (GET, /callback, {code=a, state=b}); null if malformed. */
        fun parseRequestLine(line: String): Request? {
            val parts = line.trim().split(' ')
            if (parts.size < 2 || !parts[1].startsWith("/")) return null
            val target = parts[1]
            val path = target.substringBefore('?')
            val rawQuery = if ('?' in target) target.substringAfter('?') else ""
            return Request(parts[0], path, parseQuery(rawQuery))
        }

        /** `a=1&b=x%20y` → {a=1, b=x y}; the first of a repeated key wins. */
        fun parseQuery(raw: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (pair in raw.split('&')) {
                if (pair.isEmpty()) continue
                val k = pair.substringBefore('=')
                val v = if ('=' in pair) pair.substringAfter('=') else ""
                val key = runCatching { URLDecoder.decode(k, Charsets.UTF_8) }.getOrNull() ?: continue
                val value = runCatching { URLDecoder.decode(v, Charsets.UTF_8) }.getOrNull() ?: continue
                out.putIfAbsent(key, value)
            }
            return out
        }

        private fun response(code: Int, reason: String, body: String): ByteArray {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 $code $reason\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
            return head.toByteArray(Charsets.US_ASCII) + bytes
        }

        /** What the browser shows once it's back: nothing to do there but close the tab. */
        internal const val PAGE =
            "<!doctype html><html><head><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Yoin</title></head>" +
                "<body style=\"font-family:'Segoe UI',system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;" +
                "justify-content:center;height:90vh;margin:0;color:#1d1b20\">" +
                "<h1 style=\"font-weight:500;margin:0 0 8px\">Yoin</h1>" +
                "<p style=\"margin:0;font-size:16px\">You can close this tab and go back to Yoin.</p></body></html>"
    }
}
