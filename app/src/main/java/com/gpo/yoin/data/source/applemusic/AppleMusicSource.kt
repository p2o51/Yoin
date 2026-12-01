package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistCredit
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.orMorePrecise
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
import com.gpo.yoin.data.remote.applemusic.AppleMusicTrackRef
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MadeForYouSource
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.data.source.PLAYLIST_ADD_BATCH
import com.gpo.yoin.data.source.PartialPlaylistImportException
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.data.source.spotify.MadeForYouKind
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.shared.release.YoinReleaseMarks
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Profile-scoped REST content; DRM playback is delegated to the official MusicKit SDK. */
class AppleMusicSource(
    val credentials: ProfileCredentials.AppleMusic,
    private val tokenProvider: AppleMusicDeveloperTokenProvider =
        AppleMusicDeveloperTokenProvider(credentials.endpoint.toHttpUrl()),
    private val api: AppleMusicApiClient = AppleMusicApiClient(tokenProvider::token, { credentials.musicUserToken }),
    /** The account's name region (Settings › this account), read on every list so a change applies at once. */
    private val nameRegion: () -> AppleMusicNameRegion = { AppleMusicNameRegion.Default },
) : MusicSource, MusicLibrary, MusicMetadata, MusicWriteActions, MusicPlayback, MadeForYouSource {
    override val id = MediaId.PROVIDER_APPLE_MUSIC
    override val capabilities: Set<Capability> = ServiceFeatureCatalog.appleMusic.capabilities

    @Volatile var playbackDeveloperToken: String = ""
        private set

    @Volatile private var storefront: AppleMusicStorefront? = null
    private val storefrontMutex = Mutex()

    /** Catalog id → its English names (null: the same as shown, or none); see [alternateNames]. */
    private val alternateNamesByCatalogId = object : LinkedHashMap<String, TrackNames?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackNames?>?) =
            size > ALTERNATE_NAMES_MEMORY
    }

    /** Song id → its album and artist; see [songLinks]. */
    private val linksBySong = object : LinkedHashMap<String, SongLinks>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SongLinks>?) =
            size > ALTERNATE_NAMES_MEMORY
    }

    private val regionalNames = AppleMusicNameResolver(
        catalog = { segments, query -> api.resourcePage(segments, personal = false, query = query) },
        songsByIsrc = { storefront, isrcs, language -> api.catalogSongsByIsrc(storefront, isrcs, language) },
    )

    // Apple answered recent/played's catalog include with a 400: later reads leave it out.
    @Volatile private var recentPlayedRefusesCatalog = false

    // Apple answered a catalog album's include[songs]=…,library with a 400 and the same read without the songs'
    // `library` with the album: later albums leave it out.
    @Volatile private var albumSongsRefuseLibrary = false
    private val libraryMutationMutex = Mutex()
    private val pendingLibraryAdds = ConcurrentHashMap.newKeySet<String>()

    // A library playlist's catalog playlist (`playParams.globalId`), as the library last listed or answered it,
    // with that library playlist: what a playlist Apple won't read from the library opens as instead.
    private val catalogPlaylists = ConcurrentHashMap<String, CatalogPlaylist>()

    /**
     * A developer token for MusicKit, cached only while it has [PlaybackTokenMinValiditySeconds] left. Our token
     * service replaces its JWT once it has five minutes left, so a cached token that runs shorter is swapped for a
     * fresh one, and MusicKit renews its token with less time left than that
     * ([com.gpo.yoin.player.applemusic.MusicKitDeveloperToken]): what this returns counts as fresh there. A service
     * that hands out a shorter one has it used as it is, and MusicKit asks again shortly after.
     */
    suspend fun refreshPlaybackToken(): String =
        tokenProvider.token(PlaybackTokenMinValiditySeconds).also { playbackDeveloperToken = it }

    /**
     * The account's storefront, read once per source. Every catalog request needs it, and a source that goes
     * live without it (a delete's hand-off, a cold start: neither runs [ping]) used to send one storefront
     * request per album its Home refresh read, 46 at once, which Apple answered with 429s. The first caller
     * reads it and the rest wait for that answer; a failed read leaves it unread for the next caller.
     */
    private suspend fun storefront(): String = storefrontDetails().id

    private suspend fun storefrontDetails(): AppleMusicStorefront = storefront ?: storefrontMutex.withLock {
        storefront ?: api.storefrontDetails().also { storefront = it }
    }

    /** The account's storefront for [regionalNames], or null while it can't be read (then every region is asked). */
    private suspend fun storefrontOrNull(): String? = try {
        storefront()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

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
        val parsed = resources.map { resource -> artist(resource) to artistHint(resource) }
        val region = nameRegion()
        if (region == AppleMusicNameRegion.Off) return parsed.map { it.first }
        val hintsById = parsed.associate { (artist, hint) -> artist.id to hint }
        return regionalNames.artists(region, storefrontOrNull(), parsed.map { it.first }) { artist ->
            hintsById[artist.id] ?: AppleMusicNameResolver.ArtistHint(null, null)
        }
    }

    private fun artistHint(resource: JsonObject): AppleMusicNameResolver.ArtistHint {
        val type = resource.text("type")
        val catalog = if (type == "library-artists") {
            resource.related("catalog").firstOrNull { it.text("type") == "artists" }
        } else {
            resource
        }
        val catalogId = catalog?.text("id")
        val genre = (resource.attributes()["genreNames"] ?: catalog?.attributes()?.get("genreNames"))
            ?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString(", ")?.ifBlank { null }
        return AppleMusicNameResolver.ArtistHint(catalogId = catalogId, genre = genre)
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
        // A personal mix (`pl.pm-…`) is a catalog playlist made for this user: reading it needs the
        // Music User Token like the library does.
        personal: Boolean = path.getOrNull(1) == "me" || path.any { it.startsWith(PERSONAL_MIX_PREFIX) },
        excludedQueryParameters: Set<String> = emptySet()
    ) = api.resourcePage(path, personal, query, next, excludedQueryParameters)

    /**
     * Every page of [path]. With a [fallback], a page Apple refuses as it may refuse an include
     * ([mayRefuseInclude]) is retried at the same position with [fallback]. Later pages also use
     * [fallback], excluding options dropped from [query] even if their next links carry them.
     */
    private suspend fun all(
        path: List<String>,
        query: Map<String, String> = emptyMap(),
        fallback: Map<String, String>? = null
    ): List<JsonObject> {
        val result = mutableListOf<JsonObject>()
        val visited = mutableSetOf<String>()
        var pageQuery = query
        var excludedQueryParameters = emptySet<String>()
        var next: String? = null
        do {
            val response = try {
                page(path, pageQuery, next, excludedQueryParameters = excludedQueryParameters)
            } catch (error: AppleMusicApiException) {
                if (fallback == null || pageQuery == fallback || !error.mayRefuseInclude()) throw error
                pageQuery = fallback
                excludedQueryParameters = query.keys - fallback.keys
                page(path, pageQuery, next, excludedQueryParameters = excludedQueryParameters)
            }
            result += response.resources()
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null)
        return result
    }

    /**
     * recent/played mixes albums, playlists and stations, 10 a page: keep the albums. A library album comes
     * with its catalog album ([RecentPlayedCatalogQuery]), so it carries the catalog id it opens as and the
     * user's ratings are kept under, as the library album list's do. Refused, the include costs only that:
     * the page is read again without it (and, after a 400, later reads leave it out).
     */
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
            albums += response.resources().filter { it.text("type") in setOf("albums", "library-albums") }.map(::album)
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null && albums.size < size && visited.size < RecentPlayedMaxPages)
        return regionalAlbums(albums.distinctBy { it.id }.take(size))
    }

    override suspend fun getAlbumList(type: String, size: Int, offset: Int): List<Album> {
        if (size <= 0) return emptyList()
        // recently-added is a mixed, server-paginated collection. Filter before applying album offsets.
        val recent = type == "newest"
        val requestPath = if (recent) listOf("v1", "me", "library", "recently-added") else path("albums")
        // The catalog relationship lets a library album open as the full catalog album.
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
                // recently-added does not document its page size: if Apple refuses ours, page at its default.
                val refused = (error.failure as? AppleMusicApiFailure.Http)?.status == 400
                if (!recent || next != null || query.isEmpty() || !refused) throw error
                query = emptyMap()
                page(requestPath, query, null)
            }
            albums += response.resources().filter { it.text("type") in setOf("albums", "library-albums") }.map(::album)
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null && albums.size < skip + size)
        return regionalAlbums(albums.drop(skip).take(size))
    }

    /**
     * A library album opens as its FULL catalog album (Spotify parity): the library
     * album's own tracks only mark which catalog tracks the user has added. Library
     * albums Apple cannot match to the catalog (imported music) keep their library
     * tracklist. Tracks are deduplicated by identity: Apple may hold two library songs
     * for one catalog song, which would otherwise collide as one list key.
     */
    override suspend fun getAlbum(id: MediaId): Album? {
        val album = readAlbum(id) ?: return null
        val region = nameRegion()
        if (region == AppleMusicNameRegion.Off) return album
        return regionalNames.album(region, storefrontOrNull(), album)
    }

    private suspend fun readAlbum(id: MediaId): Album? {
        if (!id.rawId.startsWith("library:")) return catalogAlbum(id, libraryCopyTracks = null)
        val path = path("albums", id)
        return coroutineScope {
            // The user's own tracklist is read however the album opens (the catalog album's marks, or the
            // tracklist itself), and its path is known already: read it alongside the album, once.
            val libraryTracks = async { attempt { all(path + "tracks", LibraryTracksQuery) } }
            val resource = page(path, mapOf("include" to "artists,catalog")).resources().firstOrNull() ?: run {
                libraryTracks.cancel()
                return@coroutineScope null
            }
            val catalog = resource.related("catalog").firstOrNull { it.text("type") == "albums" }
            if (catalog != null) {
                try {
                    catalogAlbum(catalog.mediaId(), libraryTracks)?.let { return@coroutineScope it }
                } catch (error: AppleMusicApiException) {
                    // A catalog match the storefront no longer serves still has the user's own tracklist.
                    if (error.failsCatalogToo()) throw error
                }
            }
            // Unmatched, or matched to a catalog album that would not open: the library album is its own identity.
            val mappedAlbum = album(resource).copy(id = id)
            val tracks = libraryTracks.await().getOrThrow().songTracks()
                .map { track ->
                    track.copy(albumId = track.albumId ?: id, artistId = track.artistId ?: mappedAlbum.artistId)
                }
                .distinctBy { it.id }
            mappedAlbum.withTracks(tracks)
        }
    }

    /**
     * [libraryCopyTracks] is the read of the library album this catalog album was opened from, already in
     * flight; without it (opened from the catalog, e.g. search) the copy comes from the `library` relationship.
     */
    private suspend fun catalogAlbum(id: MediaId, libraryCopyTracks: TracklistRead?): Album? = coroutineScope {
        val path = path("albums", id)
        // `library` is the user's copy of this catalog album; it needs the Music User Token.
        var libraryKnown = true
        var tracklistRead: TracklistRead? = null
        val query = if (albumSongsRefuseLibrary) CatalogAlbumWithSongsQuery else CatalogAlbumWithSongLibraryQuery
        val response = try {
            page(path, query, personal = true)
        } catch (error: AppleMusicApiException) {
            if (error.failsCatalogToo()) throw error
            var failure = error
            // A 400 may be Apple refusing the songs' `library`, or one of the 400s the reads below were built
            // for: the album's own `library` lookup, or the songs' albums and artists. Only the same read without
            // the songs' `library` tells them apart, and only its answer stops later albums asking for it.
            val refused = (error.failure as? AppleMusicApiFailure.Http)?.status == 400
            val withoutSongsLibrary = if (query === CatalogAlbumWithSongLibraryQuery && refused) {
                try {
                    page(path, CatalogAlbumWithSongsQuery, personal = true).also { albumSongsRefuseLibrary = true }
                } catch (retryError: AppleMusicApiException) {
                    if (retryError.failsCatalogToo()) throw retryError
                    failure = retryError
                    null
                }
            } else {
                null
            }
            withoutSongsLibrary ?: run {
                // Nothing read below asks for the songs' relationships, so the tracklist is a request of its
                // own: start it now instead of after the album.
                tracklistRead = async { attempt { catalogTracks(path) } }
                personalAlbumWithoutSongs(path, failure) ?: run {
                    // Membership only marks rows. Apple fails this personal lookup with 400, and with 500 for
                    // catalog albums it serves fine without it (207192046 from search, 2026-10-09): open the
                    // album unmarked.
                    libraryKnown = false
                    page(path, mapOf("include" to "artists"))
                }
            }
        }
        val resource = response.resources().firstOrNull() ?: run {
            tracklistRead?.cancel()
            return@coroutineScope null
        }
        val mappedAlbum = album(resource)
        // The user's copy and the catalog tracklist don't depend on each other: both are read at once. Each
        // outcome is then taken in the order a one-after-the-other read had, so the same failure wins.
        val libraryRead = libraryCopyTracks
            ?: resource.related("library").firstOrNull { it.text("type") == "library-albums" }?.let { copy ->
                async { attempt { all(path("albums", copy.mediaId()) + "tracks", LibraryTracksQuery) } }
            }
        val catalogRead = tracklistRead
            ?: resource.embeddedTracks()?.let { CompletableDeferred(Result.success(it)) }
            ?: async { attempt { catalogTracks(path) } }
        // First library copy wins when Apple holds two library songs for one catalog song.
        val libraryIdsByCatalogId = mutableMapOf<String, String>()
        var libraryTracksRead = true
        libraryRead?.await()?.onSuccess { libraryTracks ->
            libraryTracks.songTracks().forEach { track ->
                val catalogId = track.extras[AppleMusicSong.EXTRA_CATALOG_ID] ?: return@forEach
                val libraryId = track.extras[AppleMusicSong.EXTRA_LIBRARY_ID] ?: return@forEach
                libraryIdsByCatalogId.putIfAbsent(catalogId, libraryId)
            }
        }?.onFailure { error ->
            if (error !is AppleMusicApiException || error.failsCatalogToo()) throw error
            libraryTracksRead = false
        }
        // A row whose song came with its own `library` relationship knows its membership already
        // (AppleMusicSong.libraryChecked). The others go by the user's copy: its tracklist when one was read,
        // or none at all when Apple answered the album's `library` relationship naming no copy. Apple can also
        // leave that relationship out while the library holds a copy (POP DELIVERY, whose copy has one song,
        // 2026-10-11): that says nothing, so those rows stay unconfirmed ("false"), never all "not added".
        val copyKnown = libraryTracksRead &&
            (libraryCopyTracks != null || libraryKnown && resource.answers("library"))
        val tracks = catalogRead.await().getOrThrow().songTracks()
            .distinctBy { it.id }
            .map { track ->
                val extras = track.extras.toMutableMap()
                libraryIdsByCatalogId[track.id.rawId]?.let { extras[AppleMusicSong.EXTRA_LIBRARY_ID] = it }
                when {
                    extras[AppleMusicSong.EXTRA_LIBRARY_CHECKED] == "true" -> Unit
                    copyKnown -> extras[AppleMusicSong.EXTRA_LIBRARY_CHECKED] = "true"
                    libraryKnown && libraryTracksRead -> extras[AppleMusicSong.EXTRA_LIBRARY_CHECKED] = "false"
                }
                track.copy(
                    albumId = track.albumId ?: id,
                    artistId = track.artistId ?: mappedAlbum.artistId,
                    extras = extras
                )
            }
        mappedAlbum.withTracks(tracks)
    }

    /**
     * The personal album read again without the songs' relationships, when [failure] could have been Apple
     * refusing that include (a 400, or a 5xx like those it answers some tracklists' includes with). Null when
     * that is not the failure, or the read fails again.
     */
    private suspend fun personalAlbumWithoutSongs(path: List<String>, failure: AppleMusicApiException): JsonObject? {
        if (!failure.mayRefuseInclude()) return null
        return try {
            page(path, CatalogAlbumQuery, personal = true)
        } catch (error: AppleMusicApiException) {
            if (error.failsCatalogToo()) throw error
            null
        }
    }

    /** The album's catalog tracklist, with its albums and artists when Apple will include them. */
    private suspend fun catalogTracks(path: List<String>): List<JsonObject> = try {
        all(path + "tracks", mapOf("include" to SongRelationshipsInclude))
    } catch (error: AppleMusicApiException) {
        // Apple 500s some tracklists' included relationships (catalog 207192046 from search, 2026-10-09)
        // while serving the bare tracks; those fall back to this album and its artist below.
        if (error.failure !is AppleMusicApiFailure.Http) throw error
        all(path + "tracks", emptyMap())
    }

    /**
     * [block]'s outcome as a Result, so one of two parallel reads failing doesn't cancel the other before the
     * caller has weighed both. Cancellation still propagates.
     */
    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

    /**
     * What Apple answers a request whose include it won't serve with: a 400, or a 5xx like those it answers
     * some tracklists' includes with. A token, access or rate-limit failure is never that.
     */
    private fun AppleMusicApiException.mayRefuseInclude(): Boolean {
        val status = (failure as? AppleMusicApiFailure.Http)?.status ?: return false
        return status == 400 || status >= 500
    }

    /** A token or rate-limit failure fails the plain catalog request as well; any other failure is the lookup's. */
    private fun AppleMusicApiException.failsCatalogToo(): Boolean = when (failure) {
        AppleMusicApiFailure.DeveloperTokenRequired,
        AppleMusicApiFailure.DeveloperTokenRejected,
        AppleMusicApiFailure.RateLimited -> true
        else -> false
    }

    private fun Album.withTracks(tracks: List<Track>) = copy(
        tracks = tracks,
        songCount = tracks.size,
        durationSec = tracks.sumOf { it.durationSec ?: 0 }
    )

    // An include Apple refuses costs the portraits, never the list: the artists are read again without it.
    override suspend fun getArtists(): List<ArtistIndex> =
        regionalArtists(all(path("artists"), LibraryArtistsQuery, fallback = PageLimitQuery))
            .groupBy { it.name.firstOrNull()?.uppercase() ?: "#" }.toSortedMap()
            .map { (letter, artists) -> ArtistIndex(letter, artists) }

    override suspend fun getArtist(id: MediaId): ArtistDetail? {
        val path = path("artists", id)
        // A library artist's portrait is its catalog artist's; a catalog artist carries its own.
        val query = if (id.rawId.startsWith("library:")) LibraryArtistQuery else emptyMap()
        val response = try {
            page(path, query)
        } catch (error: AppleMusicApiException) {
            // Refused, the include costs the portrait only: the page opens on its first release's cover.
            if (query.isEmpty() || !error.mayRefuseInclude()) throw error
            page(path)
        }
        val resource = response.resources().firstOrNull() ?: return null
        return coroutineScope {
            val renamedArtist = async { regionalArtists(listOf(resource)).first() }
            // The albums relationship pages 25 by default, 100 at most.
            val albums = async { regionalAlbums(all(path + "albums", PageLimitQuery).map(::album)) }
            val artist = renamedArtist.await()
            val albumList = albums.await()
            ArtistDetail(artist.id, artist.name, albumList.size, artist.coverArt, albums = albumList)
        }
    }

    override suspend fun getPlaylists(): List<Playlist> = all(path("playlists")).map(::listedPlaylist)

    /**
     * Catalog albums' release dates, up to 100 ids a request (`GET /v1/catalog/{storefront}/albums?ids=`):
     * for a library album whose page came without its catalog relationship's day (回响 / Echoes' fill).
     * Library-only ids (`library:`) have no catalog album to ask and are skipped.
     */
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

    /**
     * Home's Made For You (owner 2026-11-15): the personal mixes Apple Music makes for this account
     * (Favorites Mix, New Music Mix, Chill Mix, Get Up! Mix…), from `GET /v1/me/recommendations`. Its
     * groups and their titles are localized and come and go, so the mixes are picked by id (`pl.pm-`),
     * in Apple's order. A mix the recommendations list without attributes is read from the catalog.
     */
    override suspend fun madeForYou(): List<MadeForYouPlaylist> {
        val listed = madeForYouMixes(all(listOf("v1", "me", "recommendations")))
        val bare = listed.filter { it.title.isBlank() }.map { it.rawId }
        if (bare.isEmpty()) return listed
        val read = page(
            listOf("v1", "catalog", storefront(), "playlists"),
            mapOf("ids" to bare.joinToString(",")),
            personal = true,
        ).resources().map(::madeForYouMix).associateBy { it.rawId }
        return listed.mapNotNull { mix -> if (mix.title.isBlank()) read[mix.rawId] else mix }
            .filter { it.title.isNotBlank() }
    }

    /**
     * A library playlist Apple won't read from the library opens as its catalog playlist when it has one: one the
     * user published, or someone's they saved. Apple has refused a tester's lately edited playlists with a 403
     * while the rest of their library read, and has refused every library read for minutes on end; the catalog
     * read needs no music user token. A token or rate-limit failure fails it as well ([failsCatalogToo]), and a
     * playlist only in the library has no catalog playlist: those fail as they did.
     */
    override suspend fun getPlaylist(id: MediaId): Playlist? {
        val playlist = readPlaylistOrCatalog(id) ?: return null
        return playlist.copy(tracks = regionalTracks(playlist.tracks))
    }

    private suspend fun readPlaylistOrCatalog(id: MediaId): Playlist? {
        if (!id.rawId.startsWith("library:")) return readPlaylist(id)
        return try {
            readPlaylist(id)
        } catch (failure: AppleMusicApiException) {
            if (failure.failsCatalogToo()) throw failure
            val catalog = catalogPlaylists[id.rawId] ?: throw failure
            val read = try {
                readPlaylist(MediaId(this.id, catalog.catalogId))
            } catch (fallbackFailure: Exception) {
                if (fallbackFailure is CancellationException) throw fallbackFailure
                failure.addSuppressed(fallbackFailure)
                throw failure
            } ?: throw failure
            // The library's own name, cover and ownership; the catalog's tracks.
            catalog.listed.copy(
                coverArt = catalog.listed.coverArt ?: read.coverArt,
                comment = catalog.listed.comment ?: read.comment,
                tracks = read.tracks,
                unreadable = read.unreadable,
                songCount = read.songCount,
                durationSec = read.durationSec,
            )
        }
    }

    private suspend fun readPlaylist(id: MediaId): Playlist? {
        val path = path("playlists", id)
        val resource = page(path).resources().firstOrNull() ?: return null
        val playlist = listedPlaylist(resource)
        // Apple answers a personal mix's tracklist with a 500 or a 504 (after 5 s) when it asks for the songs'
        // albums and artists, and serves the bare tracklist (2026-11-15, Pixel Tablet, jp storefront).
        val query = if (id.rawId.startsWith(PERSONAL_MIX_PREFIX)) emptyMap() else trackQuery(id)
        val entries = all(path + "tracks", query)
        val tracks = entries.songTracks()
        return playlist.copy(
            tracks = tracks,
            unreadable = entries.unreadableEntries(),
            songCount = tracks.size,
            durationSec = tracks.sumOf {
                it.durationSec ?: 0
            }
        )
    }

    /** [playlist], remembering a library playlist's catalog playlist for [getPlaylist]. */
    private fun listedPlaylist(resource: JsonObject): Playlist {
        val playlist = playlist(resource)
        if (resource.text("type") == "library-playlists") {
            val catalogId = (resource.attributes()["playParams"] as? JsonObject)?.text("globalId")
            if (catalogId != null && catalogId.startsWith("pl.")) {
                catalogPlaylists[playlist.id.rawId] = CatalogPlaylist(catalogId, playlist)
            }
        }
        return playlist
    }

    override suspend fun search(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val results = page(
            listOf("v1", "catalog", storefront(), "search"),
            mapOf(
                "term" to query,
                "types" to "songs,albums,artists,playlists",
                "limit" to "25",
                "include[songs]" to "albums,artists"
            )
        )["results"]?.jsonObject ?: return SearchResults()
        return SearchResults(
            tracks = regionalTracks(results["songs"]?.jsonObject?.resources().orEmpty().songTracks()),
            albums = regionalAlbums(results["albums"]?.jsonObject?.resources().orEmpty().map(::album)),
            artists = regionalArtists(results["artists"]?.jsonObject?.resources().orEmpty()),
            playlists = results["playlists"]?.jsonObject?.resources().orEmpty().map(::playlist)
        )
    }

    override suspend fun searchLibrary(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val results = page(
            listOf("v1", "me", "library", "search"),
            mapOf(
                "term" to query,
                "types" to "library-songs,library-albums,library-artists,library-playlists",
                "limit" to "25"
            )
        )["results"]?.jsonObject ?: return SearchResults()
        // Two library songs (or albums) can share one catalog identity; the result lists key rows by id.
        return SearchResults(
            tracks = regionalTracks(
                librarySearchSongs(results["library-songs"]?.jsonObject?.resources().orEmpty())
                    .songTracks().distinctBy { it.id },
            ),
            albums = regionalAlbums(
                results["library-albums"]?.jsonObject?.resources().orEmpty().map(::album).distinctBy { it.id },
            ),
            artists = regionalArtists(results["library-artists"]?.jsonObject?.resources().orEmpty()),
            playlists = results["library-playlists"]?.jsonObject?.resources().orEmpty().map(::listedPlaylist)
        )
    }

    /**
     * Library search accepts no include parameter. Resolve its songs (at most 25) through the documented
     * multiple-library-songs endpoint instead. Only an answered catalog relationship replaces anything:
     * search order, metadata and other relationships stay as returned by search. A failed lookup or a
     * missing answer keeps that row's original information; neither proves the song unavailable.
     */
    private suspend fun librarySearchSongs(songs: List<JsonObject>): List<JsonObject> {
        val ids = songs.filter { it.text("type") == "library-songs" && !it.answers("catalog") }
            .mapNotNull { it.text("id") }.distinct()
        if (ids.isEmpty()) return songs
        val checked = try {
            page(path("songs"), mapOf("ids" to ids.joinToString(","), "include" to "catalog"))
                .resources().filter { it.text("type") == "library-songs" && it.answers("catalog") }
                .associateBy { it.text("id") }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return songs
        }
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
                    "offset" to offset.coerceAtLeast(0).toString()
                ),
                next
            )
            tracks += response.resources().songTracks()
            next = response.text("next")
            check(next == null || visited.add(next)) { "Apple Music repeated a pagination link" }
        } while (next != null && tracks.distinctBy { it.id }.size < size)
        return regionalTracks(tracks.distinctBy { it.id }.take(size))
    }

    override suspend fun libraryMembership(trackId: MediaId): Result<LibraryMembership> = cancellableResult {
        require(trackId.provider == id)
        if (trackId.rawId.startsWith("library:")) {
            LibraryMembership.Added
        } else {
            membership(catalogSongId(trackId))
        }
    }

    override suspend fun addToLibrary(trackId: MediaId): Result<LibraryMembership> = cancellableResult {
        require(trackId.provider == id)
        if (trackId.rawId.startsWith("library:")) {
            return@cancellableResult LibraryMembership.Added
        }
        val catalogId = catalogSongId(trackId)
        libraryMutationMutex.withLock {
            if (membership(catalogId) == LibraryMembership.Added) {
                return@withLock LibraryMembership.Added
            }
            // Rechecking an accepted addition must not send a second mutation.
            if (catalogId !in pendingLibraryAdds) {
                api.addSongToLibrary(catalogId)
                pendingLibraryAdds += catalogId
            }
            for (waitMs in listOf(0L, 500L, 1_000L, 2_000L, 4_000L)) {
                delay(waitMs)
                val confirmed = try {
                    membership(catalogId) == LibraryMembership.Added
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Apple accepted the write; failed confirmation cannot turn it into success.
                    return@withLock LibraryMembership.Pending
                }
                if (confirmed) return@withLock LibraryMembership.Added
            }
            LibraryMembership.Pending
        }
    }

    private suspend fun membership(catalogId: String): LibraryMembership {
        if (api.librarySongId(storefront(), catalogId) != null) {
            pendingLibraryAdds -= catalogId
            return LibraryMembership.Added
        }
        return if (catalogId in pendingLibraryAdds) LibraryMembership.Pending else LibraryMembership.NotAdded
    }

    private fun catalogSongId(trackId: MediaId): String {
        require(trackId.rawId.matches(Regex("[0-9]+"))) { "A catalog song ID is required" }
        return trackId.rawId
    }

    private suspend fun <T> cancellableResult(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    // Library membership is not an Apple Music favorite. Unsupported mutations never fake success.
    // One song by id, a catalog or a library one: what a Continue On hand-off reads its queue back with.
    override suspend fun getTrack(id: MediaId): Track? {
        if (id.provider != this.id) return null
        val library = id.rawId.startsWith("library:")
        val query = if (library) mapOf("include" to "catalog,albums,artists") else mapOf("include" to "albums,artists")
        return regionalTracks(page(path("songs", id), query).resources().songTracks()).firstOrNull()
    }

    override suspend fun getStarred() = Starred()
    override suspend fun getRandomSongs(size: Int) = emptyList<Track>()
    override suspend fun getLyrics(trackId: MediaId): Lyrics? = null

    /**
     * A storefront whose own language isn't English names songs in it: on Japan's, Kim Petras is キム・ペトラス.
     * Its catalog answers in English when asked with `l=en-US` (one of the languages it lists), which is what
     * lyrics sources index for songs released in English. Catalog songs only; a storefront already in English
     * (unless the account's [AppleMusicNameRegion] shows another storefront's names), or one that can't answer
     * in it, has nothing to add. Answers are kept per catalog id, misses too.
     */
    override suspend fun alternateNames(trackId: MediaId): TrackNames? {
        if (trackId.provider != MediaId.PROVIDER_APPLE_MUSIC) return null
        val catalogId = trackId.rawId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        synchronized(alternateNamesByCatalogId) {
            if (catalogId in alternateNamesByCatalogId) return alternateNamesByCatalogId[catalogId]
        }
        val shop = storefrontDetails()
        if (ENGLISH !in shop.languages) return null
        // An English storefront's names are English already, unless the account's name region replaced them.
        if (shop.defaultLanguage?.startsWith("en") == true && nameRegion() == AppleMusicNameRegion.Off) return null
        val song = api.resourcePage(
            segments = listOf("v1", "catalog", shop.id, "songs", catalogId),
            personal = false,
            query = mapOf("l" to ENGLISH),
        )["data"]?.jsonArray?.firstOrNull()?.jsonObject?.get("attributes") as? JsonObject
        val title = (song?.get("name") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val artist = (song?.get("artistName") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val names = TrackNames(title, artist).takeIf { title.isNotEmpty() && artist.isNotEmpty() }
        synchronized(alternateNamesByCatalogId) { alternateNamesByCatalogId[catalogId] = names }
        return names
    }

    /**
     * The song's album and artist, read once and kept: its own `albums` and `artists` relationships, in the
     * catalog for a catalog song and in the library (a library album / artist) for one added from elsewhere.
     */
    override suspend fun songLinks(trackId: MediaId): SongLinks? {
        if (trackId.provider != id || trackId.rawId.removePrefix("library:").isBlank()) return null
        val key = trackId.rawId
        synchronized(linksBySong) {
            linksBySong[key]?.let { return it }
        }
        val song = page(path("songs", trackId), mapOf("include" to "albums,artists")).resources().firstOrNull()
        fun first(relation: String) =
            song?.related(relation)?.firstOrNull()?.takeIf { it.text("id") != null }?.mediaId()
        val links = SongLinks(albumId = first("albums"), artistId = first("artists"))
        synchronized(linksBySong) { linksBySong[key] = links }
        return links
    }

    // Catalog ids only (digits; "pl." for curated playlists): a library id
    // ("l.", "i.", "p.") has no public page.
    override suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? {
        if (id.provider != MediaId.PROVIDER_APPLE_MUSIC) return null
        val rawId = id.rawId
        val catalog = rawId.all(Char::isDigit) || (kind == WebLinkKind.Playlist && rawId.startsWith("pl."))
        if (rawId.isBlank() || !catalog) return null
        val shop = runCatching { storefront() }.getOrNull() ?: return null
        return "https://music.apple.com/$shop/${kind.path}/$rawId"
    }
    private fun <T> unsupported(): Result<T> = Result.failure(
        UnsupportedOperationException("Manage this in Apple Music.")
    )
    override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> = unsupported()
    override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> = unsupported()
    // A new library playlist, and songs appended to one: what a copy from another profile needs
    // (Capability.PLAYLIST_IMPORT). Apple's API has no rename, delete or remove for library playlists.
    override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> =
        createPlaylistWithTracks(name, description, emptyList())

    override suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> =
        cancellableResult {
            require(playlistId.provider == id && playlistId.rawId.startsWith("library:")) {
                "A library playlist is required"
            }
            for (batch in tracks.chunked(PLAYLIST_ADD_BATCH)) {
                api.addTracksToLibraryPlaylist(playlistId.rawId.removePrefix("library:"), batch.map(::trackRef))
            }
            null
        }

    /**
     * One create carrying the first [PLAYLIST_ADD_BATCH] songs, then appends: a playlist Apple has only just
     * made may not take an append yet ("There may be a delay before a new resource appears"), so a playlist of
     * up to a batch never sends one.
     */
    override suspend fun createPlaylistWithTracks(
        name: String,
        description: String?,
        tracks: List<MediaId>
    ): Result<Playlist> {
        val refs = try {
            tracks.map(::trackRef)
        } catch (error: IllegalArgumentException) {
            return Result.failure(error)
        }
        val first = refs.take(PLAYLIST_ADD_BATCH)
        val created = cancellableResult {
            playlist(api.createLibraryPlaylist(name, description, first))
        }.getOrElse { return Result.failure(it) }
        var added = first.size
        for (batch in refs.drop(PLAYLIST_ADD_BATCH).chunked(PLAYLIST_ADD_BATCH)) {
            cancellableResult {
                api.addTracksToLibraryPlaylist(created.id.rawId.removePrefix("library:"), batch)
            }.onFailure { return Result.failure(PartialPlaylistImportException(created, added, it)) }
            added += batch.size
        }
        return Result.success(created.copy(songCount = refs.size))
    }

    /** A catalog song by its digits id; a library song (`library:i.…`) as a library song. */
    private fun trackRef(track: MediaId): AppleMusicTrackRef {
        require(track.provider == id) { "An Apple Music song is required" }
        val raw = track.rawId
        return when {
            raw.matches(Regex("[0-9]+")) -> AppleMusicTrackRef(raw, "songs")
            raw.startsWith("library:") -> AppleMusicTrackRef(raw.removePrefix("library:"), "library-songs")
            else -> throw IllegalArgumentException("An Apple Music song is required")
        }
    }

    override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<Track>> =
        api.catalogSongsByIsrc(storefront(), isrcs).mapValues { (_, songs) -> songs.map { it.toTrack() } }

    override suspend fun renamePlaylist(id: MediaId, name: String, description: String?): Result<Unit> = unsupported()
    override suspend fun deletePlaylist(id: MediaId): Result<Unit> = unsupported()
    override suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String?
    ): Result<String?> = unsupported()
    override suspend fun handleFor(track: Track): PlaybackHandle {
        require(track.id.provider == id)
        val catalogId = track.extras["appleMusicCatalogId"] ?: track.id.rawId.takeIf { it.matches(Regex("[0-9]+")) }
        requireNotNull(catalogId) { "This imported song has no Apple Music catalog version. Play it in Apple Music." }
        // Handed over anyway, MusicKit would drop the id and start a song further on. The refusal carries no
        // text of its own, so PlaybackManager shows its localized "Unable to play this song" for it.
        if (track.extras[AppleMusicSong.EXTRA_CATALOG_UNAVAILABLE] == "true") throw IllegalArgumentException()
        return PlaybackHandle.ExternalController(PlaybackHandle.ControllerType.APPLE_MUSIC_KIT, catalogId)
    }

    private fun trackQuery(id: MediaId) = if (id.rawId.startsWith(
            "library:"
        )
    ) {
        mapOf("include" to "catalog")
    } else {
        mapOf("include" to "albums,artists")
    }
    private fun List<JsonObject>.songTracks() = filter {
        it.text("type") in SONG_TYPES
    }.map { AppleMusicSong.fromJson(it).toTrack() }

    /** A playlist's entries [songTracks] leaves out (music videos), at their places, for a backup. */
    private fun List<JsonObject>.unreadableEntries(): List<PlaylistUnreadableItem> = mapIndexedNotNull { index, entry ->
        val type = entry.text("type")
        if (type in SONG_TYPES) return@mapIndexedNotNull null
        val attributes = entry["attributes"] as? JsonObject
        PlaylistUnreadableItem(
            position = index,
            title = attributes?.text("name"),
            artist = attributes?.text("artistName"),
            reason = if (type?.contains("music-videos") == true) {
                PlaylistUnreadableItem.Reason.Video
            } else {
                PlaylistUnreadableItem.Reason.Unavailable
            },
        )
    }

    companion object {
        private val SONG_TYPES = setOf("songs", "library-songs")

        private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull
        private fun JsonObject.resources() = get("data")?.jsonArray.orEmpty().map { it.jsonObject }
        private fun JsonObject.related(name: String) =
            get("relationships")?.jsonObject?.get(name)?.jsonObject?.resources().orEmpty()

        /** Whether the response carries the [name] relationship's answer, even an empty one. */
        private fun JsonObject.answers(name: String): Boolean =
            ((get("relationships") as? JsonObject)?.get(name) as? JsonObject)?.get("data") is JsonArray

        /**
         * The album's whole tracklist as its own response embeds it (Albums `tracks` includes objects, 300 at
         * most), or null when the tracklist must be read on its own: the relationship has a `next` page, is
         * missing or empty, or a song lacks its attributes or the album and artist relationships the
         * tracklist request includes.
         */
        private fun JsonObject.embeddedTracks(): List<JsonObject>? {
            val tracks = (get("relationships") as? JsonObject)?.get("tracks") as? JsonObject ?: return null
            if ((tracks["next"] as? JsonPrimitive)?.contentOrNull != null) return null
            val data = (tracks["data"] as? JsonArray)?.map { it as? JsonObject ?: return null }
            if (data.isNullOrEmpty()) return null
            val songsComplete = data.filter { it.text("type") == "songs" }.all { song ->
                val relationships = song["relationships"] as? JsonObject
                song["attributes"] is JsonObject &&
                    SongRelationships.all { name ->
                        (relationships?.get(name) as? JsonObject)?.get("data") is JsonArray
                    }
            }
            return data.takeIf { songsComplete }
        }
        private fun JsonObject.attributes() = get("attributes")?.jsonObject ?: JsonObject(emptyMap())
        private fun JsonObject.mediaId() = MediaId(
            MediaId.PROVIDER_APPLE_MUSIC,
            (if (text("type")?.startsWith("library-") == true) "library:" else "") + requireNotNull(text("id"))
        )
        private fun JsonObject.cover() = get(
            "artwork"
        )?.jsonObject?.text("url")?.replace("{w}", "600")?.replace("{h}", "600")?.let(CoverRef::Url)
        internal fun album(resource: JsonObject): Album {
            val a = resource.attributes()
            val artist = resource.related("artists").firstOrNull()
            val catalog = resource.related("catalog").firstOrNull { it.text("type") == "albums" }
            val releaseDate = appleReleaseDate(a.text("releaseDate"), catalog?.attributes()?.text("releaseDate"))
            return Album(
                catalog?.mediaId() ?: resource.mediaId(), a.text("name").orEmpty(), a.text("artistName"), artist?.mediaId(), a.cover(),
                a["trackCount"]?.jsonPrimitive?.intOrNull, null, releaseDate?.year,
                (a["genreNames"] ?: catalog?.attributes()?.get("genreNames"))
                    ?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull, addedAt = a.text("dateAdded"),
                libraryAddedAt = a.text("dateAdded"),
                releaseDate = releaseDate,
                // A catalog album names its label; a library album only through its catalog relationship.
                recordLabels = listOfNotNull(
                    (a.text("recordLabel") ?: catalog?.attributes()?.text("recordLabel"))?.trim()?.takeIf(String::isNotEmpty),
                ),
                // A catalog album's default attributes carry Apple's notes; a library album has them only
                // through its catalog relationship.
                editorialNotes = appleEditorialNotes(a["editorialNotes"] as? JsonObject)
                    ?: appleEditorialNotes(catalog?.attributes()?.get("editorialNotes") as? JsonObject),
                // A library album without its own rating takes its catalog album's, like the genre.
                contentRating = ContentRating.fromAppleMusic(a.text("contentRating"))
                    ?: ContentRating.fromAppleMusic(catalog?.attributes()?.text("contentRating")),
                releaseType = appleReleaseType(a, catalog?.attributes()),
                artistCredits = appleArtistCredits(resource),
            )
        }

        /**
         * Every artist of the album's `artists` relationship that came with its name (the album reads
         * include it), when there are several: "JAY-Z & Kanye West" is two pages. A lone artist is the
         * album's [Album.artistId] already.
         */
        internal fun appleArtistCredits(resource: JsonObject): List<ArtistCredit> {
            val artists = resource.related("artists").filter { it.text("id") != null }
            if (artists.size < 2) return emptyList()
            return artists.mapNotNull { artist ->
                val name = artist.attributes().text("name")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
                ArtistCredit(name, artist.mediaId())
            }.takeIf { it.size > 1 }.orEmpty()
        }

        /**
         * Apple Music has no release-type field: a compilation says `isCompilation`, a single `isSingle`,
         * and an EP only by its name, which Apple ends with " - EP" (a single's with " - Single"). A
         * catalog album that answers `isSingle` false and isn't named an EP is an album. A library album
         * carries none of the flags, so its catalog album's are read; with neither, unknown.
         */
        internal fun appleReleaseType(own: JsonObject, catalog: JsonObject?): ReleaseType? {
            val name = own.text("name") ?: catalog?.text("name")
            fun flag(key: String) = (own[key] ?: catalog?.get(key))?.jsonPrimitive?.booleanOrNull
            // The rule is :shared's (golden release-marks.json), so iOS and HarmonyOS read the same kind.
            return YoinReleaseMarks.appleMusicReleaseType(name, flag("isCompilation"), flag("isSingle"))
        }

        /**
         * Apple's `editorialNotes` as plain text: `standard`, else `short`; null when neither has words (the
         * rule and the HTML stripping are :shared's, so iOS reads the same notes).
         */
        internal fun appleEditorialNotes(notes: JsonObject?): String? {
            notes ?: return null
            return YoinAlbumAbout.editorialNotes(standard = notes.text("standard"), short = notes.text("short"))
        }

        /**
         * An album's `releaseDate` ("2023-10-27", or just "2023"). A library album often carries only the
         * year, or nothing, while its `catalog` album has the full date: the catalog's is used when the
         * library's is missing, or is less precise and the same year (a different year is a different
         * release, so the library's own stays).
         */
        internal fun appleReleaseDate(own: String?, catalog: String?): ReleaseDate? {
            val mine = ReleaseDate.parseIso(own)
            val theirs = ReleaseDate.parseIso(catalog)
            return when {
                mine == null -> theirs
                theirs == null || theirs.year != mine.year -> mine
                else -> mine.orMorePrecise(theirs)
            }
        }

        /**
         * A library artist keeps its library id (it opens its library artist page), but has no artwork of its
         * own: its portrait is the catalog artist's, when the request included the `catalog` relationship.
         */
        internal fun artist(resource: JsonObject): Artist {
            val a = resource.attributes()
            val portrait = a.cover() ?: resource.related("catalog")
                .firstOrNull { it.text("type") == "artists" }
                ?.attributes()
                ?.cover()
            return Artist(resource.mediaId(), a.text("name").orEmpty(), null, portrait)
        }

        /** The personal mixes among the recommendation [groups], once each, in Apple's order. */
        internal fun madeForYouMixes(groups: List<JsonObject>): List<MadeForYouPlaylist> = groups
            .flatMap { group -> group.related("contents") }
            .filter { it.text("type") == "playlists" && it.text("id")?.startsWith(PERSONAL_MIX_PREFIX) == true }
            .map(::madeForYouMix)
            .distinctBy { it.rawId }

        /** One personal mix; a blank title when Apple listed it without attributes. */
        internal fun madeForYouMix(resource: JsonObject): MadeForYouPlaylist {
            val a = resource.attributes()
            return MadeForYouPlaylist(
                rawId = requireNotNull(resource.text("id")),
                title = a.text("name").orEmpty(),
                subtitle = a["description"]?.jsonObject?.text("short")
                    ?: a["description"]?.jsonObject?.text("standard")
                    ?: a.text("curatorName").orEmpty(),
                imageUrl = (a.cover() as? CoverRef.Url)?.url,
                kind = MadeForYouKind.AppleMix,
                provider = MediaId.PROVIDER_APPLE_MUSIC,
            )
        }

        internal fun playlist(resource: JsonObject): Playlist {
            val a = resource.attributes()
            return Playlist(
                resource.mediaId(),
                a.text("name").orEmpty(),
                a.text("curatorName"),
                a.cover(),
                null,
                null,
                canWrite = false,
                comment = a["description"]?.jsonObject?.text("standard"),
                // A library playlist's; a catalog playlist has none.
                libraryAddedAt = a.text("dateAdded"),
                // Apple names no owner, but only the user's own library playlists are editable
                // (its Purchased and Favorites Mix are not). Never canWrite: Yoin only makes new ones (a copy).
                ownedByMe = if (resource.text("type") == "library-playlists") {
                    a["canEdit"]?.jsonPrimitive?.booleanOrNull
                } else {
                    null
                }
            )
        }
    }
}

/** A library playlist's catalog playlist ([catalogId], `pl.…`) and the library playlist as Apple [listed] it. */
private data class CatalogPlaylist(val catalogId: String, val listed: Playlist)

/** One tracklist read in flight, its failure kept as a Result for the caller to weigh (`attempt`). */
private typealias TracklistRead = Deferred<Result<List<JsonObject>>>

/** See [AppleMusicSource.refreshPlaybackToken]. */
private const val PlaybackTokenMinValiditySeconds = 300L

/** recent/played pages (10 each) read at most: Apple keeps only a short history anyway. */
private const val RecentPlayedMaxPages = 5

/** The language [AppleMusicSource.alternateNames] asks the catalog for. */
private const val ENGLISH = "en-US"

/** Songs whose English names [AppleMusicSource.alternateNames] keeps: a few albums' worth. */
private const val ALTERNATE_NAMES_MEMORY = 256

/** recent/played's largest page. */
private val RecentPlayedPageQuery = mapOf("limit" to "10")

/**
 * [RecentPlayedPageQuery] with each library album's catalog album. Scoped to `library-albums` (Apple's
 * "Scoping Parameters"): the page mixes in catalog albums, playlists and stations, which have no
 * `catalog` relationship to include.
 */
/** Catalog ids per `ids=` request (Apple's documented maximum). */
private const val CatalogBatch = 100

private val RecentPlayedCatalogQuery = RecentPlayedPageQuery + ("include[library-albums]" to "catalog")

/** Apple's largest page for library collections and the artist albums relationship (default 25). */
private val PageLimitQuery = mapOf("limit" to "100")

/** Apple Music's personal mixes are catalog playlists with this id prefix (`pl.pm-…`). */
private const val PERSONAL_MIX_PREFIX = "pl.pm-"

/** A library artist with its catalog artist, the only one of the two that has a portrait. */
private val LibraryArtistQuery = mapOf("include" to "catalog")

/** Library › Artists: full pages, each artist with its catalog artist ([LibraryArtistQuery]). */
private val LibraryArtistsQuery = PageLimitQuery + LibraryArtistQuery

/** A library album's tracks, each with its catalog song: what marks the catalog album's rows. */
private val LibraryTracksQuery = mapOf("include" to "catalog")

/** The relationships a tracklist's songs carry: their album and artist, as navigation targets. */
private val SongRelationships = listOf("albums", "artists")
private val SongRelationshipsInclude = SongRelationships.joinToString(",")

/** The catalog album with its artists and the user's copy (`library` needs the Music User Token). */
private val CatalogAlbumQuery = mapOf("include" to "artists,library")

/**
 * [CatalogAlbumQuery] with the songs' relationships as well. A type-scoped include applies to every
 * resource of that type in the response (Apple's "Scoping Parameters"), so the songs embedded in the
 * album's `tracks` arrive as the tracklist request would return them, and that request is skipped.
 */
private val CatalogAlbumWithSongsQuery = CatalogAlbumQuery + ("include[songs]" to SongRelationshipsInclude)

/**
 * [CatalogAlbumWithSongsQuery] with each song's `library` relationship too: the row's own membership,
 * whatever the album's `library` relationship says (Apple can leave that out while the library holds a
 * copy of some of its songs). Navigation targets only need [SongRelationships], so a song that comes
 * without `library` still counts as complete.
 */
private val CatalogAlbumWithSongLibraryQuery =
    CatalogAlbumQuery + ("include[songs]" to "$SongRelationshipsInclude,library")

/**
 * recently-added pages 10 at a time by default, so filling Library › Albums took ~15 serial
 * requests. Its page limit is undocumented: ask for 25, and [getAlbumList] falls back to Apple's
 * default page if the size is refused.
 */
private val RecentlyAddedPageQuery = mapOf("limit" to "25")
