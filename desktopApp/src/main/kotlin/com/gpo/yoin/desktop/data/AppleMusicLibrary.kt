package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.data.AppleMusicMapper.obj
import com.gpo.yoin.desktop.data.AppleMusicMapper.str
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.shared.data.model.Lyrics
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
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
        attributes?.obj("artwork")?.str("url")?.let { com.gpo.yoin.desktop.image.ArtworkUrls.fill(it, px) }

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
            releaseDate = at.str("releaseDate").takeIf { kind == ItemKind.ALBUM },
            releaseType = if (kind == ItemKind.ALBUM) {
                com.gpo.yoin.shared.release.YoinReleaseMarks.appleMusicReleaseType(
                    at.str("name"), (at["isCompilation"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull,
                    (at["isSingle"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull,
                )?.name?.lowercase()
            } else null,
            explicit = at.str("contentRating") == "explicit",
            clean = at.str("contentRating") == "clean",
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
            explicit = at.str("contentRating") == "explicit",
        )
    }

    fun data(root: JsonElement): List<JsonObject> =
        (root.jsonObject["data"] as? JsonArray)?.map { it.jsonObject }.orEmpty()

    /** Apple's `editorialNotes` on [attributes] as plain text (`standard`, else `short`; :shared, as Android). */
    fun editorialNotes(attributes: JsonObject?): String? =
        attributes?.obj("editorialNotes")?.let { YoinAlbumAbout.editorialNotes(standard = it.str("standard"), short = it.str("short")) }

    fun JsonObject.obj(k: String) = this[k] as? JsonObject
    fun JsonObject.str(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    fun JsonObject.int(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull
    fun JsonObject.long(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull
}

/** One Apple Music API reply; [retryAfterSec] is the `Retry-After` header of a 429 / 503, when there is one. */
class AppleMusicReply(val status: Int, val body: String, val retryAfterSec: Long? = null)

/**
 * Sends one Apple Music API request ([path] under https://api.music.apple.com) with both tokens; the real
 * one is java.net.http, tests pass a fake. Throws [java.io.IOException] when the service can't be reached.
 */
fun interface AppleMusicTransport {
    suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply
}

/** The real [AppleMusicTransport]. */
class HttpAppleMusicTransport : AppleMusicTransport {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply =
        withContext(Dispatchers.IO) {
            val req = HttpRequest.newBuilder(URI("https://api.music.apple.com$path"))
                .header("Authorization", "Bearer $developerToken")
                .header("Music-User-Token", userToken)
                .timeout(Duration.ofSeconds(20))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build()
            val res = http.send(req, HttpResponse.BodyHandlers.ofString())
            AppleMusicReply(res.statusCode(), res.body(), res.headers().firstValue("Retry-After").orElse(null)?.trim()?.toLongOrNull())
        }
}

/**
 * Apple Music through its REST API: library albums / playlists / artists, recently played and added,
 * catalog search and album pages. Every call asks [tokens] first; without tokens it fails with
 * [LibraryException.Reason.NOT_AVAILABLE], which the pages show as "connect Apple Music on this Mac".
 */
class AppleMusicLibrary(
    private val tokens: AppleMusicTokenSource,
    override val label: String = "Apple Music",
    private val transport: AppleMusicTransport = HttpAppleMusicTransport(),
    /** Waits between a library add and each check that Apple Music has it (Android's CONFIRM_POLL_DELAYS_MS). */
    private val confirmDelaysMs: List<Long> = listOf(0L, 500L, 1_000L, 2_000L, 4_000L),
    /** Waits before each retry of a read Apple Music answered 429 (without Retry-After) or 5xx. */
    private val retryDelaysMs: List<Long> = listOf(500L, 1_000L, 2_000L),
    private val nowMs: () -> Long = System::currentTimeMillis,
) : MusicLibrary {
    override val source = DesktopSource.APPLE_MUSIC
    private val json = Json { ignoreUnknownKeys = true }
    private var storefront: String? = null

    private suspend fun call(method: String, path: String): AppleMusicReply {
        val dev = tokens.developerToken()
        val user = tokens.userToken()
        if (dev == null || user == null) {
            throw LibraryException(LibraryException.Reason.NOT_AVAILABLE, "Apple Music tokens unavailable")
        }
        return try {
            transport.send(method, path, dev, user)
        } catch (e: java.io.IOException) {
            throw LibraryException(LibraryException.Reason.UNREACHABLE, "Apple Music unreachable", e)
        }
    }

    private fun fail(status: Int): Nothing = when (status) {
        401, 403 -> throw LibraryException(LibraryException.Reason.SIGN_IN_AGAIN, "Apple Music $status", status = status)
        404 -> throw LibraryException(LibraryException.Reason.NOT_FOUND, "Apple Music 404", status = status)
        else -> throw LibraryException(LibraryException.Reason.OTHER, "Apple Music $status", status = status)
    }

    /**
     * A read, retried as Apple asks: a 429 after its `Retry-After` (at most 30 s; else the next of [retryDelaysMs]), a
     * 5xx after [retryDelaysMs], a 401 once straight away with the tokens asked for again (MusicKit hands out a fresh
     * one when the old has expired). Anything else, or the retries used up, is the reply as it is.
     */
    private suspend fun read(path: String): AppleMusicReply {
        var attempt = 0
        var retriedAuth = false
        while (true) {
            val res = call("GET", path)
            when {
                res.status == 401 && !retriedAuth -> retriedAuth = true
                (res.status == 429 || res.status >= 500) && attempt < retryDelaysMs.size -> {
                    val wait = res.retryAfterSec?.takeIf { res.status == 429 || res.status == 503 }?.let { (it * 1_000L).coerceIn(0L, 30_000L) }
                        ?: retryDelaysMs[attempt]
                    attempt++
                    delay(wait)
                }
                else -> return res
            }
        }
    }

    private suspend fun get(path: String): JsonElement {
        val res = read(path)
        if (res.status !in 200..299) fail(res.status)
        return json.parseToJsonElement(res.body)
    }

    /**
     * Every page of a list: [first], then each reply's `next` (Apple's own cursor; it is kept only while it stays on
     * [first]'s path, and given [first]'s `limit` when it has none). [onPage] gets the items so far after each page.
     */
    private suspend fun <T> pages(first: String, item: (JsonObject) -> T?, onPage: (List<T>) -> Unit = {}): List<T> {
        val out = ArrayList<T>()
        var path: String? = first
        var n = 0
        while (path != null && n++ < MAX_PAGES) {
            val root = get(path).jsonObject
            AppleMusicMapper.data(root).mapNotNullTo(out, item)
            onPage(out.toList())
            path = nextPath(first, root["next"]?.jsonPrimitive?.contentOrNull)
        }
        return out
    }

    /** Library albums: 100 a page (Apple's most). */
    override val albumPageSize: Int get() = PAGE

    override suspend fun allAlbums(onPage: (List<LibraryItem>) -> Unit): List<LibraryItem> =
        pages("/v1/me/library/albums?limit=$PAGE", AppleMusicMapper::item, onPage)

    /** The library's songs, 100 a page, following Apple's `next` (Android `librarySongs`). */
    override fun songPager(): SongPager = object : SongPager {
        private var path: String? = "/v1/me/library/songs?limit=$PAGE"
        override val reachedEnd: Boolean get() = path == null

        override suspend fun next(): List<TrackItem> {
            val at = path ?: return emptyList()
            val root = get(at).jsonObject
            path = nextPath("/v1/me/library/songs?limit=$PAGE", root["next"]?.jsonPrimitive?.contentOrNull)
            return AppleMusicMapper.data(root).mapNotNull { AppleMusicMapper.song(it) }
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
    override suspend fun albums(offset: Int, count: Int) = items("/v1/me/library/albums?limit=${count.coerceAtMost(PAGE)}&offset=$offset")
    override suspend fun artists() = pages("/v1/me/library/artists?limit=$PAGE", AppleMusicMapper::item)
    override suspend fun playlists() = pages("/v1/me/library/playlists?limit=$PAGE", AppleMusicMapper::item)
    override suspend fun songs(count: Int) =
        AppleMusicMapper.data(get("/v1/me/library/songs?limit=${count.coerceAtMost(100)}")).mapNotNull { AppleMusicMapper.song(it) }

    override suspend fun favorites() = SearchHits()

    @Volatile private var madeForYouRead: Pair<Long, List<LibraryItem>>? = null

    /**
     * Made For You (Android `AppleMusicPlaylistReader.madeForYou`): the personal mixes (`pl.pm-…` catalog playlists) in
     * `/v1/me/recommendations`, in Apple's order; mixes listed bare (no name) are read from the catalog by id. Read again
     * after ten minutes, as Android does.
     */
    override suspend fun madeForYou(): List<LibraryItem> {
        madeForYouRead?.takeIf { nowMs() - it.first < MADE_FOR_YOU_FRESH_MS }?.let { return it.second }
        val listed = pages("/v1/me/recommendations?limit=10", { it })
            .flatMap { group -> group.obj("relationships")?.obj("contents")?.let(AppleMusicMapper::data).orEmpty() }
            .filter { it.str("type") == "playlists" && it.str("id")?.startsWith(PERSONAL_MIX_PREFIX) == true }
            .distinctBy { it.str("id") }
        val bare = listed.filter { it.obj("attributes")?.str("name").isNullOrBlank() }.mapNotNull { it.str("id") }
        val read = if (bare.isEmpty()) {
            emptyMap()
        } else {
            AppleMusicMapper.data(get("/v1/catalog/${sf()}/playlists?ids=${bare.joinToString(",")}"))
                .mapNotNull(AppleMusicMapper::item).associateBy { it.id }
        }
        val mixes = listed.mapNotNull { r -> AppleMusicMapper.item(r) ?: read[r.str("id")] }
        madeForYouRead = nowMs() to mixes
        return mixes
    }

    private suspend fun collection(path: String, kind: ItemKind): TrackCollection {
        val res = AppleMusicMapper.data(get(path)).firstOrNull()
            ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, path)
        val head = AppleMusicMapper.item(res) ?: throw LibraryException(LibraryException.Reason.NOT_FOUND, path)
        // `include=tracks` brings the first page (100 for a library playlist, 300 for a catalog album): the rest follow
        // the relationship's `next` (`/v1/me/library/playlists/{id}/tracks?offset=100`).
        val relation = res["relationships"]?.jsonObject?.get("tracks")?.jsonObject
        val albumId = head.id.takeIf { kind == ItemKind.ALBUM }
        val tracks = relation?.let(AppleMusicMapper::data).orEmpty().mapNotNull { AppleMusicMapper.song(it, albumId) }.toMutableList()
        val firstNext = relation?.get("next")?.jsonPrimitive?.contentOrNull
        if (firstNext != null) {
            val base = firstNext.substringBefore('?') + "?limit=$PAGE"
            var path = nextPath(base, firstNext)
            var n = 0
            while (path != null && n++ < MAX_PAGES) {
                val page = get(path).jsonObject
                AppleMusicMapper.data(page).mapNotNullTo(tracks) { AppleMusicMapper.song(it, albumId) }
                path = nextPath(base, page["next"]?.jsonPrimitive?.contentOrNull)
            }
        }
        val at = res["attributes"]?.jsonObject
        // A library album carries the catalog's attributes in its `catalog` relationship (Android AppleMusicCatalogMapper).
        val catalog = res["relationships"]?.jsonObject?.get("catalog")?.jsonObject
            ?.let(AppleMusicMapper::data)?.firstOrNull()?.get("attributes") as? JsonObject
        return TrackCollection(
            head = head.copy(songCount = head.songCount ?: tracks.size),
            tracks = tracks,
            releaseDate = at?.get("releaseDate")?.jsonPrimitive?.contentOrNull,
            genre = (at?.get("genreNames") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            labels = listOfNotNull((at?.str("recordLabel") ?: catalog?.str("recordLabel"))?.trim()?.takeIf(String::isNotEmpty)),
            editorialNotes = if (kind == ItemKind.ALBUM) AppleMusicMapper.editorialNotes(at) ?: AppleMusicMapper.editorialNotes(catalog) else null,
        )
    }

    private fun isLibraryId(id: String) = id.startsWith("l.") || id.startsWith("p.") || id.startsWith("r.")

    override suspend fun album(id: String) = if (isLibraryId(id)) {
        collection("/v1/me/library/albums/$id?include=tracks,catalog", ItemKind.ALBUM)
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

    // ---- links (Android `AppleMusicMetadataCache.webUrl`): music.apple.com/<storefront>/<kind>/<id> for catalog ids
    // (digits, or a curated `pl.` playlist); library ids (l. / p. / i.) have no public page.

    override fun webService(kind: ItemKind, id: String): WebService? {
        val catalog = (id.isNotEmpty() && id.all(Char::isDigit)) || (kind == ItemKind.PLAYLIST && id.startsWith("pl."))
        return WebService.APPLE_MUSIC.takeIf { catalog }
    }

    /**
     * The page on music.apple.com in the user's storefront (null when it can't be read, as Android). A song is
     * `/song/<id>` (Android writes `/track/<id>`, which music.apple.com doesn't serve).
     */
    override suspend fun webUrl(kind: ItemKind, id: String): String? {
        webService(kind, id) ?: return null
        val shop = try {
            sf()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val path = if (kind == ItemKind.SONG) "song" else kind.webPath()
        return "https://music.apple.com/$shop/$path/$id"
    }

    override fun coverUrl(coverRef: String?, sizePx: Int): String? =
        coverRef?.let { com.gpo.yoin.desktop.image.ArtworkUrls.fill(it, sizePx) }

    // ---- the heart slot: library membership (Android AppleMusicWriteCoordinator + AppleMusicApiClient).
    // Apple Music takes no rating and has no favorite here: setRating / setStarred stay unsupported.

    override val heart = HeartKind.LIBRARY_ADD

    private val libraryMutation = Mutex()

    /** Catalog songs this session asked Apple Music to add and it hasn't shown in the library yet. */
    private val pendingAdds = ConcurrentHashMap.newKeySet<String>()

    override suspend fun libraryMembership(track: TrackItem): LibraryMembership {
        val id = track.track.id
        return if (!id.isAppleCatalogId()) LibraryMembership.ADDED else membership(id)
    }

    override suspend fun addToLibrary(track: TrackItem): LibraryMembership {
        val catalogId = track.track.id
        // A library song (no catalog id) is in the library already.
        if (!catalogId.isAppleCatalogId()) return LibraryMembership.ADDED
        return libraryMutation.withLock {
            if (membership(catalogId) == LibraryMembership.ADDED) return@withLock LibraryMembership.ADDED
            // Rechecking an accepted addition must not send a second one.
            if (catalogId !in pendingAdds) {
                val res = call("POST", "/v1/me/library?ids%5Bsongs%5D=$catalogId")
                if (res.status != 202) fail(res.status)
                pendingAdds += catalogId
            }
            for (waitMs in confirmDelaysMs) {
                delay(waitMs)
                val confirmed = try {
                    membership(catalogId) == LibraryMembership.ADDED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Apple took the add; a failed check leaves it pending rather than failing.
                    return@withLock LibraryMembership.PENDING
                }
                if (confirmed) return@withLock LibraryMembership.ADDED
            }
            LibraryMembership.PENDING
        }
    }

    private suspend fun membership(catalogId: String): LibraryMembership {
        if (librarySongId(catalogId) != null) {
            pendingAdds -= catalogId
            return LibraryMembership.ADDED
        }
        return if (catalogId in pendingAdds) LibraryMembership.PENDING else LibraryMembership.NOT_ADDED
    }

    /**
     * The library song for a catalog song (`GET /v1/catalog/{sf}/songs/{id}/library`), null when it isn't in
     * the library. A 404 there means "not in the library" only once the catalog confirms the song exists
     * (Android `AppleMusicApiClient.librarySongId`).
     */
    private suspend fun librarySongId(catalogId: String): String? {
        val sf = sf()
        val res = call("GET", "/v1/catalog/$sf/songs/$catalogId/library")
        if (res.status == 404) {
            val catalog = get("/v1/catalog/$sf/songs/$catalogId")
            val exists = AppleMusicMapper.data(catalog).any { it.str("type") == "songs" && it.str("id") == catalogId }
            if (!exists) throw LibraryException(LibraryException.Reason.NOT_FOUND, "Apple Music returned no matching catalog song")
            return null
        }
        if (res.status !in 200..299) fail(res.status)
        val resources = (json.parseToJsonElement(res.body).jsonObject["data"] as? JsonArray)
            ?: throw LibraryException(LibraryException.Reason.OTHER, "Apple Music returned no library relationship")
        val first = resources.firstOrNull() ?: return null
        val obj = first as? JsonObject ?: throw LibraryException(LibraryException.Reason.OTHER, "Invalid library relationship")
        val libraryId = obj.str("id")?.takeIf(String::isNotBlank)
        if (obj.str("type") != "library-songs" || libraryId == null) {
            throw LibraryException(LibraryException.Reason.OTHER, "Invalid library relationship")
        }
        return libraryId
    }

    companion object {
        /** Apple Music's largest page for library lists. */
        const val PAGE = 100

        /** A cursor that never ends stops here (100,000 items a list). */
        const val MAX_PAGES = 1_000

        /** Apple Music's personal mixes are catalog playlists with this id prefix (Android `PERSONAL_MIX_PREFIX`). */
        const val PERSONAL_MIX_PREFIX = "pl.pm-"

        /** Made For You is read again after this long (Android's 10 minutes). */
        const val MADE_FOR_YOU_FRESH_MS = 10L * 60 * 1_000

        /**
         * Apple's `next` as the path to read, or null at the end. Only a path on the same resource as [first] is
         * followed (never another host or resource); it gets [first]'s `limit` when it has none.
         */
        fun nextPath(first: String, next: String?): String? {
            if (next.isNullOrBlank()) return null
            val path = if (next.startsWith("https://api.music.apple.com/")) next.removePrefix("https://api.music.apple.com") else next
            if (!path.startsWith("/v1/") || path.substringBefore('?') != first.substringBefore('?')) return null
            val limit = Regex("[?&]limit=(\\d+)").find(first)?.groupValues?.get(1)
            return if (limit != null && !Regex("[?&]limit=").containsMatchIn(path)) {
                path + (if ('?' in path) "&" else "?") + "limit=$limit"
            } else {
                path
            }
        }
    }
}
