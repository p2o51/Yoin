package com.gpo.yoin.player

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [PlaybackPositionTracker] foreground gating and Spotify wall-clock interpolation. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPositionTrackerTest {

    @Test
    fun should_gateTickerOnHostStartedAndPollLocalController_when_localBackendIsPlaying() = runTest {
        var backend = PlaybackBackend.LOCAL
        var position = 1_000L
        var buffered = 5_000L
        val player = mockk<Player>(relaxed = true).also {
            every { it.isPlaying } returns true
            every { it.currentPosition } answers { position }
            every { it.bufferedPosition } answers { buffered }
        }
        var state = PlaybackState(isPlaying = true, position = 0L, bufferedPosition = 0L)
        val tracker = PlaybackPositionTracker(
            scope = backgroundScope,
            activeBackend = { backend },
            localPlayer = { player },
            currentState = { state },
            updateState = { state = it(state) },
        )

        // Ticker does not run while host is stopped.
        tracker.start()
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(0L, state.position)
        assertFalse(tracker.hostStarted)

        // Host start starts the 250ms ticker immediately.
        tracker.onHostStart()
        runCurrent()
        assertTrue(tracker.hostStarted)
        assertEquals(1_000L, state.position)
        assertEquals(5_000L, state.bufferedPosition)

        position = 2_500L
        buffered = 8_000L
        advanceTimeBy(PlaybackPositionTracker.POSITION_UPDATE_INTERVAL_MS)
        runCurrent()
        assertEquals(2_500L, state.position)
        assertEquals(8_000L, state.bufferedPosition)

        // Host stop halts polling so background updates do not occur.
        tracker.onHostStop()
        position = 9_999L
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2_500L, state.position)

        // livePositionMs still reads authoritative controller position while backgrounded.
        assertEquals(9_999L, tracker.livePositionMs())
        backend = PlaybackBackend.SPOTIFY_REMOTE
        assertEquals(2_500L, tracker.livePositionMs())
    }

    @Test
    fun should_interpolateFromWallClockAnchorAndCapAtDuration_when_spotifyRemoteIsPlaying() = runTest {
        var nowMs = 10_000L
        var state = PlaybackState(isPlaying = true, position = 30_000L, duration = 35_000L)
        val tracker = PlaybackPositionTracker(
            scope = backgroundScope,
            activeBackend = { PlaybackBackend.SPOTIFY_REMOTE },
            localPlayer = { null },
            currentState = { state },
            updateState = { state = it(state) },
            clock = { nowMs },
        )

        tracker.anchorSpotifyPosition(30_000L)
        tracker.onHostStart()
        runCurrent()
        assertEquals(30_000L, state.position)

        // Advance wall clock by 2,400 ms -> projected position is 32,400 ms regardless of tick count.
        nowMs = 12_400L
        advanceTimeBy(PlaybackPositionTracker.POSITION_UPDATE_INTERVAL_MS)
        runCurrent()
        assertEquals(32_400L, state.position)
        assertEquals(35_000L, state.bufferedPosition)

        // Past track duration -> clamped at 35,000 ms.
        nowMs = 20_000L
        advanceTimeBy(PlaybackPositionTracker.POSITION_UPDATE_INTERVAL_MS)
        runCurrent()
        assertEquals(35_000L, state.position)

        tracker.stop()
    }
}
