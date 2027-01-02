package com.gpo.yoin.testutil

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import com.gpo.yoin.data.source.PlayReport
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.WebLinkKind
import kotlinx.coroutines.CompletableDeferred

/**
 * Reusable configurable [MusicSource] fake backed by [FakeMusicLibrary],
 * [FakeMusicMetadata], [FakeWriteActions], and [FakeMusicPlayback].
 */
open class FakeMusicSource(
    override val id: String = MediaId.PROVIDER_SUBSONIC,
    override val capabilities: Set<Capability> = Capability.entries.toSet(),
    override val profileId: String? = "test-profile",
    val fakeLibrary: FakeMusicLibrary = FakeMusicLibrary(),
    val fakeMetadata: FakeMusicMetadata = FakeMusicMetadata(),
    val fakeWriteActions: FakeWriteActions = FakeWriteActions(),
    val fakePlayback: FakeMusicPlayback = FakeMusicPlayback(),
    var coverUrlResolver: (CoverRef, Int?) -> String? = { ref, _ ->
        when (ref) {
            is CoverRef.Url -> ref.url
            is CoverRef.SourceRelative -> "https://test.invalid/cover/${ref.coverArtId}"
        }
    },
) : MusicSource {
    var primeCalls: Int = 0
    var invalidateReadCacheCalls: Int = 0
    var disposed: Boolean = false

    override fun library(): MusicLibrary = fakeLibrary
    override fun metadata(): MusicMetadata = fakeMetadata
    override fun writeActions(): MusicWriteActions = fakeWriteActions
    override fun playback(): MusicPlayback = fakePlayback
    override fun resolveCoverUrl(ref: CoverRef, size: Int?): String? = coverUrlResolver(ref, size)

    override suspend fun prime() {
        primeCalls++
    }

    override fun invalidateReadCache() {
        invalidateReadCacheCalls++
    }

    override fun dispose() {
        disposed = true
    }
}

open class FakeMusicLibrary : MusicLibrary {
    var pingResult: Boolean = true
    var albums: List<Album> = emptyList()
    var albumsById: MutableMap<MediaId, Album> = mutableMapOf()
    var artists: List<ArtistIndex> = emptyList()
    var artistsById: MutableMap<MediaId, ArtistDetail> = mutableMapOf()
    var playlists: List<Playlist> = emptyList()
    var playlistsById: MutableMap<MediaId, Playlist> = mutableMapOf()
    var starred: Starred = Starred()
    var randomSongs: List<Track> = emptyList()
    var searchResults: SearchResults = SearchResults()
    var librarySongs: List<Track> = emptyList()
    var recentlyPlayedAlbums: List<Album> = emptyList()
    var tracksById: MutableMap<MediaId, Track> = mutableMapOf()

    override suspend fun ping(): Boolean = pingResult

    override suspend fun getAlbumList(type: String, size: Int, offset: Int): List<Album> =
        albums.drop(offset).take(size)

    override suspend fun getAlbum(id: MediaId): Album? = albumsById[id] ?: albums.firstOrNull { it.id == id }

    override suspend fun getArtists(): List<ArtistIndex> = artists

    override suspend fun getArtist(id: MediaId): ArtistDetail? = artistsById[id]

    override suspend fun getPlaylists(): List<Playlist> = playlists

    override suspend fun getPlaylist(id: MediaId): Playlist? = playlistsById[id] ?: playlists.firstOrNull { it.id == id }

    override suspend fun getStarred(): Starred = starred

    override suspend fun getRandomSongs(size: Int): List<Track> = randomSongs.take(size)

    /** Every query [search] was asked, in order. */
    val searchQueries: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    /** What [search] answers for a query; [searchResults] for any other. */
    var searchAnswers: Map<String, SearchResults> = emptyMap()

    /** Answers instead of [searchAnswers], when set: slowly, or by throwing. */
    var onSearch: (suspend (String) -> SearchResults)? = null

    override suspend fun search(query: String): SearchResults {
        searchQueries += query
        onSearch?.let { return it(query) }
        return searchAnswers[query] ?: searchResults
    }

    /** Every [searchSongs] call: the query and the songs asked for. */
    val songSearches: MutableList<Pair<String, Int>> = mutableListOf()

