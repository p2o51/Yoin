package com.gpo.yoin.data.repository

import androidx.room.withTransaction
import com.gpo.yoin.data.local.HomeGridPoolCache
import com.gpo.yoin.data.local.SpotifyHomeAlbumCache
import com.gpo.yoin.data.local.SpotifyHomeArtistCache
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.local.toAlbum
import com.gpo.yoin.data.local.toGridPoolRow
import com.gpo.yoin.data.local.toPlaylist
import com.gpo.yoin.data.local.toTrack
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import kotlinx.coroutines.flow.StateFlow

/**
 * Persists and reads Home candidate pool caches in Room: the Spotify Jump Back In cache and the
 * cross-provider Home grid candidate pools.
 */
internal class HomePoolCacheRepository(
    private val database: YoinDatabase,
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun getCachedSpotifyHomeJumpBackIn(
        profileId: String,
        maxAgeMs: Long,
    ): YoinRepository.SpotifyHomeJumpBackInCacheSnapshot {
        val minCachedAt = clock() - maxAgeMs
        val dao = database.spotifyHomeCacheDao()
        return YoinRepository.SpotifyHomeJumpBackInCacheSnapshot(
            albums = dao.getFreshAlbums(profileId, minCachedAt).map(SpotifyHomeAlbumCache::toAlbum),
            artists = dao.getFreshArtists(profileId, minCachedAt).map(SpotifyHomeArtistCache::toArtist),
        )
    }

    suspend fun replaceSpotifyHomeJumpBackInCache(
        profileId: String,
        albums: List<Album>,
        artists: List<Artist>,
        cachedAt: Long = clock(),
    ) {
        database.withTransaction {
            val dao = database.spotifyHomeCacheDao()
            dao.deleteAlbumsForProfile(profileId)
            dao.deleteArtistsForProfile(profileId)
            dao.insertAlbums(
                albums
                    .distinctBy { album -> album.id }
                    .mapIndexed { index, album ->
                        album.toSpotifyHomeAlbumCache(
                            profileId = profileId,
                            sortOrder = index,
                            cachedAt = cachedAt,
                        )
                    },
            )
            dao.insertArtists(
                artists
                    .distinctBy { artist -> artist.id }
                    .mapIndexed { index, artist ->
                        artist.toSpotifyHomeArtistCache(
                            profileId = profileId,
                            sortOrder = index,
                            cachedAt = cachedAt,
                        )
                    },
            )
        }
    }

    /**
     * Returns the persisted Jump Back In candidate pools for the active profile and provider in
     * stored order. Returns null when empty or older than [maxAgeMs]; pass null to accept any age.
     */
    suspend fun getCachedHomeGridPools(maxAgeMs: Long?): YoinRepository.HomeGridPoolSnapshot? {
        val provider = activeSource.value?.id ?: return null
        val profileId = activeProfileId.value ?: return null
        val rows = database.homeGridPoolDao().getForProfile(profileId, provider)
        if (rows.isEmpty()) return null
        val cachedAt = rows.minOf(HomeGridPoolCache::cachedAt)
        if (maxAgeMs != null && cachedAt < clock() - maxAgeMs) return null
        return YoinRepository.HomeGridPoolSnapshot(
            albums = rows.filter { it.itemType == HomeGridPoolCache.TYPE_ALBUM }
                .map(HomeGridPoolCache::toAlbum),
            tracks = rows.filter { it.itemType == HomeGridPoolCache.TYPE_TRACK }
                .map(HomeGridPoolCache::toTrack),
            playlists = rows.filter { it.itemType == HomeGridPoolCache.TYPE_PLAYLIST }
                .map(HomeGridPoolCache::toPlaylist),
            cachedAt = cachedAt,
        )
    }

    /** Replaces the active profile+provider's Home grid pools atomically in list order. */
    suspend fun replaceHomeGridPools(
        albums: List<Album>,
        tracks: List<Track>,
        playlists: List<Playlist>,
    ) {
        val provider = activeSource.value?.id ?: return
        val profileId = activeProfileId.value ?: return
        val cachedAt = clock()
        val rows = buildList {
            albums.filter { it.id.provider == provider }.mapIndexedTo(this) { index, album ->
                album.toGridPoolRow(profileId, index, cachedAt)
            }
            tracks.filter { it.id.provider == provider }.mapIndexedTo(this) { index, track ->
                track.toGridPoolRow(profileId, index, cachedAt)
            }
            playlists.filter { it.id.provider == provider }.mapIndexedTo(this) { index, playlist ->
                playlist.toGridPoolRow(profileId, index, cachedAt)
            }
        }
        database.withTransaction {
            database.homeGridPoolDao().deleteForProfile(profileId, provider)
            database.homeGridPoolDao().insertAll(rows)
        }
    }
}

private fun Album.toSpotifyHomeAlbumCache(
    profileId: String,
    sortOrder: Int,
    cachedAt: Long,
): SpotifyHomeAlbumCache = SpotifyHomeAlbumCache(
    profileId = profileId,
    albumId = id.toString(),
    name = name,
    artist = artist,
    artistId = artistId?.toString(),
    coverArtKey = CoverRef.toStorageKey(coverArt),
    songCount = songCount,
    year = year,
    sortOrder = sortOrder,
    cachedAt = cachedAt,
)

private fun SpotifyHomeAlbumCache.toAlbum(): Album = Album(
    id = MediaId.parse(albumId),
    name = name,
    artist = artist,
    artistId = artistId?.let(MediaId::parse),
    coverArt = CoverRef.fromStorageKey(coverArtKey),
    songCount = songCount,
    durationSec = null,
    year = year,
    genre = null,
    tracks = emptyList(),
)

private fun Artist.toSpotifyHomeArtistCache(
    profileId: String,
    sortOrder: Int,
    cachedAt: Long,
): SpotifyHomeArtistCache = SpotifyHomeArtistCache(
    profileId = profileId,
    artistId = id.toString(),
    name = name,
    coverArtKey = CoverRef.toStorageKey(coverArt),
    sortOrder = sortOrder,
    cachedAt = cachedAt,
)

private fun SpotifyHomeArtistCache.toArtist(): Artist = Artist(
    id = MediaId.parse(artistId),
    name = name,
    albumCount = null,
    coverArt = CoverRef.fromStorageKey(coverArtKey),
    isStarred = false,
)
