package com.gpo.yoin.data.openin

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.search.toRef
import com.gpo.yoin.data.transfer.TrackMatcher
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.search.SearchPageBest
import com.gpo.yoin.shared.search.SearchTileKind
import java.net.URLDecoder

/** Ranked [results] for a cross-service link search plus optional All-page Top Result pin. */
data class OpenInSearchRanking(
    val results: SearchResults,
    val pinnedBest: SearchPageBest? = null,
    val relevantKeys: Set<String> = emptySet(),
)

/**
 * Derives clean search keywords and ranks Catalog / Library Search results from resolved
 * [MusicLinkMetadata] or link URLs (docs/open-in-yoin.md).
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

    /**
     * Title-only fallback query for Track links whose `"title artist"` catalog search hits only covers
     * (e.g. a Latin artist name on a Japanese/localized Apple Music storefront where the original carries
     * `"ザ・ウィークエンド"`).
     */
    fun titleKeyword(metadata: MusicLinkMetadata?): String? {
        metadata ?: return null
        val cleanTitle = metadata.title?.trim()?.takeIf(String::isNotBlank) ?: return null
        return when (metadata.kind) {
            YoinMusicLinkKind.Track -> TrackMatcher.titleQuery(sourceTrack(metadata)) ?: cleanTitle
            else -> cleanTitle
        }
    }

    /**
     * Ranks the matching section of [results] against [metadata] (ISRC / title / artist / duration / version
     * via [TrackMatcher]) so exact matches sit at the top of catalog results and pin as Top Result instead of
     * being folded under covers whose titles repeat the query string.
     */
    fun rankResults(metadata: MusicLinkMetadata?, results: SearchResults): OpenInSearchRanking {
        metadata ?: return OpenInSearchRanking(results)
        return when (metadata.kind) {
            YoinMusicLinkKind.Track -> rankTracks(metadata, results)
            YoinMusicLinkKind.Album -> rankAlbums(metadata, results)
            YoinMusicLinkKind.Artist -> rankArtists(metadata, results)
            YoinMusicLinkKind.Playlist -> rankPlaylists(metadata, results)
            YoinMusicLinkKind.ShortLink -> OpenInSearchRanking(results)
        }
    }

    private fun rankTracks(metadata: MusicLinkMetadata, results: SearchResults): OpenInSearchRanking {
        if (results.tracks.isEmpty() || metadata.title.isNullOrBlank()) return OpenInSearchRanking(results)
        val source = sourceTrack(metadata)
        val sourceVersions = TrackMatcher.versionTags(metadata.title)
        val isrc = metadata.isrc?.trim()?.takeIf(String::isNotEmpty)
        data class Scored(
            val track: Track,
            val index: Int,
            val isrcMatch: Boolean,
            val directMatch: Boolean,
            val sameVersion: Boolean,
            val score: Double,
        )
        val scored = results.tracks.mapIndexed { index, track ->
            val trackIsrc = track.extras[Track.EXTRA_ISRC]
            val isrcMatch = isrc != null && trackIsrc != null && isrc.equals(trackIsrc, ignoreCase = true)
            val directScore = TrackMatcher.score(source, track)
            val sameVersion = sourceVersions == TrackMatcher.versionTags(track.title)
            val localizedScore = if (directScore == 0.0) localizedTrackScore(metadata, track, sameVersion) else 0.0
            val finalScore = maxOf(directScore, localizedScore)
            Scored(
                track = track,
                index = index,
                isrcMatch = isrcMatch,
                directMatch = directScore > 0.0,
                sameVersion = sameVersion,
                score = finalScore,
            )
        }
        val ordered = scored.sortedWith(
            compareByDescending<Scored> { it.isrcMatch }
                .thenByDescending { it.score > 0.0 }
                .thenByDescending { it.directMatch }
                .thenByDescending { if (it.score > 0.0) it.sameVersion else false }
                .thenByDescending { it.score }
                .thenBy { it.index },
        )
        val relevant = ordered.filter { it.isrcMatch || it.score > 0.0 }
            .mapTo(HashSet()) { "song:${it.track.id.toRef().key}" }
        val top = ordered.firstOrNull()
        val pinBest = top != null && (top.isrcMatch || top.score >= TrackMatcher.AMBIGUOUS_SCORE)
        return OpenInSearchRanking(
            results = results.copy(tracks = ordered.map { it.track }),
            pinnedBest = if (pinBest) SearchPageBest(SearchTileKind.Song, 0) else null,
            relevantKeys = relevant,
        )
    }

    /**
     * Scores a track whose artist name is rendered in a different script than [metadata] (e.g. Spotify
     * `"The Weeknd"` vs JP Apple Music `"ザ・ウィークエンド"`): exact normalized title, matching version
     * tags, compatible duration, and cross-script artists keep the localized original ahead of covers.
     */
    private fun localizedTrackScore(metadata: MusicLinkMetadata, track: Track, sameVersion: Boolean): Double {
        if (!sameVersion) return 0.0
        if (!areArtistsCrossScript(metadata.artist, track.artist)) return 0.0
        if (TrackMatcher.titleSimilarity(metadata.title, track.title) < LOCALIZED_TITLE_FLOOR) return 0.0
        val srcDur = metadata.durationSec
        val candDur = track.durationSec
        if (srcDur != null && candDur != null) {
            if (kotlin.math.abs(srcDur - candDur) > LOCALIZED_DURATION_TOLERANCE_SEC) return 0.0
            return LOCALIZED_CONFIRMED_SCORE
        }
        return LOCALIZED_UNCONFIRMED_SCORE
    }

    private fun areArtistsCrossScript(left: String?, right: String?): Boolean {
        val a = left?.trim().orEmpty()
        val b = right?.trim().orEmpty()
        if (a.isEmpty() || b.isEmpty()) return false
        val aNonLatin = a.any { it.isLetter() && it.code > MAX_LATIN_CODE_POINT }
        val bNonLatin = b.any { it.isLetter() && it.code > MAX_LATIN_CODE_POINT }
        return aNonLatin != bNonLatin
    }

    private fun rankAlbums(metadata: MusicLinkMetadata, results: SearchResults): OpenInSearchRanking {
        val title = metadata.title?.takeIf(String::isNotBlank) ?: return OpenInSearchRanking(results)
        if (results.albums.isEmpty()) return OpenInSearchRanking(results)
        val sourceVersions = TrackMatcher.versionTags(title)
        data class Scored(
            val item: com.gpo.yoin.data.model.Album,
            val index: Int,
            val matched: Boolean,
            val sameVersion: Boolean,
            val titleScore: Double,
            val score: Double,
        )
        val scored = results.albums.mapIndexed { index, album ->
            val tScore = TrackMatcher.titleSimilarity(title, album.name)
            val aScore = if (metadata.artist.isNullOrBlank()) 0.5 else TrackMatcher.artistSimilarity(metadata.artist, album.artist)
            val sameVersion = sourceVersions == TrackMatcher.versionTags(album.name)
            val crossScriptAlbum = aScore < ARTIST_FLOOR &&
                sameVersion &&
                tScore >= LOCALIZED_TITLE_FLOOR &&
                areArtistsCrossScript(metadata.artist, album.artist)
            val matched = (tScore >= ALBUM_TITLE_FLOOR && aScore >= ARTIST_FLOOR) || crossScriptAlbum
            val combined = when {
                tScore >= ALBUM_TITLE_FLOOR && aScore >= ARTIST_FLOOR -> tScore * 0.65 + aScore * 0.35
                crossScriptAlbum -> tScore * 0.65 + 0.20
                else -> 0.0
            }
            Scored(album, index, matched, sameVersion, tScore, combined)
        }
        val ordered = scored.sortedWith(
            compareByDescending<Scored> { it.matched }
                .thenByDescending { if (it.matched) it.sameVersion else false }
                .thenByDescending { it.score }
                .thenBy { it.index },
        )
        val relevant = ordered.filter { it.matched }.mapTo(HashSet()) { "album:${it.item.id.toRef().key}" }
        val top = ordered.firstOrNull()
        val pinBest = top != null && top.matched && top.titleScore >= PIN_TITLE_FLOOR
        return OpenInSearchRanking(
            results = results.copy(albums = ordered.map { it.item }),
            pinnedBest = if (pinBest) SearchPageBest(SearchTileKind.Album, 0) else null,
            relevantKeys = relevant,
        )
    }

    private fun rankArtists(metadata: MusicLinkMetadata, results: SearchResults): OpenInSearchRanking {
        val name = metadata.title?.takeIf(String::isNotBlank) ?: return OpenInSearchRanking(results)
        if (results.artists.isEmpty()) return OpenInSearchRanking(results)
        data class Scored(val item: com.gpo.yoin.data.model.Artist, val index: Int, val score: Double)
        val scored = results.artists.mapIndexed { index, artist ->
            val s = TrackMatcher.artistSimilarity(name, artist.name)
            Scored(artist, index, if (s >= ARTIST_MATCH_FLOOR) s else 0.0)
        }
        val ordered = scored.sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.index })
        val relevant = ordered.filter { it.score > 0.0 }.mapTo(HashSet()) { "artist:${it.item.id.toRef().key}" }
        val top = ordered.firstOrNull()
        val pinBest = top != null && top.score >= PIN_NAME_FLOOR
        return OpenInSearchRanking(
            results = results.copy(artists = ordered.map { it.item }),
            pinnedBest = if (pinBest) SearchPageBest(SearchTileKind.Artist, 0) else null,
            relevantKeys = relevant,
        )
    }

    private fun rankPlaylists(metadata: MusicLinkMetadata, results: SearchResults): OpenInSearchRanking {
        val name = metadata.title?.takeIf(String::isNotBlank) ?: return OpenInSearchRanking(results)
        if (results.playlists.isEmpty()) return OpenInSearchRanking(results)
        data class Scored(val item: com.gpo.yoin.data.model.Playlist, val index: Int, val matched: Boolean, val score: Double)
        val scored = results.playlists.mapIndexed { index, playlist ->
            val tScore = TrackMatcher.titleSimilarity(name, playlist.name)
            val oScore = if (metadata.artist.isNullOrBlank()) 0.5 else TrackMatcher.artistSimilarity(metadata.artist, playlist.owner)
            val matched = tScore >= ARTIST_MATCH_FLOOR
            val combined = if (matched) tScore * 0.75 + oScore * 0.25 else 0.0
            Scored(playlist, index, matched, combined)
        }
        val ordered = scored.sortedWith(compareByDescending<Scored> { it.matched }.thenByDescending { it.score }.thenBy { it.index })
        val relevant = ordered.filter { it.matched }.mapTo(HashSet()) { "playlist:${it.item.id.toRef().key}" }
        val top = ordered.firstOrNull()
        val pinBest = top != null && top.matched && top.score >= PIN_NAME_FLOOR
        return OpenInSearchRanking(
            results = results.copy(playlists = ordered.map { it.item }),
            pinnedBest = if (pinBest) SearchPageBest(SearchTileKind.Playlist, 0) else null,
            relevantKeys = relevant,
        )
    }

    /** Offline keyword fallback from a URL slug when metadata lookup yields nothing. */
    fun offlineKeywordFromLink(link: YoinMusicLink): String? {
        val segments = pathSegments(link.url)
        val rawSlug = when (link.service) {
            YoinMusicLinkService.AppleMusic -> {
                val kindIndex = segments.indexOfFirst { it.lowercase() in APPLE_KIND_SEGMENTS }
                val rest = if (kindIndex >= 0) segments.drop(kindIndex + 1) else emptyList()
                if (rest.size >= 2) rest[rest.size - 2].takeIf { it != "_" } else null
            }
            YoinMusicLinkService.Tidal -> {
                val cleaned = segments.toMutableList()
                if (cleaned.firstOrNull().equals("browse", ignoreCase = true)) cleaned.removeAt(0)
                if (cleaned.lastOrNull().equals("u", ignoreCase = true) && cleaned.size >= 3) {
                    cleaned.removeAt(cleaned.lastIndex)
                }
                if (cleaned.size == 3 && cleaned[0].lowercase() in TIDAL_KIND_SEGMENTS && cleaned[2] == link.id) {
                    cleaned[1]
                } else {
                    null
                }
            }
            YoinMusicLinkService.Qobuz -> {
                val cleaned = segments.toMutableList()
                if (cleaned.firstOrNull()?.let(LOCALE_SEGMENT::matches) == true) cleaned.removeAt(0)
                if (cleaned.size == 3 &&
                    cleaned[0].lowercase() in QOBUZ_KIND_SEGMENTS &&
                    cleaned[2].equals(link.id, ignoreCase = true)
                ) {
                    cleaned[1]
                } else {
                    null
                }
            }
            YoinMusicLinkService.AmazonMusic -> {
                if (segments.size >= 3 &&
                    segments[0].lowercase() in AMAZON_KIND_SEGMENTS &&
                    segments[1].equals(link.id, ignoreCase = true)
                ) {
                    segments[2]
                } else {
                    null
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

    private fun pathSegments(url: String): List<String> {
        val withoutQuery = url.substringBefore('?').substringBefore('#')
        val afterScheme = withoutQuery.substringAfter("://", withoutQuery)
        val slashIndex = afterScheme.indexOf('/')
        if (slashIndex < 0) return emptyList()
        return afterScheme.substring(slashIndex + 1).split('/').filter(String::isNotEmpty)
    }

    private const val SOURCE_PROVIDER = "openin"
    private const val ALBUM_TITLE_FLOOR = 0.6
    private const val ARTIST_FLOOR = 0.5
    private const val ARTIST_MATCH_FLOOR = 0.7
    private const val PIN_TITLE_FLOOR = 0.75
    private const val PIN_NAME_FLOOR = 0.8
    private const val LOCALIZED_TITLE_FLOOR = 0.90
    private const val LOCALIZED_DURATION_TOLERANCE_SEC = 5
    private const val LOCALIZED_CONFIRMED_SCORE = 0.85
    private const val LOCALIZED_UNCONFIRMED_SCORE = 0.72
    private const val MAX_LATIN_CODE_POINT = 0x024F
    private val LOCALE_SEGMENT = Regex("[a-z]{2}-[a-z]{2}", RegexOption.IGNORE_CASE)
    private val APPLE_KIND_SEGMENTS = setOf("song", "album", "playlist", "artist")
    private val TIDAL_KIND_SEGMENTS = setOf("track", "song", "album", "playlist", "artist")
    private val QOBUZ_KIND_SEGMENTS = setOf("track", "album", "playlist", "interpreter", "artist")
    private val AMAZON_KIND_SEGMENTS = setOf("tracks", "albums", "artists", "playlists", "user-playlists")
}
