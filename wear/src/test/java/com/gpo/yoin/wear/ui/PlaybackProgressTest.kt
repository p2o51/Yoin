package com.gpo.yoin.wear.ui

import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.wear.ui.nowplaying.PlaybackProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProgressTest {

    private val playing = WearNowPlaying(
        trackId = "subsonic:tr-1",
        playing = true,
        positionMs = 10_000,
        durationMs = 240_000,
        snapshotAtMs = 1_000,
    )

    @Test
    fun should_showCurrentOverTotal_when_theLengthIsKnown() {
        assertEquals("0:00 / 4:00", PlaybackProgress.label(0, 240_000))
        assertEquals("1:05 / 4:00", PlaybackProgress.label(65_999, 240_000))
        assertEquals("4:00 / 4:00", PlaybackProgress.label(250_000, 240_000))
        assertEquals("59:59 / 1:02:03", PlaybackProgress.label(3_599_000, 3_723_000))
    }

    @Test
    fun should_showOnlyTheCurrentTime_when_theLengthIsUnknown() {
        assertEquals("1:05", PlaybackProgress.label(65_000, 0))
        assertEquals("0:00", PlaybackProgress.label(-500, 0))
    }

    @Test
    fun should_followTheRunningClock_withoutAJump() {
        // Republished 30 s later where the clock already had it (a pause, the rating changed).
        val later = playing.copy(positionMs = 40_200, snapshotAtMs = 31_000, rating = 8f)
        assertFalse(PlaybackProgress.jumps(playing, later, nowMs = 31_500))
        assertFalse(PlaybackProgress.jumps(null, playing, nowMs = 1_000))
    }

    @Test
    fun should_jump_when_theSongChanges_evenAtTheSameSpot() {
        val next = playing.copy(trackId = "subsonic:tr-2", positionMs = 0, snapshotAtMs = 200_000)
        assertTrue(PlaybackProgress.jumps(playing, next, nowMs = 200_100))
        // The owner's case: late in one song, skip — the next starts at 0, not where the last one was.
        val late = playing.copy(positionMs = 216_000, snapshotAtMs = 0)
        assertTrue(PlaybackProgress.jumps(late, next.copy(positionMs = 0, snapshotAtMs = 500), nowMs = 600))
    }

    @Test
    fun should_jump_when_thePositionLeavesTheClock() {
        val seeked = playing.copy(positionMs = 216_000, snapshotAtMs = 5_000)
        assertTrue(PlaybackProgress.jumps(playing, seeked, nowMs = 5_100))
        val back = playing.copy(positionMs = 0, snapshotAtMs = 5_000)
        assertTrue(PlaybackProgress.jumps(playing, back, nowMs = 5_100))
    }

    @Test
    fun should_countJumpsOnly_when_followingSnapshots() {
        val course = PlaybackProgress.Course()
        assertEquals(0, course.follow(playing, nowMs = 1_000))
        assertEquals(0, course.follow(playing.copy(favorite = true), nowMs = 2_000))
        assertEquals(1, course.follow(playing.copy(positionMs = 200_000, snapshotAtMs = 3_000), nowMs = 3_000))
        assertEquals(2, course.follow(playing.copy(trackId = "subsonic:tr-2", positionMs = 0), nowMs = 4_000))
    }

    @Test
    fun should_tickOnTheSongsSecond_when_running() {
        assertEquals(1_015, PlaybackProgress.msToNextSecond(10_000))
        assertEquals(615, PlaybackProgress.msToNextSecond(10_400))
        assertEquals(16, PlaybackProgress.msToNextSecond(10_999))
    }
}
