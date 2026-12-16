package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.desktop.player.PlayMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/** The renderer-side queue against the in-process renderer: loading, following, advancing, failing. */
class DlnaDesktopPlayerTest {
    private val renderer = FakeDlnaRenderer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val failures = mutableListOf<Boolean>()
    private val player = DlnaDesktopPlayer(JdkDlnaClient(), scope, pollMs = 100, onFailure = { synchronized(failures) { failures += it } })
    private val tracks = (1..4).map { subsonicTrack(it) }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        renderer.close()
    }

    private fun connect(index: Int = 1, positionMs: Long = 42_000, play: Boolean = true, mode: PlayMode = PlayMode.REPEAT_OFF) = runBlocking<Unit> {
        player.connect(renderer.device(), tracks, tracks.map { false }, index, positionMs, play, mode)
    }

    @Test
    fun should_loadSeekAndPlayCurrentSong_when_connecting() = runBlocking<Unit> {
        connect()
        assertEquals(listOf(tracks[1].streamUrl), renderer.uris)
        val order = renderer.calls.filter { it.startsWith("SetAVTransportURI") || it.startsWith("Seek") || it == "Play" }
        assertEquals(listOf("SetAVTransportURI", "Seek(00:00:42)", "Play"), order)
        val s = player.state.value
        assertTrue(s.isPlaying)
        assertEquals("Fake Renderer", s.playingOn)
        assertEquals(1, s.index)
        assertTrue(s.positionMs in 42_000..45_000, "${s.positionMs}")
        assertEquals(0.3f, s.volume, "the renderer's own volume")
    }

    @Test
    fun should_stayPaused_when_handedOverPaused() = runBlocking<Unit> {
        connect(play = false)
        assertFalse("Play" in renderer.calls)
        assertFalse(player.state.value.isPlaying)
        player.resume()
        eventually("playing after resume") { player.state.value.isPlaying && renderer.snapshot().state == "PLAYING" }
        player.pause()
        eventually("paused") { !player.state.value.isPlaying && renderer.snapshot().state == "PAUSED_PLAYBACK" }
    }

    @Test
    fun should_moveToNextSong_when_songEndsOnRenderer() = runBlocking<Unit> {
        connect(index = 1)
        renderer.jumpToEnd()
        eventually("the next song loaded") { renderer.uris.size == 2 && player.state.value.index == 2 }
        assertEquals(tracks[2].streamUrl, renderer.uris.last())
        eventually("it plays") { player.state.value.isPlaying }
        assertTrue(player.state.value.positionMs < 5_000)
    }

    @Test
    fun should_playSameSongAgain_when_repeatOne() = runBlocking<Unit> {
        connect(index = 1, mode = PlayMode.REPEAT_ONE)
        val serial = player.state.value.playSerial
        renderer.jumpToEnd()
        eventually("loaded again") { renderer.uris.size == 2 }
        assertEquals(tracks[1].streamUrl, renderer.uris.last())
        assertEquals(1, player.state.value.index)
        assertEquals(serial + 1, player.state.value.playSerial, "a repeat counts as a new play")
    }

    @Test
    fun should_stopAtQueueEnd_when_notLooping() = runBlocking<Unit> {
        connect(index = 3, mode = PlayMode.REPEAT_OFF)
        renderer.jumpToEnd()
        eventually("stopped at the end") { !player.state.value.isPlaying && renderer.snapshot().state == "STOPPED" }
        kotlinx.coroutines.delay(400)
        assertEquals(1, renderer.uris.size, "nothing after the last song")
        assertEquals(3, player.state.value.index)
    }

    @Test
    fun should_wrapToFirstSong_when_repeatAll() = runBlocking<Unit> {
        connect(index = 3, mode = PlayMode.REPEAT_ALL)
        renderer.jumpToEnd()
        eventually("first song") { player.state.value.index == 0 && renderer.uris.size == 2 }
    }

    @Test
    fun should_notAdvance_when_speakerStoppedMidSong() = runBlocking<Unit> {
        connect(index = 1)
        // Someone presses Stop on the speaker 42 s in: not the song's end.
        kotlinx.coroutines.delay(300)
        runBlocking { JdkDlnaClient().stop(renderer.device()) }
        eventually("follows the stop") { !player.state.value.isPlaying }
        kotlinx.coroutines.delay(400)
        assertEquals(1, renderer.uris.size)
        assertEquals(1, player.state.value.index)
    }

    @Test
    fun should_followPauseAndPlay_when_pressedOnSpeaker() = runBlocking<Unit> {
        connect()
        renderer.pressPause()
        eventually("shows paused") { !player.state.value.isPlaying }
        renderer.pressPlay()
        eventually("shows playing") { player.state.value.isPlaying }
        // Resumed on the speaker, the song still moves on at its end.
        renderer.jumpToEnd()
        eventually("next song") { player.state.value.index == 2 }
    }

    @Test
    fun should_skipSeekAndSetVolume_when_asked() = runBlocking<Unit> {
        connect(index = 0, positionMs = 0)
        player.next()
        eventually("next") { player.state.value.index == 1 && renderer.uris.lastOrNull() == tracks[1].streamUrl }
        player.previous()
        eventually("previous") { player.state.value.index == 0 && renderer.uris.lastOrNull() == tracks[0].streamUrl }
        player.skipToIndex(3)
        eventually("skip") { renderer.uris.lastOrNull() == tracks[3].streamUrl }
        player.seekTo(90_000)
        eventually("seek") { "Seek(00:01:30)" in renderer.calls }
        repeat(10) { player.setVolume(0.1f + it * 0.05f) }
        eventually("only what's needed reaches the speaker, the last value last") { renderer.volume == 55 }
        assertTrue(renderer.calls.count { it.startsWith("SetVolume") } < 10, "${renderer.calls.filter { it.startsWith("SetVolume") }}")
    }

    @Test
    fun should_editQueueWithoutTouchingRenderer_when_addingOrRemoving() = runBlocking<Unit> {
        connect(index = 0, positionMs = 0)
        val before = renderer.calls.size
        player.playNext(listOf(subsonicTrack(9), appleTrack(1)))
        player.addToQueue(listOf(subsonicTrack(10)))
        val s = player.state.value
        assertEquals(listOf("s1", "s9", "s10", "s2", "s3", "s4"), s.queue.map { it.id }, "Apple Music songs can't go to a speaker")
        assertTrue(s.isQueued(1) && s.isQueued(2))
        player.removeAt(3)
        player.clearQueued()
        assertEquals(listOf("s1", "s3", "s4"), player.state.value.queue.map { it.id })
        assertTrue(renderer.calls.drop(before).none { it.startsWith("SetAVTransportURI") })
    }

    @Test
    fun should_reportFailureAndRecover_when_rendererStopsAnswering() = runBlocking<Unit> {
        connect()
        renderer.failing += "GetTransportInfo"
        eventually("failed after three polls") { player.isFailed }
        assertFalse(player.state.value.isPlaying)
        assertEquals(true, synchronized(failures) { failures.lastOrNull() })
        renderer.failing.clear()
        player.resume()
        eventually("works again") { !player.isFailed && player.state.value.isPlaying }
        assertEquals(false, synchronized(failures) { failures.last() })
    }

    @Test
    fun should_stopFollowing_when_anotherAppTakesRenderer() = runBlocking<Unit> {
        connect()
        // Another controller loads its own stream.
        runBlocking { JdkDlnaClient().setUri(renderer.device(), DlnaDesktopPlayer.metadataFor(subsonicTrack(99))) }
        eventually("gives up") { player.isFailed }
        assertFalse(player.state.value.isPlaying)
    }

    @Test
    fun should_disableSeeking_when_rendererCannotSeek() = runBlocking<Unit> {
        renderer.seekFault = 710
        val failure = runCatching { connect(positionMs = 30_000) }.exceptionOrNull()
        assertTrue(failure != null, "a renderer that can't start where the song was fails the handoff")
        assertEquals(listOf(tracks[1].streamUrl), renderer.uris)
    }

    @Test
    fun should_confirmStop_when_disconnecting() = runBlocking<Unit> {
        connect()
        renderer.stopLagMs = 400
        player.disconnect(stopRemote = true)
        assertEquals("STOPPED", renderer.snapshot().state)
        assertEquals(null, player.renderer)
        assertEquals(null, player.state.value.playingOn)
    }

    @Test
    fun should_refuseHandback_when_stopNeverConfirmed() = runBlocking<Unit> {
        connect()
        renderer.ignoreStop = true
        val failure = runCatching { player.disconnect(stopRemote = true) }.exceptionOrNull()
        assertTrue(failure is com.gpo.yoin.shared.dlna.DlnaCommandException && failure.action == "ConfirmStop", "$failure")
        assertTrue(player.renderer != null, "still attached")
    }
}
