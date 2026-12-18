package com.gpo.yoin.desktop.player

import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * YOI-80 W6 on a real libVLC (-Pyoin.vlcDir: the Windows CI job's bundled libVLC, or VLC.app's on a Mac; skipped
 * without): the gapless prototype plays two 3 s tones back to back into a recording output, and the gap the default
 * player leaves between songs is measured from libVLC's own play times. No sound card is used.
 */
class GaplessVlcRealTest {
    private fun tone(name: String): File {
        val f = Files.createTempFile("yoin-$name", ".flac").toFile().apply { deleteOnExit() }
        javaClass.getResourceAsStream("/selftest/$name.flac")!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }

    private fun vlcOrSkip(): LibVlcInstance {
        assumeTrue("no -Pyoin.vlcDir: skipped", !System.getProperty("yoin.vlcDir").isNullOrBlank())
        return assertNotNull(VlcLibrary.loadOrNull(), "libVLC didn't load from ${System.getProperty("yoin.vlcDir")}")
    }

    @Test
    fun theGaplessPrototypePlaysTwoSongsWithNothingBetween() {
        val vlc = vlcOrSkip()
        val out = RecordingOutput()
        val backend = GaplessVlcBackend(JnaPcmDeck(vlc, "a"), JnaPcmDeck(vlc, "b"), out, onRelease = { vlc.release() })
        val player = VlcDesktopPlayer(VlcPlayerNative(backend))
        val a = tone("tone-440-3s")
        val b = tone("tone-880-3s")
        try {
            fun track(id: String, f: File) = DesktopTrack(id, DesktopSource.SUBSONIC, id, "Yoin", durationMs = 3_000, streamUrl = f.absolutePath, suffix = "flac")
            player.play(listOf(track("a", a), track("b", b)), 0)
            val end = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < end) {
                val s = player.state.value
                if (s.index == 1 && !s.isPlaying && out.samples().size >= 2 * 66_150) break
                Thread.sleep(50)
            }
            val samples = out.samples()
            val format = assertNotNull(out.format)
            assertEquals(listOf(PcmFormat(22_050, 1)), out.opened, "one output for both songs")
            // Both tones in full (3 s each at 22 050 Hz), the second right after the first.
            assertEquals(2 * 66_150, samples.size, "samples written")
            val quiet = longestQuietRun(samples)
            println("gapless prototype: ${samples.size} samples (${format.msOf(samples.size.toLong())} ms) for 6 000 ms of songs, longest quiet run ${quiet.first} samples at ${quiet.second}")
            assertTrue(quiet.first <= 2, "a gap of ${quiet.first} samples at sample ${quiet.second}")
            assertEquals(null, player.state.value.error)
        } finally {
            player.release()
        }
    }

    /**
     * The default player's gap, measured: one libVLC player (as [JnaVlcBackend]) with its audio handed to callbacks
     * that keep libVLC's play times (pts, its clock in µs). At the end of a song the drain callback waits until its
     * last sample would have been heard (what a sound card's drain does), then, on libVLC's end event, the next song
     * is opened at once, as the engine does. The gap is the next song's first play time minus the last one's end.
     */
    @Test
    fun measuresTheGapTheDefaultPlayerLeavesBetweenSongs() {
        val vlc = vlcOrSkip()
        val dir = assertNotNull(VlcBundle.dir() ?: System.getProperty("yoin.vlcDir")?.let(::File))
        val libFile = listOf("libvlc.dll", "libvlc.dylib", "libvlc.so").map { File(dir, it) }.first { it.isFile }
        val clock = NativeLibrary.getInstance(libFile.absolutePath).getFunction("libvlc_clock")
        val lib = vlc.lib
        val player = assertNotNull(lib.libvlc_media_player_new(vlc.handle))
        val songs = listOf(tone("tone-440-3s"), tone("tone-880-3s"), tone("tone-440-3s"), tone("tone-880-3s"))
        val engine = Executors.newSingleThreadExecutor()
        val firstPts = LongArray(songs.size) { -1 }
        val endPts = LongArray(songs.size) { -1 }
        var song = 0
        var rate = 0
        val done = CountDownLatch(1)
        val setup = LibVlc.AudioSetupCallback { _, format, r, ch ->
            format!!.write(0, "S16N".toByteArray(), 0, 4)
            ch!!.setInt(0, 1)
            rate = r!!.getInt(0)
            0
        }
        val play = LibVlc.AudioPlayCallback { _, _, count, pts ->
            if (firstPts[song] < 0) firstPts[song] = pts
            endPts[song] = pts + count * 1_000_000L / rate
        }
        val drain = LibVlc.AudioDrainCallback {
            // A sound card drains: wait until the last sample is heard.
            while (clock.invokeLong(emptyArray()) < endPts[song]) Thread.sleep(1)
        }
        val ended = LibVlc.EventCallback { _, _ ->
            engine.execute {
                if (song + 1 >= songs.size) {
                    done.countDown()
                    return@execute
                }
                song++
                open(lib, vlc, player, songs[song])
            }
        }
        lib.libvlc_audio_set_callbacks(player, play, null, null, null, drain, null)
        lib.libvlc_audio_set_format_callbacks(player, setup, null)
        val em = assertNotNull(lib.libvlc_media_player_event_manager(player))
        lib.libvlc_event_attach(em, LibVlc.MediaPlayerEndReached, ended, null)
        try {
            engine.execute { open(lib, vlc, player, songs[0]) }
            assertTrue(done.await(40, TimeUnit.SECONDS), "the songs didn't play through")
            val gaps = (1 until songs.size).map { (firstPts[it] - endPts[it - 1]) / 1_000 }
            println("default player (libVLC ${vlc.version}): gaps between songs ${gaps.joinToString()} ms")
            assertTrue(gaps.all { it > 0 }, "$gaps")
        } finally {
            lib.libvlc_event_detach(em, LibVlc.MediaPlayerEndReached, ended, null)
            lib.libvlc_media_player_stop(player)
            lib.libvlc_media_player_release(player)
            engine.shutdown()
            vlc.release()
        }
        // Keep the callbacks reachable until libVLC is done with them.
        listOf(setup, play, drain, ended).forEach { assertNotNull(it) }
    }

    private fun open(lib: LibVlc, vlc: LibVlcInstance, player: Pointer, file: File) {
        val media = lib.libvlc_media_new_path(vlc.handle, file.absolutePath)!!
        lib.libvlc_media_player_set_media(player, media)
        lib.libvlc_media_release(media)
        lib.libvlc_media_player_play(player)
    }

    /** The longest run of near-silent samples (|s| ≤ 50) between the first and last loud one, and where it starts. */
    private fun longestQuietRun(samples: List<Int>): Pair<Int, Int> {
        val first = samples.indexOfFirst { kotlin.math.abs(it) > 50 }
        val last = samples.indexOfLast { kotlin.math.abs(it) > 50 }
        var run = 0
        var best = 0 to 0
        for (i in first..last) {
            run = if (kotlin.math.abs(samples[i]) <= 50) run + 1 else 0
            if (run > best.first) best = run to i - run + 1
        }
        return best
    }
}
