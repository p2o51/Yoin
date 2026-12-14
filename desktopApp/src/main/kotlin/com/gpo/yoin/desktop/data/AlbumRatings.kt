package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.notes.NoteMarkup

/*
 * The album score and review's rules (Mac 0.8 WP14), ported from Android: which score an album shows
 * (ui/detail/AlbumDetailUiState.kt `albumScore()`) and how the review's words are counted
 * (data/integration/neodb/NeoDBSyncService.kt: `NeoDbShortCommentMax`, `neoDbShortCommentText`). The store rules
 * (0 clears, the review's times) are [LocalStore.setAlbumRating] / [LocalStore.setAlbumReview]; sync is :shared's
 * AlbumRatingSyncAdapter / AlbumReviewSyncAdapter.
 */

/** What an album's score is (Android `AlbumScoreKind`): your own, its rated songs' average, or none. */
enum class AlbumScoreKind { USER_RATING, AVERAGE, NONE }

data class AlbumScore(val kind: AlbumScoreKind, val value: Float) {
    /** The value when there is a score. */
    val shown: Float? get() = value.takeIf { kind != AlbumScoreKind.NONE }

    companion object {
        /**
         * Android's rule: a score you gave the album always shows (and no "N/M rated"); else, with any song rated, the
         * songs' average; else none.
         */
        fun of(userRating: Float?, averageTrackRating: Float?, ratedTrackCount: Int): AlbumScore = when {
            userRating != null && userRating > 0f -> AlbumScore(AlbumScoreKind.USER_RATING, userRating)
            averageTrackRating != null && ratedTrackCount > 0 -> AlbumScore(AlbumScoreKind.AVERAGE, averageTrackRating)
            else -> AlbumScore(AlbumScoreKind.NONE, 0f)
        }
    }
}

/** How the review's words are counted under the field (Android's rate sheet: "Short comment 12 / 360" or "Review 412"). */
object AlbumReviewLength {
    /** Android `NeoDbShortCommentMax`: up to this many characters the words are a short comment, beyond a review. */
    const val SHORT_COMMENT_MAX = 360

    /** The words as counted: plain text, a mention as its name, no Markdown marks (Android `neoDbShortCommentText`). */
    fun count(review: String): Int {
        val plain = NoteMarkup.plainText(review)
        return plain.codePointCount(0, plain.length)
    }

    fun isShortComment(review: String): Boolean = count(review) <= SHORT_COMMENT_MAX
}
