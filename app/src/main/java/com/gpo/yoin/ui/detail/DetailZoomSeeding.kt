package com.gpo.yoin.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.gpo.yoin.ui.navigation.zoom.LocalDetailZoomHero

/*
 * A page zooming out of its card (ui/navigation/zoom) whose data is not there yet (a cold detail
 * cache) is drawn by its REAL layout from what the card showed — the card's cover, title and
 * subtitle as an `isSeed` Content — instead of its Loading state. The hero is then laid out where it
 * will stay from the first frame, the zoom flies onto that exact spot, and when the data arrives the
 * same page fills in place (Content → Content: no crossfade, nothing moves). Device QA 2026-12-05:
 * a stand-in placed by breakpoints sat higher and smaller than the real hero, so the page landed
 * and then slid into place.
 *
 * Outside a zoom, or with the data already there, the state is passed through.
 */

@Composable
internal fun AlbumDetailUiState.seededFor(albumId: String): AlbumDetailUiState {
    if (this !is AlbumDetailUiState.Loading) return this
    val seed = LocalDetailZoomHero.current?.seed ?: return this
    return remember(albumId, seed) {
        AlbumDetailUiState.Content(
            albumId = albumId,
            isSeed = true,
            albumName = seed.title.orEmpty(),
            artistName = seed.subtitle.orEmpty(),
            artistId = null,
            coverArtId = null,
            coverArtUrl = seed.coverModel,
            year = null,
            songCount = null,
            totalDuration = null,
            songs = emptyList(),
        )
    }
}

@Composable
internal fun ArtistDetailUiState.seededFor(artistId: String): ArtistDetailUiState {
    if (this !is ArtistDetailUiState.Loading) return this
    val seed = LocalDetailZoomHero.current?.seed ?: return this
    return remember(artistId, seed) {
        ArtistDetailUiState.Content(
            artistId = artistId,
            isSeed = true,
            artistName = seed.title.orEmpty(),
            heroCoverArtUrl = seed.coverModel,
            albums = emptyList(),
        )
    }
}

@Composable
internal fun PlaylistDetailUiState.seededFor(playlistId: String): PlaylistDetailUiState {
    if (this !is PlaylistDetailUiState.Loading) return this
    val seed = LocalDetailZoomHero.current?.seed ?: return this
    return remember(playlistId, seed) {
        PlaylistDetailUiState.Content(
            playlistId = playlistId,
            isSeed = true,
            playlistName = seed.title.orEmpty(),
            owner = seed.subtitle.orEmpty(),
            comment = null,
            isPublic = null,
            songCount = null,
            totalDuration = null,
            coverArtUrl = seed.coverModel,
            songs = emptyList(),
        )
    }
}
