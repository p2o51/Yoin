package com.gpo.yoin.ui.nowplaying

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.LinkedSongRatings
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackService
import com.gpo.yoin.player.SpatialAudioState
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.R
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.data.playlist.RepositoryPlaylistPickerBackend
import com.gpo.yoin.shared.playlist.PlaylistPickerSort
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.NoteSaveRequest
import com.gpo.yoin.ui.component.QueueRow
import com.gpo.yoin.ui.navigation.keyboard.KeyboardSeek
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Duration a skip-previous direction outlives the resulting track change so the incoming cover
 * reads it on entry while subsequent auto-advances return to forward motion.
 */
internal const val SKIP_DIRECTION_HOLD_MS = 1_000L

@OptIn(ExperimentalCoroutinesApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class NowPlayingViewModel(
    private val playbackManager: PlaybackManager,
    private val repository: YoinRepository,
    private val castManager: CastManager,
    private val onPlaylistMutated: () -> Unit = {},
    private val lyricHintStore: LyricHintStore = LyricHintStore.InMemory(),
    private val dlnaManager: DlnaManager? = null,
    private val spatialAudio: StateFlow<SpatialAudioState> = MutableStateFlow(SpatialAudioState()),
    private val spotifyDeviceMemory: SpotifyDeviceMemory = SpotifyDeviceMemory.InMemory(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val linkedSongRatings: LinkedSongRatings = LinkedSongRatings.None,
    /** The app's shared lyrics loader; null builds one for this model alone (tests). */
    private val lyricsLoader: LyricsLoadCoordinator? = null,
    /** Where Add to playlist's writes run: the app's scope, so they outlive this window. */
    private val playlistWriteScope: CoroutineScope? = null,
    /** Where a temporary track (an Inbox entry's own audio) can be kept: 收进资料库 (Inbox phase 2). */
    private val temporaryKeep: TemporaryKeep = TemporaryKeep.None,
    /** The AI settings; About writes itself unless [AiProviderPrefs.aboutAutoGenerate] is off. */
    private val aiProviderPrefs: StateFlow<AiProviderPrefs> = MutableStateFlow(AiProviderPrefs()),
) : ViewModel() {

    /** Share-as-image state retained across configuration changes (lyrics selection, open sheets). */
    internal val shareRetained = ShareRetained()

    /** Whether the stage was Expanded before entering two-column layout so collapsing restores it. */
    internal var expandedBeforeTwoColumns: Boolean = false

    private val _stageMode = MutableStateFlow(NowPlayingStageMode.Compact)
    val stageMode: StateFlow<NowPlayingStageMode> = _stageMode.asStateFlow()

    private val _detailPage = MutableStateFlow(NowPlayingDetailPage.Lyrics)
    val detailPage: StateFlow<NowPlayingDetailPage> = _detailPage.asStateFlow()

    // The Queue sheet over the player, here rather than in the composition so Ctrl+Alt+U can open
    // and close it from the shell (QueueSheet; its own button opens it as before).
    private val _queueSheetOpen = MutableStateFlow(false)
    val queueSheetOpen: StateFlow<Boolean> = _queueSheetOpen.asStateFlow()

    private val keyboardSeek = KeyboardSeek(SystemClock::uptimeMillis)

    // The two-column player's About hint (「点击此处以展开关于/笔记」, YOI-146): at most once per open.
    // The song it showed for, so a rotation keeps it without fading it in again.
    private var shelfHintClaimed = false
    private val _shelfHintSongId = MutableStateFlow<String?>(null)
    val shelfHintSongId: StateFlow<String?> = _shelfHintSongId.asStateFlow()

    /**
     * Note draft held in Compose snapshot state (not a StateFlow) so IME composition reads it
     * synchronously and drafts survive closing Now Playing within the same profile.
     */
    val noteDraft = NoteDraftState()
    private var noteDraftProfileId: String? = repository.currentProfileId()

    /** Track id to resolved album/artist links for tracks returned without them (e.g. Apple Music). */
    private val resolvedLinks = MutableStateFlow<Map<String, SongLinks>>(emptyMap())

    /** +1 for forward motion (skip-next / auto-advance), -1 for a single skip-previous transition. */
    private val _skipDirection = MutableStateFlow(1)
    val skipDirection: StateFlow<Int> = _skipDirection.asStateFlow()
    private var skipDirectionReset: Job? = null

    private val currentSongId: StateFlow<MediaId?> = playbackManager.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val playlistController = NowPlayingPlaylistPickerController(
        scope = viewModelScope,
        writeScope = playlistWriteScope ?: viewModelScope,
        currentSongId = currentSongId,
        currentTrack = { playbackManager.playbackState.value.currentTrack },
        backend = RepositoryPlaylistPickerBackend(repository),
        onPlaylistMutated = onPlaylistMutated,
    )

    private val lyricsController = NowPlayingLyricsController(
        scope = viewModelScope,
        playbackState = playbackManager.playbackState,
        currentSongId = currentSongId,
        repository = repository,
        onMessage = playlistController::emitMessage,
        sharedLyricsLoader = lyricsLoader,
    )

    /** The lyrics loader this model loads and prefetches through (the app's shared one in production). */
    internal val lyricsLoaderInUse: LyricsLoadCoordinator get() = lyricsController.loader

    private val aboutController = NowPlayingAboutController(
        scope = viewModelScope,
        playbackState = playbackManager.playbackState,
        currentSongId = currentSongId,
        detailPage = _detailPage.asStateFlow(),
        repository = repository,
        onMessage = playlistController::emitMessage,
        autoGenerate = aiProviderPrefs
            .map { it.aboutAutoGenerate }
            .stateIn(viewModelScope, SharingStarted.Eagerly, aiProviderPrefs.value.aboutAutoGenerate),
    )

    private val devicesController = NowPlayingDevicesController(
        scope = viewModelScope,
        playbackManager = playbackManager,
        repository = repository,
        castManager = castManager,
        dlnaManager = dlnaManager,
        spotifyDeviceMemory = spotifyDeviceMemory,
        clock = clock,
    )

    private val trackActionsController = NowPlayingTrackActionsController(
        scope = viewModelScope,
        playbackState = playbackManager.playbackState,
        currentSongId = currentSongId,
        repository = repository,
        linkedSongRatings = linkedSongRatings,
        onMessage = playlistController::emitMessage,
    )

    val lyricsSearchState: StateFlow<LyricsSearchState> = lyricsController.lyricsSearchState
    val lyricsTranslationSwitchOffers: SharedFlow<LyricsTranslationSwitchOfferUi> =
        lyricsController.lyricsTranslationSwitchOffers
    val askState: StateFlow<AskBarState> = aboutController.askState
    val aboutRegenerating: StateFlow<Set<AlbumScrapbookAboutRef>> = aboutController.aboutRegenerating
    val aboutRegenerated: SharedFlow<AboutRegenerated> = aboutController.aboutRegenerated
    val aboutUiState: StateFlow<AboutUiState> = aboutController.aboutUiState
    val devicesState: StateFlow<DevicesSheetState> = devicesController.devicesState
    /** The Add to playlist sheet while it is open (YOI-49), or null. */
    val playlistPicker: StateFlow<PlaylistPickerUiState?> = playlistController.picker

    /** One-shot confirmations and errors for the shell SnackbarHost. */
    val addToPlaylistMessages: SharedFlow<UiText> = playlistController.addToPlaylistMessages

    /** Add to playlist's Done summary (with Undo) and its per-playlist errors. */
    val playlistNotices: SharedFlow<PlaylistNotice> = playlistController.playlistNotices

    /** A rating cleared back to "not rated" ([clearRating]), emitted for snackbar Undo. */
    val ratingCleared: SharedFlow<RatingCleared> = trackActionsController.ratingCleared

    val notesState: StateFlow<List<SongNote>> = playbackManager.playbackState
        .map { it.currentTrack?.id to it.currentTrackProfileId }
        .distinctUntilChanged()
        .flatMapLatest { (songId, ownerProfileId) ->
            when {
                songId == null -> flowOf(emptyList())
                ownerProfileId != null -> repository.observeNotesForProfile(songId, ownerProfileId)
                else -> repository.observeNotes(songId)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Strips 4Hz position ticks before combining into [uiState] so pure playhead ticks dedupe. */
    private val playbackAndContext = combine(
        playbackManager.playbackState
            .map { it.copy(position = 0L, bufferedPosition = 0L) }
            .distinctUntilChanged(),
        playbackManager.currentActivityContext,
    ) { state, ctx -> state to ctx }

    private val baseUiState = combine(
        playbackAndContext,
        lyricsController.uiState,
        trackActionsController.ratingFlow,
        trackActionsController.trackActionsFlow,
        lyricsController.preloadFlow,
    ) { (state, activityContext), lyricsState, rating, trackActions, preload ->
        buildBaseNowPlayingUiState(
            state = state,
            activityContext = activityContext,
            lyricsState = lyricsState,
            rating = rating,
            trackActions = trackActions,
            preload = preload,
            resolveCoverUrl = repository::resolveCoverUrl,
        )
    }

    private val baseWithAlbum = combine(baseUiState, resolvedLinks) { base, resolved ->
        val links = (base as? NowPlayingUiState.Playing)?.let { resolved[it.songId] }
        if (base is NowPlayingUiState.Playing && links != null) {
            base.copy(
                albumId = base.albumId ?: links.albumId?.toString(),
                artistId = base.artistId ?: links.artistId?.toString(),
            )
        } else {
            base
        }
    }

    val uiState: StateFlow<NowPlayingUiState> = combine(
        baseWithAlbum,
        playbackAndContext,
        PlaybackService.playingFormat,
        PlaybackService.usingDlna,
        spatialAudio,
    ) { base, (state, _), playing, dlna, spatial ->
        applyAudioFormatToUiState(base, state, playing, dlna, spatial)
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NowPlayingUiState.Idle)

    /** 4Hz playhead position kept out of [uiState] and shared eagerly so reopen frames never read stale values. */
    val positionMs: StateFlow<Long> = playbackManager.playbackState
        .map { it.position }
        .stateIn(viewModelScope, SharingStarted.Eagerly, playbackManager.playbackState.value.position)

    /** [positionMs] paired with its owning song id from the same emission. */
    val playhead: StateFlow<NowPlayingPlayhead> = playbackManager.playbackState
        .map { NowPlayingPlayhead(it.currentTrack?.id?.toString(), it.position) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            playbackManager.playbackState.value.let { state ->
                NowPlayingPlayhead(state.currentTrack?.id?.toString(), state.position)
            },
        )

    /** Buffered playhead position, separated from [uiState] and shared eagerly like [positionMs]. */
    val bufferedMs: StateFlow<Long> = playbackManager.playbackState
        .map { it.bufferedPosition }
        .stateIn(viewModelScope, SharingStarted.Eagerly, playbackManager.playbackState.value.bufferedPosition)

    /** Live playWhenReady flag shared eagerly so overlay reopen and buffering dips stay consistent. */
    val isPlayingLive: StateFlow<Boolean> = playbackManager.playbackState
        .map { it.playWhenReady }
        .stateIn(viewModelScope, SharingStarted.Eagerly, playbackManager.playbackState.value.playWhenReady)

    init {
        trackActionsController.startObservingLibraryMembership()
        viewModelScope.launch {
            // collectLatest cancels any previous song's lyrics load immediately on skip; About stays lazy.
            currentSongId.collectLatest { songId ->
                val track = if (songId != null) playbackManager.playbackState.value.currentTrack else null
                trackActionsController.onSongChanged(track)
                aboutController.resetTransientState()
                lyricsController.onSongChanged(songId, track)
            }
        }
        aboutController.startObservingPage()
        lyricsController.startUpNextPrefetch()
        lyricsController.startFollowingSourceOrder()
        devicesController.startObservingDlna()
        viewModelScope.launch {
            playbackManager.playbackState
                .map { it.currentTrack }
                .distinctUntilChangedBy { it?.id }
                .collectLatest { track ->
                    if (track == null || (track.albumId != null && track.artistId != null)) return@collectLatest
                    val key = track.id.toString()
                    if (key in resolvedLinks.value) return@collectLatest
                    val links = repository.songLinks(track)
                    resolvedLinks.update { it + (key to links) }
                }
        }
        viewModelScope.launch {
            repository.currentProfileIdFlow.collect { profileId ->
                if (profileId != noteDraftProfileId) {
                    noteDraftProfileId = profileId
                    noteDraft.discard()
                }
            }
        }
    }

    /** Opens the Spotify app without starting a track so a held start can resume on return. */
    fun openSpotify() {
        playbackManager.openSpotify()
    }

    fun togglePlayPause() {
        val state = playbackManager.playbackState.value
        if (state.playWhenReady) playbackManager.pause() else playbackManager.resume()
    }

    fun setPlayMode(mode: PlayMode) {
        playbackManager.setPlayMode(mode)
    }

    fun skipNext() {
        skipDirectionReset?.cancel()
        _skipDirection.value = 1
        playbackManager.skipNext()
    }

    fun skipPrevious() {
        _skipDirection.value = -1
        armSkipDirectionReset()
        playbackManager.skipPrevious()
    }

    private fun armSkipDirectionReset() {
        val tappedOn = playbackManager.playbackState.value.currentTrack?.id
        skipDirectionReset?.cancel()
        skipDirectionReset = viewModelScope.launch {
            val changed = withTimeoutOrNull(TransportTapValidityMs) {
                playbackManager.playbackState.first { state ->
                    val id = state.currentTrack?.id
                    id != null && id != tappedOn
                }
            }
            if (changed != null) delay(SKIP_DIRECTION_HOLD_MS)
            _skipDirection.value = 1
        }
    }

    fun seekTo(fraction: Float) {
        val durationMs = playbackManager.playbackState.value.duration
        if (durationMs > 0) {
            playbackManager.seekTo((fraction.coerceIn(0f, 1f) * durationMs).toLong())
        }
    }

    /** Seeks directly to an absolute position in milliseconds (clamped to track duration when known). */
    fun seekToMs(positionMs: Long) {
        val durationMs = playbackManager.playbackState.value.duration
        val target = positionMs.coerceAtLeast(0L)
        val clamped = if (durationMs > 0) target.coerceAtMost(durationMs) else target
        playbackManager.seekTo(clamped)
    }

    /** ← / → from a keyboard: [deltaMs] from the playhead, or from where the last press landed ([KeyboardSeek]). */
    fun seekByFromKeyboard(deltaMs: Long) {
        val state = playbackManager.playbackState.value
        val song = state.currentTrack?.id?.toString() ?: return
        playbackManager.seekTo(
            keyboardSeek.target(song, playbackManager.livePositionMs(), state.duration, deltaMs),
        )
    }

    fun openLyricsSearch() = lyricsController.openLyricsSearch()

    fun updateLyricsSearchQuery(query: String) = lyricsController.updateLyricsSearchQuery(query)

    fun searchLyrics(query: String = lyricsSearchState.value.query) = lyricsController.searchLyrics(query)

    fun applyLyricsSearchResult(candidate: LyricsSearchResultUi) = lyricsController.applyLyricsSearchResult(candidate)

    fun restoreOriginalLyrics() = lyricsController.restoreOriginalLyrics()

    fun dismissLyricsSearch() = lyricsController.dismissLyricsSearch()

    fun applyLyrics(rawLrc: String) = lyricsController.applyLyrics(rawLrc)

    fun translateLyrics() = lyricsController.translateLyrics()

    fun applyLyricsTranslationSwitchOffer() = lyricsController.applyLyricsTranslationSwitchOffer()

    /** Persists a committed track rating when [songId] matches the live playing track. */
    fun setRating(songId: String, rating: Float) = trackActionsController.setRating(songId, rating)

    /** Clears the playing track's rating back to unrated and emits [ratingCleared] when [was] is non-null. */
    fun clearRating(songId: String, was: Float?) = trackActionsController.clearRating(songId, was)

    /** Restores a rating cleared via [clearRating]. */
    fun undoRatingClear(done: RatingCleared) = trackActionsController.undoRatingClear(done)

    fun toggleFavorite() = trackActionsController.toggleFavorite(uiState.value)

    /** Toggles favorite state for the playing track even while Now Playing is closed (keyboard shortcut). */
    fun toggleFavoriteOfPlaying() = trackActionsController.toggleFavoriteOfPlaying()

    fun addCurrentToLibrary() = trackActionsController.addCurrentToLibrary(uiState.value)

    /** Saves a note under the song captured in [NoteSaveRequest.target] for the active profile. */
    // ── A temporary track (Inbox phase 2) ─────────────────────────────────────────────────────────

    private val keepEntryId = MutableStateFlow<String?>(null)

    /** 收进资料库's sheet while it is open: where the playing temporary track can be kept. */
    val keepSheet: StateFlow<TemporaryKeepUi?> = keepEntryId
        .flatMapLatest { id -> if (id == null) flowOf(null) else temporaryKeep.destinations(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 收进资料库: opens where the playing temporary track can go. */
    fun openKeep() {
        val track = playbackManager.playbackState.value.currentTrack ?: return
        keepEntryId.value = com.gpo.yoin.data.inbox.InboxTemporaryTracks.entryIdOf(track) ?: return
    }

    fun closeKeep() {
        keepEntryId.value = null
    }

    /** Keeps it in [profileId]'s library, as the Inbox's 加入资料库, and says so. */
    fun keep(profileId: String) {
        val entryId = keepEntryId.value ?: return
        val name = keepSheet.value?.destinations?.firstOrNull { it.profileId == profileId }?.name
        keepEntryId.value = null
        (playlistWriteScope ?: viewModelScope).launch {
            val result = temporaryKeep.keep(entryId, profileId)
            playlistController.emitMessage(
                if (result.isSuccess && name != null) {
                    UiText.Res(R.string.np_temp_kept, listOf(name))
                } else if (result.isSuccess) {
                    UiText.Res(R.string.inbox_added_to_library)
                } else {
                    UiText.Res(R.string.np_temp_keep_failed)
                },
            )
        }
    }

    /** The locked rating or notes, tapped: they open once it is kept. */
    fun showLockedHint() = playlistController.emitMessage(UiText.Res(R.string.np_temp_locked))

    fun saveCurrentNote(request: NoteSaveRequest) {
        // A temporary track (an Inbox entry's own audio) takes notes once it is kept in a library.
        if (playbackManager.playbackState.value.currentTrack?.isTemporary == true) {
            showLockedHint()
            return
        }
        if (request.content.isBlank()) return
        if (repository.currentProfileId() != noteDraftProfileId) return
        request.editingNoteId?.let { id ->
            viewModelScope.launch { repository.editNoteById(id, request.content, request.anchorMs) }
            return
        }
        val track = resolveNoteTrack(request.target, playbackManager.playbackState.value) ?: return
        val ownerProfileId = playbackManager.playbackState.value.currentTrackProfileId
        viewModelScope.launch {
            if (ownerProfileId != null) {
                repository.addNoteForProfile(track, request.content, ownerProfileId, request.anchorMs)
            } else {
                repository.addNote(track, request.content, request.anchorMs)
            }
        }
    }

    /** Commits a note deletion on the repository scope so leaving the screen never drops it. */
    fun deleteNote(id: String) {
        repository.deleteNoteById(id)
    }

    /** Toggles a checklist item in note [id] at [lineIndex]. */
    fun toggleNoteChecklist(id: String, lineIndex: Int) {
        viewModelScope.launch { repository.toggleNoteChecklist(id, lineIndex) }
    }

    fun refreshDevices() = devicesController.refreshDevices()

    fun selectDevice(device: YoinDevice) = devicesController.selectDevice(device)

    /** Emits a one-line confirmation message on the shell snackbar. */
    fun postMessage(message: String) = playlistController.postMessage(message)

    fun requestAddTracksToPlaylist(trackIds: List<MediaId>) = playlistController.requestAddTracksToPlaylist(trackIds)

    fun requestAddCurrentToPlaylist() = playlistController.requestAddCurrentToPlaylist()

    fun togglePickerPlaylist(key: String) = playlistController.toggle(key)

    fun togglePickerLiked() = playlistController.toggleLiked()

    fun stagePickerNewPlaylist(name: String) = playlistController.stageNewPlaylist(name)

    fun unstagePickerNewPlaylist(name: String) = playlistController.unstageNewPlaylist(name)

    fun setPickerQuery(query: String) = playlistController.setQuery(query)

    fun setPickerSort(sort: PlaylistPickerSort) = playlistController.setSort(sort)

    /** The sheet was dismissed: writes its staged changes (nothing staged: it just closes). */
    fun commitPlaylistPicker() = playlistController.commit()

    /** Plays [row]'s song, wherever the queue has it by now. */
    fun skipToQueueItem(row: QueueRow) =
        playbackManager.skipToQueueItem(row.index, entryId = row.item.entryId, songId = row.item.songId)

    fun moveQueueItem(from: Int, to: Int) = playbackManager.moveQueueItem(from, to)

    fun removeQueueItem(index: Int, item: QueueItem) =
        playbackManager.removeQueueItem(index, entryId = item.entryId, songId = item.songId)

    fun clearUserQueue() = playbackManager.clearUserQueue()

    // Lyrics opened from focus step back to focus before returning to the compact player.
    private var expandedFromFocus = false

    fun setStageMode(mode: NowPlayingStageMode) {
        val current = _stageMode.value
        if (mode == NowPlayingStageMode.Expanded && current != NowPlayingStageMode.Expanded) {
            expandedFromFocus = current == NowPlayingStageMode.Immersive
        }
        _stageMode.value = mode
    }

    fun stepBackStage(): Boolean {
        return when (_stageMode.value) {
            NowPlayingStageMode.Expanded -> {
                _stageMode.value = if (expandedFromFocus) {
                    NowPlayingStageMode.Immersive
                } else {
                    NowPlayingStageMode.Compact
                }
                expandedFromFocus = false
                true
            }
            NowPlayingStageMode.Immersive -> {
                _stageMode.value = NowPlayingStageMode.Compact
                true
            }
            NowPlayingStageMode.Compact -> false
        }
    }

    /**
     * YOI-47 (51): Focus belongs to the session it was entered in — a player closed from Focus opens again
     * on the resting player (and lyrics opened from Focus step back to it no more). Called on a re-open
     * only: a rotation or a pull-down that springs back keeps Focus.
     */
    fun resetFocusForOpen() {
        if (_stageMode.value == NowPlayingStageMode.Immersive) _stageMode.value = NowPlayingStageMode.Compact
        expandedFromFocus = false
    }

    fun setDetailPage(page: NowPlayingDetailPage) {
        _detailPage.value = page
    }

    /**
     * Ctrl+L with the player open (iOS's ⌘L): the lyrics page, as its Lyrics tab opens it; again,
     * a step back from it (to the resting player, or to Focus if it was opened from there).
     */
    fun toggleLyricsPage() {
        if (_stageMode.value == NowPlayingStageMode.Expanded && _detailPage.value == NowPlayingDetailPage.Lyrics) {
            stepBackStage()
        } else {
            setDetailPage(NowPlayingDetailPage.Lyrics)
            setStageMode(NowPlayingStageMode.Expanded)
        }
    }

    fun setQueueSheetOpen(open: Boolean) {
        _queueSheetOpen.value = open
    }

    /** Emits a one-line confirmation message from the player UI. */
    fun showMessage(message: String) = playlistController.postMessage(message)

    /**
     * Claims this open's single About hint on the two-column player for [songId]: true the first time
     * after an open, false after that (YOI-146: it fades in once per open, only while the user is idle).
     */
    fun claimShelfHint(songId: String): Boolean {
        if (shelfHintClaimed) return false
        shelfHintClaimed = true
        _shelfHintSongId.value = songId
        return true
    }

    /** This open's format tags beside the artist (NowPlayingOverlayHost runs them). */
    val openingTags = OpeningFormatTags()

    /** A fresh open: the About hint may show again. */
    fun resetShelfHintForOpen() {
        shelfHintClaimed = false
        _shelfHintSongId.value = null
    }

    /** Claims today's single "tap to expand" lyric hint; persists immediately across windows. */
    fun claimLyricIdleHint(today: LocalDate = LocalDate.now()): Boolean {
        if (!lyricIdleHintAllowed(lyricHintStore.lastShownEpochDay(), today)) return false
        lyricHintStore.markShown(today.toEpochDay())
        return true
    }

    fun onAboutOpened() = aboutController.onAboutOpened()

    /** The two-column player's resting slot shows About (its facts or page): load it as the About page would. */
    fun setAboutShownAtRest(shown: Boolean) = aboutController.setAboutShownAtRest(shown)

    fun retryFetchSongInfo() = aboutController.retryFetchSongInfo()

    fun onAskBarFocused() = aboutController.onAskBarFocused()

    fun dismissAskError() = aboutController.dismissAskError()

    fun onAskBarCollapseRequested() = aboutController.onAskBarCollapseRequested()

    fun askQuestion(question: String, context: AskContext = AskContext.None) =
        aboutController.askQuestion(question, context)

    fun regenerateAbout(entry: SongAboutEntry) = aboutController.regenerateAbout(entry)

    fun undoAboutRegenerate(done: AboutRegenerated) = aboutController.undoAboutRegenerate(done)

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            NowPlayingViewModel(
                playbackManager = container.playbackManager,
                repository = container.repository,
                castManager = container.castManager,
                onPlaylistMutated = container::notifyPlaylistMutation,
                lyricHintStore = container.lyricHintStore,
                dlnaManager = container.dlnaManager,
                spatialAudio = container.spatialAudio.state,
                spotifyDeviceMemory = container.spotifyDeviceMemory,
                linkedSongRatings = container.linkedSongRatings,
                lyricsLoader = container.lyricsLoader,
                playlistWriteScope = container.backgroundScope,
                temporaryKeep = com.gpo.yoin.ui.inbox.InboxTemporaryKeep(container),
                aiProviderPrefs = container.aiProviderStore.prefs,
            ) as T
    }
}
