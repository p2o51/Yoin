package com.gpo.yoin.desktop.player

import java.io.File
import java.nio.file.Files
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * [VlcDesktopPlayer] on a real libVLC: plays a 3 s FLAC (a 440 Hz tone, test resources) from its path, seeks, and runs
 * off the end. Runs only with a libVLC folder given (-Pyoin.vlcDir=<dir with libvlc and plugins/>: the Windows CI job
 * passes the one fetchVlc unpacked for the MSI); skipped otherwise. Plays to libVLC's silent audio output.
 */
class VlcSmokeTest {
    @Test
    fun playsAFlacThroughLibVlc() {
        assumeTrue("no -Pyoin.vlcDir: skipped", !System.getProperty("yoin.vlcDir").isNullOrBlank())
        val flac = Files.createTempFile("yoin-tone", ".flac").toFile().apply { deleteOnExit() }
        javaClass.getResourceAsStream("/audio/tone-3s.flac")!!.use { input -> flac.outputStream().use { input.copyTo(it) } }
        val factory = assertNotNull(VlcLibrary.factoryOrNull(listOf("--aout=adummy")), "libVLC didn't load from ${System.getProperty("yoin.vlcDir")}")
        val player = VlcDesktopPlayer(VlcPlayerNative(VlcjBackend(factory)))
        try {
            val track = DesktopTrack("tone", DesktopSource.SUBSONIC, "Tone", "Yoin", durationMs = 3_000, streamUrl = flac.absolutePath, suffix = "flac")
            player.play(listOf(track, track.copy(id = "tone2")), 0)
            player.waitFor("playing past 0.5 s") { it.isPlaying && it.index == 0 && it.positionMs > 500 }
            assertEquals(3_000L, player.state.value.durationMs?.let { (it + 50) / 100 * 100 }, "libVLC's length of the file")
            player.pause()
            player.waitFor("paused") { !it.isPlaying }
            player.resume()
            player.seekTo(2_500)
            player.waitFor("the second song after the first ended") { it.index == 1 && it.isPlaying }
            player.seekTo(2_800)
            player.waitFor("the end of the queue") { !it.isPlaying && it.index == 1 }
            assertFalse(player.state.value.reconnecting)
            assertEquals(null, player.state.value.error)
        } finally {
            player.release()
        }
    }

    private fun VlcDesktopPlayer.waitFor(what: String, timeoutMs: Long = 15_000, ok: (DesktopPlaybackState) -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (ok(state.value)) return
            Thread.sleep(50)
        }
        throw AssertionError("timed out waiting for $what: ${state.value.copy(queue = emptyList())}")
    }

    /** `Yoin.exe --selftest` (VlcSelfTest) passes every check on the same libVLC, with its report where it says. */
    @Test
    fun theHeadlessSelfTestPasses() {
        assumeTrue("no -Pyoin.vlcDir: skipped", !System.getProperty("yoin.vlcDir").isNullOrBlank())
        val logDir = Files.createTempDirectory("yoin-selftest-log").toFile()
        val old = System.getProperty("yoin.desktop.logDir")
        try {
            System.setProperty("yoin.desktop.logDir", logDir.absolutePath)
            val code = VlcSelfTest.run(arrayOf("--selftest"))
            val report = File(logDir, "selftest.txt").readText()
            println(report)
            assertEquals(0, code, report)
            assertTrue(report.contains("ALL PASSED"), report)
        } finally {
            if (old == null) System.clearProperty("yoin.desktop.logDir") else System.setProperty("yoin.desktop.logDir", old)
            logDir.deleteRecursively()
        }
    }

    @Test
    fun theBundledFolderIsFoundByItsLibrary() {
        val dir = Files.createTempDirectory("vlc").toFile()
        val old = System.getProperty("yoin.vlcDir")
        try {
            System.setProperty("yoin.vlcDir", dir.absolutePath)
            assertEquals(null, VlcBundle.dir(), "an empty folder isn't libVLC")
            File(dir, "libvlc.dll").writeText("")
            assertEquals(dir, VlcBundle.dir())
            assertTrue(true)
        } finally {
            if (old == null) System.clearProperty("yoin.vlcDir") else System.setProperty("yoin.vlcDir", old)
            dir.deleteRecursively()
        }
    }
}
