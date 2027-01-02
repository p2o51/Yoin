package com.gpo.yoin.desktop.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A [DesktopPlayer] with no audio, for previews, UI work off the Mac, and tests. Every call updates
 * [state] at once and is recorded in [calls]. Queue edits follow the real player's rules ([PlayQueue]). Time moves with [advanceBy], or by itself when a [scope]
 * is given (a 250 ms ticker), and a track that reaches its end moves on to the next one, as the real
 * player does. Tracks without a duration are treated as [defaultDurationMs] long.
 */
class FakeDesktopPlayer(
    initial: DesktopPlaybackState = DesktopPlaybackState(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    scope: CoroutineScope? = null,
    private val defaultDurationMs: Long = 180_000,
) : DesktopPlayer {
    private var nextEntryId = 1L
    /** The queue behind [state] (play order, shuffle's way back, entry ids). */
    private var pq = PlayQueue.of(initial.queue, initial.index) { nextEntryId++ }
    private val _state = MutableStateFlow(initial.withQueue(pq))
    override val state: StateFlow<DesktopPlaybackState> = _state.asStateFlow()

    /** Calls in order, e.g. "play(3@0)", "seekTo(1000)". */
    val calls: MutableList<String> = mutableListOf()
    var volume: Float = 1f
        private set
    var released: Boolean = false
        private set
    private val ticker: Job? = scope?.launch {
        var last = clock()
        while (isActive) {
            delay(250)
            val now = clock()
            advanceBy(now - last)
            last = now
        }
    }

    private var remoteHandler: ((RemoteCommand, Long) -> Boolean)? = null

    override fun interceptRemoteCommands(handler: ((command: RemoteCommand, positionMs: Long) -> Boolean)?) {
        remoteHandler = handler
    }

    /** A media key or Now Playing command, as the real player gets it from the system. */
    fun remote(command: RemoteCommand, positionMs: Long = 0) {
        if (remoteHandler?.invoke(command, positionMs) == true) return
        when (command) {
            RemoteCommand.PLAY -> resume()
            RemoteCommand.PAUSE -> pause()
            RemoteCommand.TOGGLE -> togglePlayPause()
            RemoteCommand.NEXT -> next()
            RemoteCommand.PREVIOUS -> previous()
            RemoteCommand.SEEK -> seekTo(positionMs)
        }
    }

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long) {
        calls += "play(${queue.size}@$startIndex)"
        val mode = _state.value.playMode
        pq = PlayQueue.of(queue, startIndex) { nextEntryId++ }.let { if (mode.shuffle) it.shuffled(kotlin.random.Random) else it }
        _state.value = if (queue.isEmpty()) {
            DesktopPlaybackState(playMode = mode, volume = volume)
        } else {
            val t = pq.current!!.track
            DesktopPlaybackState(
                playMode = mode, volume = volume, isPlaying = true, positionMs = positionMs,
                positionSampledAtMs = clock(), durationMs = t.durationMs ?: defaultDurationMs,
                error = unplayable(t),
            ).withQueue(pq).let { if (it.error != null) it.copy(isPlaying = false) else it }
        }
    }

    override fun pause() {
        calls += "pause"
        _state.update { it.copy(isPlaying = false, positionMs = position(it), positionSampledAtMs = clock()) }
    }

    override fun resume() {
        calls += "resume"
        _state.update { if (it.current == null) it else it.copy(isPlaying = true, positionSampledAtMs = clock()) }
    }

    override fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else resume()
    }

    override fun next() {
        calls += "next"
        val s = _state.value
        if (s.current == null) return
        if (s.index + 1 < s.queue.size) goTo(s.index + 1) else if (s.playMode.loops) goTo(0)
    }

    override fun previous() {
        calls += "previous"
        val s = _state.value
        if (s.current == null) return
        when {
            position(s) > 3_000 || (s.index == 0 && !s.playMode.loops) -> seekInternal(0)
            s.index == 0 -> goTo(s.queue.size - 1)
            else -> goTo(s.index - 1)
        }
    }

    override fun seekTo(positionMs: Long) {
        calls += "seekTo($positionMs)"
        seekInternal(positionMs)
    }

    override fun setVolume(volume: Float) {
        calls += "setVolume($volume)"
        this.volume = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = this.volume) }
    }

    override fun setPlayMode(mode: PlayMode) {
        calls += "setPlayMode($mode)"
        val old = _state.value.playMode
        pq = when {
            pq.current == null -> pq.copy(original = null)
            mode.shuffle && !old.shuffle -> pq.shuffled(kotlin.random.Random)
            !mode.shuffle && old.shuffle -> pq.unshuffled()
            else -> pq
        }
        _state.update { it.copy(playMode = mode).withQueue(pq) }
    }

    override fun playNext(tracks: List<DesktopTrack>) {
        calls += "playNext(${tracks.size})"
        insert(tracks, next = true)
    }

    override fun addToQueue(tracks: List<DesktopTrack>) {
        calls += "addToQueue(${tracks.size})"
        insert(tracks, next = false)
    }

    private fun insert(tracks: List<DesktopTrack>, next: Boolean) {
        if (tracks.isEmpty()) return
        val added = tracks.map { QueueEntry(nextEntryId++, it, queued = true) }
        if (pq.current == null) {
            // As the real player (and Android): the songs become the queue without starting.
            pq = PlayQueue(added, 0)
            val t = tracks.first()
            _state.update {
                it.copy(isPlaying = false, positionMs = 0, positionSampledAtMs = clock(), durationMs = t.durationMs ?: defaultDurationMs, error = unplayable(t))
                    .withQueue(pq)
            }
            return
        }
        pq = pq.insert(pq.insertionIndex(next), added)
        _state.update { it.withQueue(pq) }
    }

    override fun removeAt(index: Int) {
        calls += "removeAt($index)"
        if (!pq.canRemove(index)) return
        pq = pq.removeAt(index)
        _state.update { it.withQueue(pq) }
    }

    override fun move(from: Int, to: Int) {
        calls += "move($from,$to)"
        if (!pq.canMove(from, to)) return
        pq = pq.move(from, to)
        _state.update { it.withQueue(pq) }
    }

    override fun clearQueued() {
        calls += "clearQueued"
        pq.queuedAfterCurrent().forEach { pq = pq.removeAt(it) }
        _state.update { it.withQueue(pq) }
    }

    override fun skipToIndex(index: Int) {
        calls += "skipToIndex($index)"
        if (index in pq.entries.indices) goTo(index)
    }

    override fun fill(known: Map<String, DesktopTrack>) {
        calls += "fill(${known.size})"
        pq = pq.fill(known)
        _state.update { it.withQueue(pq) }
    }

    override fun release() {
        calls += "release"
        released = true
        ticker?.cancel()
    }

    /** Moves time forward by [ms] while playing; crosses into the next track(s) at the end. */
    fun advanceBy(ms: Long) = _state.update { advanced(it, ms) }

    private tailrec fun advanced(s: DesktopPlaybackState, ms: Long): DesktopPlaybackState {
        if (!s.isPlaying || s.current == null) return s
        val dur = s.durationMs ?: defaultDurationMs
        val pos = s.positionMs + ms
        return when {
            pos < dur -> s.copy(positionMs = pos, positionSampledAtMs = clock())
            dur <= 0 -> s.copy(isPlaying = false, positionSampledAtMs = clock())
            s.playMode.repeatOne -> advanced(trackState(s, s.index), pos - dur)
            s.index + 1 < s.queue.size -> advanced(trackState(s, s.index + 1), pos - dur)
            s.playMode.loops -> advanced(trackState(s, 0), pos - dur)
            else -> s.copy(isPlaying = false, positionMs = dur, positionSampledAtMs = clock())
        }
    }

    private fun goTo(index: Int) = _state.update { trackState(it, index) }

    private fun trackState(s: DesktopPlaybackState, index: Int): DesktopPlaybackState {
        val t = s.queue[index]
        val error = unplayable(t)
        pq = pq.copy(index = index)
        return s.copy(
            index = index, isPlaying = error == null, positionMs = 0, positionSampledAtMs = clock(),
            durationMs = t.durationMs ?: defaultDurationMs, error = error,
        )
    }

    private fun seekInternal(positionMs: Long) = _state.update {
        if (it.current == null) it else it.copy(positionMs = positionMs.coerceAtLeast(0), positionSampledAtMs = clock())
    }

    private fun position(s: DesktopPlaybackState): Long =
        s.positionMs + if (s.isPlaying) (clock() - s.positionSampledAtMs).coerceAtLeast(0) else 0

    private fun unplayable(t: DesktopTrack): String? =
        if (MacDesktopPlayer.engineFor(t) == null) MacDesktopPlayer.unplayableReason(t) else null

    companion object {
        /** [s] showing [q]'s queue, index and entry ids. */
        private fun DesktopPlaybackState.withQueue(q: PlayQueue): DesktopPlaybackState = copy(
            queue = q.tracks, index = q.index, entryIds = q.entries.map { it.id },
            queued = q.entries.filter { it.queued }.mapTo(HashSet()) { it.id },
        )

        /** A small mixed queue for previews. */
        val sampleQueue: List<DesktopTrack> = listOf(
            DesktopTrack("1679278167", DesktopSource.APPLE_MUSIC, "アイドル", "YOASOBI", "アイドル", durationMs = 213_000),
            DesktopTrack("nd-1", DesktopSource.SUBSONIC, "Clair de Lune", "Claude Debussy", "Suite bergamasque", durationMs = 300_000, streamUrl = "https://example.invalid/rest/stream?id=nd-1"),
            DesktopTrack("spotify:track:4uLU6hMCjMI75M1A2tKUQC", DesktopSource.SPOTIFY_CONNECT, "Never Gonna Give You Up", "Rick Astley", durationMs = 213_000),
        )

        /** A paused preview player 42 s into the first sample track. */
        fun preview(): FakeDesktopPlayer = FakeDesktopPlayer(
            DesktopPlaybackState(queue = sampleQueue, index = 0, positionMs = 42_000, durationMs = sampleQueue[0].durationMs),
        )
    }
}
