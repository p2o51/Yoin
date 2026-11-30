package com.gpo.yoin.wear.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.shared.wear.WearChange
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearCommand
import com.gpo.yoin.shared.wear.WearCommandResult
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearError
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.MemoryCard
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.PhoneItem
import com.gpo.yoin.wear.data.PhoneLink
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.data.WearUiState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The phone's media volume as the crown turns it: [level] of [max] steps. */
data class VolumeLevel(val level: Int, val max: Int)

/**
 * The watch app's state: the phone's published items with this watch's own changes laid over them until the
 * phone's next copy confirms them (a play press, a rating, a heart), and the commands that make them.
 */
class WearViewModel(application: Application) : AndroidViewModel(application) {
    private val link = PhoneLink(application)

    private val published = MutableStateFlow(Published())
    private val status = MutableStateFlow(PhoneStatus.CHECKING)
    private val overlay = MutableStateFlow(Overlay())
    private val starting = MutableStateFlow(false)
    private val switchingTo = MutableStateFlow<String?>(null)
    private val notice = MutableStateFlow<WearNotice?>(null)
    private var noticeJob: Job? = null

    private val _volume = MutableStateFlow<VolumeLevel?>(null)

    /** The phone's media volume, the crown's turns already counted in. Null until the phone said. */
    val volume: StateFlow<VolumeLevel?> = _volume.asStateFlow()
    private val volumeSteps = AtomicInteger(0)
    private val volumeTurned = Channel<Unit>(Channel.CONFLATED)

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

    val state: StateFlow<WearUiState> = combine(
        combine(published, status, overlay) { p, s, o -> Triple(p, s, o) },
        starting,
        notice,
        switchingTo,
    ) { (p, s, o), start, n, switching ->
        WearUiState(
            status = s,
            nowPlaying = p.nowPlaying?.let { card -> applyOverlay(card, o) },
            library = p.library,
            memories = p.memories,
            profiles = p.profiles,
            switchingTo = switching,
            starting = start,
            notice = n,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WearUiState())

    init {
        viewModelScope.launch {
            link.items().collect { item ->
                when (item) {
                    is PhoneItem.NowPlaying -> {
                        val card = item.state?.takeIf { it.trackId != null }?.let { NowPlayingCard(it, item.cover) }
                        published.update { it.copy(nowPlaying = card) }
                        // A new copy from the phone is the truth again for what it now covers: the play state
                        // always (the phone acted on the press, or didn't), a rating or heart once it shows it.
                        overlay.update { o -> o.settledBy(card) }
                        val np = card?.state
                        if (np != null && np.maxVolume > 0 && _volume.value == null) {
                            _volume.value = VolumeLevel(np.volume, np.maxVolume)
                        }
                    }
                    is PhoneItem.Library -> published.update { it.copy(library = item.cards) }
                    is PhoneItem.Profiles -> published.update { it.copy(profiles = item.items) }
                    is PhoneItem.Memories -> published.update { it.copy(memories = item.cards) }
                }
            }
        }
        viewModelScope.launch { link.status().distinctUntilChanged().collect { status.value = it } }
        // Once connected, ask for a fresh copy: the stored one may be from before the phone app last ran.
        viewModelScope.launch {
            status.filter { it == PhoneStatus.CONNECTED }.first()
            link.send(WearCommand.Refresh)?.let(::takeVolume)
        }
        viewModelScope.launch { sendVolumeSteps() }
    }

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
        val target = !np.playing
        overlay.update { it.forTrack(np.trackId).copy(playing = target) }
        command(WearCommand.SetPlaying(target)) { overlay.update { o -> o.copy(playing = null) } }
    }

    fun next() = command(WearCommand.Next)

    fun previous() = command(WearCommand.Previous)

    /** The crown turned [steps] volume steps (positive = up) while Now Playing was on screen. */
    fun adjustVolume(steps: Int) {
        if (steps == 0) return
        _volume.update { v -> v?.copy(level = (v.level + steps).coerceIn(0, v.max)) }
        volumeSteps.addAndGet(steps)
        volumeTurned.trySend(Unit)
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
        if (max > 0) _volume.value = VolumeLevel(level, max)
    }

    /** Rating mode's result, in tenths ([WearRatingSteps.UNRATED] clears the rating). */
    fun setRating(forTrackId: String?, tenths: Int) {
        val np = state.value.nowPlaying?.state ?: return
        val profileId = np.profileId ?: return
        val trackId = np.trackId ?: return
        if (!np.canRate || trackId != forTrackId) return
        val value = WearRatingSteps.ratingOf(tenths)
        if (WearRatingSteps.tenthsOf(np.rating) == tenths) return
        overlay.update { it.forTrack(trackId).copy(rating = Pending(value)) }
        expirePending(trackId)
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
        overlay.update { it.forTrack(trackId).copy(favorite = Pending(target)) }
        expirePending(trackId)
        viewModelScope.launch {
            if (!link.write(profileId, trackId, WearChange.Favorite(target))) {
                overlay.update { it.copy(favorite = null) }
                showNotice(WearNotice.FAILED)
            }
        }
    }

    fun startContinue() {
        val item = state.value.continueCard?.item ?: return
        start(WearCommand.Start(item.entity, item.id, item.title, item.subtitle))
    }

    fun startLibraryItem(item: WearContinue) {
        start(WearCommand.Start(item.entity, item.id, item.title, item.subtitle))
    }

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

    fun startMemory(memory: WearMemory) {
        start(WearCommand.Start(WearEntity.ALBUM, memory.albumId, memory.albumName, memory.artistName))
    }

    private fun start(command: WearCommand.Start) {
        if (starting.value) return
        starting.value = true
        viewModelScope.launch {
            try {
                handle(link.send(command))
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
    }
}
