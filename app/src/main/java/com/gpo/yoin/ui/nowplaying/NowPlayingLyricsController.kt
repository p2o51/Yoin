package com.gpo.yoin.ui.nowplaying

import android.util.Log
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.data.model.Lyrics as SourceLyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.CachedLyrics
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.repository.LyricsRequest
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.aiProviderNameText
import com.gpo.yoin.ui.component.text
import com.gpo.yoin.ui.library.LibrarySearchCoordinator
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Coordinates Now Playing lyrics state: per-track lyrics loading, upcoming-track prefetch, manual
 * lyrics search/apply, translation, and provider-switch offers.
 *
 * Loading and prefetch go through [lyricsLoader], which the app shares across every Now Playing
 * (see [LyricsLoadCoordinator]): a song prefetched while the previous one played opens on its
 * lines at once, and a song that starts while its prefetch is still running joins it.
 */
internal class NowPlayingLyricsController(
    private val scope: CoroutineScope,
    private val playbackState: StateFlow<PlaybackState>,
    private val currentSongId: StateFlow<MediaId?>,
    private val repository: YoinRepository,
    private val onMessage: (UiText) -> Unit,
    /** The app's shared loader; null builds one for this controller alone (tests). */
    sharedLyricsLoader: LyricsLoadCoordinator? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = ::lyricsDebugLog,
) {

    private val lyricsLoader: LyricsLoadCoordinator = sharedLyricsLoader ?: LyricsLoadCoordinator(
        scope = scope,
        fetch = { request, askAi ->
            repository.getLoadedLyrics(
                request.trackId,
                request.title,
                request.artist,
                request.durationMs,
                album = request.album,
                askAi = askAi,
            )
        },
    )

    /** The loader in use; the app's shared one unless none was given. */
    val loader: LyricsLoadCoordinator get() = lyricsLoader

    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())

    /** Credits extracted from the lyrics source, surfaced on the About page instead of inline. */
    private val _lyricCredits = MutableStateFlow<LyricCredits?>(null)
    private val _lyricsLoading = MutableStateFlow(false)

    /**
     * The song id that [_lyrics] currently describes, preventing a single-frame mismatch where the
     * new song id renders alongside the previous song's lyrics before the lyrics flow resets.
     */
    private val _lyricsOwnerSongId = MutableStateFlow<String?>(null)

    /** The next track id as resolved from [PlaybackState.resolvedNextTrack]. */
    private val _upNextSongId = MutableStateFlow<String?>(null)

    private val _showLyricsTranslation = MutableStateFlow(false)
    private val _lyricsActionInFlight = MutableStateFlow<LyricsAction?>(null)
    private val _currentLyricsProviderSongId = MutableStateFlow<String?>(null)

    private val _lyricsSearchState = MutableStateFlow(LyricsSearchState())
    val lyricsSearchState: StateFlow<LyricsSearchState> = _lyricsSearchState.asStateFlow()

    private var currentLyricsProviderName: String? = null
        set(value) {
            field = value
            _lyricsSearchState.value = _lyricsSearchState.value.copy(providerInUse = value)
        }

    /** The lyrics on screen are the user's own pick (a search result, pasted text, a source switch). */
    private var currentLyricsUserChosen = false
        set(value) {
            field = value
            _lyricsSearchState.value = _lyricsSearchState.value.copy(canRestoreOriginal = value)
        }

    private var pendingLyricsTranslationSwitchOffer:
        YoinRepository.LyricsTranslationProviderSwitchOffer? = null

    private val _lyricsTranslationSwitchOffers =
        MutableSharedFlow<LyricsTranslationSwitchOfferUi>(extraBufferCapacity = 1)
    val lyricsTranslationSwitchOffers: SharedFlow<LyricsTranslationSwitchOfferUi> =
        _lyricsTranslationSwitchOffers.asSharedFlow()

    private var lyricsSearchJob: Job? = null

    /** The search an edit starts once the typing rests. */
    private var lyricsTypingJob: Job? = null

    /** What [lyricsSearchJob] asked for last; null when the same words are worth asking again (a source failed). */
    private var searchedLyricsQuery: String? = null

    /**
     * The shared memory as the UI reads it. Kept apart from [_upNextSongId] so a prefetched entry
     * survives when the next-track pointer clears on the final track transition.
     */
    val preloadFlow: Flow<LyricsPreloadState> = combine(
        _upNextSongId,
        lyricsLoader.memory,
    ) { upNextSongId, memory ->
        LyricsPreloadState(
            upNextSongId = upNextSongId,
            lyricsBySongId = memory.mapValues { (songId, cached) -> cached.toUpNextLyrics(songId) },
        )
    }

    val uiState: Flow<LyricsUiState> = combine(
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

    /**
     * Keeps the next queue items' lyrics fetched ahead: re-planned whenever the song or the queue
     * ahead of it changes (the loader pauses before fetching, so skips and reshuffles cost nothing).
     */
    fun startUpNextPrefetch() {
        scope.launch {
            playbackState
                .map { state ->
                    UpcomingLyricsPlan(
                        currentId = state.currentTrack?.id,
                        nextId = state.resolvedNextTrack()?.id,
                        candidates = state.lyricsPrefetchCandidates(),
                    )
                }
                .distinctUntilChanged { a, b ->
                    a.currentId == b.currentId &&
                        a.nextId == b.nextId &&
                        a.candidates.map { it.id } == b.candidates.map { it.id }
                }
                .collect { plan ->
                    _upNextSongId.value = plan.nextId?.toString()
                    lyricsLoader.prefetch(plan.candidates.map { it.toLyricsRequest() }, current = plan.currentId)
                }
        }
    }

    /**
     * The user reordered the lyrics sources: the playing song's automatic lyrics are looked up again.
     * What is on screen stays until the answer is in, and for good when there is none.
     */
    fun startFollowingSourceOrder() {
        scope.launch {
            lyricsLoader.sourceOrderChanges.drop(1).collectLatest {
                val track = playbackState.value.currentTrack ?: return@collectLatest
                // Still loading: that lookup starts over by itself. None found: every source was asked.
                val nothingToRefresh = _lyricsOwnerSongId.value != track.id.toString() ||
                    _lyricsLoading.value ||
                    _lyrics.value.isEmpty() ||
                    currentLyricsUserChosen ||
                    lyricsLoader.isCurrent(track.id)
                if (!nothingToRefresh) refreshLyrics(track.toLyricsRequest())
            }
        }
    }

    /**
     * Resets lyrics state immediately on track change (applying lyrics already in memory in place)
     * and suspends to load lyrics when memory has none.
     */
    suspend fun onSongChanged(songId: MediaId?, track: Track?) {
        if (songId != null) {
            val changedAt = now()
            val cached = lyricsLoader.peek(songId)
            // In memory and still what today's source order would find: no lookup at all.
            val current = cached != null && lyricsLoader.isCurrent(songId)
            _lyrics.value = cached?.lyrics?.toUiLyrics() ?: emptyList()
            _lyricCredits.value = cached?.lyrics?.credits
            _lyricsLoading.value = cached == null
            _lyricsOwnerSongId.value = songId.toString()
            _showLyricsTranslation.value = false
            _lyricsActionInFlight.value = null
            currentLyricsProviderName = cached?.providerName
            _currentLyricsProviderSongId.value = cached?.providerSongId
            pendingLyricsTranslationSwitchOffer = null
            lyricsSearchJob?.cancel()
            _lyricsSearchState.value = LyricsSearchState()
            currentLyricsUserChosen = cached?.userChosen == true

            if (current) {
                log("lyrics shown track=$songId fromCache=true ms=0")
            } else {
                val request = track?.takeIf { it.id == songId }?.toLyricsRequest()
                    ?: LyricsRequest(songId, track?.title, track?.artist, track?.durationSec?.times(1_000L), track?.album)
                val older = if (cached == null) lyricsLoader.olderOrderLyrics(songId) else null
                older?.let(::showLoaded)
                if (cached != null || older != null) refreshLyrics(request) else loadLyrics(request, changedAt)
            }
        } else {
            _lyrics.value = emptyList()
            _lyricCredits.value = null
            _lyricsLoading.value = false
            _showLyricsTranslation.value = false
            _lyricsActionInFlight.value = null
            currentLyricsProviderName = null
            _currentLyricsProviderSongId.value = null
            pendingLyricsTranslationSwitchOffer = null
            lyricsSearchJob?.cancel()
            _lyricsSearchState.value = LyricsSearchState()
            currentLyricsUserChosen = false
        }
    }

    fun openLyricsSearch() {
        val song = playbackState.value.currentTrack ?: return
        val query = song.lyricsQuery()
        if (query.isBlank()) {
            onMessage(UiText.Res(R.string.np_msg_need_title_artist))
            return
        }
        searchedLyricsQuery = null
        _lyricsSearchState.value = LyricsSearchState(
            isOpen = true,
            query = query,
            providers = emptyLyricsSearchProviders(),
            canRestoreOriginal = currentLyricsUserChosen,
            providerInUse = currentLyricsProviderName,
        )
        searchLyrics(query)
    }

    /**
     * The field's text: searched as it is typed, after Library's pause. The search already running goes on until the
     * new one starts, which cancels it.
     */
    fun updateLyricsSearchQuery(query: String) {
        val state = _lyricsSearchState.value
        if (query == state.query) return
        lyricsTypingJob?.cancel()
        if (query.isBlank()) {
            searchLyrics(query)
            return
        }
        val alreadyAsked = query.trim() == searchedLyricsQuery
        val willSearch = state.isOpen && !alreadyAsked
        _lyricsSearchState.value = state.copy(
            query = query,
            loading = willSearch || lyricsSearchJob?.isActive == true,
            providers = if (willSearch) state.providers.ifEmpty(::emptyLyricsSearchProviders) else state.providers,
            errorMessage = null,
            searchFailed = false,
        )
        if (!willSearch) return
        lyricsTypingJob = scope.launch {
            delay(LibrarySearchCoordinator.SEARCH_DEBOUNCE_MS)
            if (_lyricsSearchState.value.isOpen) searchLyrics(query)
        }
    }

    /** Searches [query] now, unless it is what was asked last and every source answered. */
    fun searchLyrics(query: String = _lyricsSearchState.value.query) {
        lyricsTypingJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            lyricsSearchJob?.cancel()
            searchedLyricsQuery = null
            _lyricsSearchState.value = _lyricsSearchState.value.copy(
                query = query,
                loading = false,
                providers = emptyList(),
                resultsQuery = null,
                errorMessage = null,
                searchFailed = false,
            )
            return
        }
        if (trimmed == searchedLyricsQuery) {
            _lyricsSearchState.value = _lyricsSearchState.value.copy(
                query = query,
                loading = lyricsSearchJob?.isActive == true,
            )
            return
        }
        lyricsSearchJob?.cancel()
        searchedLyricsQuery = trimmed
        _lyricsSearchState.value = _lyricsSearchState.value.let { state ->
            state.copy(
                isOpen = true,
                query = query,
                loading = true,
                // Those the last query found stay until this one's first answer.
                providers = state.providers.ifEmpty(::emptyLyricsSearchProviders),
                errorMessage = null,
                searchFailed = false,
            )
        }
        lyricsSearchJob = scope.launch {
            val song = playbackState.value.currentTrack?.takeIf { it.lyricsQuery() == trimmed }
            var found = emptyList<LyricsSearchProviderUi>()
            var failed = false
            repository.searchLyrics(trimmed, song?.toLyricsRequest())
                .catch { failed = true }
                .collect { sections ->
                    found = sections.map { it.toUi() }
                    val state = _lyricsSearchState.value
                    // An edit since doesn't stop this search (a newer one cancels it): what it found shows.
                    if (state.isOpen) _lyricsSearchState.value = state.copy(providers = found, resultsQuery = trimmed)
                }
            val sourcesFailed = found.count { it.errorMessage != null }
            if (failed || sourcesFailed > 0) searchedLyricsQuery = null
            // Every source down is one failure, not the same line under each.
            val nothingAnswered = failed || (found.isNotEmpty() && sourcesFailed == found.size)
            val state = _lyricsSearchState.value
            val typing = lyricsTypingJob?.isActive == true
            _lyricsSearchState.value = when {
                nothingAnswered && !typing -> state.copy(
                    loading = false,
                    providers = emptyList(),
                    resultsQuery = null,
                    errorMessage = UiText.Res(R.string.np_msg_couldnt_search),
                    searchFailed = true,
                )
                else -> state.copy(loading = typing)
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
        scope.launch {
            val applied = repository.applyLyricsSearchResult(
                trackId = songId,
                providerName = candidate.providerName,
                songId = candidate.songId,
            )
            if (!stillPlaying(songId)) return@launch
            applied
                .onSuccess { result ->
                    _lyricsSearchState.value = LyricsSearchState()
                    applyLyricsResult(result.lyrics, result.providerName, result.providerSongId, userChosen = true)
                    onMessage(lyricsAppliedFrom(result.providerName))
                }
                .onFailure { error ->
                    val message = applyFailed(error)
                    _lyricsSearchState.value = _lyricsSearchState.value.copy(
                        applyingCandidateKey = null,
                        errorMessage = message,
                        searchFailed = false,
                    )
                    onMessage(message)
                }
            _lyricsActionInFlight.value = null
        }
    }

    /** Drops the user's pick for the playing song, back to the lyrics it gets on its own; kept if none are found. */
    fun restoreOriginalLyrics() {
        val song = playbackState.value.currentTrack ?: return
        if (_lyricsSearchState.value.applyingCandidateKey != null || _lyricsActionInFlight.value != null) return
        _lyricsSearchState.value = _lyricsSearchState.value.copy(
            applyingCandidateKey = LyricsSearchState.RESTORE_ORIGINAL_KEY,
            errorMessage = null,
        )
        _lyricsActionInFlight.value = LyricsAction.Search
        scope.launch {
            val request = song.toLyricsRequest()
            val restored = repository.restoreOriginalLyrics(
                trackId = request.trackId,
                title = request.title,
                artist = request.artist,
                durationMs = request.durationMs,
                album = request.album,
            )
            if (!stillPlaying(song.id)) return@launch
            restored
                .onSuccess { original ->
                    _lyricsSearchState.value = LyricsSearchState()
                    applyLyricsResult(
                        original.lyrics,
                        original.providerName,
                        original.providerSongId,
                        original.userChosen,
                    )
                    onMessage(UiText.Res(R.string.np_msg_lyrics_original_restored))
                }
                .onFailure { error ->
                    val message = applyFailed(error)
                    _lyricsSearchState.value = _lyricsSearchState.value.copy(
                        applyingCandidateKey = null,
                        errorMessage = message,
                        searchFailed = false,
                    )
                    onMessage(message)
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

    fun applyLyrics(rawLrc: String) {
        val songId = currentSongId.value ?: return
        if (_lyricsActionInFlight.value != null) return
        _lyricsActionInFlight.value = LyricsAction.Apply
        scope.launch {
            val applied = repository.applyLyrics(trackId = songId, rawLrc = rawLrc)
            if (!stillPlaying(songId)) return@launch
            applied
                .onSuccess { result ->
                    applyLyricsResult(result.lyrics, result.providerName, result.providerSongId, userChosen = true)
                    onMessage(UiText.Res(R.string.np_msg_lyrics_applied))
                }
                .onFailure { error ->
                    onMessage(applyFailed(error))
                }
            _lyricsActionInFlight.value = null
        }
    }

    fun translateLyrics() {
        val song = playbackState.value.currentTrack ?: return
        val currentLyrics = _lyrics.value
        if (currentLyrics.isEmpty() || _lyricsActionInFlight.value != null) return

        if (currentLyrics.any { !it.translation.isNullOrBlank() }) {
            _showLyricsTranslation.value = !_showLyricsTranslation.value
            return
        }

        _lyricsActionInFlight.value = LyricsAction.Translate
        scope.launch {
            val result = repository.translateLyrics(
                trackId = song.id,
                title = song.title,
                artist = song.artist,
                lines = currentLyrics.map { it.text },
                currentLyricsProviderName = currentLyricsProviderName,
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
                    onMessage(
                        UiText.Res(R.string.np_msg_already_language, listOf(result.targetLanguage)),
                    )
                YoinRepository.LyricsTranslationResult.ApiKeyMissing ->
                    onMessage(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                is YoinRepository.LyricsTranslationResult.Error ->
                    onMessage(result.chatGpt?.text() ?: UiText.Res(R.string.ai_failed, listOf(aiName())))
                YoinRepository.LyricsTranslationResult.NothingToTranslate ->
                    onMessage(UiText.Res(R.string.np_lyrics_none))
                is YoinRepository.LyricsTranslationResult.Success -> {
                    val baseLyrics = result.lyrics?.toUiLyrics() ?: currentLyrics
                    result.lyrics?.let { _lyricCredits.value = it.credits }
                    _lyrics.value = baseLyrics.mapIndexed { index, line ->
                        line.copy(translation = result.translations[index])
                    }
                    result.providerName?.let { providerName ->
                        currentLyricsProviderName = providerName
                    }
                    result.providerSongId?.let { providerSongId ->
                        _currentLyricsProviderSongId.value = providerSongId
                    }
                    _showLyricsTranslation.value = true
                    onMessage(UiText.Res(R.string.np_msg_lyrics_translated))
                }
            }
            _lyricsActionInFlight.value = null
        }
    }

    fun applyLyricsTranslationSwitchOffer() {
        val song = playbackState.value.currentTrack ?: return
        val offer = pendingLyricsTranslationSwitchOffer ?: return
        if (_lyricsActionInFlight.value != null) return
        _lyricsActionInFlight.value = LyricsAction.Translate
        scope.launch {
            repository.applyLyricsTranslationProviderSwitch(song.id, offer)
            if (!stillPlaying(song.id)) return@launch
            _lyrics.value = offer.lyrics.toUiLyrics().mapIndexed { index, line ->
                line.copy(translation = offer.translations[index])
            }
            _lyricCredits.value = offer.lyrics.credits
            currentLyricsProviderName = offer.providerName
            _currentLyricsProviderSongId.value = offer.providerSongId
            currentLyricsUserChosen = true
            _showLyricsTranslation.value = true
            pendingLyricsTranslationSwitchOffer = null
            _lyricsActionInFlight.value = null
            onMessage(lyricsTranslatedFrom(offer.providerName))
        }
    }

    private fun emptyLyricsSearchProviders(): List<LyricsSearchProviderUi> =
        repository.lyricsProviderNames().map { providerName ->
            LyricsSearchProviderUi(providerName = providerName)
        }

    private suspend fun loadLyrics(request: LyricsRequest, changedAt: Long) {
        // Callers reset _lyrics and set _lyricsLoading = true before suspending. Rethrow
        // CancellationException without clearing _lyricsLoading so track switches never flash
        // an empty lyrics state between collectLatest iterations.
        try {
            val result = lyricsLoader.load(request, askAi = true)
            val loadedLyrics = result.loaded
            log(
                "lyrics shown track=${request.trackId} fromCache=${result.fromCache} " +
                    "ms=${now() - changedAt} via=${result.source} found=${loadedLyrics != null}",
            )
            when (loadedLyrics) {
                null -> showNoLyrics()
                else -> showLoaded(loadedLyrics)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            showNoLyrics()
        }
    }

    /** Looks the shown song up again behind its lyrics, and swaps them only for different ones. */
    private suspend fun refreshLyrics(request: LyricsRequest) {
        val found = runSuspendCatching { lyricsLoader.load(request, askAi = true).loaded }.getOrNull() ?: return
        // The user moved on, picked lyrics, or is working with the ones on screen.
        if (_lyricsOwnerSongId.value != request.trackId.toString() ||
            currentLyricsUserChosen ||
            _lyricsActionInFlight.value != null
        ) {
            return
        }
        val same = found.providerName == currentLyricsProviderName &&
            found.lyrics.toUiLyrics() == _lyrics.value.map { it.copy(translation = null) }
        if (!same) showLoaded(found)
    }

    private fun showLoaded(loaded: YoinRepository.LoadedLyrics) =
        applyLyricsResult(loaded.lyrics, loaded.providerName, loaded.providerSongId, loaded.userChosen)

    private fun showNoLyrics() {
        _lyrics.value = emptyList()
        _lyricCredits.value = null
        _lyricsLoading.value = false
        _showLyricsTranslation.value = false
        currentLyricsProviderName = null
        _currentLyricsProviderSongId.value = null
        currentLyricsUserChosen = false
        pendingLyricsTranslationSwitchOffer = null
    }

    /** Guards async lyric actions so a late response never overwrites a newly started song. */
    private fun stillPlaying(songId: MediaId): Boolean =
        playbackState.value.currentTrack?.id == songId

    private fun applyLyricsResult(
        lyrics: SourceLyrics,
        providerName: String?,
        providerSongId: String?,
        userChosen: Boolean,
    ) {
        _lyrics.value = lyrics.toUiLyrics()
        _lyricCredits.value = lyrics.credits
        _lyricsLoading.value = false
        _showLyricsTranslation.value = false
        currentLyricsProviderName = providerName
        _currentLyricsProviderSongId.value = providerSongId
        currentLyricsUserChosen = userChosen
        pendingLyricsTranslationSwitchOffer = null
    }

    private fun applyFailed(error: Throwable): UiText = when (error) {
        is NoSuchElementException -> UiText.Res(R.string.np_lyrics_none_found)
        else -> UiText.Res(R.string.np_msg_couldnt_apply)
    }

    private fun aiName(): UiText = aiProviderNameText(repository.activeAiProvider())
}

/** What the prefetch plan depends on: the playing song and the queue ahead of it. */
private data class UpcomingLyricsPlan(
    val currentId: MediaId?,
    val nextId: MediaId?,
    val candidates: List<Track>,
)

private fun CachedLyrics.toUpNextLyrics(songId: String): UpNextLyrics = UpNextLyrics(
    songId = songId,
    title = title,
    artist = artist,
    lines = loaded.lyrics.toUiLyrics(),
    credits = loaded.lyrics.credits,
    providerName = loaded.providerName,
    providerSongId = loaded.providerSongId,
)

private fun lyricsDebugLog(message: String) {
    if (BuildConfig.DEBUG) Log.d("YoinLyrics", message)
}