    /** What [searchSongs] answers; [searchResults] when null. */
    var songSearchResults: SearchResults? = null

    override suspend fun searchSongs(query: String, songCount: Int): SearchResults {
        songSearches += query to songCount
        return songSearchResults ?: searchResults
    }

    override suspend fun getLibrarySongs(size: Int, offset: Int): List<Track> = librarySongs.drop(offset).take(size)

    override suspend fun getRecentlyPlayedAlbums(size: Int): List<Album> = recentlyPlayedAlbums.take(size)

    override suspend fun getTrack(id: MediaId): Track? = tracksById[id]
}

open class FakeMusicMetadata : MusicMetadata {
    val lyricsByTrack: MutableMap<MediaId, Lyrics> = mutableMapOf()
    val alternateNamesByTrack: MutableMap<MediaId, TrackNames> = mutableMapOf()
    val nativeNamesByTrack: MutableMap<MediaId, List<TrackNames>> = mutableMapOf()
    val isrcByTrack: MutableMap<MediaId, String> = mutableMapOf()
    val songLinksByTrack: MutableMap<MediaId, SongLinks> = mutableMapOf()
    val webUrls: MutableMap<Pair<WebLinkKind, MediaId>, String> = mutableMapOf()
    val shareLinks: MutableMap<Pair<WebLinkKind, MediaId>, String> = mutableMapOf()

    override suspend fun getLyrics(trackId: MediaId): Lyrics? = lyricsByTrack[trackId]

    override suspend fun alternateNames(trackId: MediaId): TrackNames? = alternateNamesByTrack[trackId]

    override suspend fun nativeNames(trackId: MediaId): List<TrackNames> = nativeNamesByTrack[trackId].orEmpty()

    override suspend fun isrc(trackId: MediaId): String? = isrcByTrack[trackId]

    override suspend fun songLinks(trackId: MediaId): SongLinks? = songLinksByTrack[trackId]

    override suspend fun webUrl(kind: WebLinkKind, id: MediaId): String? = webUrls[kind to id]

    override suspend fun createShareLink(kind: WebLinkKind, id: MediaId, description: String?): String? =
        shareLinks[kind to id]
}

/** Recorded batch passed to [MusicWriteActions.favoriteStates]. */
data class FavoriteLookup(
    val tracks: List<MediaId>,
    val albums: List<MediaId> = emptyList(),
)

/**
 * Reusable fake for [MusicWriteActions]. Supports deterministic return values,
 * custom suspend handlers, and [CompletableDeferred] gates without MockK `Result` boxing issues.
 */
open class FakeWriteActions : MusicWriteActions {
    var libraryMembershipHandler: suspend (MediaId) -> Result<LibraryMembership> = {
        Result.failure(UnsupportedOperationException("Library membership is unavailable"))
    }
    var addToLibraryHandler: suspend (MediaId) -> Result<LibraryMembership> = {
        Result.failure(UnsupportedOperationException("Adding to the library is unavailable"))
    }
    val addToLibraryCalls: MutableList<MediaId> = mutableListOf()
    var savePlaylistHandler: suspend (MediaId) -> Result<LibraryMembership> = {
        Result.failure(UnsupportedOperationException("savePlaylist not configured"))
    }
    val savedPlaylists: MutableList<MediaId> = mutableListOf()

    var favoriteStatesAnswer: Map<MediaId, Boolean> = emptyMap()
    var favoriteStatesFailure: Exception? = null
    var pendingFavoriteLookup: CompletableDeferred<Unit>? = null
    var pendingFavoriteStates: CompletableDeferred<Map<MediaId, Boolean>>? = null
    var favoriteStatesHandler: (suspend (List<Track>, List<MediaId>) -> Result<Map<MediaId, Boolean>>)? = null
    val favoriteLookups: MutableList<FavoriteLookup> = mutableListOf()

    var setAlbumSavedResult: Result<Unit> = Result.success(Unit)
    var pendingAlbumSave: CompletableDeferred<Result<Unit>>? = null
    var onSetAlbumSaved: (suspend (Album, Boolean) -> Result<Unit>)? = null
    val albumSaves: MutableList<Pair<MediaId, Boolean>> = mutableListOf()

