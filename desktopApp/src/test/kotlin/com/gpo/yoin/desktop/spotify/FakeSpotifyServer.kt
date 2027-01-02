package com.gpo.yoin.desktop.spotify

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Spotify's accounts service and Web API on 127.0.0.1, for tests: PKCE sign-in (`/authorize` answers 302 to the
 * redirect with a code; `/api/token` checks the verifier, refreshes and rotates), `/v1/me`, a small library, Liked
 * Songs, and a Connect player with devices that keeps its own state (what plays, position, shuffle / repeat,
 * volume, queue). Knobs: [premium] (false: player commands answer 403 PREMIUM_REQUIRED), [rateLimitNext] (the next
 * n API calls answer 429 with [retryAfterSeconds]), [revoked] (refresh answers invalid_grant), [failContext].
 * Every API request is recorded in [requests].
 */
class FakeSpotifyServer : AutoCloseable {
    /** [limited]: this request was the one [rateLimitNext] answered 429. */
    data class Req(val method: String, val path: String, val query: Map<String, String>, val body: String, val atMs: Long, val limited: Boolean = false)

    data class Device(val id: String, val name: String, val type: String = "Computer", var volume: Int = 50)

    val requests = CopyOnWriteArrayList<Req>()
    val devices = CopyOnWriteArrayList(listOf(Device("dev-mac", "Test Mac"), Device("dev-kitchen", "Kitchen", "Speaker")))

    @Volatile var premium = true
    val rateLimitNext = AtomicInteger(0)
    @Volatile var retryAfterSeconds = 1

    /** When set (path after /v1/), [rateLimitNext] counts only requests to it; the others answer as usual. */
    @Volatile var rateLimitPath: String? = null
    @Volatile var revoked = false

    /** The redirect_uri of the last code exchange (it must be the one the authorize request named). */
    @Volatile var lastTokenRedirect: String? = null
    /**
     * Library endpoints that answer an error (path after /v1/ → status), YOI-95: a development-mode ("Personal") app
     * refused (403) or rate-limited (429, with [retryAfterSeconds]) on one endpoint while the others answer.
     */
    val failPaths = ConcurrentHashMap<String, Int>()
    @Volatile var failContext = false
    @Volatile var failLibrary = false
    val refreshes = AtomicInteger(0)

    @Volatile var accessToken = "at-1"
    @Volatile var refreshToken = "rt-1"
    @Volatile var expiresIn = 3600

    // Player state.
    @Volatile var activeDevice: String? = null
    @Volatile var playing = false
    @Volatile var trackUri: String? = null
    @Volatile var progressMs = 0L
    @Volatile var shuffle = false
    @Volatile var repeat = "off"
    val queue = CopyOnWriteArrayList<String>()
    @Volatile var context: List<String> = emptyList()
    val saved: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val codes = ConcurrentHashMap<String, String>() // code → challenge
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val base: String get() = "http://127.0.0.1:${server.address.port}"

    /** Playlists: id → (name, owner id, track uris); `user1` is the signed-in user. */
    data class Playlist(val name: String, val owner: String, val items: MutableList<String> = CopyOnWriteArrayList())

    val playlists = java.util.concurrent.ConcurrentSkipListMap<String, Playlist>(
        mapOf("pl-mine" to Playlist("Mine", "user1"), "pl-theirs" to Playlist("Theirs", "someone")),
    )

    private fun playlistJson(id: String, p: Playlist) =
        """{"id":"$id","name":"${p.name}","uri":"spotify:playlist:$id","images":[],"owner":{"id":"${p.owner}"},"items":{"items":[],"total":${p.items.size}}}"""

    private fun playlistItemsJson(pl: Playlist) =
        """{"items":[${pl.items.joinToString(",") { """{"added_at":"2026-12-01T10:00:00Z","item":${trackJson(it.substringAfterLast(':'))}}""" }}],"total":${pl.items.size}}"""

    /** Albums: id → track ids. */
    val albums = mapOf(
        "alb1" to (1..4).map { "t1$it" },
        "alb2" to (1..3).map { "t2$it" },
    )

