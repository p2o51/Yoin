package com.gpo.yoin.desktop.player

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A libVLC player with audio callbacks that only records what it's asked; tests feed its PCM and events. */
class FakePcmDeck(private val name: String) : PcmDeck {
    private var sink: PcmDeck.Sink? = null
    val calls = mutableListOf<String>()
    val loads = mutableListOf<String>()
    var time = -1L
    var length = -1L

    override fun setSink(sink: PcmDeck.Sink?) { this.sink = sink }
    override fun load(mrl: String, startMs: Long, play: Boolean) {
        loads += mrl
        calls += "load($mrl,$startMs,$play)"
    }
    override fun play() { calls += "play" }
    override fun pause() { calls += "pause" }
    override fun stop() { calls += "stop" }
    override fun seek(positionMs: Long) { calls += "seek($positionMs)" }
    override fun timeMs() = time
    override fun lengthMs() = length
    override fun release() { calls += "release" }

    fun format(rate: Int = 44_100, channels: Int = 1) = sink!!.format(PcmFormat(rate, channels))
    fun pcm(vararg samples: Int) = sink!!.pcm(s16(*samples))
    fun flushed() = sink!!.flushed()
    fun drained() = sink!!.drained()
    fun fire(event: VlcBackend.Event) = sink!!.event(event)
    override fun toString() = name
}

/** A [PcmOutput] that plays instantly into a buffer: everything written has been heard. */
class RecordingOutput : PcmOutput {
    override var format: PcmFormat? = null
    val opened = mutableListOf<PcmFormat>()
    val bytes = ByteArrayOutputStream()
    var paused = false
    var flushes = 0

    private var bytesAtOpen = 0

    override fun open(format: PcmFormat) {
        if (this.format == format) return
        this.format = format
        opened += format
        bytesAtOpen = bytes.size()
    }
    override fun write(data: ByteArray, offset: Int, length: Int) = bytes.write(data, offset, length)
    override fun framesPlayed(): Long = (bytes.size() - bytesAtOpen).toLong() / (format?.frameBytes ?: 2)
    override fun pause() { paused = true }
    override fun resume() { paused = false }
    override fun flush() { flushes++ }
    override fun close() { format = null }

    /** What was played, as 16-bit samples. */
    fun samples(): List<Int> {
        val b = ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder())
        return List(bytes.size() / 2) { b.getShort().toInt() }
    }
}

fun s16(vararg samples: Int): ByteArray {
    val b = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.nativeOrder())
    samples.forEach { b.putShort(it.toShort()) }
    return b.array()
}

/**
 * YOI-80 W6: the gapless prototype's hand-over logic ([GaplessVlcBackend]) with fake libVLC players and a recording
 * output: the next song's samples follow the last one's with nothing between, at its own volume, and the engine
 * adopts the song that took over instead of opening it again.
 */
class GaplessVlcBackendTest {
    private val a = FakePcmDeck("a")
    private val b = FakePcmDeck("b")
    private val out = RecordingOutput()
    private val backend = GaplessVlcBackend(a, b, out, startWriter = false)
    private val events = mutableListOf<VlcBackend.Event>()

    init {
        backend.setListener { events += it }
    }

    private fun pumpAll() {
        var n = 0
        while (backend.pump()) check(++n < 1_000) { "the writer never settles" }
    }

