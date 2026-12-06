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
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.RecognitionState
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
import kotlinx.coroutines.flow.MutableStateFlow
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
        if (items.any { item -> accounts.any { it.id !in item.matches } }) coordinator.matchMissing(items)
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

    fun closeSheet() {
        searchJob?.cancel()
        barcodeJob?.cancel()
        stopListening()
        _sheet.update { it.copy(open = false, recognize = InboxRecognizeState.Idle) }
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

    /** 取消 while listening, or 暂不 on the rationale: the microphone closes and the sheet goes back to its ways in. */
    fun cancelRecognition() {
        stopListening()
        _sheet.update { it.copy(mode = InboxSheetMode.Pick, recognize = InboxRecognizeState.Idle) }
    }

    private fun stopListening() {
        recognizer?.cancel()
        recognizer = null
        recognizeJob?.cancel()
        recognizeJob = null
    }

    private fun listen() {
        val recognition = recognition ?: return
        stopListening()
        val listener = recognition.recognizer()
        recognizer = listener
        _sheet.update { it.copy(recognize = InboxRecognizeState.Listening) }
        recognizeJob = viewModelScope.launch {
            listener.start().collect { state ->
                when (state) {
                    RecognitionState.Listening -> showRecognize(InboxRecognizeState.Listening)
                    RecognitionState.Matching -> showRecognize(InboxRecognizeState.Matching)
                    is RecognitionState.Match -> {
                        showRecognize(InboxRecognizeState.Matching)
                        showRecognize(InboxRecognizeState.Added(addRecognized(state.track)))
                    }
                    RecognitionState.NoMatch -> showRecognize(InboxRecognizeState.NoMatch)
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
            if (recognizer === listener) recognizer = null
        }
    }

    private fun showRecognize(state: InboxRecognizeState) = _sheet.update { it.copy(recognize = state) }

    /**
     * A recognized song into the Inbox, exactly as a search hit goes in: resolved to the account in use first
     * (ISRC, then title + artist), its per-account matches searched in the background once added.
     */
    private suspend fun addRecognized(track: RecognizedTrack): InboxHitUi {
        val source = activeSource.value
        val profileId = activeProfileId.value
        val resolved = matcher.resolveRecognized(track, source, profileId)
        coordinator.add(resolved.draft)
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
        return hit.copy(inInbox = true)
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

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_ALBUMS = 4
        const val LEADING_ALBUMS = 2
        const val MAX_SONGS = 6
        const val COVER_PX = 256
    }
}
