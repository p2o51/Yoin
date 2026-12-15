package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.DesktopOs
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Assume

/**
 * Now Playing and media keys for the libVLC player: [VlcPlayerNative] hands Now Playing to [SystemMediaControls] and
 * turns its buttons into [MacPlayerEvent.Remote]; nothing off Windows; the WinRT pieces of [WindowsMediaControls]
 * that don't need Windows (IIDs, button mapping, cover URIs). On a Windows desktop (CI) the real SMTC is driven too.
 */
class SystemMediaControlsTest {
    private class FakeControls : SystemMediaControls {
        val calls = CopyOnWriteArrayList<String>()
        var buttons: ((RemoteCommand, Long) -> Unit)? = null

        override fun setListener(listener: ((RemoteCommand, Long) -> Unit)?) {
            buttons = listener
            calls += "listener(${listener != null})"
        }
        override fun setEnabled(enabled: Boolean) { calls += "enabled($enabled)" }
        override fun show(info: NowPlayingInfo) { calls += "show(${info.title},${info.artist},${info.playing})" }
        override fun update(positionMs: Long, durationMs: Long?, playing: Boolean) { calls += "update($playing)" }
        override fun clear() { calls += "clear" }
    }

    @Suppress("FunctionName")
    interface Keys : com.sun.jna.Library {
        fun keybd_event(vk: Byte, scan: Byte, flags: Int, extraInfo: com.sun.jna.Pointer?)
    }

    private val info = NowPlayingInfo("Song", "Artist", "Album", "https://example.com/c.jpg", 180_000, 0, true)

    @Test
    fun should_doNothing_when_notOnWindows() {
        Assume.assumeFalse(DesktopOs.isWindows)
        assertSame(NoSystemMediaControls, SystemMediaControls.forThisOs)
        // Every call is a no-op.
        with(SystemMediaControls.forThisOs) {
            setListener { _, _ -> error("no buttons off Windows") }
            setEnabled(true)
            show(info)
            update(1_000, 180_000, false)
            clear()
        }
    }

    @Test
    fun should_forwardNowPlayingAndTurnButtonsIntoRemoteEvents_when_vlcPlays() {
        val controls = FakeControls()
        val thread = ManualVlcThread()
        val native = VlcPlayerNative(FakeVlcBackend(), thread, mediaControls = controls)
        val events = mutableListOf<MacPlayerEvent>()
        native.setListener { events += it }
        native.setRemoteCommandsEnabled(true)
        native.setNowPlaying(info)
        native.updateNowPlaying(5_000, 180_000, false)
        assertEquals(listOf("listener(true)", "enabled(true)", "show(Song,Artist,true)", "update(false)"), controls.calls.toList())
        // The flyout's buttons arrive on WinRT's threads; the player gets them on its own.
        controls.buttons!!(RemoteCommand.NEXT, 0)
        controls.buttons!!(RemoteCommand.PAUSE, 0)
        // A seek on the flyout's bar carries its position.
        controls.buttons!!(RemoteCommand.SEEK, 42_000)
        assertTrue(events.isEmpty())
        thread.drain()
        assertEquals(
            listOf<MacPlayerEvent>(
                MacPlayerEvent.Remote(RemoteCommand.NEXT, 0),
                MacPlayerEvent.Remote(RemoteCommand.PAUSE, 0),
                MacPlayerEvent.Remote(RemoteCommand.SEEK, 42_000),
            ),
            events,
        )
        native.clearNowPlaying()
        native.release()
        thread.drain()
        assertTrue(controls.calls.containsAll(listOf("clear", "listener(false)")))
    }

    @Test
    fun should_seekTheMacDesktopPlayerCore_when_theFlyoutsBarIsDragged() {
        // The whole way from the flyout to the player: SMTC's seek → VlcPlayerNative → MacDesktopPlayer.seekTo.
        val controls = FakeControls()
        val thread = ManualVlcThread()
        val backend = FakeVlcBackend()
        val player = VlcDesktopPlayer(VlcPlayerNative(backend, thread, mediaControls = controls)) { _, _ -> Cancellable {} }
        val track = DesktopTrack("t1", DesktopSource.SUBSONIC, "Song", "Artist", durationMs = 180_000, streamUrl = "http://nd/rest/stream.view?id=t1")
        player.play(listOf(track), 0)
        thread.drain()
        backend.fire(VlcBackend.Event.PLAYING)
        backend.time = 5_000
        backend.length = 180_000
        thread.drain()
        thread.tick()
        controls.calls.clear()
        controls.buttons!!(RemoteCommand.SEEK, 61_000)
        thread.drain()
        assertEquals("seek(61000)", backend.calls.last())
        // The seek reaches Windows' timeline the way any seek does: the player hands over the new position.
        assertTrue(controls.calls.any { it.startsWith("update(") }, "${controls.calls}")
        player.release()
        thread.drain()
    }

