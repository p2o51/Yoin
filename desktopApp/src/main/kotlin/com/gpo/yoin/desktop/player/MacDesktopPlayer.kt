package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.data.StreamQuality
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** A scheduled block that can still be called off. */
fun interface Cancellable {
    fun cancel()
}

/**
 * The Mac player: routes each track to a native engine by [DesktopSource] —
 * APPLE_MUSIC → MusicKit's ApplicationMusicPlayer, SUBSONIC → AVQueuePlayer on [DesktopTrack.streamUrl],
 * SPOTIFY_CONNECT → not yet (reports an error) — and keeps the system's Now Playing entry and the
 * media keys in step.
 *
 * Mixed queues: the JVM owns the queue. Each engine gets the *segment* around the current track — the
 * contiguous run of tracks it can play — so it moves between them itself (gapless on AVQueuePlayer,
 * MusicKit's own transitions). When an engine runs off the end of its segment, the next segment loads
 * on whichever engine it needs. A generation number on every native queue drops stale events.
 *
 * Play modes are the JVM's too: shuffle reorders the queue (the original order is kept to go back to),
 * repeat one loads a one-track segment that the engine plays again by itself ([MacPlayerNative.setRepeatOne],
 * [MacPlayerEvent.Looped]: no reload, no gap), and every mode but REPEAT_OFF starts the queue over after its last
 * track. A mode change mid-song rewrites what follows the current track in place ([MacPlayerNative.replaceAfter], on
 * either engine): the song plays on, the next one comes from the new order, and an unchanged next song keeps what it
 * preloaded, so the hand-over stays gapless. A segment that already refused an edit (MusicKit) asks the engine to end
 * after the current track instead ([MacPlayerNative.endAfterCurrent]).
 *
 * Queue edits (Play next, Add to queue, remove, move, clear, [PlayQueue]'s rules) change the JVM's queue first and
 * then the loaded segment in place — [MacPlayerNative.insert] / [MacPlayerNative.remove] / [MacPlayerNative.move] —
 * so the song that is playing never stops or jumps. An edit the segment's engine can't take (a song for the other
 * engine lands inside the segment) cuts the segment at that point instead: the engine plays up to it and the JVM
 * loads what follows from its queue. Edits behind the current track only narrow the segment.
 *
 * Subsonic streams ([MacStreams]): each song's URL is built as it loads, at the chosen quality, transcoded when
 * AVFoundation can't play the file. A song that can't be played is skipped with a notice ([PlayerNotice.Skipped]);
 * after [MAX_FAILURES_IN_A_ROW] in a row the player stops ([PlayerNotice.Stopped]). A stream that drops (the
 * network, the Mac waking) or stalls for [STALL_MS] isn't a broken song: the player waits ([DesktopPlaybackState.
 * reconnecting]) and loads it again at its position, sooner first and then every [RETRY_DELAYS_MS] last, until it
 * plays or the user does something else.
 *
 * Thread-safe: public calls and native events serialize on one lock; native calls never block.
 *
 * Not only the Mac's: on Windows and Linux the same queue logic drives libVLC ([VlcDesktopPlayer] over
 * [VlcPlayerNative], which plays the AV engine's part), so both platforms keep one set of queue rules.
 */
