package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.app.CrashLog
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * Headless check of the Windows (libVLC) player inside the installed app, for testing without a screen or a
 * Navidrome account (Leon's SurfacePro, 12-14):
 *
 *     Yoin.exe --selftest            libVLC's silent audio output
 *     Yoin.exe --selftest --audible  the real speakers, at 20 % volume
 *
 * Plays three bundled 3 s tones (FLAC 440 Hz, Opus 660 Hz, FLAC 880 Hz) through [VlcDesktopPlayer] and checks play,
 * pause / resume, seek, next, previous, jumping to a song, shuffle, repeat one, repeat all and the end of the queue.
 * Each check is one PASS / FAIL line in `selftest.txt` beside yoin.log (%LOCALAPPDATA%\Yoin\Logs) and in yoin.log;
 * the process exits 0 when every check passed, 1 otherwise. It doesn't open a window or touch the app's data, and
 * runs beside an open Yoin.
 */
object VlcSelfTest {
    private const val TIMEOUT_MS = 15_000L

    fun wanted(args: Array<String>): Boolean = args.any { it.equals("--selftest", ignoreCase = true) }

    /** Runs the checks and returns the exit code. */
    fun run(args: Array<String>): Int {
        val audible = args.any { it.equals("--audible", ignoreCase = true) }
        val report = Report(CrashLog.defaultDir().resolve("selftest.txt"))
        report.line("Yoin player self test: ${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, " +
            "Java ${System.getProperty("java.runtime.version")}, audio ${if (audible) "speakers (20 %)" else "silent (adummy)"}")
        val dir = Files.createTempDirectory("yoin-selftest")
        var player: VlcDesktopPlayer? = null
        try {
            val tracks = listOf(
                "tone-440-3s.flac" to "flac",
                "tone-660-3s.opus" to "opus",
                "tone-880-3s.flac" to "flac",
            ).mapIndexed { i, (name, suffix) ->
                val file = dir.resolve(name).toFile()
                val input = javaClass.getResourceAsStream("/selftest/$name") ?: error("bundled test audio /selftest/$name missing")
                input.use { inp -> file.outputStream().use { inp.copyTo(it) } }
                DesktopTrack("selftest-$i", DesktopSource.SUBSONIC, name.substringBeforeLast('.'), "Yoin self test",
                    durationMs = 3_000, streamUrl = file.absolutePath, suffix = suffix)
            }

            val started = System.nanoTime()
            val vlc = VlcLibrary.loadOrNull(if (audible) emptyList() else listOf("--aout=adummy"))
            val loadMs = (System.nanoTime() - started) / 1_000_000
            if (vlc == null) {
                report.check("libVLC loads", false, "not loaded (see yoin.log)")
                return report.finish()
            }
            report.check("libVLC loads", true, "${vlc.version}, $loadMs ms")
            val p = VlcDesktopPlayer(VlcPlayerNative(JnaVlcBackend(vlc))).also { player = it }
            p.setVolume(if (audible) 0.2f else 1f)
            p.setPlayMode(PlayMode.REPEAT_OFF)
            val ids = tracks.map { it.id }

            p.play(tracks, 0)
            report.check("play FLAC", p.waitFor { it.isPlaying && it.current?.id == ids[0] && it.positionMs > 500 }, p.describe())
            report.check("FLAC length ≈ 3 s", p.state.value.durationMs?.let { it in 2_800..3_200 } == true, "durationMs=${p.state.value.durationMs}")

            p.pause()
            report.check("pause", p.waitFor { !it.isPlaying }, p.describe())
            p.resume()
            report.check("resume", p.waitFor { it.isPlaying }, p.describe())

            p.seekTo(1_500)
            report.check("seek to 1.5 s", p.waitFor { it.isPlaying && it.positionMs in 1_400..2_900 }, p.describe())

            p.next()
            report.check("next → Opus plays", p.waitFor { it.isPlaying && it.current?.id == ids[1] && it.positionMs > 300 }, p.describe())
            report.check("Opus length ≈ 3 s", p.state.value.durationMs?.let { it in 2_800..3_200 } == true, "durationMs=${p.state.value.durationMs}")

            p.previous()
            report.check("previous → back to the first song", p.waitFor { it.isPlaying && it.current?.id == ids[0] }, p.describe())

            p.skipToIndex(2)
            report.check("jump to the third song", p.waitFor { it.isPlaying && it.current?.id == ids[2] && it.positionMs > 300 }, p.describe())

            p.setPlayMode(PlayMode.SHUFFLE)
            report.check(
                "shuffle keeps the playing song first",
                p.waitFor { it.playMode == PlayMode.SHUFFLE && it.index == 0 && it.current?.id == ids[2] && it.queue.map { t -> t.id }.toSet() == ids.toSet() },
                p.describe(),
            )
            p.setPlayMode(PlayMode.REPEAT_ALL)
            report.check(
                "shuffle off restores the order",
                p.waitFor { it.queue.map { t -> t.id } == ids && it.current?.id == ids[2] },
                p.describe(),
            )

            p.setPlayMode(PlayMode.REPEAT_ONE)
            val serial = p.state.value.playSerial
            p.seekTo(2_600)
            report.check(
                "repeat one plays the same song again",
                p.waitFor { it.isPlaying && it.current?.id == ids[2] && it.playSerial > serial && it.positionMs < 2_000 },
                p.describe(),
            )

            p.setPlayMode(PlayMode.REPEAT_ALL)
            p.skipToIndex(2)
            p.waitFor { it.isPlaying && it.current?.id == ids[2] && it.positionMs > 200 }
            p.seekTo(2_600)
            report.check("repeat all goes from the last song to the first", p.waitFor { it.isPlaying && it.current?.id == ids[0] }, p.describe())

            p.setPlayMode(PlayMode.REPEAT_OFF)
            p.skipToIndex(2)
            p.waitFor { it.isPlaying && it.current?.id == ids[2] && it.positionMs > 200 }
            p.seekTo(2_600)
            report.check("repeat off stops after the last song", p.waitFor { !it.isPlaying && it.current?.id == ids[2] }, p.describe())

            report.check("no player error", p.state.value.error == null && !p.state.value.reconnecting, p.describe())
        } catch (e: Throwable) {
            report.check("self test ran to the end", false, e.toString())
        } finally {
            runCatching { player?.release() }
            dir.toFile().deleteRecursively()
        }
        return report.finish()
    }

    private fun VlcDesktopPlayer.waitFor(ok: (DesktopPlaybackState) -> Boolean): Boolean {
        val end = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < end) {
            if (ok(state.value)) return true
            Thread.sleep(50)
        }
        return false
    }

    private fun VlcDesktopPlayer.describe(): String = state.value.let {
        "#${it.index} ${it.current?.title} playing=${it.isPlaying} pos=${it.positionMs} dur=${it.durationMs} mode=${it.playMode} " +
            "order=${it.queue.joinToString(",") { t -> t.id.removePrefix("selftest-") }} error=${it.error}"
    }

    private class Report(private val file: Path) {
        private val lines = mutableListOf<String>()
        private var failed = 0
        private var passed = 0

        fun line(s: String) {
            lines += s
            System.err.println("[selftest] $s")
            CrashLog.info("selftest", s)
        }

        fun check(name: String, ok: Boolean, detail: String) {
            if (ok) passed++ else failed++
            line("${if (ok) "PASS" else "FAIL"}  $name  ($detail)")
        }

        fun finish(): Int {
            line(if (failed == 0) "ALL PASSED ($passed checks)" else "$failed FAILED, $passed passed")
            runCatching {
                Files.createDirectories(file.parent)
                File(file.toString()).writeText(lines.joinToString(System.lineSeparator()) + System.lineSeparator())
            }.onFailure { System.err.println("[selftest] couldn't write $file: $it") }
            return if (failed == 0) 0 else 1
        }
    }
}
