package com.gpo.yoin.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxAudioFiles
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDedupe
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxKnownMatch
import com.gpo.yoin.data.inbox.InboxLinkPlaylists
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.inbox.InboxPlaylistCutShort
import com.gpo.yoin.data.inbox.InboxPlaylistMatchProgress
import com.gpo.yoin.data.inbox.InboxUnsavable
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.inbox.inboxSongDraft
import com.gpo.yoin.data.inbox.resolveRecognized
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.inbox.image.CopiedText
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.inbox.image.InboxPictureCodeReader
import com.gpo.yoin.data.inbox.image.InboxPictures
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.recognition.AudioFileRecognizer
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.RecognitionState
import com.gpo.yoin.data.recognition.RecognizeLog
import com.gpo.yoin.data.recognition.RecognizedTrack
import com.gpo.yoin.data.recognition.SongRecognition
import com.gpo.yoin.data.recognition.SongRecognizer
import com.gpo.yoin.data.remote.musicbrainz.BarcodeRelease
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.tidecode.TideCodeItem
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinTextSongRule
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Inbox page and its "+" sheet: the list (the store's rows, each with its per-account lines), 加入资料库 and
 * searching an account again, and the sheet's ways in: a pasted link (kept as sharing it in does, YOI-63),
 * 听歌识曲 and the barcode lookup. Searching is Library's; a search result goes in from its menu (加入收件箱).
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class InboxViewModel internal constructor(
    private val coordinator: InboxCoordinator,
    private val profiles: Flow<List<Profile>>,
    private val activeProfileId: StateFlow<String?>,
    private val activeSource: StateFlow<MusicSource?>,
    private val barcodeLookup: suspend (String) -> BarcodeRelease?,
    private val notices: AppNotices,
    private val archiveNoteSeen: () -> Boolean = { true },
    private val markArchiveNoteSeen: () -> Unit = {},
    /**
     * Opens a shared entry's link (Open in Yoin's routing for kept links, no card): what Yoin opens itself it does;
     * what is left to the page comes back ([elsewhere]). Null for a link Yoin doesn't read.
     */
    private val openLink: suspend (String) -> OpenInWay? = { null },
    /** Reads the shared links not read yet ([com.gpo.yoin.data.inbox.ShareToInbox.enrichPending]). */
    private val readPendingLinks: () -> Unit = {},
    /** Reads the songs of the Spotify and Apple Music playlists that lack them ([InboxLinkPlaylists.readDue]). */
    private val readLinkPlaylists: (List<InboxEntry>, List<Profile>) -> Unit = { _, _ -> },
    /** 听歌识曲, or null in a build without a recognizer (no ShazamKit AAR): never offered then. */
    private val recognition: SongRecognition? = null,
    private val matcher: InboxMatcher = InboxMatcher(),
    /** Share to Yoin's pipeline ([com.gpo.yoin.data.inbox.ShareToInbox.share]): a pasted link goes in as a shared one. */
    private val shareLink: (String) -> StateFlow<ShareToInboxState> = { MutableStateFlow(ShareToInboxState.NoLink(it)) },
    /** Live progress of any shared Inbox playlist currently auto-matching. */
    activePlaylistMatch: StateFlow<InboxPlaylistMatchProgress?> = MutableStateFlow(null),
    /** Shared Inbox playlist entry ids currently queued or running in the auto-matcher. */
    pendingPlaylistIds: StateFlow<Set<String>> = MutableStateFlow(emptySet()),
    /** Enqueues a shared playlist for background per-account auto-matching. */
    private val enqueuePlaylistMatch: (entryId: String) -> Unit = {},
    /** Plays an entry's own audio or an account's version (Inbox phase 2). */
    private val player: InboxRowPlayer = InboxRowPlayer.None,
    /** What plays now: the playing row's mark. */
    nowPlaying: Flow<InboxNowPlaying?> = flowOf(null),
    /** Deletes the copies of shared files whose entries left the list, after [delayMs] (the archive's Undo). */
    private val sweepFiles: (delayMs: Long) -> Unit = {},
    /** Pictures put in from the drop area (YOI-97): 选图片's picks, a pasted picture. Null: not kept. */
    private val keepImages: (suspend (List<InboxImages.SharedImage>, InboxOrigin) -> List<InboxImages.Imported>)? = null,
    /**
     * The songs typed or pasted words name (YOI-146: [InboxImages.songsInText], the pictures' own path); null (or a
     * throw) when the look-up didn't go through: Gemini Nano waits for Yoin on screen, or no account answered in
     * time. Null: words are only searched for.
     */
    private val songsInText: (suspend (String) -> InboxImages.Look)? = null,
    /** A photo's or a picked picture's code, read before it is kept (YOI-146: tide code, then album barcode). */
    private val pictureCodes: InboxPictureCodeReader = InboxPictureCodeReader.None,
    /** Library's search for words no song was found for (as the picture page's Yoin 搜索). */
    private val searchInYoin: (String) -> Unit = {},
    /** An audio file picked in the sheet's 文件 (YOI-146), kept as one shared in is. */
    private val keepAudio: ((InboxAudioFiles.SharedAudio) -> StateFlow<ShareToInboxState>)? = null,
    /** 识别 on an entry's own audio file; null where the build has no recognizer for files. */
    private val fileRecognizer: AudioFileRecognizer? = null,
    /** The songs on a photo not kept yet ([InboxImages.look]); null: they are looked for once it is kept. */
    private val lookAtPicture: (suspend (InboxImages.SharedImage) -> InboxImages.Look)? = null,
    /** 保存 on that photo, with what was read off it already. */
    private val keepPhoto: (suspend (InboxImages.SharedImage, InboxOrigin, InboxImages.Look?) -> InboxImages.Imported)? = null,
    /** What a music link names, read before it is kept (a QR code in the viewfinder). */
    private val readLink: suspend (String) -> MusicLinkMetadata? = { null },
    /** The song or album a read tide code names ([com.gpo.yoin.data.tidecode.TideCodeLinks.find]); throws when it couldn't be looked up. */
    private val tideItem: suspend (TideCodeContent) -> TideCodeItem? = { null },
    /** How long what left the wall can be called back (longer where the listener asked for more time). */
    private val undoMs: () -> Long = { UNDO_MS },
    /** The accounts' emblems, by profile. */
    faces: Flow<Map<String, InboxAccountFace>> = flowOf(emptyMap()),
    /** Starts reading a playlist's songs, its page about to open ([com.gpo.yoin.data.inbox.ShareToInbox.prefetchPlaylist]). */
    private val readSongsAhead: (entryId: String) -> Unit = {},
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
        openLink = container.openInCoordinator::openKeptUrl,
        readPendingLinks = { container.shareToInbox.enrichPending() },
        readLinkPlaylists = container.inboxLinkPlaylists::readDue,
        recognition = container.songRecognition,
        shareLink = container.shareToInbox::share,
        activePlaylistMatch = container.inboxPlaylistMatcher.active,
        pendingPlaylistIds = container.inboxPlaylistMatcher.pendingEntryIds,
        enqueuePlaylistMatch = container.inboxPlaylistMatcher::enqueue,
        player = InboxPlayback.of(container, container.appContext),
        nowPlaying = inboxNowPlaying(container.playbackManager.playbackState),
        keepImages = { images, origin ->
            val importer = container.inboxImages
            importer.importTogether(images.take(InboxImages.MAX_PER_SHARE), origin, appName = null)
        },
        songsInText = { text -> container.inboxImages.songsInText(text) },
        pictureCodes = com.gpo.yoin.data.inbox.image.InboxPictureCodes(container.appContext),
        searchInYoin = container.openInCoordinator::searchLibrary,
        keepAudio = { audio -> container.shareToInbox.shareFiles(listOf(audio), appName = null, label = null) },
        fileRecognizer = container.songRecognition?.file,
        lookAtPicture = { picture -> container.inboxImages.look(picture) },
        keepPhoto = { photo, origin, look -> container.inboxImages.import(photo, origin, appName = null, look = look) },
        readLink = { text ->
            YoinMusicLinkParser.findFirst(text)
                ?.let { container.musicLinkLookup.resolve(it) }
                ?.let { container.musicLinkLookup.metadata(it) }
        },
        tideItem = container.tideCodeLinks::find,
        undoMs = { inboxUndoMillis(container.appContext, UNDO_MS) },
        faces = inboxAccountFaces(container),
        readSongsAhead = container.shareToInbox::prefetchPlaylist,
        sweepFiles = { delayMs ->
            container.backgroundScope.launch {
                delay(delayMs)
                container.inboxAudioFiles.sweep()
            }
        },
    ) {
        // The pictures' reader runs in the app's scope once made: pictures kept before (the app closed mid-read)
        // are read on from here.
        container.backgroundScope.launch { container.inboxImages }
    }

    private val archiveNote = MutableStateFlow(false)

    private val listedKeys = MutableStateFlow<Set<String>>(emptySet())

    private val playlistAutoMatched = HashSet<String>()

    private data class PlaylistOverlay(
        val matches: Map<String, Map<String, com.gpo.yoin.data.inbox.InboxPlaylistMatch>>,
        val active: InboxPlaylistMatchProgress?,
        val pending: Set<String>,
        val unsavable: Set<InboxUnsavable>,
    )

    private val playlistOverlay: Flow<PlaylistOverlay> = combine(
        coordinator.repository.listedPlaylistMatches,
        activePlaylistMatch,
        pendingPlaylistIds,
        coordinator.unsavable,
    ) { matches, active, pending, unsavable -> PlaylistOverlay(matches, active, pending, unsavable) }

    private val temporaryOverlay: Flow<Triple<Map<String, com.gpo.yoin.data.inbox.InboxOriginal>, InboxNowPlaying?, Map<String, InboxPictures>>> =
        combine(coordinator.repository.originals, nowPlaying, coordinator.repository.images) { originals, playing, images ->
            Triple(originals, playing, images)
        }

    private val listed: Flow<InboxUiState> = combine(
        combine(coordinator.items, profiles, activeProfileId, coordinator.searching, activeSource) { a, b, c, d, e ->
            Quintuple(a, b, c, d, e)
        },
        playlistOverlay,
        temporaryOverlay,
        // The rows don't wait for them: they come in a moment later.
        faces.onStart { emit(emptyMap()) }.distinctUntilChanged(),
    ) { (items, accounts, active, searching, source), overlay, (originals, playing, images), emblems ->
        listedKeys.value = items.mapTo(HashSet()) { InboxDedupe.key(it.entry.kind, it.entry.title, it.entry.artist) }
        // Accounts an entry has no answer from yet (one added since, a search cut short) are looked for now.
        if (items.any { item -> item.entry.matchable && accounts.any { it.id !in item.matches } }) {
            coordinator.matchMissing(items)
        }
        // Playlists whose songs are kept missing matches on any account auto-match in background.
        if (accounts.isNotEmpty()) {
            items.forEach { item ->
                if (item.entry.keepsSongs) {
                    val known = overlay.matches[item.entry.id].orEmpty()
                    val needsMatch = accounts.any { known[it.id]?.autoRunDone != true }
                    if (needsMatch && item.entry.id !in overlay.pending && playlistAutoMatched.add(item.entry.id)) {
                        enqueuePlaylistMatch(item.entry.id)
                    }
                }
            }
        }
        // Links shared in while they couldn't be read (offline): read now, at most once a minute each.
        if (items.any { it.entry.pending }) readPendingLinks()
        val unread = items.map { it.entry }.filter { it.songsUnread }
        if (unread.isNotEmpty()) readLinkPlaylists(unread, accounts)
        InboxUiState(
            rows = inboxRows(
                items = items,
                profiles = accounts,
                activeProfileId = active,
                searching = searching,
                activePlaylistMatch = overlay.active,
                originals = originals,
                nowPlaying = playing,
                images = images.mapNotNull { (id, own) -> imageUi(own) { songCover(it, active, source) }?.let { id to it } }.toMap(),
                faces = emblems,
                playlistMatches = overlay.matches,
                unsavable = overlay.unsavable,
            ) { coverUrl(it, active, source) },
            loaded = true,
        )
    }

    private data class Quintuple<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

    /** What is typed in Library search (YOI-97): the Inbox is searched there, with everything else. */
    private val searchQuery = MutableStateFlow("")

    /** The query and the pictures whose words hold it (the full-text index's answer), a moment after typing stops. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val searchText: Flow<Pair<String, Map<String, String?>>> =
        // Each picture read or cleared changes what the words find, so a change there asks again.
        combine(searchQuery, coordinator.repository.images) { query, _ -> query }
            .mapLatest { query ->
                if (query.isBlank()) return@mapLatest query to emptyMap()
                delay(SEARCH_SETTLE_MS)
                query to (runSuspendCatching { coordinator.repository.searchImageWords(query) }.getOrNull() ?: emptyMap())
            }

    private val unsearched: Flow<InboxUiState> = combine(
        listed,
        combine(coordinator.repository.archived, coordinator.repository.archivedImages, ::Pair),
        coordinator.repository.limits,
        archiveNote,
        activeSource,
    ) { list, (archived, images), limit, note, source ->
        val active = activeProfileId.value
        list.copy(
            limit = limit,
            archived = archived.map { entry ->
                archivedRow(entry, coverUrl(entry, active, source), images[entry.id]?.let { own -> imageUi(own) { songCover(it, active, source) } })
            },
            archiveNote = note,
        )
    }

    val state: StateFlow<InboxUiState> = unsearched.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    /** What Library search's [search] found in the Inbox; null while nothing is searched. */
    val found: StateFlow<InboxFoundUi?> = combine(unsearched, searchText) { list, (query, text) ->
        inboxSearch(query, list.rows, list.archived, text)
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Library search's query (YOI-97): what it holds is looked for in the Inbox too ([found]); blank, nothing. */
    fun search(query: String) {
        searchQuery.value = query
    }

    private val _reveal = MutableStateFlow<String?>(null)

    /** An entry Library search found, to be opened in the Inbox (listed: in place; archived: the archive). */
    val reveal: StateFlow<String?> = _reveal.asStateFlow()

    /** Library search's Inbox hit [id] tapped (not a picture: those open their own page): the Inbox shows it. */
    fun reveal(id: String) {
        _reveal.value = id
    }

    fun onRevealed() {
        _reveal.value = null
    }

    private val _sheet = MutableStateFlow(InboxSheetState())
    val sheet: StateFlow<InboxSheetState> = combine(_sheet, listedKeys) { sheet, keys ->
        sheet.copy(
            barcode = (sheet.barcode as? InboxBarcodeState.Found)
                ?.let { it.copy(hit = it.hit.copy(inInbox = it.hit.draftKey() in keys)) }
                ?: sheet.barcode,
            text = (sheet.text as? InboxTextState.Found)
                ?.let { found -> found.copy(hits = found.hits.map { it.copy(inInbox = it.draftKey() in keys) }) }
                ?: sheet.text,
            shot = sheet.shot?.let { shot -> shot.copy(hits = shot.hits.map { it.copy(inInbox = it.draftKey() in keys) }) },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, InboxSheetState())

    private var pasteJob: Job? = null
    private var textJob: Job? = null
    private var pictureJob: Job? = null
    private var barcodeJob: Job? = null
    private var sightJob: Job? = null

    /** The entry an audio file became, opened once the panel has gone ([keepAudioFile]). */
    private var revealAfter: String? = null
    private var recognizeJob: Job? = null
    private var recognizer: SongRecognizer? = null
    private var availabilityJob: Job? = null

    init {
        // Copies of shared files whose entries left while Yoin wasn't looking (archived, then the process went).
        sweepFiles(0L)
    }

    // ── The list ────────────────────────────────────────────────────────────────────────────────────

    private val _undo = MutableStateFlow<InboxUndoUi?>(null)

    /** The piece that left the wall last, for as long as it can be called back (the pill beside the add button). */
    val undo: StateFlow<InboxUndoUi?> = _undo.asStateFlow()
    private var undoing: Undoing? = null
    private var undoJob: Job? = null
    private var undoSerial = 0L

    /** How the last leaving is taken back, or let stand. */
    private class Undoing(val back: suspend () -> Unit, val stand: () -> Unit = {})

    private fun offerUndo(row: InboxRowUi?, added: Boolean, undoing: Undoing, deleted: Boolean = false) {
        settleUndo()
        if (row == null) return undoing.stand()
        this.undoing = undoing
        _undo.value = InboxUndoUi(row.id, row, added, ++undoSerial, deleted)
        undoJob = viewModelScope.launch {
            delay(undoMs())
            settleUndo()
        }
    }

    /** What left last stays gone: its time is up, something else left, or the page went. */
    fun settleUndo() {
        undoJob?.cancel()
        undoing?.stand?.invoke()
        undoing = null
        _undo.value = null
    }

    /** 撤销: the piece the pill shows, back where it was. */
    fun undoLast() {
        undoJob?.cancel()
        val last = undoing ?: return
        undoing = null
        _undo.value = null
        viewModelScope.launch { last.back() }
    }

    override fun onCleared() {
        settleUndo()
        _sheet.value.shot?.takeUnless { it.image === saving }?.discard()
    }

    /**
     * 加入资料库 in [profileId] (the account in use when null); a failure brings the entry back and says so. In the
     * account in use the entry leaves the wall, and can be called back for a few seconds ([undo]).
     */
    fun addToLibrary(id: String, profileId: String? = null) {
        val row = state.value.rows.firstOrNull { it.id == id }
        if (row != null && (profileId == null || profileId == activeProfileId.value)) {
            val whole = row.playlistAdd == InboxPlaylistAdd.Whole
            val wait = undoMs() + UNDO_SLACK_MS
            val held = when (row.playlistAdd) {
                InboxPlaylistAdd.Original -> coordinator.saveOriginalWithUndo(id, wait)
                InboxPlaylistAdd.Whole -> coordinator.addPlaylistWithUndo(id, wait)
                else -> coordinator.addWithUndo(id, wait)
            }
            offerUndo(row, added = true, Undoing(back = { held.undo() }, stand = held::settle))
            viewModelScope.launch {
                val failure = held.result.await()?.exceptionOrNull() ?: return@launch
                if (_undo.value?.id == id) settleUndo()
                val cutShort = (failure as? InboxPlaylistCutShort)?.saved
                notices.post(
                    when {
                        cutShort != null -> InboxPlaylistActions.savedNotice(cutShort, accountName(cutShort.profileId))
                        whole -> AppNotice(UiText.Res(R.string.inbox_playlist_save_failed))
                        else -> AppNotice(UiText.Res(R.string.inbox_add_failed))
                    },
                )
            }
            return
        }
        viewModelScope.launch {
            coordinator.addToLibrary(id, profileId).onFailure {
                notices.post(AppNotice(UiText.Res(R.string.inbox_add_failed)))
            }
        }
    }

    private suspend fun accountName(profileId: String): String =
        profiles.first().firstOrNull { it.id == profileId }?.let { it.displayName.ifBlank { it.provider } }.orEmpty()

    /** A piece of the wall tapped, its [page] coming: a playlist's songs are read from here on, not once it is up. */
    internal fun onPageAhead(id: String, page: InboxPage) {
        if (page == InboxPage.Songs) readSongsAhead(id)
    }

    /** What the wall shows of playlist [id], for its page to be headed with at once. */
    internal fun playlistHeading(id: String): InboxPlaylistHeading? =
        state.value.run { rows.firstOrNull { it.id == id } ?: archived.firstOrNull { it.id == id } }
            ?.let { InboxPlaylistHeading.of(it.title, it.artist, it.coverUrl, it.linkUrl) }

    /**
     * Opens a shared entry from its link ([com.gpo.yoin.data.openin.OpenInRouting.way]): a song or album on
     * its service's account in use, else searched there; a playlist or artist on an account on its own service,
     * else a NetEase / QQ Music playlist's page of its songs or the link outside Yoin ([elsewhere]), never searched
     * by its name. An artist put in from Yoin's menus with no link (a Navidrome artist) opens as Yoin's own artist
     * page ([artistPages]) — in the account it came from; with another account in use a notice says so.
     */
    fun open(id: String) {
        viewModelScope.launch {
            val entry = coordinator.repository.entry(id) ?: return@launch
            // A Navidrome share (Inbox phase 2): several songs open as their list, one plays.
            if (entry.fromNavidromeShare) {
                if (coordinator.repository.playlist(id) != null) {
                    _elsewhere.tryEmit(InboxElsewhere(id, OpenInWay.SharedPlaylist))
                } else {
                    player.playOriginal(id)
                }
                return@launch
            }
            // A list split from text has no link: its songs' page.
            if (entry.origin == InboxOrigin.Text) {
                _elsewhere.tryEmit(InboxElsewhere(id, OpenInWay.SharedPlaylist))
                return@launch
            }
            entry.linkUrl?.let { url ->
                openLink(url)?.let { way ->
                    // Its songs are here: their page rather than its service's.
                    leftOver(id, if (way is OpenInWay.External && entry.keepsSongs) OpenInWay.SharedPlaylist else way)
                }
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

    /** What Open in Yoin left to the page: a shared playlist's songs, a link opened outside Yoin. */
    val elsewhere: SharedFlow<InboxElsewhere> get() = _elsewhere
    private val _elsewhere = MutableSharedFlow<InboxElsewhere>(extraBufferCapacity = 1)

    private fun leftOver(entryId: String, way: OpenInWay) {
        if (way is OpenInWay.SharedPlaylist || way is OpenInWay.External) _elsewhere.tryEmit(InboxElsewhere(entryId, way))
    }

    /** Artist pages to open in Yoin (Library's navigation takes them). */
    val artistPages: SharedFlow<String> get() = _artistPages
    private val _artistPages = MutableSharedFlow<String>(extraBufferCapacity = 1)

    // ── An entry's own audio (Inbox phase 2) ────────────────────────────────────────────────────────

    /**
     * The cover's tap: pause or go on when it is what plays; else its own audio, else the version the account in
     * use found.
     */
    fun play(id: String) {
        val row = state.value.rows.firstOrNull { it.id == id } ?: return
        val here = row.accounts.firstOrNull { it.isActive && it.state is InboxAccountState.Found }
        when {
            row.playState != InboxPlayState.Idle -> player.togglePause()
            row.original?.playable == true -> viewModelScope.launch { player.playOriginal(id) }
            here != null -> viewModelScope.launch { player.playOn(id, here.profileId) }
            // A share gone since: tried again, and if it is still gone, the notice says so (and offers a version).
            row.original != null -> viewModelScope.launch { player.playOriginal(id) }
        }
    }

    /** 播原件: the entry's own audio, from its first song. */
    fun playOriginal(id: String) {
        viewModelScope.launch { player.playOriginal(id) }
    }

    /** A destination's row: the version [profileId] found. */
    fun playOn(id: String, profileId: String) {
        viewModelScope.launch { player.playOn(id, profileId) }
    }

    /** 改名: a file's title and artist, then looked for again under them. */
    fun rename(id: String, title: String, artist: String) {
        viewModelScope.launch { coordinator.rename(id, title, artist) }
    }

    /** 打开原链接: the share's own page, outside Yoin. */
    fun openOriginalLink(id: String) {
        viewModelScope.launch {
            val url = coordinator.repository.entry(id)?.linkUrl ?: return@launch
            _externalLinks.tryEmit(url)
        }
    }

    /** Links to open outside Yoin (the share's page). */
    val externalLinks: SharedFlow<String> get() = _externalLinks
    private val _externalLinks = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** 下载到手机文件: asks the page for a place to save to ([downloads]), then [download]. */
    fun requestDownload(id: String) {
        val row = state.value.rows.firstOrNull { it.id == id } ?: return
        if (row.original?.downloadable != true) return
        _downloads.tryEmit(InboxDownloadRequest(id, InboxPlayback.downloadName(row.title)))
    }

    /** Where to save a share, asked of the system's file picker. */
    val downloads: SharedFlow<InboxDownloadRequest> get() = _downloads
    private val _downloads = MutableSharedFlow<InboxDownloadRequest>(extraBufferCapacity = 1)

    /** The place picked: the share's download saved there. */
    fun download(id: String, target: android.net.Uri) {
        viewModelScope.launch { player.download(id, target) }
    }

    fun research(id: String, profileId: String) {
        coordinator.research(id, profileId)
    }

    /**
     * Archives [id] (a pull to the end, the opened piece's 归档, or its page's): kept under 已归档 on the unlimited Inbox, gone on
     * the free one. It can be called back for a few seconds either way ([undo]); the free Inbox's first archive also
     * shows the one-time note that archived items aren't kept there.
     */
    fun archive(id: String) {
        val row = state.value.rows.firstOrNull { it.id == id }
        viewModelScope.launch {
            val result = coordinator.archive(id) ?: return@launch
            // A shared file's copy goes once Undo has had its time (owner's decision: archived means gone).
            sweepFiles(inboxFileGraceMillis(undoMs()) + SWEEP_AFTER_UNDO_MS)
            if (!result.kept && !archiveNoteSeen()) archiveNote.value = true
            offerUndo(row, added = false, Undoing(back = { coordinator.undoArchive(result) }))
        }
    }

    /** 删除: [id] goes for good, its files and all that was found for it, once it can't be called back ([undo]) any more. */
    fun delete(id: String) {
        val row = state.value.rows.firstOrNull { it.id == id }
        viewModelScope.launch {
            val result = coordinator.delete(id) ?: return@launch
            offerUndo(
                row,
                added = false,
                Undoing(back = { coordinator.undoDelete(result) }, stand = { coordinator.purge(id) }),
                deleted = true,
            )
        }
    }

    /** Archived on its own page: the wall lets it go once that is closed. */
    val archivedOnPage: StateFlow<String?> = coordinator.archivedOnPage.asStateFlow()

    fun onArchivedOnPageTaken() {
        coordinator.archivedOnPage.value = null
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
        added.clear()
        checkRecognition()
    }

    /** The sheet goes (its back, a tap above it, a drag, or a landing done): any listen stops with it. */
    fun closeSheet() {
        pasteJob?.cancel()
        textJob?.cancel()
        pictureJob?.cancel()
        barcodeJob?.cancel()
        sightJob?.cancel()
        stopListening()
        // Dismissed mid-flight: the row shows its cover at once rather than waiting for a flight that won't come.
        letLand()
        _sheet.value.shot?.takeUnless { it.image === saving }?.discard()
        _sheet.update {
            it.copy(open = false, leaving = false, recognize = InboxRecognizeState.Idle, quietHint = false, sight = InboxSight.None, shot = null)
        }
        revealAfter?.let(::reveal)
        revealAfter = null
    }

    /** [entryId] is in, from [hit]'s place in the panel: the panel shrinks back while it flies to its own. */
    private fun leaveWith(entryId: String, hit: InboxHitUi) {
        if (!_sheet.value.open) return
        land(entryId, hit)
        leaveSheet()
    }

    private fun land(entryId: String, hit: InboxHitUi) {
        // It left a moment ago and comes back another way: there is nothing left to call back.
        if (_undo.value?.id == entryId) settleUndo()
        _landing.value = InboxLanding(entryId, hit)
    }

    /**
     * [entryId]'s link, once read, was a song kept before: it joined [other] and is gone. What is still flying makes for
     * [other]'s place, and comes there as anything added again does; what has landed stays landed.
     */
    private fun joined(entryId: String, other: String) {
        if (other == entryId) return
        if (_undo.value?.id == other) settleUndo()
        _landing.update { if (it?.entryId == entryId && !it.landed) it.copy(entryId = other) else it }
    }

    /** What was to fly in doesn't after all: its piece is simply there. */
    private fun letLand() = _landing.update { if (it != null && !it.landed) it.copy(landed = true) else it }

    /** The sheet's work is done (a picture kept, a file in): it sinks, then [closeSheet] once it has gone. */
    private fun leaveSheet() = _sheet.update { if (it.open) it.copy(leaving = true) else it }

    /**
     * Pictures from the drop area (YOI-97): 选图片's picks ([InboxOrigin.Picked]) or a picture on the clipboard
     * ([InboxOrigin.Pasted]): one entry, however many (YOI-226), on the wall at once; their words are read and their songs
     * looked for after.
     */
    fun keepPictures(images: List<InboxImages.SharedImage>, origin: InboxOrigin) {
        val keep = keepImages ?: return
        if (images.isEmpty()) return
        viewModelScope.launch {
            val results = keep(images, origin)
            if (results.none { it is InboxImages.Imported.Kept }) {
                notices.post(AppNotice(UiText.Res(R.string.inbox_drop_kept_failed)))
            }
        }
    }

    /**
     * 粘贴链接 (YOI-63): [text] is what the clipboard held (read on the tap; nothing when it was empty) or what was
     * pasted into the field ([fromField]). A music link in it goes into the Inbox exactly as sharing it in does
     * ([shareLink]: kept first, then read; a playlist is one entry; the same item again is "Already in your
     * Inbox") and the sheet shows the share sheet's receipt. No link: the field opens (or stays) and says why.
     */
    fun pasteLink(text: String?, fromField: Boolean = false) {
        pasteJob?.cancel()
        letLandLink()
        val pasted = text?.trim().orEmpty()
        if (pasted.isEmpty()) {
            _sheet.update { it.copy(pasteField = true, pasteProblem = InboxPasteProblem.ClipboardEmpty.takeUnless { fromField }) }
            return
        }
        pasteJob = viewModelScope.launch {
            shareLink(pasted)
                // Until the link has been read (or there was none): the receipt follows the read.
                .transformWhile { shared ->
                    emit(shared)
                    shared is ShareToInboxState.Saving || (shared as? ShareToInboxState.Kept)?.resolving == true
                }
                .collect { shared ->
                    when (shared) {
                        ShareToInboxState.Saving -> Unit
                        is ShareToInboxState.NoLink -> {
                            // No link, but a song list (#yoin:#120): the confirm page; other words, the songs they name.
                            val draft = textListDraft(shared.text)
                            if (draft != null) {
                                _sheet.update { it.copy(mode = InboxSheetMode.TextList, textList = draft, pasteField = false, pasteProblem = null) }
                            } else {
                                readText(shared.text)
                            }
                        }
                        is ShareToInboxState.Kept -> {
                            // New: its place on the wall is kept free from now on, and it comes there once, out of the panel.
                            if (!shared.alreadyListed && _sheet.value.open) land(shared.entryId, shared.asHit())
                            _sheet.update { it.copy(mode = InboxSheetMode.Link, shared = shared, pasteField = false, pasteProblem = null) }
                        }
                        // Its code named nothing that can be kept: the picture itself still can.
                        is ShareToInboxState.Refused -> if (_sheet.value.mode == InboxSheetMode.Picture) {
                            saveShot()
                        } else {
                            // The reason is said over the ways in, wherever the link came from (the viewfinder too).
                            _sheet.update {
                                it.copy(
                                    mode = InboxSheetMode.Pick,
                                    sight = InboxSight.None,
                                    pasteField = true,
                                    pasteProblem = pasteProblemOf(shared.reason),
                                )
                            }
                        }
                    }
                }
        }
    }

    // ── Text split into a song list (#yoin:#120, Inbox phase 1) ───────────────────────────────────────

    /** The confirm page's text as it was put right there: lines left out, turned round, joined or cut. */
    fun changeTextList(text: CopiedText) =
        _sheet.update { sheet -> sheet.textList?.let { sheet.copy(textList = it.copy(text = text)) } ?: sheet }

    /**
     * Keeps the ticked songs as one playlist entry named [name] (the page's field, or its 文本歌单 · date), [artistLine]
     * its row's second line; the sheet closes and the Inbox matches it in each account as it does a shared playlist.
     */
    fun saveTextList(name: String, artistLine: String) {
        val draft = _sheet.value.textList ?: return
        val tracks = draft.tracks()
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            coordinator.repository.keepTextPlaylist(name = name, artistLine = artistLine, tracks = tracks)
            closeSheet()
        }
    }

    /** Typing in the paste field: what it said about the last paste goes. */
    fun clearPasteProblem() {
        if (_sheet.value.pasteProblem != null) _sheet.update { it.copy(pasteProblem = null) }
    }

    // ── Words typed or pasted (YOI-146) ─────────────────────────────────────────────────────────────

    /**
     * Words that were no link and no song list: the songs they name, picked out as a picture's text is (Gemini Nano,
     * else the AI service in Settings, else the rules) and looked for in every account; the sheet lists them to add.
     * None found: Library's search for the words is offered. The look-up not gone through (no account answered, or
     * not in time) is no "none found": the sheet says it couldn't connect, with 重试 ([retryTyped]).
     */
    private fun readText(text: String) {
        textJob?.cancel()
        _sheet.update { it.copy(mode = InboxSheetMode.Text, text = InboxTextState.Reading(text), textSent = false, pasteField = false, pasteProblem = null) }
        val read = songsInText
        textJob = viewModelScope.launch {
            val look = try {
                read?.invoke(text)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                InboxImages.Look(null, null, null)
            }
            val active = activeProfileId.value
            val source = activeSource.value
            val hits = look?.songs.toShow().map { typedHit(it, active, source) }
            val next = when {
                hits.isEmpty() && look?.unreached == true -> InboxTextState.Failed(text)
                hits.isEmpty() -> InboxTextState.None(text)
                else -> InboxTextState.Found(text, hits)
            }
            _sheet.update { if (it.mode != InboxSheetMode.Text) it else it.copy(text = next, textSent = look?.textSent == true) }
        }
    }

    /** The songs worth showing: those found, then those that may be the ones meant. */
    private fun List<ImageSong>?.toShow(): List<ImageSong> = orEmpty()
        .filter { it.found || it.state == ImageSong.REVIEW }
        .sortedByDescending { it.found }
        .take(MAX_TEXT_HITS)

    /** 重试 after a look-up that didn't go through: the same words asked again. */
    fun retryTyped() {
        val failed = _sheet.value.text as? InboxTextState.Failed ?: return
        readText(failed.text)
    }

    /** No song in the words: Library's search for them (the sheet goes). */
    fun searchTyped() {
        val words = when (val text = _sheet.value.text) {
            is InboxTextState.None -> text.text
            is InboxTextState.Found -> text.text
            is InboxTextState.Failed -> text.text
            else -> return
        }
        closeSheet()
        searchInYoin(words.trim())
    }

    /** The panel turns from a link it was showing to something else. */
    private fun letLandLink() {
        if (_sheet.value.mode == InboxSheetMode.Link && !_sheet.value.leaving) letLand()
    }

    /** Back from the words' songs to the ways in, the words still in the field. */
    fun backToPick() {
        textJob?.cancel()
        letLandLink()
        _sheet.update { it.copy(mode = InboxSheetMode.Pick, text = InboxTextState.Idle) }
    }

    private fun typedHit(song: ImageSong, active: String?, source: MusicSource?, origin: InboxOrigin = InboxOrigin.Typed): InboxHitUi {
        val title = song.title ?: song.candidateTitle
        val artist = song.artist ?: song.candidateArtist.orEmpty()
        val profileId = song.profileId
        val provider = song.provider
        val mediaId = song.mediaId
        val draft = InboxDraft(
            kind = InboxKind.Song,
            title = title,
            artist = artist,
            album = song.album,
            artworkUrl = (song.coverKey?.let(CoverRef::fromStorageKey) as? CoverRef.Url)?.url,
            coverKey = song.coverKey?.takeIf { CoverRef.fromStorageKey(it) !is CoverRef.Url },
            coverProfileId = profileId,
            durationSec = song.durationSec,
            origin = origin,
            originProvider = provider,
            originId = mediaId,
            known = if (profileId != null && provider != null && mediaId != null && song.found) {
                InboxKnownMatch(profileId, InboxMatch(provider, InboxMatch.State.Found(mediaId = mediaId, title = title, detail = song.album)))
            } else {
                null
            },
        )
        return InboxHitUi(
            key = "typed:${song.key}",
            kind = InboxKind.Song,
            title = title,
            line = listOfNotNull(artist.takeIf(String::isNotBlank), song.album).joinToString(" · "),
            coverUrl = songCover(song, active, source),
            inInbox = false,
            draft = draft,
        )
    }

    // ── Pictures and files from the sheet (YOI-146) ─────────────────────────────────────────────────

    /**
     * A photo just taken ([InboxOrigin.Camera]) or pictures picked ([InboxOrigin.Picked]). One picture is read for a
     * code first — a tide code, then an album's barcode, whose album the sheet then shows as a scan's was; otherwise
     * (or several pictures, one entry) they are kept as pictures, their songs read after, and the sheet goes.
     */
    fun takePictures(images: List<InboxImages.SharedImage>, origin: InboxOrigin) {
        if (images.isEmpty()) return
        pictureJob?.cancel()
        val single = images.singleOrNull()
        if (single == null) {
            keepPictures(images, origin)
            leaveSheet()
            return
        }
        _sheet.update { it.copy(mode = InboxSheetMode.Picture, shot = InboxShot(single, single.uri, origin)) }
        pictureJob = viewModelScope.launch {
            val code = try {
                pictureCodes.read(single)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
            if (origin == InboxOrigin.Pasted && code !is InboxPictureCode.Tide) return@launch saveShot()
            when (code) {
                is InboxPictureCode.Barcode -> onBarcode(code.code, origin)
                // A QR code with a music link is that link pasted.
                is InboxPictureCode.Link -> pasteLink(code.text)
                // So is a tide code its song's link; none found, or offline: kept as a picture.
                is InboxPictureCode.Tide -> tideLink(code)?.let(::pasteLink) ?: saveShot()
                null -> saveShot()
            }
        }
    }

    private suspend fun tideLink(code: InboxPictureCode.Tide): String? = try {
        tideItem(code.content)?.url
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

    /**
     * An audio file picked in 文件: kept as one shared in is (copied in, its tags read; it plays at once), the sheet
     * goes and the Inbox opens its row, the file's page (play, 改名, 识别).
     */
    fun keepAudioFile(audio: InboxAudioFiles.SharedAudio) {
        val keep = keepAudio ?: return
        _sheet.update { it.copy(mode = InboxSheetMode.File) }
        viewModelScope.launch {
            val kept = keep(audio).first { it !is ShareToInboxState.Saving }
            when (kept) {
                is ShareToInboxState.Kept -> {
                    revealAfter = kept.entryId
                    if (_sheet.value.open) leaveWith(kept.entryId, kept.asHit()) else closeSheet()
                }
                else -> {
                    // Said in the panel while it is there (it covers the page's notices).
                    val here = _sheet.value.open && _sheet.value.mode == InboxSheetMode.File
                    if (here) {
                        _sheet.update { it.copy(mode = InboxSheetMode.Pick, pasteProblem = InboxPasteProblem.File) }
                    } else {
                        notices.post(AppNotice(UiText.Res(R.string.inbox_add_file_failed)))
                    }
                }
            }
        }
    }

    /** Where each file's 识别 is, by entry id. */
    val fileRecognition: StateFlow<Map<String, InboxFileRecognition>> get() = _fileRecognition
    private val _fileRecognition = MutableStateFlow<Map<String, InboxFileRecognition>>(emptyMap())

    /** 识别 is offered on files: the build has a recognizer that reads them. */
    val canRecognizeFiles: Boolean get() = fileRecognizer != null

    /**
     * 识别 on [id]'s own audio file: a short excerpt matched as a listen is; found, the entry takes the song's title
     * and artist and is looked for again in every account (as 改名 does), so it matches the song there.
     */
    fun recognizeFile(id: String) {
        val recognizer = fileRecognizer ?: return
        if (_fileRecognition.value[id] == InboxFileRecognition.Working) return
        _fileRecognition.update { it + (id to InboxFileRecognition.Working) }
        viewModelScope.launch {
            val file = coordinator.repository.original(id)?.filePath?.let(::File)?.takeIf(File::exists)
            val answer = if (file == null) {
                RecognitionState.Error(RecognitionError.Microphone)
            } else {
                try {
                    recognizer.recognize(file)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    RecognitionState.Error(RecognitionError.Unavailable)
                }
            }
            val next = when (answer) {
                is RecognitionState.Match -> {
                    coordinator.rename(id, answer.track.title, answer.track.artist)
                    InboxFileRecognition.Matched
                }
                RecognitionState.NoMatch -> InboxFileRecognition.NoMatch
                is RecognitionState.Error -> if (answer.reason == RecognitionError.Network) InboxFileRecognition.Offline else InboxFileRecognition.Failed
                else -> InboxFileRecognition.Failed
            }
            _fileRecognition.update { it + (id to next) }
        }
    }

    /**
     * Adds [hit] to the Inbox: a found song's or album's plus (the row then reads 已在收件箱). Once everything the panel
     * found is in, it closes on its own, the last one flying to its place.
     */
    fun add(hit: InboxHitUi) {
        viewModelScope.launch {
            val entryId = coordinator.add(hit.draft).entryId
            val sheet = _sheet.value
            val hits = when (sheet.mode) {
                InboxSheetMode.Barcode -> listOfNotNull((sheet.barcode as? InboxBarcodeState.Found)?.hit)
                InboxSheetMode.Text -> (sheet.text as? InboxTextState.Found)?.hits.orEmpty()
                InboxSheetMode.Shot -> sheet.shot?.takeUnless { it.looking }?.hits.orEmpty()
                else -> emptyList()
            }
            added += hit.draftKey()
            if (hits.isEmpty() || hits.any { it.draftKey() !in added && it.draftKey() !in listedKeys.value }) return@launch
            if (!sheet.open || sheet.leaving) return@launch
            // Its place on the wall is kept free from now on: it comes there once, out of the panel.
            land(entryId, hit)
            delay(ALL_IN_MS)
            if (_sheet.value.mode == sheet.mode && !_sheet.value.leaving) {
                leaveSheet()
            } else {
                // More is being looked for: it is simply there.
                _landing.update { if (it?.entryId == entryId) it.copy(landed = true) else it }
            }
        }
    }

    /**
     * A picture on the clipboard (粘贴): a card's tide code opens its song, as in a picked one; any other goes in as a
     * picture, and flies from the panel to its place.
     */
    fun pastePicture(image: InboxImages.SharedImage) = takePictures(listOf(image), InboxOrigin.Pasted)

    /** What the panel put in since it opened ([listedKeys] follows a moment later). */
    private val added = HashSet<String>()

    // ── 拍照 (Inbox v3) ─────────────────────────────────────────────────────────────────────────────

    /** The viewfinder opens in the panel, or says why it can't ([access]: Android's answer). */
    fun openCamera(access: InboxCameraAccess) {
        sightJob?.cancel()
        known.clear()
        _sheet.update { it.copy(mode = InboxSheetMode.Camera, camera = access, sight = InboxSight.None) }
    }

    /** What the look-ups of this viewfinder came to, so a code seen again shows at once. */
    private val known = HashMap<InboxPictureCode, InboxSight>()

    /** [code] is what the viewfinder rests on now (null: nothing): what it names is looked up, and the shutter follows. */
    fun onSight(code: InboxPictureCode?) {
        val sheet = _sheet.value
        if (!sheet.open || sheet.mode != InboxSheetMode.Camera || sheet.leaving) return
        sightJob?.cancel()
        if (code == null) {
            _sheet.update { it.copy(sight = InboxSight.None) }
            return
        }
        known[code]?.let { before ->
            _sheet.update { it.copy(sight = before) }
            return
        }
        _sheet.update { it.copy(sight = InboxSight.Looking(code)) }
        sightJob = viewModelScope.launch {
            val hit = try {
                hitFor(code)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                _sheet.update { it.copy(sight = InboxSight.Failed(code)) }
                return@launch
            }
            val sight = if (hit == null) InboxSight.Seen(code) else InboxSight.Found(code, hit)
            known[code] = sight
            _sheet.update { it.copy(sight = sight) }
        }
    }

    /** What [code] names, to add; null for nothing. Throws when it couldn't be looked up. */
    private suspend fun hitFor(code: InboxPictureCode): InboxHitUi? = when (code) {
        is InboxPictureCode.Barcode -> barcodeLookup(code.code)?.let { barcodeHit(code.code, it) }
        is InboxPictureCode.Link -> linkHit(code.text, readLink(code.text))
        is InboxPictureCode.Tide -> tideItem(code.content)?.let { linkHit(it.url, it.metadata) }
    }

    /** The shutter while the viewfinder holds something: its album or song goes in and flies to its place, or 重试. */
    fun takeSight() {
        when (val sight = _sheet.value.sight) {
            is InboxSight.Failed -> onSight(sight.code)
            is InboxSight.Found -> {
                if (_sheet.value.leaving) return
                viewModelScope.launch {
                    val link = sight.hit.link
                    if (link == null) {
                        leaveWith(coordinator.add(sight.hit.draft).entryId, sight.hit)
                    } else {
                        // As pasting it does: kept first, its title filled in by the share's own read.
                        val shared = shareLink(link)
                        when (val kept = shared.first { it !is ShareToInboxState.Saving }) {
                            is ShareToInboxState.Kept -> {
                                leaveWith(kept.entryId, sight.hit)
                                val read = shared.first { it is ShareToInboxState.Kept && !it.resolving } as ShareToInboxState.Kept
                                joined(kept.entryId, read.entryId)
                            }
                            else -> pasteLink(link)
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    /** A photo taken in the viewfinder: it stays on the panel, the songs and albums on it looked for meanwhile. */
    fun onPhoto(photo: InboxImages.SharedImage, model: Any?, discard: () -> Unit = {}) {
        sightJob?.cancel()
        // Closed while the photo was being written.
        if (!_sheet.value.open || _sheet.value.mode != InboxSheetMode.Camera) return discard()
        _sheet.update {
            it.copy(mode = InboxSheetMode.Shot, sight = InboxSight.None, shot = InboxShot(photo, model, InboxOrigin.Camera, looking = true, discard = discard))
        }
        lookAtShot()
    }

    /** 重试 when the names on the photo couldn't be looked for. */
    fun retryShot() {
        if (_sheet.value.shot?.failed != true) return
        _sheet.update { it.copy(shot = it.shot?.copy(looking = true, failed = false)) }
        lookAtShot()
    }

    private fun lookAtShot() {
        val shot = _sheet.value.shot ?: return
        pictureJob?.cancel()
        pictureJob = viewModelScope.launch {
            fun show(change: (InboxShot) -> InboxShot) = _sheet.update { sheet ->
                sheet.shot?.takeIf { it.image === shot.image }?.let { sheet.copy(shot = change(it)) } ?: sheet
            }
            suspend fun <T> tried(read: suspend () -> T): T? = try {
                read()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
            val code = tried { pictureCodes.read(shot.image) }
            val coded = code?.let { tried { hitFor(it) } }
            if (coded != null && code is InboxPictureCode.Tide) {
                // A share card: the code names its song, and the words beside it are its lyrics or notes.
                show { it.copy(hits = listOf(coded), looking = false) }
                return@launch
            }
            if (coded != null) show { it.copy(hits = listOf(coded)) }
            val look = lookAtPicture?.let { read -> tried { read(shot.image) } }
            val active = activeProfileId.value
            val source = activeSource.value
            val hits = listOfNotNull(coded) + look?.songs.toShow().map { typedHit(it, active, source, shot.origin) }
            show { it.copy(hits = hits, looking = false, failed = hits.isEmpty() && look?.unreached == true, look = look) }
        }
    }

    /** → beside 保存: the photo as a print with what was found under it. It is not kept by this. */
    fun openShotPage() = _sheet.update { it.copy(shot = it.shot?.copy(page = true)) }

    /** Back from the print to the photo. */
    fun closeShotPage() = _sheet.update { it.copy(shot = it.shot?.copy(page = false)) }

    /** 保存 (or a picked picture with no code): the picture goes in, with the songs found so far, and flies to its place. */
    fun saveShot() {
        val shot = _sheet.value.shot ?: return
        if (_sheet.value.leaving) return
        pictureJob?.cancel()
        saving = shot.image
        leaveSheet()
        viewModelScope.launch {
            val kept = try {
                keepPhoto?.invoke(shot.image, shot.origin, shot.look) ?: keepImages?.invoke(listOf(shot.image), shot.origin)?.firstOrNull()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
            shot.discard()
            val waiting = _sheet.value.leaving && _sheet.value.shot?.image === shot.image
            if (kept is InboxImages.Imported.Kept) {
                if (waiting) land(kept.entryId, pictureHit(kept))
            } else {
                notices.post(AppNotice(UiText.Res(R.string.inbox_drop_kept_failed)))
                if (waiting) closeSheet()
            }
        }
    }

    /** The photo on its way in: its file goes once it is copied, not when the panel closes. */
    private var saving: InboxImages.SharedImage? = null

    private fun pictureHit(kept: InboxImages.Imported.Kept) = InboxHitUi(
        key = PICTURE_KEY,
        kind = InboxKind.Image,
        title = "",
        line = "",
        coverUrl = kept.filePath,
        inInbox = false,
        draft = InboxDraft(kind = InboxKind.Image, title = "", artist = "", origin = InboxOrigin.Picked),
    )

    private fun ShareToInboxState.Kept.asHit() = InboxHitUi(
        key = KEPT_KEY,
        kind = kind,
        title = title.orEmpty(),
        line = artist.orEmpty(),
        coverUrl = artworkUrl,
        inInbox = alreadyListed,
        draft = InboxDraft(kind = kind, title = title.orEmpty(), artist = artist.orEmpty(), origin = InboxOrigin.Link),
    )

    /** The pasted link has shown what it is: it flies to its place. */
    fun leaveWithLink() {
        val sheet = _sheet.value
        val kept = sheet.shared as? ShareToInboxState.Kept ?: return
        if (sheet.mode == InboxSheetMode.Link && !sheet.leaving) leaveWith(kept.entryId, kept.asHit())
    }

    /** A link in a QR code: what it names, or (its page not read) the link itself, which is read again once kept. */
    private fun linkHit(text: String, metadata: MusicLinkMetadata?): InboxHitUi {
        val link = YoinMusicLinkParser.findFirst(text)
        val kind = when (metadata?.kind ?: link?.kind) {
            YoinMusicLinkKind.Album -> InboxKind.Album
            YoinMusicLinkKind.Artist -> InboxKind.Artist
            YoinMusicLinkKind.Playlist -> InboxKind.Playlist
            else -> InboxKind.Song
        }
        val title = metadata?.title?.takeIf(String::isNotBlank) ?: link?.canonicalUrl ?: text
        return InboxHitUi(
            key = "link:$text",
            kind = kind,
            title = title.removePrefix("https://"),
            line = metadata?.artist.orEmpty(),
            coverUrl = metadata?.artworkUrl,
            inInbox = false,
            draft = InboxDraft(kind = kind, title = title, artist = metadata?.artist.orEmpty(), origin = InboxOrigin.Link),
            link = text,
        )
    }

    /**
     * A barcode read off an album ([origin]: the picture's, a photo or 选图片's pick): its release, as an album to add.
     * MusicBrainz not reached (offline, timed out, a server error) is no "no album": [InboxBarcodeState.Failed], with
     * 重试 ([retryBarcode]).
     */
    fun onBarcode(code: String, origin: InboxOrigin? = _sheet.value.barcodeOrigin) {
        barcodeJob?.cancel()
        _sheet.update { it.copy(mode = InboxSheetMode.Barcode, barcode = InboxBarcodeState.Looking(code), barcodeOrigin = origin) }
        barcodeJob = viewModelScope.launch {
            val next = try {
                val release = barcodeLookup(code)
                if (release == null) InboxBarcodeState.None(code) else InboxBarcodeState.Found(code, barcodeHit(code, release))
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                InboxBarcodeState.Failed(code)
            }
            _sheet.update { it.copy(barcode = next) }
        }
    }

    /** 重试 after MusicBrainz couldn't be reached: the same code looked up again. */
    fun retryBarcode() {
        val failed = _sheet.value.barcode as? InboxBarcodeState.Failed ?: return
        onBarcode(failed.code)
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

    /**
     * The Inbox widget's 识别歌曲 (YOI-63): the sheet opens and goes straight to listening (or the microphone's
     * rationale) once recognition is known to be available; where it isn't, the sheet stays on its ways in.
     */
    fun openToIdentify(micGranted: Boolean) {
        openSheet()
        val recognition = recognition ?: return
        viewModelScope.launch {
            availabilityJob?.join()
            if (!_sheet.value.canRecognize) {
                val available = recognition.isAvailable()
                _sheet.update { it.copy(canRecognize = available) }
            }
            val sheet = _sheet.value
            if (sheet.open && sheet.mode == InboxSheetMode.Pick) identify(micGranted)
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
            land(result.entryId, found.hit)
        }
    }

    /** The found song has flown into its row (or, with reduced motion, simply appeared): the sheet closes. */
    fun onLandingFlown() {
        if (_landing.value?.landed == true) return
        _landing.update { it?.copy(landed = true) }
        _recognizeEvents.tryEmit(InboxRecognizeEvent.Landed)
        // Opened again while it flew: that one stays.
        if (_sheet.value.leaving || _sheet.value.recognize is InboxRecognizeState.Adding) closeSheet()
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
    private fun songCover(song: ImageSong, active: String?, source: MusicSource?): String? =
        when (val ref = song.coverKey?.let(CoverRef::fromStorageKey)) {
            is CoverRef.Url -> ref.url
            null -> null
            else -> ref.takeIf { song.profileId == active }?.let { source?.resolveCoverUrl(it, COVER_PX) }
        }

    /** A public cover, else one the account in use can draw (a Subsonic cover id from that account). */
    private fun coverUrl(entry: InboxEntry, active: String?, source: MusicSource?): String? =
        entry.artworkUrl ?: entry.coverKey
            ?.takeIf { entry.coverProfileId == active }
            ?.let(CoverRef::fromStorageKey)
            ?.let { source?.resolveCoverUrl(it, ENTRY_COVER_PX) }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = InboxViewModel(container) as T
    }

    internal companion object {
        const val COVER_PX = 256

        /** An entry's cover: the wall draws it up to two squares wide, the opened card right across. One address for both. */
        const val ENTRY_COVER_PX = 1024

        /** At most this many of the songs typed words name are listed. */
        const val MAX_TEXT_HITS = 5

        /** The last plus turns into its check before the panel goes. */
        const val ALL_IN_MS = 420L

        /** [InboxHitUi.key] of a kept picture, and of a kept link or file: where in the panel it flies from. */
        const val PICTURE_KEY = "picture"
        const val KEPT_KEY = "kept"

        /** How long typing rests before the pictures' words are asked. */
        const val SEARCH_SETTLE_MS = 150L

        /** 听不太清: the level counts as near silence below this, for this long (and clears from the next). */
        const val QUIET_LEVEL = .05f
        const val QUIET_CLEAR_LEVEL = .1f
        const val QUIET_HINT_MS = 4_500L

        /** A beat past the archive's Undo before a file's copy goes. */
        const val SWEEP_AFTER_UNDO_MS = 1_000L

        /** Undo beside the add button (owner: five seconds). */
        const val UNDO_MS = 5_000L

        /** The held write waits this much longer than the pill shows, so a last-moment tap is still in time. */
        const val UNDO_SLACK_MS = 1_000L
    }
}

private fun pasteProblemOf(reason: ShareToInboxState.Refused.Reason): InboxPasteProblem = when (reason) {
    ShareToInboxState.Refused.Reason.OwnServer -> InboxPasteProblem.OwnServer
    ShareToInboxState.Refused.Reason.NeedsPublicShare -> InboxPasteProblem.NeedsPublicShare
    ShareToInboxState.Refused.Reason.ShareExpired -> InboxPasteProblem.ShareExpired
    ShareToInboxState.Refused.Reason.NotAudio, ShareToInboxState.Refused.Reason.NotImage, ShareToInboxState.Refused.Reason.FileUnreadable -> InboxPasteProblem.NoLink
}

/** [text] as a song list for the confirm page; null when it doesn't read as one (fewer than two songs). */
internal fun textListDraft(text: String): InboxTextListDraft? {
    val list = YoinCopiedTextReader.split(text, YoinTextSongRule.Auto)
    if (!list.isList) return null
    return InboxTextListDraft(name = list.title, text = CopiedText.of(text, list, YoinTextSongRule.Auto))
}

/** The songs taken, as a playlist entry keeps them. */
internal fun InboxTextListDraft.tracks(): List<InboxPlaylistTrack> =
    songs.map { InboxPlaylistTrack(title = it.title.orEmpty(), artists = listOfNotNull(it.artist)) }

/** 下载到手机文件 for [entryId]: the name the file picker suggests. */
data class InboxDownloadRequest(val entryId: String, val fileName: String)
