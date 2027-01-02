package com.gpo.yoin.desktop.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap

/**
 * A Subsonic server on 127.0.0.1 for tests: it answers `ping`, `getSong`, `star`, `unstar`, `setRating`,
 * `getPlaylists`, `getPlaylist`, `updatePlaylist` (songIdToAdd, songIndexToRemove), `createPlaylist` and
 * `deletePlaylist` for any token, keeps the stars, ratings and playlists it was given, and records every write
 * ([writes], [playlistWrites]). [failWrites] makes the writes
 * answer Subsonic error 0, as a refusing server would. [playlists]: id → (name, owner, songs).
 */
class FakeSubsonicServer(initiallyStarred: Set<String> = emptySet()) : AutoCloseable {
    data class Write(val endpoint: String, val id: String, val rating: Int? = null)

    val starred: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply { addAll(initiallyStarred) }
    val ratings = ConcurrentHashMap<String, Int>()
    val writes = CopyOnWriteArrayList<Write>()

    data class Playlist(val name: String, val owner: String, val songs: MutableList<String> = CopyOnWriteArrayList(), val changed: String? = null)
    data class PlaylistWrite(val endpoint: String, val playlistId: String?, val name: String?, val songs: List<String>, val removedIndexes: List<Int> = emptyList())

    val playlists = java.util.concurrent.ConcurrentSkipListMap<String, Playlist>()
    val playlistWrites = CopyOnWriteArrayList<PlaylistWrite>()

    @Volatile
    var failWrites = false

    /** `createShare` calls' id lists, in order. */
    val shareCalls = CopyOnWriteArrayList<List<String>>()

    /** `createShare` refuses (Subsonic error 50) for these ids (a playlist the server won't share), or for everything. */
    val shareRefusedIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    var sharesOff = false

    /** Albums `getAlbumList2` lists ("al-0000"…, newest first for type=newest), each with [songsPerAlbum] songs. */
    @Volatile
    var albumCount = 0

    @Volatile
    var songsPerAlbum = 3

    /** `getAlbumList2` type=newest lists only the first this many (Home's Recently Added); null = every album. */
    @Volatile
    var newestCount: Int? = null

    /** `getAlbum` waits for this to open before it answers (a server across a slow network); null: at once. */
    @Volatile
    var albumGate: java.util.concurrent.CountDownLatch? = null

    /**
     * `getCoverArt` answers a made-up cover (a two-tone PNG, its hues from the id) instead of an error, so screenshots
     * show covers (YOI-93's boards).
     */
    @Volatile
    var coverArt = false

    /** Every `getAlbum` request's id. */
    val albumCalls = CopyOnWriteArrayList<String>()

    /** Every `getAlbumList2` request's (type, offset, size). */
    val albumListCalls = CopyOnWriteArrayList<Triple<String, Int, Int>>()

    /** Every `getSong` request's id. */
    val songCalls = CopyOnWriteArrayList<String>()

    /** `getSong` waits for this to open before it answers; null: at once. */
    @Volatile
    var songGate: java.util.concurrent.CountDownLatch? = null

    /** What `getSong` says of a song besides its title and artist, as raw JSON fields by id (`"coverArt":"al-0000"`). */
    val songLooks = ConcurrentHashMap<String, String>()

    private fun albumId(i: Int) = "al-%04d".format(i)

    /** Optional per album: its name, artist, song titles and raw JSON fields added to the album (`"releaseDate":{…}`). */
    data class AlbumLook(val name: String, val artist: String, val songs: List<String> = emptyList(), val extraJson: String = "")

    val looks = ConcurrentHashMap<String, AlbumLook>()

    /** Songs the server marks explicit (OpenSubsonic `explicitStatus`). */
    val explicitSongs: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The OpenSubsonic extensions `getOpenSubsonicExtensions` lists; empty = a plain Subsonic server (an error). */
    val extensions: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Every `getOpenSubsonicExtensions` call, and every `reportPlayback` call's (mediaId, state, positionMs, ignoreScrobble). */
    @Volatile var extensionCalls = 0
    val playbackReports = CopyOnWriteArrayList<List<String?>>()

    /** `getCoverArt` answers a generated PNG (a two-tone gradient picked from the id) instead of an error. */
    @Volatile var covers = false