    @Test
    fun should_runTheTimelineFromTheLastPosition_when_playing() {
        // Start 0, end the length, seekable 0…length; while playing the position runs on from the last report.
        assertEquals(
            WindowsMediaControls.Timeline(0, 180_000, 12_500, 0, 180_000),
            WindowsMediaControls.timelineAt(positionMs = 10_000, durationMs = 180_000, sampledAtMs = 1_000, playing = true, nowMs = 3_500),
        )
        // Paused: it stays where it was.
        assertEquals(10_000, WindowsMediaControls.timelineAt(10_000, 180_000, 1_000, playing = false, nowMs = 60_000).positionMs)
        // Never past the end, never before the start (a clock going backwards).
        assertEquals(180_000, WindowsMediaControls.timelineAt(179_000, 180_000, 0, playing = true, nowMs = 5_000).positionMs)
        assertEquals(0, WindowsMediaControls.timelineAt(-50, 180_000, 0, playing = false, nowMs = 0).positionMs)
        assertEquals(10_000, WindowsMediaControls.timelineAt(10_000, 180_000, 5_000, playing = true, nowMs = 4_000).positionMs)
        // Unknown length (still opening, a live stream): no bar.
        assertEquals(WindowsMediaControls.Timeline.NONE, WindowsMediaControls.timelineAt(10_000, null, 0, true, 1_000))
        assertEquals(WindowsMediaControls.Timeline.NONE, WindowsMediaControls.timelineAt(10_000, 0, 0, true, 1_000))
    }

    @Test
    fun should_convertBetweenMillisecondsAndTimeSpanTicks() {
        assertEquals(1_800_000_000L, WindowsMediaControls.ticks(180_000))
        assertEquals(61_000, WindowsMediaControls.seekTargetMs(610_009_999))
        assertEquals(0, WindowsMediaControls.seekTargetMs(-1))
        // Refreshed every 1–5 s while playing, not more often.
        assertTrue(WindowsMediaControls.TIMELINE_REFRESH_MS in 1_000..5_000)
    }

    @Test
    fun should_mapSmtcButtons_when_pressed() {
        assertEquals(RemoteCommand.PLAY, WindowsMediaControls.commandFor(WindowsMediaControls.BUTTON_PLAY))
        assertEquals(RemoteCommand.PAUSE, WindowsMediaControls.commandFor(WindowsMediaControls.BUTTON_PAUSE))
        assertEquals(RemoteCommand.PAUSE, WindowsMediaControls.commandFor(WindowsMediaControls.BUTTON_STOP))
        assertEquals(RemoteCommand.NEXT, WindowsMediaControls.commandFor(WindowsMediaControls.BUTTON_NEXT))
        assertEquals(RemoteCommand.PREVIOUS, WindowsMediaControls.commandFor(WindowsMediaControls.BUTTON_PREVIOUS))
        assertNull(WindowsMediaControls.commandFor(3)) // Record
        assertNull(WindowsMediaControls.commandFor(4)) // FastForward
    }

    @Test
    fun should_giveWindowsAFetchableCoverUri_when_showingASong() {
        assertEquals("https://x/c.jpg", WindowsMediaControls.artworkUri("https://x/c.jpg"))
        assertEquals("http://nas:4533/rest/getCoverArt?id=1&u=a", WindowsMediaControls.artworkUri("http://nas:4533/rest/getCoverArt?id=1&u=a"))
        assertEquals("https://is1.example/600x600bb.jpg", WindowsMediaControls.artworkUri("https://is1.example/{w}x{h}bb.jpg"))
        assertNull(WindowsMediaControls.artworkUri(null))
        assertNull(WindowsMediaControls.artworkUri(" "))
        assertNull(WindowsMediaControls.artworkUri("relative/cover.jpg"))
        val abs = java.io.File(System.getProperty("java.io.tmpdir"), "cover.jpg").absolutePath
        assertTrue(WindowsMediaControls.artworkUri(abs)!!.startsWith("file:"))
    }

