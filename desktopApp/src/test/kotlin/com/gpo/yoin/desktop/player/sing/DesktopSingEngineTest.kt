package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.sing.SingCache
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class DesktopSingEngineTest {
    private val root: File = Files.createTempDirectory("sing-engine").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val songs = mapOf("a.flac" to FakeSong(seconds = 30.0), "b.mp3" to FakeSong(seconds = 20.0))
    private val native = FakeSingNative(songs)
    private val cache = SingCache(File(root, "vocal"), suffix = SingVocalTrack.SUFFIX)
    /** The fake decoder finds a song by the file's name: a.flac / b.mp3. */
    private val files = SingSongFiles { request, _ ->
        File(root, if (request.key == "b") "b.mp3" else "a.flac").also { if (!it.exists()) it.writeText("x") }
    }
    private val engine = DesktopSingEngine(native, { native.openModel(root, root) }, "model1", cache, File(root, "work"), files, scope, log = {})

    @AfterTest
    fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun request(key: String, positionMs: Long = 0, playing: Boolean = false) =
        SingRequest(key, item = "http://nd/rest/stream?id=$key&t=secret", suffix = if (key == "b") "mp3" else "flac", positionMs = positionMs, playing = playing)

    private suspend fun awaitDone() = withTimeout(120_000) {
        while (engine.timings.doneMs < 0) kotlinx.coroutines.delay(20)
    }

    @Test
    fun separatesTheWholeSongReadyFirstThenKeepsIt() = runBlocking<Unit> {
        engine.start(request("a", positionMs = 12_000))
        withTimeout(60_000) { engine.status.first { it?.second == SingStatus.Ready } }
        awaitDone()
        val t = engine.timings
        assertTrue(t.readyMs in 0..t.doneMs, "Ready (${t.readyMs} ms) before the whole song (${t.doneMs} ms)")
        val bind = native.binds.single()
        assertEquals("http://nd/rest/stream?id=a&t=secret", bind.second, "the tap is bound to the item the engine plays")
        assertEquals(songs.getValue("a.flac").frames, bind.third)
        assertEquals(bind.third, native.markedFrames(bind.first), "every frame passed to the tap")
        // Seekable (flac): decoded from a few seconds before the listener first.
        assertEquals(6_000L, native.opens.first().second)
        assertTrue(cache.fileFor(SingCache.keyFor("a", "model1")).isFile, "the finished track is kept")
        assertTrue(cache.dir.listFiles().orEmpty().none { it.name.endsWith(SingCache.PARTIAL_SUFFIX) })

        // Asked again: a cache hit, Ready at once, nothing decoded.
        engine.cancel()
        val opens = native.opens.size
        engine.start(request("a"))
        withTimeout(5_000) { engine.status.first { it?.second == SingStatus.Ready } }
        assertEquals(opens, native.opens.size)
        assertEquals(2, native.binds.size)
        assertEquals(bind.third, native.markedFrames(native.binds.last().first))
    }

    @Test
    fun aLossyFileDecodesFromTheStart() = runBlocking<Unit> {
        engine.start(request("b", positionMs = 8_000, playing = true))
        awaitDone()
        assertEquals(0L, native.opens.first().second)
        assertEquals(1, native.opens.size, "one pass")
        assertIs<SingStatus.Ready>(engine.status.value?.second)
    }

    @Test
    fun anotherSongCancelsTheFirstAndItsPartIsKept() = runBlocking<Unit> {
        engine.start(request("a"))
        withTimeout(60_000) { while (native.binds.isEmpty()) kotlinx.coroutines.delay(5) }
        engine.start(request("b"))
        assertEquals("b", engine.status.value?.first)
        awaitDone()
        assertTrue(cache.fileFor(SingCache.keyFor("b", "model1")).isFile)
        val partial = cache.getPartial(SingCache.keyFor("a", "model1"))
        assertNotNull(partial, "the first song's unfinished track stays, to be carried on")
    }

    @Test
    fun aWrongLengthEstimateRemakesTheTrackUnderItsOwnName() = runBlocking<Unit> {
        // The file says 2 s more than it decodes to: the track is remade at the true length and moved in over the old
        // one, which is still mapped (on Windows that rename used to fail: no replacing a file, nor deleting a mapped one).
        val song = FakeSong(seconds = 12.0, estimated = 14L * 44_100)
        val n = FakeSingNative(mapOf("c.flac" to song))
        val e = DesktopSingEngine(
            n, { n.openModel(root, root) }, "model1", cache, File(root, "work"),
            { _, _ -> File(root, "c.flac").also { if (!it.exists()) it.writeText("x") } }, scope, log = {},
        )
        e.start(request("c"))
        withTimeout(120_000) { while (e.timings.doneMs < 0 && e.status.value?.second !is SingStatus.Failed) kotlinx.coroutines.delay(20) }
        assertIs<SingStatus.Ready>(e.status.value?.second)
        val kept = assertNotNull(SingVocalTrack.open(cache.fileFor(SingCache.keyFor("c", "model1"))))
        assertEquals(song.frames, kept.frames, "kept at the true length")
        assertTrue(cache.dir.listFiles().orEmpty().none { it.name.endsWith(SingCache.PARTIAL_SUFFIX) || it.name.endsWith(SingCache.REMAKE_SUFFIX) })
        assertEquals(listOf(14 * 44_100, song.frames), n.binds.map { it.third }, "bound again after the remake")
    }

    @Test
    fun aFileThatCantBeReadFails() = runBlocking<Unit> {
        val broken = DesktopSingEngine(native, { native.openModel(root, root) }, "model1", cache, File(root, "work"), { _, _ -> throw java.io.IOException("offline") }, scope, log = {})
        broken.start(request("a"))
        val s = withTimeout(10_000) { broken.status.first { it?.second is SingStatus.Failed } }
        assertEquals(SingFailure.NoSource, (s?.second as SingStatus.Failed).reason)
    }

    @Test
    fun aModelThatWontLoadFails() = runBlocking<Unit> {
        val noModel = DesktopSingEngine(native, { throw java.io.IOException("no model") }, "model1", cache, File(root, "work"), files, scope, log = {})
        noModel.start(request("a"))
        val s = withTimeout(10_000) { noModel.status.first { it?.second is SingStatus.Failed } }
        assertEquals(SingFailure.ModelUnavailable, (s?.second as SingStatus.Failed).reason)
    }

    // ---------------------------------------------------------------- the controller

    private fun nd(id: String) = DesktopTrack(id, DesktopSource.SUBSONIC, "ND $id", "Artist", durationMs = 30_000, streamUrl = "http://nd/rest/stream?id=$id&t=secret", suffix = "flac")
    private fun am(id: String) = DesktopTrack(id, DesktopSource.APPLE_MUSIC, "AM $id", "Artist", durationMs = 30_000)

    @Test
    fun controllerArmsGlidesInFollowsSongsAndGlidesOut() = runBlocking<Unit> {
        val queue = listOf(nd("a"), am("x"), nd("b"))
        val playback = MutableStateFlow(DesktopPlaybackState(queue = queue, index = 0, isPlaying = true, positionMs = 0, positionSampledAtMs = 0))
        val sing = DesktopSingController(scope, engine, native, playback, {
            val s = playback.value
            s.queue.getOrNull(s.index)?.takeIf { it.source == DesktopSource.SUBSONIC }?.let { it to it.streamUrl!! }
        }, clock = { 0L })
        withTimeout(5_000) { while (sing.availability != SingAvailability.Available) kotlinx.coroutines.delay(5) }
        assertTrue(sing.keyVisible)
        assertTrue(sing.enter())
        assertTrue(native.isArmed)
        assertEquals("0.12/950/EaseOutCubic/cutIn", native.levels.last(), "glides in from the mix to the 12 % default")
        withTimeout(60_000) { while (sing.mode != SingMode.Ready) kotlinx.coroutines.delay(10) }

        sing.setVocalLevel(0f)
        assertEquals("0.00/20/Linear", native.levels.last())

        // An Apple Music song: on, but it plays as it is.
        playback.value = playback.value.copy(index = 1)
        withTimeout(5_000) { while (sing.mode !is SingMode.Unavailable) kotlinx.coroutines.delay(5) }
        assertEquals(SingMode.Unavailable(SingUnavailableReason.ProviderUnsupported), sing.mode)
        assertFalse(native.bound)

        // The next Navidrome song is sung, gliding in again.
        playback.value = playback.value.copy(index = 2)
        withTimeout(60_000) { while (sing.mode != SingMode.Ready) kotlinx.coroutines.delay(10) }
        assertTrue(native.levels.last().endsWith("/cutIn"))
        assertEquals("http://nd/rest/stream?id=b&t=secret", native.binds.last().second)

        sing.exit()
        assertEquals(SingMode.Off, sing.mode)
        assertEquals("1.00/750/EaseInOut", native.levels.last())
        assertTrue(native.isArmed, "armed until the vocal is back")
        withTimeout(5_000) { while (native.isArmed) kotlinx.coroutines.delay(20) }
        assertFalse(native.bound)
    }

    @Test
    fun appleMusicAndSpotifyCantBeSung() = runBlocking<Unit> {
        val playback = MutableStateFlow(DesktopPlaybackState(queue = listOf(am("x")), index = 0))
        val sing = DesktopSingController(scope, engine, native, playback, { null })
        withTimeout(5_000) { while (sing.availability == SingAvailability.Unavailable(SingUnavailableReason.NoSource)) kotlinx.coroutines.delay(5) }
        assertEquals(SingAvailability.Unavailable(SingUnavailableReason.ProviderUnsupported), sing.availability)
        assertFalse(sing.keyVisible)
        assertFalse(sing.enter())
        assertFalse(native.isArmed)
    }

    @Test
    fun aSongOnADlnaSpeakerCantBeSung() = runBlocking<Unit> {
        var onSpeaker = true
        val playback = MutableStateFlow(DesktopPlaybackState(queue = listOf(nd("a")), index = 0, isPlaying = true))
        val sing = DesktopSingController(scope, engine, native, playback, { nd("a") to "http://nd/rest/stream?id=a&t=secret" }, onSpeaker = { onSpeaker })
        withTimeout(5_000) { while (sing.availability == SingAvailability.Unavailable(SingUnavailableReason.NoSource)) kotlinx.coroutines.delay(5) }
        assertEquals(SingAvailability.Unavailable(SingUnavailableReason.OnSpeaker), sing.availability)
        assertFalse(sing.keyVisible)
        assertFalse(sing.enter())
        // Back on this Mac (the routing's state changes with it).
        onSpeaker = false
        playback.value = playback.value.copy(positionMs = 1_000)
        withTimeout(5_000) { while (sing.availability != SingAvailability.Available) kotlinx.coroutines.delay(5) }
        assertTrue(sing.enter())
        sing.exit()
    }

    @Test
    fun aFailureTurnsSingOffAndSaysWhy() = runBlocking<Unit> {
        val noModel = DesktopSingEngine(native, { throw java.io.IOException("no model") }, "model1", cache, File(root, "work"), files, scope, log = {})
        val playback = MutableStateFlow(DesktopPlaybackState(queue = listOf(nd("a")), index = 0, isPlaying = true))
        val sing = DesktopSingController(scope, noModel, native, playback, { nd("a") to "http://nd/rest/stream?id=a&t=secret" })
        var said: SingFailure? = null
        sing.onFailure = { synchronized(this@DesktopSingEngineTest) { said = it } }
        withTimeout(5_000) { while (sing.availability != SingAvailability.Available) kotlinx.coroutines.delay(5) }
        assertTrue(sing.enter())
        withTimeout(10_000) { while (synchronized(this@DesktopSingEngineTest) { said } == null) kotlinx.coroutines.delay(5) }
        assertEquals(1, sing.failureTick)
        assertFalse(sing.enabled)
        assertEquals(SingFailure.ModelUnavailable, said)
    }

    @Test
    fun songKeysCarryNoCredential() {
        val t = nd("a")
        val key = SingSongKeys.keyFor("http://nd/rest/stream?id=a&u=me&t=secret&s=salt&format=mp3&maxBitRate=320", t)
        assertFalse("secret" in key || "salt" in key, key)
        assertEquals("mp3", SingSongKeys.suffixOf("http://nd/rest/stream?id=a&u=me&t=secret&s=salt&format=mp3", t))
        assertEquals("flac", SingSongKeys.suffixOf("http://nd/rest/stream?id=a&u=me&t=secret&s=salt", t))
        val f = File(root, "x.m4a").apply { writeText("abc") }
        assertEquals("m4a", SingSongKeys.suffixOf(f.toURI().toString(), t))
        assertTrue(SingSongKeys.keyFor(f.toURI().toString(), t).startsWith("file|"))
    }

    @Test
    fun theModelIsCheckedUnpackedAndOpenedOnce() {
        val zip = File(root, "m.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("LyraSingLite.mlpackage/Manifest.json"))
            z.write("{}".toByteArray())
            z.closeEntry()
        }
        val wrong = MacSeparationModel(native, zip, File(root, "model-wrong"))
        assertTrue(runCatching { wrong.ensure() }.exceptionOrNull() is java.io.IOException, "a zip that isn't the pinned one is refused")
        val sha = MacSeparationModel.sha256(zip)
        val model = MacSeparationModel(native, zip, File(root, "model"), expectedSha256 = sha)
        model.ensure()
        model.ensure()
        assertEquals(1, native.models)
        assertTrue(File(root, "model/${sha.take(16)}/LyraSingLite.mlpackage/Manifest.json").isFile)
        assertEquals(64, MacSeparationModel.PINNED_SHA256.length)
    }
}
