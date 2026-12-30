package com.gpo.yoin.ui.detail

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookLinked
import com.gpo.yoin.data.album.AlbumScrapbookQuery
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.album.AlbumScrapbookTrackKey
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.chatgpt.ChatGptProblem
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.aiProviderNameText
import com.gpo.yoin.ui.component.text
import com.gpo.yoin.ui.memories.ResolvedMemoryTitle
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates the album scrapbook (page 2): live scrapbook data observation with retry backoff,
 * UI model construction, AI about/ask/regenerate flows, timed lyrics caching, note undo state,
 * play-from-a-note seek handoff, and memory title rename/restore.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AlbumScrapbookCoordinator(
    private val scope: CoroutineScope,
    private val albumId: String,
    private val repository: YoinRepository,
    private val scrapbookSource: AlbumScrapbookSource,
    private val playback: AlbumScrapbookPlayback?,
    private val clock: () -> Long,
    private val memoryTitleStore: AlbumMemoryTitleStore?,
    private val memoryTitles: (MediaId) -> Flow<ScrapTitle?>,
    private val currentAlbum: () -> Album?,
    private val currentSongs: () -> List<Track>,
    private val onLinkAlbum: (String) -> Unit,
    private val onDismissLinkHint: (String) -> Unit,
    private val scrapbookDataState: MutableStateFlow<AlbumScrapbookData?> = MutableStateFlow(null),
) {

    private data class ScrapAboutKeys(val title: String, val artist: String, val album: String)

    /**
     * Latest scrapbook snapshot; null until the album loads and Room answers once (or a read
     * fails, in which case it falls back to [AlbumScrapbookData.Empty] so page 2 never stalls).
     */
    val scrapbookData: StateFlow<AlbumScrapbookData?> = scrapbookDataState.asStateFlow()

    /** AI work currently in flight from page 2. */
    private val scrapGemini = MutableStateFlow(ScrapGemini())

    /** Timed lyrics per song, cached in memory for the lifetime of the screen. Main thread. */
    private val scrapLyricsCache = HashMap<String, ScrapLyrics>()

    private val scrapEvents = MutableSharedFlow<ScrapEvent>(extraBufferCapacity = 4)

    /** Notes deleted from page 2, retained for undo ([ScrapEdit.RestoreNote] / [ScrapEdit.RestoreAlbumNote]). */
    private val deletedScrapNotes = HashMap<String, Deferred<SongNote?>>()
    private val deletedAlbumNotes = HashMap<String, Deferred<AlbumNote?>>()

    /** Tracks whether this visit has already requested the album's canonical About summary. */
    private var albumAboutEnsured = false

    private var observeJob: Job? = null
    private var seekJob: Job? = null

    /** Auxiliary feeds read by the scrapbook track sheet: timed lyrics, AI work state, and events. */
    val scrapFeeds = ScrapSheetFeeds(
        lyrics = ::scrapLyrics,
        gemini = scrapGemini.asStateFlow(),
        events = scrapEvents.asSharedFlow(),
    )

    /**
     * Builds the page-2 scrapbook [StateFlow], combining [uiState], live scrapbook data, memory
     * title, AI status, and album link hints/names. Pure rebuilds with equal output are dropped.
     */
    fun observeUiState(
        uiState: StateFlow<AlbumDetailUiState>,
        linkHint: Flow<AlbumLinkHint?>,
        linkedCopies: StateFlow<List<ScrapPiece.LinkedCopy>>,
    ): StateFlow<AlbumScrapbookUiState> = combine(
        uiState.filterIsInstance<AlbumDetailUiState.Content>(),
        scrapbookDataState.filterNotNull(),
        (MediaId.parseOrNull(albumId)?.let(memoryTitles) ?: flowOf(null)).onStart { emit(null) },
        scrapGemini.map { it.albumAbout }.distinctUntilChanged(),
        combine(linkHint.onStart { emit(null) }, linkedCopies) { hint, copies -> hint to copies },
    ) { content, data, title, aboutPending, (hint, copies) ->
        buildAlbumScrapbook(
            content,
            data,
            clock(),
            title = title,
            aboutPending = aboutPending,
            linkHint = hint,
            linkedCopies = copies.takeIf { data.linked.isNotEmpty() }.orEmpty(),
        )
    }
        .distinctUntilChanged()
        .map<AlbumScrapbook, AlbumScrapbookUiState> { book -> AlbumScrapbookUiState.Ready(book) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), AlbumScrapbookUiState.Loading)

    /**
     * Starts observing the live scrapbook Room flow for [album] and its linked copies, retrying
     * transient read errors with exponential backoff up to [AlbumDetailViewModel.SCRAPBOOK_MAX_RETRIES].
     */
    fun startObserving(
        album: Album,
        songs: List<Track>,
        linkedIds: Flow<List<MediaId>>,
        resolveLinked: suspend (Album, MediaId) -> AlbumScrapbookLinked,
        onLinkedCopies: (List<ScrapPiece.LinkedCopy>) -> Unit,
        onData: (AlbumScrapbookData) -> Unit,
    ) {
        val query = AlbumScrapbookQuery(
            albumId = album.id,
            albumName = album.name,
            tracks = songs.map { track ->
                AlbumScrapbookTrackKey(
                    id = track.id,
                    title = track.title.orEmpty(),
                    artist = track.artist.orEmpty(),
                )
            },
        )
        observeJob?.cancel()
        observeJob = scope.launch {
            linkedIds
                .mapLatest { ids -> ids.map { id -> resolveLinked(album, id) } }
                .onEach { linked ->
                    onLinkedCopies(
                        linked.mapNotNull { copy ->
                            copy.albumName.takeIf(String::isNotBlank)?.let { name ->
                                ScrapPiece.LinkedCopy(id = copy.albumId, name = name)
                            }
                        },
                    )
                }
                .flatMapLatest { linked -> scrapbookSource.observe(query.copy(linked = linked)) }
                .retryWhen { cause, attempt ->
                    if (scrapbookDataState.value == null) scrapbookDataState.value = AlbumScrapbookData.Empty
                    val retry = attempt < AlbumDetailViewModel.SCRAPBOOK_MAX_RETRIES
                    val next = if (retry) "retrying" else "giving up"
                    Log.w(TAG, "Album scrapbook read failed (attempt ${attempt + 1}); $next", cause)
                    if (retry) delay(AlbumDetailViewModel.scrapbookRetryDelayMs(attempt))
                    retry
                }
                .catch { }
                .collect { data ->
                    scrapbookDataState.value = data
                    onData(data)
                }
        }
    }

    /**
     * Play-from-a-note seek handoff: seeks immediately (and resumes if paused) and returns true
     * when [songId] is already current and prepared; otherwise waits up to
     * [AlbumDetailViewModel.SEEK_TIMEOUT_MS] for it to become ready and seeks once.
     */
    fun requestNoteSeek(songId: String, positionMs: Long): Boolean {
        val player = playback ?: return false
        seekJob?.cancel()
        val now = player.state.value
        if (now.currentTrack?.id?.toString() == songId && now.duration > 0L) {
            player.seekTo(positionMs)
            if (!now.isPlaying) player.resume()
            return true
        }
        seekJob = scope.launch {
            val ready = withTimeoutOrNull(AlbumDetailViewModel.SEEK_TIMEOUT_MS) {
                player.state.first { state -> state.currentTrack?.id?.toString() == songId && state.duration > 0L }
            }
            if (ready != null && positionMs > 0L) player.seekTo(positionMs)
        }
        return false
    }

    /** Renames the album's Memory title; a blank value restores Yoin's generated title. */
    fun renameMemoryTitle(title: String) {
        val store = memoryTitleStore ?: return
        val id = MediaId.parseOrNull(albumId) ?: return
        scope.launch { runSuspendCatching { store.setTitle(id, title) } }
    }

    /** Clears the user's custom Memory title so the generated title is shown again. */
    fun restoreMemoryTitle() {
        val store = memoryTitleStore ?: return
        val id = MediaId.parseOrNull(albumId) ?: return
        scope.launch { runSuspendCatching { store.clearTitle(id) } }
    }

    /** Applies a scrapbook mutation from page 2 or its track/album sheets. */
    fun editScrapbook(edit: ScrapEdit) {
        when (edit) {
            is ScrapEdit.Score -> {
                val id = MediaId.parseOrNull(edit.songId) ?: return
                val score = edit.score
                if (score == null) repository.clearRating(id) else repository.setRating(id, score)
            }
            is ScrapEdit.About -> launchScrapWrite { repository.editAboutEntry(edit.ref, edit.title, edit.answer) }
            is ScrapEdit.Ask -> askFromScrapbook(edit)
            is ScrapEdit.Write -> {
                val keys = scrapAboutKeys(edit.songId) ?: return
                launchScrapWrite {
                    repository.writeOwnAboutEntry(keys.title, keys.artist, keys.album, edit.heading, edit.text)
                }
            }
            is ScrapEdit.Regenerate -> regenerateFromScrapbook(edit)
            is ScrapEdit.Generate -> generateFromScrapbook(edit)
            is ScrapEdit.NoteText -> {
                val was = scope.async { scrapWrite { repository.editNoteById(edit.noteId, edit.text) } }
                if (edit.text.isBlank()) deletedScrapNotes[edit.noteId] = was
            }
            is ScrapEdit.NewNote -> {
                val track = currentSongs().firstOrNull { it.id.toString() == edit.songId } ?: return
                launchScrapWrite { repository.addNote(track, edit.text, edit.positionMs) }
            }
            is ScrapEdit.RestoreNote -> {
                val deleted = deletedScrapNotes.remove(edit.noteId) ?: return
                scope.launch {
                    val note = deleted.await() ?: return@launch
                    scrapWrite { repository.restoreNote(note) }
                }
            }
            is ScrapEdit.NewAlbumNote -> {
                val album = currentAlbum() ?: return
                launchScrapWrite { repository.addAlbumNote(album, edit.text) }
            }
            is ScrapEdit.AlbumNoteText -> {
                val was = scope.async { scrapWrite { repository.editAlbumNoteById(edit.noteId, edit.text) } }
                if (edit.text.isBlank()) deletedAlbumNotes[edit.noteId] = was
            }
            is ScrapEdit.ToggleChecklist -> launchScrapWrite {
                if (edit.album) {
                    repository.toggleAlbumNoteChecklist(edit.noteId, edit.lineIndex)
                } else {
                    repository.toggleNoteChecklist(edit.noteId, edit.lineIndex)
                }
            }
            ScrapEdit.EnsureAlbumAbout -> ensureAlbumAbout()
            ScrapEdit.RegenerateAlbumAbout -> regenerateAlbumAbout()
            is ScrapEdit.RestoreAlbumAbout -> launchScrapWrite { repository.restoreAlbumAbout(edit.rows) }
            is ScrapEdit.AskAlbum -> askAboutAlbum(edit.question)
            is ScrapEdit.RestoreAlbumNote -> {
                val deleted = deletedAlbumNotes.remove(edit.noteId) ?: return
                scope.launch {
                    val note = deleted.await() ?: return@launch
                    scrapWrite { repository.restoreAlbumNote(note) }
                }
            }
            is ScrapEdit.LinkAlbum -> onLinkAlbum(edit.albumId)
            is ScrapEdit.DismissLinkHint -> onDismissLinkHint(edit.albumId)
        }
    }

    private fun launchScrapWrite(block: suspend () -> Unit) {
        scope.launch { scrapWrite(block) }
    }

    /** Executes a scrapbook write; failures are logged and Room's live stream remains the source of truth. */
    private suspend fun <T> scrapWrite(block: suspend () -> T): T? =
        runSuspendCatching { block() }
            .onFailure { Log.w(TAG, "Couldn't save the scrapbook edit", it) }
            .getOrNull()

    /**
     * Resolves the keys an About entry for [songId] is filed under: the track's title and artist,
     * paired with this album's name so newly written entries appear on this scrapbook.
     */
    private fun scrapAboutKeys(songId: String): ScrapAboutKeys? {
        val track = currentSongs().firstOrNull { it.id.toString() == songId } ?: return null
        val album = currentAlbum()?.name?.takeIf(String::isNotBlank) ?: track.album.orEmpty()
        return ScrapAboutKeys(title = track.title.orEmpty(), artist = track.artist.orEmpty(), album = album)
    }

    private fun askFromScrapbook(edit: ScrapEdit.Ask) {
        val question = edit.question.trim()
        if (question.isEmpty()) return
        val keys = scrapAboutKeys(edit.songId) ?: return
        val asking = ScrapAsking(edit.songId, question)
        scrapGemini.update { it.copy(asking = it.asking + asking) }
        scope.launch {
            try {
                when (val result = repository.askAboutSong(keys.title, keys.artist, keys.album, question)) {
                    is YoinRepository.AskAboutResult.Success -> Unit
                    YoinRepository.AskAboutResult.ApiKeyMissing ->
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_key_missing, listOf(aiName()))))
                    is YoinRepository.AskAboutResult.Error -> {
                        Log.w(TAG, "Ask from the scrapbook failed: ${result.message}")
                        scrapEvents.tryEmit(ScrapEvent.Failed(aiFailedText(result.chatGpt)))
                    }
                }
            } finally {
                scrapGemini.update { it.copy(asking = it.asking - asking) }
            }
        }
    }

    private fun generateFromScrapbook(edit: ScrapEdit.Generate) {
        val songId = edit.songId
        if (songId in scrapGemini.value.generating) return
        val keys = scrapAboutKeys(songId) ?: return
        scrapGemini.update { it.copy(generating = it.generating + songId) }
        scope.launch {
            try {
                val result = repository.ensureCanonicalAbout(
                    title = keys.title,
                    artist = keys.artist,
                    album = keys.album,
                    retry = true,
                )
                when (result) {
                    is YoinRepository.AboutLoadResult.Success -> Unit
                    YoinRepository.AboutLoadResult.ApiKeyMissing ->
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_key_missing, listOf(aiName()))))
                    is YoinRepository.AboutLoadResult.Error -> {
                        Log.w(TAG, "Generate from the scrapbook failed: ${result.message}")
                        scrapEvents.tryEmit(ScrapEvent.Failed(aiFailedText(result.chatGpt)))
                    }
                }
            } finally {
                scrapGemini.update { it.copy(generating = it.generating - songId) }
            }
        }
    }

    private fun regenerateFromScrapbook(edit: ScrapEdit.Regenerate) {
        val ref = edit.ref
        if (ref in scrapGemini.value.regenerating) return
        scrapGemini.update { it.copy(regenerating = it.regenerating + ref) }
        scope.launch {
            try {
                val event = when (val result = repository.regenerateAboutEntry(ref)) {
                    is YoinRepository.AboutRegenerateResult.Success ->
                        ScrapEvent.Regenerated(ScrapEdit.About(ref, result.beforeTitle, result.beforeAnswer))
                    YoinRepository.AboutRegenerateResult.NothingNew ->
                        ScrapEvent.Failed(UiText.Res(R.string.ai_nothing_new, listOf(aiName())))
                    YoinRepository.AboutRegenerateResult.ApiKeyMissing ->
                        ScrapEvent.Failed(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                    is YoinRepository.AboutRegenerateResult.Error -> {
                        Log.w(TAG, "Regenerate from the scrapbook failed: ${result.message}")
                        ScrapEvent.Failed(aiFailedText(result.chatGpt))
                    }
                }
                scrapEvents.tryEmit(event)
            } finally {
                scrapGemini.update { it.copy(regenerating = it.regenerating - ref) }
            }
        }
    }

    private fun ensureAlbumAbout() {
        val album = currentAlbum() ?: return
        if (albumAboutEnsured || scrapGemini.value.albumAbout) return
        albumAboutEnsured = true
        if (scrapbookDataState.value?.albumAbout?.generated == true) return
        scope.launch {
            if (!repository.isAiReady(byItself = true)) return@launch
            scrapGemini.update { it.copy(albumAbout = true) }
            try {
                when (val result = repository.ensureAlbumAbout(album)) {
                    is YoinRepository.AboutLoadResult.Error -> Log.w(TAG, "Album About failed: ${result.message}")
                    else -> Unit
                }
            } finally {
                scrapGemini.update { it.copy(albumAbout = false) }
            }
        }
    }

    private fun regenerateAlbumAbout() {
        val album = currentAlbum() ?: return
        if (scrapGemini.value.albumAbout) return
        scrapGemini.update { it.copy(albumAbout = true) }
        scope.launch {
            try {
                val event = when (val result = repository.regenerateAlbumAbout(album)) {
                    is YoinRepository.AlbumAboutRegenerateResult.Success ->
                        ScrapEvent.Regenerated(ScrapEdit.RestoreAlbumAbout(result.before))
                    YoinRepository.AlbumAboutRegenerateResult.NothingNew ->
                        ScrapEvent.AlbumAboutFailed(UiText.Res(R.string.ai_nothing_new, listOf(aiName())))
                    YoinRepository.AlbumAboutRegenerateResult.ApiKeyMissing ->
                        ScrapEvent.AlbumAboutFailed(UiText.Res(R.string.ai_key_missing, listOf(aiName())))
                    is YoinRepository.AlbumAboutRegenerateResult.Error -> {
                        Log.w(TAG, "Album About regenerate failed: ${result.message}")
                        ScrapEvent.AlbumAboutFailed(aiFailedText(result.chatGpt))
                    }
                }
                scrapEvents.tryEmit(event)
            } finally {
                scrapGemini.update { it.copy(albumAbout = false) }
            }
        }
    }

    private fun askAboutAlbum(question: String) {
        val text = question.trim()
        val album = currentAlbum() ?: return
        if (text.isEmpty()) return
        scrapGemini.update { it.copy(albumAsking = it.albumAsking + text) }
        scope.launch {
            try {
                when (val result = repository.askAboutAlbum(album, text)) {
                    is YoinRepository.AskAboutResult.Success -> Unit
                    YoinRepository.AskAboutResult.ApiKeyMissing ->
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_key_missing, listOf(aiName()))))
                    is YoinRepository.AskAboutResult.Error -> {
                        Log.w(TAG, "Ask about the album failed: ${result.message}")
                        scrapEvents.tryEmit(ScrapEvent.Failed(aiFailedText(result.chatGpt)))
                    }
                }
            } finally {
                scrapGemini.update { it.copy(albumAsking = it.albumAsking - text) }
            }
        }
    }

    /** Loads [songId]'s timed lyrics for the Note tab: Loading, then lines (or None if missing/untimed). */
    private fun scrapLyrics(songId: String): Flow<ScrapLyrics> = flow {
        scrapLyricsCache[songId]?.let { cached ->
            emit(cached)
            return@flow
        }
        emit(ScrapLyrics.Loading)
        val track = currentSongs().firstOrNull { it.id.toString() == songId }
        if (track == null) {
            emit(ScrapLyrics.None)
            return@flow
        }
        val read = runSuspendCatching {
            ScrapLyrics.from(
                repository.getLyrics(track.id, track.title, track.artist, track.durationSec?.times(1_000L)),
            ).also { scrapLyricsCache[songId] = it }
        }
            .onFailure { Log.w(TAG, "Couldn't read lyrics for the scrapbook", it) }
            .getOrDefault(ScrapLyrics.None)
        emit(read)
    }

    private fun aiName(): UiText = aiProviderNameText(repository.activeAiProvider())

    private fun aiFailedText(problem: ChatGptProblem?): UiText =
        problem?.text() ?: UiText.Res(R.string.ai_failed, listOf(aiName()))

    private companion object {
        private const val TAG = "AlbumDetailVM"
    }
}

/** What page 2 needs from the player: its state and two commands (Memories' play-from-a-note contract). */
interface AlbumScrapbookPlayback {
    val state: StateFlow<PlaybackState>

    fun seekTo(positionMs: Long)

    fun resume()
}

/** Page 2's title from the shared resolver; none over the bare album name (the header already says it). */
internal fun ResolvedMemoryTitle.toScrapTitle(): ScrapTitle? =
    if (source == AlbumMemoryTitleSource.ALBUM) {
        null
    } else {
        ScrapTitle(
            text = text,
            edited = source == AlbumMemoryTitleSource.USER,
            canRestore = canRestoreGenerated,
            restoreLabel = restoreLabel,
            serif = isSerif,
            draftSeed = draftSeed,
        )
    }
