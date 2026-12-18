package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack

/**
 * Web API JSON → the desktop's models (after Android's `SpotifyMappers.kt`). A Spotify track's id on the Mac is its
 * URI (`spotify:track:<id>`); albums, artists and playlists keep the bare id. Covers are Spotify's CDN URLs
 * (no auth in them), so [LibraryItem.coverRef] is the URL itself.
 */
object SpotifyMapper {
    /** The picture nearest [px] wide, else the largest. */
    fun image(images: List<SpotifyImage>, px: Int = 600): String? =
        images.filter { (it.width ?: 0) >= px }.minByOrNull { it.width ?: Int.MAX_VALUE }?.url
            ?: images.maxByOrNull { it.width ?: 0 }?.url
            ?: images.firstOrNull()?.url

    /** Null for what Spotify can't play through the Web API (local files, episodes, removed songs). */
    fun desktopTrack(t: SpotifyTrack, album: SpotifySimpleAlbum? = t.album): DesktopTrack? {
        if (t.isLocal || (t.type != null && t.type != "track")) return null
        val uri = t.uri ?: t.id?.let { "spotify:track:$it" } ?: return null
        return DesktopTrack(
            id = uri,
            source = DesktopSource.SPOTIFY_CONNECT,
            title = t.name,
            artist = t.artists.joinToString(", ") { it.name },
            album = album?.name,
            coverUrl = album?.let { image(it.images) },
            durationMs = t.durationMs,
        )
    }

    fun track(t: SpotifyTrack, album: SpotifySimpleAlbum? = t.album, saved: Set<String> = emptySet(), addedAt: String? = null): TrackItem? {
        val dt = desktopTrack(t, album) ?: return null
        return TrackItem(
            track = dt,
            number = t.trackNumber,
            disc = t.discNumber,
            albumId = album?.id?.takeIf(String::isNotEmpty),
            artistId = t.artists.firstOrNull()?.id?.takeIf(String::isNotEmpty),
            coverRef = dt.coverUrl,
            year = album?.releaseDate?.take(4)?.toIntOrNull(),
            starred = t.id != null && t.id in saved,
            addedAt = addedAt,
            explicit = t.explicit == true,
        )
    }

    fun album(a: SpotifySimpleAlbum, addedAt: String? = null): LibraryItem? {
        if (a.id.isEmpty()) return null
        val cover = image(a.images)
        return LibraryItem(
            id = a.id, kind = ItemKind.ALBUM, source = DesktopSource.SPOTIFY_CONNECT, title = a.name,
            subtitle = a.artists.joinToString(", ") { it.name }.ifBlank { null },
            coverUrl = cover, coverRef = cover,
            year = a.releaseDate?.take(4)?.toIntOrNull(), songCount = a.totalTracks,
            artistId = a.artists.firstOrNull()?.id?.takeIf(String::isNotEmpty),
            addedAt = addedAt, releaseType = a.albumType, releaseDate = a.releaseDate,
        )
    }

    /**
     * A saved album (`/me/albums`), Explicit from the tracks it carries (Android `SpotifyAlbumObject.contentRating`: Spotify
     * rates songs, not albums, so an album is explicit as soon as one of its songs is; nothing is read just for this).
     */
    fun savedAlbum(s: SpotifySavedAlbum): LibraryItem? {
        val a = s.album ?: return null
        return album(a.simple(), s.addedAt)?.copy(explicit = a.tracks?.items.orEmpty().any { it.explicit == true })
    }

    fun artist(a: SpotifyArtist, fallbackCover: String? = null): LibraryItem {
        val cover = image(a.images) ?: fallbackCover
        return LibraryItem(id = a.id, kind = ItemKind.ARTIST, source = DesktopSource.SPOTIFY_CONNECT, title = a.name, coverUrl = cover, coverRef = cover)
    }

    fun playlist(p: SpotifyPlaylist): LibraryItem {
        val cover = image(p.images)
        return LibraryItem(
            id = p.id, kind = ItemKind.PLAYLIST, source = DesktopSource.SPOTIFY_CONNECT, title = p.name,
            subtitle = p.owner?.displayName, coverUrl = cover, coverRef = cover, songCount = p.entries?.total,
        )
    }

    /** `spotify:track:<id>` → `<id>`. */
    fun rawId(uri: String): String = uri.substringAfterLast(':')
}