    fun trackJson(id: String): String {
        val album = albums.entries.firstOrNull { id in it.value }?.key ?: "alb1"
        val n = albums[album]!!.indexOf(id) + 1
        return """{"id":"$id","name":"Song $id","uri":"spotify:track:$id","duration_ms":200000,"track_number":$n,"type":"track",""" +
            """"artists":[{"id":"ar1","name":"Artist One","uri":"spotify:artist:ar1"}],""" +
            """"album":{"id":"$album","name":"Album $album","uri":"spotify:album:$album","images":[{"url":"$base/img/$album.png","width":640}],"artists":[{"id":"ar1","name":"Artist One"}],"release_date":"2024-01-01"}}"""
    }

    init {
        server.createContext("/") { ex ->
            try {
                handle(ex)
            } catch (e: Throwable) {
                send(ex, 500, """{"error":{"status":500,"message":"${e.javaClass.simpleName}"}}""")
            }
        }
        server.start()
    }

    private fun handle(ex: HttpExchange) {
        val path = ex.requestURI.path
        val query = parse(ex.requestURI.rawQuery)
        val body = ex.requestBody.readAllBytes().decodeToString()
        if (path == "/authorize") {
            val code = "code-" + codes.size
            codes[code] = query["code_challenge"].orEmpty()
            ex.responseHeaders.add("Location", query["redirect_uri"] + "?code=$code&state=" + query["state"])
            ex.sendResponseHeaders(302, -1)
            ex.close()
            return
        }
        if (path == "/api/token") return token(ex, parse(body))
        if (!path.startsWith("/v1/")) return send(ex, 404, "")
        // Decide the 429 before recording, so a test can tell which request was limited (not by its time: a request
        // already on its way when the knob is set shares that millisecond and isn't limited).
        val limited = rateLimitPath.let { it == null || path == "/v1/$it" } && rateLimitNext.get() > 0 && rateLimitNext.decrementAndGet() >= 0
        requests += Req(ex.requestMethod, path, query, body, System.currentTimeMillis(), limited)
        if (limited) {
            ex.responseHeaders.add("Retry-After", retryAfterSeconds.toString())
            return send(ex, 429, """{"error":{"status":429,"message":"API rate limit exceeded"}}""")
        }
        if (ex.requestHeaders.getFirst("Authorization") != "Bearer $accessToken") {
            return send(ex, 401, """{"error":{"status":401,"message":"The access token expired"}}""")
        }
        val p = path.removePrefix("/v1/")
        val m = ex.requestMethod
        if (p.startsWith("me/player") && p != "me/player/devices" && !(m == "GET") && !premium) {
            return send(ex, 403, """{"error":{"status":403,"message":"Player command failed: Premium required","reason":"PREMIUM_REQUIRED"}}""")
        }
        failPaths[p]?.let { status ->
            if (status == 429) ex.responseHeaders.add("Retry-After", retryAfterSeconds.toString())
            val reason = if (status == 403) "Insufficient client scope" else "API rate limit exceeded"
            return send(ex, status, """{"error":{"status":$status,"message":"$reason"}}""")
        }
        when {
            p == "me/albums" -> send(
                ex, 200,
                """{"items":[${albums.keys.joinToString(",") { a -> """{"added_at":"2026-12-0${albums.keys.indexOf(a) + 1}T10:00:00Z","album":{"id":"$a","name":"Album $a","uri":"spotify:album:$a","images":[],"artists":[{"id":"ar1","name":"Artist One"}],"release_date":"2024-01-01","total_tracks":${albums.getValue(a).size}}}""" }}],"total":${albums.size}}""",
            )
            p == "me/tracks" -> send(ex, 200, """{"items":[${saved.filter { it.startsWith("spotify:track:") }.joinToString(",") { """{"added_at":"2026-12-01T10:00:00Z","track":${trackJson(it.substringAfterLast(':'))}}""" }}],"total":${saved.count { it.startsWith("spotify:track:") }}}""")
            p == "me/following" -> send(ex, 200, """{"artists":{"items":[{"id":"ar1","name":"Artist One","uri":"spotify:artist:ar1","images":[]}],"next":null}}""")
            p == "me/player/recently-played" -> send(
                ex, 200,
                """{"items":[${albums.values.map { it.first() }.joinToString(",") { """{"played_at":"2026-12-10T10:00:00Z","track":${trackJson(it)}}""" }}]}""",
            )
            p == "me" -> send(ex, 200, """{"id":"user1","display_name":"Test User","product":"${if (premium) "premium" else "free"}"}""")
            p == "me/player" && m == "GET" -> {
                val d = devices.firstOrNull { it.id == activeDevice }
                if (d == null) send(ex, 204, "") else send(
                    ex, 200,
                    """{"device":${deviceJson(d, true)},"is_playing":$playing,"progress_ms":$progressMs,"shuffle_state":$shuffle,"repeat_state":"$repeat",""" +
                        """"item":${trackUri?.let { trackJson(it.substringAfterLast(':')) } ?: "null"}}""",
                )
            }
            p == "me/player" && m == "PUT" -> {
                val o = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject
                activeDevice = o["device_ids"]!!.jsonArray.first().jsonPrimitive.content
                if (o["play"]?.jsonPrimitive?.content == "true") playing = true
                send(ex, 204, "")
            }
            p == "me/player/devices" -> send(ex, 200, """{"devices":[${devices.joinToString(",") { deviceJson(it, it.id == activeDevice) }}]}""")
            p == "me/player/play" -> play(ex, query, body)
            p == "me/player/pause" -> needDevice(ex, query) { playing = false }
            p == "me/player/next" -> needDevice(ex, query) { advance(+1) }
            p == "me/player/previous" -> needDevice(ex, query) { advance(-1) }
            p == "me/player/seek" -> needDevice(ex, query) { progressMs = query["position_ms"]!!.toLong() }
            p == "me/player/shuffle" -> needDevice(ex, query) { shuffle = query["state"] == "true" }
            p == "me/player/repeat" -> needDevice(ex, query) { repeat = query["state"]!! }
            p == "me/player/volume" -> needDevice(ex, query) { devices.first { it.id == (query["device_id"] ?: activeDevice) }.volume = query["volume_percent"]!!.toInt() }
            p == "me/player/queue" && m == "POST" -> needDevice(ex, query) { queue += query["uri"]!! }
            p == "me/player/queue" && m == "GET" -> {
                val i = context.indexOf(trackUri)
                val next = queue + context.drop(i + 1)
                send(ex, 200, """{"currently_playing":${trackUri?.let { trackJson(it.substringAfterLast(':')) } ?: "null"},"queue":[${next.joinToString(",") { trackJson(it.substringAfterLast(':')) }}]}""")
            }
            p == "me/library" && failLibrary -> send(ex, 500, """{"error":{"status":500,"message":"Server error"}}""")
            p == "me/library" && m == "PUT" -> { saved += query["uris"]!!.split(','); send(ex, 200, "") }
            p == "me/library" && m == "DELETE" -> { saved -= query["uris"]!!.split(',').toSet(); send(ex, 200, "") }
            p == "me/library/contains" -> send(ex, 200, "[" + query["uris"]!!.split(',').joinToString(",") { (it in saved).toString() } + "]")
            p == "me/playlists" && m == "GET" ->
                send(ex, 200, """{"items":[${playlists.entries.joinToString(",") { (id, pl) -> playlistJson(id, pl) }}],"total":${playlists.size}}""")
            p == "me/playlists" && m == "POST" -> {
                val name = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject["name"]!!.jsonPrimitive.content
                val id = "pl-new-${playlists.size + 1}"
                val pl = Playlist(name, "user1").also { playlists[id] = it }
                send(ex, 201, playlistJson(id, pl))
            }
            p.startsWith("playlists/") && p.endsWith("/items") && m == "POST" -> {
                val pl = playlists[p.split('/')[1]] ?: return send(ex, 404, """{"error":{"status":404,"message":"Not found"}}""")
                if (pl.owner != "user1") return send(ex, 403, """{"error":{"status":403,"message":"Forbidden"}}""")
                val o = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject
                val uris = o["uris"]!!.jsonArray.map { it.jsonPrimitive.content }
                val at = o["position"]?.jsonPrimitive?.content?.toInt()
                if (at != null) pl.items.addAll(at.coerceIn(0, pl.items.size), uris) else pl.items += uris
                send(ex, 201, """{"snapshot_id":"s${pl.items.size}"}""")
            }
            p.startsWith("playlists/") && p.endsWith("/items") && m == "DELETE" -> {
                val pl = playlists[p.split('/')[1]] ?: return send(ex, 404, """{"error":{"status":404,"message":"Not found"}}""")
                if (pl.owner != "user1") return send(ex, 403, """{"error":{"status":403,"message":"Forbidden"}}""")
                val gone = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject["items"]!!.jsonArray.map { it.jsonObject }
                // With positions only those copies go (each must hold that uri), else every copy of each uri.
                val positioned = gone.flatMap { g -> g["positions"]?.jsonArray?.map { g["uri"]!!.jsonPrimitive.content to it.jsonPrimitive.content.toInt() }.orEmpty() }
                if (positioned.isNotEmpty()) {
                    if (positioned.any { (u, i) -> pl.items.getOrNull(i) != u }) return send(ex, 400, """{"error":{"status":400,"message":"Invalid position"}}""")
                    positioned.map { it.second }.sortedDescending().forEach { pl.items.removeAt(it) }
                } else {
                    val uris = gone.map { it["uri"]!!.jsonPrimitive.content }.toSet()
                    pl.items.removeAll { it in uris }
                }
                send(ex, 200, """{"snapshot_id":"s${pl.items.size}"}""")
            }
            p.startsWith("playlists/") && p.count { it == '/' } == 1 && m == "PUT" -> {
                val id = p.split('/')[1]
                val pl = playlists[id] ?: return send(ex, 404, """{"error":{"status":404,"message":"Not found"}}""")
                if (pl.owner != "user1") return send(ex, 403, """{"error":{"status":403,"message":"Forbidden"}}""")
                val name = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject["name"]!!.jsonPrimitive.content
                playlists[id] = pl.copy(name = name)
                send(ex, 200, "")
            }
            p.startsWith("playlists/") && p.endsWith("/items") && m == "GET" -> {
                val pl = playlists[p.split('/')[1]] ?: return send(ex, 404, """{"error":{"status":404,"message":"Not found"}}""")
                send(ex, 200, playlistItemsJson(pl))
            }
            p.startsWith("playlists/") && p.count { it == '/' } == 1 && m == "GET" -> {
                val id = p.split('/')[1]
                val pl = playlists[id] ?: return send(ex, 404, """{"error":{"status":404,"message":"Not found"}}""")
                send(ex, 200, """{"id":"$id","name":"${pl.name}","uri":"spotify:playlist:$id","images":[],"owner":{"id":"${pl.owner}"},"snapshot_id":"s${pl.items.size}","items":${playlistItemsJson(pl)}}""")
            }
            p.startsWith("tracks/") -> p.removePrefix("tracks/").let { id ->
                if (id.startsWith("gone")) send(ex, 404, """{"error":{"status":404,"message":"Resource not found"}}""") else send(ex, 200, trackJson(id))
            }
            p.startsWith("albums/") && p.endsWith("/tracks") -> {
                val id = p.split('/')[1]
                send(ex, 200, """{"items":[${albums[id].orEmpty().joinToString(",") { trackJson(it) }}],"total":${albums[id].orEmpty().size}}""")
            }
            p.startsWith("albums/") -> {
                val id = p.removePrefix("albums/")
                val ids = albums[id] ?: return send(ex, 404, """{"error":{"status":404,"message":"Non existing id"}}""")
                send(ex, 200, """{"id":"$id","name":"Album $id","uri":"spotify:album:$id","total_tracks":${ids.size},"images":[],"artists":[{"id":"ar1","name":"Artist One"}],"tracks":{"items":[${ids.joinToString(",") { trackJson(it) }}],"total":${ids.size}}}""")
            }
            else -> send(ex, 404, """{"error":{"status":404,"message":"Service not found"}}""")
        }
    }

