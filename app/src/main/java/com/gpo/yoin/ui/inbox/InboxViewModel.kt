package com.gpo.yoin.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDedupe
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxKnownMatch
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.inboxSongDraft
import com.gpo.yoin.data.inbox.resolveRecognized
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.RecognitionState
import com.gpo.yoin.data.recognition.RecognizeLog
import com.gpo.yoin.data.recognition.RecognizedTrack
import com.gpo.yoin.data.recognition.SongRecognition
import com.gpo.yoin.data.recognition.SongRecognizer
import com.gpo.yoin.data.remote.musicbrainz.BarcodeRelease
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Inbox page and its "+" sheet: the list (the store's rows, each with its per-account lines), 加入资料库 and
 * searching an account again, and the sheet's search (the account in use's own search) and barcode lookup.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class InboxViewModel internal constructor(
    private val coordinator: InboxCoordinator,
    profiles: Flow<List<Profile>>,
    private val activeProfileId: StateFlow<String?>,
    private val activeSource: StateFlow<MusicSource?>,
    private val barcodeLookup: suspend (String) -> BarcodeRelease?,
    private val notices: AppNotices,
    private val archiveNoteSeen: () -> Boolean = { true },
    private val markArchiveNoteSeen: () -> Unit = {},
    /** Opens a shared entry's link in Yoin (Open in Yoin's routing, no card). */
    private val openLink: (String) -> Unit = {},
    /** Reads the shared links not read yet ([com.gpo.yoin.data.inbox.ShareToInbox.enrichPending]). */
    private val readPendingLinks: () -> Unit = {},
    /** 听歌识曲, or null in a build without a recognizer (no ShazamKit AAR): never offered then. */
    private val recognition: SongRecognition? = null,
    private val matcher: InboxMatcher = InboxMatcher(),
) : ViewModel() {

    internal constructor(container: AppContainer) : this(
        coordinator = container.inboxCoordinator,
        profiles = container.profileManager.profiles,
        activeProfileId = container.profileManager.activeProfileId,
        activeSource = container.profileManager.activeSource,
        barcodeLookup = container.inboxBarcodes::release,
        notices = container.appNotices,
        archiveNoteSeen = container.inboxEntitlement::archiveNoteSeen,
        markArchiveNoteSeen = container.inboxEntitlement::markArchiveNoteSeen,
        openLink = container.openInCoordinator::openUrl,
        readPendingLinks = { container.shareToInbox.enrichPending() },
        recognition = container.songRecognition,
    )

    private val archiveNote = MutableStateFlow(false)

    private val listedKeys = MutableStateFlow<Set<String>>(emptySet())

    private val listed: Flow<InboxUiState> = combine(
        coordinator.items,
        profiles,
        activeProfileId,
        coordinator.searching,
        activeSource,
    ) { items, accounts, active, searching, source ->
        listedKeys.value = items.mapTo(HashSet()) { InboxDedupe.key(it.entry.kind, it.entry.title, it.entry.artist) }
        // Accounts an entry has no answer from yet (one added since, a search cut short) are looked for now.
        if (items.any { item -> item.entry.matchable && accounts.any { it.id !in item.matches } }) {
            coordinator.matchMissing(items)
        }
        // Links shared in while they couldn't be read (offline): read now, at most once a minute each.
        if (items.any { it.entry.pending }) readPendingLinks()
        InboxUiState(
            rows = inboxRows(items, accounts, active, searching) { coverUrl(it, active, source) },
            loaded = true,
        )
    }

    val state: StateFlow<InboxUiState> = combine(
        listed,
        coordinator.repository.archived,
        coordinator.repository.limits,
        archiveNote,
        activeSource,
    ) { list, archived, limit, note, source ->
        val active = activeProfileId.value
        list.copy(
            limit = limit,
            archived = archived.map { archivedRow(it, coverUrl(it, active, source)) },
            archiveNote = note,
        )
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    private val _sheet = MutableStateFlow(InboxSheetState())
    val sheet: StateFlow<InboxSheetState> = combine(_sheet, listedKeys) { sheet, keys ->
        sheet.copy(
            hits = sheet.hits.map { it.copy(inInbox = it.draftKey() in keys) },
            barcode = (sheet.barcode as? InboxBarcodeState.Found)
                ?.let { it.copy(hit = it.hit.copy(inInbox = it.hit.draftKey() in keys)) }
                ?: sheet.barcode,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, InboxSheetState())

    private var searchJob: Job? = null
    private var barcodeJob: Job? = null
    private var recognizeJob: Job? = null
    private var recognizer: SongRecognizer? = null
    private var availabilityJob: Job? = null

    // ── The list ────────────────────────────────────────────────────────────────────────────────────

    /** 加入资料库 in [profileId] (the account in use when null); a failure brings the entry back and says so. */
    fun addToLibrary(id: String, profileId: String? = null) {
        viewModelScope.launch {
            coordinator.addToLibrary(id, profileId).onFailure {
                notices.post(AppNotice(UiText.Res(R.string.inbox_add_failed)))
            }
        }
    }

    /**
     * Opens a shared entry from its link: on its service's account in use, else searched there. An artist put in
     * from Yoin's menus with no link (a Navidrome artist) opens as Yoin's own artist page ([artistPages]) — in the
     * account it came from; with another account in use a notice says so.
     */
    fun open(id: String) {
        viewModelScope.launch {
            val entry = coordinator.repository.entry(id) ?: return@launch
            entry.linkUrl?.let {
                openLink(it)
                return@launch
            }
            val artist = ownArtistId(entry) ?: return@launch
            // The account it was added from holds its match; another account in use can't open that id.
            val found = coordinator.repository.matches(id).filterValues { it.state is InboxMatch.State.Found }
            val here = found[activeProfileId.value]
            when {
                here != null -> _artistPages.tryEmit(MediaId(here.provider, (here.state as InboxMatch.State.Found).mediaId).toString())
                found.isNotEmpty() -> notices.post(AppNotice(UiText.Res(R.string.inbox_artist_other_account)))
                else -> _artistPages.tryEmit(artist)
            }
        }
    }

    /** Artist pages to open in Yoin (Library's navigation takes them). */
    val artistPages: SharedFlow<String> get() = _artistPages
    private val _artistPages = MutableSharedFlow<String>(extraBufferCapacity = 1)

    fun research(id: String, profileId: String) {
        coordinator.research(id, profileId)
    }

    /**
     * Archives [id] (a pull to the end, or the opened row's 归档): kept under 已归档 on the unlimited Inbox, gone
     * on the free one. A snackbar offers Undo either way; the free Inbox's first archive also shows the one-time
     * note that archived items aren't kept there.
     */
    fun archive(id: String) {
        viewModelScope.launch {
            val result = coordinator.archive(id) ?: return@launch
            if (!result.kept && !archiveNoteSeen()) archiveNote.value = true
            notices.post(
                AppNotice(
                    message = UiText.Res(R.string.inbox_archived),
                    action = AppNotice.Action(UiText.Res(R.string.inbox_card_undo)) {
                        viewModelScope.launch { coordinator.undoArchive(result) }
                    },
                ),
            )
        }
    }

    /** The note read: it doesn't come back. */
    fun dismissArchiveNote() {
        markArchiveNoteSeen()
        archiveNote.value = false
    }

    /** An archived entry back on top of the list. */
    fun unarchive(id: String) {
        viewModelScope.launch { coordinator.unarchive(id) }
    }

    // ── The "+" sheet ───────────────────────────────────────────────────────────────────────────────

    fun openSheet(mode: InboxSheetMode = InboxSheetMode.Pick) {
        val canRecognize = _sheet.value.canRecognize
        _sheet.value = InboxSheetState(open = true, mode = mode, canRecognize = canRecognize)
        checkRecognition()
    }

    /** The sheet goes (its back, a tap above it, a drag, or a landing done): any listen stops with it. */
    fun closeSheet() {
        searchJob?.cancel()
        barcodeJob?.cancel()
        stopListening()
        // Dismissed mid-flight: the row shows its cover at once rather than waiting for a flight that won't come.
        _landing.update { if (it != null && !it.landed) it.copy(landed = true) else it }
        _sheet.update { it.copy(open = false, recognize = InboxRecognizeState.Idle, quietHint = false) }
    }

    fun showMode(mode: InboxSheetMode) = _sheet.update { it.copy(mode = mode) }

    fun search(query: String) {
        _sheet.update { it.copy(mode = InboxSheetMode.Search, query = query, searching = query.isNotBlank()) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _sheet.update { it.copy(hits = emptyList(), archivedHits = emptyList(), searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            val source = activeSource.value
            val profileId = activeProfileId.value
            val archivedHits = coordinator.repository.searchArchived(query).map { archivedHit(it, profileId, source) }
            _sheet.update { if (it.query == query) it.copy(archivedHits = archivedHits) else it }
            val hits = try {
                source?.library()?.search(query.trim())?.let { results ->
                    val albums = results.albums.take(MAX_ALBUMS).map { albumHit(it, source, profileId) }
                    val songs = results.tracks.take(MAX_SONGS).map { songHit(it, source, profileId) }
                    albums.take(LEADING_ALBUMS) + songs + albums.drop(LEADING_ALBUMS)
                }.orEmpty()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                emptyList()
            }
            _sheet.update { if (it.query == query) it.copy(hits = hits, searching = false) else it }
        }
    }

    /** Adds a search or barcode result (the sheet stays, the result reading 已在收件箱); an archived one comes back. */
    fun add(hit: InboxHitUi) {
        viewModelScope.launch {
            val archived = hit.archivedId
            if (archived != null) {
                coordinator.unarchive(archived)
                _sheet.update { sheet -> sheet.copy(archivedHits = sheet.archivedHits.filterNot { it.archivedId == archived }) }
            } else {
                coordinator.add(hit.draft)
            }
        }
    }

    /** A barcode read off an album: its release, as an album to add. */
    fun onBarcode(code: String) {
        barcodeJob?.cancel()
        _sheet.update { it.copy(mode = InboxSheetMode.Barcode, barcode = InboxBarcodeState.Looking(code)) }
        barcodeJob = viewModelScope.launch {
            val release = try {
                barcodeLookup(code)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
            val next = if (release == null) {
                InboxBarcodeState.None(code)
            } else {
                InboxBarcodeState.Found(code, barcodeHit(code, release))
            }
            _sheet.update { it.copy(barcode = next) }
        }
    }

    // ── 听歌识曲 ─────────────────────────────────────────────────────────────────────────────────────

    /** Whether recognition can be offered: asked each time the sheet opens until it can (a token fetched). */
    private fun checkRecognition() {
        val recognition = recognition ?: return
        if (_sheet.value.canRecognize || availabilityJob?.isActive == true) return
        availabilityJob = viewModelScope.launch {
            val available = recognition.isAvailable()
            _sheet.update { it.copy(canRecognize = available) }
        }
    }

    /**
     * 识别歌曲 tapped: listens at once with the microphone allowed ([micGranted]); without it, first says why
     * (the rationale, whose 继续 asks Android: [onMicPermission]).
     */
    fun identify(micGranted: Boolean) {
        if (recognition == null || !_sheet.value.canRecognize) return
        _sheet.update { it.copy(mode = InboxSheetMode.Recognize) }
        if (micGranted) {
            listen()
        } else {
            stopListening()
            _sheet.update { it.copy(recognize = InboxRecognizeState.Rationale) }
        }
    }

    /** Android's answer: listens when allowed; else says so ([canAskAgain] false: only Settings can change it). */
    fun onMicPermission(granted: Boolean, canAskAgain: Boolean) {
        if (_sheet.value.mode != InboxSheetMode.Recognize) return
        if (granted) {
            listen()
        } else {
            _sheet.update { it.copy(recognize = InboxRecognizeState.Denied(permanent = !canAskAgain)) }
        }
    }

    /** 暂不 on the rationale (or a dismissal while it shows): the sheet goes back to its ways in. */
    fun cancelRecognition() {
        stopListening()
        _sheet.update { it.copy(mode = InboxSheetMode.Pick, recognize = InboxRecognizeState.Idle) }
    }

    /** The microphone's level while listening (null: the recognizer can't tell; the mark breathes on its own). */
    val recognizeLevel: StateFlow<Float?> get() = _recognizeLevel
    private val _recognizeLevel = MutableStateFlow<Float?>(null)

    /** The moments 听歌识曲 marks with haptics (the sheet plays them; tests read them). */
    val recognizeEvents: SharedFlow<InboxRecognizeEvent> get() = _recognizeEvents
    private val _recognizeEvents = MutableSharedFlow<InboxRecognizeEvent>(extraBufferCapacity = 8)

    /** A recognized song on its way into the list after 加入收件箱 (the list hides its row's cover until it lands). */
    val landing: StateFlow<InboxLanding?> get() = _landing
    private val _landing = MutableStateFlow<InboxLanding?>(null)

    private fun stopListening() {
        recognizer?.cancel()
        recognizer = null
        recognizeJob?.cancel()
        recognizeJob = null
        _recognizeLevel.value = null
        if (_sheet.value.quietHint) _sheet.update { it.copy(quietHint = false) }
    }

    private fun listen() {
        val recognition = recognition ?: return
        stopListening()
        val listener = recognition.recognizer()
        recognizer = listener
        _sheet.update { it.copy(recognize = InboxRecognizeState.Listening, quietHint = false) }
        _recognizeEvents.tryEmit(InboxRecognizeEvent.ListeningStarted)
        recognizeJob = viewModelScope.launch {
            val levels = launch { followLevel(listener) }
            listener.start().collect { state ->
                when (state) {
                    RecognitionState.Listening -> showRecognize(InboxRecognizeState.Listening)
                    RecognitionState.Matching -> showRecognize(InboxRecognizeState.Matching)
                    is RecognitionState.Match -> {
                        levels.cancel()
                        showRecognize(InboxRecognizeState.Matching)
                        // Nothing is added yet: the song waits on the sheet for 加入收件箱 (or 重试).
                        showRecognize(InboxRecognizeState.Found(resolveRecognized(state.track)))
                        _recognizeEvents.tryEmit(InboxRecognizeEvent.Found)
                    }
                    RecognitionState.NoMatch -> {
                        showRecognize(InboxRecognizeState.NoMatch)
                        _recognizeEvents.tryEmit(InboxRecognizeEvent.NoMatch)
                    }
                    is RecognitionState.Error -> showRecognize(
                        if (state.reason == RecognitionError.PermissionMissing) {
                            // The microphone went away (revoked meanwhile): nothing was recorded.
                            InboxRecognizeState.Denied(permanent = false)
                        } else {
                            InboxRecognizeState.Failed(state.reason)
                        },
                    )
                }
            }
            levels.cancel()
            _recognizeLevel.value = null
            if (_sheet.value.quietHint) _sheet.update { it.copy(quietHint = false) }
            if (recognizer === listener) recognizer = null
        }
    }

    /**
     * The level, for the mark, and the 听不太清 hint: shown once the level has stayed near silence for
     * [QUIET_HINT_MS], gone again as soon as it rises. A recognizer that can't tell its level never shows it.
     */
    private suspend fun followLevel(listener: SongRecognizer): Unit = coroutineScope {
        var quietTimer: Job? = null
        listener.levels().collect { level ->
            _recognizeLevel.value = level
            when {
                level == null -> Unit
                level < QUIET_LEVEL -> if (quietTimer == null) {
                    quietTimer = launch {
                        delay(QUIET_HINT_MS)
                        _sheet.update { it.copy(quietHint = true) }
                    }
                }
                level >= QUIET_CLEAR_LEVEL -> {
                    quietTimer?.cancel()
                    quietTimer = null
                    if (_sheet.value.quietHint) _sheet.update { it.copy(quietHint = false) }
                }
            }
        }
    }

    private fun showRecognize(state: InboxRecognizeState) = _sheet.update {
        it.copy(recognize = state, quietHint = it.quietHint && state == InboxRecognizeState.Listening)
    }

    /**
     * 加入收件箱 on a found song: added exactly as a search hit goes in (its per-account matches searched in the
     * background), then the sheet flies it into the list ([landing]) and closes once it's there ([onLandingFlown]).
     */
    fun addRecognized() {
        val found = _sheet.value.recognize as? InboxRecognizeState.Found ?: return
        _sheet.update { it.copy(recognize = InboxRecognizeState.Adding(found.hit)) }
        viewModelScope.launch {
            val result = coordinator.add(found.hit.draft)
            _landing.value = InboxLanding(entryId = result.entryId, hit = found.hit)
        }
    }

    /** The found song has flown into its row (or, with reduced motion, simply appeared): the sheet closes. */
    fun onLandingFlown() {
        if (_landing.value?.landed == true) return
        _landing.update { it?.copy(landed = true) }
        _recognizeEvents.tryEmit(InboxRecognizeEvent.Landed)
        closeSheet()
    }

    /** The landed row has shown its words: the list is itself again. */
    fun onLandingShown() {
        _landing.value = null
    }

    /**
     * A recognized song resolved to the account in use (ISRC, then title + artist) and shown as a search hit
     * would be; nothing is added.
     */
    private suspend fun resolveRecognized(track: RecognizedTrack): InboxHitUi {
        val source = activeSource.value
        val profileId = activeProfileId.value
        val resolved = matcher.resolveRecognized(track, source, profileId)
        val hit = resolved.track?.let { found -> source?.let { songHit(found, it, profileId).copy(draft = resolved.draft) } }
            ?: InboxHitUi(
                key = "recognized:${resolved.draft.title}|${resolved.draft.artist}",
                kind = InboxKind.Song,
                title = resolved.draft.title,
                line = listOfNotNull(resolved.draft.artist, resolved.draft.album).filter(String::isNotBlank).joinToString(" · "),
                coverUrl = resolved.draft.artworkUrl,
                inInbox = false,
                draft = resolved.draft,
            )
        // The account's track without a cover of its own takes the recognizer's (ShazamKit's artwork URL).
        val withCover = hit.copy(coverUrl = hit.coverUrl ?: resolved.draft.artworkUrl ?: track.artworkUrl)
        RecognizeLog.d { "showing \"${withCover.title}\" (${withCover.line}); cover=${withCover.coverUrl ?: "none: the designed fallback"}" }
        return withCover
    }

    // ── Hits ────────────────────────────────────────────────────────────────────────────────────────

    private fun songHit(track: Track, source: MusicSource, profileId: String?): InboxHitUi {
        val draft = inboxSongDraft(track, profileId, InboxOrigin.Searched)
        return InboxHitUi(
            key = "song:${track.id}",
            kind = InboxKind.Song,
            title = draft.title,
            line = listOfNotNull(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "),
            coverUrl = track.coverArt?.let { source.resolveCoverUrl(it, COVER_PX) },
            inInbox = false,
            draft = draft,
        )
    }

    private fun albumHit(album: Album, source: MusicSource, profileId: String?): InboxHitUi {
        val draft = InboxDraft(
            kind = InboxKind.Album,
            title = album.name,
            artist = album.artist.orEmpty(),
            artworkUrl = (album.coverArt as? CoverRef.Url)?.url,
            coverKey = (album.coverArt as? CoverRef.SourceRelative)?.let(CoverRef::toStorageKey),
            coverProfileId = profileId,
            origin = InboxOrigin.Searched,
            originProvider = album.id.provider,
            originId = album.id.rawId,
            known = profileId?.let {
                InboxKnownMatch(
                    it,
                    InboxMatch(
                        provider = album.id.provider,
                        state = InboxMatch.State.Found(
                            mediaId = album.id.rawId,
                            title = album.name,
                            detail = album.artist,
                            year = album.year,
                            trackCount = album.songCount,
                            inLibrary = album.isStarred,
                        ),
                    ),
                )
            },
        )
        return InboxHitUi(
            key = "album:${album.id}",
            kind = InboxKind.Album,
            title = album.name,
            line = listOfNotNull(album.artist, album.year?.toString()).filter(String::isNotBlank).joinToString(" · "),
            coverUrl = album.coverArt?.let { source.resolveCoverUrl(it, COVER_PX) },
            inInbox = false,
            draft = draft,
        )
    }

    private fun archivedHit(entry: InboxEntry, active: String?, source: MusicSource?): InboxHitUi = InboxHitUi(
        archivedId = entry.id,
        key = "archived:${entry.id}",
        kind = entry.kind,
        title = entry.title,
        line = listOfNotNull(entry.artist, entry.album).filter(String::isNotBlank).joinToString(" · "),
        coverUrl = coverUrl(entry, active, source),
        inInbox = false,
        draft = InboxDraft(entry.kind, entry.title, entry.artist, origin = entry.origin),
    )

    private fun barcodeHit(code: String, release: BarcodeRelease): InboxHitUi {
        val draft = InboxDraft(
            kind = InboxKind.Album,
            title = release.title,
            artist = release.artist,
            artworkUrl = release.coverUrl,
            upc = code,
            origin = InboxOrigin.Scanned,
        )
        return InboxHitUi(
            key = "barcode:$code",
            kind = InboxKind.Album,
            title = release.title,
            line = listOfNotNull(release.artist, release.year?.toString()).filter(String::isNotBlank).joinToString(" · "),
            coverUrl = release.coverUrl,
            inInbox = false,
            draft = draft,
        )
    }

    private fun InboxHitUi.draftKey() = InboxDedupe.key(draft.kind, draft.title, draft.artist)

    /** A public cover, else one the account in use can draw (a Subsonic cover id from that account). */
    private fun coverUrl(entry: InboxEntry, active: String?, source: MusicSource?): String? =
        entry.artworkUrl ?: entry.coverKey
            ?.takeIf { entry.coverProfileId == active }
            ?.let(CoverRef::fromStorageKey)
            ?.let { source?.resolveCoverUrl(it, COVER_PX) }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = InboxViewModel(container) as T
    }

    internal companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_ALBUMS = 4
        const val LEADING_ALBUMS = 2
        const val MAX_SONGS = 6
        const val COVER_PX = 256

        /** 听不太清: the level counts as near silence below this, for this long (and clears from the next). */
        const val QUIET_LEVEL = .05f
        const val QUIET_CLEAR_LEVEL = .1f
        const val QUIET_HINT_MS = 4_500L
    }
}
