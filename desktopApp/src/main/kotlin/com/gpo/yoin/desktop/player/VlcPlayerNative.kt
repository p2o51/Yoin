package com.gpo.yoin.desktop.player

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The AV engine's part of [MacPlayerNative] on libVLC (Windows, Linux), so [MacDesktopPlayer]'s queue logic runs on it
 * unchanged ([VlcDesktopPlayer]). It mirrors mac/YoinMacPlayer's AVEngine: a list of URLs (the segment) with a current
 * item, edited in place after the current one (insert / remove / move / replace), `state` every [TICK_MS] while
 * playing and on every change, `ended` past the last item, `looped` when repeat one starts the song over, `error`
 * with the [MacPlayerEvent.NETWORK_PREFIX] when the network failed rather than the song.
 *
 * libVLC plays one media at a time: the next item opens when the current one ends, so songs follow each other with
 * the short gap of opening the next stream (no gapless hand-over, unlike AVQueuePlayer's preloading). The engine
 * tells the backend the next song all along ([VlcBackend.preloadNext]); the gapless prototype ([GaplessVlcBackend],
 * [GaplessFlag]) uses it to start that song early and hand over without a gap.
 *
 * Network failures: VLC's error event carries no reason. A stream that had started playing and then fails, or that
 * ends well before its length (VLC ends a dropped HTTP stream as if it were finished), is a network failure; one that
 * never started is probed ([reachable]: does the server answer at all?) so an offline computer waits and reconnects
 * while a file the server can't send is skipped.
 *
 * MusicKit isn't here: a queue for it fails at once (the songs are skipped with a notice). Now Playing and media keys
 * go to [mediaControls] (System Media Transport Controls on Windows, [WindowsMediaControls]); its Play / Pause / Next /
 * Previous and seeks come back as [MacPlayerEvent.Remote], as the Mac's MPRemoteCommandCenter's do.
 *
 * Every call returns at once and runs on [thread]; events go to the listener from there.
 */
class VlcPlayerNative(
    private val backend: VlcBackend,
    private val thread: VlcThread = VlcThread.single(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** The system's Now Playing entry and media keys (nothing off Windows). */
    private val mediaControls: SystemMediaControls = NoSystemMediaControls,
    /** Whether the server behind [url] answers at all (blocking; called on [VlcThread.background]). */
    private val reachable: (url: String) -> Boolean = ::serverAnswers,
) : MacPlayerNative {
    @Volatile private var listener: ((MacPlayerEvent) -> Unit)? = null

    // Engine state: touched on [thread] only.
    private val urls = ArrayList<String>()
    private var current = -1
    private var generation = 0L
    private var active = false
    private var ended = false
    private var repeatOne = false
    private var volume = 1f
    private var gains: Map<String, Float> = emptyMap()

    /** What the engine was asked for: playing, or paused (AVPlayer's rate; buffering counts as playing). */
    private var wantPlaying = false

    /** The current item reported PLAYING since it was loaded (the stream opened). */
    private var opened = false

    /** Where the current item was loaded (shown until it opens) and the last position seen while it played. */
    private var startMs = 0L
    private var lastMs = 0L

    /** A seek not yet seen in the backend's time: (target, when), so a stale time isn't reported over it. */
    private var seekTarget = -1L
    private var seekAt = 0L

    /** The last item that ended early ((url, position)): ending early again there is its real end, not a drop. */
    private var earlyEnd: Pair<String, Long>? = null
    private var lastKey = ""
    private var ticker: Cancellable? = null
    private var released = false

    init {
        backend.setListener { event -> thread.post { onBackend(event) } }
        mediaControls.setListener { command, positionMs -> thread.post { if (!released) emit(MacPlayerEvent.Remote(command, positionMs)) } }
    }

    override fun setListener(listener: ((MacPlayerEvent) -> Unit)?) {
        this.listener = listener
    }

    private fun emit(event: MacPlayerEvent) {
        try {
            listener?.invoke(event)
        } catch (t: Throwable) {
            System.err.println("[VlcPlayer] event handler failed: $t")
        }
    }

    private inline fun av(engine: MacEngine, crossinline block: () -> Unit) {
        if (engine != MacEngine.AV) return
        thread.post {
            if (released) return@post
            block()
            preloadNext()
        }
    }

    // region MacPlayerNative

    override fun setQueue(engine: MacEngine, generation: Long, items: List<String>, start: Int, positionMs: Long, autoplay: Boolean) {
        if (engine != MacEngine.AV) {
            // No MusicKit off the Mac: the songs fail one by one, and the player skips them with a notice.
            thread.post { emit(MacPlayerEvent.Error(engine, generation, start, "Apple Music plays only on the Mac")) }
            return
        }
        thread.post {
            if (released) return@post
            this.generation = generation
            urls.clear()
            urls += items
            // A new queue starts without repeat one; the JVM turns it on again after loading a repeat-one segment.
            repeatOne = false
            // [earlyEnd] stays: a reconnect loads the song again as a new queue.
            active = urls.isNotEmpty()
            if (!active) {
                backend.stop()
                current = -1
                stopTicker()
                return@post
            }
            load(start.coerceIn(0, urls.size - 1), positionMs.coerceAtLeast(0), autoplay)
            startTicker()
            preloadNext()
        }
    }

    override fun play(engine: MacEngine) = av(engine) {
        if (!active) return@av
        if (ended || current < 0) {
            // Finished: start the segment again from its last item (as AVEngine does).
            load(urls.size - 1, 0, autoplay = true)
            return@av
        }
        backend.play()
        wantPlaying = true
        tick(force = true)
    }

    override fun pause(engine: MacEngine) = av(engine) {
        if (!active) return@av
        backend.pause()
        wantPlaying = false
        tick(force = true)
    }

    override fun stop(engine: MacEngine) = av(engine) {
        active = false
        repeatOne = false
        wantPlaying = false
        backend.stop()
        urls.clear()
        current = -1
        stopTicker()
    }

    override fun skipTo(engine: MacEngine, index: Int) = av(engine) {
        if (!active || index !in urls.indices) return@av
        load(index, 0, autoplay = true)
    }

    override fun seek(engine: MacEngine, positionMs: Long) = av(engine) {
        if (!active || current < 0 || ended) return@av
        val p = positionMs.coerceAtLeast(0)
        if (opened) {
            backend.seek(p)
            seekTarget = p
            seekAt = clock()
            lastMs = p
        } else {
            // Not open yet: open it again at the new point.
            load(current, p, wantPlaying)
            return@av
        }
        tick(force = true)
    }

    override fun setVolume(engine: MacEngine, volume: Float) = av(engine) {
        this.volume = volume.coerceIn(0f, 1f)
        applyVolume()
    }

    override fun endAfterCurrent(engine: MacEngine) = av(engine) {
        if (!active || current < 0) return@av
        repeatOne = false
        while (urls.size > current + 1) urls.removeAt(urls.size - 1)
    }

    override fun insert(engine: MacEngine, index: Int, items: List<String>) = av(engine) {
        if (!active || items.isEmpty()) return@av
        val at = index.coerceIn(0, urls.size)
        urls.addAll(at, items)
        if (at <= current) current += items.size
        ended = false
    }

    override fun remove(engine: MacEngine, index: Int, count: Int) = av(engine) {
        if (!active || count <= 0 || index !in urls.indices) return@av
        val end = minOf(urls.size, index + count)
        if (current in index until end) return@av
        repeat(end - index) { urls.removeAt(index) }
        if (current >= end) current -= end - index
    }

    override fun move(engine: MacEngine, from: Int, to: Int) = av(engine) {
        if (!active || from !in urls.indices || to !in urls.indices || from == to || from == current || to == current) return@av
        urls.add(to, urls.removeAt(from))
        if (from < current && to > current) current-- else if (from > current && to < current) current++
    }

    override fun replaceAfter(engine: MacEngine, index: Int, items: List<String>) = av(engine) {
        if (!active || current < 0) return@av
        val at = index.coerceIn(current + 1, maxOf(current + 1, urls.size))
        while (urls.size > at) urls.removeAt(urls.size - 1)
        urls += items
        ended = false
    }

    override fun setRepeatOne(engine: MacEngine, on: Boolean) = av(engine) {
        repeatOne = on
        if (active) ended = false
    }

    override fun setGains(gains: Map<String, Float>) = thread.post {
        this.gains = gains
        applyVolume()
        preloadNext()
    }

    // Now Playing / media keys: the system's controls (SMTC on Windows), as NowPlaying.swift on the Mac.
    override fun setNowPlaying(info: NowPlayingInfo) = mediaControls.show(info)
    override fun updateNowPlaying(positionMs: Long, durationMs: Long?, playing: Boolean) = mediaControls.update(positionMs, durationMs, playing)
    override fun clearNowPlaying() = mediaControls.clear()
    override fun setRemoteCommandsEnabled(enabled: Boolean) = mediaControls.setEnabled(enabled)

    // endregion

    /** Stops playback and frees libVLC (after [MacDesktopPlayer.release]); nothing works afterwards. */
    fun release() {
        thread.post {
            if (released) return@post
            released = true
            active = false
            stopTicker()
            mediaControls.setListener(null)
            mediaControls.clear()
            backend.setListener(null)
            runCatching { backend.stop() }
            runCatching { backend.release() }
            thread.shutdown()
        }
    }

    // region engine

    private fun load(index: Int, positionMs: Long, autoplay: Boolean) {
        current = index
        ended = false
        opened = false
        startMs = positionMs
        lastMs = positionMs
        seekTarget = -1
        wantPlaying = autoplay
        lastKey = ""
        applyVolume()
        backend.load(urls[index], positionMs, autoplay)
        tick(force = true)
    }

    private fun onBackend(event: VlcBackend.Event) {
        if (released || !active || current < 0) return
        onBackendEvent(event)
        preloadNext()
    }

    private fun onBackendEvent(event: VlcBackend.Event) {
        when (event) {
            VlcBackend.Event.PLAYING -> {
                opened = true
                // Paused while it was still opening: libVLC starts anyway, so pause it now.
                if (!wantPlaying) backend.pause()
                // The audio output may only exist now: give it the volume again.
                applyVolume()
                tick(force = true)
            }
            VlcBackend.Event.PAUSED -> tick(force = true)
            VlcBackend.Event.FINISHED -> finished()
            VlcBackend.Event.ERROR -> failed()
        }
    }

    private fun finished() {
        val url = urls[current]
        val length = backend.lengthMs()
        if (isRemote(url) && opened && length > 0 && lastMs < length - EARLY_END_MS) {
            val last = earlyEnd
            if (last == null || last.first != url || abs(last.second - lastMs) > EARLY_END_MS) {
                // A dropped HTTP stream ends like a finished one: carry on from here once the network is back.
                earlyEnd = url to lastMs
                wantPlaying = false
                emit(MacPlayerEvent.Error(MacEngine.AV, generation, current, "${MacPlayerEvent.NETWORK_PREFIX}the stream ended at ${lastMs / 1000} s of ${length / 1000} s"))
                return
            }
        }
        when {
            repeatOne -> {
                load(current, 0, autoplay = true)
                emit(MacPlayerEvent.Looped(MacEngine.AV, generation))
            }
            current + 1 < urls.size -> load(current + 1, 0, autoplay = true)
            else -> {
                ended = true
                wantPlaying = false
                lastMs = maxOf(lastMs, length)
                tick(force = true)
                emit(MacPlayerEvent.Ended(MacEngine.AV, generation))
            }
        }
    }

    private fun failed() {
        val index = current
        val url = urls[index]
        val gen = generation
        wantPlaying = false
        tick(force = true)
        when {
            !isRemote(url) -> emit(MacPlayerEvent.Error(MacEngine.AV, gen, index, "VLC can't play this file"))
            opened -> emit(MacPlayerEvent.Error(MacEngine.AV, gen, index, "${MacPlayerEvent.NETWORK_PREFIX}the stream failed"))
            else -> thread.background {
                val network = !runCatching { reachable(url) }.getOrDefault(false)
                thread.post {
                    if (released || gen != generation || urls.getOrNull(index) != url) return@post
                    val message = if (network) "${MacPlayerEvent.NETWORK_PREFIX}the server can't be reached" else "VLC can't play this stream"
                    emit(MacPlayerEvent.Error(MacEngine.AV, gen, index, message))
                }
            }
        }
    }

    /** libVLC's volume: the app's volume times the current song's ReplayGain (≤ 1, as on the Mac). */
    private fun applyVolume() {
        backend.setVolume(volumePercent(urls.getOrNull(current)))
    }

    private fun volumePercent(url: String?): Int {
        val gain = url?.let { gains[gainKey(it)] }?.coerceAtMost(1f) ?: 1f
        return (volume * gain * 100f).roundToInt().coerceIn(0, 100)
    }

    /**
     * Tells the backend the song that comes after the current one (repeat one: the same song again), with its volume,
     * so a gapless backend can start it before this one ends. Nothing while stopped, finished or not playing a queue.
     */
    private fun preloadNext() {
        val next = when {
            released || !active || ended || current < 0 -> null
            repeatOne -> urls.getOrNull(current)
            else -> urls.getOrNull(current + 1)
        }
        backend.preloadNext(next, volumePercent(next))
    }

    private fun startTicker() {
        if (ticker == null) ticker = thread.every(TICK_MS) { if (!released) tick(force = false) }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    /** Sends `state`: every tick while playing, otherwise only when something changed (or [force]). */
    private fun tick(force: Boolean) {
        if (!active || current < 0) return
        val playing = wantPlaying && !ended
        val position = positionNow()
        val duration = backend.lengthMs().takeIf { it > 0 }
        val key = "$playing|$current|$duration"
        if (!force && !playing && key == lastKey) return
        lastKey = key
        emit(MacPlayerEvent.State(MacEngine.AV, generation, playing, current, position, duration, redactQuery(urls[current])))
    }

    private fun positionNow(): Long {
        if (ended) return lastMs
        if (!opened) return startMs
        val t = backend.timeMs()
        if (seekTarget >= 0) {
            // libVLC applies a seek a little later: until its time gets there, the target is the position.
            if (t >= 0 && abs(t - seekTarget) <= SEEK_SLACK_MS || clock() - seekAt > SEEK_WAIT_MS) {
                seekTarget = -1
            } else {
                return seekTarget
            }
        }
        if (t >= 0) lastMs = t
        return lastMs
    }

    // endregion

    companion object {
        const val TICK_MS = 500L

        /** Ending this far before the stream's length is a drop, not its end. */
        const val EARLY_END_MS = 5_000L
        const val SEEK_SLACK_MS = 1_500L
        const val SEEK_WAIT_MS = 2_000L

        fun isRemote(url: String): Boolean = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

        /** Subsonic stream URLs carry auth params; the JVM only needs the path to tell items apart. */
        fun redactQuery(url: String): String = url.substringBefore('?')

        /** The ReplayGain table's key for [url]: the Subsonic `id` query parameter, else the whole URL (AVEngine's rule). */
        fun gainKey(url: String): String {
            val query = url.substringAfter('?', "")
            return query.split('&').firstOrNull { it.startsWith("id=") }?.substringAfter("id=")
                ?.let { runCatching { java.net.URLDecoder.decode(it, Charsets.UTF_8) }.getOrDefault(it) }
                ?: url
        }

        private val probeClient by lazy {
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()
        }

        /**
         * Whether the server of [url] answers anything at all: a HEAD of its root (not the stream itself, which carries the
         * account's auth and could count as a play). Any HTTP status is an answer; a failed connection is not.
         */
        fun serverAnswers(url: String): Boolean = runCatching {
            val u = URI(url)
            val root = URI(u.scheme, null, u.host, u.port, "/", null, null)
            val req = HttpRequest.newBuilder(root).timeout(Duration.ofSeconds(5)).method("HEAD", HttpRequest.BodyPublishers.noBody()).build()
            probeClient.send(req, HttpResponse.BodyHandlers.discarding())
            true
        }.getOrDefault(false)
    }
}
