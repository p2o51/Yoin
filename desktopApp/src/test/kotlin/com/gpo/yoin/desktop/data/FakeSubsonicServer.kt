package com.gpo.yoin.desktop.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap

/**
 * A Subsonic server on 127.0.0.1 for tests: it answers `ping`, `getSong`, `star`, `unstar`, `setRating`,
 * `getPlaylists`, `updatePlaylist` (songIdToAdd) and `createPlaylist` for any token, keeps the stars, ratings and
 * playlists it was given, and records every write ([writes], [playlistWrites]). [failWrites] makes the writes
 * answer Subsonic error 0, as a refusing server would. [playlists]: id → (name, owner, songs).
 */
class FakeSubsonicServer(initiallyStarred: Set<String> = emptySet()) : AutoCloseable {
    data class Write(val endpoint: String, val id: String, val rating: Int? = null)

    val starred: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply { addAll(initiallyStarred) }
    val ratings = ConcurrentHashMap<String, Int>()
    val writes = CopyOnWriteArrayList<Write>()

    data class Playlist(val name: String, val owner: String, val songs: MutableList<String> = CopyOnWriteArrayList())
    data class PlaylistWrite(val endpoint: String, val playlistId: String?, val name: String?, val songs: List<String>)

    val playlists = java.util.concurrent.ConcurrentSkipListMap<String, Playlist>()
    val playlistWrites = CopyOnWriteArrayList<PlaylistWrite>()

    @Volatile
    var failWrites = false

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/rest/") { ex ->
            val endpoint = ex.requestURI.path.substringAfterLast('/').removeSuffix(".view")
            val pairs = ex.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }.map {
                val (k, v) = it.split('=', limit = 2)
                URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
            }
            val params = pairs.toMap()
            fun all(key: String) = pairs.filter { it.first == key }.map { it.second }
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
                "getPlaylists" -> ok(""""playlists":{"playlist":[${playlists.entries.joinToString(",") { (id, p) -> playlistJson(id, p) }}]}""")
                "updatePlaylist" -> {
                    val id = params["playlistId"].orEmpty()
                    playlistWrites += PlaylistWrite("updatePlaylist", id, null, all("songIdToAdd"))
                    val p = playlists[id]
                    when {
                        failWrites || p == null -> failed()
                        else -> { p.songs += all("songIdToAdd"); ok("") }
                    }
                }
                "createPlaylist" -> {
                    val name = params["name"].orEmpty()
                    playlistWrites += PlaylistWrite("createPlaylist", null, name, all("songId"))
                    if (failWrites) {
                        failed()
                    } else {
                        val id = "pl-new-${playlists.size + 1}"
                        val p = Playlist(name, "demo").also { it.songs += all("songId") }
                        playlists[id] = p
                        ok(""""playlist":${playlistJson(id, p)}""")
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

    private fun playlistJson(id: String, p: Playlist) =
        """{"id":"$id","name":"${p.name}","owner":"${p.owner}","public":false,"songCount":${p.songs.size},"duration":0,"coverArt":"$id"}"""

    private fun ok(extra: String) =
        """{"subsonic-response":{"status":"ok","version":"1.16.1"${if (extra.isEmpty()) "" else ",$extra"}}}"""

    private fun failed() =
        """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":0,"message":"refused"}}}"""

    override fun close() = server.stop(0)
}
