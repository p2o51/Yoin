package com.gpo.yoin.data.remote.chatgpt

import kotlinx.coroutines.CompletableDeferred
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The OAuth callback listener: 127.0.0.1 only, one answer to `/auth/callback`, then closed.
 *
 * Each connection gets its own thread, because browsers open spare connections and leave them silent; one of
 * those must not hold up the real request. Requests for anything else (favicon.ico) get a 404 and don't count.
 */
class LoopbackServer private constructor(private val socket: ServerSocket) : Closeable {
    val port: Int = socket.localPort
    val redirectUri = "http://127.0.0.1:$port${SiwcConfig.CALLBACK_PATH}"

    private val result = CompletableDeferred<Map<String, String>>()
    private val answered = AtomicBoolean()
    private val slots = Semaphore(8)

    /** Waits for the browser. [page] gets the callback's parameters and returns the HTML the browser shows. */
    suspend fun await(page: (Map<String, String>) -> String): Map<String, String> {
        thread(name = "siwc-loopback", isDaemon = true) { acceptLoop(page) }
        try {
            return result.await()
        } finally {
            close()
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    private fun acceptLoop(page: (Map<String, String>) -> String) {
        while (!result.isCompleted) {
            val connection = try {
                socket.accept()
            } catch (_: IOException) {
                result.completeExceptionally(SiwcException("loopback_closed"))
                return
            }
            if (!slots.tryAcquire()) {
                runCatching { connection.close() }
                continue
            }
            thread(name = "siwc-loopback-request", isDaemon = true) {
                try {
                    connection.use { serve(it, page) }
                } catch (_: IOException) {
                    // The browser went away; the next request may still be the callback.
                } finally {
                    slots.release()
                }
            }
        }
    }

    private fun serve(connection: Socket, page: (Map<String, String>) -> String) {
        connection.soTimeout = 10_000
        val head = readHead(connection) ?: return
        val lines = head.split("\r\n")
        val request = lines.first().split(' ')
        val host = lines.drop(1).firstOrNull { it.startsWith("host:", ignoreCase = true) }?.substringAfter(':')?.trim()
        // A page elsewhere pointing its own name at 127.0.0.1 is not our redirect.
        if (request.size != 3 || host != "127.0.0.1:$port") return reply(connection, "400 Bad Request", "")
        val (method, target) = request
        if (target.substringBefore('?') != SiwcConfig.CALLBACK_PATH) return reply(connection, "404 Not Found", "")
        if (method != "GET") return reply(connection, "405 Method Not Allowed", "")
        if (!answered.compareAndSet(false, true)) return reply(connection, "410 Gone", "")

        val parameters = parseQuery(target.substringAfter('?', ""))
        try {
            reply(connection, "200 OK", if (parameters == null) "" else page(parameters))
        } catch (_: IOException) {
            // The code has arrived; that the browser didn't wait for its page changes nothing.
        }
        if (parameters == null) {
            result.completeExceptionally(SiwcException("callback_malformed"))
        } else {
            result.complete(parameters)
        }
    }

    private fun readHead(connection: Socket): String? {
        val input = connection.getInputStream()
        val bytes = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(2048)
        while (bytes.size() < 32 * 1024) {
            val n = input.read(chunk)
            if (n < 0) return null
            bytes.write(chunk, 0, n)
            val text = bytes.toString("ISO-8859-1")
            val end = text.indexOf("\r\n\r\n")
            if (end >= 0) return text.substring(0, end)
        }
        return null
    }

    private fun reply(connection: Socket, status: String, html: String) {
        val body = html.toByteArray()
        val head = "HTTP/1.1 $status\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\r\n" +
            "Connection: close\r\n\r\n"
        connection.getOutputStream().run {
            write(head.toByteArray() + body)
            flush()
        }
    }

    companion object {
        /** [preferred] if it is free, else any free port. */
        fun open(preferred: Int): LoopbackServer {
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            for (port in listOf(preferred, 0)) {
                val socket = ServerSocket()
                try {
                    socket.bind(InetSocketAddress(loopback, port), 8)
                    return LoopbackServer(socket)
                } catch (_: IOException) {
                    socket.close()
                }
            }
            throw SiwcException("port_unavailable")
        }

        /** Null when a parameter comes twice or can't be decoded. */
        internal fun parseQuery(query: String): Map<String, String>? {
            val result = mutableMapOf<String, String>()
            for (pair in query.split('&').filter { it.isNotEmpty() }) {
                val (name, value) = try {
                    URLDecoder.decode(pair.substringBefore('='), "UTF-8") to
                        URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                } catch (_: IllegalArgumentException) {
                    return null
                }
                if (result.put(name, value) != null) return null
            }
            return result
        }
    }
}
