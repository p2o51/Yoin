package com.gpo.yoin.desktop.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MacDesktopPlayerTest {
    private var now = 10_000L
    private val native = FakeMacPlayerNative()
    private val player = MacDesktopPlayer(native, { now }, kotlin.random.Random(7))

    private fun am(id: String, dur: Long = 200_000) = DesktopTrack(id, DesktopSource.APPLE_MUSIC, "AM $id", "Artist", "Album", "https://art/{w}x{h}.jpg", dur)
    private fun nd(id: String, dur: Long = 100_000) = DesktopTrack(id, DesktopSource.SUBSONIC, "ND $id", "Artist", durationMs = dur, streamUrl = "http://nd/rest/stream?id=$id&t=secret")
    private fun sp(id: String) = DesktopTrack(id, DesktopSource.SPOTIFY_CONNECT, "SP $id", "Artist", durationMs = 1000)

    private val mixed = listOf(am("1"), am("2"), nd("a"), nd("b"), am("3"), sp("x"), nd("c"))

    private fun state(engine: MacEngine, index: Int, pos: Long, playing: Boolean = true, dur: Long? = null) =
        MacPlayerEvent.State(engine, native.lastQueue.generation, playing, index, pos, dur, "")

    @Test
    fun registersForEventsAndRemoteCommands() {
        assertNotNull(native.listener)
        assertTrue(native.remoteEnabled)
    }

    @Test
    fun appleMusicSegmentGoesToMusicKit() {
        player.play(mixed, 1)
        val q = native.lastQueue
        assertEquals(MacEngine.MUSIC_KIT, q.engine)
        assertEquals(listOf("1", "2"), q.items)
        assertEquals(1, q.start)
        assertTrue(q.autoplay)
        val s = player.state.value
        assertEquals(1, s.index)
        assertTrue(s.isPlaying)
        assertEquals(200_000, s.durationMs)
        assertEquals("AM 2", native.nowPlaying.last().title)
    }

    @Test
    fun subsonicSegmentGoesToAvQueuePlayerWithStreamUrls() {
        player.setVolume(0.1f)
        player.play(mixed, 3, positionMs = 5_000)
        val q = native.lastQueue
        assertEquals(MacEngine.AV, q.engine)
        assertEquals(listOf(mixed[2].streamUrl, mixed[3].streamUrl), q.items)
        assertEquals(1, q.start)
        assertEquals(5_000, q.positionMs)
        assertTrue("setVolume(AV,0.1)" in native.calls)
    }

    @Test
    fun spotifyReportsAnErrorAndDoesNotPlay() {
        player.play(mixed, 5)
        val s = player.state.value
        assertEquals(5, s.index)
        assertFalse(s.isPlaying)
        assertNotNull(s.error)
        assertTrue(native.queues.isEmpty())
    }

    @Test
    fun subsonicWithoutStreamUrlIsUnplayable() {
        player.play(listOf(nd("a").copy(streamUrl = null)), 0)
        assertNotNull(player.state.value.error)
        assertTrue(native.queues.isEmpty())
    }

    @Test
    fun stateEventsMapSegmentIndexToQueueIndex() {
        player.play(mixed, 2)
        native.emit(state(MacEngine.AV, 1, 1_234, dur = 99_000))
        val s = player.state.value
        assertEquals(3, s.index)
        assertEquals(1_234, s.positionMs)
        assertEquals(now, s.positionSampledAtMs)
        assertEquals(99_000, s.durationMs)
        assertEquals("ND b", native.nowPlaying.last().title)
    }

    @Test
    fun staleGenerationAndOtherEngineEventsAreIgnored() {
        player.play(mixed, 0)
        val oldGen = native.lastQueue.generation
        player.play(mixed, 2)
        native.emit(MacPlayerEvent.State(MacEngine.AV, oldGen, true, 1, 9_999, null, ""))
        native.emit(MacPlayerEvent.State(MacEngine.MUSIC_KIT, native.lastQueue.generation, true, 1, 9_999, null, ""))
        assertEquals(2, player.state.value.index)
        assertEquals(0, player.state.value.positionMs)
    }

    @Test
    fun switchingEnginesStopsTheOtherOne() {
        player.play(mixed, 1)
        native.emit(MacPlayerEvent.Ended(MacEngine.MUSIC_KIT, native.lastQueue.generation))
        assertTrue("stop(MUSIC_KIT)" in native.calls)
        val q = native.lastQueue
        assertEquals(MacEngine.AV, q.engine)
        assertEquals(0, q.start)
        assertEquals(2, player.state.value.index)
        assertTrue(player.state.value.isPlaying)
    }

    @Test
    fun endOfSegmentBeforeUnplayableTrackLandsOnTheError() {
        player.play(mixed, 4)
        native.emit(MacPlayerEvent.Ended(MacEngine.MUSIC_KIT, native.lastQueue.generation))
        val s = player.state.value
        assertEquals(5, s.index)
        assertNotNull(s.error)
        assertTrue("stop(MUSIC_KIT)" in native.calls)
        // next from the Spotify track loads the next Subsonic track
        player.next()
        assertEquals(6, player.state.value.index)
        assertEquals(MacEngine.AV, native.lastQueue.engine)
        assertNull(player.state.value.error)
    }

    @Test
    fun endOfQueueStopsAndResumeRestartsTheLastTrack() {
        player.play(listOf(nd("a"), nd("b")), 1)
        native.emit(MacPlayerEvent.Ended(MacEngine.AV, native.lastQueue.generation))
        val s = player.state.value
        assertFalse(s.isPlaying)
        assertEquals(1, s.index)
        assertEquals(100_000, s.positionMs)
        val queues = native.queues.size
        player.resume()
        assertEquals(queues + 1, native.queues.size)
        assertEquals(1, native.lastQueue.start)
        assertTrue(player.state.value.isPlaying)
    }

    @Test
    fun nextWithinSegmentUsesEngineSkip() {
        player.play(mixed, 2)
        val queues = native.queues.size
        player.next()
        assertEquals(queues, native.queues.size)
        assertTrue("skipTo(AV,1)" in native.calls)
        assertEquals(3, player.state.value.index)
        assertEquals("ND b", native.nowPlaying.last().title)
    }

    @Test
    fun nextAcrossSegmentsLoadsTheOtherEngine() {
        player.play(mixed, 3)
        player.next()
        assertEquals(MacEngine.MUSIC_KIT, native.lastQueue.engine)
        assertEquals(listOf("3"), native.lastQueue.items)
        assertEquals(4, player.state.value.index)
    }

    @Test
    fun nextOnLastTrackDoesNothing() {
        player.play(mixed, 6)
        val calls = native.calls.size
        player.next()
        assertEquals(calls, native.calls.size)
        assertEquals(6, player.state.value.index)
    }

    @Test
    fun previousRestartsAfterThreeSecondsElseGoesBack() {
        player.play(mixed, 3)
        native.emit(state(MacEngine.AV, 1, 2_000))
        now += 2_000 // extrapolated position 4 s
        player.previous()
        assertTrue("seek(AV,0)" in native.calls)
        assertEquals(3, player.state.value.index)
        player.previous()
        assertTrue("skipTo(AV,0)" in native.calls)
        assertEquals(2, player.state.value.index)
    }

    @Test
    fun pauseFreezesTheExtrapolatedPosition() {
        player.play(mixed, 2)
        native.emit(state(MacEngine.AV, 0, 10_000))
        now += 1_500
        player.pause()
        val s = player.state.value
        assertFalse(s.isPlaying)
        assertEquals(11_500, s.positionMs)
        assertTrue("pause(AV)" in native.calls)
        assertEquals(Triple(11_500L, 100_000L, false), native.nowPlayingUpdates.last())
        player.togglePlayPause()
        assertTrue("play(AV)" in native.calls)
        assertTrue(player.state.value.isPlaying)
    }

    @Test
    fun seekIsClampedAndReported() {
        player.play(mixed, 0)
        player.seekTo(999_999)
        assertTrue("seek(MUSIC_KIT,200000)" in native.calls)
        assertEquals(200_000, player.state.value.positionMs)
        player.seekTo(-5)
        assertTrue("seek(MUSIC_KIT,0)" in native.calls)
    }

    @Test
    fun remoteCommandsMapToPlayerActions() {
        player.play(mixed, 2)
        native.emit(MacPlayerEvent.Remote(RemoteCommand.TOGGLE, 0))
        assertFalse(player.state.value.isPlaying)
        native.emit(MacPlayerEvent.Remote(RemoteCommand.PLAY, 0))
        assertTrue(player.state.value.isPlaying)
        native.emit(MacPlayerEvent.Remote(RemoteCommand.NEXT, 0))
        assertEquals(3, player.state.value.index)
        native.emit(MacPlayerEvent.Remote(RemoteCommand.SEEK, 42_000))
        assertTrue("seek(AV,42000)" in native.calls)
        native.emit(MacPlayerEvent.Remote(RemoteCommand.PREVIOUS, 0))
        assertTrue("seek(AV,0)" in native.calls)
        native.emit(MacPlayerEvent.Remote(RemoteCommand.PAUSE, 0))
        assertFalse(player.state.value.isPlaying)
    }

    @Test
    fun errorForCurrentItemSkipsToTheNextSong() {
        player.play(mixed, 0)
        native.emit(MacPlayerEvent.Error(MacEngine.MUSIC_KIT, native.lastQueue.generation, 0, "boom"))
        assertEquals(1, player.state.value.index)
        assertTrue(player.state.value.isPlaying)
    }

    @Test
    fun errorForTheLastSongStopsPlayingState() {
        player.play(mixed, 6)
        native.emit(MacPlayerEvent.Error(MacEngine.AV, native.lastQueue.generation, native.lastQueue.start, "boom"))
        assertEquals("boom", player.state.value.error)
        assertFalse(player.state.value.isPlaying)
    }

    @Test
    fun nowPlayingIsNotSpammedByRegularPositionTicks() {
        player.play(mixed, 2)
        native.emit(state(MacEngine.AV, 0, 0, dur = 100_000))
        val updates = native.nowPlayingUpdates.size
        repeat(5) {
            now += 500
            native.emit(state(MacEngine.AV, 0, (it + 1) * 500L, dur = 100_000))
        }
        assertEquals(updates, native.nowPlayingUpdates.size)
        native.emit(state(MacEngine.AV, 0, 60_000, dur = 100_000)) // a jump (seek elsewhere)
        assertEquals(updates + 1, native.nowPlayingUpdates.size)
    }

    @Test
    fun emptyQueueStopsAndClears() {
        player.play(mixed, 0)
        player.play(emptyList())
        assertTrue("stop(MUSIC_KIT)" in native.calls)
        assertTrue("clearNowPlaying" in native.calls)
        assertNull(player.state.value.current)
    }

    @Test
    fun releaseStopsAndUnregisters() {
        player.play(mixed, 2)
        player.release()
        assertTrue("stop(AV)" in native.calls)
        assertTrue("clearNowPlaying" in native.calls)
        assertFalse(native.remoteEnabled)
        assertNull(native.listener)
    }

    @Test
    fun segmentsAreCappedAroundTheCurrentTrack() {
        val long = (0 until 400).map { am("$it") }
        player.play(long, 200)
        val q = native.lastQueue
        assertEquals(MacDesktopPlayer.SEGMENT_BEHIND + MacDesktopPlayer.SEGMENT_AHEAD, q.items.size)
        assertEquals(MacDesktopPlayer.SEGMENT_BEHIND, q.start)
        assertEquals("150", q.items.first())
    }

    @Test
    fun parsesNativeEvents() {
        assertEquals(
            MacPlayerEvent.State(MacEngine.AV, 7, true, 2, 1500, null, "http://x/a.flac"),
            MacPlayerEvent.parse(1, "1\t7\t1\t2\t1500\t-1\thttp://x/a.flac"),
        )
        assertEquals(MacPlayerEvent.Ended(MacEngine.MUSIC_KIT, 3), MacPlayerEvent.parse(2, "0\t3"))
        assertEquals(MacPlayerEvent.Error(MacEngine.AV, 1, -1, "bad thing"), MacPlayerEvent.parse(3, "1\t1\t-1\tbad thing"))
        assertEquals(MacPlayerEvent.Remote(RemoteCommand.SEEK, 42_000), MacPlayerEvent.parse(4, "seek\t42000"))
        assertNull(MacPlayerEvent.parse(1, "garbage"))
        assertNull(MacPlayerEvent.parse(9, "0\t0"))
    }

    @Test
    fun repeatAllWrapsAtTheEndOfTheQueue() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(nd("a"), nd("b")), 1)
        native.emit(MacPlayerEvent.Ended(MacEngine.AV, native.lastQueue.generation))
        assertEquals(0, player.state.value.index)
        assertTrue(player.state.value.isPlaying)
        assertEquals(0, native.lastQueue.start)
        player.next()
        player.next() // past the last: back to the first
        assertEquals(0, player.state.value.index)
        player.previous() // from the first: the last
        assertEquals(1, player.state.value.index)
    }

    @Test
    fun repeatOneLoadsOneTrackAndPlaysItAgainAtItsEnd() {
        player.setPlayMode(PlayMode.REPEAT_ONE)
        player.play(listOf(nd("a"), nd("b"), nd("c")), 1)
        assertEquals(listOf(nd("b").streamUrl), native.lastQueue.items)
        val queues = native.queues.size
        native.emit(MacPlayerEvent.Ended(MacEngine.AV, native.lastQueue.generation))
        assertEquals(queues + 1, native.queues.size)
        assertEquals(listOf(nd("b").streamUrl), native.lastQueue.items)
        assertEquals(1, player.state.value.index)
        player.next() // an explicit Next still moves on
        assertEquals(2, player.state.value.index)
    }

    @Test
    fun shuffleKeepsTheCurrentTrackFirstAndTurningItOffRestoresTheOrder() {
        val q = (0 until 8).map { nd("$it") }
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(q, 3)
        native.emit(state(MacEngine.AV, 3, 10_000))
        player.setPlayMode(PlayMode.SHUFFLE)
        val s = player.state.value
        assertEquals(PlayMode.SHUFFLE, s.playMode)
        assertEquals(0, s.index)
        assertEquals(nd("3"), s.current)
        assertEquals(q.toSet(), s.queue.toSet())
        assertTrue(s.queue != q)
        // The song keeps playing: what follows it is rewritten in place for the shuffled order (no reload).
        val queues = native.queues.size
        assertEquals("replaceAfter(AV,4,${s.queue.drop(1).joinToString("|") { it.streamUrl!! }})", native.calls.last())
        native.emit(state(MacEngine.AV, 3, 11_000))
        assertEquals(0, player.state.value.index)
        assertEquals(11_000, player.state.value.positionMs)
        // The engine moves on by itself (gapless) into the shuffled order.
        native.emit(state(MacEngine.AV, 4, 0))
        assertEquals(1, player.state.value.index)
        assertEquals(s.queue[1], player.state.value.current)
        assertEquals(queues, native.queues.size, "no reload at the hand-over")
        val playing = player.state.value.current
        player.setPlayMode(PlayMode.REPEAT_ONE)
        assertEquals(q, player.state.value.queue)
        assertEquals(playing, player.state.value.current)
    }

    @Test
    fun shuffleOnAppliesToANewQueue() {
        player.setPlayMode(PlayMode.SHUFFLE)
        val q = (0 until 6).map { am("$it") }
        player.play(q, 4)
        assertEquals(0, player.state.value.index)
        assertEquals(am("4"), player.state.value.current)
        assertEquals(PlayMode.SHUFFLE, player.state.value.playMode)
    }

    @Test
    fun volumeIsInTheState() {
        player.setVolume(0.4f)
        assertEquals(0.4f, player.state.value.volume)
        player.play(mixed, 2)
        assertEquals(0.4f, player.state.value.volume)
    }

    @Test
    fun playModeStepsLikeAndroid() {
        assertEquals(PlayMode.SHUFFLE, PlayMode.REPEAT_ALL.next())
        assertEquals(PlayMode.SHUFFLE_REPEAT_ONE, PlayMode.SHUFFLE.next())
        assertEquals(PlayMode.REPEAT_ONE, PlayMode.SHUFFLE_REPEAT_ONE.next())
        assertEquals(PlayMode.REPEAT_ALL, PlayMode.REPEAT_ONE.next())
    }
}