    var setFavoriteResult: Result<Unit> = Result.success(Unit)
    var onSetFavorite: (suspend (MediaId, Boolean) -> Result<Unit>)? = null
    val favoriteWrites: MutableList<Pair<MediaId, Boolean>> = mutableListOf()

    val setFavoriteCalls: Int
        get() = favoriteWrites.size

    val lastSetFavorite: Pair<Boolean, MediaId>?
        get() = favoriteWrites.lastOrNull()?.let { (id, favorite) -> favorite to id }

    var setArtistFollowedResult: Result<Unit> = Result.success(Unit)
    var onSetArtistFollowed: (suspend (MediaId, Boolean) -> Result<Unit>)? = null
    val artistFollows: MutableList<Pair<MediaId, Boolean>> = mutableListOf()

    var setRatingResult: Result<Unit> = Result.failure(UnsupportedOperationException("setRating not configured"))
    val ratingResultsByTrack: MutableMap<MediaId, Result<Unit>> = mutableMapOf()
    val serverRatings: MutableList<Int> = mutableListOf()
    var lastRatedTrackId: MediaId? = null
    var lastServerRating: Int? = null
    var lastScore: Float? = null
    var holdNextRating: CompletableDeferred<Unit>? = null

    var createPlaylistResult: Result<Playlist> =
        Result.failure(UnsupportedOperationException("createPlaylist not configured"))
    var renamePlaylistResult: Result<Unit> =
        Result.failure(UnsupportedOperationException("renamePlaylist not configured"))
    var deletePlaylistResult: Result<Unit> =
        Result.failure(UnsupportedOperationException("deletePlaylist not configured"))
    var addTracksResult: Result<String?> =
        Result.failure(UnsupportedOperationException("addTracksToPlaylist not configured"))
    var removeTracksResult: Result<String?> =
        Result.failure(UnsupportedOperationException("removeTracksFromPlaylist not configured"))

    var lastAddPlaylistId: MediaId? = null
    var lastAddedTracks: List<MediaId>? = null
    var lastRemovePlaylistId: MediaId? = null
    var lastRemovedItems: List<PlaylistItemRef>? = null
    var lastSnapshotId: String? = null

    override suspend fun libraryMembership(trackId: MediaId): Result<LibraryMembership> =
        libraryMembershipHandler(trackId)

    override suspend fun addToLibrary(trackId: MediaId): Result<LibraryMembership> {
        addToLibraryCalls += trackId
        return addToLibraryHandler(trackId)
    }

    override suspend fun favoriteStates(
        tracks: List<Track>,
        albums: List<MediaId>,
    ): Result<Map<MediaId, Boolean>> {
        favoriteLookups += FavoriteLookup(tracks.map(Track::id), albums)
        favoriteStatesHandler?.let { return it(tracks, albums) }
        pendingFavoriteLookup?.await()
        favoriteStatesFailure?.let { return Result.failure(it) }
        val states = pendingFavoriteStates?.await() ?: favoriteStatesAnswer
        val asked = (tracks.map(Track::id) + albums).toSet()
        return Result.success(states.filterKeys { it in asked })
    }

    /** What [albumInLibrary] answers; null: the interface's own, from [favoriteStates]. */
    var albumInLibraryHandler: (suspend (MediaId) -> Result<AlbumInLibrary>)? = null
    val albumReads: MutableList<MediaId> = mutableListOf()

    /** What [saveAlbum] answers once it has gone through. */
    var saveAlbumMembership: LibraryMembership = LibraryMembership.Added

    override suspend fun albumInLibrary(id: MediaId): Result<AlbumInLibrary> {
        albumReads += id
        return albumInLibraryHandler?.invoke(id) ?: super.albumInLibrary(id)
    }

    override suspend fun saveAlbum(album: Album): Result<LibraryMembership> =
        writeAlbum(album, saved = true).map { saveAlbumMembership }

    override suspend fun removeAlbum(album: Album): Result<Unit> = writeAlbum(album, saved = false)

