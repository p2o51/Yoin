package com.gpo.yoin.data.openin

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.TrackMatcher
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.net.URLDecoder

/**
 * Derives clean search keywords from resolved [MusicLinkMetadata] or link URLs for cross-service
 * Catalog / Library Search (docs/open-in-yoin.md).
 */
object OpenInMatcher {
    /** The link's track as [TrackMatcher] reads it. */
    private fun sourceTrack(metadata: MusicLinkMetadata): Track = Track(
        id = MediaId(SOURCE_PROVIDER, "link"),
        title = metadata.title,
        artist = metadata.artist,
        artistId = null,
        album = metadata.album,
        albumId = null,
        coverArt = null,
        durationSec = metadata.durationSec,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
        extras = metadata.isrc?.let { mapOf(Track.EXTRA_ISRC to it) }.orEmpty(),
    )

    /**
     * Readable search keywords derived from [metadata] for a Library Search URL paste:
     * tracks strip decorations and guest features via [TrackMatcher.searchQuery], albums pair
     * title with artist, and artists / playlists use the bare title so curators don't pollute queries.
     */
    fun searchKeyword(metadata: MusicLinkMetadata?): String? {
        metadata ?: return null
        val cleanTitle = metadata.title?.trim()?.takeIf(String::isNotBlank)
        val cleanArtist = metadata.artist?.trim()?.takeIf(String::isNotBlank)
        return when (metadata.kind) {
            YoinMusicLinkKind.Track -> TrackMatcher.searchQuery(sourceTrack(metadata)) ?: cleanTitle
            YoinMusicLinkKind.Album -> listOfNotNull(cleanTitle, cleanArtist)
                .joinToString(" ")
                .takeIf(String::isNotBlank)
            YoinMusicLinkKind.Artist,
            YoinMusicLinkKind.Playlist,
            YoinMusicLinkKind.ShortLink -> cleanTitle
        }
    }

    /** Offline keyword fallback from a URL slug when metadata lookup yields nothing. */
    fun offlineKeywordFromLink(link: YoinMusicLink): String? {
        val path = link.url.substringBefore('?').substringBefore('#')
        val segments = path.split('/').filter(String::isNotEmpty)
        val rawSlug = when (link.service) {
            YoinMusicLinkService.AppleMusic -> {
                val kindIndex = segments.indexOfFirst { it.lowercase() in APPLE_KIND_SEGMENTS }
                val rest = if (kindIndex >= 0) segments.drop(kindIndex + 1) else emptyList()
                rest.getOrNull(rest.size - 2)
            }
            YoinMusicLinkService.Tidal,
            YoinMusicLinkService.Qobuz,
            YoinMusicLinkService.AmazonMusic -> {
                val idIdx = segments.indexOfLast { it == link.id || it.equals(link.id, ignoreCase = true) }
                when {
                    // Amazon artist: /artists/<ASIN>/<slug>
                    link.service == YoinMusicLinkService.AmazonMusic && idIdx in 0 until segments.lastIndex ->
                        segments[idIdx + 1]
                    // TIDAL/Qobuz: /album/<slug>/<id>
                    idIdx >= 2 && segments[idIdx - 2].lowercase() !in STRUCTURAL_SEGMENTS ->
                        segments[idIdx - 1]
                    else -> null
                }
            }
            else -> null
        } ?: return null
        val decoded = try {
            URLDecoder.decode(rawSlug, "UTF-8")
        } catch (_: IllegalArgumentException) {
            rawSlug
        }
        return decoded.replace('-', ' ').trim().takeIf(String::isNotBlank)
    }

    private val STRUCTURAL_SEGMENTS = setOf("browse", "www.qobuz.com", "open.qobuz.com", "tidal.com")

    private const val SOURCE_PROVIDER = "openin"
    private val APPLE_KIND_SEGMENTS = setOf("song", "album", "playlist", "artist")
}
