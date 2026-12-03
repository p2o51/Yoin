package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.model.Lyrics
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * No Apple Music tokens (tests, previews, a Mac without the player library): Apple Music stays offered
 * but every call fails with [LibraryException.Reason.NOT_AVAILABLE].
 */
object NoAppleMusicTokens : AppleMusicTokenSource {
    override suspend fun developerToken(): String? = null
    override suspend fun userToken(): String? = null
}

/** The Apple Music REST JSON → desktop models. Pure, unit-tested on captured response shapes. */
object AppleMusicMapper {
    /** `{w}x{h}` artwork template → a URL at [px]. */
    fun artwork(attributes: JsonObject?, px: Int = 600): String? =
        attributes?.obj("artwork")?.str("url")?.replace("{w}", "$px")?.replace("{h}", "$px")?.replace("{f}", "jpg")

    fun item(resource: JsonObject): LibraryItem? {
        val id = resource.str("id") ?: return null
        val type = resource.str("type") ?: return null
        val at = resource.obj("attributes") ?: JsonObject(emptyMap())
        val kind = when {
            type.endsWith("albums") -> ItemKind.ALBUM
            type.endsWith("playlists") -> ItemKind.PLAYLIST
            type.endsWith("artists") -> ItemKind.ARTIST
            type.endsWith("songs") -> ItemKind.SONG
            type == "stations" -> return null
            else -> return null
        }
        val art = artwork(at)
        return LibraryItem(
            id = id, kind = kind, source = DesktopSource.APPLE_MUSIC,
            title = at.str("name") ?: return null,
            subtitle = at.str("artistName") ?: at.str("curatorName"),
            coverUrl = art, coverRef = at.obj("artwork")?.str("url"),
            year = at.str("releaseDate")?.take(4)?.toIntOrNull(),
            songCount = at.int("trackCount"),
            addedAt = at.str("dateAdded"),
            playedAt = at.str("lastPlayedDate"),
        )
    }

