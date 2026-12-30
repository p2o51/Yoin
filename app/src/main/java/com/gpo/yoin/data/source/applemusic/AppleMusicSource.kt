package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenProvider
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.data.remote.applemusic.AppleMusicStorefront
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MadeForYouSource
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Profile-scoped REST content; DRM playback is delegated to the official MusicKit SDK. */
class AppleMusicSource(
    val credentials: ProfileCredentials.AppleMusic,
    private val tokenProvider: AppleMusicDeveloperTokenProvider =
        AppleMusicDeveloperTokenProvider(credentials.endpoint.toHttpUrl()),
    private val api: AppleMusicApiClient = AppleMusicApiClient(
        tokenProvider::token,
        { credentials.musicUserToken },
        rejectDeveloperToken = tokenProvider::reject,
    ),
    /** The account's name region (Settings › this account), read on every list so a change applies at once. */
    private val nameRegion: () -> AppleMusicNameRegion = { AppleMusicNameRegion.Default },
) : MusicSource, MusicLibrary, MusicMetadata, MusicWriteActions, MusicPlayback, MadeForYouSource {
    override val id = MediaId.PROVIDER_APPLE_MUSIC
    override val capabilities: Set<Capability> = ServiceFeatureCatalog.appleMusic.capabilities

    @Volatile
    var playbackDeveloperToken: String = ""
        private set

    @Volatile
    private var storefront: AppleMusicStorefront? = null
    private val storefrontMutex = Mutex()

    private val regionalNames = AppleMusicNameResolver(
        catalog = { segments, query -> api.resourcePage(segments, personal = false, query = query) },
        songsByIsrc = { storefront, isrcs, language -> api.catalogSongsByIsrc(storefront, isrcs, language) },
    )

    private val fetchPage: suspend (List<String>, Map<String, String>, Boolean?) -> JsonObject =
        { path, query, personal -> if (personal != null) page(path, query, personal = personal) else page(path, query) }

    private val albumFetcher = AppleMusicAlbumFetcher(
        pathFor = ::path,
        fetchPage = fetchPage,
        fetchAll = { path, query -> all(path, query) },
    )

    private val playlistReader = AppleMusicPlaylistReader(
        providerId = id,
        storefront = ::storefront,
        pathFor = ::path,
        fetchPage = fetchPage,
        fetchAll = { path, query -> all(path, query) },
        fetchLibrary = { path -> all(path, PageLimitQuery, fallback = emptyMap(), ahead = true) },
    )

    private val writeCoordinator = AppleMusicWriteCoordinator(
        providerId = id,
        api = api,
        storefront = ::storefront,
        libraryLists = playlistReader::libraryLists,
        catalogAlbum = { catalogId ->
            orNullWhenGone { page(path("albums", MediaId(id, catalogId))).resources().firstOrNull() }
        },
        libraryAlbumSongs = { libraryId ->
            orNullWhenGone {
                all(
                    path("albums", MediaId(id, "library:$libraryId")) + "tracks",
                    PageLimitQuery + ("include" to "catalog"),
                    fallback = PageLimitQuery,
                )
            }.orEmpty().songTracks()
        },
    )

    private val metadataCache = AppleMusicMetadataCache(
        providerId = id,
        api = api,
        nameRegion = nameRegion,
        storefront = ::storefront,
        storefrontDetails = ::storefrontDetails,
        pathFor = ::path,
        fetchPage = fetchPage,
    )

    // Sticky once Apple rejects recent/played's catalog include with a 400.
    @Volatile
    private var recentPlayedRefusesCatalog = false

    /**
     * Fetches a developer token for MusicKit cached only while it has at least
     * [PlaybackTokenMinValiditySeconds] remaining, matching MusicKit's renewal threshold.
     */
    suspend fun refreshPlaybackToken(): String =
        tokenProvider.token(PlaybackTokenMinValiditySeconds).also { playbackDeveloperToken = it }

    /** Single-flight account storefront lookup; concurrent catalog reads share the first request. */
    private suspend fun storefront(): String = storefrontDetails().id

    private suspend fun storefrontDetails(): AppleMusicStorefront = storefront ?: storefrontMutex.withLock {
        storefront ?: api.storefrontDetails().also { storefront = it }
    }

    private suspend fun <T> orNullWhenGone(read: suspend () -> T?): T? = try {
        read()
    } catch (error: AppleMusicApiException) {
        if (error.failure != AppleMusicApiFailure.Http(404)) throw error
        null
    }

    private suspend fun storefrontOrNull(): String? = runSuspendCatching { storefront() }.getOrNull()

    private suspend fun regionalTracks(tracks: List<Track>): List<Track> {
        val region = nameRegion()
        if (region == AppleMusicNameRegion.Off) return tracks
        return regionalNames.tracks(region, storefrontOrNull(), tracks)
    }

    private suspend fun regionalAlbums(albums: List<Album>): List<Album> {
        val region = nameRegion()
        if (region == AppleMusicNameRegion.Off) return albums
        return regionalNames.albums(region, storefrontOrNull(), albums)
    }

    private suspend fun regionalArtists(resources: List<JsonObject>): List<Artist> {
        val parsed = resources.map { resource ->
            AppleMusicCatalogMapper.artist(resource) to AppleMusicCatalogMapper.artistHint(resource)
        }
        val region = nameRegion()
        if (region == AppleMusicNameRegion.Off) return parsed.map { it.first }
        val hintsById = parsed.associate { (artist, hint) -> artist.id to hint }
        return regionalNames.artists(region, storefrontOrNull(), parsed.map { it.first }) { artist ->
            hintsById[artist.id] ?: AppleMusicNameResolver.ArtistHint(null, null)
        }
    }

    override fun library() = this
    override fun metadata() = this
    override fun writeActions() = this
    override fun playback() = this

    override suspend fun ping(): Boolean {
        storefront()
        return true
    }

    override fun resolveCoverUrl(ref: CoverRef, size: Int?): String? = (ref as? CoverRef.Url)?.url

    private suspend fun path(kind: String, mediaId: MediaId? = null): List<String> {
        require(mediaId == null || mediaId.provider == id)
        val library = mediaId == null || mediaId.rawId.startsWith("library:")
        return (if (library) listOf("v1", "me", "library", kind) else listOf("v1", "catalog", storefront(), kind)) +
            listOfNotNull(mediaId?.rawId?.removePrefix("library:"))
    }

    private suspend fun page(
        path: List<String>,
        query: Map<String, String> = emptyMap(),
        next: String? = null,
        // Personal mixes (`pl.pm-...`) are user-scoped catalog playlists and require the Music User Token.
        personal: Boolean = path.getOrNull(1) == "me" || path.any { it.startsWith(PERSONAL_MIX_PREFIX) },
        excludedQueryParameters: Set<String> = emptySet(),
    ) = api.resourcePage(path, personal, query, next, excludedQueryParameters)

    /**
     * Collects all pages of [path], retrying at the same position with [fallback] when Apple refuses
     * an include ([mayRefuseInclude]) and stripping dropped parameters from subsequent `next` links.
     * [ahead]: once a page says how many entries there are, the pages after it are read together
     * ([pagesAhead]) instead of each waiting for the one before.
     */
    private suspend fun all(
        path: List<String>,
        query: Map<String, String> = emptyMap(),
        fallback: Map<String, String>? = null,
        ahead: Boolean = false,
    ): List<JsonObject> {
        val result = mutableListOf<JsonObject>()
        val visited = mutableSetOf<String>()
        var refused = false
        var next: String? = null
        suspend fun read(link: String?): JsonObject {
            if (!refused) {
                try {
                    return page(path, query, link)
                } catch (error: AppleMusicApiException) {
                    if (fallback == null || !error.mayRefuseInclude()) throw error
                    refused = true
                }
            }
            val plain = fallback.orEmpty()
            return page(path, plain, link, excludedQueryParameters = query.keys - plain.keys)
        }
        do {
            val response = read(next)
            result += response.resources()
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
            val links = if (ahead && visited.size == 1) next?.let { response.pagesAhead(it) }.orEmpty() else emptyList()
            if (links.isNotEmpty()) {
                val pages = coroutineScope {
                    val permits = Semaphore(PagesAheadParallelism)
                    links.map { link -> async { permits.withPermit { read(link) } } }.awaitAll()
                }
                pages.forEach { result += it.resources() }
                // Null, unless the library grew meanwhile.
                next = pages.last().text("next")
                check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
            }
        } while (next != null)
        return result
    }

    /**
     * The links of every page after this first one: [next], and the same link at each later offset up to `meta.total`.
     * Empty where Apple doesn't say the total, or leads on by anything but a plain offset: then page by page.
     */
    private fun JsonObject.pagesAhead(next: String): List<String> {
        val total = (get("meta") as? JsonObject)?.text("total")?.toIntOrNull() ?: return emptyList()
        val offset = OffsetInLink.find(next) ?: return emptyList()
        val step = offset.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return emptyList()
        // A page shorter or longer than its step would leave rows out, or bring them twice.
        if (resources().size != step) return emptyList()
        return (step until total step step).map { next.replaceRange(offset.groups[1]!!.range, it.toString()) }
    }

    override suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> {
        if (size <= 0) return emptyList()
        val path = listOf("v1", "me", "recent", "played")
        val albums = mutableListOf<Album>()
        val visited = mutableSetOf<String>()
        var query = if (recentPlayedRefusesCatalog) RecentPlayedPageQuery else RecentPlayedCatalogQuery
        var next: String? = null
        do {
            val response = try {
                page(path, query, next)
            } catch (error: AppleMusicApiException) {
                if (next != null || query == RecentPlayedPageQuery || !error.mayRefuseInclude()) throw error
                if ((error.failure as? AppleMusicApiFailure.Http)?.status == 400) recentPlayedRefusesCatalog = true
                query = RecentPlayedPageQuery
                page(path, query, null)
            }
            albums += response.resources().albumResources()
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null && albums.size < size && visited.size < RecentPlayedMaxPages)
        return regionalAlbums(albums.distinctBy { it.id }.take(size))
    }

    override suspend fun getAlbumList(type: String, size: Int, offset: Int): List<Album> {
        if (size <= 0) return emptyList()
        val recent = type == "newest"
        val requestPath = if (recent) listOf("v1", "me", "library", "recently-added") else path("albums")
        var query = if (recent) {
            RecentlyAddedPageQuery
        } else {
            mapOf("include" to "catalog", "limit" to "100", "offset" to offset.coerceAtLeast(0).toString())
        }
        val albums = mutableListOf<Album>()
        val visited = mutableSetOf<String>()
        val skip = if (recent) offset.coerceAtLeast(0) else 0
        var next: String? = null
        do {
            val response = try {
                page(requestPath, query, next)
            } catch (error: AppleMusicApiException) {
                // recently-added's page limit is undocumented; fall back to Apple's default page size on 400.
                val refused = (error.failure as? AppleMusicApiFailure.Http)?.status == 400
                if (!recent || next != null || query.isEmpty() || !refused) throw error
                query = emptyMap()
                page(requestPath, query, null)
            }
            albums += response.resources().albumResources()
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null && albums.size < skip + size)
        return regionalAlbums(albums.drop(skip).take(size))
    }

    override suspend fun getAlbum(id: MediaId): Album? {
        val album = albumFetcher.readAlbum(id) ?: return null
        val region = nameRegion()
        if (region == AppleMusicNameRegion.Off) return album
        return regionalNames.album(region, storefrontOrNull(), album)
    }

    override suspend fun getArtists(): List<ArtistIndex> =
        regionalArtists(all(path("artists"), LibraryArtistsQuery, fallback = PageLimitQuery, ahead = true))
            .groupBy { it.name.firstOrNull()?.uppercase() ?: "#" }.toSortedMap()
            .map { (letter, artists) -> ArtistIndex(letter, artists) }

    override suspend fun getArtist(id: MediaId): ArtistDetail? {
        val path = path("artists", id)
        val query = if (id.rawId.startsWith("library:")) LibraryArtistQuery else emptyMap()
        val response = try {
            page(path, query)
        } catch (error: AppleMusicApiException) {
            if (query.isEmpty() || !error.mayRefuseInclude()) throw error
            page(path)
        }
        val resource = response.resources().firstOrNull() ?: return null
        return coroutineScope {
            val renamedArtist = async { regionalArtists(listOf(resource)).first() }
            val albums = async {
                regionalAlbums(all(path + "albums", PageLimitQuery).map(AppleMusicCatalogMapper::album))
            }
            val artist = renamedArtist.await()
            val albumList = albums.await()
            ArtistDetail(artist.id, artist.name, albumList.size, artist.coverArt, albums = albumList)
        }
    }

    override suspend fun getPlaylists(): List<Playlist> = playlistReader.getPlaylists()

    /** Batch-reads catalog album release dates (up to 100 ids per request); library-only ids are skipped. */
    override suspend fun albumReleaseDates(ids: List<MediaId>): Map<MediaId, ReleaseDate> {
        val catalog = ids.filter { it.provider == id && !it.rawId.startsWith("library:") }.distinct()
        if (catalog.isEmpty()) return emptyMap()
        val out = HashMap<MediaId, ReleaseDate>()
        catalog.chunked(CatalogBatch).forEach { batch ->
            page(listOf("v1", "catalog", storefront(), "albums"), mapOf("ids" to batch.joinToString(",") { it.rawId }))
                .resources()
                .forEach { resource ->
                    val rawId = resource.text("id") ?: return@forEach
                    ReleaseDate.parseIso(resource.attributes().text("releaseDate"))?.let { out[MediaId(id, rawId)] = it }
                }
        }
        return out
    }

    override suspend fun madeForYou(): List<MadeForYouPlaylist> = playlistReader.madeForYou()

    override suspend fun getPlaylist(id: MediaId): Playlist? {
        val playlist = playlistReader.readPlaylistOrCatalog(id) ?: return null
        return playlist.copy(tracks = regionalTracks(playlist.tracks))
    }

    override suspend fun search(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val results = page(
            listOf("v1", "catalog", storefront(), "search"),
            mapOf(
                "term" to query,
                "types" to "songs,albums,artists,playlists",
                "limit" to "25",
                "include[songs]" to "albums,artists",
            ),
        )["results"]?.jsonObject ?: return SearchResults()
        return SearchResults(
            tracks = regionalTracks(results["songs"]?.jsonObject?.resources().orEmpty().songTracks()),
            albums = regionalAlbums(
                results["albums"]?.jsonObject?.resources().orEmpty().map(AppleMusicCatalogMapper::album),
            ),
            artists = regionalArtists(results["artists"]?.jsonObject?.resources().orEmpty()),
            playlists = results["playlists"]?.jsonObject?.resources().orEmpty().map(AppleMusicCatalogMapper::playlist),
        )
    }

    override suspend fun searchLibrary(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val results = page(
            listOf("v1", "me", "library", "search"),
            mapOf(
                "term" to query,
                "types" to "library-songs,library-albums,library-artists,library-playlists",
                "limit" to "25",
            ),
        )["results"]?.jsonObject ?: return SearchResults()
        return SearchResults(
            tracks = regionalTracks(
                librarySearchSongs(results["library-songs"]?.jsonObject?.resources().orEmpty())
                    .songTracks().distinctBy { it.id },
            ),
            albums = regionalAlbums(
                results["library-albums"]?.jsonObject?.resources().orEmpty()
                    .map(AppleMusicCatalogMapper::album).distinctBy { it.id },
            ),
            artists = regionalArtists(results["library-artists"]?.jsonObject?.resources().orEmpty()),
            playlists = results["library-playlists"]?.jsonObject?.resources().orEmpty()
                .map(playlistReader::listedPlaylist),
        )
    }

    /** Enriches library search songs (at most 25) with their catalog relationship without changing order. */
    private suspend fun librarySearchSongs(songs: List<JsonObject>): List<JsonObject> {
        val ids = songs.filter { it.text("type") == "library-songs" && !it.answers("catalog") }
            .mapNotNull { it.text("id") }.distinct()
        if (ids.isEmpty()) return songs
        val checked = runSuspendCatching {
            page(path("songs"), mapOf("ids" to ids.joinToString(","), "include" to "catalog"))
                .resources().filter { it.text("type") == "library-songs" && it.answers("catalog") }
                .associateBy { it.text("id") }
        }.getOrElse { return songs }
        return songs.map { song ->
            val catalog = (checked[song.text("id")]?.get("relationships") as? JsonObject)?.get("catalog")
                ?: return@map song
            val relationships = (song["relationships"] as? JsonObject).orEmpty() + ("catalog" to catalog)
            JsonObject(song + ("relationships" to JsonObject(relationships)))
        }
    }

    override suspend fun getLibrarySongs(size: Int, offset: Int): List<Track> {
        if (size <= 0) return emptyList()
        val tracks = mutableListOf<Track>()
        val visited = mutableSetOf<String>()
        var next: String? = null
        do {
            val response = page(
                path("songs"),
                mapOf(
                    "include" to "catalog,albums,artists",
                    "limit" to minOf(size, 100).toString(),
                    "offset" to offset.coerceAtLeast(0).toString(),
                ),
                next,
            )
            tracks += response.resources().songTracks()
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null && tracks.distinctBy { it.id }.size < size)
        return regionalTracks(tracks.distinctBy { it.id }.take(size))
    }

    override suspend fun getTrack(id: MediaId): Track? {
        if (id.provider != this.id) return null
        val library = id.rawId.startsWith("library:")
        val query = if (library) mapOf("include" to "catalog,albums,artists") else mapOf("include" to "albums,artists")
        return regionalTracks(page(path("songs", id), query).resources().songTracks()).firstOrNull()
    }

    override suspend fun getStarred() = Starred()
    override suspend fun getRandomSongs(size: Int) = emptyList<Track>()
    override suspend fun getLyrics(trackId: MediaId): Lyrics? = null

    override suspend fun alternateNames(trackId: MediaId): TrackNames? = metadataCache.alternateNames(trackId)

    override suspend fun songLinks(trackId: MediaId): SongLinks? = metadataCache.songLinks(trackId)

    override suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? = metadataCache.webUrl(kind, id)

    override suspend fun libraryMembership(trackId: MediaId): Result<LibraryMembership> =
        writeCoordinator.libraryMembership(trackId)

    override suspend fun addToLibrary(trackId: MediaId): Result<LibraryMembership> =
        writeCoordinator.addToLibrary(trackId)

    override suspend fun albumInLibrary(id: MediaId): Result<AlbumInLibrary> = writeCoordinator.albumInLibrary(id)

    override suspend fun saveAlbum(album: Album): Result<LibraryMembership> = writeCoordinator.saveAlbum(album.id)

    override suspend fun savePlaylist(id: MediaId): Result<LibraryMembership> = writeCoordinator.savePlaylist(id)

    override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> =
        writeCoordinator.createPlaylist(name, description)

    override suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> =
        writeCoordinator.addTracksToPlaylist(playlistId, tracks)

    override suspend fun createPlaylistWithTracks(
        name: String,
        description: String?,
        tracks: List<MediaId>,
    ): Result<Playlist> = writeCoordinator.createPlaylistWithTracks(name, description, tracks)

    override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<Track>> =
        api.catalogSongsByIsrc(storefront(), isrcs).mapValues { (_, songs) -> songs.map { it.toTrack() } }

    private fun <T> unsupported(): Result<T> = Result.failure(
        UnsupportedOperationException("Manage this in Apple Music."),
    )

    override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> = unsupported()
    override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> = unsupported()
    override suspend fun renamePlaylist(id: MediaId, name: String, description: String?): Result<Unit> = unsupported()
    override suspend fun deletePlaylist(id: MediaId): Result<Unit> = unsupported()
    override suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String?,
    ): Result<String?> = unsupported()

    override suspend fun handleFor(track: Track): PlaybackHandle {
        require(track.id.provider == id)
        val catalogId = track.extras["appleMusicCatalogId"] ?: track.id.rawId.takeIf { it.matches(Regex("[0-9]+")) }
        requireNotNull(catalogId) { "This imported song has no Apple Music catalog version. Play it in Apple Music." }
        if (track.extras[AppleMusicSong.EXTRA_CATALOG_UNAVAILABLE] == "true") throw IllegalArgumentException()
        return PlaybackHandle.ExternalController(PlaybackHandle.ControllerType.APPLE_MUSIC_KIT, catalogId)
    }

    companion object {
        internal fun album(resource: JsonObject): Album = AppleMusicCatalogMapper.album(resource)
        internal fun appleReleaseType(own: JsonObject, catalog: JsonObject?): ReleaseType? =
            AppleMusicCatalogMapper.releaseType(own, catalog)
        internal fun appleEditorialNotes(notes: JsonObject?): String? =
            AppleMusicCatalogMapper.editorialNotes(notes)
        internal fun appleReleaseDate(own: String?, catalog: String?): ReleaseDate? =
            AppleMusicCatalogMapper.releaseDate(own, catalog)
        internal fun artist(resource: JsonObject): Artist = AppleMusicCatalogMapper.artist(resource)
        internal fun madeForYouMixes(groups: List<JsonObject>): List<MadeForYouPlaylist> =
            AppleMusicCatalogMapper.madeForYouMixes(groups)
        internal fun madeForYouMix(resource: JsonObject): MadeForYouPlaylist =
            AppleMusicCatalogMapper.madeForYouMix(resource)
        internal fun playlist(resource: JsonObject): Playlist = AppleMusicCatalogMapper.playlist(resource)
    }
}

private const val PlaybackTokenMinValiditySeconds = 300L
private const val RecentPlayedMaxPages = 5
private const val CatalogBatch = 100

/** Library pages asked for at once: as many as the name lookups are. */
private const val PagesAheadParallelism = 4
private val OffsetInLink = Regex("[?&]offset=([0-9]+)")

private val RecentPlayedPageQuery = mapOf("limit" to "10")
private val RecentPlayedCatalogQuery = RecentPlayedPageQuery + ("include[library-albums]" to "catalog")
private val PageLimitQuery = mapOf("limit" to "100")
private val LibraryArtistQuery = mapOf("include" to "catalog")
private val LibraryArtistsQuery = PageLimitQuery + LibraryArtistQuery
private val RecentlyAddedPageQuery = mapOf("limit" to "25")
