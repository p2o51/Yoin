package com.gpo.yoin.desktop.dlna

import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopPlayer
import com.gpo.yoin.shared.dlna.DlnaCommandException
import com.gpo.yoin.shared.dlna.DlnaDevice
import com.gpo.yoin.shared.dlna.DlnaGroupException
import com.gpo.yoin.shared.dlna.DlnaLan
import com.gpo.yoin.shared.dlna.DlnaSsdp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** What went wrong, for the picker's copy (Android's `DlnaError` plus the handoff's own refusals). */
enum class DlnaError {
    /** No search possible (no network) — Android np_device_dlna_error_discovery. */
    Discovery,

    /** A Sonos group whose coordinator can't be found. */
    Group,

    /** The renderer didn't confirm stopping: playback isn't handed back (local and remote never play together). */
    StopUnconfirmed,

    /** The renderer can't be controlled, or can't play the stream. */
    Playback,

    /** Nothing a renderer can play is on: a Navidrome / Subsonic song first (Android player_dlna_play_first). */
    PlayFirst,
}

/** Where the music plays: this computer, on its way to a renderer, on one, or on its way back. */
enum class DlnaPhase { LOCAL, CONNECTING, CASTING, RETURNING }

/**
 * DLNA output for the desktop (Android's `DlnaManager` + `DlnaHandoffCoordinator`): discovery when asked (the picker
 * opens, Refresh), and the handoffs, one at a time under one lock so this computer and the renderer never play
 * together:
 *
 * - [transferTo]: the queue, song, place and play / pause move from what plays now (this computer's player, or
 *   another renderer) to a renderer, after the computer has paused. A renderer that doesn't take it is stopped
 *   (confirmed) and the computer carries on; one whose stop isn't confirmed stays connected, failed
 *   ([DlnaError.StopUnconfirmed]).
 * - [transferFrom]: the renderer stops (confirmed), then the computer plays the same queue from the same place.
 * - [stop]: the renderer stops and nothing is handed back (another account, an Apple Music or Spotify song).
 *
 * Only Navidrome / Subsonic songs go (their stream URL; [DlnaDesktopPlayer.castable]); Apple Music and Spotify
 * can't, as on Android.
 */
