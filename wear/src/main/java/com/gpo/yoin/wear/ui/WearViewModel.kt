package com.gpo.yoin.wear.ui

import android.app.Application
import android.graphics.BitmapFactory
import android.media.AudioManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.shared.wear.WatchReadiness
import com.gpo.yoin.shared.wear.WearChange
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearCommand
import com.gpo.yoin.shared.wear.WearCommandResult
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearError
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearOutputKind
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearPlayRules
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.shared.wear.WearSubsonicLogin
import com.gpo.yoin.shared.wear.WearTrackInfo
import com.gpo.yoin.shared.wear.WearTrackList
import com.gpo.yoin.shared.wear.WearTrackListRules
import com.gpo.yoin.shared.wear.WearTracksError
import com.gpo.yoin.shared.wear.WearTracksRequest
import com.gpo.yoin.wear.data.BrowseProblem
import com.gpo.yoin.wear.data.BrowseState
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.MemoryCard
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.PhoneClock
import com.gpo.yoin.wear.data.PhoneItem
import com.gpo.yoin.wear.data.PhoneLink
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.TrackListCache
import com.gpo.yoin.wear.data.WatchProblem
import com.gpo.yoin.wear.data.WatchUi
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.stream.StreamCatalog
import com.gpo.yoin.wear.stream.StreamException
import com.gpo.yoin.wear.stream.StreamFailure
import com.gpo.yoin.wear.stream.WatchHeadset
import com.gpo.yoin.wear.stream.WatchLogins
import com.gpo.yoin.wear.stream.WatchNetwork
import com.gpo.yoin.wear.stream.WatchOutput
import com.gpo.yoin.wear.stream.WatchPlayback
import com.gpo.yoin.wear.stream.WatchSession
import com.gpo.yoin.wear.stream.WatchTrack
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** The phone's media volume as the crown turns it: [level] of [max] steps. */
data class VolumeLevel(val level: Int, val max: Int)

/** P2: the cover and colour the watch shows for its own song. */
private data class WatchArt(val coverArtId: String?, val cover: ImageBitmap?, val seedArgb: Int?)

/**
 * The watch app's state: the phone's published items with this watch's own changes laid over them until the
 * phone's next copy confirms them (a play press, a rating, a heart), and the commands that make them.
 *
 * P2 (docs/wear.md): a Subsonic / Navidrome account can also play on the watch itself ([WatchPlayback]). While
 * the watch holds a session, the player and song pages show the watch's song (its rating and notes asked of the
 * phone, writes filed through the same inbox); a start from Continue, the Library or Memories plays where
 * [WearUiState.nextPlace] says — the phone unless the user picks the watch ([WearPlayRules.place]).
 */
class WearViewModel(application: Application) : AndroidViewModel(application) {
    private val link = PhoneLink(application)
    private val logins = WatchLogins.get(application)
    private val catalog = StreamCatalog(logins)
    private val playback = WatchPlayback(application)
    private val audio = application.getSystemService(AudioManager::class.java)
    private val http by lazy { OkHttpClient() }

    private val published = MutableStateFlow(Published())

    /** What [published]'s Now Playing snapshot was moved by: the phone's clock ahead of the watch's. */
    private var phoneClockOffsetMs = 0L
    private val status = MutableStateFlow(PhoneStatus.CHECKING)
    private val overlay = MutableStateFlow(Overlay())
    private val starting = MutableStateFlow(false)
    private val switchingTo = MutableStateFlow<String?>(null)
    private val notice = MutableStateFlow<WearNotice?>(null)
    private var noticeJob: Job? = null

    // P2: the watch's own playback.
    private val online = MutableStateFlow(true)
    private val headset = MutableStateFlow<WatchHeadset?>(null)
    private val chosenPlace = MutableStateFlow<WearPlace?>(null)
    private val watchInfo = MutableStateFlow<WearTrackInfo?>(null)
    private val watchArt = MutableStateFlow(WatchArt(null, null, null))
    private var lastFailureChecked: WatchSession? = null

    private val _phoneVolume = MutableStateFlow<VolumeLevel?>(null)
    private val _watchVolume = MutableStateFlow(readWatchVolume())
    private val volumeSteps = AtomicInteger(0)
    private val volumeTurned = Channel<Unit>(Channel.CONFLATED)

    // The track list (the Library's next level): what's open, and the lists read lately.
    private val listCache = TrackListCache()
    private val _browse = MutableStateFlow<BrowseState?>(null)
    private var browseJob: Job? = null

    /** The album or playlist open on the track list; null while none is. */
    val browse: StateFlow<BrowseState?> = _browse.asStateFlow()

    private data class Published(
        val nowPlaying: NowPlayingCard? = null,
        val library: List<ContinueCard> = emptyList(),
        val memories: List<MemoryCard> = emptyList(),
        val profiles: List<WearProfile> = emptyList(),
    )

