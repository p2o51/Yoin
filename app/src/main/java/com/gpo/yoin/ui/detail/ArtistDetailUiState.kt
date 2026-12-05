package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.ui.common.UiText

sealed interface ArtistDetailUiState {
    data object Loading : ArtistDetailUiState

    data class Content(
        val artistId: String,
        /** Not the artist yet: the tapped card's seed under a zoom (DetailZoomSeeding). */
        val isSeed: Boolean = false,
        val artistName: String,
        /**
         * Resolved URL for the artist's own portrait (from the provider's
         * artist endpoint — Spotify always returns one, Subsonic/Navidrome only
         * if the server has `artist.jpg`). `null` when the provider doesn't
         * supply one; callers fall back to the first album cover so the hero
         * never goes blank.
         */
        val heroCoverArtUrl: String?,
        /** The artist's own releases, newest first. */
        val albums: List<ArtistAlbum>,
        /** Whether the user follows / has starred this artist (the header star). */
        val isStarred: Boolean = false,
        /**
         * This profile's own listening, from local play history (every
         * provider). Loaded after the page paints; null until then, and
         * Most Played grows in once it lands.
         */
        val listening: ArtistListeningSummary? = null,
        /**
         * The newest release's cover at the hero size, for when there is no
         * portrait: [ArtistAlbum.coverArtUrl] is sized for its 56 dp row.
         */
        val fallbackHeroCoverArtUrl: String? = null,
    ) : ArtistDetailUiState {
        /** The hero's cover: the portrait, else the newest release's cover. */
        val heroUrl: String?
            get() = heroCoverArtUrl ?: fallbackHeroCoverArtUrl ?: albums.firstOrNull()?.coverArtUrl
    }

    data class Error(val message: UiText, val diagnostics: String? = null) : ArtistDetailUiState
}

data class ArtistAlbum(
    val id: String,
    val name: String,
    val coverArtUrl: String?,
    val year: Int?,
    val songCount: Int?,
    /** Provider-reported kind; null = unknown (never guessed from the track count). */
    val releaseType: ReleaseType? = null,
    /** The release's version as the server names it, shown as a tag; null when none. */
    val version: String? = null,
    /** The service marks the release explicit: the "E" badge follows its name. */
    val isExplicit: Boolean = false,
)

data class ArtistListeningSummary(
    val playCount: Int,
    val mostPlayed: List<ArtistPlayedSong>,
)

/** One row of the artist's "Most Played" — the user's own play counts. */
data class ArtistPlayedSong(
    val id: String,
    val title: String,
    val album: String,
    val coverArtUrl: String?,
    val durationSec: Int?,
    val playCount: Int,
)
