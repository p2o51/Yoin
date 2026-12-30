package com.gpo.yoin.data.library

import com.gpo.yoin.data.cache.AlbumDto
import com.gpo.yoin.data.cache.PlaylistDto
import com.gpo.yoin.data.home.credentialFreeCoverKey
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import kotlinx.serialization.Serializable

/**
 * One account's library as [LibrarySnapshotStore] keeps it. A field may be added with a default; anything else bumps
 * [LibrarySnapshotStore.FORMAT_VERSION].
 */
@Serializable
internal data class LibrarySnapshotDto(
    val version: Int,
    val profileId: String,
    val provider: String,
    val artists: List<LibraryArtistDto>? = null,
    val albums: List<LibraryAlbumDto>? = null,
    val playlists: List<LibraryPlaylistDto>? = null,
) {
    fun toLists() = LibraryLists(
        artists = artists?.map(LibraryArtistDto::toDomain),
        albums = albums?.map(LibraryAlbumDto::toDomain),
        playlists = playlists?.map(LibraryPlaylistDto::toDomain),
    )

    companion object {
        fun from(version: Int, profileId: String, provider: String, lists: LibraryLists) = LibrarySnapshotDto(
            version = version,
            profileId = profileId,
            provider = provider,
            artists = lists.artists?.map(LibraryArtistDto::from),
            albums = lists.albums?.map(LibraryAlbumDto::from),
            playlists = lists.playlists?.map(LibraryPlaylistDto::from),
        )
    }
}

@Serializable
internal data class LibraryArtistDto(
    val id: String,
    val name: String,
    val albumCount: Int? = null,
    val coverArt: String? = null,
    val isStarred: Boolean = false,
) {
    fun toDomain() = Artist(MediaId.parse(id), name, albumCount, CoverRef.fromStorageKey(coverArt), isStarred)

    companion object {
        fun from(artist: Artist) = LibraryArtistDto(
            id = artist.id.toString(),
            name = artist.name,
            albumCount = artist.albumCount,
            coverArt = credentialFreeCoverKey(CoverRef.toStorageKey(artist.coverArt)),
            isStarred = artist.isStarred,
        )
    }
}

/** An album as Library lists it: without tracks or notes, and with the date it joined the library, which sorts it. */
@Serializable
internal data class LibraryAlbumDto(val album: AlbumDto, val libraryAddedAt: String? = null) {
    fun toDomain(): Album = album.toDomain().copy(libraryAddedAt = libraryAddedAt)

    companion object {
        fun from(album: Album): LibraryAlbumDto {
            val dto = AlbumDto.from(album.copy(tracks = emptyList(), editorialNotes = null))
            return LibraryAlbumDto(dto.copy(coverArt = credentialFreeCoverKey(dto.coverArt)), album.libraryAddedAt)
        }
    }
}

/** A playlist as Library lists it: without its songs, and with what Library sorts and groups it by. */
@Serializable
internal data class LibraryPlaylistDto(
    val playlist: PlaylistDto,
    val libraryAddedAt: String? = null,
    val ownedByMe: Boolean? = null,
    val updatedAt: String? = null,
    val collaborative: Boolean = false,
    val entryCount: Int? = null,
) {
    fun toDomain(): Playlist = playlist.toDomain().copy(
        libraryAddedAt = libraryAddedAt,
        ownedByMe = ownedByMe,
        updatedAt = updatedAt,
        collaborative = collaborative,
        entryCount = entryCount,
    )

    companion object {
        fun from(playlist: Playlist): LibraryPlaylistDto {
            val dto = PlaylistDto.from(playlist.copy(tracks = emptyList()))
            return LibraryPlaylistDto(
                playlist = dto.copy(coverArt = credentialFreeCoverKey(dto.coverArt)),
                libraryAddedAt = playlist.libraryAddedAt,
                ownedByMe = playlist.ownedByMe,
                updatedAt = playlist.updatedAt,
                collaborative = playlist.collaborative,
                entryCount = playlist.entryCount,
            )
        }
    }
}