    /** This watch's changes not yet in a published copy, per track. */
    private data class Overlay(
        val trackId: String? = null,
        val playing: Boolean? = null,
        val rating: Pending<Float?>? = null,
        val favorite: Pending<Boolean>? = null,
    )

    private data class Pending<T>(val value: T)

    private data class WatchPart(
        val session: WatchSession?,
        val info: WearTrackInfo?,
        val art: WatchArt,
        val readiness: WatchReadiness,
        val chosen: WearPlace?,
        val headset: WatchHeadset?,
        val online: Boolean,
    )

    private val readiness: StateFlow<WatchReadiness> = combine(published, logins.logins, status, online) { p, l, s, o ->
        val active = p.profiles.firstOrNull { it.active }
        WearPlayRules.readiness(active, active?.id?.let(l::containsKey) == true, s == PhoneStatus.CONNECTED, o)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WatchReadiness.UNSUPPORTED)

    private val watchPart = combine(
        combine(playback.session, watchInfo, watchArt) { s, i, a -> Triple(s, i, a) },
        combine(readiness, chosenPlace, headset, online) { r, c, h, o -> listOf(r, c, h, o) },
    ) { (session, info, art), rest ->
        WatchPart(
            session = session,
            info = info,
            art = art,
            readiness = rest[0] as WatchReadiness,
            chosen = rest[1] as WearPlace?,
            headset = rest[2] as WatchHeadset?,
            online = rest[3] as Boolean,
        )
    }

