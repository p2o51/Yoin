package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopPlayer
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayContext
import com.gpo.yoin.desktop.player.PlayMode
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What a Spotify command told the user (Android's `SpotifyConnectFailure` + the devices sheet's messages). */
enum class SpotifyEvent {
    /** 403 PREMIUM_REQUIRED: "Spotify Premium is required for in-app playback." */
    PREMIUM_REQUIRED,

    /** No Spotify app or speaker to play on: offer to open Spotify. */
    NO_DEVICE,

    /** Devices are there but none is active: pick one in Devices. */
    PICK_DEVICE,

    /** 429: "Spotify is busy right now. Try again in a moment." */
    BUSY,

    /** The sign-in is dead or lacks a permission: reconnect in Settings. */
    RECONNECT,

    /** Listing devices needs `user-read-playback-state`, which an older sign-in lacks. */
    DEVICES_NEED_SCOPE,

    /** Anything else: "Spotify playback is unavailable." */
    UNAVAILABLE,

    /** Settings' background playback is starting the Spotify app hidden: "Starting Spotify in the background…" */
    STARTING_IN_BACKGROUND,

    /** It didn't start, or its device didn't show up in time: offer to open Spotify (the waiting song plays then). */
    BACKGROUND_FAILED,
}

/** The Devices card's list. */
data class SpotifyDevicesUi(
    val devices: List<SpotifyDevice> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: SpotifyEvent? = null,
    /** The device that is the Spotify app on this Mac (its name is the Mac's), if listed. */
    val thisMacId: String? = null,
)

/** How often `GET /me/player` is read (≈1 s while visible and playing, slower otherwise; 429 Retry-After wins). */
data class SpotifyPollIntervals(
    val playingMs: Long = 1_000,
    val pausedMs: Long = 3_000,
    val idleMs: Long = 6_000,
    val hiddenMs: Long = 10_000,
    val errorMs: Long = 5_000,
    /** After a command, the read that confirms it. */
    val settleMs: Long = 400,
    /** After a start, how long Spotify may still report what played before it. */
    val startGuardMs: Long = 6_000,
    /** After Open Spotify, how often and how long to look for the app's device. */
    val wakeEveryMs: Long = 1_500,
    val wakeForMs: Long = 30_000,
    /** After starting the Spotify app in the background, how long its device may take to show up in Connect. */
    val backgroundForMs: Long = 30_000,
)

/**
 * Yoin as a Spotify Connect remote (the desktop take on Android's `SpotifyConnectWebBridge` + `SpotifyAppRemotePlayer`):
 * the audio plays in the Spotify app (on this Mac or elsewhere) or on any Connect speaker, and Yoin drives it through the
 * Web API's player endpoints — start with the album / playlist / Liked Songs context ([spotifyStartAttempts]), pause,
 * resume, next, previous, seek, shuffle + repeat from Yoin's play mode, volume, add to Spotify's queue — and follows it
 * by reading `GET /me/player` ([SpotifyPollIntervals]). Commands go out one at a time, in order.
 *
 * Spotify's queue takes only additions: Play next and Add to queue both append to it (as on Android), and the queue
 * shows read-only ([DesktopPlaybackState.queueEditable] false). Clicking a queue row restarts from it.
 */
