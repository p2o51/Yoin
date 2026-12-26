package com.gpo.yoin.data.source.spotify

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.PlaylistContents
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.supervisorScope

/**
 * [MusicLibrary] implementation for [SpotifyMusicSource], reading through [SpotifyApiClient]
 * and the source's single-flight library caches.
 */
internal class SpotifyLibraryFacade(
    private val apiClient: SpotifyApiClient,
    private val playlistTrackOffsetsById: ConcurrentHashMap<String, List<ListedPlaylistEntry>>,
    private val savedTracks: suspend () -> List<SpotifySavedTrackObject>,
    private val savedAlbums: suspend () -> List<SpotifySavedAlbumObject>,
    private val currentUserPlaylists: suspend () -> List<SpotifyPlaylistObject>,
    /** `/me/playlists` read within the last few seconds (Add to playlist needs current snapshot ids). */
    private val recentUserPlaylists: suspend () -> List<SpotifyPlaylistObject> = currentUserPlaylists,
    private val followedArtists: suspend () -> List<SpotifyArtistObject>,
    private val recentlyPlayed: suspend () -> List<SpotifyPlayHistoryObject>,
    private val savedTrackIds: suspend () -> Set<String>,
    private val savedAlbumIds: suspend () -> Set<String>,
    private val followedArtistIds: suspend () -> Set<String>,
    private val knownSavedTrackIds: () -> Set<String>,
    private val knownSavedAlbumIds: () -> Set<String>,
    private val knownFollowedArtistIds: () -> Set<String>,
) : MusicLibrary {

    override suspend fun ping(): Boolean {
        apiClient.getMe()
        return true
    }

    override suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> = recentlyPlayed()
        .mapNotNull { play -> play.track?.album?.toAlbum() }
        .distinctBy { it.id }
        .take(size.coerceAtLeast(0))

    override suspend fun getAlbumList(type: String, size: Int, offset: Int): List<Album> {
        val savedAlbumIds = savedAlbumIds()
        // Exclude albums removed locally that Spotify's cached list still contains.
        val albums = savedAlbums().filter { savedAlbum -> savedAlbum.album?.id in savedAlbumIds }
        val mapped = when (type) {
            "alphabeticalByName" -> albums.sortedBy { it.album?.name?.lowercase().orEmpty() }
            "recent" -> albums.sortedByDescending { it.addedAt.orEmpty() }
            "random" -> albums.shuffled()
            else -> albums
        }.mapNotNull { savedAlbum ->
            savedAlbum.album?.let { album ->
                album.toSimplifiedAlbum().toAlbum(
                    savedAlbumIds = savedAlbumIds,
                    contentRating = album.contentRating(),
                )
            }?.copy(addedAt = savedAlbum.addedAt, libraryAddedAt = savedAlbum.addedAt)
        }
        return mapped.drop(offset.coerceAtLeast(0)).take(size.coerceAtLeast(0))
    }

    // Uses only already-warm saved track ids; live heart state is reconciled by YoinRepository.
    override suspend fun getAlbum(id: MediaId): Album? = withSpotifyId(id) { rawId ->
        val album = orNullIfNotFound { apiClient.getAlbum(rawId) } ?: return@withSpotifyId null
        val tracks = apiClient.getAlbumTracks(rawId, firstPage = album.tracks)
        album.toAlbum(
            savedTrackIds = knownSavedTrackIds(),
            tracksOverride = tracks,
        )
    }

    override suspend fun getTrack(id: MediaId): Track? = withSpotifyId(id) { rawId ->
        orNullIfNotFound { apiClient.getTrack(rawId) }?.takeIf { it.id != null }?.toTrack()
    }

    override suspend fun getArtists(): List<ArtistIndex> = libraryArtists().toArtistIndices()

    override suspend fun getArtist(id: MediaId): ArtistDetail? = withSpotifyId(id) { rawId ->
        supervisorScope {
            val followedIds = async { followedArtistIds() }
            val releases = async { apiClient.getArtistAlbums(rawId) }
            val artist = orNullIfNotFound { apiClient.getArtist(rawId) }
                ?: return@supervisorScope cancelAndReturnNull()
            val albums = releases.await()
                .distinctBy(SpotifySimplifiedAlbumObject::id)
                .map { it.toAlbum() }
                .sortedWith(compareByDescending<Album> { it.year ?: Int.MIN_VALUE }.thenBy { it.name.lowercase() })
            artist.toArtistDetail(
                albums = albums,
                isStarred = rawId in followedIds.await(),
            )
        }
    }

    override suspend fun getPlaylists(): List<Playlist> {
        val meId = apiClient.getCurrentUserId()
        return currentUserPlaylists()
            .sortedBy { it.name.lowercase() }
            .map { playlist ->
                playlist.toPlaylist(canWrite = playlist.owner?.id == meId, ownedByMe = playlist.ownedBy(meId))
            }
    }

    /**
     * The user's own and collaborative playlists in `/me/playlists` order. The Web API documents no
     * order for that list; it comes back as the user's library lists it (newest created or followed
     * first, or the order they dragged it into), which is the Recent sort's fallback. It keeps no
     * modified time (`snapshot_id` is an opaque version), so the time comes from [playlistContents].
     */
    override suspend fun addablePlaylists(): List<Playlist> {
        val meId = apiClient.getCurrentUserId()
        return recentUserPlaylists()
            .filter { it.owner?.id == meId || it.collaborative == true }
            .map { playlist ->
                playlist.toPlaylist(canWrite = playlist.owner?.id == meId, ownedByMe = playlist.ownedBy(meId))
            }
    }

    /**
     * Each entry's uri and `added_at` only ([SpotifyApiClient.getPlaylistIndex]), up to
     * [PLAYLIST_INDEX_LIMIT] entries; the newest `added_at` is when a song last went in. Local files
     * and episodes are left out of the ids. A playlist whose items Spotify refuses (403) is unreadable.
     */
    override suspend fun playlistContents(playlist: Playlist): PlaylistContents? = withSpotifyId(playlist.id) { rawId ->
        val items = try {
            apiClient.getPlaylistIndex(rawId, limit = PLAYLIST_INDEX_LIMIT)
        } catch (e: SpotifyAuthException) {
            if (e.code == HTTP_FORBIDDEN || e.code == HTTP_NOT_FOUND_CODE) return@withSpotifyId null
            throw e
        }
        val total = playlist.songCount
        PlaylistContents(
            trackIds = items.mapNotNullTo(HashSet()) { item ->
                item.uri?.takeIf { it.startsWith(TRACK_URI_PREFIX) }?.removePrefix(TRACK_URI_PREFIX)
            },
            latestAddedAt = items.mapNotNull { it.addedAt?.takeIf(String::isNotBlank) }.maxOrNull(),
            complete = items.size < PLAYLIST_INDEX_LIMIT || (total != null && items.size >= total),
        )
    }

    override suspend fun getPlaylist(id: MediaId): Playlist? = readPlaylist(id, limit = null)

    override suspend fun getPlaylistInFull(id: MediaId): Playlist? = readPlaylist(id, limit = FULL_PLAYLIST_LIMIT)

    private suspend fun readPlaylist(id: MediaId, limit: Int?): Playlist? = withSpotifyId(id) { rawId ->
        supervisorScope {
            val meId = async { apiClient.getCurrentUserId() }
            val playlist = orNullIfNotFound { apiClient.getPlaylist(rawId) }
            if (playlist == null) {
                playlistTrackOffsetsById.remove(rawId)
                // Spotify-owned mixes return 404 from Web API; read them through App Remote when available.
                val made = if (isSpotifyMadePlaylist(rawId)) {
                    SpotifyContentBridge.browser?.spotifyMadePlaylist(rawId)
                } else {
                    null
                }
                if (made != null) {
                    playlistTrackOffsetsById[rawId] = made.tracks.mapIndexed { index, track ->
                        ListedPlaylistEntry(offset = index, trackRawId = track.id.rawId)
                    }
                }
                meId.cancel()
                return@supervisorScope made
            }
            // Development-mode apps receive 403 for non-owned, non-collaborative playlist items;
            // still open the playlist header with tracksUnavailable = true.
            val items = try {
                if (limit == null) {
                    apiClient.getPlaylistItems(rawId, firstPage = playlist.entries)
                } else {
                    apiClient.getPlaylistItems(rawId, firstPage = playlist.entries, limit = limit)
                }
            } catch (e: SpotifyAuthException) {
                if (e.code != HTTP_FORBIDDEN) throw e
                null
            }
            val indexedTracks = items?.toTracksWithPlaylistOffsets(savedTrackIds = knownSavedTrackIds())
            playlistTrackOffsetsById[rawId] = indexedTracks.orEmpty().map { (offset, track) ->
                ListedPlaylistEntry(offset = offset, trackRawId = track.id.rawId)
            }
            playlist.toPlaylist(
                tracks = indexedTracks.orEmpty().map { it.second },
                canWrite = playlist.owner?.id == meId.await(),
                ownedByMe = playlist.ownedBy(meId.await()),
            ).copy(
                tracksUnavailable = indexedTracks == null,
                unreadable = if (limit == null || items == null) emptyList() else items.unreadableItems(),
                entryCount = if (limit == null) null else playlist.entries?.total,
            )
        }
    }

    override suspend fun getStarred(): Starred {
        val savedTrackIds = savedTrackIds()
        val savedAlbumIds = savedAlbumIds()
        val followedArtistIds = followedArtistIds()
        val tracks = savedTracks()
            .mapNotNull { savedTrack ->
                savedTrack.track?.toTrack(savedTrackIds = savedTrackIds)
                    ?.copy(addedAt = savedTrack.addedAt)
            }
        val albums = savedAlbums()
            .mapNotNull { savedAlbum ->
                savedAlbum.album?.let { album ->
                    album.toSimplifiedAlbum().toAlbum(
                        savedAlbumIds = savedAlbumIds,
                        contentRating = album.contentRating(),
                    )
                }?.copy(addedAt = savedAlbum.addedAt)
            }
        val artists = followedArtists()
            .map { artist -> artist.toArtist(isStarred = artist.id in followedArtistIds) }
        return toStarred(tracks = tracks, albums = albums, artists = artists)
    }

    override suspend fun getRandomSongs(size: Int): List<Track> =
        savedTracks()
            .mapNotNull { savedTrack ->
                savedTrack.track?.let { track ->
                    track.toTrack(savedTrackIds = setOf(track.id).filterNotNull().toSet())
                        .copy(addedAt = savedTrack.addedAt)
                }
            }
            .shuffled()
            .take(size.coerceAtLeast(0))

    override suspend fun search(query: String): SearchResults =
        apiClient.search(query = query).toSearchResults(
            savedTrackIds = knownSavedTrackIds(),
            savedAlbumIds = knownSavedAlbumIds(),
            followedArtistIds = knownFollowedArtistIds(),
        )

    override suspend fun searchMore(query: String, type: SearchResultType, offset: Int): SearchResults =
        apiClient.search(query = query, types = type.spotifyType, offset = offset).toSearchResults(
            savedTrackIds = knownSavedTrackIds(),
            savedAlbumIds = knownSavedAlbumIds(),
            followedArtistIds = knownFollowedArtistIds(),
        )

    // Spotify has no batch ISRC lookup; search sequentially under the rate-limit gate and skip failures.
    override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<Track>> {
        val found = linkedMapOf<String, List<Track>>()
        for (isrc in isrcs.map { it.trim().uppercase() }.filter { it.matches(ISRC_PATTERN) }.distinct()) {
            val tracks = runSuspendCatching {
                apiClient.search(query = "isrc:$isrc", types = "track").toSearchResults().tracks
            }.getOrElse { continue }
            val exact = tracks.filter { (it.extras[Track.EXTRA_ISRC] ?: isrc) == isrc }
            if (exact.isNotEmpty()) found[isrc] = exact
        }
        return found
    }

    private suspend fun libraryArtists(): List<Artist> {
        val followed = followedArtists()
        val followedIds = followed.mapTo(linkedSetOf(), SpotifyArtistObject::id)
        val merged = linkedMapOf<MediaId, Artist>()

        fun absorb(artist: Artist) {
            val existing = merged[artist.id]
            merged[artist.id] = if (existing == null) {
                artist
            } else {
                existing.copy(
                    albumCount = existing.albumCount ?: artist.albumCount,
                    coverArt = existing.coverArt ?: artist.coverArt,
                    isStarred = existing.isStarred || artist.isStarred,
                )
            }
        }

        followed.forEach { artist ->
            absorb(artist.toArtist(isStarred = true))
        }

        savedAlbums().forEach { savedAlbum ->
            val album = savedAlbum.album ?: return@forEach
            val coverArt = album.bestImageUrl()?.let(CoverRef::Url)
            album.artists.forEach { artist ->
                absorb(
                    Artist(
                        id = MediaId.spotify(artist.id),
                        name = artist.name,
                        albumCount = null,
                        coverArt = coverArt,
                        isStarred = artist.id in followedIds,
                    ),
                )
            }
        }

        savedTracks().forEach { savedTrack ->
            val track = savedTrack.track ?: return@forEach
            val coverArt = track.album?.bestImageUrl()?.let(CoverRef::Url)
            track.artists.forEach { artist ->
                absorb(
                    Artist(
                        id = MediaId.spotify(artist.id),
                        name = artist.name,
                        albumCount = null,
                        coverArt = coverArt,
                        isStarred = artist.id in followedIds,
                    ),
                )
            }
        }

        return merged.values.toList()
    }

    /** Cancels sibling reads started inside a `supervisorScope` when the primary entity is 404. */
    private fun CoroutineScope.cancelAndReturnNull(): Nothing? {
        coroutineContext.cancelChildren()
        return null
    }

    companion object {
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND_CODE = 404
        private const val TRACK_URI_PREFIX = "spotify:track:"

        /** Entries read per playlist for Saved in: 40 pages of 50; past it a playlist is "not fully checked". */
        const val PLAYLIST_INDEX_LIMIT = 2_000

        /** Spotify's upper bound on playlist length, used by full backup reads. */
        private const val FULL_PLAYLIST_LIMIT = 10_000

        /** Standard ISRC format: 2-letter country, 3-char registrant, 2-digit year, 5-digit designation. */
        private val ISRC_PATTERN = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
    }
}

private val SearchResultType.spotifyType: String
    get() = when (this) {
        SearchResultType.Tracks -> "track"
        SearchResultType.Albums -> "album"
        SearchResultType.Artists -> "artist"
        SearchResultType.Playlists -> "playlist"
    }
