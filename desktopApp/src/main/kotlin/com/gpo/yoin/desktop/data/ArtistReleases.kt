package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.shared.release.TwinCandidate
import com.gpo.yoin.shared.release.YoinReleaseMarks

/*
 * The artist page's discography (Android `ArtistDetailViewModel` + `ArtistReleaseTwins`): newest first, one row per
 * explicit / clean pair (:shared `ExplicitTwins`, the same rule as Android, iOS and HarmonyOS), and the newest release
 * tagged Latest.
 */
object ArtistReleases {
    /**
     * Yoin has no explicit-content setting: with neither edition played or rated, the explicit one stays (Android
     * `ARTIST_PREFERS_CLEAN`).
     */
    const val PREFERS_CLEAN = false

    /** [albums] newest first (release date, else year; undated last), then by title. */
    fun newestFirst(albums: List<LibraryItem>): List<LibraryItem> =
        albums.sortedWith(compareByDescending<LibraryItem> { it.releaseDate ?: it.year?.toString() ?: "" }.thenBy { it.title.lowercase() })

    /**
     * [albums] as the page lists them: newest first, each explicit / clean pair once — the edition with a rated song
     * (your album score, or the songs' average the album page keeps), else the one played more here, else the explicit
     * one. A release without a twin stays as it is.
     */
    fun shown(albums: List<LibraryItem>, engagement: (LibraryItem) -> Engagement = { Engagement.NONE }): List<LibraryItem> {
        val sorted = newestFirst(albums)
        if (sorted.none { it.contentRating != null }) return sorted
        val kept = YoinReleaseMarks.collapseExplicitTwins(
            sorted.map { a ->
                val e = if (a.contentRating != null) engagement(a) else Engagement.NONE
                TwinCandidate(a.toAlbumCopy(), plays = e.plays, rated = e.rated)
            },
            PREFERS_CLEAN,
        )
        return kept.map(sorted::get)
    }

    /** The release tagged Latest: the first one listed (Android tags the newest row only, whatever the filter). */
    fun latestKey(shown: List<LibraryItem>): String? = shown.firstOrNull()?.key

    /** What you have done with a release here: plays of its songs and whether any of it is rated. */
    data class Engagement(val plays: Int, val rated: Boolean) {
        companion object {
            val NONE = Engagement(0, false)
        }
    }

    /** Plays and scores from the store (this Mac's plays, the album's kept score or your own). */
    fun engagementIn(data: StoreData): (LibraryItem) -> Engagement {
        val plays = HashMap<String, Int>()
        data.plays.forEach { p ->
            val id = p.track.albumId ?: return@forEach
            val key = itemKey(p.track.source, ItemKind.ALBUM, id)
            plays[key] = (plays[key] ?: 0) + 1
        }
        return { a ->
            val own = data.albumRatingsByKey[a.key]?.rating?.let { it > 0f } == true
            Engagement(plays[a.key] ?: 0, own || data.albumScores[a.key] != null)
        }
    }
}

/** What :shared's release rules compare (Android `Album.toAlbumCopy`). */
fun LibraryItem.toAlbumCopy(): AlbumCopy = AlbumCopy(
    name = title,
    artist = subtitle?.takeIf(String::isNotBlank),
    releaseDate = releaseDate ?: year?.takeIf { it > 0 }?.toString(),
    trackCount = songCount?.takeIf { it > 0 },
    durationSec = durationSec?.takeIf { it > 0 },
    rating = contentRating,
    kind = releaseKind,
)
