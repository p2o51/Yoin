package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.tidecode.TideCatalog
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Apple Music's public catalogue in the process: [songs] and [albums] in every store, by their number. */
class FakeTideCatalog(private val songs: Map<Long, Song> = emptyMap(), private val albums: Map<Long, Song> = emptyMap()) : TideCatalog {
    data class Song(val title: String, val artist: String, val album: String = "", val seconds: Int = 200)

    val asked = CopyOnWriteArrayList<String>()

    @Volatile
    var offline = false

    /** Set: nothing is answered before it completes. */
    @Volatile
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun read(path: List<String>, query: Map<String, String>): JsonObject? {
        asked += (path + query.keys).joinToString("/")
        gate?.await()
        if (offline) throw IOException("offline")
        val known = if ("albums" in path) albums else songs
        val data = when {
            path.last() == "search" -> return page("""{"results":{"songs":{"data":[${songs.entries.joinToString { resource(it.key, it.value) }}]}}}""")
            query.isNotEmpty() -> query.values.first().toLong().let { n -> known[n]?.let { resource(n, it) } }.orEmpty()
            else -> path.last().toLong().let { n -> known[n]?.let { resource(n, it) } } ?: return null
        }
        return page("""{"data":[$data]}""")
    }

    private fun page(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun resource(number: Long, s: Song) =
        """{"id":"$number","attributes":{"name":"${s.title}","artistName":"${s.artist}","albumName":"${s.album}",""" +
            """"durationInMillis":${s.seconds * 1000},"url":"https://music.apple.com/x","playParams":{"id":"$number"}}}"""
}