    private fun play(ex: HttpExchange, query: Map<String, String>, body: String) {
        val device = query["device_id"] ?: activeDevice
        if (device == null || devices.none { it.id == device }) {
            return send(ex, 404, """{"error":{"status":404,"message":"Player command failed: No active device found","reason":"NO_ACTIVE_DEVICE"}}""")
        }
        activeDevice = device
        if (body.isNotBlank()) {
            val o: JsonObject = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject
            val ctx = o["context_uri"]?.jsonPrimitive?.content
            if (ctx != null && failContext) return send(ex, 400, """{"error":{"status":400,"message":"Can't play this context"}}""")
            context = when {
                ctx?.startsWith("spotify:album:") == true -> albums[ctx.substringAfterLast(':')].orEmpty().map { "spotify:track:$it" }
                ctx != null -> albums.values.flatten().map { "spotify:track:$it" }
                else -> o["uris"]!!.jsonArray.map { it.jsonPrimitive.content }
            }
            val off = o["offset"]?.jsonObject
            trackUri = off?.get("uri")?.jsonPrimitive?.content ?: context.getOrNull(off?.get("position")?.jsonPrimitive?.content?.toInt() ?: 0)
            progressMs = o["position_ms"]?.jsonPrimitive?.content?.toLong() ?: 0
        }
        playing = true
        send(ex, 204, "")
    }