class MacDesktopPlayer(
    private val native: MacPlayerNative,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val random: Random = Random.Default,
    /** Which Subsonic files the engine decodes as they are (the rest are transcoded, [MacStreams.plan]): AVFoundation's here. */
    private val playable: (suffix: String?, contentType: String?) -> Boolean = MacStreams::avPlayable,
    /** Runs a block after a delay on another thread (the reconnect retries); tests run it by hand. */
    private val schedule: (delayMs: Long, block: () -> Unit) -> Cancellable = { d, b -> scheduleOnTimer(d, b) },
) : DesktopPlayer {
    private val lock = Any()
    private val _state = MutableStateFlow(DesktopPlaybackState())
    override val state: StateFlow<DesktopPlaybackState> = _state.asStateFlow()

    /**
     * The queue slice [start, end) currently loaded on [engine]; the engine's item i is queue index [base] + i.
     * [base] differs from [start] only after a play-mode change cut the native queue down to the current track.
     */
    internal data class Segment(
        val engine: MacEngine,
        val start: Int,
        val end: Int,
        val base: Int = start,
        /** The engine cut its queue after the current item ([MacPlayerEvent.Cut]): it takes no more inserts. */
        val sealed: Boolean = false,
    )

    internal var segment: Segment? = null
        private set
    private var generation = 0L
    private var volume = 1f
    private var mode = PlayMode.REPEAT_OFF
    /** The queue (play order, shuffle's way back, entry ids); [_state] mirrors it. */
    private var pq = PlayQueue()
    private var nextEntryId = 1L
    /** The active segment played to its end and the queue has nothing after it. */
    private var finished = false
    private var released = false
    private var nowPlaying: NowPlayingSnapshot? = null
    private var quality: StreamQuality = StreamQuality.Original
    /** Songs kept on this computer, played from their file ([LocalAudio]); null = always the stream. */
    private var localAudio: LocalAudio? = null
    private var replayGainMode: ReplayGainMode = ReplayGainMode.DEFAULT
    /** The gain table last sent to the AV engine (sent again only when it changes). */
    private var sentGains: Map<String, Float>? = null
    private val _notices = MutableSharedFlow<PlayerNotice>(extraBufferCapacity = 16)
    override val notices: Flow<PlayerNotice> = _notices.asSharedFlow()

    @Volatile
    private var remoteHandler: ((RemoteCommand, Long) -> Boolean)? = null

    override fun interceptRemoteCommands(handler: ((command: RemoteCommand, positionMs: Long) -> Boolean)?) {
        remoteHandler = handler
    }

    /** Songs in a row that couldn't be played. */
    private var failures = 0

    /** The current song was loaded again after MusicKit dropped its request ([superseded]); until the next one. */
    private var supersededReloaded = false

    /**
     * The entry (id) the last skip inside the loaded segment asked the engine for, until the engine reports it
     * (YOI-138); null when settled. Until then the engine's state for any other item is from before the skip (a tick
     * already on its way, an older request MusicKit is still finishing) and is dropped: it would move the queue index
     * back, and next / previous clicked meanwhile would step from the wrong song. The user's last click wins.
     */
    private var skipTarget: Long? = null
    private var skipAt = 0L

    /** The skip was asked for again once ([SKIP_SETTLE_MS] passed with the engine elsewhere). */
    private var skipRetried = false

    /**
     * Where an engine's failures are written: stderr, which the app copies into its log (CrashLog, redacted), so a
     * "Can't play" toast always leaves the reason behind. The native engines' own stderr doesn't reach that log.
     */
    internal var log: (String) -> Unit = { System.err.println(it) }

    /** Entries ahead that failed while preloading (entry id → the engine's message): handled once they're reached. */
    private val failedAhead = HashMap<Long, String>()
    private var retry: Cancellable? = null
    private var retryAttempt = 0

    /** The stall watch: where the current song was last seen moving, and when. */
    private var watchIndex = -1
    private var watchPos = 0L
    private var watchAt = 0L
    private var watchPlaying = false

    private data class NowPlayingSnapshot(
        val index: Int,
        val trackId: String,
        val playing: Boolean,
        val positionMs: Long,
        val sampledAtMs: Long,
        val durationMs: Long?,
    )

    init {
        native.setListener(::onEvent)
        native.setRemoteCommandsEnabled(true)
    }

    // region DesktopPlayer

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long) = locked {
        failures = 0
        supersededReloaded = false
        if (queue.isEmpty()) {
            cancelRetry()
            stopEngine()
            pq = PlayQueue()
            _state.value = DesktopPlaybackState(playMode = mode, volume = volume)
            syncNowPlaying()
            return@locked
        }
        pq = PlayQueue.of(queue, startIndex) { nextEntryId++ }.let { if (mode.shuffle) it.shuffled(random) else it }
        _state.value = DesktopPlaybackState(playMode = mode, volume = volume).withQueue()
        segment = segment?.copy(start = 0, end = 0) // the old slice is meaningless for the new queue
        load(pq.index, positionMs.coerceAtLeast(0), autoplay = true)
    }

    override fun pause() = locked {
        val s = _state.value
        if (s.current == null) return@locked
        if (s.reconnecting) cancelRetry() // resume loads the song again where it stopped
        segment?.let { native.pause(it.engine) }
        setState { it.copy(isPlaying = false, positionMs = positionNow(), positionSampledAtMs = clock(), reconnecting = false) }
        syncNowPlaying()
    }

    override fun resume() = locked {
        val s = _state.value
        if (s.current == null) return@locked
        val seg = segment
        when {
            finished -> load(s.index, 0, autoplay = true)
            seg == null || s.reconnecting -> load(s.index, s.positionMs, autoplay = true)
            else -> {
                native.play(seg.engine)
                setState { it.copy(isPlaying = true, positionSampledAtMs = clock(), error = null) }
                syncNowPlaying()
            }
        }
    }

    override fun togglePlayPause() = locked {
        if (_state.value.isPlaying) pause() else resume()
    }

    /** The next track in play order; after the last, the first again unless the mode is REPEAT_OFF. */
    override fun next() = locked {
        val s = _state.value
        if (s.current == null) return@locked
        when {
            s.index + 1 < s.queue.size -> skipToIndex(s.index + 1)
            mode.loops -> skipToIndex(0)
        }
    }

    /**
     * Restarts the track when more than 3 s in (or on the first track with REPEAT_OFF), else goes to the
     * previous one (from the first, to the last when the queue loops).
     */
    override fun previous() = locked {
        val s = _state.value
        if (s.current == null) return@locked
        when {
            positionNow() > RESTART_THRESHOLD_MS || (s.index == 0 && !mode.loops) -> seekTo(0)
            s.index == 0 -> skipToIndex(s.queue.size - 1)
            else -> skipToIndex(s.index - 1)
        }
    }

    override fun seekTo(positionMs: Long) = locked {
        val s = _state.value
        if (s.current == null) return@locked
        val p = positionMs.coerceAtLeast(0).let { p -> s.durationMs?.let { p.coerceAtMost(it) } ?: p }
        val seg = segment
        if (seg != null && !finished && !s.reconnecting) native.seek(seg.engine, p)
        watchIndex = -1
        setState { it.copy(positionMs = p, positionSampledAtMs = clock()) }
        syncNowPlaying()
    }

    /** 0…1. Applies to AVQueuePlayer; MusicKit's ApplicationMusicPlayer follows the system volume only. */
    override fun setVolume(volume: Float) = locked {
        this.volume = volume.coerceIn(0f, 1f)
        native.setVolume(MacEngine.AV, this.volume)
        setState { it.copy(volume = this.volume) }
    }

    override fun setPlayMode(mode: PlayMode) = locked {
        val old = this.mode
        if (mode == old) return@locked
        this.mode = mode
        val s = _state.value
        if (s.current == null) {
            pq = pq.copy(original = null)
            setState { it.copy(playMode = mode) }
            return@locked
        }
        if (mode.shuffle && !old.shuffle) {
            pq = pq.shuffled(random)
        } else if (!mode.shuffle && old.shuffle) {
            pq = pq.unshuffled()
        }
        val index = pq.index
        setState { it.copy(index = index, playMode = mode) }
        nowPlaying = nowPlaying?.copy(index = index)
        val seg = segment ?: return@locked
        if (finished) return@locked
        val engineCurrent = s.index - seg.base
        if (!seg.sealed) {
            // Gapless: what follows the song is rewritten in place for the new order (nothing for repeat one, which
            // the engine plays again by itself); an unchanged next song keeps what it preloaded.
            val end = if (mode.repeatOne) index + 1 else runEnd(_state.value.queue, index, seg.engine)
            native.replaceAfter(seg.engine, engineCurrent + 1, (index + 1 until end).map { sentItem(_state.value.queue[it]) })
            segment = Segment(seg.engine, start = index, end = end, base = index - engineCurrent)
        } else {
            // A segment that already refused an edit: end after this track, and go on from there.
            native.endAfterCurrent(seg.engine)
            segment = Segment(seg.engine, start = index, end = index + 1, base = index - engineCurrent, sealed = true)
        }
        if (mode.repeatOne != old.repeatOne) native.setRepeatOne(seg.engine, mode.repeatOne)
    }

    override fun setStreamQuality(quality: StreamQuality) = locked {
        this.quality = quality
    }

    override fun setLocalAudio(local: LocalAudio?) = locked {
        localAudio = local
    }

    /** Volume leveling: the new gains go to the AV engine now, so the song playing and the preloaded ones follow. */
    override fun setReplayGainMode(mode: ReplayGainMode) = locked {
        replayGainMode = mode
        sendGains()
    }

    /**
     * The queue's ReplayGain table ([ReplayGainRules.table]: Android's rules, the Mac's ≤ 1 limit) to the AV engine,
     * when it changed. Keyed by song id, so it holds whatever the engine has or will be given from this queue.
     */
    private fun sendGains() {
        val byId = ReplayGainRules.table(pq.tracks, replayGainMode)
        // A song played from its file is looked up by the file's URI (no `id` on it): the same gain under that key.
        val local = localAudio
        val table = if (local == null || byId.isEmpty()) {
            byId
        } else {
            byId + pq.tracks.mapNotNull { t ->
                val v = byId[t.id] ?: return@mapNotNull null
                if (engineFor(t) != MacEngine.AV) return@mapNotNull null
                itemFor(t).takeUnless { it.startsWith("http", ignoreCase = true) }?.let { it to v }
            }
        }
        if (table == sentGains) return
        sentGains = table
        native.setGains(table)
    }

    override fun release() = locked {
        if (released) return@locked
        cancelRetry()
        stopEngine()
        native.clearNowPlaying()
        native.setRemoteCommandsEnabled(false)
        native.setListener(null)
        released = true
    }

    override fun fill(known: Map<String, DesktopTrack>) = locked {
        val before = pq.current?.track
        val filled = pq.fill(known)
        if (released || filled === pq) return@locked
        pq = filled
        setState { it.copy(durationMs = it.durationMs ?: pq.current?.track?.durationMs) }
        // The system shows the song that plays: told anew when it is the one that got something.
        if (pq.current?.track != before) {
            nowPlaying = null
            syncNowPlaying()
        }
    }

    override fun playNext(tracks: List<DesktopTrack>) = locked { insert(tracks, next = true) }

    override fun addToQueue(tracks: List<DesktopTrack>) = locked { insert(tracks, next = false) }

    override fun removeAt(index: Int) = locked {
        if (!pq.canRemove(index)) return@locked
        segmentRemoved(index)
        pq = pq.removeAt(index)
        setState { it }
    }

    override fun move(from: Int, to: Int) = locked {
        if (!pq.canMove(from, to)) return@locked
        val track = pq.entries[from].track
        pq = pq.move(from, to)
        val seg = segment
        if (seg != null && !finished && !seg.sealed && from < seg.end && to < seg.end) {
            // Both inside the loaded run (and after the current track): the engine reorders its own queue.
            native.move(seg.engine, from - seg.base, to - seg.base)
        } else {
            segmentRemoved(from)
            segmentInserted(to, listOf(track))
        }
        setState { it }
    }

    override fun clearQueued() = locked {
        // Highest first, a run at a time: each removal leaves the indexes below it as they were.
        val gone = pq.queuedAfterCurrent()
        if (gone.isEmpty()) return@locked
        var runEnd = gone.first()
        var runStart = runEnd
        fun flush() {
            segmentRemoved(runStart, runEnd - runStart + 1)
            repeat(runEnd - runStart + 1) { pq = pq.removeAt(runStart) }
        }
        for (i in gone.drop(1)) {
            if (i == runStart - 1) runStart = i else {
                flush()
                runEnd = i
                runStart = i
            }
        }
        flush()
        setState { it }
    }

    // endregion

    /**
     * Play next / Add to queue. With nothing loaded the songs become the queue without starting (Android adds them
     * to an idle player); play starts them.
     */
    private fun insert(tracks: List<DesktopTrack>, next: Boolean) {
        if (tracks.isEmpty()) return
        val added = tracks.map { QueueEntry(nextEntryId++, it, queued = true) }
        if (pq.current == null) {
            stopEngine()
            pq = PlayQueue(added, 0, null)
            val first = added.first().track
            _state.value = DesktopPlaybackState(
                playMode = mode, volume = volume, durationMs = first.durationMs, positionSampledAtMs = clock(),
                error = if (engineFor(first) == null) unplayableReason(first) else null,
            ).withQueue()
            syncNowPlaying()
            return
        }
        val at = pq.insertionIndex(next)
        pq = pq.insert(at, added)
        sendGains()
        segmentInserted(at, tracks)
        setState { it }
    }

    /**
     * The loaded segment after [tracks] went into the queue at [at] (after the current track): the engine takes them
     * in place when they are its kind and land inside (or at the end of) its run; songs for the other engine inside
     * the run cut it there. Repeat one keeps its one-track segment.
     */
    private fun segmentInserted(at: Int, tracks: List<DesktopTrack>) {
        val seg = segment ?: return
        if (finished || at > seg.end || at < seg.start) return
        if (!mode.repeatOne && !seg.sealed && tracks.all { engineFor(it) == seg.engine }) {
            native.insert(seg.engine, at - seg.base, tracks.map { sentItem(it) })
            segment = seg.copy(end = seg.end + tracks.size)
        } else if (at < seg.end) {
            native.remove(seg.engine, at - seg.base, seg.end - at)
            segment = seg.copy(end = at)
        }
    }

    /**
     * The loaded segment as [count] entries from [at] leave the queue (never the current one; called before [pq]
     * drops them). Ahead of the current
     * track the engine drops them; behind it the segment just starts after them (those items stay in the engine
     * but are no longer addressed: going back to them reloads), so the engine's playing item is never touched.
     */
    private fun segmentRemoved(at: Int, count: Int = 1) {
        val seg = segment ?: return
        val index = pq.index
        segment = when {
            at >= seg.end -> seg
            at + count <= seg.start -> seg.copy(start = seg.start - count, end = seg.end - count, base = seg.base - count)
            at < index -> seg.copy(start = at, end = seg.end - count, base = seg.base - count)
            else -> {
                val n = minOf(count, seg.end - at)
                if (!finished) native.remove(seg.engine, at - seg.base, n)
                seg.copy(end = seg.end - n)
            }
        }
    }

    /** Plays queue item [index] from its start. */
    override fun skipToIndex(index: Int) = locked {
        val s = _state.value
        if (index !in s.queue.indices) return@locked
        supersededReloaded = false
        val seg = segment
        if (seg != null && !finished && !s.reconnecting && index in seg.start until seg.end) {
            if (skipTarget != null) {
                log("[MacPlayer] ${seg.engine} skip to $index before the last one settled (now at ${s.index})")
            }
            skipTarget = pq.entries[index].id
            skipAt = clock()
            skipRetried = false
            native.skipTo(seg.engine, index - seg.base)
            watchIndex = -1
            setState {
                it.copy(
                    index = index, isPlaying = true, positionMs = 0, positionSampledAtMs = clock(),
                    durationMs = it.queue[index].durationMs, error = null,
                )
            }
            syncNowPlaying()
        } else {
            load(index, 0, autoplay = true)
        }
        if (index == s.index) setState { it.copy(playSerial = it.playSerial + 1) }
    }

    private fun load(index: Int, positionMs: Long, autoplay: Boolean, reconnecting: Boolean = false) {
        if (!reconnecting) cancelRetry()
        val queue = _state.value.queue
        val track = queue[index]
        generation++
        finished = false
        skipTarget = null
        failedAhead.clear()
        watchIndex = -1
        val seg = segmentAround(queue, index, single = mode.repeatOne)
        if (seg == null) {
            stopEngine()
            setState {
                it.copy(
                    index = index, isPlaying = false, positionMs = 0, positionSampledAtMs = clock(),
                    durationMs = track.durationMs, error = unplayableReason(track), reconnecting = false,
                )
            }
            syncNowPlaying()
            return
        }
        segment?.takeIf { it.engine != seg.engine }?.let { native.stop(it.engine) }
        segment = seg
        sentItems.clear()
        val items = (seg.start until seg.end).map { sentItem(queue[it]) }
        if (seg.engine == MacEngine.AV) {
            native.setVolume(MacEngine.AV, volume)
            // Before the items: each one gets its gain as it is made.
            sendGains()
        }
        native.setQueue(seg.engine, generation, items, index - seg.start, positionMs, autoplay)
        // Repeat one: the engine plays the song again by itself (no reload at its end).
        if (mode.repeatOne) native.setRepeatOne(seg.engine, true)
        setState {
            it.copy(
                index = index, isPlaying = autoplay, positionMs = positionMs, positionSampledAtMs = clock(),
                durationMs = track.durationMs, error = null, reconnecting = reconnecting,
            )
        }
        syncNowPlaying()
    }

    private fun stopEngine() {
        segment?.let { native.stop(it.engine) }
        segment = null
        skipTarget = null
        generation++
    }

    private fun onEvent(event: MacPlayerEvent) = locked {
        if (released) return@locked
        when (event) {
            is MacPlayerEvent.Remote -> if (remoteHandler?.invoke(event.command, event.positionMs) != true) when (event.command) {
                RemoteCommand.PLAY -> resume()
                RemoteCommand.PAUSE -> pause()
                RemoteCommand.TOGGLE -> togglePlayPause()
                RemoteCommand.NEXT -> next()
                RemoteCommand.PREVIOUS -> previous()
                RemoteCommand.SEEK -> seekTo(event.positionMs)
            }
            is MacPlayerEvent.State -> {
                val seg = current(event.engine, event.generation) ?: return@locked
                if (finished) return@locked
                val queue = _state.value.queue
                val index = if (event.index >= 0) seg.base + event.index else _state.value.index
                if (index !in queue.indices || index !in seg.start until seg.end) return@locked
                if (beforeSkip(seg, index)) return@locked
                // A song that failed while it was preloading, now reached: deal with it as the current one.
                failedAhead.remove(pq.entries.getOrNull(index)?.id)?.let { message ->
                    setState { it.copy(index = index) }
                    failCurrent(message)
                    return@locked
                }
                if (watchStalled(seg.engine, index, event.playing, event.positionMs)) {
                    setState { it.copy(index = index) }
                    reconnect(event.positionMs)
                    return@locked
                }
                if (event.playing && event.positionMs >= PLAYED_MS && index == _state.value.index) {
                    failures = 0
                    supersededReloaded = false
                    if (_state.value.reconnecting && event.positionMs > _state.value.positionMs) {
                        retryAttempt = 0
                        setState { it.copy(reconnecting = false) }
                    }
                }
                setState {
                    it.copy(
                        index = index,
                        isPlaying = event.playing,
                        positionMs = event.positionMs,
                        positionSampledAtMs = clock(),
                        durationMs = event.durationMs ?: queue[index].durationMs,
                        error = if (index != it.index) null else it.error,
                    )
                }
                syncNowPlaying()
            }
            is MacPlayerEvent.Ended -> {
                val seg = current(event.engine, event.generation) ?: return@locked
                if (skipTarget != null && clock() - skipAt < SKIP_SETTLE_MS) {
                    // The song before the skip ran out as the skip went in: the skip decides where to go.
                    log("[MacPlayer] ${event.engine} ended while a skip to ${_state.value.index} was settling: ignored")
                    return@locked
                }
                val size = _state.value.queue.size
                val before = _state.value.index
                fun again(index: Int) {
                    load(index, 0, autoplay = true)
                    if (index == before) setState { it.copy(playSerial = it.playSerial + 1) }
                }
                when {
                    mode.repeatOne -> again(seg.end - 1)
                    seg.end < size -> again(seg.end)
                    mode.loops && size > 0 -> again(0)
                    else -> {
                        finished = true
                        setState {
                            it.copy(
                                index = seg.end - 1, isPlaying = false,
                                positionMs = it.durationMs ?: it.positionMs, positionSampledAtMs = clock(),
                            )
                        }
                        syncNowPlaying()
                    }
                }
            }
            is MacPlayerEvent.Looped -> {
                // Repeat one: the engine started the song over by itself. A new play of it (the scrobbler counts it).
                current(event.engine, event.generation) ?: return@locked
                if (finished) return@locked
                watchIndex = -1
                setState { it.copy(positionMs = 0, positionSampledAtMs = clock(), playSerial = it.playSerial + 1, error = null) }
                syncNowPlaying()
            }
            is MacPlayerEvent.Cut -> {
                // The engine refused an edit and now ends after its current item: go on from the JVM's queue then.
                val seg = current(event.engine, event.generation) ?: return@locked
                if (!finished && pq.index in seg.start until seg.end) segment = seg.copy(end = pq.index + 1, sealed = true)
            }
            is MacPlayerEvent.Error -> {
                val seg = current(event.engine, event.generation)
                if (seg == null || finished) {
                    log("[MacPlayer] ${event.engine} error (ignored: ${if (seg == null) "stale queue ${event.generation}" else "finished"}): ${event.message}")
                    return@locked
                }
                val failed = if (event.index >= 0) seg.base + event.index else _state.value.index
                if (event.superseded) {
                    superseded(failed, event.message)
                    return@locked
                }
                if (failed != _state.value.index) {
                    // A song ahead failed while it was preloading: dealt with when it's reached.
                    log("[MacPlayer] ${event.engine} error ahead at ${failed} (${who(_state.value.queue.getOrNull(failed))}): ${event.message}")
                    pq.entries.getOrNull(failed)?.let { failedAhead[it.id] = event.message }
                    return@locked
                }
                failCurrent(event.message)
            }
        }
    }

    /**
     * The current song failed. A network failure waits and loads it again ([reconnect]); anything else skips to the
     * next song with a notice, or stops after [MAX_FAILURES_IN_A_ROW] in a row (or with nothing left to play). A
     * song the account's content restrictions held back says so in its notice. [message] is the engine's
     * ([MacPlayerEvent.Error.message], its prefixes included).
     */
    private fun failCurrent(message: String) {
        val network = message.startsWith(MacPlayerEvent.NETWORK_PREFIX)
        val restricted = message.startsWith(MacPlayerEvent.RESTRICTED_PREFIX)
        val unavailableIn = MacPlayerEvent.unavailableIn(message)
        val s = _state.value
        val track = s.current ?: return
        val what = "[MacPlayer] ${segment?.engine} can't play ${s.index} (${who(track)}): $message"
        if (network) {
            log("$what — network: reconnecting")
            reconnect(s.positionMs)
            return
        }
        failures++
        val next = when {
            s.index + 1 < s.queue.size -> s.index + 1
            mode.loops && s.queue.size > 1 -> 0
            else -> -1
        }
        if (failures >= MAX_FAILURES_IN_A_ROW || next < 0) {
            log("$what — stopped ($failures in a row, ${s.queue.size} in the queue)")
            val count = failures
            failures = 0
            cancelRetry()
            stopEngine()
            setState {
                it.copy(
                    isPlaying = false, error = message, positionMs = 0, positionSampledAtMs = clock(), reconnecting = false,
                )
            }
            syncNowPlaying()
            _notices.tryEmit(PlayerNotice.Stopped(track, count, restricted, unavailableIn))
            return
        }
        log("$what — skipped to $next")
        _notices.tryEmit(PlayerNotice.Skipped(track, restricted, unavailableIn))
        load(next, 0, autoplay = true)
    }

    /**
     * MusicKit dropped the request for song [index] because another queue request replaced it (next / previous
     * clicked fast: "Queue was interrupted by another queue"). The song is fine, so nothing is skipped and nothing is
     * said: the user's latest request wins. A request for another song than the current one is just stale. If it was
     * the current song's, nothing may be playing now: it loads once more; dropped again, the player waits paused.
     */
    private fun superseded(index: Int, message: String) {
        val s = _state.value
        val what = "[MacPlayer] ${segment?.engine} request for $index (${who(s.queue.getOrNull(index))}) superseded: $message"
        when {
            index != s.index || s.reconnecting -> log("$what — ignored (now at ${s.index})")
            supersededReloaded -> {
                log("$what — again: paused")
                setState { it.copy(isPlaying = false, positionSampledAtMs = clock()) }
                syncNowPlaying()
            }
            else -> {
                log("$what — loading it again")
                supersededReloaded = true
                load(index, s.positionMs, autoplay = s.isPlaying)
            }
        }
    }

    /**
     * Whether a state the engine sent for queue item [index] comes from before the last skip ([skipTarget]) and is to
     * be dropped. The skip settles when the engine reports its target. An engine still elsewhere after
     * [SKIP_SETTLE_MS] is asked once more for the target; still elsewhere after that, the player follows the engine
     * (what it plays is what the user hears).
     */
    private fun beforeSkip(seg: Segment, index: Int): Boolean {
        val target = skipTarget ?: return false
        val at = pq.entries.indexOfFirst { it.id == target }
        if (at == index || at !in seg.start until seg.end) {
            // Reached (or the target left the loaded run through a queue edit: the engine's word goes).
            skipTarget = null
            return false
        }
        if (clock() - skipAt < SKIP_SETTLE_MS) return true
        val queue = _state.value.queue
        if (!skipRetried) {
            log(
                "[MacPlayer] ${seg.engine} still at $index (${who(queue.getOrNull(index))}) " +
                    "after a skip to $at (${who(queue.getOrNull(at))}): asking again"
            )
            skipRetried = true
            skipAt = clock()
            native.skipTo(seg.engine, at - seg.base)
            return true
        }
        log(
            "[MacPlayer] ${seg.engine} stayed at $index (${who(queue.getOrNull(index))}) " +
                "after a skip to $at, asked twice: following it"
        )
        skipTarget = null
        return false
    }

    /** A track for a log line: its source, id and title (never its stream URL, which carries credentials). */
    private fun who(track: DesktopTrack?): String =
        track?.let { "${it.source} ${it.id} \"${it.title}\"" } ?: "?"

    /**
     * The stream of the current song dropped at [positionMs] (or stalled there): stop the engine, say so once, and load
     * the song again at that point after a while — sooner first, then every [RETRY_DELAYS_MS] last — until it plays.
     */
    private fun reconnect(positionMs: Long) {
        val s = _state.value
        val track = s.current ?: return
        val first = !s.reconnecting
        stopEngine()
        setState {
            it.copy(isPlaying = false, positionMs = positionMs, positionSampledAtMs = clock(), reconnecting = true, error = null)
        }
        syncNowPlaying()
        if (first) {
            retryAttempt = 0
            _notices.tryEmit(PlayerNotice.Reconnecting(track))
        }
        cancelRetry()
        val delay = RETRY_DELAYS_MS[minOf(retryAttempt, RETRY_DELAYS_MS.lastIndex)]
        retryAttempt++
        val gen = generation
        retry = schedule(delay) {
            locked {
                val now = _state.value
                if (!released && generation == gen && now.reconnecting && now.current != null) {
                    load(now.index, now.positionMs, autoplay = true, reconnecting = true)
                }
            }
        }
    }

    private fun cancelRetry() {
        retry?.cancel()
        retry = null
    }

    /**
     * The stall watch (AVQueuePlayer only; MusicKit streams on its own): true when the current song has been "playing"
     * without moving for [STALL_MS] — waiting for data that a dead connection won't bring.
     */
    private fun watchStalled(engine: MacEngine, index: Int, playing: Boolean, positionMs: Long): Boolean {
        val now = clock()
        val still = playing && watchPlaying && index == watchIndex && abs(positionMs - watchPos) <= STALL_SLACK_MS
        if (!still) {
            watchIndex = index
            watchPos = positionMs
            watchAt = now
            watchPlaying = playing
            return false
        }
        return engine == MacEngine.AV && now - watchAt >= STALL_MS
    }

    /** The active segment, if [engine]/[generation] are the ones it was loaded with. */
    private fun current(engine: MacEngine, generation: Long): Segment? =
        segment?.takeIf { it.engine == engine && generation == this.generation }

    private fun positionNow(): Long {
        val s = _state.value
        val p = s.positionMs + if (s.isPlaying) (clock() - s.positionSampledAtMs).coerceAtLeast(0) else 0
        return s.durationMs?.let { p.coerceAtMost(it) } ?: p
    }

    /** Tells the system about track changes, play/pause, duration and seeks; the system extrapolates the rest. */
    private fun syncNowPlaying() {
        val s = _state.value
        val track = s.current
        if (track == null) {
            if (nowPlaying != null) native.clearNowPlaying()
            nowPlaying = null
            return
        }
        val now = clock()
        val position = positionNow()
        val last = nowPlaying
        val snapshot = NowPlayingSnapshot(s.index, track.id, s.isPlaying, position, now, s.durationMs)
        if (last == null || last.index != s.index || last.trackId != track.id) {
            native.setNowPlaying(
                NowPlayingInfo(track.title, track.artist, track.album, track.coverUrl, s.durationMs, position, s.isPlaying),
            )
            nowPlaying = snapshot
            return
        }
        val expected = last.positionMs + if (last.playing) now - last.sampledAtMs else 0
        if (last.playing != s.isPlaying || last.durationMs != s.durationMs || abs(expected - position) > NOW_PLAYING_DRIFT_MS) {
            native.updateNowPlaying(position, s.durationMs, s.isPlaying)
            nowPlaying = snapshot
        }
    }

    /** Updates the state; an index [f] changes moves [pq] there, and the queue fields come from [pq]. */
    private inline fun setState(f: (DesktopPlaybackState) -> DesktopPlaybackState) {
        val old = _state.value
        val n = f(old)
        if (n.index != old.index && n.index in pq.entries.indices) pq = pq.copy(index = n.index)
        _state.value = n.withQueue()
    }

    private var published: PlayQueue? = null

    /** This state with [pq]'s queue, index and entry ids (the lists are rebuilt only when the queue changed). */
    private fun DesktopPlaybackState.withQueue(): DesktopPlaybackState {
        val q = pq
        val last = published
        if (last != null && last.entries === q.entries && queue.size == q.size) return copy(index = q.index)
        published = q
        return copy(
            queue = q.tracks, index = q.index, entryIds = q.entries.map { it.id },
            queued = q.entries.filter { it.queued }.mapTo(HashSet()) { it.id },
        )
    }

    private inline fun <T> locked(block: () -> T): T = synchronized(lock, block)

    /** [track]'s engine item at the quality chosen now. */
    private fun itemFor(track: DesktopTrack): String = Companion.itemFor(track, quality, playable, localAudio)

    /** The item each AV song was last given to the engine as (by its stream URL): what Sing binds its vocal to. */
    private val sentItems = HashMap<String, String>()

    /** [itemFor], for an item that goes to the engine now (remembered for [currentAvItem]). */
    private fun sentItem(track: DesktopTrack): String = itemFor(track).also { item ->
        if (engineFor(track) == MacEngine.AV) track.streamUrl?.let { url -> sentItems[url] = item }
    }

    /** The song the AV engine plays: [item] is the URL it was given (a stream, or a file kept on this computer). */
    data class AvItem(val track: DesktopTrack, val item: String)

    /** The current song when the AV engine plays it (Sing, `player/sing/`); null for MusicKit, or nothing loaded. */
    fun currentAvItem(): AvItem? = locked {
        val seg = segment ?: return@locked null
        if (seg.engine != MacEngine.AV || released) return@locked null
        val s = _state.value
        if (s.index !in seg.start until seg.end) return@locked null
        val track = s.queue.getOrNull(s.index) ?: return@locked null
        val item = track.streamUrl?.let(sentItems::get) ?: return@locked null
        AvItem(track, item)
    }

    internal companion object {
        const val RESTART_THRESHOLD_MS = 3_000L
        const val NOW_PLAYING_DRIFT_MS = 1_500L
        /** How far a segment reaches around the current track. */
        const val SEGMENT_BEHIND = 50
        const val SEGMENT_AHEAD = 150

        fun engineFor(track: DesktopTrack): MacEngine? = when (track.source) {
            DesktopSource.APPLE_MUSIC -> MacEngine.MUSIC_KIT
            DesktopSource.SUBSONIC -> if (track.streamUrl.isNullOrBlank()) null else MacEngine.AV
            // TODO(mac-player): Spotify via the Web API's Connect endpoints (as YoinMac does), with
            //  this Mac's Spotify app or another Connect device as the target. Not built yet.
            DesktopSource.SPOTIFY_CONNECT -> null
        }

        /**
         * What the engine gets for [track]: the Apple Music id, or the stream URL at [quality] ([MacStreams]) — or the
         * song's file when [local] keeps it (a download, the audio cache).
         */
        fun itemFor(
            track: DesktopTrack,
            quality: StreamQuality = StreamQuality.Original,
            playable: (suffix: String?, contentType: String?) -> Boolean = MacStreams::avPlayable,
            local: LocalAudio? = null,
        ): String = when (engineFor(track)) {
            MacEngine.MUSIC_KIT -> track.id
            MacEngine.AV -> {
                val url = MacStreams.streamUrl(track, quality, playable)!!
                local?.let { runCatching { it.localUri(track, url, playable) }.getOrNull() } ?: url
            }
            null -> error("unplayable")
        }

        /** Songs in a row that can't be played before the player stops (each one before is skipped with a notice). */
        const val MAX_FAILURES_IN_A_ROW = 3

        /** A song counts as playing (the run of failures ends, a reconnect is over) once it is this far in. */
        const val PLAYED_MS = 1_000L

        /**
         * How long after a skip the engine may still report the item before it (YOI-138: MusicKit takes a moment to
         * prepare the song, and a newer click may interrupt an older request it is finishing) before it is asked again.
         */
        const val SKIP_SETTLE_MS = 3_000L

        /** "Playing" without moving for this long is a stall (a dead connection), not buffering. */
        const val STALL_MS = 15_000L
        const val STALL_SLACK_MS = 250L

        /** Waits before each attempt to load a dropped stream again; the last one repeats. */
        val RETRY_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)

        private val timer by lazy {
            Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "yoin-player-retry").apply { isDaemon = true } }
        }

        /** The app's scheduler: one daemon thread. */
        fun scheduleOnTimer(delayMs: Long, block: () -> Unit): Cancellable {
            val f = timer.schedule(block, delayMs, TimeUnit.MILLISECONDS)
            return Cancellable { f.cancel(false) }
        }

        /** Where the run of [engine] songs from [index] ends (exclusive), capped at [SEGMENT_AHEAD]. */
        fun runEnd(queue: List<DesktopTrack>, index: Int, engine: MacEngine): Int {
            var end = index + 1
            while (end < queue.size && end - index < SEGMENT_AHEAD && engineFor(queue[end]) == engine) end++
            return end
        }

        fun unplayableReason(track: DesktopTrack): String = when (track.source) {
            DesktopSource.SPOTIFY_CONNECT -> "Spotify playback isn't available on the Mac yet"
            DesktopSource.SUBSONIC -> "No stream URL for \"${track.title}\""
            DesktopSource.APPLE_MUSIC -> "Can't play \"${track.title}\""
        }

        /** The run of tracks around [index] that play on the same engine, capped to a window ([single]: just it). */
        fun segmentAround(queue: List<DesktopTrack>, index: Int, single: Boolean = false): Segment? {
            val engine = engineFor(queue[index]) ?: return null
            if (single) return Segment(engine, index, index + 1)
            var start = index
            while (start > 0 && index - start < SEGMENT_BEHIND && engineFor(queue[start - 1]) == engine) start--
            var end = index + 1
            while (end < queue.size && end - index < SEGMENT_AHEAD && engineFor(queue[end]) == engine) end++
            return Segment(engine, start, end)
        }
    }
}
