package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource

/** Tokens nobody issued: with [FakeAppleMusicApi] nothing reaches Apple. */
object FakeAppleTokens : AppleMusicTokenSource {
    override suspend fun developerToken() = "dev"
    override suspend fun userToken() = "user"
}

/**
 * Apple Music's API in memory, for one album: the storefront "jp" with catalog album [ALBUM] and its [songs], and a
 * library that holds [inLibrary] of them in library album [LIBRARY_ALBUM]. A whole-album add is accepted with 202 and is
 * there after [landsAfterChecks] more looks at the album ([Int.MAX_VALUE]: never).
 */
class FakeAppleMusicApi(
    val songs: List<String> = listOf("11", "12", "13"),
    /** Songs Apple lists and doesn't offer yet. */
    val unreleased: Set<String> = emptySet(),
    inLibrary: Set<String> = emptySet(),
    var landsAfterChecks: Int = 1,
) : AppleMusicTransport {
    val inLibrary = java.util.concurrent.CopyOnWriteArraySet(inLibrary)
    val calls = java.util.concurrent.CopyOnWriteArrayList<String>()
    val posts get() = calls.filter { it.startsWith("POST") }

    /** What Apple answers an add with. */
    @Volatile var addStatus = 202

    /** Reads of the album in the library fail. */
    @Volatile var offline = false

    /** The library album stands for no catalog album (an import). */
    @Volatile var imported = false

    /** Held adds wait here. */
    @Volatile var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    private var looks = -1

    override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
        calls += "$method $path"
        check(developerToken == "dev" && userToken == "user")
        val at = path.substringBefore('?')
        return when {
            method == "POST" -> {
                gate?.await()
                if (addStatus == 202) looks = 0
                AppleMusicReply(addStatus, "")
            }
            method != "GET" -> error("Apple Music takes no $method")
            at == "/v1/me/storefront" -> ok("""{"data":[{"id":"jp","type":"storefronts"}]}""")
            at == "/v1/catalog/jp/albums/$ALBUM/library" -> {
                if (offline) return AppleMusicReply(400, "")
                if (looks >= 0 && looks++ >= landsAfterChecks) inLibrary += songs - unreleased
                if (inLibrary.isEmpty()) AppleMusicReply(404, """{"errors":[{"status":"404"}]}""")
                else ok("""{"data":[{"id":"$LIBRARY_ALBUM","type":"library-albums"}]}""")
            }
            at == "/v1/catalog/jp/albums/$ALBUM" -> ok("""{"data":[${catalogAlbum()}]}""")
            at == "/v1/me/library/albums/$LIBRARY_ALBUM/tracks" -> ok("""{"data":[${librarySongs()}]}""")
            at == "/v1/me/library/albums/$LIBRARY_ALBUM/catalog" -> ok("""{"data":[${if (imported) "" else """{"id":"$ALBUM","type":"albums"}"""}]}""")
            at == "/v1/me/library/albums/$LIBRARY_ALBUM" -> ok("""{"data":[${libraryAlbum()}]}""")
            at == "/v1/me/library/albums" -> ok("""{"data":[${if (inLibrary.isEmpty()) "" else libraryAlbum()}]}""")
            at == "/v1/catalog/jp/search" -> ok("""{"results":{"albums":{"data":[${catalogAlbum()}]}}}""")
            at.startsWith("/v1/me/") -> ok("""{"data":[]}""")
            else -> AppleMusicReply(404, "")
        }
    }

    private fun ok(body: String) = AppleMusicReply(200, body)

    private fun catalogAlbum() = """{"id":"$ALBUM","type":"albums","attributes":{"name":"Night Ferry","artistName":"Glass Orchard",
        "trackCount":${songs.size},"releaseDate":"2024-05-17"},"relationships":{"tracks":{"data":[${songs.joinToString { song(it) }}]}}}"""

    private fun song(id: String) = """{"id":"$id","type":"songs","attributes":{"name":"Song $id","artistName":"Glass Orchard",
        "albumName":"Night Ferry","trackNumber":${songs.indexOf(id) + 1},"durationInMillis":201000,"url":"https://music.apple.com/jp/song/$id"
        ${if (id in unreleased) "" else ""","playParams":{"id":"$id","kind":"song"}"""}}}"""

    private fun libraryAlbum() = """{"id":"$LIBRARY_ALBUM","type":"library-albums","attributes":{"name":"Night Ferry","artistName":"Glass Orchard",
        "trackCount":${inLibrary.size}},"relationships":{"tracks":{"data":[${librarySongs()}]},
        "catalog":{"data":[${if (imported) "" else """{"id":"$ALBUM","type":"albums"}"""}]}}}"""

    private fun librarySongs() = songs.filter { it in inLibrary }.joinToString { id ->
        """{"id":"i.$id","type":"library-songs","attributes":{"name":"Song $id","artistName":"Glass Orchard","albumName":"Night Ferry",
            "trackNumber":${songs.indexOf(id) + 1},"durationInMillis":201000,"playParams":{"id":"i.$id","kind":"song"${if (imported) "" else ""","catalogId":"$id""""}}}}"""
    }

    companion object {
        const val ALBUM = "900"
        const val LIBRARY_ALBUM = "l.night"
        const val POST = "POST /v1/me/library?ids%5Balbums%5D=$ALBUM"
    }
}