class SpotifyConnectPlayer(
    private val scope: CoroutineScope,
    private val visible: () -> Boolean = { true },
    private val localNames: () -> List<String> = { macComputerNames },
    private val intervals: SpotifyPollIntervals = SpotifyPollIntervals(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Settings' "Play through Spotify in the background" (Mac): null or not ready = Spotify must be playing elsewhere. */
    val background: SpotifyBackground? = null,
) : DesktopPlayer {
    private val _state = MutableStateFlow(DesktopPlaybackState(queueEditable = false))
    override val state: StateFlow<DesktopPlaybackState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<SpotifyEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SpotifyEvent> = _events.asSharedFlow()

    private val _devices = MutableStateFlow(SpotifyDevicesUi())
    val devices: StateFlow<SpotifyDevicesUi> = _devices.asStateFlow()

    @Volatile
    private var api: SpotifyApi? = null
    val attached: Boolean get() = api != null

    private val lock = Any()
    private val mirror = SpotifyQueueMirror()
    private val commands = Channel<suspend (SpotifyApi) -> Unit>(Channel.UNLIMITED)
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private var pollJob: Job? = null
    private var volumeJob: Job? = null

    /** Starting the Spotify app in the background and waiting for its device ([startInBackground]). */
    @Volatile
    private var backgroundJob: Job? = null

    /** Bumped by every command: a read that started before it doesn't overwrite its optimistic state. */
    @Volatile
    private var commandGen = 0L

    /** Commands queued or running; reads wait for them. */
    private val outstanding = java.util.concurrent.atomic.AtomicInteger()

    /** Until then ([clock]) a read is too early to show a command's effect. */
    @Volatile
    private var quietUntil = 0L

    /** The device Spotify plays on, from the last read or command. */
    @Volatile
    var activeDeviceId: String? = null
        private set

    /** The device picked in Devices: starts go there. */
    @Volatile
    var chosenDeviceId: String? = null
        private set

    @Volatile
    private var desiredMode: PlayMode = PlayMode.REPEAT_ALL
    private var knownShuffle: Boolean? = null
    private var knownRepeat: String? = null

    /** A start waiting for a device (none was there): runs on the first one picked or woken. */
    @Volatile
    private var pending: (suspend (SpotifyApi, String) -> Unit)? = null

    /** The song a start asked for, and until when an older song in Spotify's answer is ignored. */
    @Volatile
    private var startGuard: Pair<DesktopTrack, Long>? = null

    /** Raw playlist offset of a visible row, from the library (Android `resolvePlaylistContextOffset`). */
    var playlistOffset: (playlistId: String, visibleIndex: Int) -> Int? = { _, _ -> null }

    init {
        scope.launch {
            for (command in commands) {
                try {
                    api?.let { command(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    report(e)
                } finally {
                    outstanding.decrementAndGet()
                }
            }
        }
    }

    /** The connected Spotify account's API, or null when Spotify isn't the active account: polling follows. */
    fun attach(api: SpotifyApi?) {
        if (this.api === api) return
        this.api = api
        pollJob?.cancel()
        backgroundJob?.cancel()
        pending = null
        startGuard = null
        activeDeviceId = null
        chosenDeviceId = null
        knownShuffle = null
        knownRepeat = null
        synchronized(lock) { mirror.clear() }
        _devices.value = SpotifyDevicesUi()
        _state.value = DesktopPlaybackState(queueEditable = false, playMode = desiredMode)
        if (api != null) startPolling()
    }

    // ------------------------------------------------------------------------------------ playback

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long) = play(queue, startIndex, positionMs, null)

    override fun play(queue: List<DesktopTrack>, startIndex: Int, positionMs: Long, context: PlayContext?) {
        val start = queue.getOrNull(startIndex) ?: return
        if (start.source != DesktopSource.SPOTIFY_CONNECT) return
        // Spotify plays Spotify songs only; a mixed list keeps its Spotify songs.
        val spotify = queue.withIndex().filter { it.value.source == DesktopSource.SPOTIFY_CONNECT }
        val at = spotify.indexOfFirst { it.index == startIndex }
        val tracks = spotify.map { it.value }
        val attempts = spotifyStartAttempts(context, tracks, at) { id, i -> playlistOffset(id, i) }
        if (attempts.isEmpty()) return
        val window = startWindow(tracks.size, at)
        synchronized(lock) { mirror.reset(tracks.slice(window), at - window.first, context) }
        commandGen++
        startGuard = start to clock() + intervals.startGuardMs
        publish { it.copy(isPlaying = false, positionMs = positionMs, positionSampledAtMs = clock(), durationMs = start.durationMs, error = null) }
        enqueue { a -> startOn(a, attempts, positionMs, device = null) }
    }

    private suspend fun startOn(a: SpotifyApi, attempts: List<SpotifyStartAttempt>, positionMs: Long, device: String?) {
        val target = device ?: resolveTarget(a) ?: run {
            pending = { api, d -> startOn(api, attempts, positionMs, d) }
            startGuard = null
            return
        }
        var failure: Throwable? = null
        for (attempt in attempts) {
            try {
                when (attempt) {
                    is SpotifyStartAttempt.Context -> a.startPlayback(
                        target, contextUri = attempt.contextUri, offsetUri = attempt.offsetUri,
                        offsetPosition = attempt.offsetPosition, positionMs = positionMs,
                    )
                    is SpotifyStartAttempt.Tracks -> a.startPlayback(target, uris = attempt.uris, offsetPosition = attempt.offsetPosition, positionMs = positionMs)
                }
                failure = null
                break
            } catch (e: SpotifyApiException) {
                failure = e
                // Premium and "no device" won't change with another start; anything else tries the plain list.
                if (e.isPremiumRequired || e.isNoActiveDevice) break
            }
        }
        failure?.let { e ->
            startGuard = null
            publish { it.copy(isPlaying = false) }
            if (e is SpotifyApiException && e.isNoActiveDevice) {
                chosenDeviceId = null
                activeDeviceId = null
                pending = { api, d -> startOn(api, attempts, positionMs, d) }
            }
            throw e
        }
        pending = null
        activeDeviceId = target
        publish { it.copy(isPlaying = true, positionSampledAtMs = clock()) }
        applyMode(a, target)
        settle()
    }

    override fun pause() {
        if (_state.value.current == null) return
        commandGen++
        publish { it.copy(isPlaying = false, positionMs = positionNow(it), positionSampledAtMs = clock()) }
        enqueue { a -> a.pause(activeDeviceId); settle() }
    }

    override fun resume() {
        if (_state.value.current == null) return
        commandGen++
        publish { it.copy(isPlaying = true, positionSampledAtMs = clock()) }
        enqueue { a ->
            val active = activeDeviceId
            val target = active ?: resolveTarget(a)
            when {
                target == null -> {
                    publish { it.copy(isPlaying = false) }
                    pending = { api, d -> api.transfer(d, play = true); activeDeviceId = d; settle() }
                }
                target == active -> a.resume(target)
                else -> {
                    a.transfer(target, play = true)
                    activeDeviceId = target
                }
            }
            settle()
        }
    }

    override fun togglePlayPause() = if (_state.value.isPlaying) pause() else resume()

    override fun next() {
        if (_state.value.current == null) return
        commandGen++
        step(+1)
        enqueue { a -> a.next(activeDeviceId); settle() }
    }

    override fun previous() {
        val s = _state.value
        if (s.current == null) return
        // As the Mac's own player: past 3 s, back to the song's start.
        if (positionNow(s) > 3_000) {
            seekTo(0)
            return
        }
        commandGen++
        step(-1)
        enqueue { a -> a.previous(activeDeviceId); settle() }
    }

    private fun step(by: Int) {
        val moved = synchronized(lock) {
            val i = mirror.current + by
            if (i in mirror.entries.indices) mirror.onPlaying(mirror.entries[i].track.id) else false
        }
        publish { it.copy(positionMs = 0, positionSampledAtMs = clock(), durationMs = if (moved) mirror.currentTrack?.durationMs else it.durationMs) }
        if (moved) startGuard = mirror.currentTrack?.let { it to clock() + intervals.startGuardMs }
    }

    override fun seekTo(positionMs: Long) {
        if (_state.value.current == null) return
        commandGen++
        val to = positionMs.coerceAtLeast(0)
        publish { it.copy(positionMs = to, positionSampledAtMs = clock()) }
        enqueue { a -> a.seek(to, activeDeviceId); settle() }
    }

    /** Sent 150 ms after the slider stops (Spotify's volume endpoint is rate limited like the rest). */
    override fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        commandGen++
        // Reads keep the slider's value until the device has it.
        quietUntil = clock() + VOLUME_DEBOUNCE_MS + intervals.settleMs + 1_000
        publish { it.copy(volume = v) }
        volumeJob?.cancel()
        volumeJob = scope.launch {
            delay(VOLUME_DEBOUNCE_MS)
            enqueue { a ->
                val d = activeDeviceId ?: return@enqueue
                try {
                    a.volume((v * 100).roundToInt(), d)
                } catch (e: SpotifyApiException) {
                    // A device that takes no volume (VOLUME_CONTROL_DISALLOW) keeps its own; nothing to tell.
                    if (e.status != 403) throw e
                }
                settle()
            }
        }
    }

    /** Yoin's play mode on Spotify: only the setting that differs is sent (Android `setPlayMode`). */
    override fun setPlayMode(mode: PlayMode) {
        desiredMode = mode
        publish { it.copy(playMode = mode) }
        if (api != null && activeDeviceId != null) {
            commandGen++
            enqueue { a -> activeDeviceId?.let { applyMode(a, it) } }
        }
    }

    private suspend fun applyMode(a: SpotifyApi, device: String) {
        val mode = desiredMode
        try {
            if (knownShuffle != mode.shuffle) {
                a.shuffle(mode.shuffle, device)
                knownShuffle = mode.shuffle
            }
            val repeat = mode.spotifyRepeat()
            if (knownRepeat != repeat) {
                a.repeat(repeat, device)
                knownRepeat = repeat
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SpotifyApiException) {
            // A device that can't shuffle or repeat (a restricted speaker) keeps playing as it was.
        }
    }

    // ----------------------------------------------------------------------------------- the queue

    override fun fill(known: Map<String, DesktopTrack>) {
        if (synchronized(lock) { mirror.fill(known) }) publish { it.copy(durationMs = it.durationMs ?: it.current?.durationMs) }
    }

    /** Spotify can only append to its queue: Play next lands after earlier additions, as Add to queue (Android). */
    override fun playNext(tracks: List<DesktopTrack>) = addToQueue(tracks)

    override fun addToQueue(tracks: List<DesktopTrack>) {
        val add = tracks.filter { it.spotifyUri() != null }
        if (add.isEmpty()) return
        synchronized(lock) { mirror.addQueued(add) }
        publish { it }
        enqueue { a -> add.forEach { a.addToQueue(it.spotifyUri()!!, activeDeviceId) } }
    }

    /** Spotify's queue can't be edited: read only (Android). */
    override fun removeAt(index: Int) = Unit

    override fun move(from: Int, to: Int) = Unit

    override fun clearQueued() = Unit

    /**
     * A queue row clicked (Android `restartAt`): a song from the album or playlist restarts that context at it; a
     * song the user added plays from the list as shown.
     */
    override fun skipToIndex(index: Int) {
        val (entries, current, context) = synchronized(lock) { Triple(mirror.entries, mirror.current, mirror.context) }
        if (index == current) {
            seekTo(0)
            return
        }
        val target = entries.getOrNull(index) ?: return
        if (target.queued || context == null) {
            play(entries.map { it.track }, index, 0, null)
        } else {
            val rest = entries.filter { !it.queued }
            play(rest.map { it.track }, rest.indexOf(target), 0, context)
        }
    }

    override fun release() {
        pollJob?.cancel()
        volumeJob?.cancel()
        backgroundJob?.cancel()
        commands.close()
    }

    // ------------------------------------------------------------------------------------- devices

    /** Reads `/me/player/devices` for the Devices card. */
    fun refreshDevices() {
        val a = api ?: return
        _devices.update { it.copy(loading = true) }
        scope.launch {
            try {
                showDevices(a.devices())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val event = eventFor(e).let { if (it == SpotifyEvent.RECONNECT && e is SpotifyApiException && e.status == 403) SpotifyEvent.DEVICES_NEED_SCOPE else it }
                _devices.update { it.copy(loading = false, loaded = true, error = event) }
            }
        }
    }

    private fun showDevices(list: List<SpotifyDevice>) {
        _devices.value = SpotifyDevicesUi(list.filter { it.id != null }, loading = false, loaded = true, error = null, thisMacId = thisMac(list)?.id)
    }

    /**
     * The Devices card's pick (Android's devices sheet): playback moves there (`PUT /me/player`, playing on if it
     * was), or a start that had nowhere to play runs there.
     */
    fun chooseDevice(deviceId: String) {
        chosenDeviceId = deviceId
        commandGen++
        _devices.update { d -> d.copy(devices = d.devices.map { it.copy(isActive = it.id == deviceId) }) }
        enqueue { a ->
            val waiting = pending
            if (waiting != null) {
                pending = null
                waiting(a, deviceId)
            } else {
                a.transfer(deviceId, play = _state.value.isPlaying)
                activeDeviceId = deviceId
                publish { s -> s.copy(playingOn = _devices.value.devices.firstOrNull { it.id == deviceId }?.name ?: s.playingOn) }
            }
            settle()
        }
    }

    /**
     * After the user asked to open Spotify ([launch] opens the app; never called otherwise): looks for its device
     * for [SpotifyPollIntervals.wakeForMs], and plays a start that was waiting on the first one to appear.
     */
    fun wakeSpotify(launch: () -> Unit) {
        // The user asked to see Spotify: a background start stops waiting, and Spotify is never hidden again for it.
        backgroundJob?.cancel()
        background?.stopHiding()
        launch()
        val a = api ?: return
        scope.launch {
            val until = clock() + intervals.wakeForMs
            while (isActive && clock() < until) {
                delay(intervals.wakeEveryMs)
                val list = try {
                    a.devices()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    continue
                }
                showDevices(list)
                val d = list.firstOrNull { it.isActive && it.id != null } ?: thisMac(list) ?: list.firstOrNull { it.id != null && !it.isRestricted }
                val id = d?.id ?: continue
                val waiting = pending
                if (waiting != null) {
                    pending = null
                    enqueue { api -> waiting(api, id) }
                }
                return@launch
            }
        }
    }

    /**
     * Devices › Play on this Mac with background playback on: starts the Spotify app hidden, waits for its device and
     * moves playback there (playing on if it was), or runs a start that was waiting. False when background playback
     * isn't on or can't run here: the caller opens Spotify as before.
     */
    fun playOnThisMac(): Boolean {
        val a = api ?: return false
        if (background?.ready() != true) return false
        val list = _devices.value.devices
        thisMac(list)?.id?.let {
            chooseDevice(it)
            return true
        }
        startInBackground(a, list, playNow = true)
        return true
    }

    /**
     * Starts the Spotify app hidden ([SpotifyBackground.launch]), then reads `/me/player/devices` every
     * [SpotifyPollIntervals.wakeEveryMs] for up to [SpotifyPollIntervals.backgroundForMs] until this Mac's device is
     * there — the one named as the Mac, else a new computer that wasn't listed before ([known]) — and plays on it
     * ([playOnLaunched]). Not installed, a failed launch or no device in time: [SpotifyEvent.BACKGROUND_FAILED] (a
     * waiting start stays waiting, for Open Spotify).
     */
    private fun startInBackground(a: SpotifyApi, known: List<SpotifyDevice>, playNow: Boolean) {
        val bg = background ?: return
        if (backgroundJob?.isActive == true) return
        emit(SpotifyEvent.STARTING_IN_BACKGROUND)
        val before = known.mapNotNullTo(HashSet()) { it.id }
        backgroundJob = scope.launch {
            val launched = bg.launch()
            if (launched == SpotifyAppLaunch.NOT_INSTALLED || launched == SpotifyAppLaunch.FAILED) {
                emit(SpotifyEvent.BACKGROUND_FAILED)
                return@launch
            }
            val id = awaitThisMac(a, before)
            if (id == null) {
                if (isActive) emit(SpotifyEvent.BACKGROUND_FAILED)
                return@launch
            }
            enqueue { api -> playOnLaunched(api, id, playNow) }
        }
    }

    private suspend fun awaitThisMac(a: SpotifyApi, before: Set<String>): String? {
        val until = clock() + intervals.backgroundForMs
        while (kotlin.coroutines.coroutineContext.isActive && clock() < until) {
            // Retry-After first: the device list is a Web API call like any other.
            delay(maxOf(intervals.wakeEveryMs, a.transport.backoffRemainingMs))
            val list = try {
                a.devices()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (eventFor(e) == SpotifyEvent.RECONNECT) {
                    report(e)
                    return null
                }
                continue
            }
            showDevices(list)
            val fresh = list.filter { it.id != null && it.id !in before && !it.isRestricted && it.type.equals("Computer", ignoreCase = true) }
            (thisMac(list) ?: fresh.singleOrNull())?.id?.let { return it }
        }
        return null
    }

    /**
     * The Spotify app Yoin started is a Connect device now: playback moves to it (`PUT /me/player`), then the start
     * that was waiting runs there. A just-started app can still answer "no device" for a moment: the start is tried
     * again twice, [SpotifyPollIntervals.wakeEveryMs] apart.
     */
    private suspend fun playOnLaunched(a: SpotifyApi, id: String, playNow: Boolean) {
        var waiting = pending
        pending = null
        try {
            a.transfer(id, play = waiting == null && playNow && _state.value.current != null)
        } catch (e: SpotifyApiException) {
            // A fresh app may refuse the move before it's ready; the start below names the device anyway.
            if (e.isPremiumRequired || waiting == null) {
                pending = waiting
                throw e
            }
        } catch (e: Throwable) {
            pending = waiting
            throw e
        }
        activeDeviceId = id
        if (playNow) chosenDeviceId = id
        publish { s -> s.copy(playingOn = _devices.value.devices.firstOrNull { it.id == id }?.name ?: s.playingOn) }
        var attempt = 0
        while (waiting != null) {
            try {
                waiting(a, id)
                break
            } catch (e: SpotifyApiException) {
                if (!e.isNoActiveDevice || ++attempt >= 3) throw e
                waiting = pending ?: waiting
                pending = null
                delay(intervals.wakeEveryMs)
            }
        }
        settle()
    }

    /** Where a start plays: the picked device, the active one, else the Spotify app on this Mac. */
    private suspend fun resolveTarget(a: SpotifyApi): String? {
        chosenDeviceId?.let { return it }
        activeDeviceId?.let { return it }
        val list = a.devices()
        showDevices(list)
        list.firstOrNull { it.isActive && it.id != null }?.id?.let { return it }
        thisMac(list)?.id?.let { return it }
        if (background?.ready() == true) {
            // Settings › background playback: start the Spotify app hidden; the start waits for its device (pending).
            startInBackground(a, list, playNow = false)
            return null
        }
        emit(if (list.any { it.id != null && !it.isRestricted }) SpotifyEvent.PICK_DEVICE else SpotifyEvent.NO_DEVICE)
        return null
    }

    private fun thisMac(list: List<SpotifyDevice>): SpotifyDevice? {
        val names = localNames().map(String::trim).filter(String::isNotEmpty)
        val named = list.filter { d -> d.id != null && names.any { it.equals(d.name.trim(), ignoreCase = true) } }
        return named.firstOrNull { it.type.equals("Computer", ignoreCase = true) } ?: named.firstOrNull()
    }

    // ------------------------------------------------------------------------------------- polling

    private fun startPolling() {
        pollJob = scope.launch {
            while (isActive) {
                val a = api ?: return@launch
                val wait = try {
                    pollOnce(a)
                    nextInterval()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SpotifyRateLimitException) {
                    e.retryAfterMs
                } catch (e: SpotifyAuthException) {
                    if (e.code in 400..499) {
                        emit(SpotifyEvent.RECONNECT)
                        return@launch
                    }
                    intervals.errorMs
                } catch (e: Throwable) {
                    intervals.errorMs
                }
                val backoff = a.transport.backoffRemainingMs
                if (backoff > 0) {
                    // Retry-After: nothing goes out before it's up, not even a command's confirming read.
                    delay(maxOf(wait, backoff))
                    kick.tryReceive()
                } else {
                    withTimeoutOrNull(wait) { kick.receive() }
                }
            }
        }
    }

    private fun nextInterval(): Long {
        val s = _state.value
        return when {
            !visible() -> intervals.hiddenMs
            s.isPlaying -> intervals.playingMs
            activeDeviceId == null -> intervals.idleMs
            else -> intervals.pausedMs
        }
    }

    /** One `GET /me/player`, into [state]. */
    suspend fun pollOnce() {
        pollOnce(api ?: return)
    }

    private suspend fun pollOnce(a: SpotifyApi) {
        val gen = commandGen
        if (outstanding.get() > 0) return
        val ps = a.playbackState()
        val at = clock()
        // A command went out meanwhile (or just landed): its state stands until Spotify has caught up.
        if (gen != commandGen || outstanding.get() > 0 || at < quietUntil) return
        val device = ps?.device
        activeDeviceId = device?.id
        if (ps == null || device == null) {
            publish { it.copy(isPlaying = false, positionMs = positionNow(it), positionSampledAtMs = at, playingOn = null) }
            return
        }
        knownShuffle = ps.shuffleState
        knownRepeat = ps.repeatState
        val item = ps.item?.let(SpotifyMapper::desktopTrack)
        startGuard?.let { (wanted, until) ->
            val heard = item != null && (item.id == wanted.id || item.title.equals(wanted.title, ignoreCase = true))
            if (heard || at >= until) startGuard = null else return
        }
        if (item != null) {
            val known = synchronized(lock) { mirror.onPlaying(item.id, item.title, item.artist) }
            if (!known) {
                val next = try {
                    a.queue().queue.mapNotNull(SpotifyMapper::desktopTrack)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    emptyList()
                }
                if (gen != commandGen) return
                synchronized(lock) { mirror.adopt(item, next) }
            }
        }
        publish {
            it.copy(
                isPlaying = ps.isPlaying,
                positionMs = ps.progressMs ?: 0,
                positionSampledAtMs = at,
                durationMs = item?.durationMs ?: it.durationMs,
                playMode = playModeOf(ps.shuffleState, ps.repeatState),
                volume = device.volumePercent?.let { v -> v / 100f } ?: it.volume,
                playingOn = device.name,
                error = null,
            )
        }
    }

    // --------------------------------------------------------------------------------------- inner

    private fun enqueue(command: suspend (SpotifyApi) -> Unit) {
        if (api == null) {
            emit(SpotifyEvent.UNAVAILABLE)
            return
        }
        outstanding.incrementAndGet()
        if (!commands.trySend(command).isSuccess) outstanding.decrementAndGet()
    }

    /** Reads Spotify again shortly, to confirm a command (Spotify takes a moment to report it). */
    private fun settle() {
        quietUntil = clock() + intervals.settleMs
        scope.launch {
            delay(intervals.settleMs)
            kick.trySend(Unit)
        }
    }

    private fun publish(block: (DesktopPlaybackState) -> DesktopPlaybackState) {
        _state.update { s ->
            val withQueue = synchronized(lock) {
                s.copy(
                    queue = mirror.entries.map { it.track },
                    index = mirror.current,
                    entryIds = mirror.entries.map { it.id },
                    queued = mirror.entries.filter { it.queued }.mapTo(HashSet()) { it.id },
                    queueEditable = false,
                )
            }
            block(withQueue)
        }
    }

    private fun positionNow(s: DesktopPlaybackState): Long =
        s.positionMs + if (s.isPlaying) (clock() - s.positionSampledAtMs).coerceAtLeast(0) else 0

    private fun emit(event: SpotifyEvent) {
        _events.tryEmit(event)
    }

    private fun report(e: Throwable) = emit(eventFor(e))

    companion object {
        private const val VOLUME_DEBOUNCE_MS = 150L

        fun eventFor(e: Throwable): SpotifyEvent = when (e) {
            is SpotifyApiException -> when {
                e.isPremiumRequired -> SpotifyEvent.PREMIUM_REQUIRED
                e.isNoActiveDevice -> SpotifyEvent.NO_DEVICE
                e.status == 401 || e.status == 403 -> SpotifyEvent.RECONNECT
                else -> SpotifyEvent.UNAVAILABLE
            }
            is SpotifyRateLimitException -> SpotifyEvent.BUSY
            is SpotifyAuthException -> if (e.code in 400..499) SpotifyEvent.RECONNECT else SpotifyEvent.UNAVAILABLE
            else -> SpotifyEvent.UNAVAILABLE
        }

        /** The names Spotify gives this Mac's app in Connect: the computer name (System Settings › General › Sharing). */
        val macComputerNames: List<String> by lazy {
            val computer = runCatching {
                val p = ProcessBuilder("/usr/sbin/scutil", "--get", "ComputerName").redirectError(ProcessBuilder.Redirect.DISCARD).start()
                val out = p.inputStream.readAllBytes().decodeToString().trim()
                if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0) out else null
            }.getOrNull()
            val host = runCatching { java.net.InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()
            listOfNotNull(computer, host).filter(String::isNotBlank).distinct()
        }
    }
}
