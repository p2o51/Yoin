package com.gpo.yoin.desktop.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap

/**
 * A Subsonic server on 127.0.0.1 for tests: it answers `ping`, `getSong`, `star`, `unstar` and `setRating`
 * for any token, keeps the stars and ratings it was given, and records every write ([writes]). [failWrites]
 * makes the writes answer Subsonic error 0, as a refusing server would.
 */
class FakeSubsonicServer(initiallyStarred: Set<String> = emptySet()) : AutoCloseable {
    data class Write(val endpoint: String, val id: String, val rating: Int? = null)

    val starred: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply { addAll(initiallyStarred) }
    val ratings = ConcurrentHashMap<String, Int>()
    val writes = CopyOnWriteArrayList<Write>()

    @Volatile
    var failWrites = false

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/rest/") { ex ->
            val endpoint = ex.requestURI.path.substringAfterLast('/').removeSuffix(".view")
            val params = ex.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }.associate {
                val (k, v) = it.split('=', limit = 2)
                URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
            }
            val id = params["id"].orEmpty()
            val body = when (endpoint) {
                "ping" -> ok("")
                "getSong" -> ok(""""song":${song(id)}""")
                "star", "unstar", "setRating" -> {
                    val rating = params["rating"]?.toIntOrNull()
                    writes += Write(endpoint, id, rating)
                    if (failWrites) {
                        failed()
                    } else {
                        when (endpoint) {
                            "star" -> starred += id
                            "unstar" -> starred -= id
                            else -> if (rating == 0) ratings.remove(id) else ratings[id] = rating ?: 0
                        }
                        ok("")
                    }
                }
                else -> failed()
            }
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    private fun song(id: String) = buildString {
        append("""{"id":"$id","title":"Song $id","artist":"Artist","album":"Album","isDir":false""")
        if (id in starred) append(""","starred":"2026-12-01T10:00:00Z"""")
        ratings[id]?.let { append(""","userRating":$it""") }
        append("}")
    }

    private fun ok(extra: String) =
        """{"subsonic-response":{"status":"ok","version":"1.16.1"${if (extra.isEmpty()) "" else ",$extra"}}}"""

    private fun failed() =
        """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":0,"message":"refused"}}}"""

    override fun close() = server.stop(0)
}