    fun song(resource: JsonObject, albumId: String? = null): TrackItem? {
        val id = resource.str("id") ?: return null
        // An album's or playlist's tracks can include music videos; ApplicationMusicPlayer's song queue
        // can't take them, so they are not rows here.
        if (resource.str("type")?.endsWith("songs") == false) return null
        val at0 = resource.obj("attributes")
        if (at0?.obj("playParams")?.str("kind")?.let { it != "song" } == true) return null
        val at = resource.obj("attributes") ?: return null
        // Library songs play by their catalog id when MusicKit knows it.
        val playId = at.obj("playParams")?.str("catalogId") ?: at.obj("playParams")?.str("id") ?: id
        return TrackItem(
            track = DesktopTrack(
                id = playId,
                source = DesktopSource.APPLE_MUSIC,
                title = at.str("name") ?: return null,
                artist = at.str("artistName") ?: "",
                album = at.str("albumName"),
                coverUrl = artwork(at),
                durationMs = at.long("durationInMillis"),
            ),
            number = at.int("trackNumber"), disc = at.int("discNumber"), albumId = albumId,
            coverRef = at.obj("artwork")?.str("url"),
            year = at.str("releaseDate")?.take(4)?.toIntOrNull(),
            genre = (at["genreNames"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            composer = at.str("composerName"),
            format = if ((at["audioTraits"] as? JsonArray)?.any { it.jsonPrimitive.contentOrNull == "lossless" } == true) "ALAC" else "AAC",
        )
    }

    fun data(root: JsonElement): List<JsonObject> =
        (root.jsonObject["data"] as? JsonArray)?.map { it.jsonObject }.orEmpty()

    fun JsonObject.obj(k: String) = this[k] as? JsonObject
    fun JsonObject.str(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    fun JsonObject.int(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull
    fun JsonObject.long(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull
}

/**
 * Apple Music through its REST API: library albums / playlists / artists, recently played and added,
 * catalog search and album pages. Every call asks [tokens] first; without tokens it fails with
 * [LibraryException.Reason.NOT_AVAILABLE], which the pages show as "connect Apple Music on this Mac".
 */
class AppleMusicLibrary(
    private val tokens: AppleMusicTokenSource,
    override val label: String = "Apple Music",
) : MusicLibrary {
    override val source = DesktopSource.APPLE_MUSIC
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    private val json = Json { ignoreUnknownKeys = true }
    private var storefront: String? = null

    private suspend fun get(path: String): JsonElement {
        val dev = tokens.developerToken()
        val user = tokens.userToken()
        if (dev == null || user == null) {
            throw LibraryException(LibraryException.Reason.NOT_AVAILABLE, "Apple Music tokens unavailable")
        }
        return withContext(Dispatchers.IO) {
            val req = HttpRequest.newBuilder(URI("https://api.music.apple.com$path"))
                .header("Authorization", "Bearer $dev")
                .header("Music-User-Token", user)
                .timeout(Duration.ofSeconds(20))
                .GET().build()
            val res = try {
                http.send(req, HttpResponse.BodyHandlers.ofString())
            } catch (e: java.io.IOException) {
                throw LibraryException(LibraryException.Reason.UNREACHABLE, "Apple Music unreachable", e)
            }
            when (res.statusCode()) {
                in 200..299 -> json.parseToJsonElement(res.body())
                401, 403 -> throw LibraryException(LibraryException.Reason.SIGN_IN_AGAIN, "Apple Music ${res.statusCode()}")
                404 -> throw LibraryException(LibraryException.Reason.NOT_FOUND, "Apple Music 404")
                else -> throw LibraryException(LibraryException.Reason.OTHER, "Apple Music ${res.statusCode()}")
            }
        }
    }

    private suspend fun sf(): String = storefront ?: run {
        val s = AppleMusicMapper.data(get("/v1/me/storefront")).firstOrNull()?.get("id")?.jsonPrimitive?.contentOrNull ?: "us"
        storefront = s
        s
    }

    private suspend fun items(path: String) = AppleMusicMapper.data(get(path)).mapNotNull(AppleMusicMapper::item)

    override suspend fun recentlyAdded(count: Int) = items("/v1/me/library/recently-added?limit=${count.coerceAtMost(25)}")
    override suspend fun recentlyPlayed(count: Int) = items("/v1/me/recent/played?limit=${count.coerceAtMost(10)}")
    override suspend fun frequent(count: Int) = items("/v1/me/library/albums?limit=${count.coerceAtMost(100)}")
    override suspend fun albums(offset: Int, count: Int) = items("/v1/me/library/albums?limit=${count.coerceAtMost(100)}&offset=$offset")
    override suspend fun artists() = items("/v1/me/library/artists?limit=100")
    override suspend fun playlists() = items("/v1/me/library/playlists?limit=100")
    override suspend fun songs(count: Int) =
        AppleMusicMapper.data(get("/v1/me/library/songs?limit=${count.coerceAtMost(100)}")).mapNotNull { AppleMusicMapper.song(it) }

    override suspend fun favorites() = SearchHits()

    private suspend fun collection(path: String, kind: ItemKind): TrackCollection {
        val res = AppleMusicMapper.data(get(path)).firstOrNull()
            ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, path)
        val head = AppleMusicMapper.item(res) ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, path)
        val tracks = res["relationships"]?.jsonObject?.get("tracks")?.jsonObject?.let(AppleMusicMapper::data).orEmpty()
            .mapNotNull { AppleMusicMapper.song(it, head.id.takeIf { kind == ItemKind.ALBUM }) }
        val at = res["attributes"]?.jsonObject
        return TrackCollection(
            head = head.copy(songCount = head.songCount ?: tracks.size),
            tracks = tracks,
            releaseDate = at?.get("releaseDate")?.jsonPrimitive?.contentOrNull,
            genre = (at?.get("genreNames") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            labels = listOfNotNull(at?.get("recordLabel")?.jsonPrimitive?.contentOrNull),
        )
    }

    private fun isLibraryId(id: String) = id.startsWith("l.") || id.startsWith("p.") || id.startsWith("r.")

    override suspend fun album(id: String) = if (isLibraryId(id)) {
        collection("/v1/me/library/albums/$id?include=tracks", ItemKind.ALBUM)
    } else {
        collection("/v1/catalog/${sf()}/albums/$id?include=tracks", ItemKind.ALBUM)
    }

    override suspend fun playlist(id: String) = if (isLibraryId(id)) {
        collection("/v1/me/library/playlists/$id?include=tracks", ItemKind.PLAYLIST)
    } else {
        collection("/v1/catalog/${sf()}/playlists/$id?include=tracks", ItemKind.PLAYLIST)
    }

    override suspend fun artist(id: String): ArtistPage {
        val path = if (isLibraryId(id)) "/v1/me/library/artists/$id?include=albums" else "/v1/catalog/${sf()}/artists/$id?include=albums"
        val res = AppleMusicMapper.data(get(path)).firstOrNull() ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, id)
        val head = AppleMusicMapper.item(res) ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, id)
        val albums = res["relationships"]?.jsonObject?.get("albums")?.jsonObject?.let(AppleMusicMapper::data).orEmpty()
            .mapNotNull(AppleMusicMapper::item)
        return ArtistPage(head.copy(coverUrl = head.coverUrl ?: albums.firstOrNull()?.coverUrl), albums)
    }

    override suspend fun search(query: String): SearchHits {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val root = get("/v1/catalog/${sf()}/search?term=$q&types=songs,albums,artists,playlists&limit=20")
        val results = root.jsonObject["results"]?.jsonObject ?: return SearchHits()
        fun group(name: String) = results[name]?.jsonObject?.let(AppleMusicMapper::data).orEmpty()
        return SearchHits(
            songs = group("songs").mapNotNull { AppleMusicMapper.song(it) },
            albums = group("albums").mapNotNull(AppleMusicMapper::item),
            artists = group("artists").mapNotNull(AppleMusicMapper::item),
            playlists = group("playlists").mapNotNull(AppleMusicMapper::item),
        )
    }

    override suspend fun lyrics(track: TrackItem): Lyrics? = null

    override fun coverUrl(coverRef: String?, sizePx: Int): String? =
        coverRef?.replace("{w}", "$sizePx")?.replace("{h}", "$sizePx")?.replace("{f}", "jpg")
}
