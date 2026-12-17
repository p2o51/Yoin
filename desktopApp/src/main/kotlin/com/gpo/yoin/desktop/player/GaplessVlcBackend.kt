package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.app.CrashLog

/**
 * Gapless playback on libVLC 3 (YOI-80 W6, a prototype behind [GaplessFlag], off by default): libVLC only decodes, two
 * media players ([PcmDeck]s) take turns, and Yoin plays their PCM through one continuous [PcmOutput]. While one song
 * plays, the next one ([preloadNext], which [VlcPlayerNative] keeps up to date) starts decoding into its own buffer
 * a few seconds before the first ends ([PRELOAD_LEAD_MS], or at the latest when the first has drained); the writer
 * appends the next song's first sample right after the last one's. libVLC 3 can't do that by itself: its media
 * player and media list player open the next media only after the last one ended (docs/windows-gapless.md).
 *
 * To [VlcPlayerNative] it is just another [VlcBackend]: the song that took over reports FINISHED for the last one, and
 * when the engine then loads that same URL from 0 the backend adopts the deck that is already playing ([load]) instead
 * of opening it again. Any other load (a skip, a new queue, a seek before the song opened) flushes and opens anew.
 *
 * Volume (the app's volume times ReplayGain) is applied here, per song, as samples are written, so the next song's gain
 * starts exactly at its first sample. The position is the frames the output has played since the song's first one.
 * The same format (rate, channels) runs on without a break; a change reopens the output (a gap only then).
 *
 * A [stage] (null unless given: Sing's vocal removal, YOI-139) sees every chunk before its volume, with the song's frame
 * it starts at by the same count as the position ([Slot.songFrames]); without one the samples are written as they come.
 *
 * Threads: the engine's calls, libVLC's callbacks (deck sinks), the decks' event threads and the writer ([pump], on
 * "yoin-gapless-writer" unless [startWriter] is false, as in tests). State is guarded by [lock]; decks and the output
 * are never called while holding it (libVLC's stop waits for callbacks that take the lock).
 */
