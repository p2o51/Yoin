package com.gpo.yoin.desktop.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Google on 127.0.0.1 for tests: the OAuth endpoints the Mac's sign-in uses (`/authorize` answers 302 to the client's
 * URL scheme with a code; `/token` checks the PKCE verifier, the client id and the redirect, issues and refreshes
 * tokens) and the Drive v3 appDataFolder calls the shared `DriveAppDataClient` makes (about, list, generateIds,
 * download, multipart create, media update, delete) — the same surface as iosApp/tools/sync/fake_drive.py.
 *
 * Knobs: [revoked] (refresh answers invalid_grant), [grantDrive] (false: the consent leaves drive.appdata out),
 * [expireAccess] (every issued access token now answers 401), [returnRefreshOnRefresh] (rotate the refresh token),
 * [clientId] / [clientSecret] (the client it knows: the Mac's by default; a Desktop app client with a secret for the
 * loopback sign-in off the Mac, whose redirect is `http://127.0.0.1:<port>/`). Every Drive write is in [writes].
 */
class FakeGoogleServer(val permissionId: String = "perm-owner", val email: String = "listener@example.com") : AutoCloseable {
    class DriveFile(
        val id: String,
        val name: String,
        var version: Long,
        var modified: String,
        val appProperties: Map<String, String>,
        val mimeType: String,
        var bytes: ByteArray,
    )

    val files = ConcurrentHashMap<String, DriveFile>()
    val writes = CopyOnWriteArrayList<String>()
    private val version = AtomicLong(100)

    @Volatile var revoked = false
    @Volatile var grantDrive = true
    @Volatile var returnRefreshOnRefresh = false

    /** Uploads (create / update) answer 503: Drive is down for writes. */
    @Volatile var failWrites = false
    val refreshes = AtomicInteger(0)
    val unauthorized = AtomicInteger(0)

    /** The OAuth client it accepts; with a [clientSecret] the token endpoint wants it too. */
    @Volatile var clientId = GoogleAuthConfig.CLIENT_ID
    @Volatile var clientSecret: String? = null

