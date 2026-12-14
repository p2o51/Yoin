package com.gpo.yoin.desktop.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FakeDesktopPlayerTest {
    private var now = 0L
    private val player = FakeDesktopPlayer(clock = { now })
    private val queue = listOf(
        DesktopTrack("1", DesktopSource.APPLE_MUSIC, "One", "A", durationMs = 1_000),
        DesktopTrack("2", DesktopSource.SUBSONIC, "Two", "A", durationMs = 2_000, streamUrl = "http://x/2"),
        DesktopTrack("3", DesktopSource.SPOTIFY_CONNECT, "Three", "A", durationMs = 3_000),
    )

    @Test
    fun advancesAcrossTracksAndStopsOnUnplayable() {
        player.play(queue)
        player.advanceBy(1_500)
        assertEquals(1, player.state.value.index)
        assertEquals(500, player.state.value.positionMs)
        player.advanceBy(2_000)
        val s = player.state.value
        assertEquals(2, s.index)
        assertFalse(s.isPlaying)
        assertNotNull(s.error)
    }

    @Test
    fun recordsCallsAndControls() {
        player.play(queue, 1)
        player.pause()
        player.seekTo(700)
        player.togglePlayPause()
        player.previous()
        player.setVolume(0.1f)
        assertEquals(listOf("play(3@1)", "pause", "seekTo(700)", "resume", "previous", "setVolume(0.1)"), player.calls)
        assertEquals(0, player.state.value.index)
        assertTrue(player.state.value.isPlaying)
        assertEquals(0.1f, player.volume)
    }

    @Test
    fun playModesLoopRepeatAndShuffle() {
        var now = 0L
        val player = FakeDesktopPlayer(clock = { now })
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(FakeDesktopPlayer.sampleQueue.take(2), 1)
        player.advanceBy(400_000)
        assertEquals(0, player.state.value.index, "repeat all wraps")
        player.setPlayMode(PlayMode.REPEAT_ONE)
        player.advanceBy(213_500)
        assertEquals(0, player.state.value.index, "repeat one stays")
        player.setPlayMode(PlayMode.SHUFFLE)
        assertEquals(FakeDesktopPlayer.sampleQueue[0], player.state.value.current)
        player.setPlayMode(PlayMode.REPEAT_ALL)
        assertEquals(FakeDesktopPlayer.sampleQueue.take(2), player.state.value.queue)
    }
}