internal class GaplessVlcBackend(
    deckA: PcmDeck,
    deckB: PcmDeck,
    private val output: PcmOutput,
    startWriter: Boolean = true,
    private val onRelease: () -> Unit = {},
    /** Runs on the writer thread over every chunk, raw (before the song's volume). None by default. */
    private val stage: PcmStage? = null,
) : VlcBackend {
    private class Slot(val deck: PcmDeck, val name: String) {
        var mrl: String? = null

        /** Bumped on every (re)load so callbacks of an older media are ignored. */
        var generation = 0
        val chunks = ArrayDeque<ByteArray>()
        var format: PcmFormat? = null
        var volume = 100

        /** The deck said no more samples (drained, or ended without audio). */
        var ended = false
        var failed = false

        /** Started decoding (as the next song, or loaded as the current one). */
        var started = false
        var playingSeen = false

        /** After a seek: drop samples until libVLC's flush says the old ones are gone (or [FLUSH_WAIT_MS]). */
        var awaitFlushSince = -1L

        /** Where the song's first written sample sits in the output's frames (-1: none yet), and its position then. */
        var firstFrame = -1L
        var baseMs = 0L

        /** Took over from the last song by itself; the engine's next load of [mrl] from 0 adopts it. */
        var adoptable = false

        /** The length libVLC last gave (asked by the engine every tick). */
        var knownLengthMs = -1L

        /** Frames of this song taken for the output since [baseMs] (the song's frame of the next chunk, from there). */
        var songFrames = 0L

        fun reset(mrl: String?) {
            this.mrl = mrl
            generation++
            chunks.clear()
            format = null
            ended = false
            failed = false
            started = false
            playingSeen = false
            awaitFlushSince = -1
            firstFrame = -1
            baseMs = 0
            adoptable = false
            knownLengthMs = -1
            songFrames = 0
        }
    }

    private val lock = Object()
    private var current = Slot(deckA, "a")
    private var next = Slot(deckB, "b")
    @Volatile private var listener: ((VlcBackend.Event) -> Unit)? = null

    /** Frames written to [output] since it was opened, and a counter bumped by every flush / reopen. */
    private var written = 0L
    private var epoch = 0
    private var finishedSent = false
    private var userPaused = false

    /**
     * The song that just handed over, as the engine last knew it (its end and length): what [timeMs] and [lengthMs]
     * report until the engine has handled its FINISHED and adopted the next, so the end doesn't look early.
     */
    private var handoverTimeMs = 0L
    private var handoverLengthMs = 0L
    private var nearEndCheckedAt = 0L
    private var released = false
    private val writer: Thread?

    init {
        attach(current)
        attach(next)
        writer = if (startWriter) {
            Thread({ writerLoop() }, "yoin-gapless-writer").apply { isDaemon = true; start() }
        } else {
            null
        }
    }

    private fun attach(slot: Slot) {
        slot.deck.setSink(object : PcmDeck.Sink {
            // A sink belongs to its deck; the slot object it is in never changes (slots swap roles, not decks).
            override fun format(format: PcmFormat) = synchronized(lock) { slot.format = format }

            override fun pcm(data: ByteArray) {
                synchronized(lock) {
                    if (slot.mrl == null) return
                    if (slot.awaitFlushSince >= 0) {
                        if (now() - slot.awaitFlushSince < FLUSH_WAIT_MS) return
                        slot.awaitFlushSince = -1
                    }
                    slot.chunks.addLast(data)
                    lock.notifyAll()
                }
            }

            override fun flushed() = synchronized(lock) {
                slot.chunks.clear()
                slot.awaitFlushSince = -1
            }

            override fun drained() = synchronized(lock) {
                slot.ended = true
                lock.notifyAll()
            }

            override fun event(event: VlcBackend.Event) {
                val forward = synchronized(lock) {
                    when (event) {
                        VlcBackend.Event.FINISHED -> {
                            // The end of the stream; the song finishes for the engine when its last sample is written.
                            slot.ended = true
                            lock.notifyAll()
                            false
                        }
                        VlcBackend.Event.ERROR -> {
                            slot.failed = true
                            slot === current
                        }
                        VlcBackend.Event.PLAYING -> {
                            slot.playingSeen = true
                            slot === current && !slot.adoptable
                        }
                        VlcBackend.Event.PAUSED -> slot === current && !slot.adoptable
                    }
                }
                if (forward) send(event)
            }
        })
    }

    private fun send(event: VlcBackend.Event) {
        try {
            listener?.invoke(event)
        } catch (t: Throwable) {
            System.err.println("[GaplessVlc] event handler failed: $t")
        }
    }

    override fun setListener(listener: ((VlcBackend.Event) -> Unit)?) {
        this.listener = listener
    }

    override fun load(mrl: String, startMs: Long, play: Boolean) {
        val adopt = synchronized(lock) {
            val cur = current
            if (cur.adoptable && cur.mrl == mrl && startMs == 0L && !cur.failed) {
                // The song already took over without a gap: keep it playing.
                cur.adoptable = false
                userPaused = !play
                cur.playingSeen
            } else {
                null
            }
        }
        if (adopt != null) {
            if (!play) pauseAll() else if (adopt) send(VlcBackend.Event.PLAYING)
            return
        }
        // Stop both first (outside the lock: libVLC's stop waits for its callbacks), so nothing of the old media
        // arrives after the reset; the next song's preroll belonged to the song that was playing.
        val (deck, preroll) = synchronized(lock) { current.deck to next.deck.takeIf { next.started } }
        deck.stop()
        preroll?.stop()
        synchronized(lock) {
            current.reset(mrl)
            current.started = true
            current.baseMs = startMs
            if (next.started) next.reset(next.mrl)
            finishedSent = false
            userPaused = !play
            epoch++
        }
        output.flush()
        stage?.flushed()
        synchronized(lock) { written = output.framesPlayed() }
        if (play) output.resume() else output.pause()
        deck.load(mrl, startMs, play)
    }

    override fun preloadNext(mrl: String?, volumePercent: Int) {
        val stop = synchronized(lock) {
            if (next.mrl == mrl) {
                next.volume = volumePercent
                return
            }
            // Without a URL the slot takes no more samples, so none of the old preroll's arrive after the stop.
            next.deck.takeIf { next.started }.also { next.reset(null) }
        }
        stop?.stop()
        synchronized(lock) {
            next.reset(mrl)
            next.volume = volumePercent
        }
    }

    override fun play() {
        val decks = synchronized(lock) {
            userPaused = false
            listOfNotNull(current.deck, next.deck.takeIf { next.started })
        }
        output.resume()
        decks.forEach { it.play() }
        synchronized(lock) { lock.notifyAll() }
    }

    override fun pause() = pauseAll()

    private fun pauseAll() {
        // libVLC paces decoding by its own clock: a deck left running while the output waits would pile up samples.
        val decks = synchronized(lock) {
            userPaused = true
            listOfNotNull(current.deck, next.deck.takeIf { next.started })
        }
        output.pause()
        decks.forEach { it.pause() }
    }

    override fun stop() {
        val decks = synchronized(lock) {
            current.reset(null)
            next.reset(null)
            finishedSent = false
            epoch++
            listOf(current.deck, next.deck)
        }
        decks.forEach { it.stop() }
        output.flush()
        stage?.flushed()
        synchronized(lock) { written = output.framesPlayed() }
    }

    override fun seek(positionMs: Long) {
        var stopNext: PcmDeck? = null
        var nextMrl: String? = null
        val deck = synchronized(lock) {
            val cur = current
            cur.chunks.clear()
            cur.ended = false
            cur.baseMs = positionMs
            cur.songFrames = 0
            cur.firstFrame = -1
            cur.awaitFlushSince = now()
            finishedSent = false
            epoch++
            if (next.started) {
                stopNext = next.deck
                nextMrl = next.mrl
                next.reset(null)
            }
            cur.deck
        }
        stopNext?.let { preroll ->
            // The next song starts decoding again when this one nears its end once more.
            preroll.stop()
            synchronized(lock) { if (next.mrl == null) next.reset(nextMrl) }
        }
        output.flush()
        stage?.flushed()
        synchronized(lock) { written = output.framesPlayed() }
        deck.seek(positionMs)
    }

    override fun setVolume(percent: Int) = synchronized(lock) { current.volume = percent.coerceIn(0, 100) }

    override fun timeMs(): Long = synchronized(lock) {
        val cur = current
        if (cur.adoptable) return@synchronized handoverTimeMs
        val format = cur.format ?: return@synchronized cur.baseMs
        if (cur.firstFrame < 0) return@synchronized cur.baseMs
        val played = (output.framesPlayed() - cur.firstFrame).coerceAtLeast(0)
        cur.baseMs + format.msOf(played)
    }

    override fun lengthMs(): Long {
        val slot = synchronized(lock) {
            if (current.adoptable) return handoverLengthMs
            current
        }
        val length = slot.deck.lengthMs()
        synchronized(lock) { if (length > 0) slot.knownLengthMs = length }
        return length
    }

    override fun release() {
        val decks = synchronized(lock) {
            if (released) return
            released = true
            listener = null
            lock.notifyAll()
            listOf(current.deck, next.deck)
        }
        writer?.interrupt()
        decks.forEach { runCatching { it.stop() }; runCatching { it.release() } }
        runCatching { output.close() }
        onRelease()
    }

    // region writer

    private fun writerLoop() {
        while (true) {
            val worked = try {
                pump()
            } catch (t: Throwable) {
                System.err.println("[GaplessVlc] writer: $t")
                false
            }
            synchronized(lock) {
                if (released) return
                if (!worked) {
                    try {
                        lock.wait(IDLE_WAIT_MS)
                    } catch (_: InterruptedException) {
                        return
                    }
                }
            }
        }
    }

    /** What one step of the writer decided, taken under the lock and acted on outside it. */
    private class Step(
        val chunk: ByteArray? = null,
        /** The chunk's volume, applied after [stage] (100: as it is). */
        val volume: Int = 100,
        val mrl: String? = null,
        /** The song's frame of the chunk's first frame. */
        val songFrame: Long = 0,
        val format: PcmFormat? = null,
        val epoch: Int = 0,
        val startNext: Pair<PcmDeck, String>? = null,
        val finished: Boolean = false,
    )

    /**
     * One step of the writer: writes the current song's next chunk (at its volume), starts the next song's decoding
     * when the current one nears its end, and hands over to it once the current one's last sample is written. Returns
     * whether anything was done. The app's writer thread calls it in a loop; tests call it by hand.
     */
    fun pump(): Boolean {
        // Is the current song near its end? libVLC is asked outside the lock, a few times a second at most.
        val probe = synchronized(lock) {
            val due = now() - nearEndCheckedAt >= NEAR_END_CHECK_MS
            current.deck.takeIf { due && next.mrl != null && !next.started && current.started && !current.ended }
        }
        val near = probe?.let {
            nearEndCheckedAt = now()
            nearEnd(it)
        } ?: false
        val step = synchronized(lock) { decide(near) } ?: return false
        step.startNext?.let { (deck, mrl) -> deck.load(mrl, 0, play = true) }
        if (step.finished) send(VlcBackend.Event.FINISHED)
        val raw = step.chunk ?: return step.startNext != null || step.finished
        val format = step.format!!
        if (stage != null && step.mrl != null) {
            try {
                stage.process(step.mrl, format, step.songFrame, raw)
            } catch (t: Throwable) {
                System.err.println("[GaplessVlc] stage: $t")
            }
        }
        val chunk = scale(raw, step.volume)
        if (output.format != format) {
            output.open(format)
            synchronized(lock) {
                written = 0
                if (current.firstFrame >= 0 && step.epoch == epoch) current.firstFrame = 0
            }
        }
        output.write(chunk, 0, chunk.size)
        synchronized(lock) { if (step.epoch == epoch) written += chunk.size / format.frameBytes }
        return true
    }

    private fun decide(nearEnd: Boolean): Step? {
        if (released) return null
        val cur = current
        var startNext: Pair<PcmDeck, String>? = null
        val nextMrl = next.mrl
        if (nextMrl != null && !next.started && cur.started && !cur.failed && (cur.ended || nearEnd)) {
            next.started = true
            startNext = next.deck to nextMrl
        }
        if (userPaused) return startNext?.let { Step(startNext = it) }
        val chunk = cur.chunks.removeFirstOrNull()
        if (chunk != null) {
            val format = cur.format ?: return Step(startNext = startNext)
            if (cur.firstFrame < 0) cur.firstFrame = if (output.format == format) written else 0
            val songFrame = cur.baseMs * format.rate / 1000 + cur.songFrames
            cur.songFrames += chunk.size / format.frameBytes
            return Step(
                chunk = chunk, volume = cur.volume, mrl = cur.mrl, songFrame = songFrame,
                format = format, epoch = epoch, startNext = startNext,
            )
        }
        if (!cur.ended || finishedSent || cur.mrl == null) return startNext?.let { Step(startNext = it) }
        // The current song's last sample is written.
        val nxt = next
        if (nxt.started && !nxt.failed && nxt.mrl != null) {
            // Hand over: the next song's samples follow at once; the engine adopts it on its load.
            val format = cur.format
            handoverTimeMs = if (format != null && cur.firstFrame >= 0) cur.baseMs + format.msOf(written - cur.firstFrame) else cur.baseMs
            handoverLengthMs = cur.knownLengthMs.takeIf { it > 0 } ?: handoverTimeMs
            current = nxt
            next = cur
            cur.reset(null)
            nxt.adoptable = true
            nxt.baseMs = 0
            finishedSent = false
            CrashLog.info("gapless", "handed over to the next song (${nxt.chunks.size} chunks ready)")
        } else {
            finishedSent = true
        }
        return Step(startNext = startNext, finished = true)
    }

    /** The song on [deck] is within [PRELOAD_LEAD_MS] of its end by libVLC's clock (asked without the lock). */
    private fun nearEnd(deck: PcmDeck): Boolean {
        val length = deck.lengthMs()
        val time = deck.timeMs()
        return length > 0 && time >= 0 && length - time <= PRELOAD_LEAD_MS
    }

    // endregion

    companion object {
        /** How long before the current song's end (by libVLC's clock, ~2 s ahead of what's heard) the next starts decoding. */
        const val PRELOAD_LEAD_MS = 4_000L
        const val FLUSH_WAIT_MS = 1_000L
        const val IDLE_WAIT_MS = 20L
        const val NEAR_END_CHECK_MS = 250L

        private fun now() = System.nanoTime() / 1_000_000

        /** S16N samples times [percent] / 100 (a copy; 100 returns [data] itself). */
        fun scale(data: ByteArray, percent: Int): ByteArray {
            if (percent >= 100) return data
            val out = ByteArray(data.size)
            val little = java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN
            var i = 0
            while (i + 1 < data.size) {
                val lo = if (little) data[i] else data[i + 1]
                val hi = if (little) data[i + 1] else data[i]
                val s = ((hi.toInt() shl 8) or (lo.toInt() and 0xff)) * percent / 100
                val nlo = (s and 0xff).toByte()
                val nhi = ((s shr 8) and 0xff).toByte()
                if (little) {
                    out[i] = nlo
                    out[i + 1] = nhi
                } else {
                    out[i] = nhi
                    out[i + 1] = nlo
                }
                i += 2
            }
            return out
        }

        /**
         * The gapless backend over two players of [vlc] and Java Sound. Libvlc's instance is released with it.
         */
        internal fun create(vlc: LibVlcInstance): GaplessVlcBackend =
            GaplessVlcBackend(JnaPcmDeck(vlc, "a"), JnaPcmDeck(vlc, "b"), JavaSoundOutput(), onRelease = { vlc.release() })
    }
}

/**
 * Whether the gapless prototype ([GaplessVlcBackend]) plays instead of the default libVLC player: off unless the
 * environment variable `YOIN_GAPLESS` or the system property `yoin.gapless` is `1` / `true`.
 */
object GaplessFlag {
    fun enabled(env: (String) -> String? = System::getenv, prop: (String) -> String? = System::getProperty): Boolean =
        listOf(env("YOIN_GAPLESS"), prop("yoin.gapless")).any { it?.trim()?.lowercase() in setOf("1", "true", "yes", "on") }
}
