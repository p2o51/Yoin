package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.player.RemoteCommand
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * The handoff state machine (Android's DlnaHandoffCoordinator on the desktop): this computer ⇄ a renderer, through
 * the real JDK client and the in-process renderer, with the silent player as this computer's.
 */
class DlnaCastTest {
    private val kitchen = FakeDlnaRenderer(name = "Kitchen", udn = "uuid:kitchen")
    private val study = FakeDlnaRenderer(name = "Study", udn = "uuid:study")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var now = 1_000_000L
    private val tracks = (1..5).map { subsonicTrack(it) }
    private val local = FakeDesktopPlayer(
        DesktopPlaybackState(queue = tracks, index = 2, isPlaying = true, positionMs = 61_000, positionSampledAtMs = now, durationMs = 180_000, playMode = PlayMode.REPEAT_ALL),
        clock = { now },
    )
    private val cast = DlnaCast(
        scope,
        discovery = { listOf(kitchen.device(), study.device()) },
        clock = { now },
        pollMs = 100,
    )
    private val routing = RoutingDesktopPlayer(local, SpotifyConnectPlayer(scope), cast)

    @AfterTest
    fun tearDown() {
        scope.cancel()
        kitchen.close()
        study.close()
    }

    @Test
    fun should_listRenderersByName_when_discovering() = runBlocking<Unit> {
        assertFalse(cast.searched.value)
        cast.discover()
        assertEquals(listOf("Kitchen", "Study"), cast.devices.value.map { it.name })
        assertTrue(cast.searched.value)
        assertFalse(cast.discovering.value)
        assertNull(cast.error.value)
    }

    @Test
    fun should_sayDiscoveryFailed_when_searchThrows() = runBlocking<Unit> {
        val broken = DlnaCast(scope, discovery = { throw java.io.IOException("no network") })
        broken.discover()
        assertEquals(DlnaError.Discovery, broken.error.value)
        assertTrue(broken.devices.value.isEmpty())
    }

    @Test
    fun should_handQueueAndPlaceToRenderer_when_castingFromThisComputer() = runBlocking<Unit> {
        now += 4_000 // 4 s have played since the last sample: 65 s in.
        val result = cast.transferTo(kitchen.device(), local)
        assertTrue(result.isSuccess, "$result")
        assertTrue("pause" in local.calls, "this computer paused first")
        assertFalse(local.state.value.isPlaying)
        assertEquals(listOf(tracks[2].streamUrl), kitchen.uris)
        assertTrue("Seek(00:01:05)" in kitchen.calls, "${kitchen.calls}")
        assertEquals("PLAYING", kitchen.snapshot().state)
        assertEquals(DlnaPhase.CASTING, cast.phase.value)
        assertEquals("Kitchen", cast.connected.value?.name)
        // The app's player now is the renderer's: its queue, its place, its name.
        val s = routing.state.value
        assertTrue(routing.onDlna)
        assertEquals("Kitchen", s.playingOn)
        assertEquals(tracks.map { it.id }, s.queue.map { it.id })
        assertEquals(2, s.index)
        assertEquals(PlayMode.REPEAT_ALL, s.playMode)
        // The keys drive the renderer.
        routing.next()
        eventually("next on the renderer") { kitchen.uris.lastOrNull() == tracks[3].streamUrl }
        routing.pause()
        eventually("paused on the renderer") { kitchen.snapshot().state == "PAUSED_PLAYBACK" }
        assertFalse(local.calls.contains("next"), "this computer's player wasn't touched")
    }

    @Test
    fun should_comeBackWhereItWas_when_returningToThisComputer() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        routing.skipToIndex(4)
        eventually("on song 5") { kitchen.uris.lastOrNull() == tracks[4].streamUrl && routing.state.value.isPlaying }
        kitchen.stopLagMs = 300
        val result = cast.transferFrom(local)
        assertTrue(result.isSuccess, "$result")
        assertEquals("STOPPED", kitchen.snapshot().state, "the speaker stopped, confirmed, before this computer played")
        assertNull(cast.connected.value)
        assertEquals(DlnaPhase.LOCAL, cast.phase.value)
        assertFalse(routing.onDlna)
        val s = local.state.value
        assertEquals(tracks[4].id, s.current?.id)
        assertTrue(s.isPlaying)
        assertEquals(tracks.size, s.queue.size)
    }

    @Test
    fun should_comeBackPaused_when_rendererWasPaused() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        routing.pause()
        eventually("paused") { !routing.state.value.isPlaying && kitchen.snapshot().state == "PAUSED_PLAYBACK" }
        cast.transferFrom(local).getOrThrow()
        assertFalse(local.state.value.isPlaying)
        assertEquals(tracks[2].id, local.state.value.current?.id)
    }

    @Test
    fun should_refuseAndLeaveMusicAlone_when_nothingCastablePlays() = runBlocking<Unit> {
        val apple = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(appleTrack(1)), index = 0, isPlaying = true))
        val result = cast.transferTo(kitchen.device(), apple)
        assertTrue(result.isFailure)
        assertEquals(DlnaError.PlayFirst, cast.error.value)
        assertTrue(apple.state.value.isPlaying, "Apple Music kept playing here")
        assertTrue(kitchen.uris.isEmpty())
        assertEquals(DlnaPhase.LOCAL, cast.phase.value)
    }

    @Test
    fun should_leaveOutSongsItCantCast_when_queueIsMixed() = runBlocking<Unit> {
        val mixed = listOf(appleTrack(1), tracks[0], appleTrack(2), tracks[1])
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = mixed, index = 3, isPlaying = false, positionMs = 0))
        cast.transferTo(kitchen.device(), player).getOrThrow()
        val s = cast.player.state.value
        assertEquals(listOf("s1", "s2"), s.queue.map { it.id })
        assertEquals(1, s.index)
        assertFalse(s.isPlaying, "handed over paused")
        assertFalse("Play" in kitchen.calls)
    }

    @Test
    fun should_stopRendererAndCarryOnHere_when_rendererWontPlay() = runBlocking<Unit> {
        kitchen.failing += "Play"
        val result = cast.transferTo(kitchen.device(), local)
        assertTrue(result.isFailure)
        assertEquals(DlnaError.Playback, cast.error.value)
        assertEquals(DlnaPhase.LOCAL, cast.phase.value)
        assertNull(cast.connected.value)
        assertTrue("Stop" in kitchen.calls, "a Play whose reply was lost may have started it: stopped")
        assertTrue(local.state.value.isPlaying, "this computer carried on")
        assertEquals(listOf("pause", "resume"), local.calls.filter { it == "pause" || it == "resume" })
    }

    @Test
    fun should_stayConnectedAndSaySo_when_failedRendererWontConfirmStop() = runBlocking<Unit> {
        // The speaker started, but Play's reply was lost, and it won't stop.
        kitchen.failingAfter += "Play"
        kitchen.ignoreStop = true
        val result = cast.transferTo(kitchen.device(), local)
        assertTrue(result.isFailure)
        assertEquals(DlnaError.StopUnconfirmed, cast.error.value)
        assertEquals("Kitchen", cast.connected.value?.name, "it may still play: never two outputs at once")
        assertEquals(DlnaPhase.CASTING, cast.phase.value)
        assertFalse(local.state.value.isPlaying)
        // Once it stops, the way back works.
        kitchen.ignoreStop = false
        kitchen.failingAfter.clear()
        cast.transferFrom(local).getOrThrow()
        assertNull(cast.connected.value)
        assertTrue(local.state.value.current != null)
    }

    @Test
    fun should_keepCasting_when_stopIsntConfirmedOnTheWayBack() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        kitchen.ignoreStop = true
        val callsBefore = local.calls.size
        val result = cast.transferFrom(local)
        assertTrue(result.isFailure)
        assertEquals(DlnaError.StopUnconfirmed, cast.error.value)
        assertEquals(DlnaPhase.CASTING, cast.phase.value)
        assertTrue(routing.onDlna)
        assertTrue(local.calls.drop(callsBefore).none { it.startsWith("play") }, "this computer stays silent")
    }

    @Test
    fun should_moveBetweenRenderers_when_choosingAnother() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        routing.skipToIndex(3)
        eventually("song 4 in the kitchen") { kitchen.uris.lastOrNull() == tracks[3].streamUrl }
        cast.transferTo(study.device(), local).getOrThrow()
        assertEquals("STOPPED", kitchen.snapshot().state)
        assertEquals(listOf(tracks[3].streamUrl), study.uris, "the study carries on with the kitchen's song")
        assertEquals("Study", routing.state.value.playingOn)
        assertFalse(local.state.value.isPlaying)
    }

    @Test
    fun should_stopRendererFirst_when_appleMusicQueueStarts() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        routing.play(listOf(appleTrack(1), appleTrack(2)), 0, 0)
        eventually("this computer plays Apple Music") { local.state.value.current?.id == "am-1" }
        assertEquals("STOPPED", kitchen.snapshot().state)
        assertFalse(routing.onDlna)
        assertEquals("am-1", routing.state.value.current?.id)
    }

    @Test
    fun should_sendNewNavidromeQueueToRenderer_when_casting() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        val album = (6..8).map { subsonicTrack(it) }
        routing.play(album, 1, 0)
        eventually("the new album on the speaker") { kitchen.uris.lastOrNull() == album[1].streamUrl }
        assertEquals(album.map { it.id }, routing.state.value.queue.map { it.id })
        assertTrue(routing.onDlna)
        routing.addToQueue(listOf(subsonicTrack(9)))
        assertEquals(listOf("s6", "s7", "s9", "s8"), routing.state.value.queue.map { it.id })
        routing.setVolume(0.8f)
        eventually("the speaker's volume") { kitchen.volume == 80 }
    }

    @Test
    fun should_driveRendererNotThisComputer_when_mediaKeysArePressedWhileCasting() = runBlocking<Unit> {
        assertTrue(cast.transferTo(kitchen.device(), local).isSuccess)
        local.calls.clear()
        local.remote(RemoteCommand.TOGGLE)
        eventually("renderer paused") { kitchen.snapshot().state == "PAUSED_PLAYBACK" }
        assertFalse(local.state.value.isPlaying, "this computer stays quiet")
        local.remote(RemoteCommand.NEXT)
        eventually("renderer skipped") { kitchen.uris.lastOrNull() == tracks[3].streamUrl }
        assertTrue(local.calls.isEmpty(), "${local.calls}")
        // Back on this computer, the keys are its own again.
        assertTrue(cast.transferFrom(local).isSuccess)
        local.remote(RemoteCommand.PAUSE)
        assertTrue("pause" in local.calls)
    }

    @Test
    fun should_stopWithoutHandingBack_when_stopping() = runBlocking<Unit> {
        cast.transferTo(kitchen.device(), local).getOrThrow()
        val callsBefore = local.calls.size
        cast.stop().getOrThrow()
        assertEquals("STOPPED", kitchen.snapshot().state)
        assertNull(cast.connected.value)
        assertTrue(local.calls.drop(callsBefore).isEmpty())
    }
}
