package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopPlayer
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.player.PlayQueue
import com.gpo.yoin.desktop.player.QueueEntry
import com.gpo.yoin.shared.dlna.DlnaCommandException
import com.gpo.yoin.shared.dlna.DlnaDevice
import com.gpo.yoin.shared.dlna.DlnaMetadata
import com.gpo.yoin.shared.dlna.DlnaProtocol
import com.gpo.yoin.shared.dlna.DlnaQueueEnd
import com.gpo.yoin.shared.dlna.DlnaTransport
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The queue on a DLNA renderer (Android's `DlnaMedia3Player` for the desktop's [DesktopPlayer]): Yoin keeps the queue
 * ([PlayQueue], the same editing rules as the computer's own player) and hands the renderer one song at a time, as the
 * Subsonic stream URL (the renderer fetches it itself). Every second it reads the renderer's transport state and
 * position; a song that reaches its end ([DlnaQueueEnd]) moves on by the play mode.
 *
 * Calls return at once and run one at a time on [scope]; "playing" comes only from the renderer saying so, never
 * from a Play that was merely acknowledged. Play / Pause pressed on the speaker itself is followed. A command or
 * three polls in a row that fail mark the player failed ([failed]); the next play or skip tries again.
 */
class DlnaDesktopPlayer(
    private val transport: DlnaTransport,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val pollMs: Long = 1_000,
    private val loadTimeoutMs: Long = 20_000,
    /** Called with true when the renderer can't be controlled, false once it can again. */
    private val onFailure: (Boolean) -> Unit = {},
) : DesktopPlayer {
    private val commands = Mutex()
    private var pollJob: Job? = null
    private var device: DlnaDevice? = null
    private var nextEntryId = 1L
    /** Replaced whole (it is immutable) under [queueLock]: the bar's queue edits and the commands both write it. */
    @Volatile
    private var pq = PlayQueue()
    private val queueLock = Any()
    private var positionMs = 0L
    private var sampledAt = 0L
    private var durationMs = 0L
    private var observedState = "STOPPED"
    private var desiredPlay = false
    private var prepared = false
    private var loading = false
    private var loadStartedMs = 0L
    private var failed = false
    private var pollFailures = 0
    @Volatile
    private var mode = PlayMode.REPEAT_ALL
    private var volume = 1f
    private var seekSupported = true
    private var playSerial = 0L
    private var released = false

    /** The volume the slider asked for and not yet sent (a drag sends only its latest value). */
    @Volatile
    private var volumeTarget: Float? = null
    private var volumeJob: Job? = null
    private val volumeLock = Any()

    private val _state = MutableStateFlow(DesktopPlaybackState())
    override val state: StateFlow<DesktopPlaybackState> = _state.asStateFlow()

    /** The renderer it plays on; null while it doesn't. */
    val renderer: DlnaDevice? get() = device

    /** It couldn't control the renderer (the last command, or three polls in a row). */
    val isFailed: Boolean get() = failed

    /**
     * Starts [queue] (play order; [queued] marks the entries the user added) on [selected] at [startIndex] /
     * [startPositionMs], playing when [playWhenReady]. Throws when the renderer doesn't take it.
     */
    suspend fun connect(
        selected: DlnaDevice,
        queue: List<DesktopTrack>,
        queued: List<Boolean>,
        startIndex: Int,
        startPositionMs: Long,
        playWhenReady: Boolean,
        playMode: PlayMode,
    ) {
        commands.withLock {
            check(!released)
            require(queue.isNotEmpty() && startIndex in queue.indices)
            require(queue.all(::castable)) { "DLNA requires an HTTP stream" }
            check(device == null || device?.id == selected.id) { "Disconnect the current renderer first" }
            device = selected
            mode = playMode
            synchronized(queueLock) {
                pq = PlayQueue(queue.mapIndexed { i, t -> QueueEntry(nextEntryId++, t, queued.getOrElse(i) { false }) }, startIndex)
                    .let { if (playMode.shuffle) it.copy(original = it.entries) else it }
            }
            positionMs = startPositionMs.coerceAtLeast(0)
            desiredPlay = playWhenReady
            seekSupported = true
            failed = false
            pollFailures = 0
            if (selected.renderingControl != null) {
                runCatching { transport.volume(selected) }.getOrNull()?.let { volume = it / 100f }
            }
            try {
                loadCurrent()
            } finally {
                publish()
            }
        }
        startPolling()
    }

    /** Stops the renderer (confirmed: [DlnaTransport.stopAndConfirm]) when [stopRemote], and lets go of it. */
    suspend fun disconnect(stopRemote: Boolean) {
        commands.withLock {
            device?.let { if (stopRemote) transport.stopAndConfirm(it) }
            pollJob?.cancel()
            pollJob = null
            volumeJob?.cancel()
            volumeJob = null
            device = null
            desiredPlay = false
            prepared = false
            loading = false
            observedState = "STOPPED"
            setFailed(false)
            publish()
        }
    }

    /** A connect that failed and whose Stop wasn't confirmed: the renderer stays, marked failed, and is polled. */
    suspend fun connectionFailed() {
        commands.withLock {
            reportFailure()
            publish()
        }
        startPolling()
    }

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long) {
        val list = queue.filter(::castable)
        if (list.isEmpty()) return
        val start = queue.getOrNull(startIndex)?.let { s -> list.indexOf(s).takeIf { it >= 0 } } ?: 0
        command {
            val selected = device ?: return@command
            if (prepared) runCatching { transport.stop(selected) }
            synchronized(queueLock) { pq = PlayQueue.of(list, start) { nextEntryId++ }.let { if (mode.shuffle) it.shuffled(Random) else it } }
            this.positionMs = positionMs.coerceAtLeast(0)
            desiredPlay = true
            loadCurrent()
        }
    }

    override fun pause() = setPlaying(false)

    override fun resume() = setPlaying(true)

    override fun togglePlayPause() = setPlaying(!_state.value.isPlaying)

    private fun setPlaying(play: Boolean) = command {
        val selected = device ?: return@command
        desiredPlay = play
        if (pq.current == null) return@command
        if (!prepared || failed) {
            loadCurrent()
        } else {
            if (play) transport.play(selected) else transport.pause(selected)
            observe()
        }
    }

    override fun next() = command {
        if (pq.current == null) return@command
        val to = when {
            pq.index + 1 < pq.size -> pq.index + 1
            mode.loops -> 0
            else -> return@command
        }
        goTo(to)
    }

    override fun previous() = command {
        if (pq.current == null) return@command
        when {
            livePosition() > 3_000 || (pq.index == 0 && !mode.loops) -> seekInternal(0)
            pq.index == 0 -> goTo(pq.size - 1)
            else -> goTo(pq.index - 1)
        }
    }

    override fun skipToIndex(index: Int) = command {
        if (index in pq.entries.indices) goTo(index)
    }

    override fun seekTo(positionMs: Long) {
        if (!seekSupported) return
        // The bar shows the new place at once; the renderer's own position replaces it at the next poll.
        this.positionMs = positionMs.coerceAtLeast(0)
        sampledAt = clock()
        publish()
        command { seekInternal(positionMs) }
    }

    override fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        this.volume = v
        publish()
        if (device?.renderingControl == null) return
        // The sender takes each target, and gives up when there is none, under the same lock as this hand-over: a
        // value set as it finishes starts a new sender instead of being left unsent.
        synchronized(volumeLock) {
            volumeTarget = v
            if (volumeJob?.isActive == true) return
            volumeJob = scope.launch { sendVolume() }
        }
    }

    private suspend fun sendVolume() {
        val me = kotlin.coroutines.coroutineContext[Job]
        while (true) {
            val target = synchronized(volumeLock) {
                volumeTarget.also { if (it != null) volumeTarget = null else if (volumeJob === me) volumeJob = null }
            } ?: break
            commands.withLock {
                val selected = device ?: return@withLock
                try {
                    transport.setVolume(selected, kotlin.math.round(target * 100).toInt())
                    if (volumeTarget == null) this@DlnaDesktopPlayer.volume = transport.volume(selected) / 100f
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The volume is a nicety: a renderer that refuses it keeps playing.
                }
                publish()
            }
        }
    }

    override fun setPlayMode(mode: PlayMode) {
        edit { q ->
            val old = this.mode
            this.mode = mode
            when {
                q.current == null -> q.copy(original = null)
                mode.shuffle && !old.shuffle -> q.shuffled(Random)
                !mode.shuffle && old.shuffle -> q.unshuffled()
                else -> q
            }
        }
    }

    override fun playNext(tracks: List<DesktopTrack>) = insert(tracks, next = true)

    override fun addToQueue(tracks: List<DesktopTrack>) = insert(tracks, next = false)

    private fun insert(tracks: List<DesktopTrack>, next: Boolean) {
        val added = tracks.filter(::castable)
        if (added.isEmpty()) return
        edit { q -> if (q.current == null) q else q.insert(q.insertionIndex(next), added.map { QueueEntry(nextEntryId++, it, queued = true) }) }
    }

    override fun removeAt(index: Int) = edit { q -> if (q.canRemove(index)) q.removeAt(index) else q }

    override fun move(from: Int, to: Int) = edit { q -> if (q.canMove(from, to)) q.move(from, to) else q }

    override fun fill(known: Map<String, DesktopTrack>) = edit { q -> q.fill(known) }

    override fun clearQueued() = edit { q -> q.queuedAfterCurrent().fold(q) { acc, i -> acc.removeAt(i) } }

    /** One queue change, whole, then the state. */
    private fun edit(change: (PlayQueue) -> PlayQueue) {
        synchronized(queueLock) { pq = change(pq) }
        publish()
    }

    /** Lets go without a Stop: releasing the app never sends the renderer an unconfirmed command. */
    override fun release() {
        released = true
        pollJob?.cancel()
        volumeJob?.cancel()
    }

    // ------------------------------------------------------------------------------------------------- internals

    private suspend fun goTo(index: Int) {
        if (index == pq.index) playSerial++
        synchronized(queueLock) { pq = pq.copy(index = index) }
        positionMs = 0
        sampledAt = clock()
        desiredPlay = true
        loadCurrent()
    }

    private suspend fun seekInternal(target: Long) {
        val selected = device ?: return
        if (!prepared) {
            positionMs = target.coerceAtLeast(0)
            return
        }
        try {
            transport.seek(selected, target.coerceAtLeast(0))
        } catch (error: DlnaCommandException) {
            // 710 "seek mode not supported", 711 "illegal seek target": the bar stops offering to seek.
            if (error.code == 710 || error.code == 711) seekSupported = false
            throw error
        }
        positionMs = target.coerceAtLeast(0)
        sampledAt = clock()
        observe()
    }

    private suspend fun loadCurrent() {
        val selected = requireNotNull(device)
        val track = pq.current?.track ?: return
        loading = true
        prepared = true
        loadStartedMs = clock()
        observedState = "STOPPED"
        durationMs = track.durationMs ?: 0
        setFailed(false)
        publish()
        transport.setUri(selected, metadataFor(track))
        if (positionMs > 0) seekInternal(positionMs)
        if (desiredPlay) transport.play(selected)
        observe()
    }

    private suspend fun observe() {
        val selected = device ?: return
        // The position first: a song that ends between the two reads then shows its last position and STOPPED (its
        // end), not PLAYING at the 0 many renderers report once stopped, which would read as a Stop mid-song.
        val position = transport.position(selected)
        val info = transport.transportInfo(selected)
        if (info.status == "ERROR_OCCURRED") throw IOException("Renderer cannot play this stream")
        val expected = pq.current?.track?.streamUrl
        if (!position.trackUri.isNullOrBlank() && expected != null && position.trackUri != expected) {
            // Someone else started something on the renderer: Yoin stops following it.
            prepared = false
            desiredPlay = false
            observedState = "STOPPED"
            reportFailure()
            throw IOException("Playback changed on the renderer")
        }
        val priorPosition = positionMs
        val priorState = observedState
        position.durationMs?.takeIf { it > 0 }?.let { durationMs = it }
        position.positionMs?.let {
            positionMs = it
            sampledAt = clock()
        }
        observedState = info.state
        if (info.state == "PLAYING" || info.state == "PAUSED_PLAYBACK" || !desiredPlay) loading = false
        // Play / Pause pressed on the speaker: follow it, so a song resumed there still moves on at its end.
        if (!loading && priorState != info.state) {
            if (priorState == "PAUSED_PLAYBACK" && info.state == "PLAYING") desiredPlay = true
            if (priorState == "PLAYING" && info.state == "PAUSED_PLAYBACK") desiredPlay = false
        }
        if (loading && clock() - loadStartedMs > loadTimeoutMs) throw IOException("Renderer did not start playback")
        if (DlnaQueueEnd.reached(priorState, info.state, priorPosition, positionMs, durationMs, desiredPlay)) {
            val next = when {
                mode.repeatOne -> pq.index
                pq.index + 1 < pq.size -> pq.index + 1
                mode.loops -> 0
                else -> null
            }
            if (next != null) {
                goTo(next)
            } else {
                desiredPlay = false
                loading = false
                positionMs = durationMs
            }
        } else if (info.state == "STOPPED" && !loading) {
            // A Stop in the middle of a song (on the speaker, another app) is not a request for the next one.
            desiredPlay = false
        }
        pollFailures = 0
        setFailed(false)
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (device != null) {
                delay(pollMs)
                commands.withLock {
                    if (prepared && device != null) {
                        try {
                            observe()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            pollFailures++
                            if (pollFailures >= 3) reportFailure()
                        }
                        publish()
                    }
                }
            }
        }
    }

    private fun command(operation: suspend () -> Unit) {
        if (released) return
        scope.launch {
            commands.withLock {
                try {
                    if (device != null) operation()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    reportFailure()
                } finally {
                    publish()
                }
            }
        }
    }

    private fun reportFailure() {
        loading = false
        setFailed(true)
    }

    private fun setFailed(value: Boolean) {
        if (failed == value) return
        failed = value
        onFailure(value)
    }

    private fun livePosition(): Long =
        positionMs + if (_state.value.isPlaying) (clock() - sampledAt).coerceAtLeast(0) else 0

    private fun publish() {
        val playing = device != null && !failed && (observedState == "PLAYING" || loading && desiredPlay)
        _state.value = DesktopPlaybackState(
            queue = pq.tracks,
            index = pq.index,
            isPlaying = playing,
            positionMs = positionMs,
            positionSampledAtMs = sampledAt.takeIf { it > 0 } ?: clock(),
            durationMs = durationMs.takeIf { it > 0 } ?: pq.current?.track?.durationMs,
            playMode = mode,
            volume = volume,
            entryIds = pq.entries.map { it.id },
            queued = pq.entries.filter { it.queued }.mapTo(HashSet()) { it.id },
            playingOn = device?.name,
            playSerial = playSerial,
        )
    }

    companion object {
        /** A song a renderer can fetch: a Navidrome / Subsonic stream over HTTP(S), not a file on this computer. */
        fun castable(track: DesktopTrack): Boolean =
            track.source == DesktopSource.SUBSONIC && DlnaProtocol.httpUri(track.streamUrl.orEmpty()) != null

        /** The DIDL-Lite the renderer shows (title, artist, album, cover) and plays (the stream, its type, its length). */
        fun metadataFor(track: DesktopTrack): DlnaMetadata = DlnaMetadata(
            id = track.id,
            title = track.title,
            artist = track.artist.takeIf(String::isNotBlank),
            album = track.album,
            artwork = track.coverUrl?.takeIf { DlnaProtocol.httpUri(it) != null },
            uri = requireNotNull(track.streamUrl),
            mimeType = track.contentType,
            durationMs = track.durationMs?.takeIf { it > 0 },
        )
    }
}