    val state: StateFlow<WearUiState> = combine(
        combine(published, status, overlay) { p, s, o -> Triple(p, s, o) },
        combine(starting, notice, switchingTo) { a, b, c -> Triple(a, b, c) },
        watchPart,
    ) { (p, s, o), (start, n, switching), w ->
        val watchCard = w.session?.let { watchCard(it, w, p.nowPlaying) }
        WearUiState(
            status = s,
            nowPlaying = watchCard ?: p.nowPlaying?.let { card -> applyOverlay(card, o) },
            library = p.library,
            memories = p.memories,
            profiles = p.profiles,
            switchingTo = switching,
            starting = start,
            notice = n,
            readiness = w.readiness,
            playingOn = if (watchCard != null) WearPlace.WATCH else WearPlace.PHONE,
            nextPlace = WearPlayRules.place(w.chosen, w.session != null, w.readiness),
            watch = w.session?.let { session ->
                WatchUi(
                    waitingForHeadset = session.waitingForHeadset,
                    headsetName = w.headset?.name,
                    headsetConnected = w.headset != null,
                    problem = problemOf(session, w.online),
                )
            },
            headsetName = w.headset?.name,
            headsetConnected = w.headset != null,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WearUiState())

    /** The volume the crown turns: the watch's own while it plays, else the phone's. Null until known. */
    val volume: StateFlow<VolumeLevel?> = combine(
        state.map { it.playingOn }.distinctUntilChanged(),
        _phoneVolume,
        _watchVolume,
    ) { on, phone, watch -> if (on == WearPlace.WATCH) watch else phone }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            link.items().collect { item ->
                when (item) {
                    is PhoneItem.NowPlaying -> {
                        val card = item.state?.takeIf { it.trackId != null }
                            ?.let { NowPlayingCard(it, item.cover).onWatchClock(phoneClockOffsetMs) }
                        published.update { it.copy(nowPlaying = card) }
                        // A new copy from the phone is the truth again for what it now covers: the play state
                        // always (the phone acted on the press, or didn't), a rating or heart once it shows it.
                        overlay.update { o -> o.settledBy(card) }
                        val np = card?.state
                        if (np != null && np.maxVolume > 0 && _phoneVolume.value == null) {
                            _phoneVolume.value = VolumeLevel(np.volume, np.maxVolume)
                        }
                    }
                    is PhoneItem.Library -> published.update { it.copy(library = item.cards) }
                    is PhoneItem.Profiles -> {
                        published.update { it.copy(profiles = item.items) }
                        revokeAgainst(item.items)
                    }
                    is PhoneItem.Memories -> published.update { it.copy(memories = item.cards) }
                }
            }
        }
        viewModelScope.launch { link.status().distinctUntilChanged().collect { status.value = it } }
        // The phone's card runs on this watch's clock; a better reading of the two clocks moves it along.
        viewModelScope.launch {
            link.phoneClockOffsetMs.collect { offset ->
                val delta = offset - phoneClockOffsetMs
                phoneClockOffsetMs = offset
                if (delta != 0L) published.update { p -> p.copy(nowPlaying = p.nowPlaying?.onWatchClock(delta)) }
            }
        }
        // Once connected, ask for a fresh copy: the stored one may be from before the phone app last ran.
        viewModelScope.launch {
            status.filter { it == PhoneStatus.CONNECTED }.first()
            link.send(WearCommand.Refresh)?.let(::takeVolume)
        }
        viewModelScope.launch { sendVolumeSteps() }
        // P2: the watch's own playback, network and headphones.
        viewModelScope.launch { playback.attachIfRunning() }
        viewModelScope.launch { WatchNetwork.online(application).collect { online.value = it } }
        viewModelScope.launch { WatchOutput.headsets(application).collect { headset.value = it } }
        viewModelScope.launch { describeWatchSongs() }
        viewModelScope.launch { checkWatchFailures() }
        // A track list waiting for the phone loads by itself once it's back.
        viewModelScope.launch {
            status.collect { s ->
                val waiting = _browse.value?.problem?.let { it in WAITING_FOR_PHONE } == true
                if (s == PhoneStatus.CONNECTED && waiting) loadList(force = true)
            }
        }
    }

    override fun onCleared() {
        playback.release()
        super.onCleared()
    }

    // ── P2: the watch's own song as the player's card ─────────────────

    private fun watchCard(session: WatchSession, w: WatchPart, phoneCard: NowPlayingCard?): NowPlayingCard {
        val track = session.track
        val info = w.info?.takeIf { it.trackId == track.trackId }
        val np = WearNowPlaying(
            trackId = track.trackId,
            profileId = track.profileId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            playing = session.playing,
            positionMs = session.positionMs,
            durationMs = session.durationMs,
            snapshotAtMs = session.snapshotAtMs,
            rating = info?.rating,
            canRate = true,
            favorite = info?.favorite ?: track.starred,
            canFavorite = info?.canFavorite ?: true,
            seedArgb = w.art.seedArgb ?: phoneCard?.state?.seedArgb,
            outputKind = if (w.headset != null) WearOutputKind.HEADPHONES else WearOutputKind.SPEAKER,
            outputName = w.headset?.name,
            connecting = session.playing && session.buffering,
            notes = info?.notes.orEmpty(),
            noteCount = info?.noteCount ?: 0,
            albumId = track.albumId?.let { "subsonic:$it" },
        )
        return NowPlayingCard(np, w.art.cover)
    }

    private fun problemOf(session: WatchSession, online: Boolean): WatchProblem? = when {
        session.failure != null -> when (session.failure) {
            StreamFailure.OFFLINE -> WatchProblem.OFFLINE
            StreamFailure.SIGNED_OUT -> WatchProblem.SIGNED_OUT
            StreamFailure.NOT_FOUND -> WatchProblem.NOT_FOUND
            StreamFailure.FAILED -> if (online) WatchProblem.FAILED else WatchProblem.OFFLINE
        }
        !online && (session.playing || session.buffering) -> WatchProblem.OFFLINE
        else -> null
    }

    /** The phone's rating, heart and notes for each song the watch plays (when the phone is there). */
    private suspend fun describeWatchSongs() {
        combine(playback.session.map { it?.track }.distinctUntilChanged { a, b -> a?.trackId == b?.trackId }, status) {
                track,
                s,
            ->
            track to s
        }.collect { (track, s) ->
            if (track == null) {
                watchInfo.value = null
                return@collect
            }
            if (watchInfo.value?.trackId != track.trackId) watchInfo.value = null
            loadWatchCover(track.profileId, track.coverArtId)
            if (s != PhoneStatus.CONNECTED) return@collect
            link.send(WearCommand.DescribeTrack(track.trackId, track.starred))?.track
                ?.takeIf { it.trackId == track.trackId }
                ?.let { watchInfo.value = it }
        }
    }

    /** A song of another album in a playlist: its own cover from the server (the start's colour stays). */
    private suspend fun loadWatchCover(profileId: String, coverArtId: String?) {
        val art = watchArt.value
        if (coverArtId == null || (coverArtId == art.coverArtId && art.cover != null)) return
        val login = logins.get(profileId) ?: return
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val url = catalog.client(login).coverArtUrl(coverArtId, COVER_PX)
                http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    response.body.byteStream().use(BitmapFactory::decodeStream)
                }
            }.getOrNull()
        }
        if (bitmap != null) watchArt.update { it.copy(coverArtId = coverArtId, cover = bitmap.asImageBitmap()) }
    }

    /**
     * A playback error may be a revoked or stale sign-in (a password changed on the server): ask the server;
     * if it refuses the token, forget it and ask the phone for a new one, then try again.
     */
    private suspend fun checkWatchFailures() {
        playback.session.collect { session ->
            val failure = session?.failure ?: return@collect
            if (failure == StreamFailure.OFFLINE || failure == StreamFailure.NOT_FOUND) return@collect
            if (lastFailureChecked?.track?.trackId == session.track.trackId) return@collect
            lastFailureChecked = session
            val login = logins.get(session.track.profileId) ?: return@collect
            if (catalog.stillSignedIn(login) == false) {
                logins.forget(login.profileId)
                val profile = published.value.profiles.firstOrNull { it.id == login.profileId } ?: return@collect
                if (ensureLogin(profile) != null) playback.setPlaying(true)
            }
        }
    }

    /** The phone's account list changed: forget grants it no longer backs, and stop a revoked session. */
    private fun revokeAgainst(profiles: List<WearProfile>) {
        val forgotten = logins.retain(profiles, listKnown = true)
        val playingProfile = playback.session.value?.track?.profileId
        if (playingProfile != null && playingProfile in forgotten) playback.stop()
    }

    /** The grant for [profile]: stored, or asked of the phone now (the phone must be reachable). */
    private suspend fun ensureLogin(profile: WearProfile): WearSubsonicLogin? {
        logins.get(profile.id)?.let { return it }
        if (!profile.watchPlayable) return null
        val grant = link.requestLogin(profile.id)
        if (grant == null) {
            showNotice(WearNotice.WATCH_NEEDS_PHONE)
            return null
        }
        val login = grant.login?.takeIf { grant.ok && it.profileId == profile.id }
        if (login == null) {
            showNotice(WearNotice.WATCH_SIGNED_OUT)
            return null
        }
        logins.put(login)
        return login
    }

    // ── Transport, routed to whichever plays ──────────────────────────

    private val watchShown: Boolean get() = state.value.playingOn == WearPlace.WATCH

    private fun applyOverlay(card: NowPlayingCard, o: Overlay): NowPlayingCard {
        if (o.trackId != card.state.trackId) return card
        var state = card.state
        o.playing?.let { state = state.copy(playing = it) }
        o.rating?.let { state = state.copy(rating = it.value) }
        o.favorite?.let { state = state.copy(favorite = it.value) }
        return card.copy(state = state)
    }

    fun togglePlaying() {
        val np = state.value.nowPlaying?.state ?: return
        if (watchShown) {
            playback.setPlaying(!np.playing)
            return
        }
        val target = !np.playing
        overlay.update { it.forTrack(np.trackId).copy(playing = target) }
        command(WearCommand.SetPlaying(target)) { overlay.update { o -> o.copy(playing = null) } }
    }

    fun next() = if (watchShown) playback.next() else command(WearCommand.Next)

    fun previous() = if (watchShown) playback.previous() else command(WearCommand.Previous)

    /** The crown turned [steps] volume steps (positive = up) while Now Playing was on screen. */
    fun adjustVolume(steps: Int) {
        if (steps == 0) return
        if (watchShown) {
            adjustWatchVolume(steps)
            return
        }
        _phoneVolume.update { v -> v?.copy(level = (v.level + steps).coerceIn(0, v.max)) }
        volumeSteps.addAndGet(steps)
        volumeTurned.trySend(Unit)
    }

    private fun readWatchVolume(): VolumeLevel? = audio?.let {
        VolumeLevel(it.getStreamVolume(AudioManager.STREAM_MUSIC), it.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
    }

    private fun adjustWatchVolume(steps: Int) {
        val audio = audio ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val level = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + steps).coerceIn(0, max)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
        _watchVolume.value = readWatchVolume()
    }

    /** Coalesces the crown's steps: one request at a time, carrying every step turned meanwhile. */
    private suspend fun sendVolumeSteps() {
        for (turned in volumeTurned) {
            val steps = volumeSteps.getAndSet(0)
            if (steps == 0) continue
            val result = link.send(WearCommand.AdjustVolume(steps))
            if (result == null) {
                showNotice(WearNotice.PHONE_UNREACHABLE)
            } else if (volumeSteps.get() == 0) {
                // Steps turned meanwhile would be undone by this older answer: the next one carries them.
                takeVolume(result)
            }
        }
    }

    private fun takeVolume(result: WearCommandResult) {
        val level = result.volume ?: return
        val max = result.maxVolume ?: return
        if (max > 0) _phoneVolume.value = VolumeLevel(level, max)
    }

    // ── Ratings, hearts, notes (both places file through the phone's inbox) ──

    /** Rating mode's result, in tenths ([WearRatingSteps.UNRATED] clears the rating). */
    fun setRating(forTrackId: String?, tenths: Int) {
        val np = state.value.nowPlaying?.state ?: return
        val profileId = np.profileId ?: return
        val trackId = np.trackId ?: return
        if (!np.canRate || trackId != forTrackId) return
        val value = WearRatingSteps.ratingOf(tenths)
        if (WearRatingSteps.tenthsOf(np.rating) == tenths) return
        if (watchShown) {
            // The watch's own song: no phone copy to wait for — the watch is where it changed.
            watchInfo.update { (it ?: WearTrackInfo(trackId, canFavorite = np.canFavorite)).copy(rating = value) }
        } else {
            overlay.update { it.forTrack(trackId).copy(rating = Pending(value)) }
            expirePending(trackId)
        }
        viewModelScope.launch {
            if (!link.write(profileId, trackId, WearChange.Rating(value))) {
                overlay.update { it.copy(rating = null) }
                showNotice(WearNotice.FAILED)
            }
        }
    }

    fun toggleFavorite() {
        val np = state.value.nowPlaying?.state ?: return
        val profileId = np.profileId ?: return
        val trackId = np.trackId ?: return
        if (!np.canFavorite) return
        val target = !np.favorite
        if (watchShown) {
            watchInfo.update {
                (it ?: WearTrackInfo(trackId, rating = np.rating, canFavorite = true)).copy(favorite = target)
            }
        } else {
            overlay.update { it.forTrack(trackId).copy(favorite = Pending(target)) }
            expirePending(trackId)
        }
        viewModelScope.launch {
            if (!link.write(profileId, trackId, WearChange.Favorite(target))) {
                overlay.update { it.copy(favorite = null) }
                showNotice(WearNotice.FAILED)
            }
        }
    }

    // ── Starts: on the phone (P1) or on the watch (P2) ────────────────

    fun startContinue() {
        val card = state.value.continueCard ?: return
        startEntity(card.item, card.cover)
    }

    private fun memoryItem(memory: WearMemory) =
        WearContinue(WearEntity.ALBUM, memory.albumId, memory.albumName, memory.artistName, memory.seedArgb)

    private fun startEntity(item: WearContinue, cover: ImageBitmap?) {
        if (state.value.nextPlace == WearPlace.WATCH) {
            startOnWatch(item, cover, item.seedArgb)
        } else {
            start(WearCommand.Start(item.entity, item.id, item.title, item.subtitle))
        }
    }

    /**
     * Plays [item] on the watch: signs in through the phone if needed, loads its songs from the server, and
     * starts them — waiting for headphones if none are connected (the screens offer the output switcher).
     * One place at a time: the phone pauses.
     */
    private fun startOnWatch(
        item: WearContinue,
        cover: ImageBitmap?,
        seedArgb: Int?,
        startTrackId: String? = null,
        positionMs: Long = 0L,
        continued: Boolean = false,
        shuffle: Boolean = false,
        preloaded: List<WatchTrack>? = null,
        onStarted: () -> Unit = {},
    ) {
        if (starting.value) return
        val profile = state.value.activeProfile?.takeIf { it.watchPlayable } ?: return
        starting.value = true
        viewModelScope.launch {
            try {
                if (state.value.readiness == WatchReadiness.OFFLINE) {
                    showNotice(WearNotice.WATCH_OFFLINE)
                    return@launch
                }
                ensureLogin(profile) ?: return@launch
                val rawId = item.id.substringAfter(':')
                val loaded = try {
                    preloaded?.takeIf { it.isNotEmpty() && it.all { t -> t.profileId == profile.id } }
                        ?: catalog.queue(profile.id, item.entity, rawId)
                } catch (error: StreamException) {
                    showNotice(
                        when (error.failure) {
                            StreamFailure.OFFLINE -> WearNotice.WATCH_OFFLINE
                            StreamFailure.SIGNED_OUT -> {
                                logins.forget(profile.id)
                                WearNotice.WATCH_SIGNED_OUT
                            }
                            StreamFailure.NOT_FOUND -> WearNotice.WATCH_NOT_FOUND
                            StreamFailure.FAILED -> WearNotice.FAILED
                        },
                    )
                    return@launch
                }
                // Shuffle: Yoin's own order, like the phone page's Shuffle (no song picked).
                val tracks = if (shuffle) loaded.shuffled() else loaded
                val index = if (shuffle) 0 else WearPlayRules.startIndex(tracks.map { it.trackId }, startTrackId)
                watchArt.value = WatchArt(tracks[index].coverArtId, cover, seedArgb)
                playback.start(tracks, index, positionMs, item.copy(seedArgb = null), continued)
                chosenPlace.value = null
                onStarted()
                val phone = published.value.nowPlaying?.state
                if (phone?.playing == true && status.value == PhoneStatus.CONNECTED) {
                    link.send(WearCommand.SetPlaying(false))
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                showNotice(WearNotice.FAILED)
            } finally {
                starting.value = false
            }
        }
    }

    /**
     * The play-location choice ([WearUiState.nextPlace], the player's location key). Picking the other place
     * while something plays moves it there — same song, same moment; otherwise it's where the next start goes.
     */
    fun choosePlace(place: WearPlace) {
        val now = state.value
        val phonePlaying = now.playingOn == WearPlace.PHONE && now.nowPlaying != null
        when {
            place == WearPlace.WATCH && now.playingOn == WearPlace.PHONE && phonePlaying -> moveToWatch()
            place == WearPlace.PHONE && now.playingOn == WearPlace.WATCH -> moveToPhone()
            else -> chosenPlace.value = place
        }
    }

    /** The phone's song continues on the watch: its album from the server, from that song at that moment. */
    private fun moveToWatch() {
        val card = published.value.nowPlaying ?: return
        val np = card.state
        val albumId = np.albumId?.takeIf { it.startsWith("subsonic:") }
        val trackId = np.trackId?.takeIf { it.startsWith("subsonic:") }
        if (albumId == null || trackId == null || state.value.readiness == WatchReadiness.UNSUPPORTED) {
            showNotice(WearNotice.WATCH_CANT_MOVE)
            return
        }
        val position = WearClock.positionAt(np, System.currentTimeMillis())
        startOnWatch(
            item = WearContinue(WearEntity.ALBUM, albumId, np.album.orEmpty(), np.artist),
            cover = card.cover,
            seedArgb = np.seedArgb,
            startTrackId = trackId,
            positionMs = position,
            continued = true,
        )
    }

    /** The watch's song continues on the phone (its album or playlist, from that song); the watch stops. */
    private fun moveToPhone() {
        val session = playback.session.value ?: return
        val track = session.track
        val context = session.context
            ?: track.albumId?.let { WearContinue(WearEntity.ALBUM, "subsonic:$it", track.album.orEmpty(), track.artist) }
        if (context == null) {
            playback.handOff()
            return
        }
        if (starting.value) return
        starting.value = true
        val position = WearClock.positionAt(
            WearNowPlaying(
                playing = session.playing,
                positionMs = session.positionMs,
                durationMs = session.durationMs,
                snapshotAtMs = session.snapshotAtMs,
            ),
            System.currentTimeMillis(),
        )
        viewModelScope.launch {
            try {
                val command = WearCommand.Start(
                    entity = context.entity,
                    id = context.id,
                    title = context.title,
                    subtitle = context.subtitle,
                    startTrackId = track.trackId,
                    positionMs = position,
                )
                if (handle(link.send(command))) {
                    playback.handOff()
                    chosenPlace.value = null
                }
            } finally {
                starting.value = false
            }
        }
    }

    /** No headphones: the system's output switcher (or Bluetooth settings). */
    fun chooseOutput() {
        if (!WatchOutput.chooseOutput(getApplication())) showNotice(WearNotice.FAILED)
    }

    /** The user picked the watch speaker for this session. */
    fun allowSpeaker() = playback.allowSpeaker()

    // ── The track list: an album's or playlist's songs ───────────────

    /** Opens the songs of a Library item (its cover and title show at once, the songs once read). */
    fun openLibraryItem(item: WearContinue) {
        openList(item, state.value.library.firstOrNull { it.item.id == item.id }?.cover)
    }

    fun openMemory(memory: WearMemory) {
        openList(memoryItem(memory), state.value.memories.firstOrNull { it.memory.sessionId == memory.sessionId }?.cover)
    }

    private fun openList(item: WearContinue, cover: ImageBitmap?) {
        browseJob?.cancel()
        _browse.value = BrowseState(item, cover)
        loadList(force = false)
    }

    /** The track list's Retry: read it again even if a fresh copy is kept. */
    fun retryList() = loadList(force = true)

    /** The track list of [item] closed (swiped away, or a start left it); a newer one opened meanwhile stays. */
    fun closeList(item: WearContinue?) {
        if (item != null && _browse.value?.item != item) return
        browseJob?.cancel()
        browseJob = null
        _browse.value = null
    }

    /**
     * Reads the open list: from the phone (any service, with its ratings) — or, when the next start plays on the
     * watch (P2), from the server, the very songs a start there plays, with the phone's ratings added when it
     * answers. A list read in the last few minutes shows at once ([TrackListCache]); an older one shows while it
     * is read again.
     */
    private fun loadList(force: Boolean) {
        val shown = _browse.value ?: return
        val item = shown.item
        val profileId = state.value.activeProfile?.id ?: state.value.nowPlaying?.state?.profileId
        if (profileId == null) {
            val problem = if (status.value == PhoneStatus.CONNECTED) BrowseProblem.NO_ACCOUNT else BrowseProblem.PHONE_UNREACHABLE
            _browse.value = shown.copy(loading = false, problem = problem)
            return
        }
        val key = TrackListCache.Key(profileId, item.entity, item.id)
        if (!force) {
            listCache.fresh(key, System.currentTimeMillis())?.let { entry ->
                _browse.value = shown.copy(list = entry.list, loading = false, problem = null)
                return
            }
        }
        _browse.value = shown.copy(list = shown.list ?: listCache.get(key)?.list, loading = true, problem = null)
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            val outcome = if (state.value.nextPlace == WearPlace.WATCH) {
                listFromServer(profileId, item)
            } else {
                listFromPhone(profileId, item)
            }
            val current = _browse.value?.takeIf { it.item.id == item.id } ?: return@launch
            _browse.value = when (outcome) {
                is ListOutcome.Loaded -> {
                    listCache.put(key, TrackListCache.Entry(outcome.list, System.currentTimeMillis(), outcome.queue))
                    current.copy(list = outcome.list, loading = false, problem = null)
                }
                // A list already shown stays on a failed refresh; one that's gone (or empty now) goes.
                is ListOutcome.Failed -> if (current.list != null && outcome.problem != BrowseProblem.EMPTY) {
                    current.copy(loading = false)
                } else {
                    current.copy(list = null, loading = false, problem = outcome.problem)
                }
            }
        }
    }

    private sealed interface ListOutcome {
        data class Loaded(val list: WearTrackList, val queue: List<WatchTrack>?) : ListOutcome

        data class Failed(val problem: BrowseProblem) : ListOutcome
    }

    private suspend fun listFromPhone(profileId: String, item: WearContinue): ListOutcome {
        val answer = phoneList(profileId, item) ?: return ListOutcome.Failed(BrowseProblem.PHONE_UNREACHABLE)
        val list = answer.list
        if (answer.ok && list != null) {
            return if (list.tracks.isEmpty()) ListOutcome.Failed(BrowseProblem.EMPTY) else ListOutcome.Loaded(list, null)
        }
        return ListOutcome.Failed(
            when (answer.error) {
                WearTracksError.NO_ACCOUNT -> BrowseProblem.NO_ACCOUNT
                WearTracksError.NOT_FOUND -> BrowseProblem.EMPTY
                WearTracksError.FAILED, WearTracksError.UNSUPPORTED, null -> BrowseProblem.FAILED
            },
        )
    }

    private suspend fun phoneList(profileId: String, item: WearContinue) = if (status.value == PhoneStatus.CONNECTED) {
        link.requestTracks(WearTracksRequest(profileId, item.entity, item.id))
    } else {
        null
    }

    /** P2: the server's songs (the watch plays exactly these), with the phone's ratings when it answers. */
    private suspend fun listFromServer(profileId: String, item: WearContinue): ListOutcome = coroutineScope {
        val profile = state.value.profiles.firstOrNull { it.id == profileId && it.watchPlayable }
            ?: return@coroutineScope listFromPhone(profileId, item)
        val phone = async { phoneList(profileId, item)?.list?.takeIf { it.tracks.isNotEmpty() } }
        val connected = status.value == PhoneStatus.CONNECTED
        var problem: BrowseProblem? = null
        var tracks: List<WatchTrack>? = null
        val login = logins.get(profileId) ?: if (connected) ensureLogin(profile) else null
        when {
            login == null -> problem = if (connected) BrowseProblem.WATCH_SIGNED_OUT else BrowseProblem.WATCH_NEEDS_PHONE
            state.value.readiness == WatchReadiness.OFFLINE -> problem = BrowseProblem.WATCH_OFFLINE
            else -> try {
                tracks = catalog.queue(profileId, item.entity, item.id.substringAfter(':'))
            } catch (error: StreamException) {
                problem = when (error.failure) {
                    StreamFailure.OFFLINE -> BrowseProblem.WATCH_OFFLINE
                    StreamFailure.SIGNED_OUT -> {
                        logins.forget(profileId)
                        BrowseProblem.WATCH_SIGNED_OUT
                    }
                    StreamFailure.NOT_FOUND -> BrowseProblem.EMPTY
                    StreamFailure.FAILED -> BrowseProblem.FAILED
                }
            }
        }
        val phoneList = phone.await()
        when {
            tracks != null -> {
                val server = WearTrackList(
                    entity = item.entity,
                    id = item.id,
                    title = item.title,
                    subtitle = item.subtitle,
                    tracks = tracks.map(WatchTrack::row),
                    total = tracks.size,
                )
                ListOutcome.Loaded(WearTrackListRules.withPhone(server, phoneList), tracks)
            }
            // The server can't be read from here now, but the phone listed it: show the phone's copy.
            phoneList != null && problem != BrowseProblem.EMPTY -> ListOutcome.Loaded(phoneList, null)
            else -> ListOutcome.Failed(problem ?: BrowseProblem.FAILED)
        }
    }

    /**
     * Plays the open list from [trackId] (a row), from its start (Play, [trackId] null) or shuffled, where the
     * next start goes: the phone (the queue is the album or playlist there), or the watch (the server's songs,
     * the ones the list shows when it read them there). [onStarted] once it plays.
     */
    fun playFromList(trackId: String?, shuffle: Boolean = false, onStarted: () -> Unit = {}) {
        val shown = _browse.value ?: return
        val item = shown.item
        if (state.value.nextPlace == WearPlace.WATCH) {
            val queue = state.value.activeProfile?.id?.let { profileId ->
                listCache.fresh(TrackListCache.Key(profileId, item.entity, item.id), System.currentTimeMillis())?.queue
            }
            startOnWatch(
                item = item,
                cover = shown.cover,
                seedArgb = item.seedArgb,
                startTrackId = trackId,
                shuffle = shuffle,
                preloaded = queue,
                onStarted = onStarted,
            )
        } else {
            start(
                WearCommand.Start(
                    entity = item.entity,
                    id = item.id,
                    title = item.title,
                    subtitle = item.subtitle,
                    startTrackId = trackId,
                    shuffle = shuffle,
                ),
                onStarted,
            )
        }
    }

    // ── Phone-only actions (P1) ───────────────────────────────────────

    /**
     * Switches Yoin on the phone to [profileId] (the user confirmed: it stops what plays). True when the phone
     * says the account is in use.
     */
    fun switchProfile(profileId: String, onDone: (Boolean) -> Unit = {}) {
        if (switchingTo.value != null) return
        switchingTo.value = profileId
        viewModelScope.launch {
            try {
                onDone(handle(link.send(WearCommand.SwitchProfile(profileId))))
            } finally {
                switchingTo.value = null
            }
        }
    }

    /** Where the playing song is now, to anchor a note at the moment dictation starts. */
    fun notePosition(): Long? = state.value.nowPlaying?.state?.let {
        WearClock.positionAt(
            it,
            System.currentTimeMillis()
        )
    }

    /** A note dictated on the song page, filed for the phone like a rating (kept until it lands). */
    fun addNote(text: String, positionMs: Long?) {
        val np = state.value.nowPlaying?.state ?: return
        val profileId = np.profileId ?: return
        val trackId = np.trackId ?: return
        val clean = text.trim().takeIf { it.isNotEmpty() } ?: return
        if (!np.canRate) return
        viewModelScope.launch {
            val change = WearChange.Note(clean, positionMs, np.title, np.artist.orEmpty())
            showNotice(if (link.write(profileId, trackId, change)) WearNotice.NOTE_SAVED else WearNotice.FAILED)
        }
    }

    private fun start(command: WearCommand.Start, onStarted: () -> Unit = {}) {
        if (starting.value) return
        starting.value = true
        viewModelScope.launch {
            try {
                if (handle(link.send(command))) onStarted()
            } finally {
                starting.value = false
            }
        }
    }

    private fun command(command: WearCommand, onFailure: () -> Unit = {}) {
        viewModelScope.launch {
            if (!handle(link.send(command))) onFailure()
        }
    }

    /** True when the phone did it; else the reason is shown. */
    private fun handle(result: WearCommandResult?): Boolean {
        if (result == null) {
            showNotice(WearNotice.PHONE_UNREACHABLE)
            return false
        }
        takeVolume(result)
        if (result.ok) return true
        showNotice(
            when (result.error) {
                WearError.NOTHING_PLAYING -> WearNotice.NOTHING_PLAYING
                WearError.OPEN_PHONE -> WearNotice.OPEN_PHONE
                WearError.NO_ACCOUNT -> WearNotice.NO_ACCOUNT
                WearError.SWITCH_FAILED -> WearNotice.SWITCH_FAILED
                WearError.UNSUPPORTED, null -> WearNotice.FAILED
            },
        )
        return false
    }

    private fun showNotice(value: WearNotice) {
        noticeJob?.cancel()
        notice.value = value
        noticeJob = viewModelScope.launch {
            delay(NOTICE_MS)
            notice.value = null
        }
    }

    /** This card with its snapshot moved off the phone's clock by [offsetMs] ([PhoneClock]). */
    private fun NowPlayingCard.onWatchClock(offsetMs: Long): NowPlayingCard = if (offsetMs == 0L) {
        this
    } else {
        copy(state = state.copy(snapshotAtMs = PhoneClock.toWatch(state.snapshotAtMs, offsetMs)))
    }

    private fun Overlay.settledBy(card: NowPlayingCard?): Overlay {
        val np = card?.state ?: return Overlay()
        if (np.trackId != trackId) return Overlay()
        return copy(
            playing = null,
            rating = rating?.takeIf { WearRatingSteps.tenthsOf(it.value) != WearRatingSteps.tenthsOf(np.rating) },
            favorite = favorite?.takeIf { it.value != np.favorite },
        )
    }

    /**
     * A write the phone didn't take (a newer rating there, another account) never shows up in its copies:
     * after [PENDING_MS] the published value stands again.
     */
    private fun expirePending(trackId: String) {
        viewModelScope.launch {
            delay(PENDING_MS)
            overlay.update { o -> if (o.trackId == trackId) o.copy(rating = null, favorite = null) else o }
        }
    }

    private fun Overlay.forTrack(trackId: String?): Overlay = if (this.trackId == trackId) {
        this
    } else {
        Overlay(
            trackId = trackId
        )
    }

    private companion object {
        const val NOTICE_MS = 2_500L
        const val PENDING_MS = 20_000L
        const val COVER_PX = 256

        /** Track-list problems that clear up once the phone is back. */
        val WAITING_FOR_PHONE = setOf(BrowseProblem.PHONE_UNREACHABLE, BrowseProblem.WATCH_NEEDS_PHONE)
    }
}
