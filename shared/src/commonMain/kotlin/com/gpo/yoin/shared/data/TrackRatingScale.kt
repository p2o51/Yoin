package com.gpo.yoin.shared.data

import kotlin.math.roundToInt

/**
 * Yoin's track score and what a server gets from it (Android `FavoritesAndRatingsRepository.storeRating`).
 * The score is 0.0–10.0 in tenths, kept locally whatever the service does with it (`local_ratings.rating`;
 * null = not rated, 0.0 is a real score). Subsonic's `setRating` takes 0–5 stars: round(score / 2), and a
 * cleared score sends 0, which removes the server's rating. Apple Music and Spotify take no rating.
 */
object TrackRatingScale {
    const val MAX = 10f

    /** [score] clamped to 0…10 (Android `setRating`'s `coerceIn(0f, 10f)`). */
    fun clamp(score: Float): Float = score.coerceIn(0f, MAX)

    /** The 0–5 stars a Subsonic server gets for [score]; null (cleared) sends 0. Kotlin rounds .5 up. */
    fun serverStars(score: Float?): Int = ((score?.let(::clamp) ?: 0f) / 2f).roundToInt().coerceIn(0, 5)
}
