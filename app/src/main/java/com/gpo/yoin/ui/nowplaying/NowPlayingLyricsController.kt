package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.R
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.data.model.Lyrics as SourceLyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.aiProviderNameText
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Settle time before prefetching the next song's lyrics (skips cancel it). */
private const val UP_NEXT_PREFETCH_DELAY_MS = 4_000L

/** Maximum retries for a failed upcoming-song lyrics prefetch. */
private const val UP_NEXT_PREFETCH_RETRIES = 2

/** Base backoff interval between upcoming-song lyrics prefetch retries. */
private const val UP_NEXT_PREFETCH_RETRY_MS = 15_000L

/** Number of prefetched lyrics entries retained by song id. */
private const val PREFETCHED_LYRICS_KEPT = 3

/**
 * Coordinates Now Playing lyrics state: per-track lyrics loading, upcoming-track prefetch with
 * retry backoff, manual lyrics search/apply, translation, and provider-switch offers.
 */
internal class NowPlayingLyricsController(
    private val scope: CoroutineScope,
    private val playbackState: StateFlow<PlaybackState>,
    private val currentSongId: StateFlow<MediaId?>,
    private val repository: YoinRepository,
    private val onMessage: (UiText) -> Unit,
) {

    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())

    /** Credits extracted from the lyrics source, surfaced on the About page instead of inline. */
    private val _lyricCredits = MutableStateFlow<LyricCredits?>(null)
    private val _lyricsLoading = MutableStateFlow(false)

    /**
     * The song id that [_lyrics] currently describes, preventing a single-frame mismatch where the
     * new song id renders alongside the previous song's lyrics before the lyrics flow resets.
     */
    private val _lyricsOwnerSongId = MutableStateFlow<String?>(null)

    /**
     * Prefetched lyrics keyed by song id (timed or untimed). Kept separate from [_upNextSongId] so
     * a prefetched entry survives when the next-track pointer clears on the final track transition.
     */
    private val _prefetchedLyrics = MutableStateFlow<Map<String, UpNextLyrics>>(emptyMap())

    /** The next track id as resolved from [PlaybackState.resolvedNextTrack]. */
    private val _upNextSongId = MutableStateFlow<String?>(null)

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

    private var lyricsSearchJob: Job? = null

    val preloadFlow: Flow<LyricsPreloadState> = combine(
        _upNextSongId,
        _prefetchedLyrics,
        ::LyricsPreloadState,
    )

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

    /** Starts prefetching the resolved next song's lyrics after a settle delay. */
    fun startUpNextPrefetch() {
        scope.launch {
            playbackState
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
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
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

    /**
     * Resets lyrics state immediately on track change (applying any prefetched lyrics in place)
     * and suspends to load lyrics from the repository when no prefetch is available.
     */
    suspend fun onSongChanged(songId: MediaId?, track: Track?) {
        if (songId != null) {
            val prefetched = _prefetchedLyrics.value[songId.toString()]
            _lyrics.value = prefetched?.lines ?: emptyList()
            _lyricCredits.value = prefetched?.credits
            _lyricsLoading.value = prefetched == null
            _lyricsOwnerSongId.value = songId.toString()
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
        }
    }

    fun openLyricsSearch() {
        val song = playbackState.value.currentTrack ?: return
        val query = listOf(song.title.orEmpty(), song.artist.orEmpty())
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString(" ")
        if (query.isBlank()) {
            onMessage(UiText.Res(R.string.np_msg_need_title_artist))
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
        lyricsSearchJob = scope.launch {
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
        scope.launch {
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
                    onMessage(lyricsAppliedFrom(result.providerName))
                }
                .onFailure { error ->
                    _lyricsSearchState.value = _lyricsSearchState.value.copy(
                        applyingCandidateKey = null,
                        errorMessage = userMessage(error.message, R.string.np_msg_couldnt_apply),
                    )
                    onMessage(userMessage(error.message, R.string.np_msg_couldnt_apply))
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
                    applyLyricsResult(result.lyrics, result.providerName, result.providerSongId)
                    onMessage(UiText.Res(R.string.np_msg_lyrics_applied))
                }
                .onFailure { error ->
                    onMessage(userMessage(error.message, R.string.np_msg_couldnt_apply))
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
                    onMessage(
                        UiText.Res(R.string.np_msg_already_language, listOf(result.targetLanguage)),
                    )
                YoinRepository.LyricsTranslationResult.ApiKeyMissing ->
                    onMessage(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                is YoinRepository.LyricsTranslationResult.Error ->
                    onMessage(UiText.Raw(result.message))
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
            _currentLyricsProviderName.value = offer.providerName
            _currentLyricsProviderSongId.value = offer.providerSongId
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

    private suspend fun loadLyrics(
        songId: MediaId,
        title: String?,
        artist: String?,
        durationSec: Int?,
        album: String?,
    ) {
        // Callers reset _lyrics and set _lyricsLoading = true before suspending. Rethrow
        // CancellationException without clearing _lyricsLoading so track switches never flash
        // an empty lyrics state between collectLatest iterations.
        try {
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
        } catch (e: CancellationException) {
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

    /** Guards async lyric actions so a late response never overwrites a newly started song. */
    private fun stillPlaying(songId: MediaId): Boolean =
        playbackState.value.currentTrack?.id == songId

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

    private fun aiName(): UiText = aiProviderNameText(repository.activeAiProvider())
}
