package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.album.toAlbumCopy
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.AlbumEngagement
import com.gpo.yoin.shared.release.TwinCandidate
import com.gpo.yoin.shared.release.YoinReleaseMarks

/**
 * Yoin has no explicit-content setting, so the artist page keeps the explicit edition of a release when the
 * user hasn't played or rated either (Apple Music's own choice for an unrestricted account).
 */
internal const val ARTIST_PREFERS_CLEAN = false

/**
 * The indices of these releases the artist page lists, in order: one row for each explicit / clean pair (owner
 * 2026-11-27, SZA's "SOS Deluxe: LANA" twice on Apple Music). The kept one is the edition the user rated a song
 * of, else played more ([engagement]), else the explicit one; the rule is :shared's
 * ([com.gpo.yoin.shared.release.ExplicitTwins], golden release-twins.json), so iOS and HarmonyOS keep the same.
 */
internal fun List<Album>.explicitTwinsKept(
    engagement: Map<MediaId, AlbumEngagement> = emptyMap(),
    preferClean: Boolean = ARTIST_PREFERS_CLEAN,
): List<Int> = YoinReleaseMarks.collapseExplicitTwins(
    map { album ->
        val e = engagement[album.id]
        TwinCandidate(album.toAlbumCopy(), plays = e?.plays ?: 0, rated = e?.rated ?: false)
    },
    preferClean,
)

/** The albums an explicit / clean twin could be weighed for: the ones the service rates at all. */
internal fun List<Album>.twinCandidateIds(): List<MediaId> = filter { it.contentRating != null }.map { it.id }
