package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.shownAlbum
import com.gpo.yoin.ui.component.aiProviderNameText
import com.gpo.yoin.ui.component.transcodedFrom
import com.gpo.yoin.ui.component.playingFormatTags
import com.gpo.yoin.player.SpatialAudioState
import com.gpo.yoin.player.spatialPlaybackOf
import com.gpo.yoin.player.PlaybackService
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.LinkedSongRatings
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.data.model.Lyrics as SourceLyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.CastState
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.player.SpotifyConnectFailure
import com.gpo.yoin.player.dlna.DlnaDevice
import com.gpo.yoin.player.dlna.DlnaError
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.data.model.Track
import androidx.media3.common.Player
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.AddToPlaylistRow
import com.gpo.yoin.ui.component.DeviceStatusDlnaProtocols
import com.gpo.yoin.ui.component.FavoriteGlyph
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.NoteSaveRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Sentinel id a Spotify App Remote track gets when its uri is blank
 *  (mirror of SpotifyAppRemotePlayer's fallback). Such a track can't be saved. */
private const val REMOTE_UNKNOWN_TRACK_ID = "spotify-remote-unknown"

/** Settle time before prefetching the next song's lyrics (skips cancel it). */
private const val UP_NEXT_PREFETCH_DELAY_MS = 4_000L

/** A failed prefetch (network, provider timeout) retries this many times… */
private const val UP_NEXT_PREFETCH_RETRIES = 2

/** …after this long, times the attempt number. */
private const val UP_NEXT_PREFETCH_RETRY_MS = 15_000L

/** Prefetched lyrics kept per song id (the next song, plus one just passed). */
private const val PREFETCHED_LYRICS_KEPT = 3

/**
 * How long a skip-previous direction outlives the song change it caused —
 * ample for the new cover to compose and take it (it reads the direction once,
 * as it enters), far short of any later auto-advance.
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
    private val panelPreference: NowPlayingPanelPreference = NowPlayingPanelPreference.InMemory(),
) : ViewModel() {

    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())

    /** The credits the lyrics source wrote into [_lyrics], shown in About instead. */
    private val _lyricCredits = MutableStateFlow<LyricCredits?>(null)
    private val _lyricsLoading = MutableStateFlow(false)

    /**
     * The song the lyrics flows currently describe. Playback state and the
     * lyrics reset arrive through different flows, so for a frame the UI can
     * see the NEW song id next to the OLD song's lyrics. The lyrics view
     * animates per song, so that frame would show the old lines in the new
     * song's slot; uiState masks lyrics whose owner isn't the playing song.
     */
    private val _lyricsOwnerSongId = MutableStateFlow<String?>(null)

    /**
     * Lyrics fetched ahead of time for upcoming songs, by song id — timed or
     * not. An entry is applied (and dropped) the moment its song starts, so
     * the song opens with its lyrics already there instead of a loading beat.
     * Kept apart from [_upNextSongId] on purpose: when the queue's next song
     * changes (or runs out) at the very song change that consumes an entry,
     * the entry must still be there for the starting song.
     */
    private val _prefetchedLyrics = MutableStateFlow<Map<String, UpNextLyrics>>(emptyMap())

    /** The song that plays next, as far as the player lets us know ([resolvedNextTrack]). */
    private val _upNextSongId = MutableStateFlow<String?>(null)

    private data class PreloadState(
        val upNextSongId: String?,
        val lyricsBySongId: Map<String, UpNextLyrics>,
    ) {
        /**
         * The next song's TIMED lyrics, for the lyrics view's outro: they rise
         * in during the current song's last line and hand over without a
         * loading beat. Untimed lyrics are preloaded too but not choreographed.
         */
        val upNextTimed: UpNextLyrics?
            get() = upNextSongId?.let(lyricsBySongId::get)
                ?.takeIf { entry -> entry.lines.any { it.startMs != null } }
    }

    private val preloadFlow: Flow<PreloadState> = combine(
        _upNextSongId,
        _prefetchedLyrics,
        ::PreloadState,
    )
    private val _showLyricsTranslation = MutableStateFlow(false)
    private val _lyricsActionInFlight = MutableStateFlow<LyricsAction?>(null)
    private val _currentLyricsProviderName = MutableStateFlow<String?>(null)
    private val _currentLyricsProviderSongId = MutableStateFlow<String?>(null)
    private val _lyricsSearchState = MutableStateFlow(LyricsSearchState())
    val lyricsSearchState: StateFlow<LyricsSearchState> = _lyricsSearchState.asStateFlow()
    private var pendingLyricsTranslationSwitchOffer:
        YoinRepository.LyricsTranslationProviderSwitchOffer? = null
    private val _lyricsTranslationSwitchOffers =
        MutableSharedFlow<LyricsTranslationSwitchOfferUi>(extraBufferCapacity = 1)
    val lyricsTranslationSwitchOffers: SharedFlow<LyricsTranslationSwitchOfferUi> =
        _lyricsTranslationSwitchOffers.asSharedFlow()
    private val _isStarred = MutableStateFlow(false)
    private data class LibraryActionKey(val profileId: String, val trackId: MediaId)
    private val _libraryActions = MutableStateFlow<Map<LibraryActionKey, Any>>(emptyMap())

    // Transient ask-bar state drives the fullscreen About UI animation — NOT
    // persisted. See [AskBarState].
    private val _askState = MutableStateFlow<AskBarState>(AskBarState.Idle)
    val askState: StateFlow<AskBarState> = _askState.asStateFlow()
    private var askRequestId = 0L

    // About rows Gemini is writing again from a long-press (their dots), and
    // what each said before once it is done (the snackbar's Undo).
    private val _aboutRegenerating = MutableStateFlow<Set<AlbumScrapbookAboutRef>>(emptySet())
    val aboutRegenerating: StateFlow<Set<AlbumScrapbookAboutRef>> = _aboutRegenerating.asStateFlow()

    /** Share as image's state that must outlive a rotation (the lyrics pick, the open sheets). */
    internal val shareRetained = ShareRetained()

    /**
     * The stage was Expanded when the two-column player took over (it has no Expanded substate): a return
     * to one column reopens it. Held here, so an Activity recreated by the rotation still knows.
     */
    internal var expandedBeforeTwoColumns: Boolean = false
    private val _ratingCleared = MutableSharedFlow<RatingCleared>(extraBufferCapacity = 4)

    /** A rating taken back to "not rated" ([clearRating]), for the snackbar's Undo. */
    val ratingCleared: SharedFlow<RatingCleared> = _ratingCleared.asSharedFlow()

    private val _aboutRegenerated = MutableSharedFlow<AboutRegenerated>(extraBufferCapacity = 4)
    val aboutRegenerated: SharedFlow<AboutRegenerated> = _aboutRegenerated.asSharedFlow()

    // `aboutFetchError` / `aboutLoading` are UI-only overlays on top of the
    // observed Room flow. Room observer always has the ground truth list;
    // these two only surface the transient loading / error states that a
    // Flow of entries can't express.
    private val _aboutLoading = MutableStateFlow(false)
    private val _aboutError = MutableStateFlow<AboutUiState?>(null)

    // Now Playing stage + selected detail page. Default = Compact/Lyrics so
    // that a cold Now Playing open preserves today's behaviour. YoinNavHost
    // owns back priority and asks this model to step stages down before it
    // dismisses the shell overlay.
    private val _stageMode = MutableStateFlow(NowPlayingStageMode.Compact)
    val stageMode: StateFlow<NowPlayingStageMode> = _stageMode.asStateFlow()

    private val _detailPage = MutableStateFlow(NowPlayingDetailPage.Lyrics)
    val detailPage: StateFlow<NowPlayingDetailPage> = _detailPage.asStateFlow()

    // Medium / Wide windows: side panel (false) or the Full state (true —
    // the enlarged phone on Medium, the two columns on Wide), 断点交接 §3.4.
    // Held here — not in the composition — so a detail Activity recreated by
    // rotation keeps the user's choice (MainActivity never recreates; the
    // model survives either way).
    // Starts where an open lands (full window unless the user keeps the panel), so a cold first open
    // never shows a panel frame before resetFullscreenForOpen() runs.
    private val _mediumFullscreen = MutableStateFlow(!panelPreference.panelPreferred())
    val mediumFullscreen: StateFlow<Boolean> = _mediumFullscreen.asStateFlow()

    // The user keeps the side panel (its corner toggle); off by default, so Now
    // Playing opens full window (layout v4).
    private val _panelPreferred = MutableStateFlow(panelPreference.panelPreferred())
    val panelPreferred: StateFlow<Boolean> = _panelPreferred.asStateFlow()

    private val currentSongId: StateFlow<MediaId?> = playbackManager.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            combine(currentSongId, repository.currentProfileIdFlow) { songId, profileId -> songId to profileId }
                .distinctUntilChanged()
                .collectLatest { (songId, _) ->
                    val track = playbackManager.playbackState.value.currentTrack
                    if (track != null && track.id == songId && Capability.LIBRARY_ADD in repository.currentCapabilities()) {
                        repository.refreshLibraryMembership(track)
                    }
                }
        }
        viewModelScope.launch {
            // collectLatest（不是 collect）：切歌时立刻取消前一首的 loadLyrics
            // —— 否则前一首的 provider fetch（10 秒 callTimeout）会把
            // 整条 pipeline 串行阻塞住，连星标都要等前一首的 HTTP 超时才刷新。
            //
            // About/canonical fetch **不**在这里触发（v0.5 起懒加载）—— 等用户
            // 第一次打开 About 页再调 [onAboutOpened]。
            currentSongId.collectLatest { songId ->
                if (songId != null) {
                    // 切歌瞬间就应该生效的状态（星标 / 歌词清空 / loading on）
                    // 必须在任何 suspend 调用之前更新，否则一 suspend 就可能被下一次
                    // collectLatest 取消掉，用户看到的就是「上一首内容原地不动」。
                    val track = playbackManager.playbackState.value.currentTrack
                    // Prefetched during the previous song's outro: apply it in
                    // the same beat as the song change, so the lyrics view's
                    // rising "up next" block becomes this song without a
                    // loading state in between.
                    val prefetched = _prefetchedLyrics.value[songId.toString()]
                    _isStarred.value = track?.isStarred == true
                    _lyrics.value = prefetched?.lines ?: emptyList()
                    _lyricCredits.value = prefetched?.credits
                    _lyricsLoading.value = prefetched == null
                    _lyricsOwnerSongId.value = songId.toString()
                    // Consumed: the lyrics flows own it now.
                    if (prefetched != null) {
                        _prefetchedLyrics.update { it - songId.toString() }
                    }
                    _showLyricsTranslation.value = false
                    _lyricsActionInFlight.value = null
                    _currentLyricsProviderName.value = prefetched?.providerName
                    _currentLyricsProviderSongId.value = prefetched?.providerSongId
                    pendingLyricsTranslationSwitchOffer = null
                    lyricsSearchJob?.cancel()
                    _lyricsSearchState.value = LyricsSearchState()
                    _aboutError.value = null
                    _askState.value = AskBarState.Idle

                    if (prefetched == null) {
                        loadLyrics(songId, track?.title, track?.artist, track?.durationSec, track?.album)
                    }
                } else {
                    _lyrics.value = emptyList()
                    _lyricCredits.value = null
                    _lyricsLoading.value = false
                    _showLyricsTranslation.value = false
                    _lyricsActionInFlight.value = null
                    _currentLyricsProviderName.value = null
                    _currentLyricsProviderSongId.value = null
                    pendingLyricsTranslationSwitchOffer = null
                    lyricsSearchJob?.cancel()
                    _lyricsSearchState.value = LyricsSearchState()
                    _isStarred.value = false
                    _aboutError.value = null
                    _askState.value = AskBarState.Idle
                }
            }
        }
        viewModelScope.launch {
            // About stays lazy (fetched once the page is shown), but "shown"
            // includes staying on it while the song changes: the pager only
            // reports a page when it SETTLES, so a listener who sat on About
            // got the next song's "Load song info" with nothing loading
            // (owner 2026-11-16). A fetch still running for the previous song
            // is dropped so it can't hold the new song's About in Loading.
            var aboutSongId: MediaId? = null
            combine(currentSongId, _detailPage) { songId, page -> songId to page }
                .distinctUntilChanged()
                .collect { (songId, page) ->
                    if (songId != aboutSongId) {
                        if (aboutSongId != null) {
                            canonicalFetchJob?.cancel()
                            canonicalFetchJob = null
                            _aboutLoading.value = false
                        }
                        aboutSongId = songId
                    }
                    if (songId != null && page == NowPlayingDetailPage.About) onAboutOpened()
                }
        }
        viewModelScope.launch {
            // Preload the next song's lyrics. collectLatest + a short delay:
            // rapid skipping cancels the fetch instead of hitting providers
            // for every track it passes over. getLoadedLyrics also warms the
            // repository's own lyrics cache for non-Subsonic providers.
            playbackManager.playbackState
                .map { it.resolvedNextTrack() }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collectLatest { next ->
                    val nextId = next?.id?.toString()
                    _upNextSongId.value = nextId
                    if (next == null || nextId == null) return@collectLatest
                    if (_prefetchedLyrics.value.containsKey(nextId)) return@collectLatest
                    delay(UP_NEXT_PREFETCH_DELAY_MS)
                    var attempt = 0
                    while (true) {
                        val loaded = try {
                            repository.getLoadedLyrics(
                                next.id,
                                next.title,
                                next.artist,
                                next.durationSec?.times(1_000L),
                            )
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Transient (network / provider timeout): the outro
                            // is minutes away, so try again before giving up.
                            if (attempt < UP_NEXT_PREFETCH_RETRIES) {
                                attempt += 1
                                delay(UP_NEXT_PREFETCH_RETRY_MS * attempt)
                                continue
                            }
                            null
                        }
                        val lines = loaded?.lyrics?.toUiLyrics().orEmpty()
                        if (lines.isNotEmpty()) {
                            val entry = UpNextLyrics(
                                songId = nextId,
                                title = next.title.orEmpty(),
                                artist = next.artist.orEmpty(),
                                lines = lines,
                                credits = loaded?.lyrics?.credits,
                                providerName = loaded?.providerName,
                                providerSongId = loaded?.providerSongId,
                            )
                            _prefetchedLyrics.update { cache ->
                                (cache - nextId + (nextId to entry))
                                    .entries
                                    .toList()
                                    .takeLast(PREFETCHED_LYRICS_KEPT)
                                    .associate { it.toPair() }
                            }
                        }
                        break
                    }
                }
        }
    }

    // The song's own score; without one, the score it has on a copy its album is linked to (album links,
    // owner 2026-11-30: 「歌曲评分没有链接」). A score given here lands on the playing song and wins.
    private val ratingFlow = playbackManager.playbackState
        .map { it.currentTrack }
        .distinctUntilChanged { old, new -> old?.id == new?.id && old?.albumId == new?.albumId }
        .flatMapLatest { track ->
            if (track != null) {
                combine(
                    repository.getRating(track.id).map { it?.rating },
                    linkedSongRatings.observe(track).onStart { emit(null) },
                ) { own, linked -> own ?: linked }
            } else {
                flowOf(null)
            }
        }

    // The heart: the repository's one favorite read for the playing track (the
    // user's write, Spotify's answer, the saved-tracks mirror, the track's own
    // flag — see YoinRepository.observeFavoriteStates), folded into a glyph.
    // Only Spotify's answer coming in late and flipping the playing track's
    // heart is a quiet flip (D4): it crossfades instead of beating. A tap, a
    // failed write rolling back, a library sync and the next track animate as
    // ever — a liked next track beats in, whatever its state stands on.
    // The checks themselves are PlaybackManager's, once per track for every host.
    private val favoriteFlow: Flow<FavoriteGlyph> = playbackManager.playbackState
        .map { it.currentTrack }
        .distinctUntilChanged { old, new -> old?.id == new?.id && old?.isStarred == new?.isStarred }
        .flatMapLatest { track ->
            val states = if (track == null) {
                flowOf(FavoriteState(isStarred = false))
            } else {
                repository.observeFavoriteState(track)
            }
            states.map { state -> track?.id to state }
        }
        .runningFold(null as TrackHeart?) { shown, (trackId, state) ->
            val glyph = when {
                shown == null -> FavoriteGlyph.of(state)
                trackId != shown.trackId -> shown.glyph.forTrack(state)
                else -> shown.glyph.next(state)
            }
            TrackHeart(trackId, glyph)
        }
        .filterNotNull()
        .map { it.glyph }

    /** The heart as last shown, and the track it was shown for. */
    private class TrackHeart(val trackId: MediaId?, val glyph: FavoriteGlyph)

    private val libraryMembershipFlow = currentSongId.flatMapLatest { songId ->
        if (songId == null) flowOf(null to LibraryMembership.Unknown)
        else repository.observeLibraryMembership(songId).map { songId to it }
    }

    private data class TrackActionsState(
        val favorite: FavoriteGlyph,
        val membershipTrackId: MediaId?,
        val membership: LibraryMembership,
        val workingTrackIds: Set<MediaId>,
    )

    private val trackActionsFlow = combine(
        favoriteFlow,
        libraryMembershipFlow,
        _libraryActions,
        repository.currentProfileIdFlow,
    ) { favorite, (membershipId, membership), operations, profileId ->
        val workingIds = operations.keys.filter { it.profileId == profileId }.mapTo(linkedSetOf()) { it.trackId }
        TrackActionsState(favorite, membershipId, membership, workingIds)
    }

    val notesState: StateFlow<List<SongNote>> = currentSongId
        .flatMapLatest { songId ->
            if (songId != null) {
                repository.observeNotes(songId)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Live About entries for the current song (canonical + ask rows). Uses
     * title + artist + album as the identity so the same song played from
     * a different profile / provider sees the same cached entries.
     */
    private val aboutEntriesFlow = playbackManager.playbackState
        .map { state ->
            val track = state.currentTrack
            if (track == null) {
                null
            } else {
                Triple(track.title.orEmpty(), track.artist.orEmpty(), track.album.orEmpty())
            }
        }
        .distinctUntilChanged()
        .flatMapLatest { trio ->
            if (trio == null) {
                flowOf(emptyList())
            } else {
                repository.observeAbout(trio.first, trio.second, trio.third)
            }
        }

    val aboutUiState: StateFlow<AboutUiState> = combine(
        aboutEntriesFlow,
        _aboutLoading,
        _aboutError,
    ) { entries, loading, error ->
        when {
            error != null -> error
            entries.isNotEmpty() -> AboutUiState.Ready(entries)
            loading -> AboutUiState.Loading
            else -> AboutUiState.Idle
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AboutUiState.Idle)

    private val _devicesState = MutableStateFlow(DevicesSheetState())
    val devicesState: StateFlow<DevicesSheetState> = _devicesState.asStateFlow()

    init {
        dlnaManager?.let { manager ->
            viewModelScope.launch {
                combine(manager.devices, manager.connectedDevice, manager.error) { devices, selected, error ->
                    Triple(devices, selected, error)
                }.collect { (devices, selected, error) ->
                    if (repository.currentProviderId() == MediaId.PROVIDER_SUBSONIC) {
                        _devicesState.update { previous ->
                            previous.copy(
                                providerId = MediaId.PROVIDER_SUBSONIC,
                                devices = mergeDevicesForStableRows(
                                    previous.devices,
                                    buildDevices(MediaId.PROVIDER_SUBSONIC, emptyList(), castManager.castState.value, devices, selected),
                                ),
                                errorMessage = error?.asUiText(),
                            )
                        }
                    }
                }
            }
        }
    }

    private val playbackAndContext = combine(
        // position/bufferedPosition tick 4×/s during playback, but [uiState]
        // no longer embeds them (the screen reads [positionMs]/[bufferedMs]
        // directly). Strip the ticking fields BEFORE the big combine so a
        // pure position tick dedupes right here instead of rebuilding — and
        // re-emitting — a fresh Playing instance 4×/s.
        playbackManager.playbackState
            .map { it.copy(position = 0L, bufferedPosition = 0L) }
            .distinctUntilChanged(),
        playbackManager.currentActivityContext,
    ) { state, ctx -> state to ctx }

    private val lyricsUiState = combine(
        combine(_lyrics, _lyricCredits, ::Pair),
        _lyricsLoading,
        _showLyricsTranslation,
        _lyricsActionInFlight,
        _lyricsOwnerSongId,
    ) { (lyrics, credits), loading, showTranslation, actionInFlight, owner ->
        LyricsUiState(
            lyrics = lyrics,
            credits = credits,
            loading = loading,
            showTranslation = showTranslation,
            actionInFlight = actionInFlight,
            ownerSongId = owner,
        )
    }

    private val baseUiState = combine(
        playbackAndContext,
        lyricsUiState,
        ratingFlow,
        trackActionsFlow,
        preloadFlow,
    ) { (state, activityContext), lyricsState, rating, trackActions, preload ->
        val song = state.currentTrack
        val pending = state.pendingTrack
        val songKey = song?.id?.toString()
        val lyricsOwned = songKey != null && lyricsState.ownerSongId == songKey
        // The song just started but the lyrics flows haven't caught up yet:
        // its preloaded lyrics are already known — show them in that very
        // emission, so the outro hand-over never meets a loading frame.
        val preloaded = if (lyricsOwned) null else songKey?.let(preload.lyricsBySongId::get)
        when {
            state.connectionPhase == ConnectionPhase.Error && song != null ->
                NowPlayingUiState.ConnectError(
                    songTitle = song.title.orEmpty(),
                    artist = song.artist.orEmpty(),
                    coverArtUrl = repository.resolveCoverUrl(song.coverArt, com.gpo.yoin.data.model.CoverSizes.heroPx),
                    message = state.connectionErrorMessage?.let { UiText.Raw(it) }
                        ?: UiText.Res(R.string.np_msg_playback_interrupted),
                    opensSpotify = state.connectionFailure == SpotifyConnectFailure.SpotifyAsleep,
                )

            song != null -> NowPlayingUiState.Playing(
                songTitle = song.title.orEmpty(),
                artist = song.artist.orEmpty(),
                albumName = song.shownAlbum,
                coverArtUrl = repository.resolveCoverUrl(song.coverArt, com.gpo.yoin.data.model.CoverSizes.heroPx),
                isPlaying = state.playWhenReady,
                durationMs = state.duration,
                songId = song.id.toString(),
                rating = rating,
                isStarred = trackActions.favorite.favorite,
                favoriteQuietFlips = trackActions.favorite.quietFlips,
                libraryMembership = if (trackActions.membershipTrackId == song.id) trackActions.membership
                    else LibraryMembership.Unknown,
                libraryActionInFlight = song.id in trackActions.workingTrackIds,
                lyrics = when {
                    lyricsOwned -> lyricsState.lyrics
                    preloaded != null -> preloaded.lines
                    else -> emptyList()
                },
                lyricCredits = when {
                    lyricsOwned -> lyricsState.credits
                    preloaded != null -> preloaded.credits
                    else -> null
                },
                showLyricsTranslation = lyricsState.showTranslation && lyricsOwned,
                lyricsActionInFlight = lyricsState.actionInFlight,
                lyricsLoading = if (lyricsOwned) lyricsState.loading else preloaded == null,
                // Never the playing song itself (repeat-all on a one-song queue).
                upNextLyrics = preload.upNextTimed?.takeIf { it.songId != song.id.toString() },
                queue = state.queue.mapIndexed { index, queueSong ->
                    QueueItem(
                        songId = queueSong.id.toString(),
                        title = queueSong.title.orEmpty(),
                        artist = queueSong.artist.orEmpty(),
                        coverArtUrl = repository.resolveCoverUrl(queueSong.coverArt, com.gpo.yoin.data.model.CoverSizes.rowPx),
                        entryId = state.queueEntryIds.getOrNull(index) ?: "i$index",
                        userQueued = index in state.userQueued,
                    )
                },
                currentQueueIndex = state.currentIndex,
                upcomingQueue = state.upcoming,
                queueEdit = state.queueEdit,
                playMode = state.playMode,
                albumId = song.albumId?.toString(),
                artistId = song.artistId?.toString(),
                activityContext = activityContext,
                serviceFeatures = ServiceFeatureCatalog.forProvider(song.id.provider),
                spineFacts = song.spineSourceFacts(),
                playingOn = state.spotifyDevice,
                isExplicit = song.isExplicit,
            )

            // Backend is still handshaking for the track the user tapped —
            // show "about to play" UI, do NOT fake playing / progress.
            state.connectionPhase == ConnectionPhase.Connecting && pending != null ->
                NowPlayingUiState.Launching(
                    songTitle = pending.title.orEmpty(),
                    artist = pending.artist.orEmpty(),
                    albumName = pending.shownAlbum,
                    coverArtUrl = repository.resolveCoverUrl(pending.coverArt, com.gpo.yoin.data.model.CoverSizes.heroPx),
                    durationMs = pending.durationSec?.times(1_000L) ?: 0L,
                    hint = UiText.Res(R.string.np_msg_connecting_spotify),
                )

            // Backend refused / lost connection mid-launch — surface the
            // error with the track context so user knows what failed.
            state.connectionPhase == ConnectionPhase.Error && pending != null ->
                NowPlayingUiState.ConnectError(
                    songTitle = pending.title.orEmpty(),
                    artist = pending.artist.orEmpty(),
                    coverArtUrl = repository.resolveCoverUrl(pending.coverArt, com.gpo.yoin.data.model.CoverSizes.heroPx),
                    message = state.connectionErrorMessage?.let { UiText.Raw(it) }
                        ?: UiText.Res(R.string.np_msg_couldnt_start),
                    opensSpotify = state.connectionFailure == SpotifyConnectFailure.SpotifyAsleep,
                )

            else -> NowPlayingUiState.Idle
        }
    }

    /**
     * Song id → its album and artist, for a playing song that came without them (Apple Music's playlist,
     * library and search songs): asked of its service once it plays, so the title and artist still open them.
     */
    private val resolvedLinks = MutableStateFlow<Map<String, SongLinks>>(emptyMap())

    init {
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
        val song = state.currentTrack
        if (base !is NowPlayingUiState.Playing || song == null) return@combine base
        // A speaker plays the queued url (the file): only the server's word.
        val decoded = playing?.takeIf { !dlna && it.mediaId == song.id.toString() }?.decoded
        val delivery = if (dlna || song.id.provider != MediaId.PROVIDER_SUBSONIC) {
            null
        } else {
            PlaybackService.streamDeliveryFor(song.id.rawId)?.takeIf { it.transcoded }
        }
        base.copy(
            formatTags = playingFormatTags(
                source = song.audioFormat,
                decoded = decoded,
                transcodeFormat = delivery?.format,
                transcodeKbps = delivery?.maxBitRateKbps,
            ),
            transcodedFrom = transcodedFrom(song.audioFormat, delivery?.maxBitRateKbps),
            // Only what the local player decodes: a speaker spatializes (or not) on its own.
            spatialPlayback = spatialPlaybackOf(decoded?.channels, spatial),
        )
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NowPlayingUiState.Idle)

    /**
     * 4Hz playhead position, deliberately kept OUT of [uiState] (see
     * [playbackAndContext]) so only the leaves that render position — wave
     * progress bar, time labels, lyrics highlight — recompose per tick.
     *
     * Shared EAGERLY, not WhileSubscribed: the only collector lives inside the
     * Now Playing overlay, so with WhileSubscribed the flow went cold 5s after
     * a dismiss and cached the close-time position — reopening then composed
     * its first frame against that stale value (collectAsState always seeds
     * from StateFlow.value) and the lyric panes instant-anchored to the wrong
     * line before re-gliding. Eager upkeep is two field projections per 250ms
     * tick (and the ticker only runs while playing) — cheap insurance that
     * `.value` is never stale.
     */
    val positionMs: StateFlow<Long> = playbackManager.playbackState
        .map { it.position }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            playbackManager.playbackState.value.position,
        )

    /**
     * [positionMs] tagged with the song it belongs to, from the same emission
     * — what the overlay host hands the screen (through [SongScopedPosition])
     * so a song change can't show the drawn song the NEXT song's position for
     * the frames before uiState catches up. Eager for the same reason as
     * [positionMs].
     */
    val playhead: StateFlow<NowPlayingPlayhead> = playbackManager.playbackState
        .map { NowPlayingPlayhead(it.currentTrack?.id?.toString(), it.position) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            playbackManager.playbackState.value.let { state ->
                NowPlayingPlayhead(state.currentTrack?.id?.toString(), state.position)
            },
        )

    /** Buffered position, split out of [uiState] for the same reason as [positionMs]. */
    val bufferedMs: StateFlow<Long> = playbackManager.playbackState
        .map { it.bufferedPosition }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            playbackManager.playbackState.value.bufferedPosition,
        )

    /**
     * Live play/pause bit, split out of [uiState] for the same staleness
     * reason as [positionMs] — plus one more: [uiState] is a multi-source
     * combine, so after a cold resubscribe it can't emit until EVERY source
     * (lyrics, rating, favorite) has produced a value, and until then
     * collectAsState serves the cached close-time snapshot. The wave bar keys
     * wavy-vs-flat off isPlaying, so a stale `false` here while the eager
     * position ticked on rendered as "progress moving but the line stays
     * flat". The overlay host overrides Playing.isPlaying with this value.
     * It reads playWhenReady, like Playing.isPlaying: a seek's buffering dip
     * must not flash the label to PLAY (2026-10-05 device QA).
     */
    val isPlayingLive: StateFlow<Boolean> = playbackManager.playbackState
        .map { it.playWhenReady }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            playbackManager.playbackState.value.playWhenReady,
        )

    /** Opens the Spotify app without a song; the held start plays when Yoin is back. */
    fun openSpotify() {
        playbackManager.openSpotify()
    }

    /** Spotify's own device picker reaches speakers the Web API can't (Sonos, Cast). */
    private fun openSpotifyPicker() {
        if (!playbackManager.openSpotify()) {
            _devicesState.value = _devicesState.value.copy(
                errorMessage = UiText.Res(R.string.np_msg_spotify_open_failed),
            )
        }
    }

    fun togglePlayPause() {
        val state = playbackManager.playbackState.value
        // What the button shows: PAUSE through a buffering dip pauses.
        if (state.playWhenReady) playbackManager.pause() else playbackManager.resume()
    }

    /**
     * The play-mode button's choice: the next mode on a tap of the round button, or one axis
     * changed from a segment of the split pill (see PlaybackControls).
     */
    fun setPlayMode(mode: PlayMode) {
        playbackManager.setPlayMode(mode)
    }

    /**
     * +1 = moved forward (tap skip-next, or auto-advance default), −1 = back.
     * Only a display hint for the Now Playing cover's directional ride-in.
     * −1 belongs to the one song change a PREVIOUS tap causes: it returns to
     * +1 once that change has been taken ([SKIP_DIRECTION_HOLD_MS] after it
     * lands), or when the tap expires without one (a restart, or nothing
     * before the first song) — so a later auto-advance rides in forward.
     */
    private val _skipDirection = MutableStateFlow(1)
    val skipDirection: StateFlow<Int> = _skipDirection.asStateFlow()
    private var skipDirectionReset: Job? = null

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

    /**
     * Waits (as long as a transport tap is trusted, [TransportTapValidityMs])
     * for the song to change away from the one tapped on, holds −1 while the
     * new cover composes with it, then goes back to +1. No change in time —
     * the player restarted the song or had nothing before it — resets at once.
     */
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

    /** Seek directly to an absolute position. Used by tap-to-seek on lyric lines. */
    fun seekToMs(positionMs: Long) {
        val durationMs = playbackManager.playbackState.value.duration
        val target = positionMs.coerceAtLeast(0L)
        val clamped = if (durationMs > 0) target.coerceAtMost(durationMs) else target
        playbackManager.seekTo(clamped)
    }

    private var lyricsSearchJob: Job? = null

    fun openLyricsSearch() {
        val song = playbackManager.playbackState.value.currentTrack ?: return
        val query = listOf(song.title.orEmpty(), song.artist.orEmpty())
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString(" ")
        if (query.isBlank()) {
            _addToPlaylistMessages.tryEmit(UiText.Res(R.string.np_msg_need_title_artist))
            return
        }
        _lyricsSearchState.value = LyricsSearchState(
            isOpen = true,
            query = query,
            providers = emptyLyricsSearchProviders(),
        )
        searchLyrics(query)
    }

    fun updateLyricsSearchQuery(query: String) {
        _lyricsSearchState.value = _lyricsSearchState.value.copy(
            query = query,
            errorMessage = null,
        )
    }

    fun searchLyrics(query: String = _lyricsSearchState.value.query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            lyricsSearchJob?.cancel()
            _lyricsSearchState.value = _lyricsSearchState.value.copy(
                query = query,
                loading = false,
                providers = emptyLyricsSearchProviders(),
                errorMessage = null,
            )
            return
        }
        lyricsSearchJob?.cancel()
        _lyricsSearchState.value = _lyricsSearchState.value.copy(
            isOpen = true,
            query = trimmed,
            loading = true,
            providers = emptyLyricsSearchProviders(),
            errorMessage = null,
        )
        lyricsSearchJob = viewModelScope.launch {
            repository.searchLyricsProviderSections(trimmed)
                .onSuccess { sections ->
                    if (!_lyricsSearchState.value.isOpen ||
                        _lyricsSearchState.value.query != trimmed
                    ) {
                        return@onSuccess
                    }
                    _lyricsSearchState.value = _lyricsSearchState.value.copy(
                        loading = false,
                        providers = sections.map { it.toUi() },
                        errorMessage = null,
                    )
                }
                .onFailure { error ->
                    _lyricsSearchState.value = _lyricsSearchState.value.copy(
                        loading = false,
                        providers = emptyLyricsSearchProviders(),
                        errorMessage = userMessage(error.message, R.string.np_msg_couldnt_search),
                    )
                }
        }
    }

    fun applyLyricsSearchResult(candidate: LyricsSearchResultUi) {
        val songId = currentSongId.value ?: return
        if (_lyricsSearchState.value.applyingCandidateKey != null ||
            _lyricsActionInFlight.value != null
        ) {
            return
        }
        _lyricsSearchState.value = _lyricsSearchState.value.copy(
            applyingCandidateKey = candidate.stableKey,
            errorMessage = null,
        )
        _lyricsActionInFlight.value = LyricsAction.Search
        viewModelScope.launch {
            val applied = repository.applyLyricsSearchResult(
                trackId = songId,
                providerName = candidate.providerName,
                songId = candidate.songId,
            )
            if (!stillPlaying(songId)) return@launch
            applied
                .onSuccess { result ->
                    applyLyricsResult(result.lyrics, result.providerName, result.providerSongId)
                    _lyricsSearchState.value = LyricsSearchState()
                    _addToPlaylistMessages.tryEmit(lyricsAppliedFrom(result.providerName))
                }
                .onFailure { error ->
                    _lyricsSearchState.value = _lyricsSearchState.value.copy(
                        applyingCandidateKey = null,
                        errorMessage = userMessage(error.message, R.string.np_msg_couldnt_apply),
                    )
                    _addToPlaylistMessages.tryEmit(userMessage(error.message, R.string.np_msg_couldnt_apply))
                }
            _lyricsActionInFlight.value = null
        }
    }

    fun dismissLyricsSearch() {
        lyricsSearchJob?.cancel()
        _lyricsSearchState.value = _lyricsSearchState.value.copy(
            isOpen = false,
            loading = false,
            applyingCandidateKey = null,
        )
    }

    private fun emptyLyricsSearchProviders(): List<LyricsSearchProviderUi> =
        repository.lyricsProviderNames().map { providerName ->
            LyricsSearchProviderUi(providerName = providerName)
        }

    fun applyLyrics(rawLrc: String) {
        val songId = currentSongId.value ?: return
        if (_lyricsActionInFlight.value != null) return
        _lyricsActionInFlight.value = LyricsAction.Apply
        viewModelScope.launch {
            val applied = repository.applyLyrics(trackId = songId, rawLrc = rawLrc)
            if (!stillPlaying(songId)) return@launch
            applied
                .onSuccess { result ->
                    applyLyricsResult(result.lyrics, result.providerName, result.providerSongId)
                    _addToPlaylistMessages.tryEmit(UiText.Res(R.string.np_msg_lyrics_applied))
                }
                .onFailure { error ->
                    _addToPlaylistMessages.tryEmit(userMessage(error.message, R.string.np_msg_couldnt_apply))
                }
            _lyricsActionInFlight.value = null
        }
    }

    fun translateLyrics() {
        val song = playbackManager.playbackState.value.currentTrack ?: return
        val currentLyrics = _lyrics.value
        if (currentLyrics.isEmpty() || _lyricsActionInFlight.value != null) return

        if (currentLyrics.any { !it.translation.isNullOrBlank() }) {
            _showLyricsTranslation.value = !_showLyricsTranslation.value
            return
        }

        _lyricsActionInFlight.value = LyricsAction.Translate
        viewModelScope.launch {
            val result = repository.translateLyrics(
                trackId = song.id,
                title = song.title,
                artist = song.artist,
                lines = currentLyrics.map { it.text },
                currentLyricsProviderName = _currentLyricsProviderName.value,
                currentLyricsProviderSongId = _currentLyricsProviderSongId.value,
            )
            if (!stillPlaying(song.id)) return@launch
            when (result) {
                is YoinRepository.LyricsTranslationResult.ProviderSwitchAvailable -> {
                    pendingLyricsTranslationSwitchOffer = result.offer
                    _lyricsTranslationSwitchOffers.tryEmit(
                        LyricsTranslationSwitchOfferUi(
                            providerName = result.offer.providerName,
                        ),
                    )
                }
                is YoinRepository.LyricsTranslationResult.AlreadyTargetLanguage ->
                    _addToPlaylistMessages.tryEmit(
                        UiText.Res(R.string.np_msg_already_language, listOf(result.targetLanguage)),
                    )
                YoinRepository.LyricsTranslationResult.ApiKeyMissing ->
                    _addToPlaylistMessages.tryEmit(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                is YoinRepository.LyricsTranslationResult.Error ->
                    _addToPlaylistMessages.tryEmit(UiText.Raw(result.message))
                is YoinRepository.LyricsTranslationResult.Success -> {
                    val baseLyrics = result.lyrics?.toUiLyrics() ?: currentLyrics
                    result.lyrics?.let { _lyricCredits.value = it.credits }
                    _lyrics.value = baseLyrics.mapIndexed { index, line ->
                        line.copy(translation = result.translations[index])
                    }
                    result.providerName?.let { providerName ->
                        _currentLyricsProviderName.value = providerName
                    }
                    result.providerSongId?.let { providerSongId ->
                        _currentLyricsProviderSongId.value = providerSongId
                    }
                    _showLyricsTranslation.value = true
                    _addToPlaylistMessages.tryEmit(UiText.Res(R.string.np_msg_lyrics_translated))
                }
            }
            _lyricsActionInFlight.value = null
        }
    }

    fun applyLyricsTranslationSwitchOffer() {
        val song = playbackManager.playbackState.value.currentTrack ?: return
        val offer = pendingLyricsTranslationSwitchOffer ?: return
        if (_lyricsActionInFlight.value != null) return
        _lyricsActionInFlight.value = LyricsAction.Translate
        viewModelScope.launch {
            repository.applyLyricsTranslationProviderSwitch(song.id, offer)
            if (!stillPlaying(song.id)) return@launch
            _lyrics.value = offer.lyrics.toUiLyrics().mapIndexed { index, line ->
                line.copy(translation = offer.translations[index])
            }
            _lyricCredits.value = offer.lyrics.credits
            _currentLyricsProviderName.value = offer.providerName
            _currentLyricsProviderSongId.value = offer.providerSongId
            _showLyricsTranslation.value = true
            pendingLyricsTranslationSwitchOffer = null
            _lyricsActionInFlight.value = null
            _addToPlaylistMessages.tryEmit(lyricsTranslatedFrom(offer.providerName))
        }
    }

    /**
     * Writes the rating the bar committed (once per press, NowPlayingRatingBar).
     * Not in this window's scope: the repository stores it at once and pushes
     * it on its own ([YoinRepository.setRating]), so a slow provider never
     * holds the stored rating back and closing this window drops neither.
     * [songId] belongs to the displayed bar. Read playback directly because
     * both the rendered UI and currentSongId's projection can lag a track change.
     */
    fun setRating(songId: String, rating: Float) {
        val currentId = playbackManager.playbackState.value.currentTrack?.id ?: return
        if (currentId.toString() != songId) return
        repository.setRating(currentId, rating)
    }

    /**
     * Takes the playing song back to "not rated" — the bar's value dragged onto the clear button
     * under it (NowPlayingRatingBar / RatingClearSlot), or TalkBack's "Clear rating". Never 0.0,
     * which is a score: the repository keeps the row with no score, and cloud sync carries it as a
     * clear ([YoinRepository.clearRating]). Written even when [was] is null (a score the same press
     * committed may still be on its way); [ratingCleared] offers Undo only when there was one.
     */
    fun clearRating(songId: String, was: Float?) {
        val currentId = playbackManager.playbackState.value.currentTrack?.id ?: return
        if (currentId.toString() != songId) return
        repository.clearRating(currentId)
        if (was != null) _ratingCleared.tryEmit(RatingCleared(currentId, was))
    }

    /** The snackbar's Undo after [clearRating]: the score comes back. */
    fun undoRatingClear(done: RatingCleared) {
        repository.setRating(done.trackId, done.was)
    }

    fun toggleFavorite() {
        val track = playbackManager.playbackState.value.currentTrack ?: return
        val songId = track.id
        // A track started externally via Spotify App Remote can arrive without a
        // resolvable id (blank uri → this sentinel). Saving it would PUT a bogus
        // id and 4xx-fail, which used to just silently revert the optimistic
        // heart — looking like the tap "did nothing". Refuse with a reason instead.
        if (songId.rawId.isBlank() || songId.rawId == REMOTE_UNKNOWN_TRACK_ID) {
            _addToPlaylistMessages.tryEmit(UiText.Res(R.string.np_msg_cant_save))
            return
        }
        val currentFavorite = (uiState.value as? NowPlayingUiState.Playing)?.isStarred
            ?: _isStarred.value
        viewModelScope.launch { setFavorite(track, !currentFavorite) }
    }

    /**
     * The keyboard's Like (Ctrl+D): the playing song's heart flips also when
     * Now Playing is closed, from the state the repository holds for it —
     * [uiState] is only kept up while the player is on screen.
     */
    fun toggleFavoriteOfPlaying() {
        val track = playbackManager.playbackState.value.currentTrack ?: return
        if (track.id.rawId.isBlank() || track.id.rawId == REMOTE_UNKNOWN_TRACK_ID) {
            _addToPlaylistMessages.tryEmit(UiText.Res(R.string.np_msg_cant_save))
            return
        }
        viewModelScope.launch {
            val starred = repository.observeFavoriteState(track).first().isStarred
            setFavorite(track, !starred)
        }
    }

    private suspend fun setFavorite(track: Track, nextFavorite: Boolean) {
        repository.setFavorite(track, nextFavorite)
            .onSuccess {
                _isStarred.value = nextFavorite
            }
            .onFailure { error ->
                // The optimistic heart has already reverted in the repository;
                // surface WHY instead of leaving a silent no-op (the symptom
                // was "heart bounces but nothing sticks").
                _addToPlaylistMessages.tryEmit(
                    userMessage(
                        error.message,
                        if (nextFavorite) {
                            R.string.np_msg_couldnt_save_favorite
                        } else {
                            R.string.np_msg_couldnt_remove_favorite
                        },
                    ),
                )
            }
    }

    fun addCurrentToLibrary() {
        val track = playbackManager.playbackState.value.currentTrack ?: return
        val profileId = repository.currentProfileId() ?: return
        val key = LibraryActionKey(profileId, track.id)
        if (Capability.LIBRARY_ADD !in repository.currentCapabilities() || key in _libraryActions.value) return
        if ((uiState.value as? NowPlayingUiState.Playing)?.libraryMembership == LibraryMembership.Added) return
        val operation = Any()
        _libraryActions.update { it + (key to operation) }
        viewModelScope.launch {
            try {
                repository.addToLibrary(track)
                    .onSuccess { membership ->
                        if (repository.currentProfileId() != profileId) return@onSuccess
                        _addToPlaylistMessages.tryEmit(
                            if (membership == LibraryMembership.Added) {
                                UiText.Res(R.string.np_msg_added_apple)
                            } else {
                                UiText.Res(R.string.np_msg_apple_pending)
                            },
                        )
                    }
                    .onFailure { error ->
                        if (repository.currentProfileId() != profileId) return@onFailure
                        _addToPlaylistMessages.tryEmit(
                            userMessage(error.message, R.string.np_msg_couldnt_add_apple),
                        )
                    }
            } finally {
                _libraryActions.update { operations ->
                    if (operations[key] === operation) operations - key else operations
                }
            }
        }
    }

    /**
     * Now Playing's note draft, held here so the words also outlive closing
     * Now Playing (the screen composes only while it's open). Snapshot state,
     * not a StateFlow, on purpose: a text field must read its value
     * synchronously, or IME composition glitches. Pass it to
     * [NowPlayingScreen]'s `noteDraft`.
     */
    val noteDraft = NoteDraftState()

    // The profile [noteDraft] is being written under. Profiles are independent
    // data sources: a draft that outlives closing Now Playing must not outlive
    // a profile switch, or its song id would be filed under the next profile.
    private var noteDraftProfileId: String? = repository.currentProfileId()

    // After [noteDraft]: an init block above it would run first and, on the
    // immediate main dispatcher, touch the draft before it exists.
    init {
        viewModelScope.launch {
            repository.currentProfileIdFlow.collect { profileId ->
                if (profileId != noteDraftProfileId) {
                    noteDraftProfileId = profileId
                    noteDraft.discard()
                }
            }
        }
    }

    /**
     * Files a note under the song its draft was STARTED on ([NoteSaveRequest.target])
     * with the moment captured then — not whatever plays when 记下 is pressed:
     * a skip mid-sentence must not move the note (or pair the next song with
     * the previous song's anchor). A request written under another profile —
     * a switch the draft hasn't been discarded for yet — is refused.
     */
    fun saveCurrentNote(request: NoteSaveRequest) {
        if (request.content.isBlank()) return
        if (repository.currentProfileId() != noteDraftProfileId) return
        // A long-pressed note rewritten in the bar: same note, new words, and the moment its stamp shows.
        request.editingNoteId?.let { id ->
            viewModelScope.launch { repository.editNoteById(id, request.content, request.anchorMs) }
            return
        }
        val track = resolveNoteTrack(request.target, playbackManager.playbackState.value) ?: return
        viewModelScope.launch {
            repository.addNote(track, request.content, request.anchorMs)
        }
    }

    /**
     * A note's undo window closed (or Now Playing went away first): delete it for real. On the repository's
     * scope, not [viewModelScope] — the commit on leaving can arrive after this ViewModel is cleared.
     */
    fun deleteNote(id: String) {
        repository.deleteNoteById(id)
    }

    /** A tap on a to-do's box in note [id] (line [lineIndex]): ticked or unticked, saved. */
    fun toggleNoteChecklist(id: String, lineIndex: Int) {
        viewModelScope.launch { repository.toggleNoteChecklist(id, lineIndex) }
    }

    fun refreshDevices() {
        refreshDevices(showLoading = true)
    }

    private fun refreshDevices(showLoading: Boolean) {
        viewModelScope.launch {
            val providerId = repository.currentProviderId()
            val castState = castManager.castState.value
            val profileId = repository.currentProfileId()
            val current = _devicesState.value
            val currentDevices = current.devices.takeIf { current.providerId == providerId }.orEmpty()
            _devicesState.value = _devicesState.value.copy(
                providerId = providerId,
                devices = currentDevices.ifEmpty { buildDevices(providerId, emptyList(), castState, dlnaManager?.devices?.value.orEmpty(), dlnaManager?.connectedDevice?.value) },
                loading = showLoading,
                errorMessage = null,
            )
            runCatching {
                when (providerId) {
                    MediaId.PROVIDER_SPOTIFY -> {
                        val listed = repository.listSpotifyDevices()
                        if (profileId == null) {
                            listed
                        } else {
                            val remembered = mergeRememberedSpotifyDevices(
                                remembered = spotifyDeviceMemory.recall(profileId),
                                listed = listed,
                                nowMs = clock(),
                            )
                            spotifyDeviceMemory.remember(profileId, remembered)
                            withRememberedSpotifyDevices(listed, remembered)
                        }
                    }
                    MediaId.PROVIDER_SUBSONIC -> {
                        if (showLoading) dlnaManager?.discover()
                        emptyList()
                    }
                    else -> emptyList()
                }
            }.onSuccess { spotifyDevices ->
                if (repository.currentProfileId() != profileId) return@onSuccess
                val nextDevices = buildDevices(providerId, spotifyDevices, castManager.castState.value, dlnaManager?.devices?.value.orEmpty(), dlnaManager?.connectedDevice?.value)
                val latestDevices = _devicesState.value.devices
                    .takeIf { _devicesState.value.providerId == providerId }
                    .orEmpty()
                _devicesState.value = DevicesSheetState(
                    providerId = providerId,
                    devices = mergeDevicesForStableRows(
                        previous = latestDevices,
                        next = nextDevices,
                    ),
                    loading = false,
                    errorMessage = dlnaManager?.error?.value
                        ?.takeIf { providerId == MediaId.PROVIDER_SUBSONIC }?.asUiText(),
                )
            }.onFailure { error ->
                if (repository.currentProfileId() != profileId) return@onFailure
                val latestDevices = _devicesState.value.devices
                    .takeIf { _devicesState.value.providerId == providerId }
                    .orEmpty()
                _devicesState.value = DevicesSheetState(
                    providerId = providerId,
                    devices = latestDevices.ifEmpty { fallbackDevices(providerId, castState) },
                    loading = false,
                    // 403 here = token minted before user-read-playback-state
                    // joined SCOPES (it's not in REQUIRED_SCOPES, so no forced
                    // reconnect) — say what actually fixes it.
                    errorMessage = if (error is SpotifyAuthException && error.code == 403) {
                        UiText.Res(R.string.np_msg_spotify_devices_permission)
                    } else {
                        userMessage(error.message, R.string.np_msg_couldnt_load_devices)
                    },
                )
            }
        }
    }

    fun selectDevice(device: YoinDevice) {
        if (!device.isSelectable || _devicesState.value.busyDeviceId != null) return
        if (device is YoinDevice.SpotifyConnect && device.spotifyOnly) {
            // Sonos and the like: the Web API can't move playback there; Spotify's picker can.
            if (!device.isActive) openSpotifyPicker()
            return
        }
        viewModelScope.launch {
            _devicesState.value = _devicesState.value.copy(busyDeviceId = device.id, errorMessage = null)
            val result = runCatching {
                when (device) {
                    is YoinDevice.SpotifyConnect ->
                        repository.transferSpotifyPlayback(device.id)
                    is YoinDevice.LocalPlayback -> playbackManager.transferFromDlna().getOrThrow()
                    is YoinDevice.Dlna -> {
                        val manager = requireNotNull(dlnaManager)
                        val renderer = manager.devices.value.firstOrNull { it.id == device.id }
                            ?: manager.connectedDevice.value?.takeIf { it.id == device.id }
                            ?: throw IllegalStateException()
                        playbackManager.transferToDlna(renderer).getOrThrow()
                    }
                    is YoinDevice.Chromecast -> Unit
                }
            }
            if (result.isSuccess) {
                // Optimistically flip `isActive` to the target right away.
                // Spotify's `GET /v1/me/player/devices` endpoint typically
                // lags the transfer by 1–2 s, and polling in that window
                // returns the stale active device — which reads to the
                // user as "nothing happened". We trust our PUT succeeded
                // and wait a beat before refreshing for the real list.
                _devicesState.value = _devicesState.value.copy(
                    busyDeviceId = null,
                    devices = _devicesState.value.devices.map { row ->
                        when (row) {
                            is YoinDevice.SpotifyConnect ->
                                row.copy(isActive = row.id == device.id)
                            else -> row
                        }
                    },
                )
                if (device is YoinDevice.SpotifyConnect) {
                    // The device chip follows the switch too, not only the sheet; read once
                    // Spotify Connect has caught up.
                    playbackManager.refreshSpotifyDevice(afterMs = 1_500L)
                    delay(1_200)
                }
            } else {
                // The sheet hands back its localized copy; the marker is on the VM's row.
                val remembered = device is YoinDevice.SpotifyConnect &&
                    _devicesState.value.devices.any { row ->
                        row.id == device.id && row.statusText == NpDeviceStatusRemembered
                    }
                _devicesState.value = _devicesState.value.copy(
                    busyDeviceId = null,
                    errorMessage = if (remembered) {
                        // Asleep: Spotify only wakes a local speaker from its own picker.
                        openSpotifyPicker()
                        UiText.Res(R.string.np_msg_spotify_device_asleep)
                    } else {
                        dlnaManager?.error?.value
                            ?.takeIf { device is YoinDevice.Dlna || device is YoinDevice.LocalPlayback }
                            ?.asUiText() ?: userMessage(
                            result.exceptionOrNull()?.message,
                            R.string.np_msg_couldnt_switch_devices,
                        )
                    },
                )
                return@launch
            }
            refreshDevices(showLoading = false)
        }
    }

    // ── Add-to-playlist (long-press on ❤️) ─────────────────────────────
    //
    // The sheet has a single entry point: user long-presses the heart, we
    // snapshot the current song id into [addToPlaylistTarget], the
    // composable observes the non-null value and opens the sheet. When the
    // user picks a playlist or cancels, we null the target again.
    //
    // [writablePlaylists] refetches whenever the target changes from null
    // to non-null — the sheet always shows fresh data even if the user
    // created a playlist elsewhere in the same session.

    private val _addToPlaylistTarget = MutableStateFlow<List<MediaId>?>(null)
    val addToPlaylistTarget: StateFlow<List<MediaId>?> = _addToPlaylistTarget.asStateFlow()

    private val _addToPlaylistMessages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
    /** One-shot confirmations / errors for the shell SnackbarHost to surface. */
    val addToPlaylistMessages: SharedFlow<UiText> = _addToPlaylistMessages.asSharedFlow()

    val writablePlaylists: StateFlow<List<AddToPlaylistRow>> = _addToPlaylistTarget
        .flatMapLatest { target ->
            if (target == null) flowOf(emptyList())
            else flowOf(fetchWritablePlaylists())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private suspend fun fetchWritablePlaylists(): List<AddToPlaylistRow> =
        runCatching { repository.getPlaylists() }
            .getOrDefault(emptyList())
            .filter { it.canWrite }
            .map { playlist ->
                AddToPlaylistRow(
                    id = playlist.id,
                    name = playlist.name,
                    songCount = playlist.songCount,
                    coverArtUrl = repository.resolveCoverUrl(playlist.coverArt, com.gpo.yoin.data.model.CoverSizes.rowPx),
                )
            }

    /** A one-line confirmation on this window's snackbar (a detail page's ▾ actions). */
    fun postMessage(message: String) {
        _addToPlaylistMessages.tryEmit(UiText.Raw(message))
    }

    fun requestAddTracksToPlaylist(trackIds: List<MediaId>) {
        val distinctTargets = trackIds.distinct()
        if (distinctTargets.isEmpty()) return
        _addToPlaylistTarget.value = distinctTargets
    }

    fun requestAddCurrentToPlaylist() {
        val songId = currentSongId.value ?: return
        requestAddTracksToPlaylist(listOf(songId))
    }

    fun dismissAddToPlaylistSheet() {
        _addToPlaylistTarget.value = null
    }

    fun addTargetsToExistingPlaylist(playlistId: MediaId) {
        val targets = _addToPlaylistTarget.value ?: return
        val playlistName = writablePlaylists.value.firstOrNull { it.id == playlistId }?.name
        _addToPlaylistTarget.value = null
        viewModelScope.launch {
            repository.addTracksToPlaylist(playlistId, targets)
                .onSuccess {
                    onPlaylistMutated()
                    _addToPlaylistMessages.tryEmit(addedTo(playlistName))
                }
                .onFailure {
                    _addToPlaylistMessages.tryEmit(couldntAddTo(it.message, playlistName))
                }
        }
    }

    fun createPlaylistAndAddTargets(name: String) {
        val targets = _addToPlaylistTarget.value ?: return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            _addToPlaylistTarget.value = null
            return
        }
        _addToPlaylistTarget.value = null
        viewModelScope.launch {
            repository.createPlaylist(trimmedName)
                .onFailure {
                    _addToPlaylistMessages.tryEmit(
                        userMessage(it.message, R.string.np_msg_couldnt_create, listOf(trimmedName)),
                    )
                }
                .onSuccess { playlist ->
                    // Best effort — even if addTracks fails the empty playlist
                    // still exists, which matches user intent better than
                    // silently rolling back the create.
                    repository.addTracksToPlaylist(playlist.id, targets)
                        .onSuccess {
                            onPlaylistMutated()
                            _addToPlaylistMessages.tryEmit(addedTo(trimmedName))
                        }
                        .onFailure {
                            onPlaylistMutated()
                            _addToPlaylistMessages.tryEmit(
                                userMessage(it.message, R.string.np_msg_created_but_failed, listOf(trimmedName)),
                            )
                        }
                }
        }
    }

    fun skipToQueueItem(index: Int) {
        playbackManager.skipToQueueItem(index)
    }

    fun moveQueueItem(from: Int, to: Int) = playbackManager.moveQueueItem(from, to)

    fun removeQueueItem(index: Int) = playbackManager.removeQueueItem(index)

    fun clearUserQueue() = playbackManager.clearUserQueue()

    // Lyrics opened from focus step back to focus, not to the resting player
    // (owner 2026-11-03: expanded → focus → normal).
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

    fun setDetailPage(page: NowPlayingDetailPage) {
        _detailPage.value = page
    }

    /** A one-line confirmation from the player UI (e.g. lyrics copied below Android 13). */
    fun showMessage(message: String) {
        _addToPlaylistMessages.tryEmit(UiText.Raw(message))
    }

    fun setMediumFullscreen(fullscreen: Boolean) {
        _mediumFullscreen.value = fullscreen
    }

    /** A fresh open: the panel only where the user keeps it. */
    fun resetFullscreenForOpen() {
        _mediumFullscreen.value = !_panelPreferred.value
    }

    /** The panel's corner toggle: switches Panel ⇄ Full and remembers the choice. */
    fun togglePanel(toPanel: Boolean) {
        _mediumFullscreen.value = !toPanel
        _panelPreferred.value = toPanel
        panelPreference.setPanelPreferred(toPanel)
    }

    /**
     * Claims today's single "tap to expand" lyric hint (断点交接 §3.1: at most
     * once a day, by local date). True exactly once per day; the claim is
     * persisted immediately so a second window / process can't show it again.
     */
    fun claimLyricIdleHint(today: java.time.LocalDate = java.time.LocalDate.now()): Boolean {
        if (!lyricIdleHintAllowed(lyricHintStore.lastShownEpochDay(), today)) return false
        lyricHintStore.markShown(today.toEpochDay())
        return true
    }

    // Compact pager AND fullscreen pager both hit `onAboutOpened` when
    // their LaunchedEffects fire during the same frame — without an
    // in-flight guard we issue two concurrent Gemini calls, both see an
    // empty cache, and both write a canonical row set. Tracking the
    // active Job lets us short-circuit the second caller.
    private var canonicalFetchJob: Job? = null

    /**
     * First-time hook for About. Call when the user lands on the About tab
     * (compact or fullscreen). No-op when canonical rows are already
     * cached OR a canonical fetch is already in flight; otherwise issues
     * a single Grounded Gemini fetch.
     */
    fun onAboutOpened() {
        if (canonicalFetchJob?.isActive == true) return
        canonicalFetchJob = viewModelScope.launch { fetchCanonicalAbout(retry = false) }
    }

    /**
     * Explicit user-initiated retry. Overwrites existing canonical rows.
     * Cancels any pending passive fetch first — the user is asking for a
     * fresh answer, they shouldn't race an already-stale call.
     */
    fun retryFetchSongInfo() {
        canonicalFetchJob?.cancel()
        canonicalFetchJob = viewModelScope.launch { fetchCanonicalAbout(retry = true) }
    }

    private suspend fun fetchCanonicalAbout(retry: Boolean) {
        val song = playbackManager.playbackState.value.currentTrack ?: return
        val title = song.title.orEmpty()
        val artist = song.artist.orEmpty()
        val album = song.album.orEmpty()
        if (title.isBlank() || artist.isBlank()) return

        _aboutLoading.value = true
        _aboutError.value = null
        try {
            when (
                val result = repository.ensureCanonicalAbout(
                    title = title,
                    artist = artist,
                    album = album,
                    retry = retry,
                )
            ) {
                is YoinRepository.AboutLoadResult.Success -> _aboutError.value = null
                YoinRepository.AboutLoadResult.ApiKeyMissing -> {
                    _aboutError.value = AboutUiState.ApiKeyMissing
                }
                is YoinRepository.AboutLoadResult.Error -> {
                    _aboutError.value = AboutUiState.Error(result.message)
                }
            }
        } finally {
            _aboutLoading.value = false
        }
    }

    /** Called by the Ask Gemini bar when it gains text-field focus. */
    fun onAskBarFocused() {
        if (_askState.value !is AskBarState.Loading) {
            _askState.value = AskBarState.Focused
        }
    }

    fun dismissAskError() {
        if (_askState.value is AskBarState.Error) {
            _askState.value = AskBarState.Idle
        }
    }

    /**
     * User dismissed the keyboard without submitting (swipe-down, back
     * button, tapping outside the IME). Contract at the call site: only
     * fire when IME has actually transitioned from visible to hidden, so
     * the initial compose when Focused hasn't opened the IME yet doesn't
     * bounce state straight back to Idle.
     */
    fun onAskBarCollapseRequested() {
        if (_askState.value is AskBarState.Focused) {
            _askState.value = AskBarState.Idle
        }
    }

    /**
     * Submit a free-form Ask Gemini question for the current song. On
     * success, the observed About flow will emit the new row automatically;
     * this method only owns the transient [AskBarState] transitions.
     */
    fun askQuestion(question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val song = playbackManager.playbackState.value.currentTrack ?: return

        val requestId = ++askRequestId
        _askState.value = AskBarState.Loading(title = trimmed, requestId = requestId)
        viewModelScope.launch {
            val titleResult = repository.generateAskTitle(
                title = song.title.orEmpty(),
                artist = song.artist.orEmpty(),
                album = song.album.orEmpty(),
                question = trimmed,
            )
            if (titleResult is YoinRepository.AskTitleResult.Success) {
                val current = _askState.value
                if (current is AskBarState.Loading && current.requestId == requestId) {
                    _askState.value = current.copy(title = titleResult.title)
                }
            }
        }
        viewModelScope.launch {
            val result = repository.askAboutSong(
                title = song.title.orEmpty(),
                artist = song.artist.orEmpty(),
                album = song.album.orEmpty(),
                question = trimmed,
            )
            _askState.value = when (result) {
                is YoinRepository.AskAboutResult.Success -> AskBarState.Idle
                YoinRepository.AskAboutResult.ApiKeyMissing ->
                    AskBarState.Error(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                is YoinRepository.AskAboutResult.Error ->
                    AskBarState.Error(UiText.Raw(result.message))
            }
        }
    }

    /**
     * Ask Gemini for [entry] again (a long-press on an About row, owner 2026-11-02:
     * some answers go out of date). The row keeps its text until the new one
     * lands; [aboutRegenerated] then carries the old text for Undo. The
     * listener's own entries are theirs, never regenerated.
     */
    fun regenerateAbout(entry: SongAboutEntry) {
        if (entry.kind == SongAboutEntry.KIND_OWN) return
        val ref = entry.aboutRef()
        if (ref in _aboutRegenerating.value) return
        _aboutRegenerating.update { it + ref }
        viewModelScope.launch {
            try {
                when (val result = repository.regenerateAboutEntry(ref)) {
                    is YoinRepository.AboutRegenerateResult.Success -> _aboutRegenerated.tryEmit(
                        AboutRegenerated(ref, result.beforeTitle, result.beforeAnswer),
                    )
                    YoinRepository.AboutRegenerateResult.NothingNew ->
                        _addToPlaylistMessages.tryEmit(UiText.Res(R.string.ai_nothing_new, listOf(aiName())))
                    YoinRepository.AboutRegenerateResult.ApiKeyMissing ->
                        _addToPlaylistMessages.tryEmit(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                    is YoinRepository.AboutRegenerateResult.Error ->
                        _addToPlaylistMessages.tryEmit(UiText.Res(R.string.ai_failed, listOf(aiName())))
                }
            } finally {
                _aboutRegenerating.update { it - ref }
            }
        }
    }

    /** The snackbar's Undo after [regenerateAbout]: the row says what it said before. */
    fun undoAboutRegenerate(done: AboutRegenerated) {
        viewModelScope.launch {
            repository.editAboutEntry(done.ref, done.beforeTitle, done.beforeAnswer)
        }
    }

    private suspend fun loadLyrics(
        songId: MediaId,
        title: String?,
        artist: String?,
        durationSec: Int?,
        album: String?,
    ) {
        // 调用方（collectLatest 入口）已经把 _lyrics 清空 + loading=true。这里只在
        // 实际完成 / 失败时把 loading 关掉。若被 collectLatest 取消，让
        // CancellationException 透传，并且**不**碰 loading —— 紧接着新的 handler
        // 会把 loading 再次设成 true，避免中间闪一下 "No lyrics available"。
        try {
            // The song on screen: when no names the service gives find lyrics, the AI may name it as released.
            val loadedLyrics = repository.getLoadedLyrics(
                songId,
                title,
                artist,
                durationSec?.times(1_000L),
                album = album,
                askAi = true,
            )
            when (loadedLyrics) {
                null -> {
                    _lyrics.value = emptyList()
                    _lyricCredits.value = null
                    _lyricsLoading.value = false
                    _showLyricsTranslation.value = false
                    _currentLyricsProviderName.value = null
                    _currentLyricsProviderSongId.value = null
                }
                else -> applyLyricsResult(
                    loadedLyrics.lyrics,
                    loadedLyrics.providerName,
                    loadedLyrics.providerSongId,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            _lyrics.value = emptyList()
            _lyricCredits.value = null
            _lyricsLoading.value = false
            _showLyricsTranslation.value = false
            _currentLyricsProviderName.value = null
            _currentLyricsProviderSongId.value = null
        }
    }

    /**
     * A lyric action (translate, apply, a searched pick) answers for the song it was started on.
     * Whatever the repository keeps of it, it has kept under that song by the time it returns;
     * what is left is this page's state, and after a skip that state is the next song's — the
     * song change already reset it, in-flight marker included, so a late answer writes nothing.
     */
    private fun stillPlaying(songId: MediaId): Boolean =
        playbackManager.playbackState.value.currentTrack?.id == songId

    private fun applyLyricsResult(
        lyrics: SourceLyrics,
        providerName: String?,
        providerSongId: String?,
    ) {
        _lyrics.value = lyrics.toUiLyrics()
        _lyricCredits.value = lyrics.credits
        _lyricsLoading.value = false
        _showLyricsTranslation.value = false
        _currentLyricsProviderName.value = providerName
        _currentLyricsProviderSongId.value = providerSongId
        pendingLyricsTranslationSwitchOffer = null
    }

    /** The AI service's name for messages ("DeepSeek couldn't answer"). */
    private fun aiName(): UiText = aiProviderNameText(repository.activeAiProvider())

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
                panelPreference = container.nowPlayingPanelPreference,
            ) as T
    }
}

data class DevicesSheetState(
    val providerId: String? = null,
    val devices: List<YoinDevice> = emptyList(),
    val loading: Boolean = false,
    val busyDeviceId: String? = null,
    val errorMessage: UiText? = null,
)

/**
 * The song that plays after the current one, as far as Yoin can tell.
 * [PlaybackState.nextTrack] when the backend resolves it (Media3: shuffle order
 * and repeat-all included). Delegated backends (Spotify App Remote) report
 * none; their queue is the order Yoin started, which predicts the next song
 * only without shuffle or repeat-one — anything else stays unknown rather than
 * guessed (a wrong guess would preview the wrong song's lyrics).
 */
internal fun PlaybackState.resolvedNextTrack(): Track? {
    nextTrack?.let { return it }
    if (shuffleEnabled || repeatMode == Player.REPEAT_MODE_ONE) return null
    val current = currentTrack ?: return null
    if (queue.getOrNull(currentIndex)?.id != current.id) return null
    val next = queue.getOrNull(currentIndex + 1)
        ?: queue.firstOrNull().takeIf { repeatMode == Player.REPEAT_MODE_ALL }
    return next?.takeIf { it.id != current.id }
}

private fun SourceLyrics.toUiLyrics(): List<LyricLine> = when (this) {
    is SourceLyrics.Synced -> lines.map { syncedLine ->
        LyricLine(
            startMs = syncedLine.startMs,
            text = syncedLine.text,
        )
    }
    is SourceLyrics.Unsynced -> text.lineSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .map { line -> LyricLine(startMs = null, text = line) }
        .toList()
}

private fun YoinRepository.LyricsSearchCandidate.toUi(): LyricsSearchResultUi =
    LyricsSearchResultUi(
        providerName = providerName,
        songId = songId,
        title = title,
        artist = artist,
    )

private fun YoinRepository.LyricsSearchProviderSection.toUi(): LyricsSearchProviderUi =
    LyricsSearchProviderUi(
        providerName = providerName,
        results = candidates.map { it.toUi() },
        errorMessage = errorMessage,
    )

private data class LyricsUiState(
    val lyrics: List<LyricLine>,
    val credits: LyricCredits?,
    val loading: Boolean,
    val showTranslation: Boolean,
    val actionInFlight: LyricsAction?,
    val ownerSongId: String?,
)

private fun buildDevices(
    providerId: String?,
    spotifyDevices: List<YoinDevice.SpotifyConnect>,
    castState: CastState,
    dlnaDevices: List<DlnaDevice> = emptyList(),
    selectedDlna: DlnaDevice? = null,
): List<YoinDevice> = when (providerId) {
    MediaId.PROVIDER_SPOTIFY -> spotifyDevices
    MediaId.PROVIDER_SUBSONIC -> buildList {
        addAll(fallbackDevices(providerId, castState).map { row ->
            if (row is YoinDevice.LocalPlayback && selectedDlna != null) {
                row.copy(isActive = false, isSelectable = true, statusText = NpDeviceStatusSwitchBack)
            } else row
        })
        val renderers = (dlnaDevices + listOfNotNull(selectedDlna)).distinctBy(DlnaDevice::id)
        addAll(renderers.map { renderer ->
            YoinDevice.Dlna(
                id = renderer.id,
                name = renderer.name,
                isActive = renderer.id == selectedDlna?.id,
                statusText = if (renderer.id == selectedDlna?.id) {
                    NpDeviceStatusConnected
                } else {
                    DeviceStatusDlnaProtocols
                },
            )
        })
    }
    else -> fallbackDevices(providerId, castState)
}

private fun mergeDevicesForStableRows(
    previous: List<YoinDevice>,
    next: List<YoinDevice>,
): List<YoinDevice> {
    if (previous.isEmpty()) return next
    if (next.isEmpty()) return previous
    val nextById = next.associateBy(YoinDevice::id)
    val preserved = previous.mapNotNull { row -> nextById[row.id] }
    val newRows = next.filterNot { row -> previous.any { it.id == row.id } }
    return preserved + newRows
}

private fun fallbackDevices(
    providerId: String?,
    castState: CastState,
): List<YoinDevice> = when (providerId) {
    MediaId.PROVIDER_SUBSONIC, MediaId.PROVIDER_LOCAL, null -> buildList {
        add(
            YoinDevice.LocalPlayback(
                isActive = castState !is CastState.Connected,
                isSelectable = false,
                statusText = if (castState is CastState.Connected) {
                    NpDeviceStatusSwitchBack
                } else {
                    null
                },
            ),
        )
        when (castState) {
            is CastState.Connected -> add(
                YoinDevice.Chromecast(
                    id = "cast-connected",
                    name = castState.deviceName,
                    isActive = true,
                    statusText = NpDeviceStatusConnected,
                ),
            )
            CastState.Available -> add(
                YoinDevice.Chromecast(
                    id = "cast-available",
                    name = "Chromecast",
                    isActive = false,
                    statusText = NpDeviceStatusUsePill,
                ),
            )
            CastState.NotAvailable -> Unit
        }
    }
    else -> emptyList()
}

/**
 * Keys stored on [YoinDevice.statusText]; the sheet resolves them to text
 * ([localizedForSheet]). They must stay distinct even where two resolve to
 * the same words, or the sheet's `when` never reaches the later one.
 */
internal const val NpDeviceStatusSwitchBack = "status:local-while-casting"
internal const val NpDeviceStatusConnected = "status:casting"
internal const val NpDeviceStatusUsePill = "status:cast-available"

private fun DlnaError.asUiText(): UiText.Res = UiText.Res(
    when (this) {
        DlnaError.Discovery -> R.string.np_device_dlna_error_discovery
        DlnaError.Group -> R.string.np_device_dlna_error_group
        DlnaError.StopUnconfirmed -> R.string.np_device_dlna_error_stop
        DlnaError.Playback -> R.string.np_device_dlna_error_playback
    },
)

private fun userMessage(
    raw: String?,
    @StringRes fallback: Int,
    args: List<Any> = emptyList(),
): UiText = raw?.takeIf { it.isNotBlank() }?.let { UiText.Raw(it) } ?: UiText.Res(fallback, args)

private fun addedTo(name: String?): UiText =
    if (name.isNullOrBlank()) {
        UiText.Res(R.string.np_msg_added_to_playlist)
    } else {
        UiText.Res(R.string.np_msg_added_to, listOf(name))
    }

private fun couldntAddTo(raw: String?, name: String?): UiText =
    if (name.isNullOrBlank()) {
        userMessage(raw, R.string.np_msg_couldnt_add_to_playlist)
    } else {
        userMessage(raw, R.string.np_msg_couldnt_add_to, listOf(name))
    }

private fun lyricsAppliedFrom(providerName: String): UiText = when (providerName) {
    "qq" -> UiText.Res(R.string.np_msg_lyrics_applied_qq)
    "netease" -> UiText.Res(R.string.np_msg_lyrics_applied_netease)
    "huawei" -> UiText.Res(R.string.np_msg_lyrics_applied_huawei)
    "lrclib" -> UiText.Res(R.string.np_msg_lyrics_applied_lrclib)
    else -> UiText.Res(R.string.np_msg_lyrics_applied_from, listOf(providerName))
}

private fun lyricsTranslatedFrom(providerName: String): UiText = when (providerName) {
    "qq" -> UiText.Res(R.string.np_msg_lyrics_translated_qq)
    "netease" -> UiText.Res(R.string.np_msg_lyrics_translated_netease)
    "huawei" -> UiText.Res(R.string.np_msg_lyrics_translated_huawei)
    "lrclib" -> UiText.Res(R.string.np_msg_lyrics_translated_lrclib)
    else -> UiText.Res(R.string.np_msg_lyrics_translated_from, listOf(providerName))
}

/** A rating [clearRating] took back to "not rated"; [was] is the score Undo puts back. */
data class RatingCleared(val trackId: MediaId, val was: Float)

/** An About row Gemini wrote again; [beforeTitle] / [beforeAnswer] put it back (Undo). */
data class AboutRegenerated(
    val ref: AlbumScrapbookAboutRef,
    val beforeTitle: String?,
    val beforeAnswer: String,
)
