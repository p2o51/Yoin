package com.gpo.yoin.desktop.player

import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
 * repeat one loads a one-track segment and plays it again at its end, and every mode but REPEAT_OFF starts
 * the queue over after its last track. A mode change while a segment plays asks the engine to end after the
 * current track ([MacPlayerNative.endAfterCurrent]) so the next track comes from the new order, with no
 * break in the song that is playing.
 *
 * Queue edits (Play next, Add to queue, remove, move, clear, [PlayQueue]'s rules) change the JVM's queue first and
 * then the loaded segment in place — [MacPlayerNative.insert] / [MacPlayerNative.remove] / [MacPlayerNative.move] —
 * so the song that is playing never stops or jumps. An edit the segment's engine can't take (a song for the other
 * engine lands inside the segment) cuts the segment at that point instead: the engine plays up to it and the JVM
 * loads what follows from its queue. Edits behind the current track only narrow the segment.
 *
 * Thread-safe: public calls and native events serialize on one lock; native calls never block.
 */
class MacDesktopPlayer(
    private val native: MacPlayerNative,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val random: Random = Random.Default,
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
        if (queue.isEmpty()) {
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
        segment?.let { native.pause(it.engine) }
        setState { it.copy(isPlaying = false, positionMs = positionNow(), positionSampledAtMs = clock()) }
        syncNowPlaying()
    }

    override fun resume() = locked {
        val s = _state.value
        if (s.current == null) return@locked
        val seg = segment
        when {
            finished -> load(s.index, 0, autoplay = true)
            seg == null -> load(s.index, s.positionMs, autoplay = true)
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
        if (seg != null && !finished) native.seek(seg.engine, p)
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
        // The native queue was cut for the old mode: let it end after this track, and go on from there.
        val seg = segment
        if (seg != null && !finished) {
            native.endAfterCurrent(seg.engine)
            segment = Segment(seg.engine, start = index, end = index + 1, base = index - (s.index - seg.base), sealed = seg.sealed)
        }
    }

    override fun release() = locked {
        if (released) return@locked
        stopEngine()
        native.clearNowPlaying()
        native.setRemoteCommandsEnabled(false)
        native.setListener(null)
        released = true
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
            native.insert(seg.engine, at - seg.base, tracks.map(::itemFor))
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
        val seg = segment
        if (seg != null && !finished && index in seg.start until seg.end) {
            native.skipTo(seg.engine, index - seg.base)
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
    }

    private fun load(index: Int, positionMs: Long, autoplay: Boolean) {
        val queue = _state.value.queue
        val track = queue[index]
        generation++
        finished = false
        val seg = segmentAround(queue, index, single = mode.repeatOne)
        if (seg == null) {
            stopEngine()
            setState {
                it.copy(
                    index = index, isPlaying = false, positionMs = 0, positionSampledAtMs = clock(),
                    durationMs = track.durationMs, error = unplayableReason(track),
                )
            }
            syncNowPlaying()
            return
        }
        segment?.takeIf { it.engine != seg.engine }?.let { native.stop(it.engine) }
        segment = seg
        val items = (seg.start until seg.end).map { itemFor(queue[it]) }
        if (seg.engine == MacEngine.AV) native.setVolume(MacEngine.AV, volume)
        native.setQueue(seg.engine, generation, items, index - seg.start, positionMs, autoplay)
        setState {
            it.copy(
                index = index, isPlaying = autoplay, positionMs = positionMs, positionSampledAtMs = clock(),
                durationMs = track.durationMs, error = null,
            )
        }
        syncNowPlaying()
    }

    private fun stopEngine() {
        segment?.let { native.stop(it.engine) }
        segment = null
        generation++
    }

    private fun onEvent(event: MacPlayerEvent) = locked {
        if (released) return@locked
        when (event) {
            is MacPlayerEvent.Remote -> when (event.command) {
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
                val size = _state.value.queue.size
                when {
                    mode.repeatOne -> load(seg.end - 1, 0, autoplay = true)
                    seg.end < size -> load(seg.end, 0, autoplay = true)
                    mode.loops && size > 0 -> load(0, 0, autoplay = true)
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
            is MacPlayerEvent.Cut -> {
                // The engine refused an edit and now ends after its current item: go on from the JVM's queue then.
                val seg = current(event.engine, event.generation) ?: return@locked
                if (!finished && pq.index in seg.start until seg.end) segment = seg.copy(end = pq.index + 1, sealed = true)
            }
            is MacPlayerEvent.Error -> {
                val seg = current(event.engine, event.generation) ?: return@locked
                val failed = if (event.index >= 0) seg.base + event.index else -1
                setState {
                    it.copy(
                        error = event.message,
                        isPlaying = if (failed == it.index) false else it.isPlaying,
                        positionMs = if (failed == it.index) positionNow() else it.positionMs,
                        positionSampledAtMs = if (failed == it.index) clock() else it.positionSampledAtMs,
                    )
                }
                syncNowPlaying()
            }
        }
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

        fun itemFor(track: DesktopTrack): String = when (engineFor(track)) {
            MacEngine.MUSIC_KIT -> track.id
            MacEngine.AV -> track.streamUrl!!
            null -> error("unplayable")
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
