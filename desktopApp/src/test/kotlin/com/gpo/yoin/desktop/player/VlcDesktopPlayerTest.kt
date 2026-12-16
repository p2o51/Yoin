package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.data.StreamQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A libVLC media player that only records what it's asked; tests move its clock and fire its events. */
class FakeVlcBackend : VlcBackend {
    var listener: ((VlcBackend.Event) -> Unit)? = null
        private set
    val calls = mutableListOf<String>()
    var time = -1L
    var length = -1L
    var volume = -1
        private set
    var released = false
        private set
    /** The last loaded media: (mrl, startMs, play). */
    var loaded: Triple<String, Long, Boolean>? = null
        private set
    val loads = mutableListOf<Triple<String, Long, Boolean>>()

    fun fire(event: VlcBackend.Event) = listener?.invoke(event)

    override fun setListener(listener: ((VlcBackend.Event) -> Unit)?) { this.listener = listener }
    override fun load(mrl: String, startMs: Long, play: Boolean) {
        loaded = Triple(mrl, startMs, play)
        loads += loaded!!
        calls += "load(${mrl.substringAfterLast('/')},$startMs,$play)"
        time = -1
        length = -1
    }
    override fun play() { calls += "play" }
    override fun pause() { calls += "pause" }
    override fun stop() { calls += "stop" }
    override fun seek(positionMs: Long) { calls += "seek($positionMs)" }
    override fun setVolume(percent: Int) { volume = percent }
    override fun timeMs(): Long = time
    override fun lengthMs(): Long = length
    override fun release() { released = true }

    /** The song the engine says comes next, with its volume ([VlcBackend.preloadNext]). */
    var preload: Pair<String?, Int>? = null
        private set
    override fun preloadNext(mrl: String?, volumePercent: Int) { preload = mrl to volumePercent }
}

/** [VlcThread] run by hand: [drain] runs what was posted, [tick] the ticker, [probe] the background work. */
class ManualVlcThread : VlcThread {
    private val posted = ArrayDeque<() -> Unit>()
    private val periodic = mutableListOf<Pair<() -> Unit, BooleanArray>>()
    private val side = ArrayDeque<() -> Unit>()

    override fun post(block: () -> Unit) { posted += block }
    override fun every(periodMs: Long, block: () -> Unit): Cancellable {
        val alive = booleanArrayOf(true)
        periodic += block to alive
        return Cancellable { alive[0] = false }
    }
    override fun background(block: () -> Unit) { side += block }

    fun drain() {
        while (posted.isNotEmpty()) posted.removeFirst()()
    }

    fun tick() {
        periodic.filter { it.second[0] }.forEach { it.first() }
        drain()
    }

    fun probe() {
        while (side.isNotEmpty()) side.removeFirst()()
        drain()
    }
}

/**
 * [VlcDesktopPlayer] — [MacDesktopPlayer]'s queue logic over [VlcPlayerNative] — against a fake libVLC: the same
 * contract as the Mac player's tests (MacDesktopPlayerQueueTest, MacPlayerRobustnessTest) with the engine itself in
 * the loop: queue order, Play next / Add to queue, shuffle and repeat (one), seek, volume and ReplayGain, skipping a
 * broken song, reconnecting a dropped stream, and what Windows can't do (Apple Music).
 */
class VlcDesktopPlayerTest {
    private var now = 10_000L
    private val backend = FakeVlcBackend()
    private val thread = ManualVlcThread()
    private var serverUp = true
    private val engine = VlcPlayerNative(backend, thread, { now }) { serverUp }
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    private val cancelled = mutableSetOf<Int>()
    private val player = VlcDesktopPlayer(engine, { now }, kotlin.random.Random(7)) { delay, block ->
        val i = scheduled.size
        scheduled += delay to block
        Cancellable { cancelled += i }
    }
    private val notices = mutableListOf<PlayerNotice>()

    init {
        CoroutineScope(Dispatchers.Unconfined).launch { player.notices.collect { notices += it } }
    }

    private fun nd(id: String, suffix: String? = "flac", kbps: Int? = 980, dur: Long = 200_000) = DesktopTrack(
        id, DesktopSource.SUBSONIC, "ND $id", "Artist", durationMs = dur,
        streamUrl = "http://nd/rest/stream.view?u=demo&t=tok&s=salt&id=$id", suffix = suffix, bitRateKbps = kbps,
    )

    private fun file(id: String) = DesktopTrack(id, DesktopSource.SUBSONIC, "File $id", "Artist", durationMs = 60_000, streamUrl = "C:\\Music\\$id.flac")
    private fun am(id: String) = DesktopTrack(id, DesktopSource.APPLE_MUSIC, "AM $id", "Artist", durationMs = 200_000)

