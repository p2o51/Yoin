package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/**
 * Fetches catalog and library albums with graceful include-refusal fallbacks and library-membership
 * marking. Library albums that resolve to a catalog album open as the full catalog tracklist with
 * the user's added tracks marked; unmatched or imported library albums retain their library tracks.
 */
internal class AppleMusicAlbumFetcher(
    private val pathFor: suspend (kind: String, mediaId: MediaId?) -> List<String>,
    private val fetchPage: suspend (
        path: List<String>,
        query: Map<String, String>,
        personal: Boolean?,
    ) -> JsonObject,
    private val fetchAll: suspend (
        path: List<String>,
        query: Map<String, String>,
    ) -> List<JsonObject>,
) {
    // Sticky once Apple rejects `include[songs]=...,library` with 400 while serving without `library`.
    @Volatile
    private var albumSongsRefuseLibrary = false

    suspend fun readAlbum(id: MediaId): Album? {
        if (!id.rawId.startsWith("library:")) return catalogAlbum(id, libraryCopyTracks = null)
        val path = pathFor("albums", id)
        return coroutineScope {
            // Read the user's tracklist alongside the album metadata so it is ready whether the album
            // opens as its catalog match (for membership marks) or stays a library-only album.
            val libraryTracks = async { runSuspendCatching { fetchAll(path + "tracks", LibraryTracksQuery) } }
            val resource = fetchPage(path, mapOf("include" to "artists,catalog"), null)
                .resources().firstOrNull() ?: run {
                libraryTracks.cancel()
                return@coroutineScope null
            }
            val catalog = resource.related("catalog").firstOrNull { it.text("type") == "albums" }
            if (catalog != null) {
                try {
                    catalogAlbum(catalog.mediaId(), libraryTracks)?.let { return@coroutineScope it }
                } catch (error: AppleMusicApiException) {
                    // Preserve the user's library tracklist when the storefront no longer serves the catalog match.
                    if (error.failsCatalogToo()) throw error
                }
            }
            val mappedAlbum = AppleMusicCatalogMapper.album(resource).copy(id = id)
            val tracks = libraryTracks.await().getOrThrow().songTracks()
                .map { track ->
                    track.copy(albumId = track.albumId ?: id, artistId = track.artistId ?: mappedAlbum.artistId)
                }
                .distinctBy { it.id }
            mappedAlbum.withTracks(tracks)
        }
    }

    /**
     * Fetches a catalog album and merges library membership markers. [libraryCopyTracks] reuses an
     * in-flight library tracklist read when opened from a library album; otherwise the user's copy is
     * discovered from the catalog album's `library` relationship.
     */
    private suspend fun catalogAlbum(id: MediaId, libraryCopyTracks: TracklistRead?): Album? = coroutineScope {
        val path = pathFor("albums", id)
        var libraryKnown = true
        var tracklistRead: TracklistRead? = null
        val query = if (albumSongsRefuseLibrary) CatalogAlbumWithSongsQuery else CatalogAlbumWithSongLibraryQuery
        val response = try {
            fetchPage(path, query, true)
        } catch (error: AppleMusicApiException) {
            if (error.failsCatalogToo()) throw error
            var failure = error
            val refused = (error.failure as? AppleMusicApiFailure.Http)?.status == 400
            val withoutSongsLibrary = if (query === CatalogAlbumWithSongLibraryQuery && refused) {
                try {
                    fetchPage(path, CatalogAlbumWithSongsQuery, true).also { albumSongsRefuseLibrary = true }
                } catch (retryError: AppleMusicApiException) {
                    if (retryError.failsCatalogToo()) throw retryError
                    failure = retryError
                    null
                }
            } else {
                null
            }
            withoutSongsLibrary ?: run {
                // Start the standalone tracklist read immediately while falling back on album metadata.
                tracklistRead = async { runSuspendCatching { catalogTracks(path) } }
                personalAlbumWithoutSongs(path, failure) ?: run {
                    // Personal lookup failed (400/500); open the plain catalog album without membership marks.
                    libraryKnown = false
                    fetchPage(path, mapOf("include" to "artists"), null)
                }
            }
        }
        val resource = response.resources().firstOrNull() ?: run {
            tracklistRead?.cancel()
            return@coroutineScope null
        }
        val mappedAlbum = AppleMusicCatalogMapper.album(resource)
        // Run the user's library copy read and the catalog tracklist read concurrently; resolve in
        // library-then-catalog order so error precedence stays deterministic.
        val libraryRead = libraryCopyTracks
            ?: resource.related("library").firstOrNull { it.text("type") == "library-albums" }?.let { copy ->
                async { runSuspendCatching { fetchAll(pathFor("albums", copy.mediaId()) + "tracks", LibraryTracksQuery) } }
            }
        val catalogRead = tracklistRead
            ?: resource.embeddedTracks()?.let { CompletableDeferred(Result.success(it)) }
            ?: async { runSuspendCatching { catalogTracks(path) } }
        // First library song wins when Apple holds duplicate library entries for one catalog song.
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
        // Only treat absence of a library copy as confirmed "not added" when the response explicitly
        // answered the `library` relationship; an omitted relationship leaves rows unconfirmed ("false").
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
                    extras = extras,
                )
            }
        mappedAlbum.withTracks(tracks)
    }

    /**
     * Retries the personal album read without song-level includes when [failure] may indicate
     * Apple refused the scoped include. Returns null if the failure is unrelated or the retry fails.
     */
    private suspend fun personalAlbumWithoutSongs(
        path: List<String>,
        failure: AppleMusicApiException,
    ): JsonObject? {
        if (!failure.mayRefuseInclude()) return null
        return try {
            fetchPage(path, CatalogAlbumQuery, true)
        } catch (error: AppleMusicApiException) {
            if (error.failsCatalogToo()) throw error
            null
        }
    }

    /** Fetches the catalog tracklist with song relationships, falling back to bare tracks on HTTP errors. */
    private suspend fun catalogTracks(path: List<String>): List<JsonObject> = try {
        fetchAll(path + "tracks", mapOf("include" to SONG_RELATIONSHIPS_INCLUDE))
    } catch (error: AppleMusicApiException) {
        if (error.failure !is AppleMusicApiFailure.Http) throw error
        fetchAll(path + "tracks", emptyMap())
    }
}

/** HTTP statuses Apple returns when refusing an `include` parameter (400 or 5xx, never auth/429). */
internal fun AppleMusicApiException.mayRefuseInclude(): Boolean {
    val status = (failure as? AppleMusicApiFailure.Http)?.status ?: return false
    return status == 400 || status >= 500
}

/** Auth or rate-limit failures that will also fail a plain catalog fallback request. */
internal fun AppleMusicApiException.failsCatalogToo(): Boolean = when (failure) {
    AppleMusicApiFailure.DeveloperTokenRequired,
    AppleMusicApiFailure.DeveloperTokenRejected,
    AppleMusicApiFailure.RateLimited -> true
    else -> false
}

private typealias TracklistRead = Deferred<Result<List<JsonObject>>>

private val LibraryTracksQuery = mapOf("include" to "catalog")
private val CatalogAlbumQuery = mapOf("include" to "artists,library")
private val CatalogAlbumWithSongsQuery = CatalogAlbumQuery + ("include[songs]" to SONG_RELATIONSHIPS_INCLUDE)
private val CatalogAlbumWithSongLibraryQuery =
    CatalogAlbumQuery + ("include[songs]" to "$SONG_RELATIONSHIPS_INCLUDE,library")
