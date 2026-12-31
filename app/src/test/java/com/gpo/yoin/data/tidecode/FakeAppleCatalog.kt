package com.gpo.yoin.data.tidecode

import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Apple Music's public catalogue answered in the process: [answer] by URL, null for a 404; every request in [asked]. */
internal class FakeAppleCatalog(var answer: (HttpUrl) -> JsonObject?) {
    val asked = CopyOnWriteArrayList<HttpUrl>()
    var offline = false

    /** Answered to everything instead of [answer]. */
    var status: Int? = null

    val client = AppleMusicApiClient(
        developerToken = { "dev-token" },
        musicUserToken = { error("the listener's token is never asked for") },
        transport = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            asked += url
            if (offline) throw IOException("offline")
            val body = if (status == null) answer(url) else null
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
                .code(status ?: if (body == null) 404 else 200)
                .body((body ?: JsonObject(emptyMap())).toString().toResponseBody("application/json".toMediaType()))
                .build()
        }.build(),
    )

    val stores: List<String> get() = asked.map { it.pathSegments[2] }

    companion object {
        fun song(
            id: String,
            name: String,
            artist: String,
            seconds: Int,
            album: String = "Tidewater",
            isrc: String? = null,
            released: String? = null,
        ) = buildJsonObject {
            put("id", id)
            put("type", "songs")
            putJsonObject("attributes") {
                put("name", name)
                put("artistName", artist)
                put("albumName", album)
                put("durationInMillis", seconds * 1000)
                isrc?.let { put("isrc", it) }
                released?.let { put("releaseDate", it) }
                put("url", "https://music.apple.com/x")
                putJsonObject("playParams") { put("id", id) }
                putJsonObject("artwork") { put("url", "https://art.example/{w}x{h}.{f}") }
            }
        }

        fun album(id: String, name: String, artist: String) = buildJsonObject {
            put("id", id)
            put("type", "albums")
            putJsonObject("attributes") {
                put("name", name)
                put("artistName", artist)
            }
        }

        fun data(vararg items: JsonObject) = buildJsonObject { put("data", buildJsonArray { items.forEach(::add) }) }

        fun found(vararg songs: JsonObject) = buildJsonObject {
            putJsonObject("results") { putJsonObject("songs") { putJsonArray("data") { songs.forEach(::add) } } }
        }

        val nothing = JsonObject(mapOf("results" to JsonObject(emptyMap()), "x" to JsonPrimitive(0)))
    }
}
