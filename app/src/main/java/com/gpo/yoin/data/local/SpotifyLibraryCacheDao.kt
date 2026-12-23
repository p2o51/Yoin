package com.gpo.yoin.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SpotifyLibraryCacheDao {
    @Query("SELECT * FROM spotify_library_sync_meta WHERE profileId = :profileId LIMIT 1")
    suspend fun getSyncMeta(profileId: String): SpotifyLibrarySyncMeta?

    @Query("SELECT * FROM spotify_library_sync_meta")
    suspend fun getAllSyncMeta(): List<SpotifyLibrarySyncMeta>

    @Upsert
    suspend fun upsertSyncMeta(meta: SpotifyLibrarySyncMeta)

    /** Whether [profileId]'s mirror holds any row at all, without reading the lists. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM spotify_library_track_cache WHERE profileId = :profileId) " +
            "OR EXISTS(SELECT 1 FROM spotify_library_album_cache WHERE profileId = :profileId) " +
            "OR EXISTS(SELECT 1 FROM spotify_library_artist_cache WHERE profileId = :profileId) " +
            "OR EXISTS(SELECT 1 FROM spotify_library_playlist_cache WHERE profileId = :profileId)",
    )
    suspend fun hasAnyRows(profileId: String): Boolean

    /**
     * Liked Songs' own order: newest like first, and likes in the same second
     * as Spotify lists them. A sync inserts the saved tracks in the order
     * `/me/tracks` returns them, so within one `addedAt` the row id is that
     * order — a title tie-break would make Library's next song a different
     * one from the next song Spotify plays from the collection.
     */
    @Query(
        "SELECT * FROM spotify_library_track_cache " +
            "WHERE profileId = :profileId AND cachedAt >= :minCachedAt " +
            "ORDER BY addedAt DESC, rowid ASC",
    )
    suspend fun getFreshTracks(
        profileId: String,
        minCachedAt: Long,
    ): List<SpotifyLibraryTrackCache>

    @Query(
        "SELECT * FROM spotify_library_album_cache " +
            "WHERE profileId = :profileId AND cachedAt >= :minCachedAt " +
            "ORDER BY name COLLATE NOCASE ASC",
    )
    suspend fun getFreshAlbums(
        profileId: String,
        minCachedAt: Long,
    ): List<SpotifyLibraryAlbumCache>

    @Query(
        "SELECT * FROM spotify_library_artist_cache " +
            "WHERE profileId = :profileId AND cachedAt >= :minCachedAt " +
            "ORDER BY name COLLATE NOCASE ASC",
    )
    suspend fun getFreshArtists(
        profileId: String,
        minCachedAt: Long,
    ): List<SpotifyLibraryArtistCache>

    @Query(
        "SELECT * FROM spotify_library_playlist_cache " +
            "WHERE profileId = :profileId AND cachedAt >= :minCachedAt " +
            "ORDER BY name COLLATE NOCASE ASC",
    )
    suspend fun getFreshPlaylists(
        profileId: String,
        minCachedAt: Long,
    ): List<SpotifyLibraryPlaylistCache>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM spotify_library_playlist_cache " +
            "WHERE profileId = :profileId AND playlistId = :playlistId)",
    )
    suspend fun hasPlaylist(profileId: String, playlistId: String): Boolean

    @Query(
        "SELECT * FROM spotify_library_track_cache " +
            "WHERE profileId = :profileId AND trackId = :trackId LIMIT 1",
    )
    suspend fun getTrack(profileId: String, trackId: String): SpotifyLibraryTrackCache?

    /**
     * Reactive mirror rows for [trackIds] (those in the saved-tracks mirror) —
     * one layer of the heart YoinRepository.observeFavoriteStates resolves.
     */
    @Query(
        "SELECT * FROM spotify_library_track_cache " +
            "WHERE profileId = :profileId AND trackId IN (:trackIds)"
    )
    fun observeTracks(profileId: String, trackIds: List<String>): Flow<List<SpotifyLibraryTrackCache>>

    @Query(
        "SELECT * FROM spotify_library_album_cache " +
            "WHERE profileId = :profileId AND albumId = :albumId LIMIT 1"
    )
    suspend fun getAlbum(profileId: String, albumId: String): SpotifyLibraryAlbumCache?

    /** The saved-albums mirror row for [albumId], live — the album page's library row reads it. */
    @Query(
        "SELECT * FROM spotify_library_album_cache " +
            "WHERE profileId = :profileId AND albumId = :albumId LIMIT 1"
    )
    fun observeAlbum(profileId: String, albumId: String): Flow<SpotifyLibraryAlbumCache?>

    @Upsert
    suspend fun upsertAlbum(album: SpotifyLibraryAlbumCache)

    @Query("DELETE FROM spotify_library_album_cache WHERE profileId = :profileId AND albumId = :albumId")
    suspend fun deleteAlbum(profileId: String, albumId: String)

    @Query(
        "SELECT * FROM spotify_library_track_cache " +
            "WHERE profileId = :profileId AND pendingFavoriteAction = 1",
    )
    suspend fun getPendingTracks(profileId: String): List<SpotifyLibraryTrackCache>

    /**
     * The followed artists among [artistIds] (raw ids) for [profileId], any
     * age. Only these carry Spotify's own portrait: the other rows are the
     * artists of saved albums and Liked Songs, on an album's cover.
     */
    @Query(
        "SELECT * FROM spotify_library_artist_cache " +
            "WHERE profileId = :profileId AND isFollowed = 1 AND artistId IN (:artistIds)"
    )
    suspend fun getFollowedArtists(profileId: String, artistIds: List<String>): List<SpotifyLibraryArtistCache>

    @Upsert
    suspend fun upsertTrack(track: SpotifyLibraryTrackCache)

    @Query(
        "UPDATE spotify_library_track_cache " +
            "SET isSaved = :isSaved, pendingFavoriteAction = :pending, " +
            "lastSyncError = :lastSyncError, cachedAt = :cachedAt " +
            "WHERE profileId = :profileId AND trackId = :trackId",
    )
    suspend fun updateTrackFavoriteState(
        profileId: String,
        trackId: String,
        isSaved: Boolean,
        pending: Boolean,
        lastSyncError: String?,
        cachedAt: Long,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(items: List<SpotifyLibraryTrackCache>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbums(items: List<SpotifyLibraryAlbumCache>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArtists(items: List<SpotifyLibraryArtistCache>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylists(items: List<SpotifyLibraryPlaylistCache>)

    @Query(
        "SELECT * FROM spotify_library_artist_cache " +
            "WHERE profileId = :profileId AND artistId = :artistId LIMIT 1"
    )
    suspend fun getArtist(profileId: String, artistId: String): SpotifyLibraryArtistCache?

    @Upsert
    suspend fun upsertArtist(artist: SpotifyLibraryArtistCache)

    @Query("DELETE FROM spotify_library_artist_cache WHERE profileId = :profileId AND artistId = :artistId")
    suspend fun deleteArtist(profileId: String, artistId: String)

    @Query("DELETE FROM spotify_library_track_cache WHERE profileId = :profileId AND trackId = :trackId")
    suspend fun deleteTrack(profileId: String, trackId: String)

    @Query("DELETE FROM spotify_library_track_cache WHERE profileId = :profileId")
    suspend fun deleteTracksForProfile(profileId: String)

    @Query("DELETE FROM spotify_library_album_cache WHERE profileId = :profileId")
    suspend fun deleteAlbumsForProfile(profileId: String)

    @Query("DELETE FROM spotify_library_artist_cache WHERE profileId = :profileId")
    suspend fun deleteArtistsForProfile(profileId: String)

    @Query("DELETE FROM spotify_library_playlist_cache WHERE profileId = :profileId")
    suspend fun deletePlaylistsForProfile(profileId: String)
}