    private val codes = ConcurrentHashMap<String, Pair<String, String>>() // code → (challenge, redirect)
    private val validAccess: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val issued = AtomicInteger(0)
    @Volatile var refreshToken = "rt-1"

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val base: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/") { ex ->
            try {
                handle(ex)
            } catch (e: Throwable) {
                reply(ex, 500, """{"error":{"code":500,"message":"${e.message}"}}""")
            }
        }
        server.start()
    }

    /** Every access token issued so far answers 401 from now on (a token that expired early). */
    fun expireAccess() = validAccess.clear()

    override fun close() = server.stop(0)

    // ------------------------------------------------------------------ seeding and reading

    /** Puts a state / artifacts file as another device wrote it (gzip of the envelope JSON). */
    fun seed(name: String, kind: String, deviceId: String, shard: Int, json: String): DriveFile {
        val f = DriveFile(
            id = "seed-" + UUID.randomUUID().toString().take(8), name = name, version = version.incrementAndGet(), modified = now(),
            appProperties = mapOf("yoinKind" to kind, "deviceId" to deviceId, "shard" to shard.toString(), "schema" to "1"),
            mimeType = "application/gzip", bytes = gzip(json.toByteArray()),
        )
        files[f.id] = f
        return f
    }

    /** Replaces a seeded file's content (the other device synced again). */
    fun rewrite(id: String, json: String) {
        val f = files.getValue(id)
        f.bytes = gzip(json.toByteArray())
        f.version = version.incrementAndGet()
        f.modified = now()
    }

    /** The decoded JSON of each file of [deviceId] of [kind]. */
    fun envelopes(deviceId: String? = null, kind: String = "state"): List<JsonObject> = files.values
        .filter { it.appProperties["yoinKind"] == kind && (deviceId == null || it.appProperties["deviceId"] == deviceId) }
        .map { Json.parseToJsonElement(gunzip(it.bytes).decodeToString()).jsonObject }

    fun stateOf(deviceId: String): JsonObject? = envelopes(deviceId).firstOrNull()

    // ------------------------------------------------------------------ HTTP

    private fun handle(ex: HttpExchange) {
        val path = ex.requestURI.path
        val query = parseQuery(ex.requestURI.rawQuery)
        val body = ex.requestBody.readAllBytes()
        when {
            path == "/authorize" -> authorize(ex, query)
            path == "/token" -> token(ex, parseQuery(body.decodeToString()))
            path.startsWith("/drive/v3/") || path.startsWith("/upload/drive/v3/") -> {
                val auth = ex.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")
                if (auth == null || auth !in validAccess) {
                    unauthorized.incrementAndGet()
                    return reply(ex, 401, """{"error":{"code":401,"message":"Invalid Credentials","errors":[{"reason":"authError"}]}}""")
                }
                drive(ex, path, query, body)
            }
            else -> reply(ex, 404, "{}")
        }
    }

    private fun authorize(ex: HttpExchange, q: Map<String, String>) {
        val redirect = q["redirect_uri"].orEmpty()
        val redirectOk = redirect == GoogleAuthConfig.REDIRECT_URI || LOOPBACK.matches(redirect)
        val ok = q["client_id"] == clientId && redirectOk &&
            q["response_type"] == "code" && q["code_challenge_method"] == "S256" && q["scope"] == GoogleAuthConfig.SCOPE_DRIVE_APPDATA
        val location = if (!ok) {
            "$redirect?error=invalid_request&state=${enc(q["state"].orEmpty())}"
        } else {
            val code = "code-" + UUID.randomUUID().toString().take(8)
            codes[code] = q["code_challenge"].orEmpty() to redirect
            "$redirect?state=${enc(q["state"].orEmpty())}&code=$code&scope=${enc(q["scope"].orEmpty())}"
        }
        ex.responseHeaders.add("Location", location)
        ex.sendResponseHeaders(302, -1)
        ex.close()
    }

    private fun token(ex: HttpExchange, form: Map<String, String>) {
        if (form["client_id"] != clientId) return reply(ex, 401, """{"error":"invalid_client"}""")
        if (clientSecret != null && form["client_secret"] != clientSecret) {
            return reply(ex, 401, """{"error":"invalid_client","error_description":"client_secret is missing."}""")
        }
        when (form["grant_type"]) {
            "authorization_code" -> {
                val (challenge, redirect) = codes.remove(form["code"].orEmpty()) ?: return reply(ex, 400, """{"error":"invalid_grant"}""")
                val verifier = form["code_verifier"].orEmpty()
                val expected = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                if (expected != challenge || form["redirect_uri"] != redirect) {
                    return reply(ex, 400, """{"error":"invalid_grant","error_description":"PKCE verification failed"}""")
                }
                revoked = false
                val scope = if (grantDrive) GoogleAuthConfig.SCOPE_DRIVE_APPDATA else "openid"
                reply(ex, 200, """{"access_token":"${newAccess()}","expires_in":3599,"refresh_token":"$refreshToken","scope":"$scope","token_type":"Bearer"}""")
            }
            "refresh_token" -> {
                if (revoked || form["refresh_token"] != refreshToken) {
                    return reply(ex, 400, """{"error":"invalid_grant","error_description":"Token has been expired or revoked."}""")
                }
                refreshes.incrementAndGet()
                val rotated = if (returnRefreshOnRefresh) {
                    refreshToken = "rt-" + (refreshes.get() + 1)
                    ""","refresh_token":"$refreshToken""""
                } else {
                    ""
                }
                reply(ex, 200, """{"access_token":"${newAccess()}","expires_in":3599,"scope":"${GoogleAuthConfig.SCOPE_DRIVE_APPDATA}","token_type":"Bearer"$rotated}""")
            }
            else -> reply(ex, 400, """{"error":"unsupported_grant_type"}""")
        }
    }

    private fun newAccess(): String = ("at-" + issued.incrementAndGet()).also { validAccess += it }

    private fun drive(ex: HttpExchange, path: String, q: Map<String, String>, body: ByteArray) {
        val method = ex.requestMethod
        if (failWrites && path.startsWith("/upload/")) return reply(ex, 503, """{"error":{"code":503,"message":"backendError"}}""")
        when {
            method == "GET" && path == "/drive/v3/about" ->
                reply(ex, 200, """{"user":{"permissionId":"$permissionId","emailAddress":"$email","displayName":"Listener"}}""")
            method == "GET" && path == "/drive/v3/files" -> {
                if (q["spaces"] != "appDataFolder") return reply(ex, 400, """{"error":{"code":400,"message":"spaces"}}""")
                val list = JsonArray(files.values.map(::meta))
                reply(ex, 200, JsonObject(mapOf("files" to list)).toString())
            }
            method == "GET" && path == "/drive/v3/files/generateIds" -> {
                val n = q["count"]?.toIntOrNull() ?: 1
                val ids = (1..n).joinToString(",") { "\"g${UUID.randomUUID().toString().replace("-", "").take(20)}\"" }
                reply(ex, 200, """{"ids":[$ids],"space":"appDataFolder"}""")
            }
            method == "GET" && path.startsWith("/drive/v3/files/") && q["alt"] == "media" -> {
                val f = files[path.removePrefix("/drive/v3/files/")] ?: return reply(ex, 404, """{"error":{"code":404,"errors":[{"reason":"notFound"}]}}""")
                replyBytes(ex, 200, f.bytes, f.mimeType)
            }
            method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                val f = files.remove(path.removePrefix("/drive/v3/files/")) ?: return reply(ex, 404, """{"error":{"code":404}}""")
                writes += "DELETE ${f.name}"
                ex.sendResponseHeaders(204, -1)
                ex.close()
            }
            method == "POST" && path == "/upload/drive/v3/files" && q["uploadType"] == "multipart" -> {
                val boundary = Regex("boundary=([^;]+)").find(ex.requestHeaders.getFirst("Content-Type").orEmpty())!!.groupValues[1]
                val (meta, media) = multipart(body, boundary)
                val info = Json.parseToJsonElement(meta).jsonObject
                val id = info["id"]!!.jsonPrimitive.content
                if (files.containsKey(id)) return reply(ex, 409, """{"error":{"code":409,"errors":[{"reason":"duplicate"}]}}""")
                val props = info["appProperties"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
                val f = DriveFile(id, info["name"]!!.jsonPrimitive.content, version.incrementAndGet(), now(), props, info["mimeType"]?.jsonPrimitive?.content ?: "application/octet-stream", media)
                files[id] = f
                writes += "CREATE ${f.name}"
                reply(ex, 200, meta(f).toString())
            }
            method == "PATCH" && path.startsWith("/upload/drive/v3/files/") -> {
                val f = files[path.removePrefix("/upload/drive/v3/files/")] ?: return reply(ex, 404, """{"error":{"code":404}}""")
                f.bytes = body
                f.version = version.incrementAndGet()
                f.modified = now()
                writes += "UPDATE ${f.name}"
                reply(ex, 200, meta(f).toString())
            }
            else -> reply(ex, 404, """{"error":{"code":404}}""")
        }
    }

    private fun meta(f: DriveFile) = JsonObject(
        mapOf(
            "id" to JsonPrimitive(f.id), "name" to JsonPrimitive(f.name), "version" to JsonPrimitive(f.version.toString()),
            "modifiedTime" to JsonPrimitive(f.modified), "size" to JsonPrimitive(f.bytes.size.toString()),
            "appProperties" to JsonObject(f.appProperties.mapValues { JsonPrimitive(it.value) }),
        ),
    )

    private fun multipart(body: ByteArray, boundary: String): Pair<String, ByteArray> {
        val text = String(body, Charsets.ISO_8859_1)
        val parts = text.split("--$boundary").filter { it.isNotBlank() && !it.startsWith("--") }
        fun content(part: String) = part.substringAfter("\r\n\r\n").removeSuffix("\r\n")
        return content(parts[0]) to content(parts[1]).toByteArray(Charsets.ISO_8859_1)
    }

    private fun reply(ex: HttpExchange, code: Int, body: String) = replyBytes(ex, code, body.toByteArray(), "application/json")

    private fun replyBytes(ex: HttpExchange, code: Int, bytes: ByteArray, type: String) {
        ex.responseHeaders.add("Content-Type", type)
        ex.sendResponseHeaders(code, bytes.size.toLong().takeIf { it > 0 } ?: -1)
        if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
    }

    private fun parseQuery(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { '=' in it }.associate {
        val (k, v) = it.split('=', limit = 2)
        URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
    }

    private fun enc(v: String) = URLEncoder.encode(v, Charsets.UTF_8)

    private fun now() = java.time.Instant.now().toString()

    companion object {
        fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

        fun gunzip(bytes: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }

        /** Follows [authorizeUrl] like a browser would, up to the redirect to the app's URL scheme. */
        /** A loopback redirect as Google takes it from a Desktop app client: http, 127.0.0.1, any port. */
        val LOOPBACK = Regex("http://127\\.0\\.0\\.1:\\d+/")

        fun follow(authorizeUrl: String): String {
            val c = URI(authorizeUrl).toURL().openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = false
            return c.getHeaderField("Location").also { c.disconnect() }
        }
    }
}