    private val s get() = player.state.value
    private val ids get() = s.queue.map { it.id }

    /** The song id of the media libVLC has open. */
    private val playing get() = backend.loaded?.first?.substringAfter("id=")?.substringBefore('&')

    private fun step(block: () -> Unit = {}) {
        block()
        thread.drain()
    }

    /** libVLC opened the media and plays it, [ms] in. */
    private fun opened(ms: Long = 0, length: Long = 200_000) = step {
        backend.fire(VlcBackend.Event.PLAYING)
        backend.time = ms
        backend.length = length
    }.also { thread.tick() }

    private fun finish() {
        backend.time = backend.length
        thread.tick()
        step { backend.fire(VlcBackend.Event.FINISHED) }
    }

    private fun runRetry() = scheduled.withIndex().last { it.index !in cancelled }.value.second().also { thread.drain() }

    // ------------------------------------------------------------------ queue and transport

    @Test
    fun playsTheQueueInOrderAndStopsAfterTheLastSong() {
        step { player.play(listOf(nd("a"), nd("b")), 0) }
        assertEquals(Triple(nd("a").streamUrl!!, 0L, true), backend.loaded)
        assertTrue(s.isPlaying)
        opened(5_000)
        assertEquals(5_000, s.positionMs)
        assertEquals(200_000, s.durationMs)
        finish()
        assertEquals("b", playing)
        assertEquals(1, s.index)
        opened()
        finish()
        assertFalse(s.isPlaying, "REPEAT_OFF: the end of the queue stops")
        assertEquals(1, s.index)
        // Play again from the end: the last song starts over.
        step { player.resume() }
        assertEquals("b", playing)
        assertTrue(s.isPlaying)
    }

