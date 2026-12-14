package com.gpo.yoin.shared.data

import kotlin.test.Test
import kotlin.test.assertEquals

class TrackRatingScaleTest {
    @Test
    fun serverStarsAreHalfTheScoreRoundedHalfUp() {
        val cases = mapOf(
            0f to 0, 0.9f to 0, 1f to 1, 2.9f to 1, 3f to 2, 4.9f to 2, 5f to 3, 6.9f to 3,
            7f to 4, 8.6f to 4, 8.9f to 4, 9f to 5, 9.2f to 5, 10f to 5,
        )
        cases.forEach { (score, stars) -> assertEquals(stars, TrackRatingScale.serverStars(score), "score $score") }
    }

    @Test
    fun aClearedScoreSendsZeroAndOutOfRangeIsClamped() {
        assertEquals(0, TrackRatingScale.serverStars(null))
        assertEquals(5, TrackRatingScale.serverStars(14f))
        assertEquals(0, TrackRatingScale.serverStars(-3f))
        assertEquals(10f, TrackRatingScale.clamp(12f))
        assertEquals(0f, TrackRatingScale.clamp(-1f))
    }
}