class DlnaCast(
    private val scope: CoroutineScope,
    private val client: JdkDlnaClient = JdkDlnaClient(),
    /**
     * Finds renderers: SSDP on each LAN interface, then each description ([DlnaSsdp]); tests pass their own.
     * `-Dyoin.dev.dlnaLoopback=1` also searches on loopback, for a test copy and `runFakeDlnaRenderer` on one Mac
     * (a process macOS hasn't granted Local Network access can still reach loopback).
     */
    private val discovery: suspend () -> List<DlnaDevice> = {
        val onLoopback = System.getProperty("yoin.dev.dlnaLoopback") == "1"
        val loopback = if (onLoopback) {
            listOfNotNull(java.net.NetworkInterface.getByInetAddress(java.net.InetAddress.getLoopbackAddress()))
        } else {
            emptyList()
        }
        val locations = DlnaSsdp.search(
            interfaces = DlnaSsdp.lanInterfaces() + loopback,
            accepts = { DlnaLan.isLanAddress(it) || (onLoopback && it.isLoopbackAddress) },
        )
        DlnaSsdp.describeAll(locations, client::describe)
    },
    /** Resolves a Sonos member to its group's coordinator (a plain renderer is itself). */
    private val resolve: suspend (DlnaDevice) -> DlnaDevice = client::resolveCoordinator,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    pollMs: Long = 1_000,
    private val handoffTimeoutMs: Long = 5_000,
) {
    private val discoveryLock = Mutex()
    private val handoff = Mutex()
    private val _devices = MutableStateFlow<List<DlnaDevice>>(emptyList())
    private val _discovering = MutableStateFlow(false)
    private val _searched = MutableStateFlow(false)
    private val _connected = MutableStateFlow<DlnaDevice?>(null)
    private val _phase = MutableStateFlow(DlnaPhase.LOCAL)
    private val _busy = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<DlnaError?>(null)

    /** Renderers from the last search (and the one in use), by name. */
    val devices: StateFlow<List<DlnaDevice>> = _devices.asStateFlow()

    /** A search is under way (the picker's refresh key spins). */
    val discovering: StateFlow<Boolean> = _discovering.asStateFlow()

    /** A search has finished at least once (so "none found" can be said). */
    val searched: StateFlow<Boolean> = _searched.asStateFlow()

    /** The renderer music plays on; null = this computer. */
    val connected: StateFlow<DlnaDevice?> = _connected.asStateFlow()
    val phase: StateFlow<DlnaPhase> = _phase.asStateFlow()

    /** The row a handoff is under way to (a renderer's id, or [LOCAL_ID]). */
    val busy: StateFlow<String?> = _busy.asStateFlow()
    val error: StateFlow<DlnaError?> = _error.asStateFlow()

    val player: DlnaDesktopPlayer = DlnaDesktopPlayer(client, scope, clock, pollMs) { failed ->
        if (failed) _error.value = DlnaError.Playback else if (_error.value == DlnaError.Playback) _error.value = null
    }

    val isCasting: Boolean get() = _connected.value != null

    /** Looks for renderers (about 4 s). */
    suspend fun discover() = discoveryLock.withLock {
        _discovering.value = true
        try {
            val found = discovery()
            val current = _connected.value
            _devices.value = (found + listOfNotNull(current?.takeIf { c -> found.none { it.id == c.id } })).sortedBy { it.name.lowercase() }
            if (_error.value == DlnaError.Discovery || (_connected.value == null && _error.value != DlnaError.StopUnconfirmed)) _error.value = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _error.value = DlnaError.Discovery
        } finally {
            _searched.value = true
            _discovering.value = false
        }
    }

    /** [discover] without waiting (the picker's open and Refresh). */
    fun refresh() {
        if (!_discovering.value) scope.launch { discover() }
    }

    /** Forgets the last message (the picker closes). */
    fun clearError() {
        if (_error.value != DlnaError.StopUnconfirmed && _error.value != DlnaError.Playback) _error.value = null
    }

    /**
     * Moves playback from [local] (or the renderer in use) to [device]. Fails — and the music stays where it was —
     * when nothing castable plays, the renderer can't be reached, or it doesn't start.
     */
    suspend fun transferTo(device: DlnaDevice, local: DesktopPlayer): Result<Unit> = handoff.withLock {
        _busy.value = device.id
        try {
            val previous = _connected.value
            if (previous?.id == device.id && !player.isFailed) return@withLock Result.success(Unit)
            val from = if (previous != null) player.state.value else local.state.value
            val snapshot = Snapshot.of(from, clock(), fromLocal = previous == null) ?: run {
                _error.value = DlnaError.PlayFirst
                return@withLock Result.failure(IllegalStateException("Nothing castable"))
            }
            val target = try {
                resolve(device)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _error.value = DlnaError.Group
                return@withLock Result.failure(DlnaGroupException())
            }
            _phase.value = DlnaPhase.CONNECTING
            if (previous != null) {
                // Another renderer (or this one, failed): it stops first, confirmed.
                try {
                    player.disconnect(stopRemote = true)
                    _connected.value = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _error.value = DlnaError.StopUnconfirmed
                    _phase.value = DlnaPhase.CASTING
                    return@withLock Result.failure(DlnaCommandException("Stop"))
                }
            } else if (snapshot.playing) {
                local.pause()
                try {
                    withTimeout(handoffTimeoutMs) { while (local.state.value.isPlaying) delay(25) }
                } catch (_: TimeoutCancellationException) {
                    // The computer's player says it still plays: don't start a second output.
                    _phase.value = DlnaPhase.LOCAL
                    _error.value = DlnaError.Playback
                    return@withLock Result.failure(IllegalStateException("The local player didn't pause"))
                }
            }
            try {
                player.connect(target, snapshot.queue, snapshot.queued, snapshot.index, snapshot.positionMs, snapshot.playing, snapshot.mode)
                _connected.value = target
                if (_devices.value.none { it.id == target.id }) _devices.value = (_devices.value + target).sortedBy { it.name.lowercase() }
                _error.value = null
                _phase.value = DlnaPhase.CASTING
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { recover(target, local, snapshot) }
                throw cancelled
            } catch (_: Exception) {
                withContext(NonCancellable) { recover(target, local, snapshot) }
                if (_error.value != DlnaError.StopUnconfirmed) _error.value = DlnaError.Playback
                Result.failure(DlnaCommandException("Connect"))
            }
        } finally {
            _busy.value = null
        }
    }

    /**
     * A Play may have reached the renderer even if its reply was lost: only a confirmed Stop lets the computer play
     * again (where it was, as it was); otherwise the renderer stays, failed.
     */
    private suspend fun recover(target: DlnaDevice, local: DesktopPlayer, snapshot: Snapshot) {
        val stopped = try {
            player.disconnect(stopRemote = true)
            true
        } catch (_: Exception) {
            false
        }
        if (stopped || player.renderer == null) {
            _connected.value = null
            _phase.value = DlnaPhase.LOCAL
            // From this computer: it carries on (it was only paused). From another renderer: the queue comes home.
            if (snapshot.fromLocal) {
                if (snapshot.playing) local.resume()
            } else {
                local.play(snapshot.queue, snapshot.index, snapshot.positionMs)
                if (!snapshot.playing) local.pause()
            }
        } else {
            _connected.value = target
            _phase.value = DlnaPhase.CASTING
            player.connectionFailed()
            _error.value = DlnaError.StopUnconfirmed
        }
    }

    /** Stops the renderer (confirmed) and plays the same queue from the same place on [local]. */
    suspend fun transferFrom(local: DesktopPlayer): Result<Unit> = handoff.withLock {
        if (_connected.value == null) return@withLock Result.success(Unit)
        _busy.value = LOCAL_ID
        try {
            val snapshot = Snapshot.of(player.state.value, clock(), fromLocal = false)
            _phase.value = DlnaPhase.RETURNING
            try {
                player.disconnect(stopRemote = true)
            } catch (cancelled: CancellationException) {
                _phase.value = DlnaPhase.CASTING
                throw cancelled
            } catch (_: Exception) {
                _error.value = DlnaError.StopUnconfirmed
                _phase.value = DlnaPhase.CASTING
                return@withLock Result.failure(DlnaCommandException("Stop"))
            }
            // This computer takes the song before the app's player switches back to it, so the bar never shows the
            // paused song it had before the cast.
            if (snapshot != null) {
                local.play(snapshot.queue, snapshot.index, snapshot.positionMs)
                if (!snapshot.playing) local.pause()
            }
            _connected.value = null
            _error.value = null
            _phase.value = DlnaPhase.LOCAL
            Result.success(Unit)
        } finally {
            _busy.value = null
        }
    }

    /** Stops the renderer (confirmed) without handing anything back: another account, a song it can't play. */
    suspend fun stop(): Result<Unit> = handoff.withLock {
        if (_connected.value == null) return@withLock Result.success(Unit)
        try {
            player.disconnect(stopRemote = true)
            _connected.value = null
            _error.value = null
            _phase.value = DlnaPhase.LOCAL
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _error.value = DlnaError.StopUnconfirmed
            Result.failure(DlnaCommandException("Stop"))
        }
    }

    /** [stop], then [then] once the renderer has stopped (never while it may still play). */
    fun stopThen(then: () -> Unit) {
        scope.launch { if (stop().isSuccess) then() }
    }

    /** What moves in a handoff: the queue in play order, who added what, where, whether it plays, the mode. */
    private data class Snapshot(
        val queue: List<com.gpo.yoin.desktop.player.DesktopTrack>,
        val queued: List<Boolean>,
        val index: Int,
        val positionMs: Long,
        val playing: Boolean,
        val mode: com.gpo.yoin.desktop.player.PlayMode,
        val fromLocal: Boolean,
    ) {
        companion object {
            /** The castable part of [s]'s queue (its current song must be castable); null when there's none. */
            fun of(s: DesktopPlaybackState, now: Long, fromLocal: Boolean): Snapshot? {
                val current = s.current ?: return null
                if (!DlnaDesktopPlayer.castable(current)) return null
                val keep = s.queue.indices.filter { DlnaDesktopPlayer.castable(s.queue[it]) }
                val position = s.positionMs + if (s.isPlaying) (now - s.positionSampledAtMs).coerceAtLeast(0) else 0
                return Snapshot(
                    queue = keep.map { s.queue[it] },
                    queued = keep.map { s.isQueued(it) },
                    index = keep.indexOf(s.index),
                    positionMs = s.durationMs?.let { d -> position.coerceAtMost(d) } ?: position,
                    playing = s.isPlaying,
                    mode = s.playMode,
                    fromLocal = fromLocal,
                )
            }
        }
    }

    companion object {
        /** [busy]'s value while playback comes back to this computer. */
        const val LOCAL_ID = "local"
    }
}