    @Test
    fun repeatAllStartsTheQueueOverAndRepeatOnePlaysTheSongAgain() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        step { player.play(listOf(nd("a"), nd("b")), 1) }
        opened()
        finish()
        assertEquals("a", playing)
        assertEquals(0, s.index)
        step { player.setPlayMode(PlayMode.REPEAT_ONE) }
        opened(1_000)
        val serial = s.playSerial
        val loads = backend.loads.size
        finish()
        assertEquals("a", playing, "repeat one: the same song")
        assertEquals(loads + 1, backend.loads.size)
        assertEquals(0, s.index)
        assertEquals(serial + 1, s.playSerial, "a new play of the song")
        assertEquals(0, s.positionMs)
        assertTrue(s.isPlaying)
    }

    @Test
    fun nextAndPreviousMoveThroughTheQueue() {
        step { player.play(listOf(nd("a"), nd("b"), nd("c")), 0) }
        opened()
        step { player.next() }
        assertEquals("b", playing)
        assertEquals(1, s.index)
        opened(1_000)
        step { player.previous() }
        assertEquals("a", playing, "under 3 s: the previous song")
        opened(10_000)
        now += 10_000
        step { player.previous() }
        assertEquals("seek(0)", backend.calls.last(), "over 3 s: the song starts over")
    }

    @Test
    fun pauseResumeSeekAndVolumeReachLibVlc() {
        step { player.play(listOf(nd("a")), 0) }
        opened(2_000)
        step { player.pause() }
        assertEquals("pause", backend.calls.last())
        assertFalse(s.isPlaying)
        step { player.resume() }
        assertEquals("play", backend.calls.last())
        assertTrue(s.isPlaying)
        step { player.seekTo(90_000) }
        assertEquals("seek(90000)", backend.calls.last())
        // libVLC's time hasn't got there yet: the seek target stands.
        thread.tick()
        assertEquals(90_000, s.positionMs)
        backend.time = 90_400
        thread.tick()
        assertEquals(90_400, s.positionMs)
        step { player.setVolume(0.5f) }
        assertEquals(50, backend.volume)
    }

    @Test
    fun aPausedStartOpensWithoutPlayingAndAPositionIsItsStartTime() {
        step { player.playNext(listOf(nd("x"))) }
        assertNull(backend.loaded, "nothing starts")
        step { player.play(listOf(nd("a")), 0, positionMs = 42_000) }
        assertEquals(Triple(nd("a").streamUrl!!, 42_000L, true), backend.loaded)
        assertEquals(42_000, s.positionMs, "shown until libVLC opens it")
    }

    @Test
    fun playNextAndAddToQueuePlayInAndroidsOrder() {
        step { player.play(listOf(nd("a"), nd("b"), nd("c")), 0) }
        opened()
        step { player.playNext(listOf(nd("x"))) }
        step { player.addToQueue(listOf(nd("y"), nd("z"))) }
        step { player.playNext(listOf(nd("w"))) }
        assertEquals(listOf("a", "w", "x", "y", "z", "b", "c"), ids)
        assertEquals(Triple(nd("a").streamUrl!!, 0L, true), backend.loaded, "the song playing goes on")
        val order = mutableListOf<String?>()
        repeat(6) {
            finish()
            order += playing
            opened()
        }
        assertEquals(listOf<String?>("w", "x", "y", "z", "b", "c"), order)
        assertEquals(6, s.index)
    }

    @Test
    fun removeMoveAndClearChangeWhatLibVlcPlaysNext() {
        step { player.play(listOf(nd("a"), nd("b"), nd("c"), nd("d")), 0) }
        opened()
        step { player.removeAt(1) }
        assertEquals(listOf("a", "c", "d"), ids)
        step { player.move(2, 1) }
        assertEquals(listOf("a", "d", "c"), ids)
        step { player.addToQueue(listOf(nd("q"))) }
        step { player.clearQueued() }
        assertEquals(listOf("a", "d", "c"), ids)
        finish()
        assertEquals("d", playing)
        assertEquals(1, s.index)
        opened()
        finish()
        assertEquals("c", playing)
    }

    @Test
    fun shuffleReordersWhatFollowsAndTurningItOffRestoresTheOrder() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        val queue = (0 until 8).map { nd("$it") }
        step { player.play(queue, 0) }
        opened()
        step { player.setPlayMode(PlayMode.SHUFFLE) }
        assertEquals("0", ids.first(), "the song playing stays first")
        assertTrue(ids != queue.map { it.id })
        val next = ids[1]
        finish()
        assertEquals(next, playing, "libVLC follows the shuffled order")
        opened()
        step { player.setPlayMode(PlayMode.REPEAT_ALL) }
        assertEquals(queue.map { it.id }, ids)
        val after = ids[s.index + 1]
        finish()
        assertEquals(after, playing)
    }

    @Test
    fun skipToIndexOpensThatSong() {
        step { player.play(listOf(nd("a"), nd("b"), nd("c")), 0) }
        opened()
        step { player.skipToIndex(2) }
        assertEquals("c", playing)
        assertEquals(2, s.index)
        assertTrue(s.isPlaying)
    }

    // ------------------------------------------------------------------ streams, gain

    @Test
    fun libVlcPlaysOggAndOpusAsTheFileButDsdIsTranscoded() {
        step { player.play(listOf(nd("o", suffix = "opus", kbps = 160), nd("d", suffix = "dsf", kbps = 5_600)), 0) }
        assertEquals(nd("o").streamUrl, backend.loaded?.first, "no transcode for VLC")
        opened()
        finish()
        val dsd = backend.loaded!!.first
        assertTrue("maxBitRate=320&format=mp3" in dsd, dsd)
        step { player.setStreamQuality(StreamQuality.Kbps128) }
        step { player.playNext(listOf(nd("f"))) }
        opened()
        finish()
        assertTrue("maxBitRate=128" in backend.loaded!!.first, backend.loaded!!.first)
    }

    @Test
    fun localFilesPlayFromTheirPath() {
        step { player.play(listOf(file("song")), 0) }
        assertEquals("C:\\Music\\song.flac", backend.loaded?.first)
    }

    @Test
    fun replayGainTurnsTheSongDownAndTheVolumeStacksOnIt() {
        val loud = nd("loud").copy(replayGain = TrackReplayGain(trackGainDb = -6f, albumGainDb = -6f, trackPeak = 0.5f, albumPeak = 0.5f))
        step { player.setReplayGainMode(ReplayGainMode.TRACK) }
        step { player.play(listOf(loud, nd("quiet")), 0) }
        // Android's rules (the pre-amp, the peak guard) decide the gain; libVLC gets it as its volume.
        val gain = ReplayGainRules.table(listOf(loud), ReplayGainMode.TRACK).getValue("loud")
        assertTrue(gain < 0.9f, "$gain")
        assertEquals(Math.round(gain * 100), backend.volume)
        step { player.setVolume(0.5f) }
        assertEquals(Math.round(gain * 50), backend.volume)
        step { player.setReplayGainMode(ReplayGainMode.OFF) }
        assertEquals(50, backend.volume, "off: just the volume, at once")
        opened()
        finish()
        assertEquals(50, backend.volume, "an untagged song plays at the volume")
    }

    /** YOI-80 W6: the engine keeps telling the backend the next song (a gapless backend starts it early). */
    @Test
    fun theBackendAlwaysKnowsTheNextSongAndItsVolume() {
        val loud = nd("loud").copy(replayGain = TrackReplayGain(trackGainDb = -6f, albumGainDb = -6f, trackPeak = 0.5f, albumPeak = 0.5f))
        step { player.setReplayGainMode(ReplayGainMode.TRACK) }
        step { player.play(listOf(nd("a"), loud, nd("c")), 0) }
        val gain = ReplayGainRules.table(listOf(loud), ReplayGainMode.TRACK).getValue("loud")
        assertEquals(loud.streamUrl to Math.round(gain * 100), backend.preload, "the next song at its own gain")
        step { player.setVolume(0.5f) }
        assertEquals(loud.streamUrl to Math.round(gain * 50), backend.preload)
        opened()
        finish()
        assertEquals(nd("c").streamUrl to 50, backend.preload)
        // Play next goes in front of it.
        step { player.playNext(listOf(nd("n"))) }
        assertEquals(nd("n").streamUrl to 50, backend.preload)
        step { player.setPlayMode(PlayMode.REPEAT_ONE) }
        assertEquals(loud.streamUrl to Math.round(gain * 50), backend.preload, "repeat one: the same song again")
        step { player.setPlayMode(PlayMode.REPEAT_OFF) }
        step { player.skipToIndex(3) }
        assertEquals("c", playing)
        assertEquals(null to 50, backend.preload, "the last song: nothing follows")
    }

    // ------------------------------------------------------------------ failures

    @Test
    fun aFileThatFailsIsSkippedWithANotice() {
        step { player.play(listOf(file("bad"), file("good")), 0) }
        step { backend.fire(VlcBackend.Event.ERROR) }
        assertEquals("C:\\Music\\good.flac", backend.loaded?.first)
        assertEquals(1, s.index)
        assertTrue(s.isPlaying)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(file("bad"))), notices)
    }

    @Test
    fun aStreamThatFailsBeforeItOpensIsSkippedWhenTheServerAnswers() {
        step { player.play(listOf(nd("a"), nd("b")), 0) }
        step { backend.fire(VlcBackend.Event.ERROR) }
        assertEquals("a", playing, "the server is asked first")
        thread.probe()
        assertEquals("b", playing)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(nd("a"))), notices)
    }

    @Test
    fun anUnreachableServerWaitsAndReconnectsAtThePosition() {
        step { player.play(listOf(nd("a"), nd("b")), 0, positionMs = 30_000) }
        serverUp = false
        step { backend.fire(VlcBackend.Event.ERROR) }
        thread.probe()
        assertTrue(s.reconnecting)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Reconnecting(nd("a"))), notices)
        assertEquals("stop", backend.calls.last())
        runRetry()
        assertEquals(Triple(nd("a").streamUrl!!, 30_000L, true), backend.loaded)
    }

    @Test
    fun aStreamThatDropsMidSongReconnectsWhereItWas() {
        step { player.play(listOf(nd("a"), nd("b")), 0) }
        opened(60_000)
        step { backend.fire(VlcBackend.Event.ERROR) }
        assertTrue(s.reconnecting)
        assertEquals(60_000, s.positionMs)
        runRetry()
        assertEquals(Triple(nd("a").streamUrl!!, 60_000L, true), backend.loaded)
        opened(61_500)
        assertFalse(s.reconnecting, "playing again")
    }

    @Test
    fun aStreamThatEndsLongBeforeItsLengthIsADropNotTheEnd() {
        step { player.play(listOf(nd("a"), nd("b")), 0) }
        opened(80_000)
        step { backend.fire(VlcBackend.Event.FINISHED) }
        assertTrue(s.reconnecting, "VLC ends a dropped HTTP stream like a finished one")
        assertEquals(80_000, s.positionMs)
        runRetry()
        assertEquals(80_000L, backend.loaded?.second)
        // It ends there again: that's where the file really ends (a wrong length), so the queue moves on.
        opened(80_000)
        step { backend.fire(VlcBackend.Event.FINISHED) }
        assertEquals("b", playing)
    }

    @Test
    fun appleMusicSongsAreSkippedOffTheMac() {
        step { player.play(listOf(am("x"), nd("a")), 0) }
        assertEquals("a", playing)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(am("x"))), notices)
    }

    @Test
    fun releaseFreesLibVlc() {
        step { player.play(listOf(nd("a")), 0) }
        step { player.release() }
        assertTrue(backend.released)
        assertNull(backend.listener)
    }

    @Test
    fun engineHelpers() {
        assertEquals("42", VlcPlayerNative.gainKey("http://nd/rest/stream?u=a&id=42&t=x"))
        assertEquals("C:\\a.flac", VlcPlayerNative.gainKey("C:\\a.flac"))
        assertEquals("http://nd/rest/stream", VlcPlayerNative.redactQuery("http://nd/rest/stream?u=a&t=secret"))
        assertTrue(MacStreams.vlcPlayable("ogg") && MacStreams.vlcPlayable("opus") && MacStreams.vlcPlayable("ape"))
        assertFalse(MacStreams.vlcPlayable("dsf"))
    }
}
