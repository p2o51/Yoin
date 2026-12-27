package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.data.source.PlayReport
import com.gpo.yoin.data.source.PlayReportRejectedException
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.subsonic.EXTRA_SIZE
import com.gpo.yoin.data.source.subsonic.SubsonicReadCache
import com.gpo.yoin.shared.data.plex.PlexAlbumOrder
import com.gpo.yoin.shared.data.plex.PlexClient
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.shared.data.plex.PlexTrackOrder
import com.gpo.yoin.util.runSuspendCatching

/**
 * [MusicSource] backed by one music library of a Plex Media Server, over :shared's
 * [com.gpo.yoin.shared.data.plex.PlexClient]. [session] keeps the way to the server; this only asks.
 *
 * What it hands out names pictures and songs by [PlexUrls], never by an address with a token.
 */
class PlexMusicSource internal constructor(
    private val session: PlexSession,
    clock: () -> Long = System::currentTimeMillis,
    readCacheTtlMs: Long = READ_CACHE_TTL_MS,
) : MusicSource {

    private val libraryId = session.credentials.libraryId

    /** Coalesced list reads, as Subsonic's: a switch, Home and Library landing together ask once. */
    private val readCache = SubsonicReadCache(ttlMs = readCacheTtlMs, clock = clock)

    override val id: String = MediaId.PROVIDER_PLEX
    override val capabilities: Set<Capability> = ServiceFeatureCatalog.plex.capabilities
    override val profileId: String = session.profileId

    // Looking for the server may go from its home address to the relay before one answers.
    override val pingTimeoutMs: Long get() = PING_TIMEOUT_MS

    private val library = object : MusicLibrary {
        override suspend fun ping(): Boolean {
            session.call { it.libraries() }
            return true
        }

        override suspend fun getAlbumList(type: String, size: Int, offset: Int): List<Album> {
            // No hearts on Plex, and no other order Subsonic names (byYear, byGenre) is asked for.
            val order = PlexAlbumOrder.entries.firstOrNull { it.name.replace("_", "").equals(type, ignoreCase = true) }
                ?: return emptyList()
            suspend fun read() = session.call { client ->
                client.albums(libraryId, order, offset, size).items.map { it.album.toAlbum() }
            }
            if (order == PlexAlbumOrder.RANDOM) return read()
            return readCache.getOrFetch("$KEY_ALBUM_LIST$type:$size:$offset") { read() }
        }

        override suspend fun getAlbum(id: MediaId): Album? =
            session.call { orNullWhenGone { it.album(id.requirePlex()) } }?.album?.toAlbum()

        override suspend fun getTrack(id: MediaId): Track? =
            session.call { orNullWhenGone { it.track(id.requirePlex()) } }?.song?.toTrack()

        override suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> =
            getAlbumList(type = "recent", size = size, offset = 0)

        override suspend fun getArtists(): List<ArtistIndex> = readCache.getOrFetch(KEY_ARTISTS) {
            session.call { client -> client.artistIndex(libraryId).map { it.toArtistIndex() } }
        }

        override suspend fun getArtist(id: MediaId): ArtistDetail? =
            session.call { orNullWhenGone { it.artist(id.requirePlex()) } }?.artist?.toArtistDetail()

        override suspend fun getPlaylists(): List<Playlist> = readCache.getOrFetch(KEY_PLAYLISTS) {
            session.call { client -> client.playlists().map { it.toPlaylist() } }
        }

        override suspend fun getPlaylist(id: MediaId): Playlist? =
            session.call { orNullWhenGone { it.playlist(id.requirePlex()) } }?.toPlaylist()

        override suspend fun getStarred(): Starred = Starred()

        override suspend fun getRandomSongs(size: Int): List<Track> = session.call { client ->
            client.tracks(libraryId, PlexTrackOrder.RANDOM, start = 0, size = size).items.map { it.song.toTrack() }
        }

        override suspend fun search(query: String): SearchResults = found(query, SEARCH_PAGE)

        override suspend fun searchSongs(query: String, songCount: Int): SearchResults =
            found(query, songCount.coerceIn(1, MAX_SEARCH))

        // Plex's search takes how many, not from where: ask for the ones already there too, and drop them.
        override suspend fun searchMore(query: String, type: SearchResultType, offset: Int): SearchResults {
            if (offset >= MAX_SEARCH) return SearchResults()
            val all = found(query, (offset + SEARCH_PAGE).coerceAtMost(MAX_SEARCH))
            val more = if (type in all.more && all.countOf(type) < MAX_SEARCH) setOf(type) else emptySet()
            return when (type) {
                SearchResultType.Tracks -> SearchResults(tracks = all.tracks.drop(offset), more = more)
                SearchResultType.Albums -> SearchResults(albums = all.albums.drop(offset), more = more)
                SearchResultType.Artists -> SearchResults(artists = all.artists.drop(offset), more = more)
                SearchResultType.Playlists -> SearchResults()
            }
        }

        private suspend fun found(query: String, limit: Int): SearchResults {
            val result = session.call { it.search(query, libraryId, limit) }
            return SearchResults(
                tracks = result.tracks.map { it.song.toTrack() },
                albums = result.albums.map { it.album.toAlbum() },
                artists = result.artists.map { it.artist.toArtist() },
                more = buildSet {
                    if (result.moreTracks) add(SearchResultType.Tracks)
                    if (result.moreAlbums) add(SearchResultType.Albums)
                    if (result.moreArtists) add(SearchResultType.Artists)
                },
            )
        }
    }

    private val metadata = object : MusicMetadata {
        override suspend fun songLinks(trackId: MediaId): SongLinks? =
            library.getTrack(trackId)?.let { SongLinks(albumId = it.albumId, artistId = it.artistId) }

        override suspend fun getLyrics(trackId: MediaId): Lyrics? =
            session.call { it.lyrics(trackId.requirePlex()) }?.toLyrics()

        // webUrl and createShareLink stay null: a Plex address opens for nobody else, so Share sends the public links.
    }

    private val writeActions = object : MusicWriteActions {
        override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> = unsupported()

        override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> =
            setScore(trackId, (rating * 2f).takeIf { rating > 0 }, rating)

        override suspend fun setScore(trackId: MediaId, score: Float?, stars: Int): Result<Unit> = runSuspendCatching {
            try {
                session.call { it.rate(trackId.requirePlex(), score) }
            } finally {
                readCache.invalidatePrefix("${KEY_ALBUM_LIST}highest:")
            }
        }

        override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> = unsupported()

        override suspend fun renamePlaylist(id: MediaId, name: String, description: String?): Result<Unit> = unsupported()

        override suspend fun deletePlaylist(id: MediaId): Result<Unit> = unsupported()

        override suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> = unsupported()

        override suspend fun removeTracksFromPlaylist(
            playlistId: MediaId,
            items: List<PlaylistItemRef>,
            snapshotId: String?,
        ): Result<String?> = unsupported()

        private fun <T> unsupported(): Result<T> =
            Result.failure(UnsupportedOperationException("Yoin doesn't change this on Plex"))
    }

    private val playback = object : MusicPlayback {
        override suspend fun handleFor(track: Track): PlaybackHandle {
            val id = requireNotNull(PlexItemId.parse(track.id.requirePlex())) { "Not a Plex song: ${track.id}" }
            return PlaybackHandle.DirectStream(
                uri = PlexUrls.song(
                    profileId = profileId,
                    id = id,
                    sourceKbps = track.audioFormat?.bitRateKbps,
                    sizeBytes = track.extras[EXTRA_SIZE]?.toLongOrNull(),
                    durationMs = track.durationSec?.let { it * 1000L },
                    codec = track.audioFormat?.codec,
                ),
            )
        }

        // Plex's "now playing" is its timeline, which can count the play a second time: it is told nothing.
        override suspend fun reportNowPlaying(trackId: MediaId): Result<Unit> = Result.success(Unit)

        /** Plex takes one play a call: a longer batch that broke off half way would be sent, and counted, again. */
        override val playsPerReport: Int get() = 1

        /** Plex dates a play when it is told of it: one heard offline counts as heard when it is sent. */
        override suspend fun submitPlays(plays: List<PlayReport>): Result<Unit> = runSuspendCatching {
            try {
                plays.forEach { play ->
                    session.call(repeatable = false) { it.scrobble(play.trackId.requirePlex()) }
                }
            } catch (e: PlexException) {
                // The song is gone, or was another server's: sending it again won't help.
                if (e.kind == PlexErrorKind.NOT_FOUND || e.kind == PlexErrorKind.WRONG_SERVER) {
                    throw PlayReportRejectedException(e.message, e)
                }
                throw e
            } finally {
                readCache.invalidatePrefix("${KEY_ALBUM_LIST}recent:")
                readCache.invalidatePrefix("${KEY_ALBUM_LIST}frequent:")
            }
        }
    }

    override fun library(): MusicLibrary = library
    override fun metadata(): MusicMetadata = metadata
    override fun writeActions(): MusicWriteActions = writeActions
    override fun playback(): MusicPlayback = playback

    override suspend fun prime() {
        runSuspendCatching { library.getAlbumList(type = "recent", size = 20, offset = 0) }
        runSuspendCatching { library.getArtists() }
    }

    override fun invalidateReadCache() = readCache.invalidateAll()

    override fun dispose() {
        readCache.close()
    }

    override fun resolveCoverUrl(ref: CoverRef, size: Int?): String? = when (ref) {
        is CoverRef.Url -> ref.url
        is CoverRef.SourceRelative -> PlexUrls.cover(profileId, session.credentials.server.id, ref.coverArtId, size)
    }

    private fun MediaId.requirePlex(): String {
        require(provider == MediaId.PROVIDER_PLEX) { "PlexMusicSource received a non-Plex MediaId: $this" }
        return rawId
    }

    private inline fun <T> orNullWhenGone(read: () -> T?): T? = try {
        read()
    } catch (e: PlexException) {
        if (e.kind != PlexErrorKind.NOT_FOUND) throw e
        null
    }

    companion object {
        private const val PING_TIMEOUT_MS = 20_000L
        private const val READ_CACHE_TTL_MS = 20_000L
        private const val SEARCH_PAGE = 20
        private const val MAX_SEARCH = 200
        private const val KEY_ARTISTS = "artists"
        private const val KEY_PLAYLISTS = "playlists"
        private const val KEY_ALBUM_LIST = "albumList:"
    }
}
