package com.gpo.yoin.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals

class TrackDurationTest {
    @Test
    fun minutesCountOnPastAnHour() {
        assertEquals(listOf("0:00", "0:00", "3:45", "75:03"), listOf(-5L, 999L, 225_000L, 4_503_000L).map { formatTrackDurationMs(it) })
    }

    @Test
    fun hoursShowWhenAsked() {
        val texts = listOf(-5L, 225_000L, 3_599_000L, 3_600_000L, 4_503_000L).map { formatTrackDurationMs(it, hours = true) }
        assertEquals(listOf("0:00", "3:45", "59:59", "1:00:00", "1:15:03"), texts)
    }
}