    private fun advance(by: Int) {
        if (by > 0 && queue.isNotEmpty()) {
            trackUri = queue.removeAt(0)
        } else {
            val i = context.indexOf(trackUri) + by
            trackUri = context.getOrNull(i.coerceIn(0, (context.size - 1).coerceAtLeast(0))) ?: trackUri
        }
        progressMs = 0
    }

    private fun needDevice(ex: HttpExchange, query: Map<String, String>, block: () -> Unit) {
        if ((query["device_id"] ?: activeDevice) == null) {
            return send(ex, 404, """{"error":{"status":404,"message":"Player command failed: No active device found","reason":"NO_ACTIVE_DEVICE"}}""")
        }
        block()
        send(ex, 204, "")
    }

    private fun deviceJson(d: Device, active: Boolean) =
        """{"id":"${d.id}","name":"${d.name}","type":"${d.type}","is_active":$active,"is_restricted":false,"volume_percent":${d.volume}}"""

    private fun token(ex: HttpExchange, form: Map<String, String>) {
        when (form["grant_type"]) {
            "authorization_code" -> {
                lastTokenRedirect = form["redirect_uri"]
                val challenge = codes.remove(form["code"]) ?: return send(ex, 400, """{"error":"invalid_grant","error_description":"Invalid authorization code"}""")
                if (SpotifyPkce.s256Challenge(form["code_verifier"].orEmpty()) != challenge) {
                    return send(ex, 400, """{"error":"invalid_grant","error_description":"code_verifier was incorrect"}""")
                }
                send(ex, 200, """{"access_token":"$accessToken","token_type":"Bearer","expires_in":$expiresIn,"refresh_token":"$refreshToken","scope":"${SpotifyAuthConfig.SCOPES.joinToString(" ")}"}""")
            }
            "refresh_token" -> {
                refreshes.incrementAndGet()
                if (revoked || form["refresh_token"] != refreshToken) return send(ex, 400, """{"error":"invalid_grant","error_description":"Refresh token revoked"}""")
                val n = refreshes.get() + 1
                accessToken = "at-$n"
                refreshToken = "rt-$n"
                Thread.sleep(50)
                send(ex, 200, """{"access_token":"$accessToken","token_type":"Bearer","expires_in":3600,"refresh_token":"$refreshToken"}""")
            }
            else -> send(ex, 400, """{"error":"unsupported_grant_type"}""")
        }
    }

    fun calls(path: String, method: String? = null) = requests.filter { it.path == "/v1/$path" && (method == null || it.method == method) }

    private fun parse(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { '=' in it }.associate {
        val (k, v) = it.split('=', limit = 2)
        URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
    }

    private fun send(ex: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(status, if (status == 204 || bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty() && status != 204) ex.responseBody.use { it.write(bytes) } else ex.close()
    }

    override fun close() = server.stop(0)
}