    @Test
    fun should_layOutGuidsAndDeriveParameterizedIids_asWindowsDoes() {
        // IUnknown: Data1–3 little-endian, Data4 as written.
        assertContentEquals(
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0xC0.toByte(), 0, 0, 0, 0, 0, 0, 0x46),
            WinRt.guidBytes(UUID.fromString(WindowsMediaControls.IID_IUNKNOWN)),
        )
        assertContentEquals(
            byteArrayOf(0x2d, 0x47, 0xb0.toByte(), 0xdd.toByte(), 0x11, 0xc9.toByte(), 0x1f, 0x4a, 0x86.toByte(), 0xd9.toByte(), 0xdc.toByte(), 0x3d, 0x71, 0xa9.toByte(), 0x5f, 0x5a),
            WinRt.guidBytes(UUID.fromString(WindowsMediaControls.IID_SMTC_INTEROP)),
        )
        // The position handler's IID is derived the same way as the button handler's (both TypedEventHandler).
        assertTrue(WindowsMediaControls.POSITION_HANDLER_SIGNATURE.contains(WindowsMediaControls.IID_POSITION_CHANGE_REQUESTED_ARGS))
        // Known IIDs from the Windows SDK: IIterable<HSTRING>, IVector<HSTRING>.
        assertEquals(
            UUID.fromString("e2fcc7c1-3bfc-5a0b-b2b0-72e769d1cb7e"),
            WinRt.parameterizedIid("pinterface({faa585ea-6214-4217-afda-7f46de5869b3};string)"),
        )
        assertEquals(
            UUID.fromString("98b9acc1-4b56-532e-ac73-03d5291cca90"),
            WinRt.parameterizedIid("pinterface({913337e9-11a1-4345-a3a2-4e7f956e222d};string)"),
        )
    }

    /** Windows' media sessions read from outside (scripts/windows/smtc-sessions.ps1); null when they can't be read. */
    private fun smtcSessions(seekMs: Long = -1, title: String = ""): List<kotlinx.serialization.json.JsonObject>? = runCatching {
        val script = java.io.File("../scripts/windows/smtc-sessions.ps1").absoluteFile
        val command = listOf("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.path) +
            if (seekMs >= 0) listOf("-SeekMs", seekMs.toString(), "-Title", title) else emptyList()
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        process.waitFor(60, TimeUnit.SECONDS)
        val json = out.lines().lastOrNull { it.trim().startsWith("[") } ?: error("no sessions: $out")
        kotlinx.serialization.json.Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }
    }.onFailure { println("SMTC sessions not read: $it") }.getOrNull()

    /** The real System Media Transport Controls on a Windows desktop (the CI runner): the song reaches Windows. */
    @Test
    fun should_showTheSongInWindowsMediaControls_when_onAWindowsDesktop() {
        Assume.assumeTrue(DesktopOs.isWindows && !java.awt.GraphicsEnvironment.isHeadless())
        val frame = javax.swing.JFrame("Yoin SMTC test").apply {
            setSize(320, 200)
            isVisible = true
        }
        try {
            val controls = WindowsMediaControls()
            val pressed = CopyOnWriteArrayList<RemoteCommand>()
            val seeks = CopyOnWriteArrayList<Long>()
            controls.setListener { command, positionMs ->
                pressed += command
                if (command == RemoteCommand.SEEK) seeks += positionMs
            }
            controls.attach(frame)
            controls.setEnabled(true)
            controls.show(info.copy(title = "Yoin SMTC test", artist = "Yoin CI"))
            controls.flush()
            assertTrue(controls.attached, "SMTC opened for the window")
            val state = controls.describe()
            println("SMTC: $state")
            assertEquals("enabled=true status=${WindowsMediaControls.STATUS_PLAYING} title=Yoin SMTC test artist=Yoin CI", state)
            // The timeline: the song's length, the position, the whole song seekable.
            assertEquals(WindowsMediaControls.Timeline(0, 180_000, 0, 0, 180_000), controls.shownTimeline?.copy(positionMs = 0))
            // What Windows itself holds (GlobalSystemMediaTransportControlsSessionManager, as the flyout reads it), and
            // a seek from there, as dragging the flyout's bar. Reported only: the runner may not list sessions.
            val sessions = smtcSessions(seekMs = 61_000, title = "Yoin SMTC test")
            println("SMTC sessions: $sessions")
            val ours = sessions?.firstOrNull { it["title"]?.jsonPrimitive?.content == "Yoin SMTC test" }
            if (ours != null) {
                assertEquals(180_000, ours["endMs"]?.jsonPrimitive?.long, "Windows got the song's length")
                val until = System.currentTimeMillis() + 3_000
                while (seeks.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
                println("SMTC: seek from Windows → $seeks")
                assertEquals(listOf(61_000L), seeks.toList(), "a seek asked through Windows reaches the player")
            }
            controls.update(1_000, 180_000, false)
            controls.flush()
            assertTrue(controls.describe()!!.contains("status=${WindowsMediaControls.STATUS_PAUSED}"))
            assertEquals(WindowsMediaControls.Timeline(0, 180_000, 1_000, 0, 180_000), controls.shownTimeline)
            // A hardware media key goes to the current SMTC session; not asserted (the runner's session may route it
            // elsewhere), only reported.
            pressed.clear()
            val user32 = com.sun.jna.Native.load("user32", Keys::class.java)
            val vkPlayPause: Byte = 0xB3.toByte()
            user32.keybd_event(vkPlayPause, 0, 0, null)
            user32.keybd_event(vkPlayPause, 0, 2, null)
            val until = System.currentTimeMillis() + 3_000
            while (pressed.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
            println("SMTC: media key Play/Pause → ${pressed.toList()}")
            controls.clear()
            controls.flush()
            assertTrue(controls.describe()!!.startsWith("enabled=false status=${WindowsMediaControls.STATUS_CLOSED}"))
            assertEquals(WindowsMediaControls.Timeline.NONE, controls.shownTimeline)
        } finally {
            frame.dispose()
        }
    }
}