    @Test
    fun handsOverToTheNextSongWithoutAGap() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        assertEquals(listOf("A"), a.loads)
        a.format()
        a.fire(VlcBackend.Event.PLAYING)
        assertEquals(listOf(VlcBackend.Event.PLAYING), events)
        a.pcm(1, 2, 3)
        pumpAll()
        assertEquals(emptyList(), b.loads, "the next song waits for the end")
        a.pcm(4, 5)
        a.drained()
        // A's end is near: B starts decoding, and once A's last sample is written B takes over.
        pumpAll()
        assertEquals(listOf("B"), b.loads)
        assertEquals(listOf(VlcBackend.Event.PLAYING, VlcBackend.Event.FINISHED), events)
        b.format()
        b.fire(VlcBackend.Event.PLAYING)
        b.pcm(6, 7, 8)
        pumpAll()
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8), out.samples(), "B's first sample right after A's last")
        assertEquals(listOf(VlcBackend.Event.PLAYING, VlcBackend.Event.FINISHED), events, "B's PLAYING waits for the engine")
        val flushes = out.flushes
        // The engine handles A's end by loading B from 0: the deck already playing it is kept.
        backend.load("B", 0, play = true)
        assertEquals(listOf("B"), b.loads, "not opened again")
        assertEquals(flushes, out.flushes, "nothing dropped")
        assertEquals(VlcBackend.Event.PLAYING, events.last())
        assertEquals(PcmFormat(44_100, 1).msOf(3), backend.timeMs())
        assertEquals(listOf(PcmFormat(44_100, 1)), out.opened, "one output all along")
    }

    @Test
    fun theNextSongStartsDecodingFourSecondsBeforeTheEnd() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format()
        a.length = 200_000
        a.time = 190_000
        a.pcm(1)
        pumpAll()
        assertEquals(emptyList(), b.loads)
        a.time = 200_000 - GaplessVlcBackend.PRELOAD_LEAD_MS
        Thread.sleep(GaplessVlcBackend.NEAR_END_CHECK_MS + 20)
        a.pcm(2)
        pumpAll()
        assertEquals(listOf("B"), b.loads, "started before A drained")
        // Its samples wait for A's.
        b.format()
        b.pcm(9, 9)
        a.pcm(3)
        pumpAll()
        assertEquals(listOf(1, 2, 3), out.samples())
        a.drained()
        pumpAll()
        assertEquals(listOf(1, 2, 3, 9, 9), out.samples())
    }

    @Test
    fun eachSongsVolumeStartsAtItsFirstSample() {
        backend.setVolume(100)
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 50)
        a.format()
        a.pcm(1000, -1000)
        a.drained()
        pumpAll()
        b.format()
        b.pcm(1000, -1000)
        pumpAll()
        assertEquals(listOf(1000, -1000, 500, -500), out.samples())
        backend.setVolume(25)
        b.pcm(1000)
        pumpAll()
        assertEquals(250, out.samples().last(), "the volume acts on what is written next")
    }

    @Test
    fun withoutANextSongTheEndIsJustFinished() {
        backend.load("A", 0, play = true)
        a.format()
        a.pcm(1)
        a.drained()
        pumpAll()
        assertEquals(listOf(VlcBackend.Event.FINISHED), events)
        assertEquals(emptyList(), b.loads)
        pumpAll()
        assertEquals(1, events.count { it == VlcBackend.Event.FINISHED }, "once")
        // The engine opens the next one the usual way.
        val flushes = out.flushes
        backend.load("X", 0, play = true)
        assertEquals(listOf("A", "X"), a.loads)
        assertEquals(flushes + 1, out.flushes)
    }

    @Test
    fun aSongThatEndsWithoutAudioFinishesToo() {
        backend.load("A", 0, play = true)
        a.fire(VlcBackend.Event.FINISHED)
        pumpAll()
        assertEquals(listOf(VlcBackend.Event.FINISHED), events)
    }

    @Test
    fun aSeekDropsTheOldSamplesUntilLibVlcHasFlushed() {
        backend.load("A", 0, play = true)
        a.format(rate = 1_000)
        a.pcm(1, 1)
        pumpAll()
        backend.seek(60_000)
        assertEquals("seek(60000)", a.calls.last())
        assertEquals(60_000, backend.timeMs())
        a.pcm(2, 2) // decoded before the seek
        a.flushed()
        a.pcm(3, 3, 3)
        pumpAll()
        assertEquals(listOf(1, 1, 3, 3, 3), out.samples())
        assertEquals(60_003, backend.timeMs(), "the position counts from the seek")
    }

    @Test
    fun aSeekBackFromNearTheEndStopsTheNextSongUntilTheEndIsNearAgain() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format()
        a.length = 200_000
        a.time = 199_000
        a.pcm(1)
        pumpAll()
        assertEquals(listOf("B"), b.loads)
        backend.seek(100_000)
        assertEquals("stop", b.calls.last(), "B's early start stopped")
        a.time = 100_000
        Thread.sleep(GaplessVlcBackend.NEAR_END_CHECK_MS + 20)
        a.flushed()
        a.pcm(2)
        pumpAll()
        assertEquals(listOf("B"), b.loads, "not again yet")
        a.time = 198_000
        Thread.sleep(GaplessVlcBackend.NEAR_END_CHECK_MS + 20)
        a.pcm(3)
        pumpAll()
        assertEquals(listOf("B", "B"), b.loads, "again near the end")
    }

    @Test
    fun aFormatChangeReopensTheOutputThere() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format(44_100, 2)
        a.pcm(1, 1)
        a.drained()
        pumpAll()
        b.format(48_000, 2)
        b.pcm(2, 2)
        pumpAll()
        assertEquals(listOf(PcmFormat(44_100, 2), PcmFormat(48_000, 2)), out.opened)
        backend.load("B", 0, play = true)
        b.pcm(*IntArray(96_000) { 3 })
        pumpAll()
        assertEquals(1_000, backend.timeMs(), "B's position counts from the reopened output")
    }

    @Test
    fun aNextSongThatFailedIsLeftToTheEngine() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format()
        a.pcm(1)
        a.time = 199_000
        a.length = 200_000
        pumpAll()
        assertEquals(listOf("B"), b.loads)
        b.fire(VlcBackend.Event.ERROR)
        assertEquals(emptyList(), events, "the next song's error isn't the current one's")
        a.drained()
        pumpAll()
        assertEquals(listOf(VlcBackend.Event.FINISHED), events)
        // The engine opens B the usual way, and its error then comes as the current song's.
        backend.load("B", 0, play = true)
        assertEquals(listOf("A", "B"), a.loads)
        a.fire(VlcBackend.Event.ERROR)
        assertEquals(VlcBackend.Event.ERROR, events.last())
    }

    @Test
    fun theEndingSongsLengthAndEndStayUntilTheEngineAdoptsTheNext() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format(rate = 1_000)
        a.length = 2_000
        assertEquals(2_000, backend.lengthMs())
        a.pcm(*IntArray(2_000) { 1 })
        a.drained()
        b.length = 300_000
        pumpAll()
        // Handed over, not yet adopted: the engine still sees A's end (not B's start, which would look like a drop).
        assertEquals(2_000, backend.lengthMs())
        assertEquals(2_000, backend.timeMs())
        backend.load("B", 0, play = true)
        assertEquals(300_000, backend.lengthMs())
    }

    @Test
    fun pauseAndPlayReachTheOutputAndBothDecks() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format()
        a.drained()
        pumpAll()
        backend.load("B", 0, play = true)
        backend.preloadNext("C", 100)
        b.time = 999_000
        b.length = 1_000_000
        b.format()
        b.pcm(1)
        pumpAll()
        assertEquals("load(C,0,true)", a.calls.last(), "C decoding early on the other deck")
        backend.pause()
        assertTrue(out.paused)
        assertEquals("pause", a.calls.last())
        assertEquals("pause", b.calls.last())
        b.pcm(2)
        assertFalse(backend.pump(), "nothing written while paused")
        backend.play()
        assertFalse(out.paused)
        assertEquals("play", a.calls.last())
        assertEquals("play", b.calls.last())
    }

    @Test
    fun aDifferentNextSongStopsTheOneStartedEarly() {
        backend.load("A", 0, play = true)
        backend.preloadNext("B", 100)
        a.format()
        a.time = 199_000
        a.length = 200_000
        a.pcm(1)
        pumpAll()
        assertEquals(listOf("B"), b.loads)
        backend.preloadNext("Z", 100)
        assertEquals("stop", b.calls.last())
        a.time = 199_500
        Thread.sleep(GaplessVlcBackend.NEAR_END_CHECK_MS + 20)
        a.pcm(1)
        pumpAll()
        assertEquals(listOf("B", "Z"), b.loads)
    }

    @Test
    fun scalesSamples() {
        assertContentEquals(s16(1000, -1000, 32767, -32768), GaplessVlcBackend.scale(s16(1000, -1000, 32767, -32768), 100))
        assertContentEquals(s16(500, -500, 16383, -16384), GaplessVlcBackend.scale(s16(1000, -1000, 32767, -32768), 50))
        assertContentEquals(s16(0, 0), GaplessVlcBackend.scale(s16(1000, -1000), 0))
    }

    @Test
    fun theFlagIsOffUnlessAskedFor() {
        assertFalse(GaplessFlag.enabled({ null }, { null }))
        assertFalse(GaplessFlag.enabled({ "0" }, { "false" }))
        assertTrue(GaplessFlag.enabled({ "1" }, { null }))
        assertTrue(GaplessFlag.enabled({ null }, { "true" }))
    }

    /** The engine ([VlcPlayerNative]) over the gapless backend: a two-song queue plays through on one load each. */
    @Test
    fun theEngineAdoptsTheSongThatTookOver() {
        val thread = ManualVlcThread()
        val engine = VlcPlayerNative(backend, thread, { 0L }) { true }
        val seen = mutableListOf<MacPlayerEvent>()
        engine.setListener { seen += it }
        engine.setQueue(MacEngine.AV, 1, listOf("A", "B"), 0, 0, autoplay = true)
        thread.drain()
        assertEquals(listOf("A"), a.loads)
        a.format()
        a.fire(VlcBackend.Event.PLAYING)
        thread.drain()
        a.pcm(1, 2)
        a.drained()
        pumpAll()
        b.format()
        b.fire(VlcBackend.Event.PLAYING)
        b.pcm(3, 4)
        pumpAll()
        thread.drain()
        assertEquals(listOf("A"), a.loads)
        assertEquals(listOf("B"), b.loads, "B opened once, early")
        assertEquals(listOf(1, 2, 3, 4), out.samples())
        val state = seen.filterIsInstance<MacPlayerEvent.State>().last()
        assertEquals(1, state.index)
        assertTrue(state.playing)
        assertTrue(seen.none { it is MacPlayerEvent.Error }, "$seen")
        b.drained()
        pumpAll()
        thread.drain()
        assertTrue(seen.last() is MacPlayerEvent.Ended || seen.any { it is MacPlayerEvent.Ended }, "$seen")
    }
}