    private fun coverPng(id: String): ByteArray {
        val r = java.util.Random(id.hashCode().toLong() * 7919)
        val top = java.awt.Color.getHSBColor(r.nextFloat(), 0.55f, 0.45f)
        val bottom = java.awt.Color.getHSBColor(r.nextFloat(), 0.45f, 0.85f)
        val n = 240
        val img = java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.paint = java.awt.GradientPaint(0f, 0f, top, 0f, n.toFloat(), bottom)
        g.fillRect(0, 0, n, n)
        g.color = java.awt.Color(0xF6, 0xEB, 0xC8)
        g.fillOval(n / 2 - 36, n / 2 - 36, 72, 72)
        g.dispose()
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    /** The one artist every album belongs to (`ar-1`): its name, for getArtists / getArtist / search3. */
    var artistName = "Artist"

    private fun albumJson(i: Int, withSongs: Boolean = false) = buildString {
        val look = looks[albumId(i)]
        val name = look?.name ?: "Album ${albumId(i)}"
        val artist = look?.artist ?: "Artist"
        append("""{"id":"${albumId(i)}","name":"$name","artist":"$artist","artistId":"ar-1","coverArt":"${albumId(i)}","songCount":$songsPerAlbum""")
        look?.extraJson?.takeIf(String::isNotEmpty)?.let { append(",").append(it) }
        if (withSongs) {
            append(""","song":[""")
            append((1..songsPerAlbum).joinToString(",") { n ->
                val title = look?.songs?.getOrNull(n - 1) ?: "Song $n"
                val explicit = if ("${albumId(i)}-$n" in explicitSongs) ""","explicitStatus":"explicit"""" else ""
                """{"id":"${albumId(i)}-$n","title":"$title","artist":"$artist","album":"$name","albumId":"${albumId(i)}","track":$n,"isDir":false,"duration":${180 + n * 17},"suffix":"flac","bitRate":980$explicit}"""
            })
            append("]")
        }
        append("}")
    }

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
            if (endpoint == "getCoverArt" && (covers || coverArt)) {
                // Each test's own generator: HomeCardsUiTest's gradient ([covers]) or YOI-93's boards ([coverArt]).
                val png = if (covers) coverPng(id) else cover(id, params["size"]?.toIntOrNull()?.coerceIn(32, 600) ?: 300)
                ex.responseHeaders.add("Content-Type", "image/png")
                ex.sendResponseHeaders(200, png.size.toLong())
                ex.responseBody.use { it.write(png) }
                return@createContext
            }
            val body = when (endpoint) {
                "ping" -> ok("")
                "getOpenSubsonicExtensions" -> {
                    extensionCalls++
                    if (extensions.isEmpty()) failed() else ok(""""openSubsonicExtensions":[${extensions.joinToString(",") { "{\"name\":\"$it\",\"versions\":[1]}" }}]""")
                }
                "reportPlayback" -> {
                    playbackReports += listOf(params["mediaId"], params["state"], params["positionMs"], params["ignoreScrobble"])
                    ok("")
                }
                "getAlbumList2" -> {
                    val offset = params["offset"]?.toInt() ?: 0
                    val size = (params["size"]?.toInt() ?: 10).coerceAtMost(500)
                    albumListCalls += Triple(params["type"].orEmpty(), offset, size)
                    val count = if (params["type"] == "newest") newestCount ?: albumCount else albumCount
                    val range = (offset until (offset + size).coerceAtMost(count))
                    ok(""""albumList2":{"album":[${range.joinToString(",") { albumJson(it) }}]}""")
                }
                "getAlbum" -> {
                    albumCalls += id
                    albumGate?.await(10, java.util.concurrent.TimeUnit.SECONDS)
                    id.removePrefix("al-").toIntOrNull()?.takeIf { it < albumCount }?.let { ok(""""album":${albumJson(it, withSongs = true)}""") } ?: failed()
                }
                "getSong" -> {
                    songCalls += id
                    songGate?.await(10, java.util.concurrent.TimeUnit.SECONDS)
                    ok(""""song":${song(id)}""")
                }
                "getArtists" -> ok(""""artists":{"index":[{"name":"A","artist":[{"id":"ar-1","name":"$artistName","albumCount":$albumCount${if ("ar-1" in starred) ",\"starred\":\"2026-12-01T10:00:00Z\"" else ""}}]}]}""")
                "getArtist" -> if (id == "ar-1") {
                    ok(""""artist":{"id":"ar-1","name":"$artistName","albumCount":$albumCount${if ("ar-1" in starred) ",\"starred\":\"2026-12-01T10:00:00Z\"" else ""},"album":[${(0 until albumCount).joinToString(",") { albumJson(it) }}]}""")
                } else failed()
                "search3" -> {
                    val q = params["query"].orEmpty().lowercase().split(' ').filter(String::isNotBlank)
                    fun hit(text: String) = q.isNotEmpty() && q.all { text.lowercase().contains(it) }
                    val albums = (0 until albumCount).filter { i -> hit((looks[albumId(i)]?.name ?: "Album ${albumId(i)}") + " " + (looks[albumId(i)]?.artist ?: "Artist")) }
                    val songs = (0 until albumCount).flatMap { i ->
                        val look = looks[albumId(i)]
                        (1..songsPerAlbum).filter { n -> hit((look?.songs?.getOrNull(n - 1) ?: "Song $n") + " " + (look?.artist ?: "Artist")) }.map { n ->
                            val title = look?.songs?.getOrNull(n - 1) ?: "Song $n"
                            """{"id":"${albumId(i)}-$n","title":"$title","artist":"${look?.artist ?: "Artist"}","album":"${look?.name ?: "Album ${albumId(i)}"}","albumId":"${albumId(i)}","coverArt":"${albumId(i)}","isDir":false,"duration":200}"""
                        }
                    }
                    ok(""""searchResult3":{"song":[${songs.joinToString(",")}],"album":[${albums.joinToString(",") { albumJson(it) }}]}""")
                }
                "star", "unstar", "setRating" -> {
                    val rating = params["rating"]?.toIntOrNull()
                    // A song's id, or an album's / an artist's (Subsonic star / unstar albumId / artistId).
                    val id = params["id"] ?: params["albumId"] ?: params["artistId"].orEmpty()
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
                "getPlaylist" -> playlists[id]?.let { p ->
                    ok(""""playlist":${playlistJson(id, p).dropLast(1)},"entry":[${p.songs.joinToString(",") { song(it) }}]}""")
                } ?: failed()
                "updatePlaylist" -> {
                    val id = params["playlistId"].orEmpty()
                    val removed = all("songIndexToRemove").map { it.toInt() }
                    playlistWrites += PlaylistWrite("updatePlaylist", id, params["name"], all("songIdToAdd"), removed)
                    val p = playlists[id]
                    when {
                        failWrites || p == null -> failed()
                        else -> {
                            removed.sortedDescending().forEach { i -> if (i in p.songs.indices) p.songs.removeAt(i) }
                            p.songs += all("songIdToAdd")
                            params["name"]?.takeIf { it.isNotBlank() }?.let { playlists[id] = p.copy(name = it) }
                            ok("")
                        }
                    }
                }
                "createShare" -> {
                    val ids = all("id")
                    shareCalls += ids
                    if (sharesOff || ids.any { it in shareRefusedIds }) {
                        """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":50,"message":"Sharing is not enabled"}}}"""
                    } else {
                        ok(""""shares":{"share":[{"id":"sh-${shareCalls.size}","url":"$url/share/${shareCalls.size}","description":"${params["description"].orEmpty()}","username":"demo","created":"2026-12-05T10:00:00Z","visitCount":0}]}""")
                    }
                }
                "deletePlaylist" -> {
                    playlistWrites += PlaylistWrite("deletePlaylist", id, null, emptyList())
                    if (failWrites || playlists.remove(id) == null) failed() else ok("")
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
        songLooks[id]?.let { append(",$it") }
        append("}")
    }

    private fun playlistJson(id: String, p: Playlist) =
        """{"id":"$id","name":"${p.name}","owner":"${p.owner}","public":false,"songCount":${p.songs.size},"duration":0,"coverArt":"$id"${p.changed?.let { ",\"changed\":\"$it\"" } ?: ""}}"""

    private fun ok(extra: String) =
        """{"subsonic-response":{"status":"ok","version":"1.16.1"${if (extra.isEmpty()) "" else ",$extra"}}}"""

    private fun failed() =
        """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":0,"message":"refused"}}}"""

    /** A made-up cover for [id]: two hues from its hash, a soft diagonal and a disc, [size] px square. */
    private fun cover(id: String, size: Int): ByteArray {
        val h = (id.hashCode() and 0x7fffffff)
        val a = java.awt.Color.getHSBColor((h % 360) / 360f, 0.55f, 0.82f)
        val b = java.awt.Color.getHSBColor(((h / 360 + 140) % 360) / 360f, 0.6f, 0.42f)
        val img = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = java.awt.GradientPaint(0f, 0f, a, size.toFloat(), size.toFloat(), b)
        g.fillRect(0, 0, size, size)
        g.color = java.awt.Color(255, 255, 255, 70)
        val d = size * (0.3f + (h % 5) * 0.08f)
        g.fillOval(((size - d) * ((h % 7) / 6f)).toInt(), ((size - d) * ((h % 3) / 2f)).toInt(), d.toInt(), d.toInt())
        g.dispose()
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    override fun close() = server.stop(0)
}