    private suspend fun writeAlbum(album: Album, saved: Boolean): Result<Unit> {
        albumSaves += album.id to saved
        onSetAlbumSaved?.let { return it(album, saved) }
        return pendingAlbumSave?.await() ?: setAlbumSavedResult
    }

    override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> {
        favoriteWrites += id to favorite
        onSetFavorite?.let { return it(id, favorite) }
        return setFavoriteResult
    }

    val albumFavorites: MutableList<Pair<MediaId, Boolean>> = mutableListOf()

    override suspend fun setAlbumFavorite(id: MediaId, favorite: Boolean): Result<Unit> {
        albumFavorites += id to favorite
        return setFavoriteResult
    }

    override suspend fun setArtistFollowed(id: MediaId, followed: Boolean): Result<Unit> {
        artistFollows += id to followed
        onSetArtistFollowed?.let { return it(id, followed) }
        return setArtistFollowedResult
    }

    override suspend fun setScore(trackId: MediaId, score: Float?, stars: Int): Result<Unit> {
        lastScore = score
        return setRating(trackId, stars)
    }

    override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> {
        lastRatedTrackId = trackId
        lastServerRating = rating
        serverRatings += rating
        holdNextRating?.let { hold ->
            holdNextRating = null
            hold.await()
        }
        return ratingResultsByTrack[trackId] ?: setRatingResult
    }

    override suspend fun savePlaylist(id: MediaId): Result<LibraryMembership> {
        savedPlaylists += id
        return savePlaylistHandler(id)
    }

    override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> = createPlaylistResult

    override suspend fun renamePlaylist(id: MediaId, name: String, description: String?): Result<Unit> =
        renamePlaylistResult

    override suspend fun deletePlaylist(id: MediaId): Result<Unit> = deletePlaylistResult

    override suspend fun addTracksToPlaylist(playlistId: MediaId, tracks: List<MediaId>): Result<String?> {
        lastAddPlaylistId = playlistId
        lastAddedTracks = tracks
        return addTracksResult
    }

    override suspend fun removeTracksFromPlaylist(
        playlistId: MediaId,
        items: List<PlaylistItemRef>,
        snapshotId: String?,
    ): Result<String?> {
        lastRemovePlaylistId = playlistId
        lastRemovedItems = items
        lastSnapshotId = snapshotId
        return removeTracksResult
    }
}

/** Recorded call to [MusicPlayback.reportPlaybackState]. */
data class RecordedPlaybackStateReport(
    val trackId: MediaId,
    val state: String,
    val positionMs: Long,
)

/** Reusable fake for [MusicPlayback]. */
open class FakeMusicPlayback(
    var handleProvider: suspend (Track) -> PlaybackHandle = { track ->
        PlaybackHandle.DirectStream("https://test.invalid/stream/${track.id.rawId}")
    },
) : MusicPlayback {
    val handleRequests: MutableList<Track> = mutableListOf()
    val nowPlayingReports: MutableList<MediaId> = mutableListOf()
    val submittedPlays: MutableList<List<PlayReport>> = mutableListOf()
    val playbackStateReports: MutableList<RecordedPlaybackStateReport> = mutableListOf()

    var supportsPlaybackStateReportValue: Boolean = false
    var reportNowPlayingResult: Result<Unit> = Result.success(Unit)
    var submitPlaysResult: Result<Unit> = Result.success(Unit)
    var reportPlaybackStateResult: Result<Unit> = Result.success(Unit)

    override suspend fun handleFor(track: Track): PlaybackHandle {
        handleRequests += track
        return handleProvider(track)
    }

    override suspend fun reportNowPlaying(trackId: MediaId): Result<Unit> {
        nowPlayingReports += trackId
        return reportNowPlayingResult
    }

    override suspend fun submitPlays(plays: List<PlayReport>): Result<Unit> {
        submittedPlays += plays
        return submitPlaysResult
    }

    override suspend fun supportsPlaybackStateReport(): Boolean = supportsPlaybackStateReportValue

    override suspend fun reportPlaybackState(trackId: MediaId, state: String, positionMs: Long): Result<Unit> {
        playbackStateReports += RecordedPlaybackStateReport(trackId, state, positionMs)
        return reportPlaybackStateResult
    }
}
