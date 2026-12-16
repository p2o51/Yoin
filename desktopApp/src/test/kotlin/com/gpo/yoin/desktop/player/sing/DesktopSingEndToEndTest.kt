package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.offline.JdkAudioFetcher
import com.gpo.yoin.shared.sing.SingCache
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue

/**
 * Opt-in, a Mac only: `-Pyoin.singE2E=<audio file> -Pyoin.macPlayerLib=<libYoinMacPlayer.dylib>`. Sing as the app runs it
 * — the bundled model checked, unpacked and compiled by Core ML, the file decoded by AVAssetReader, :shared's separator
 * with Core ML for each chunk, the vocal track bound to the tap — on a real file, from a minute in while "playing", then
 * the same song again (a cache hit). Prints the ready time and the real-time factor.
 */
class DesktopSingEndToEndTest {
    @Test
    fun separatesARealFileFasterThanItPlays() = runBlocking<Unit> {
        val song = System.getProperty("yoin.singE2E")?.let(::File)
        assumeTrue("yoin.singE2E not set", song?.isFile == true)
        val native = JnaSingNative.loadOrNull()
        assumeTrue("libYoinMacPlayer not loaded (-Pyoin.macPlayerLib)", native != null)
        native!!
        val root = Files.createTempDirectory("sing-e2e").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val model = MacSeparationModel(native, MacSeparationModel.bundledZip(), File(root, "model"))
            val cache = SingCache(File(root, "vocal"), suffix = SingVocalTrack.SUFFIX)
            val engine = DesktopSingEngine(
                native, model::ensure, model.modelId, cache, File(root, "work"), FetchingSingSongFiles(JdkAudioFetcher()), scope,
                log = { println("[Sing e2e] $it") },
            )
            val item = song!!.toURI().toASCIIString()

            /** Sing [key] from [fromMs] (playing); returns the timings once the whole song is separated. */
            suspend fun sing(key: String, fromMs: Long): DesktopSingEngine.Timings {
                engine.cancel()
                engine.start(SingRequest(key, item, song.extension, positionMs = fromMs, playing = true))
                withTimeout(300_000) {
                    while (engine.timings.doneMs < 0) {
                        (engine.status.value?.second as? SingStatus.Failed)?.let { error("Sing failed: $it") }
                        delay(20)
                    }
                }
                return engine.timings
            }

            fun report(label: String, t: DesktopSingEngine.Timings) = println(
                "[Sing e2e] $label: ${"%.1f".format(t.seconds)} s song, ready ${t.readyMs} ms after the request, whole song in " +
                    "${t.doneMs} ms over ${t.chunks} chunks (${"%.0f".format(engine.chunkMs ?: 0.0)} ms/chunk) = " +
                    "${"%.1f".format(t.seconds * 1000.0 / t.doneMs)}× real time",
            )

            // The very first Sing: the model is checked, unpacked, compiled and warmed up on the way.
            val cold = sing("cold", 60_000)
            report("first Sing ever (model compile + warm-up ${model.warmupMs} ms included), from 60 s", cold)
            // The next song of the session: the model is in hand.
            val warm = sing("warm", 30_000)
            report("next song, from 30 s", warm)
            assertTrue(warm.readyMs in 0..3_000, "ready within 3 s (${warm.readyMs} ms)")
            assertTrue(warm.seconds * 1000.0 / warm.doneMs > 1.0, "faster than the song")

            val again = System.nanoTime()
            engine.cancel()
            engine.start(SingRequest("warm", item, song.extension, positionMs = 0, playing = true))
            withTimeout(10_000) { while (engine.status.value?.second != SingStatus.Ready) delay(5) }
            println("[Sing e2e] the same song again (cache hit): ready in ${(System.nanoTime() - again) / 1_000_000} ms")
        } finally {
            scope.cancel()
            root.deleteRecursively()
        }
    }
}
