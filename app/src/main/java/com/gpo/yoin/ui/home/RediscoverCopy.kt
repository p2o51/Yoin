package com.gpo.yoin.ui.home

import android.content.res.Resources
import com.gpo.yoin.R
import com.gpo.yoin.ui.memories.MemoryScoreKind
import java.util.Locale

// ── Rediscover's copy (P0-9) ────────────────────────────────────────────
//
// Rediscover's picks (data/memory/RediscoverSelection.kt: albums and songs you
// rated or wrote about that haven't played in Yoin for 90+ days) are no longer
// a section of their own: since 2026-11-30 (owner) they are 回响 / Echoes'
// fallback row on a day with nothing from years past (HomeEchoes.kt). What is
// left here is the words a pick wears there, and the score text the album
// memory marks share.

// ── Copy ───────────────────────────────────────────────────────────────

private const val DayMillis = 24L * 60 * 60 * 1000

/**
 * How long since the last play in Yoin: whole months (days / 30) under a
 * year, whole years (days / 365) from 365 days — "7 months", "1 year".
 */
internal fun rediscoverAwayText(
    lastPlayedAt: Long,
    nowMillis: Long,
    resources: Resources? = null,
): String {
    val days = ((nowMillis - lastPlayedAt) / DayMillis).coerceAtLeast(0L)
    return if (days >= 365) {
        val years = (days / 365).toInt()
        if (resources == null) {
            if (years == 1) "1 year" else "$years years" // i18n-allow: RediscoverCopyTest asserts this English
        } else {
            resources.getQuantityString(R.plurals.home_rediscover_years, years, years)
        }
    } else {
        val months = (days / 30).coerceAtLeast(1L).toInt()
        if (resources == null) {
            if (months == 1) "1 month" else "$months months" // i18n-allow: RediscoverCopyTest asserts this English
        } else {
            resources.getQuantityString(R.plurals.home_rediscover_months, months, months)
        }
    }
}

/** The seal's own "%.1f", always with a dot: "9.0". */
internal fun rediscoverScoreText(score: Float): String = String.format(Locale.US, "%.1f", score)

/**
 * What was kept on an album with no score to badge: a review, then notes, then
 * rated tracks — "Reviewed", "3 notes", "2 tracks rated". Null when a score
 * exists (the badge says it), on a song card (its note snippet says it) or
 * when nothing is known.
 */
internal fun rediscoverReason(item: HomeRediscoverItem, resources: Resources? = null): String? = when {
    // A note card has no away line: the reason is its whole eyebrow, beside the badge too.
    item.scoreText != null && !item.fromNotes -> null
    item.song != null -> null
    item.hasReview -> resources?.getString(R.string.home_rediscover_reviewed)
        ?: "Reviewed" // i18n-allow: RediscoverCopyTest asserts this English
    item.noteCount > 0 -> if (resources == null) {
        if (item.noteCount == 1) "1 note" else "${item.noteCount} notes" // i18n-allow: RediscoverCopyTest asserts this English
    } else {
        resources.getQuantityString(R.plurals.home_rediscover_notes, item.noteCount, item.noteCount)
    }
    item.ratedTrackCount > 0 -> if (resources == null) {
        if (item.ratedTrackCount == 1) "1 track rated" else "${item.ratedTrackCount} tracks rated" // i18n-allow: RediscoverCopyTest asserts this English
    } else {
        resources.getQuantityString(
            R.plurals.home_rediscover_tracks_rated,
            item.ratedTrackCount,
            item.ratedTrackCount,
        )
    }
    else -> null
}

/** "7 months away" / "1 year away". The reason, when there is one, is a separate line. */
internal fun rediscoverEyebrow(
    item: HomeRediscoverItem,
    nowMillis: Long,
    resources: Resources? = null,
): String {
    if (resources == null) {
        return "${rediscoverAwayText(item.lastPlayedAt, nowMillis)} away" // i18n-allow: RediscoverCopyTest asserts this English
    }
    val days = ((nowMillis - item.lastPlayedAt) / DayMillis).coerceAtLeast(0L)
    return if (days >= 365) {
        val years = (days / 365).toInt()
        resources.getQuantityString(R.plurals.home_rediscover_eyebrow_years, years, years)
    } else {
        val months = (days / 30).coerceAtLeast(1L).toInt()
        resources.getQuantityString(R.plurals.home_rediscover_eyebrow_months, months, months)
    }
}

/** TalkBack for the badge: "Your rating 9.0" / "Track average 8.4". */
internal fun rediscoverBadgeDescription(
    scoreText: String,
    kind: MemoryScoreKind,
    resources: Resources? = null,
): String = when (kind) {
    MemoryScoreKind.AVERAGE_TRACK_RATING ->
        resources?.getString(R.string.home_rediscover_cd_track_average, scoreText)
            ?: "Track average $scoreText" // i18n-allow: RediscoverCopyTest asserts this English
    else ->
        resources?.getString(R.string.home_rediscover_cd_your_rating, scoreText)
            ?: "Your rating $scoreText" // i18n-allow: RediscoverCopyTest asserts this English
}
