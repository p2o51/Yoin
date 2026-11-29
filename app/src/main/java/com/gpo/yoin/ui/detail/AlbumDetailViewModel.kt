package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.component.aiProviderNameText
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumLinkOption
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookLinked
import com.gpo.yoin.data.album.AlbumScrapbookQuery
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.album.AlbumScrapbookTrackKey
import com.gpo.yoin.data.album.toAlbumCopy
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.albumArtistLinks
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.data.repository.AlbumSavedState
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinkMatch
import com.gpo.yoin.shared.albumlink.AlbumLinkTrack
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.FavoriteGlyph
import com.gpo.yoin.ui.component.diagnosticReport
import com.gpo.yoin.ui.component.toUserMessageText
import com.gpo.yoin.ui.memories.ResolvedMemoryTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModel(
    private val albumId: String,
    private val repository: YoinRepository,
    // Scores, notes, questions and plays for this album (live). Page 1's Avg. / emblem and page 2 read it.
    private val scrapbookSource: AlbumScrapbookSource = AlbumScrapbookSource.None,
    // The player, for "play from this note" on page 2 (null in tests that don't care).
    private val playback: AlbumScrapbookPlayback? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    // The user's own name for the album's Memory (page 2's title; null in tests that don't care).
    private val memoryTitleStore: AlbumMemoryTitleStore? = null,
    // Page 2's title, live, from the resolver Memories and Home share (user > AI; none over the album name).
    private val memoryTitles: (MediaId) -> Flow<ScrapTitle?> = { flowOf(null) },
    // Album links (the scrapbook's hint, ▾ 链接到… / 取消链接); null where the host has none (previews, tests).
    private val albumLinks: AlbumLinkStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow<AlbumDetailUiState>(AlbumDetailUiState.Loading)
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    // Debug-only: `detail.content` marks the first Content only. Declared before
    // init, whose load can publish a mem-cached Content synchronously.
    private var perfContentMarked = false

    private var albumSongs: List<Track> = emptyList()
    private var loadedAlbum: Album? = null

    /** The album's tracks as fetched: the baseline under each row's heart (YoinRepository.observeFavoriteStates). */
    private val favoriteBase = MutableStateFlow<List<Track>>(emptyList())

    /** Heart taps whose write is still out; the row shows one at once. Each tap is its own token. */
    private val pendingFavoriteTaps = MutableStateFlow<Map<MediaId, PendingFavoriteTap>>(emptyMap())

    private class PendingFavoriteTap(val favorite: Boolean)

    /**
     * Each row's heart as shown; its quiet flips count Spotify's late answers
     * and the page catching up with what Yoin knew as it opened (FavoriteGlyph).
     */
    private val favoriteGlyphs = HashMap<MediaId, FavoriteGlyph>()

    /**
     * Rows whose heart has caught up with what Yoin knew as the page opened,
     * having been drawn from the album's own flags (a cached album's may be
     * days old): every state from here goes through [FavoriteGlyph.next]. A
     * row settles on the first state that isn't the user's to correct its
     * flag while the page's opening check is out — quietly
     * ([FavoriteGlyph.settle]) — on its first state of any kind once that
     * check is back (quietly too, if it corrects the flag), or on the user's
     * own change (a tap here, a write out from Now Playing), which animates.
     */
    private val favoriteSettledRows = HashSet<MediaId>()

    /**
     * Rows whose every state so far, with the page's opening check out,
     * agreed with the flag the row was drawn from: nothing caught up on yet.
     * Settled as that check comes back, so a later library sync animates.
     */
    private val favoriteCatchingUpRows = HashSet<MediaId>()

    /**
     * The page's opening check ([YoinRepository.refreshFavoriteStates]) while
     * it is out, a token per load; null once it is back. It bounds how long
     * the rows may still be catching up.
     */
    private var favoriteOpeningCheck: Any? = null

    /** The album's rating row as Room last reported it (its NeoDB dirty flags drive [neoDb]). */
    private var ratingRow: AlbumRating? = null

    private val _neoDb = MutableStateFlow(AlbumNeoDbSync.Unknown)

    /** Where NeoDB stands for this album — the rate sheet's quiet last line (owner R3, 2026-10-06). */
    val neoDb: StateFlow<AlbumNeoDbSync> = _neoDb.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)

    /** One-line notices for the window's snackbar (a failed NeoDB sync). */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()
    private val albumTrackIds = MutableStateFlow<List<MediaId>>(emptyList())

    val notedSongIds: StateFlow<Set<String>> = albumTrackIds
        .flatMapLatest(repository::observeTracksWithNotes)
        .map { ids -> ids.mapTo(linkedSetOf(), MediaId::toString) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Tracks with an Apple Music library write in flight; keyed by the track id string. */
    private val workingLibraryTrackIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The latest scrapbook read; null until the album has loaded and Room answered once (or the read
     * failed, when it becomes the empty read so page 2 never waits on it — see the collector).
     */
    private val scrapbookData = MutableStateFlow<AlbumScrapbookData?>(null)

    /** Gemini's work in flight from page 2 (declared before [scrapbook], which reads it). */
    private val scrapGemini = MutableStateFlow(ScrapGemini())

    // ---- album links (owner 2026-11-29: a smart hint first, then manual linking; :shared AlbumLinks)

    /** This album as the link rules weigh it; null until it has loaded. */
    private val linkSelf = MutableStateFlow<LinkSelf?>(null)

    private class LinkSelf(val id: MediaId, val copy: AlbumCopy, val titles: List<String>) {
        val ref = AlbumRef(id.provider, id.rawId)
    }

    /**
     * The active account's pairs in this album's provider (live); null until first read, so page 2 waits for them
     * rather than flashing the unlinked page (no store: nothing to wait for).
     */
    private val linkEdges = MutableStateFlow<List<AlbumLinkEdge>?>(if (albumLinks == null) emptyList() else null)

    /** The albums with records the hint and the picker choose from; null until read. */
    private val linkOptions = MutableStateFlow<List<AlbumLinkOption>?>(null)

    /** This album's own score / review row (not a linked copy's): the hint asks only on an album without one. */
    private val ownRating = MutableStateFlow<AlbumRating?>(null)

    /** The linked copies' names, for the page's "also showing" line. */
    private val linkedNames = MutableStateFlow<List<String>>(emptyList())

    /** The copies this album is linked to. */
    private val linkedIds: Flow<List<MediaId>> = combine(linkSelf, linkEdges.filterNotNull()) { self, edges ->
        self?.let { AlbumLinks.linkedTo(edges, it.ref).map { ref -> MediaId(ref.provider, ref.albumId) } }.orEmpty()
    }.distinctUntilChanged()

    /** Whether the album is linked to another copy: ▾ adds 取消链接. */
    val albumLinked: StateFlow<Boolean> = linkedIds.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Whether ▾ offers 链接到… (an account and a loaded album). */
    val canLinkAlbum: StateFlow<Boolean> = linkSelf.map { it != null && albumLinks != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * The hint (a dashed card on page 2): this album holds nothing of the listener's — no score, review, note,
     * album note, question or play — it is linked to nothing, and another album with records looks like the same
     * release ([AlbumLinks.suggest]: likely same, same name and artist, or the same songs). Null otherwise.
     */
    private val linkHint: Flow<AlbumLinkHint?> = combine(
        linkSelf,
        scrapbookData,
        ownRating,
        linkEdges,
        linkOptions,
    ) { self, data, own, edges, options ->
        if (self == null || data == null || options == null || edges == null) return@combine null
        val ownEmpty = !data.ownHasRecords && data.linked.isEmpty() &&
            (own == null || (own.rating <= 0f && own.review.isNullOrBlank()))
        if (!ownEmpty || AlbumLinks.linkedTo(edges, self.ref).isNotEmpty()) return@combine null
        val pick = AlbumLinks.suggest(self.ref, self.copy, self.titles, options.map { it.candidate }, edges)
            ?: return@combine null
        val option = options.first { it.candidate.ref == pick.candidate.ref }
        AlbumLinkHint(
            albumId = option.id.toString(),
            name = option.name,
            artist = option.artist,
            year = option.year,
            notes = option.counts.notes,
            ratings = option.counts.ratings,
            plays = option.counts.plays,
        )
    }.distinctUntilChanged()

    private val _linkPicker = MutableStateFlow<AlbumLinkPickerQuery?>(null)

    /** The 链接到… picker; null while closed. */
    val linkPicker: StateFlow<AlbumLinkPickerState?> = combine(
        _linkPicker,
        linkSelf,
        linkEdges,
        linkOptions,
    ) { open, self, edgeRows, options ->
        if (open == null || self == null) return@combine null
        val edges = edgeRows.orEmpty()
        if (options == null) return@combine AlbumLinkPickerState(query = open.query, loading = true)
        val byRef = options.associateBy { it.candidate.ref }
        val rows = AlbumLinks.pickerRows(self.ref, self.copy, self.titles, options.map { it.candidate }, edges, open.query)
            .mapNotNull { pick ->
                val option = byRef[pick.candidate.ref] ?: return@mapNotNull null
                AlbumLinkPickerRow(
                    albumId = option.id.toString(),
                    name = option.name,
                    artist = option.artist,
                    year = option.year,
                    coverUrl = option.coverKey?.let(CoverRef::fromStorageKey)
                        ?.let { repository.resolveCoverUrl(it, com.gpo.yoin.data.model.CoverSizes.rowPx) },
                    notes = option.counts.notes,
                    ratings = option.counts.ratings,
                    plays = option.counts.plays,
                    likely = pick.match != AlbumLinkMatch.Other,
                )
            }
        AlbumLinkPickerState(query = open.query, loading = false, rows = rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private data class AlbumLinkPickerQuery(val query: String)

    /**
     * Page 2 (the scrapbook), rebuilt whenever the album content or its data moves. Pure
     * ([buildAlbumScrapbook]), so an unrelated Content change (a library check) rebuilds to an equal
     * book and is dropped here.
     */
    val scrapbook: StateFlow<AlbumScrapbookUiState> = combine(
        _uiState.filterIsInstance<AlbumDetailUiState.Content>(),
        scrapbookData.filterNotNull(),
        // Never holds page 2 back: no title until the resolver answers.
        (MediaId.parseOrNull(albumId)?.let(memoryTitles) ?: flowOf(null)).onStart { emit(null) },
        scrapGemini.map { it.albumAbout }.distinctUntilChanged(),
        combine(linkHint.onStart { emit(null) }, linkedNames) { hint, names -> hint to names },
    ) { content, data, title, aboutPending, (hint, names) ->
        buildAlbumScrapbook(
            content,
            data,
            clock(),
            title = title,
            aboutPending = aboutPending,
            linkHint = hint,
            linkedNames = names.takeIf { data.linked.isNotEmpty() }.orEmpty(),
        )
    }
        .distinctUntilChanged()
        .map<AlbumScrapbook, AlbumScrapbookUiState> { book -> AlbumScrapbookUiState.Ready(book) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlbumScrapbookUiState.Loading)

    private var seekJob: Job? = null

    /** Page 2's timed lyrics per song, read once per visit (the Note tab of a track sheet). Main thread. */
    private val scrapLyricsCache = HashMap<String, ScrapLyrics>()
    private val scrapEvents = MutableSharedFlow<ScrapEvent>(extraBufferCapacity = 4)

    /** Notes deleted from page 2, as they were, for Undo ([ScrapEdit.RestoreNote]). Main thread. */
    private val deletedScrapNotes = HashMap<String, Deferred<SongNote?>>()
    private val deletedAlbumNotes = HashMap<String, Deferred<AlbumNote?>>()

    /** What page 2's track sheet reads besides the book: lyrics, Gemini's work and what came of it. */
    val scrapFeeds = ScrapSheetFeeds(
        lyrics = ::scrapLyrics,
        gemini = scrapGemini.asStateFlow(),
        events = scrapEvents.asSharedFlow(),
    )

    init {
        loadAlbum()
        observeFavoriteStates()
        observeLibraryMembership()
    }

    fun getAlbumSongs(): List<Track> = albumSongs

    /** Debug-only `detail.content`: the first Content this VM publishes (docs/perf/yoinperf-logging.md). */
    private fun markPerfContent(resolvedId: String) {
        if (!YoinPerf.enabled || perfContentMarked) return
        perfContentMarked = true
        YoinPerf.mark(
            "detail.content",
            "kind" to "album",
            "id" to albumId,
            // Apple Music folds a library id onto its catalog album: detail.visible carries this one.
            "resolved" to resolvedId.takeIf { it != albumId }
        )
    }

    fun retry() {
        _uiState.value = AlbumDetailUiState.Loading
        loadAlbum()
    }

    private fun loadAlbum() {
        viewModelScope.launch {
            try {
                val parsedAlbumId = MediaId.parse(albumId)
                repository.awaitActiveSource(DETAIL_SOURCE_WAIT_MS)
                val album = repository.getAlbum(parsedAlbumId)
                if (album == null) {
                    _uiState.value = AlbumDetailUiState.Error(UiText.Res(R.string.detail_album_error_not_found))
                    return@launch
                }
                loadedAlbum = album
                albumSongs = album.tracks.applyFavoriteOverrides(repository.favoriteOverrides.value)
                favoriteGlyphs.clear()
                favoriteSettledRows.clear()
                favoriteCatchingUpRows.clear()
                val openingCheck = Any()
                favoriteOpeningCheck = openingCheck
                albumSongs.forEach { track -> favoriteGlyphs[track.id] = FavoriteGlyph(track.isStarred) }
                albumTrackIds.value = albumSongs.map(Track::id)
                // The visit row feeds Home's activity and the widgets, not this page:
                // Content doesn't wait on the Room insert.
                launch { repository.recordAlbumVisit(album) }
                // The album's own artist page, or the one its tracks agree on (Apple Music can leave it off).
                val artistLinks = albumArtistLinks(album).mapNotNull { credit ->
                    credit.id?.let { AlbumArtistLink(name = credit.name, id = it.toString()) }
                }
                _uiState.value = AlbumDetailUiState.Content(
                    albumId = album.id.toString(),
                    albumName = album.name,
                    albumVersion = album.version,
                    albumExplicit = album.isExplicit,
                    releaseType = album.releaseType,
                    artistName = album.artist.orEmpty(),
                    artistId = artistLinks.firstOrNull()?.id,
                    artistLinks = artistLinks,
                    coverArtId = CoverRef.toStorageKey(album.coverArt),
                    coverArtUrl = album.coverArt?.let { repository.resolveCoverUrl(it, com.gpo.yoin.data.model.CoverSizes.heroPx) },
                    year = album.year,
                    releaseDate = album.releaseDate,
                    recordLabels = album.recordLabels,
                    originalReleaseDate = album.originalReleaseDate,
                    editorialNotes = album.editorialNotes,
                    songCount = album.songCount,
                    totalDuration = album.durationSec,
                    // Membership was seeded by the load itself (before Content existed), so
                    // read it here; observeLibraryMembership only sees later changes.
                    songs = albumSongs.map { song -> song.toAlbumSong(album.artist) }
                        .withLibraryMembership(repository.trackLibraryStates.first(), workingLibraryTrackIds.value),
                )
                markPerfContent(album.id.toString())

                // The rows follow the favorite state from here on — until this
                // check is back, the first state correcting a heart drawn from a
                // stale flag flips it quietly — and Spotify is asked about likes
                // its 200-track mirror can't show: one batched check after the
                // page is out, whose answer flips hearts quietly.
                // The album's own saved state (the ▾ menu's library row) rides
                // the same check when its saved-albums mirror doesn't have it.
                favoriteBase.value = album.tracks
                observeAlbumSaved(album.id)
                launch {
                    try {
                        repository.refreshFavoriteStates(album.tracks, album = album)
                    } finally {
                        if (favoriteOpeningCheck === openingCheck) endFavoriteCatchUp()
                    }
                }

                // 观察 album_ratings，把持久化状态 merge 回 Content —— 用户在
                // 别处（Memory / 以后的 NeoDB 拉取）改了评分 / 评论时，打开
                // AlbumDetail 要看到最新值。pull-from-NeoDB 之后这条 flow 也会
                // 自动刷到新结果。
                // Album links: this album as the rules weigh it, and the account's pairs, live.
                linkSelf.value = LinkSelf(
                    id = album.id,
                    copy = album.toAlbumCopy(),
                    titles = album.tracks.mapNotNull { it.title?.takeIf(String::isNotBlank) },
                )
                albumLinks?.let { store ->
                    launch { store.observeEdges(album.id.provider).collect { linkEdges.value = it } }
                }

                // 观察 album_ratings，把持久化状态 merge 回 Content —— 用户在
                // 别处（Memory / 以后的 NeoDB 拉取）改了评分 / 评论时，打开
                // AlbumDetail 要看到最新值。pull-from-NeoDB 之后这条 flow 也会
                // 自动刷到新结果。A linked copy's score and review show where this album has none (new writes
                // still go to this album: the rate sheet saves only what is typed here).
                launch {
                    combine(repository.observeAlbumRating(parsedAlbumId), linkedMarks()) { own, linked -> own to linked }
                        .collect { (rating, linked) ->
                            ratingRow = rating
                            ownRating.value = rating
                            val current = _uiState.value as? AlbumDetailUiState.Content
                                ?: return@collect
                            val ownReview = rating?.review?.takeIf(String::isNotBlank)
                            val shownReview = ownReview ?: linked.review.orEmpty()
                            // 只在 review 没有未保存编辑时同步下游 review；
                            // 保护用户当前正在输入的草稿不被覆盖。
                            val nextReview = if (current.reviewHasUnsavedEdits) current.userReview else shownReview
                            _uiState.value = current.copy(
                                userRating = rating?.rating?.takeIf { it > 0f } ?: linked.rating,
                                userReview = nextReview,
                                userReviewAt = if (ownReview != null) rating.reviewUpdatedAt else linked.reviewAt,
                                reviewHasUnsavedEdits = current.reviewHasUnsavedEdits && nextReview != shownReview,
                            )
                            refreshNeoDbLine()
                        }
                }

                // 单曲均分、评过分的曲目、专辑级 last-play 和第二页的手帐都读同一条
                // 活的 Room 流：在 NP 里改分 / 写笔记 / 提问之后，两页都跟着更新。
                val query = AlbumScrapbookQuery(
                    albumId = album.id,
                    albumName = album.name,
                    tracks = albumSongs.map { track ->
                        AlbumScrapbookTrackKey(
                            id = track.id,
                            title = track.title.orEmpty(),
                            artist = track.artist.orEmpty(),
                        )
                    },
                )
                launch {
                    // A linked copy is read like this album and laid onto its tracks (AlbumScrapbookLinked).
                    linkedIds
                        .mapLatest { ids -> ids.map { id -> linkedQuery(album, id) } }
                        .onEach { linked -> linkedNames.value = linked.mapNotNull { it.albumName.takeIf(String::isNotBlank) } }
                        .flatMapLatest { linked -> scrapbookSource.observe(query.copy(linked = linked)) }
                        .retryWhen { cause, attempt ->
                            // Page 2 must not sit in Loading on a failed read: with nothing read yet it
                            // shows the empty / sparse book; after a good read it keeps those values (page
                            // 1 keeps its signals too). The retried read's next emission replaces them.
                            if (scrapbookData.value == null) scrapbookData.value = AlbumScrapbookData.Empty
                            val retry = attempt < SCRAPBOOK_MAX_RETRIES
                            val next = if (retry) "retrying" else "giving up"
                            Log.w(TAG, "Album scrapbook read failed (attempt ${attempt + 1}); $next", cause)
                            if (retry) delay(scrapbookRetryDelayMs(attempt))
                            retry
                        }
                        // Gave up (logged above): page 2 stays on what it shows; never crash the page.
                        .catch { }
                        .collect { data ->
                            scrapbookData.value = data
                            mergeRatingSummary(data)
                        }
                }
                // The hint's candidates: read once this album turns out to hold nothing of the listener's.
                launch {
                    val first = scrapbookData.filterNotNull().first()
                    if (!first.ownHasRecords) loadLinkOptions()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Album load failed for $albumId", e)
                _uiState.value = AlbumDetailUiState.Error(
                    e.toDetailMessage(R.string.detail_album_error_load),
                    diagnostics = e.diagnosticReport(),
                )
            }
        }
    }

    // ---- album links

    /** A linked copy as the scrapbook reads it: its tracks (cached path) and which of this album's each is. */
    private suspend fun linkedQuery(album: Album, id: MediaId): AlbumScrapbookLinked {
        val other = try {
            repository.getAlbum(id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read linked album $id", e)
            null
        }
        val tracks = other?.tracks.orEmpty()
        val map = AlbumLinks.mapTracks(
            current = album.tracks.map { it.toLinkTrack() },
            other = tracks.map { it.toLinkTrack() },
        )
        val byId = (album.tracks + tracks).associateBy { it.id.toString() }
        return AlbumScrapbookLinked(
            albumId = id,
            albumName = other?.name.orEmpty(),
            tracks = tracks.map { track ->
                AlbumScrapbookTrackKey(id = track.id, title = track.title.orEmpty(), artist = track.artist.orEmpty())
            },
            trackMap = map.entries.mapNotNull { (from, to) ->
                val a = byId[from]?.id ?: return@mapNotNull null
                val b = byId[to]?.id ?: return@mapNotNull null
                a to b
            }.toMap(),
        )
    }

    private class LinkedMarks(val rating: Float? = null, val review: String? = null, val reviewAt: Long? = null)

    /** The linked copies' album score and review (the first copy that has each), live. */
    private fun linkedMarks(): Flow<LinkedMarks> = linkedIds.flatMapLatest { ids ->
        if (ids.isEmpty()) {
            flowOf(LinkedMarks())
        } else {
            combine(ids.map(repository::observeAlbumRating)) { rows ->
                val reviewed = rows.firstOrNull { !it?.review.isNullOrBlank() }
                LinkedMarks(
                    rating = rows.firstNotNullOfOrNull { row -> row?.rating?.takeIf { it > 0f } },
                    review = reviewed?.review,
                    reviewAt = reviewed?.reviewUpdatedAt,
                )
            }
        }
    }

    private fun loadLinkOptions() {
        val store = albumLinks ?: return
        val provider = linkSelf.value?.id?.provider ?: return
        viewModelScope.launch {
            linkOptions.value = try {
                store.options(provider)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read the albums to link", e)
                emptyList()
            }
        }
    }

    /** ▾ 链接到…: open the picker (its list is read fresh each time). */
    fun openLinkPicker() {
        if (albumLinks == null || linkSelf.value == null) return
        _linkPicker.value = AlbumLinkPickerQuery("")
        loadLinkOptions()
    }

    fun setLinkPickerQuery(query: String) {
        _linkPicker.update { it?.copy(query = query) }
    }

    fun closeLinkPicker() {
        _linkPicker.value = null
    }

    /** Link this album to [otherId] (a picker row, or the hint's 链接起来). */
    fun linkTo(otherId: String) {
        val store = albumLinks ?: return
        val self = linkSelf.value?.id ?: return
        val other = MediaId.parseOrNull(otherId) ?: return
        _linkPicker.value = null
        viewModelScope.launch {
            runCatching { store.link(self, other) }
                .onSuccess { _messages.tryEmit(UiText.Res(R.string.detail_album_link_done)) }
                .onFailure { Log.w(TAG, "Couldn't link $self to $other", it) }
        }
    }

    /** ▾ 取消链接: this album leaves its group (the other copies keep their own records, as always). */
    fun unlinkAlbum() {
        val store = albumLinks ?: return
        val self = linkSelf.value?.id ?: return
        viewModelScope.launch {
            runCatching { store.unlink(self) }
                .onSuccess { _messages.tryEmit(UiText.Res(R.string.detail_album_unlink_done)) }
                .onFailure { Log.w(TAG, "Couldn't unlink $self", it) }
        }
    }

    private fun dismissLinkHint(otherId: String) {
        val store = albumLinks ?: return
        val self = linkSelf.value?.id ?: return
        val other = MediaId.parseOrNull(otherId) ?: return
        viewModelScope.launch { runCatching { store.dismiss(self, other) } }
    }

    /**
     * The row's trailing control. Providers with favorites toggle the heart; a
     * library-add provider (Apple Music) adds the song to the user's library instead —
     * the row renders a check, not a heart, and there is no removal.
     */
    fun toggleStar(songId: String) {
        val track = albumSongs.find { it.id.toString() == songId } ?: return
        val features = ServiceFeatureCatalog.forProvider(track.id.provider)
        if (!features.supportsFavorites && features.supportsLibraryAdd) {
            addToLibrary(track)
            return
        }
        val target = !(favoriteGlyphs[track.id]?.favorite ?: track.isStarred)
        // The row shows the tap at once (Subsonic's write only lands with the
        // server's answer). When the write ends the repository's state takes
        // over: the same heart once it landed, the old one back if it failed.
        val tap = PendingFavoriteTap(target)
        pendingFavoriteTaps.update { taps -> taps + (track.id to tap) }
        viewModelScope.launch {
            try {
                repository.setFavorite(track, favorite = target)
            } finally {
                pendingFavoriteTaps.update { taps -> if (taps[track.id] === tap) taps - track.id else taps }
            }
        }
    }

    /**
     * The page is on screen again (its Activity or pane resumed): asks Spotify
     * about the rows once more — a like made in the Spotify app meanwhile shows
     * here. The repository asks about a track at most every 30 s.
     */
    fun onResumed() {
        val tracks = favoriteBase.value.takeIf { it.isNotEmpty() } ?: return
        viewModelScope.launch { repository.refreshFavoriteStates(tracks, album = loadedAlbum) }
    }

    private var albumSavedJob: Job? = null

    /**
     * The ▾ menu's library row follows the album's saved state: none where the
     * service can't save albums, nor while nothing says whether this one is
     * saved ([AlbumSavedState.Unknown]) — the row comes in with the answer.
     */
    private fun observeAlbumSaved(albumId: MediaId) {
        albumSavedJob?.cancel()
        albumSavedJob = viewModelScope.launch {
            repository.observeAlbumSaved(albumId).collect { state ->
                val saved = state.savedOrNull
                val current = _uiState.value as? AlbumDetailUiState.Content ?: return@collect
                if (current.librarySaved != saved) _uiState.value = current.copy(librarySaved = saved)
            }
        }
    }

    /**
     * The ▾ menu's Save to library / Remove from library. The row flips at
     * once (the repository's write in flight); a failed write flips it back
     * and says why on the window's snackbar.
     */
    fun toggleLibrarySaved() {
        val album = loadedAlbum ?: return
        val saved = (_uiState.value as? AlbumDetailUiState.Content)?.librarySaved ?: return
        val target = !saved
        viewModelScope.launch {
            repository.setAlbumSaved(album, target).onFailure { error ->
                Log.w(TAG, "Album ${if (target) "save" else "removal"} failed for ${album.id}", error)
                _messages.tryEmit(
                    error.toLibrarySaveMessage(
                        if (target) R.string.detail_album_save_failed else R.string.detail_album_remove_failed
                    )
                )
            }
        }
    }

    /** Folds the repository's favorite state, the taps still out on top, into the rows. */
    private fun observeFavoriteStates() {
        viewModelScope.launch {
            combine(
                favoriteBase.flatMapLatest { tracks -> repository.observeFavoriteStates(tracks) },
                pendingFavoriteTaps
            ) { states, taps -> states to taps }
                .collect { (states, taps) -> applyFavoriteStates(states, taps) }
        }
    }

    private fun applyFavoriteStates(states: Map<MediaId, FavoriteState>, taps: Map<MediaId, PendingFavoriteTap>) {
        val current = _uiState.value as? AlbumDetailUiState.Content ?: return
        albumSongs = albumSongs.map { track ->
            // A tap carries the newest answer the repository has, so one that
            // comes in while the write is out is seen as it lands: a failed
            // write falling back to it is the rollback, not a late answer.
            val tap = taps[track.id]
            val answeredAtMs = states[track.id]?.answeredAtMs ?: 0L
            val state = tap?.let { FavoriteState(it.favorite, fromUser = true, answeredAtMs = answeredAtMs) }
                ?: states[track.id]
                ?: return@map track
            val shown = favoriteGlyphs[track.id] ?: FavoriteGlyph(track.isStarred)
            val glyph = when {
                track.id in favoriteSettledRows -> shown.next(state)
                // The user's own change — a tap here, a write still out from
                // Now Playing — is no catching up: it animates as ever.
                tap != null || (state.fromUser && track.id in repository.favoriteOverrides.value) -> {
                    settleFavoriteRow(track.id)
                    shown.next(state)
                }
                // The page catching up with what Yoin knew as it opened: the first
                // state to correct the row's flag while the opening check is out
                // (the mirror, a library sync landing, a like written before the
                // page opened), or its first state at all once the check is back.
                favoriteOpeningCheck == null || state.isStarred != shown.favorite -> {
                    settleFavoriteRow(track.id)
                    shown.settle(state)
                }
                else -> {
                    favoriteCatchingUpRows += track.id
                    shown.settle(state)
                }
            }
            favoriteGlyphs[track.id] = glyph
            if (track.isStarred == glyph.favorite) track else track.copy(isStarred = glyph.favorite)
        }
        _uiState.value = current.copy(
            songs = current.songs.map { song ->
                val glyph = MediaId.parseOrNull(song.id)?.let(favoriteGlyphs::get) ?: return@map song
                song.copy(isStarred = glyph.favorite, favoriteQuietFlips = glyph.quietFlips)
            }
        )
    }

    private fun settleFavoriteRow(id: MediaId) {
        favoriteSettledRows += id
        favoriteCatchingUpRows -= id
    }

    /** The page's opening check is back: no row is catching up any more. */
    private fun endFavoriteCatchUp() {
        favoriteOpeningCheck = null
        favoriteSettledRows += favoriteCatchingUpRows
        favoriteCatchingUpRows.clear()
    }

    private fun addToLibrary(track: Track) {
        val songId = track.id.toString()
        if (songId in workingLibraryTrackIds.value) return
        val current = _uiState.value as? AlbumDetailUiState.Content
        if (current?.songs?.firstOrNull { it.id == songId }?.libraryMembership == LibraryMembership.Added) return
        workingLibraryTrackIds.value += songId
        viewModelScope.launch {
            try {
                // Membership itself arrives through observeLibraryMembership; only
                // confirmed membership turns the control into a stable check.
                repository.addToLibrary(track)
            } finally {
                workingLibraryTrackIds.value -= songId
            }
        }
    }

    private fun observeLibraryMembership() {
        viewModelScope.launch {
            combine(repository.trackLibraryStates, workingLibraryTrackIds) { states, working -> states to working }
                .collectLatest { (states, working) ->
                    val current = _uiState.value as? AlbumDetailUiState.Content ?: return@collectLatest
                    _uiState.value = current.copy(songs = current.songs.withLibraryMembership(states, working))
                }
        }
    }

    private fun List<AlbumSong>.withLibraryMembership(
        states: Map<MediaId, LibraryMembership>,
        working: Set<String>,
    ): List<AlbumSong> = map { song ->
        val id = MediaId.parseOrNull(song.id) ?: return@map song
        song.copy(
            libraryMembership = states[id] ?: LibraryMembership.Unknown,
            libraryActionInFlight = song.id in working,
        )
    }

    private fun List<Track>.applyFavoriteOverrides(
        overrides: Map<MediaId, Boolean>,
    ): List<Track> = map { track ->
        overrides[track.id]?.let { isStarred -> track.copy(isStarred = isStarred) } ?: track
    }

    /**
     * Page 1's computed signals from the live read: the track average, how many tracks are rated and
     * which (the emblem's cut rings), and the album's last play in Yoin.
     */
    private fun mergeRatingSummary(data: AlbumScrapbookData) {
        val current = _uiState.value as? AlbumDetailUiState.Content ?: return
        val ratedValues = albumSongs.mapNotNull { data.ratings[it.id] }
        val ratedIds = albumSongs.filter { it.id in data.ratings }.mapTo(linkedSetOf()) { it.id.toString() }
        _uiState.value = current.copy(
            averageTrackRating = ratedValues.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            ratedTrackCount = ratedValues.size,
            ratedSongIds = ratedIds,
            lastPlayedAt = data.plays.lastPlayedAt,
        )
    }

    /**
     * Play-from-a-note's second half (page 2): the caller plays [songId] from the start unless this
     * returns true. Once that track really is current — and prepared (duration > 0) — seek to
     * [positionMs], once; give up after [SEEK_TIMEOUT_MS]. When the track is already current and
     * prepared, seek now (resuming it if paused) and return true: the caller must not restart it.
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
        seekJob = viewModelScope.launch {
            val ready = withTimeoutOrNull(SEEK_TIMEOUT_MS) {
                player.state.first { state -> state.currentTrack?.id?.toString() == songId && state.duration > 0L }
            }
            if (ready != null && positionMs > 0L) player.seekTo(positionMs)
        }
        return false
    }

    /**
     * 松开评分滑条时调用（0.1 步进，0..10，和 NP 的滑条一致）；
     * 0 当「撤销评分」落库（[YoinRepository.setAlbumRating] 接受 0）。
     */
    fun setUserRating(rating: Float) {
        val album = loadedAlbum ?: return
        viewModelScope.launch {
            repository.setAlbumRating(album, rating)
        }
    }

    /** 输入 review 时调用 —— 只更新本地 UiState，不 upsert。 */
    fun onReviewDraftChange(text: String) {
        val current = _uiState.value as? AlbumDetailUiState.Content ?: return
        _uiState.value = current.copy(
            userReview = text,
            reviewHasUnsavedEdits = true,
        )
        refreshNeoDbLine()
    }

    /**
     * The sheet's NeoDB line follows what happens while it is open: a score set or words typed after a sync
     * becomes pending again, not a stale "Synced". Unknown (never read), signed out, a push in flight
     * and a failure keep their own owners ([onRateSheetOpened], [syncToNeoDb]).
     */
    private fun refreshNeoDbLine() {
        val shown = _neoDb.value
        if (shown != AlbumNeoDbSync.Synced && shown != AlbumNeoDbSync.Idle && shown != AlbumNeoDbSync.Pending) return
        val unsaved = (_uiState.value as? AlbumDetailUiState.Content)?.reviewHasUnsavedEdits == true
        _neoDb.value = if (unsaved) AlbumNeoDbSync.Pending else albumNeoDbSync(configured = true, row = ratingRow)
    }

    /** The rate sheet opened: read where NeoDB stands for this album. */
    fun onRateSheetOpened() {
        if (_neoDb.value == AlbumNeoDbSync.Syncing) return
        viewModelScope.launch {
            _neoDb.value = albumNeoDbSync(neoDbConfigured(), ratingRow)
        }
    }

    /**
     * The rate sheet closed: keep the words (no Save button any more), then
     * hand the album to NeoDB when signed in and something changed.
     */
    fun onRateSheetClosed() {
        val album = loadedAlbum ?: return
        val current = _uiState.value as? AlbumDetailUiState.Content ?: return
        viewModelScope.launch {
            if (current.reviewHasUnsavedEdits) {
                repository.setAlbumReview(album, current.userReview)
                _uiState.value = (_uiState.value as? AlbumDetailUiState.Content)
                    ?.copy(reviewHasUnsavedEdits = false) ?: return@launch
            }
            syncToNeoDb(album)
        }
    }

    /** Retries a failed NeoDB sync from the sheet. */
    fun retryNeoDbSync() {
        val album = loadedAlbum ?: return
        viewModelScope.launch { syncToNeoDb(album) }
    }

    private suspend fun neoDbConfigured(): Boolean = try {
        repository.isNeoDBConfigured()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        false
    }

    private suspend fun syncToNeoDb(album: Album) {
        val configured = neoDbConfigured()
        val row = try {
            repository.getAlbumRatingRow(album.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            ratingRow
        }
        val state = albumNeoDbSync(configured, row)
        if (state != AlbumNeoDbSync.Pending) {
            _neoDb.value = state
            return
        }
        _neoDb.value = AlbumNeoDbSync.Syncing
        val result = try {
            repository.pushAlbumToNeoDB(album)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
        _neoDb.value = if (result.isSuccess) AlbumNeoDbSync.Synced else AlbumNeoDbSync.Failed
        if (result.isFailure) {
            Log.w(TAG, "NeoDB sync failed for ${album.id}", result.exceptionOrNull())
            _messages.tryEmit(UiText.Res(R.string.detail_album_neodb_failed))
        }
    }

    /** Renames the album's Memory (page 2's title); blank restores Yoin's own title. */
    fun renameMemoryTitle(title: String) {
        val store = memoryTitleStore ?: return
        val id = MediaId.parseOrNull(albumId) ?: return
        viewModelScope.launch { runCatching { store.setTitle(id, title) } }
    }

    /**
     * Page 2's track sheet: a track's score, the listener's version of an About row, a new entry (asked or
     * written), a regenerate, and the track's notes.
     */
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
                val was = viewModelScope.async { scrapWrite { repository.editNoteById(edit.noteId, edit.text) } }
                if (edit.text.isBlank()) deletedScrapNotes[edit.noteId] = was
            }
            is ScrapEdit.NewNote -> {
                val track = albumSongs.firstOrNull { it.id.toString() == edit.songId } ?: return
                launchScrapWrite { repository.addNote(track, edit.text, edit.positionMs) }
            }
            is ScrapEdit.RestoreNote -> {
                val deleted = deletedScrapNotes.remove(edit.noteId) ?: return
                viewModelScope.launch {
                    val note = deleted.await() ?: return@launch
                    scrapWrite { repository.restoreNote(note) }
                }
            }
            is ScrapEdit.NewAlbumNote -> {
                val album = loadedAlbum ?: return
                launchScrapWrite { repository.addAlbumNote(album, edit.text) }
            }
            is ScrapEdit.AlbumNoteText -> {
                val was = viewModelScope.async { scrapWrite { repository.editAlbumNoteById(edit.noteId, edit.text) } }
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
                viewModelScope.launch {
                    val note = deleted.await() ?: return@launch
                    scrapWrite { repository.restoreAlbumNote(note) }
                }
            }
            is ScrapEdit.LinkAlbum -> linkTo(edit.albumId)
            is ScrapEdit.DismissLinkHint -> dismissLinkHint(edit.albumId)
        }
    }

    private fun launchScrapWrite(block: suspend () -> Unit) {
        viewModelScope.launch { scrapWrite(block) }
    }

    /** Runs one page-2 write; a failure is logged (the page re-reads Room, so nothing to roll back). */
    private suspend fun <T> scrapWrite(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't save the scrapbook edit", e)
        null
    }

    /**
     * The keys an About row of [songId] is filed under, as page 2 reads them: the track's title and artist,
     * and this album's name (so an entry written here shows here).
     */
    private fun scrapAboutKeys(songId: String): ScrapAboutKeys? {
        val track = albumSongs.firstOrNull { it.id.toString() == songId } ?: return null
        val album = loadedAlbum?.name?.takeIf(String::isNotBlank) ?: track.album.orEmpty()
        return ScrapAboutKeys(title = track.title.orEmpty(), artist = track.artist.orEmpty(), album = album)
    }

    private fun askFromScrapbook(edit: ScrapEdit.Ask) {
        val question = edit.question.trim()
        if (question.isEmpty()) return
        val keys = scrapAboutKeys(edit.songId) ?: return
        val asking = ScrapAsking(edit.songId, question)
        scrapGemini.update { it.copy(asking = it.asking + asking) }
        viewModelScope.launch {
            try {
                when (val result = repository.askAboutSong(keys.title, keys.artist, keys.album, question)) {
                    is YoinRepository.AskAboutResult.Success -> Unit
                    YoinRepository.AskAboutResult.ApiKeyMissing ->
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_key_missing, listOf(aiName()))))
                    is YoinRepository.AskAboutResult.Error -> {
                        Log.w(TAG, "Ask from the scrapbook failed: ${result.message}")
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_failed, listOf(aiName()))))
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
        viewModelScope.launch {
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
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_failed, listOf(aiName()))))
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
        viewModelScope.launch {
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
                        ScrapEvent.Failed(UiText.Res(R.string.ai_failed, listOf(aiName())))
                    }
                }
                scrapEvents.tryEmit(event)
            } finally {
                scrapGemini.update { it.copy(regenerating = it.regenerating - ref) }
            }
        }
    }

    /** Whether this page already asked for the album's About (once per visit; the cache answers after). */
    private var albumAboutEnsured = false

    private fun ensureAlbumAbout() {
        val album = loadedAlbum ?: return
        if (albumAboutEnsured || scrapGemini.value.albumAbout) return
        albumAboutEnsured = true
        // Already written (here or synced): nothing to ask, and no dots.
        if ((scrapbookData.value?.albumAbout?.generated) == true) return
        viewModelScope.launch {
            // No key: nothing to write, and no card flashing Gemini's dots on the way to nothing.
            if (!repository.isAiReady()) return@launch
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
        val album = loadedAlbum ?: return
        if (scrapGemini.value.albumAbout) return
        scrapGemini.update { it.copy(albumAbout = true) }
        viewModelScope.launch {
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
                        ScrapEvent.AlbumAboutFailed(UiText.Res(R.string.ai_failed, listOf(aiName())))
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
        val album = loadedAlbum ?: return
        if (text.isEmpty()) return
        scrapGemini.update { it.copy(albumAsking = it.albumAsking + text) }
        viewModelScope.launch {
            try {
                when (val result = repository.askAboutAlbum(album, text)) {
                    is YoinRepository.AskAboutResult.Success -> Unit
                    YoinRepository.AskAboutResult.ApiKeyMissing ->
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_key_missing, listOf(aiName()))))
                    is YoinRepository.AskAboutResult.Error -> {
                        Log.w(TAG, "Ask about the album failed: ${result.message}")
                        scrapEvents.tryEmit(ScrapEvent.Failed(UiText.Res(R.string.ai_failed, listOf(aiName()))))
                    }
                }
            } finally {
                scrapGemini.update { it.copy(albumAsking = it.albumAsking - text) }
            }
        }
    }

    /** [songId]'s timed lyrics for the Note tab: Loading, then the lines (none for untimed or missing lyrics). */
    private fun scrapLyrics(songId: String): Flow<ScrapLyrics> = flow {
        scrapLyricsCache[songId]?.let { cached ->
            emit(cached)
            return@flow
        }
        emit(ScrapLyrics.Loading)
        val track = albumSongs.firstOrNull { it.id.toString() == songId }
        if (track == null) {
            emit(ScrapLyrics.None)
            return@flow
        }
        val read = try {
            ScrapLyrics.from(
                repository.getLyrics(track.id, track.title, track.artist, track.durationSec?.times(1_000L)),
            ).also { scrapLyricsCache[songId] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read lyrics for the scrapbook", e)
            ScrapLyrics.None
        }
        emit(read)
    }

    /** Drops the user's name: the AI title shows again. */
    fun restoreMemoryTitle() {
        val store = memoryTitleStore ?: return
        val id = MediaId.parseOrNull(albumId) ?: return
        viewModelScope.launch { runCatching { store.clearTitle(id) } }
    }

    /** The AI service's name for messages ("DeepSeek couldn't answer"). */
    private fun aiName(): UiText = aiProviderNameText(repository.activeAiProvider())

    class Factory(
        private val albumId: String,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        private val playback = object : AlbumScrapbookPlayback {
            override val state: StateFlow<PlaybackState> get() = container.playbackManager.playbackState

            override fun seekTo(positionMs: Long) = container.playbackManager.seekTo(positionMs)

            override fun resume() = container.playbackManager.resume()
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AlbumDetailViewModel(
                albumId = albumId,
                repository = container.repository,
                scrapbookSource = container.albumScrapbookSource,
                playback = playback,
                memoryTitleStore = container.albumMemoryTitleStore,
                memoryTitles = { id -> container.albumMemoryTitleResolver.observe(id).map { it.toScrapTitle() } },
                albumLinks = container.albumLinkStore,
            ) as T
    }

    companion object {
        /** Play-from-a-note gives up on its seek if the track isn't current and prepared by then. */
        const val SEEK_TIMEOUT_MS = 4_000L

        /** A failed scrapbook read retries after 1s, doubling up to this. */
        const val SCRAPBOOK_RETRY_MAX_MS = 30_000L

        /** Retries before a failing scrapbook read is given up (1 + 2 + 4 + 8 + 16 s ≈ half a minute). */
        const val SCRAPBOOK_MAX_RETRIES = 5L

        private const val TAG = "AlbumDetailVM"

        /** Backoff before retry [attempt] (0-based): 1s, 2s, 4s … capped at [SCRAPBOOK_RETRY_MAX_MS]. */
        internal fun scrapbookRetryDelayMs(attempt: Long): Long =
            (1_000L shl attempt.coerceIn(0L, 5L).toInt()).coerceAtMost(SCRAPBOOK_RETRY_MAX_MS)
    }
}

/** Where NeoDB stands for one album, as the rate sheet's last line reads it. */
enum class AlbumNeoDbSync {
    /** Not read yet: the line is left out. */
    Unknown,

    /** No NeoDB account: the line offers sign-in. */
    SignedOut,

    /** Signed in, nothing written for this album yet. */
    Idle,

    /** A change waits: it goes when the sheet closes. */
    Pending,
    Syncing,
    Synced,
    Failed,
}

/** [row]'s NeoDB state for an account that is [configured] or not (the dirty flags decide). */
internal fun albumNeoDbSync(configured: Boolean, row: AlbumRating?): AlbumNeoDbSync = when {
    !configured -> AlbumNeoDbSync.SignedOut
    row != null && (row.ratingNeedsSync || row.reviewNeedsSync) -> AlbumNeoDbSync.Pending
    row != null && (row.rating > 0f || !row.review.isNullOrBlank()) -> AlbumNeoDbSync.Synced
    else -> AlbumNeoDbSync.Idle
}

/** What page 2 needs from the player: its state and two commands (Memories' play-from-a-note contract). */
interface AlbumScrapbookPlayback {
    val state: StateFlow<PlaybackState>

    fun seekTo(positionMs: Long)

    fun resume()
}

private fun Track.toAlbumSong(albumArtist: String?): AlbumSong = AlbumSong(
    id = id.toString(),
    title = title.orEmpty(),
    artist = artist.orEmpty(),
    trackNumber = trackNumber,
    discNumber = discNumber,
    duration = durationSec,
    isStarred = isStarred,
    isExplicit = isExplicit,
    isUnavailable = isUnplayableAppleImport,
    isNotStreamed = extras[AppleMusicSong.EXTRA_CATALOG_UNAVAILABLE] == "true",
    featArtist = artist?.takeIf {
        it.isNotBlank() && !it.equals(albumArtist, ignoreCase = true)
    },
)

/**
 * How long a detail page's first load waits for the active source. A widget tap
 * on a cold process opens the page before ProfileManager has built the source,
 * and a fetch without one fails with "No profile configured". Past this the
 * load goes ahead as before (the disk cache still answers; no source = error).
 */
internal const val DETAIL_SOURCE_WAIT_MS = 4_000L

/**
 * A failed album save's snackbar line. Spotify's rate limit (the likeliest
 * reason while the account is throttled) is said in the app's language; the
 * rest as [toDetailMessage] says it.
 */
internal fun Throwable.toLibrarySaveMessage(@StringRes fallback: Int): UiText =
    if (this is SpotifyRateLimitException) UiText.Res(R.string.cmp_error_spotify_busy) else toDetailMessage(fallback)

/**
 * [toUserMessageText] owns the connectivity and provider lines, in the app's
 * language; a failure with none says this screen's own load line.
 */
internal fun Throwable.toDetailMessage(@StringRes fallback: Int): UiText = toUserMessageText() ?: UiText.Res(fallback)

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

private data class ScrapAboutKeys(val title: String, val artist: String, val album: String)

private fun Track.toLinkTrack() = AlbumLinkTrack(
    id = id.toString(),
    title = title.orEmpty(),
    number = trackNumber,
    disc = discNumber,
)
