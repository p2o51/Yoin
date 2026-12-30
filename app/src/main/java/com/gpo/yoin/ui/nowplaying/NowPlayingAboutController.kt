package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.aiProviderNameText
import com.gpo.yoin.ui.component.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates the Now Playing About page: lazy canonical fetch when the About page is visible,
 * live Room entry observation, Ask AI bar state transitions, and row regeneration with undo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NowPlayingAboutController(
    private val scope: CoroutineScope,
    private val playbackState: StateFlow<PlaybackState>,
    private val currentSongId: StateFlow<MediaId?>,
    private val detailPage: StateFlow<NowPlayingDetailPage>,
    private val repository: YoinRepository,
    private val onMessage: (UiText) -> Unit,
    /**
     * Settings › Smart assist › About and Ask › Auto-generate About (51, YOI-146; on by default). Off: About never
     * writes itself; a song with nothing cached offers [AboutUiState.OnRequest] and [retryFetchSongInfo] writes it.
     */
    private val autoGenerate: StateFlow<Boolean> = MutableStateFlow(true),
) {

    private val _askState = MutableStateFlow<AskBarState>(AskBarState.Idle)
    val askState: StateFlow<AskBarState> = _askState.asStateFlow()
    private var askRequestId = 0L

    private val _aboutRegenerating = MutableStateFlow<Set<AlbumScrapbookAboutRef>>(emptySet())
    val aboutRegenerating: StateFlow<Set<AlbumScrapbookAboutRef>> = _aboutRegenerating.asStateFlow()

    private val _aboutRegenerated = MutableSharedFlow<AboutRegenerated>(extraBufferCapacity = 4)
    val aboutRegenerated: SharedFlow<AboutRegenerated> = _aboutRegenerated.asSharedFlow()

    /** UI-only loading/error overlays layered over Room's ground-truth About entries flow. */
    private val _aboutLoading = MutableStateFlow(false)
    private val _aboutError = MutableStateFlow<AboutUiState?>(null)

    /** In-flight guard deduplicating concurrent compact + fullscreen pager opens in the same frame. */
    private var canonicalFetchJob: Job? = null

    /**
     * Live About entries keyed by title + artist + album so the same song played across providers
     * shares cached entries.
     */
    private val aboutEntriesFlow = playbackState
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
        autoGenerate,
    ) { entries, loading, error, auto ->
        when {
            error != null -> error
            entries.isNotEmpty() -> AboutUiState.Ready(entries)
            loading -> AboutUiState.Loading
            !auto -> AboutUiState.OnRequest
            else -> AboutUiState.Idle
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), AboutUiState.Idle)

    /** The two-column player's resting slot shows the song's About (its facts, or the page itself). */
    private val aboutAtRest = MutableStateFlow(false)

    fun setAboutShownAtRest(shown: Boolean) {
        aboutAtRest.value = shown
    }

    /**
     * Triggers lazy canonical fetching whenever About is visible — the About page, or the two-column
     * player's resting slot that shows its facts (YOI-146: without it that slot never had any) — including
     * across track changes, and cancels stale fetches from the previous song.
     */
    fun startObservingPage() {
        scope.launch {
            var aboutSongId: MediaId? = null
            combine(currentSongId, detailPage, aboutAtRest, autoGenerate) { songId, page, atRest, auto ->
                Triple(songId, if (atRest) NowPlayingDetailPage.About else page, auto)
            }
                .distinctUntilChanged()
                .collect { (songId, page, auto) ->
                    if (songId != aboutSongId) {
                        if (aboutSongId != null) {
                            canonicalFetchJob?.cancel()
                            canonicalFetchJob = null
                            _aboutLoading.value = false
                        }
                        aboutSongId = songId
                    }
                    if (songId != null && page == NowPlayingDetailPage.About && auto) onAboutOpened()
                }
        }
    }

    /** Clears transient error and Ask-bar state synchronously when the playing track changes. */
    fun resetTransientState() {
        _aboutError.value = null
        _askState.value = AskBarState.Idle
    }

    /**
     * Loads canonical About entries lazily when the About page is shown, unless already in flight or About is
     * set not to write itself ([autoGenerate] off).
     */
    fun onAboutOpened() {
        if (!autoGenerate.value) return
        if (canonicalFetchJob?.isActive == true) return
        canonicalFetchJob = scope.launch { fetchCanonicalAbout(retry = false) }
    }

    /**
     * Cancels any pending passive fetch and requests a fresh canonical About generation: Retry, and the generate
     * button About offers when it doesn't write itself ([AboutUiState.OnRequest]).
     */
    fun retryFetchSongInfo() {
        canonicalFetchJob?.cancel()
        canonicalFetchJob = scope.launch { fetchCanonicalAbout(retry = true) }
    }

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

    fun onAskBarCollapseRequested() {
        if (_askState.value is AskBarState.Focused) {
            _askState.value = AskBarState.Idle
        }
    }

    /**
     * Submits a free-form Ask question for the current song and manages transient [AskBarState]. [context]
     * is what the listener attached with @ (lyrics, notes); it goes with this question only.
     */
    fun askQuestion(question: String, context: AskContext = AskContext.None) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val song = playbackState.value.currentTrack ?: return

        val requestId = ++askRequestId
        _askState.value = AskBarState.Loading(title = trimmed, requestId = requestId)
        scope.launch {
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
        scope.launch {
            val result = repository.askAboutSong(
                title = song.title.orEmpty(),
                artist = song.artist.orEmpty(),
                album = song.album.orEmpty(),
                question = trimmed,
                context = context,
            )
            _askState.value = when (result) {
                is YoinRepository.AskAboutResult.Success -> AskBarState.Idle
                YoinRepository.AskAboutResult.ApiKeyMissing ->
                    AskBarState.Error(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                is YoinRepository.AskAboutResult.Error ->
                    AskBarState.Error(result.chatGpt?.text() ?: UiText.Raw(result.message))
            }
        }
    }

    /** Regenerates a non-user-authored About entry and emits the previous content for undo. */
    fun regenerateAbout(entry: SongAboutEntry) {
        if (entry.kind == SongAboutEntry.KIND_OWN) return
        val ref = entry.aboutRef()
        if (ref in _aboutRegenerating.value) return
        _aboutRegenerating.update { it + ref }
        scope.launch {
            try {
                when (val result = repository.regenerateAboutEntry(ref)) {
                    is YoinRepository.AboutRegenerateResult.Success -> _aboutRegenerated.tryEmit(
                        AboutRegenerated(ref, result.beforeTitle, result.beforeAnswer),
                    )
                    YoinRepository.AboutRegenerateResult.NothingNew ->
                        onMessage(UiText.Res(R.string.ai_nothing_new, listOf(aiName())))
                    YoinRepository.AboutRegenerateResult.ApiKeyMissing ->
                        onMessage(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                    is YoinRepository.AboutRegenerateResult.Error ->
                        onMessage(result.chatGpt?.text() ?: UiText.Res(R.string.ai_failed, listOf(aiName())))
                }
            } finally {
                _aboutRegenerating.update { it - ref }
            }
        }
    }

    /** Restores an About entry to the content captured before [regenerateAbout]. */
    fun undoAboutRegenerate(done: AboutRegenerated) {
        scope.launch {
            repository.editAboutEntry(done.ref, done.beforeTitle, done.beforeAnswer)
        }
    }

    private suspend fun fetchCanonicalAbout(retry: Boolean) {
        val song = playbackState.value.currentTrack ?: return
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
                    _aboutError.value = AboutUiState.Error(result.message, result.chatGpt)
                }
            }
        } finally {
            _aboutLoading.value = false
        }
    }

    private fun aiName(): UiText = aiProviderNameText(repository.activeAiProvider())
}

/** An About row regenerated by AI; [beforeTitle] and [beforeAnswer] restore the prior text on undo. */
data class AboutRegenerated(
    val ref: AlbumScrapbookAboutRef,
    val beforeTitle: String?,
    val beforeAnswer: String,
)
