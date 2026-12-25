package com.gpo.yoin.ui.detail

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumLinkOption
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookLinked
import com.gpo.yoin.data.album.AlbumScrapbookTrackKey
import com.gpo.yoin.data.album.toAlbumCopy
import com.gpo.yoin.data.album.toLinkTrack
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinkMatch
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Album-level score and review inherited from the first linked copy that holds each. */
internal data class LinkedAlbumMarks(
    val rating: Float? = null,
    val review: String? = null,
    val reviewAt: Long? = null,
)

/**
 * Coordinates album linking for [AlbumDetailViewModel]: live link edges, smart link hints on empty
 * albums, the link picker state, track alignment for linked copies, and link/unlink/dismiss writes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AlbumLinkCoordinator(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val albumLinks: AlbumLinkStore?,
    scrapbookData: StateFlow<AlbumScrapbookData?>,
    ownRating: StateFlow<AlbumRating?>,
    private val onMessage: (UiText) -> Unit,
) {

    private class LinkSelf(val id: MediaId, val copy: AlbumCopy, val titles: List<String>) {
        val ref = AlbumRef(id.provider, id.rawId)
    }

    private data class AlbumLinkPickerQuery(val query: String)

    /** This album as the link rules weigh it; null until the album loads. */
    private val linkSelf = MutableStateFlow<LinkSelf?>(null)

    /**
     * The active account's link pairs in this album's provider; null until first read so the
     * scrapbook waits for them rather than flashing an unlinked view (empty immediately when no
     * store is wired).
     */
    private val linkEdges = MutableStateFlow<List<AlbumLinkEdge>?>(if (albumLinks == null) emptyList() else null)

    /** Candidate albums with records that the hint and picker evaluate; null until read. */
    private val linkOptions = MutableStateFlow<List<AlbumLinkOption>?>(null)

    private val _linkedCopies = MutableStateFlow<List<ScrapPiece.LinkedCopy>>(emptyList())

    /** Linked copies (id + display name), shown in the scrapbook's "also showing" line. */
    val linkedCopies: StateFlow<List<ScrapPiece.LinkedCopy>> = _linkedCopies.asStateFlow()

    /** Linked copies' display names. */
    val linkedNames: StateFlow<List<String>> = _linkedCopies.map { copies -> copies.map(ScrapPiece.LinkedCopy::name) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _linkPicker = MutableStateFlow<AlbumLinkPickerQuery?>(null)

    private var observeEdgesJob: Job? = null

    /** The copies this album is currently linked to. */
    val linkedIds: Flow<List<MediaId>> = combine(linkSelf, linkEdges.filterNotNull()) { self, edges ->
        self?.let { AlbumLinks.linkedTo(edges, it.ref).map { ref -> MediaId(ref.provider, ref.albumId) } }.orEmpty()
    }.distinctUntilChanged()

    /** Whether the album is linked to another copy. */
    val albumLinked: StateFlow<Boolean> = linkedIds.map { it.isNotEmpty() }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    /** Whether the menu offers linking (a link store is wired and the album has loaded). */
    val canLinkAlbum: StateFlow<Boolean> = linkSelf.map { it != null && albumLinks != null }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * Suggested link hint card for page 2: non-null only when this album has no records, score,
     * review, or existing links, and another recorded album matches as a likely duplicate release.
     */
    val linkHint: Flow<AlbumLinkHint?> = combine(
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

    /** The link-picker modal state; null while closed. */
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
        val rows = AlbumLinks.pickerRows(
            self.ref,
            self.copy,
            self.titles,
            options.map { it.candidate },
            edges,
            open.query,
        )
            .mapNotNull { pick ->
                val option = byRef[pick.candidate.ref] ?: return@mapNotNull null
                AlbumLinkPickerRow(
                    albumId = option.id.toString(),
                    name = option.name,
                    artist = option.artist,
                    year = option.year,
                    coverUrl = option.coverKey?.let(CoverRef::fromStorageKey)
                        ?.let { repository.resolveCoverUrl(it, CoverSizes.rowPx) },
                    notes = option.counts.notes,
                    ratings = option.counts.ratings,
                    plays = option.counts.plays,
                    likely = pick.match != AlbumLinkMatch.Other,
                )
            }
        AlbumLinkPickerState(query = open.query, loading = false, rows = rows)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    /** Registers [album] as the link subject and starts observing link edges for its provider. */
    fun onAlbumLoaded(album: Album) {
        linkSelf.value = LinkSelf(
            id = album.id,
            copy = album.toAlbumCopy(),
            titles = album.tracks.mapNotNull { it.title?.takeIf(String::isNotBlank) },
        )
        observeEdgesJob?.cancel()
        observeEdgesJob = albumLinks?.let { store ->
            scope.launch {
                store.observeEdges(album.id.provider).collect { linkEdges.value = it }
            }
        }
    }

    fun updateLinkedCopies(copies: List<ScrapPiece.LinkedCopy>) {
        _linkedCopies.value = copies
    }

    /** Resolves a linked copy's tracks and maps them onto [album]'s tracks for scrapbook queries. */
    suspend fun linkedQuery(album: Album, id: MediaId): AlbumScrapbookLinked {
        val other = runSuspendCatching { repository.getAlbum(id) }
            .onFailure { Log.w(TAG, "Couldn't read linked album $id", it) }
            .getOrNull()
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

    /** Observes linked copies' album scores and reviews (taking the first copy that has each). */
    fun linkedMarks(): Flow<LinkedAlbumMarks> = linkedIds.flatMapLatest { ids ->
        if (ids.isEmpty()) {
            flowOf(LinkedAlbumMarks())
        } else {
            combine(ids.map(repository::observeAlbumRating)) { rows ->
                val reviewed = rows.firstOrNull { !it?.review.isNullOrBlank() }
                LinkedAlbumMarks(
                    rating = rows.firstNotNullOfOrNull { row -> row?.rating?.takeIf { it > 0f } },
                    review = reviewed?.review,
                    reviewAt = reviewed?.reviewUpdatedAt,
                )
            }
        }
    }

    /** Fetches candidate albums for the link hint and picker. */
    fun loadLinkOptions() {
        val store = albumLinks ?: return
        val provider = linkSelf.value?.id?.provider ?: return
        scope.launch {
            linkOptions.value = runSuspendCatching { store.options(provider) }
                .onFailure { Log.w(TAG, "Couldn't read the albums to link", it) }
                .getOrDefault(emptyList())
        }
    }

    /** Opens the link picker and refreshes its candidate list. */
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

    /** Links this album to [otherId] (from the picker or the scrapbook hint card). */
    fun linkTo(otherId: String) {
        val store = albumLinks ?: return
        val self = linkSelf.value?.id ?: return
        val other = MediaId.parseOrNull(otherId) ?: return
        _linkPicker.value = null
        saveAnswer {
            runSuspendCatching { store.link(self, other) }
                .onSuccess { onMessage(UiText.Res(R.string.detail_album_link_done)) }
                .onFailure { Log.w(TAG, "Couldn't link $self to $other", it) }
        }
    }

    /** Removes this album from its link group while keeping each copy's own records intact. */
    fun unlinkAlbum() {
        val store = albumLinks ?: return
        val self = linkSelf.value?.id ?: return
        scope.launch {
            runSuspendCatching { store.unlink(self) }
                .onSuccess { onMessage(UiText.Res(R.string.detail_album_unlink_done)) }
                .onFailure { Log.w(TAG, "Couldn't unlink $self", it) }
        }
    }

    /** Persists dismissal of a suggested link hint so it is not offered again. */
    fun dismissLinkHint(otherId: String) {
        val store = albumLinks ?: return
        val self = linkSelf.value?.id ?: return
        val other = MediaId.parseOrNull(otherId) ?: return
        saveAnswer { runSuspendCatching { store.dismiss(self, other) } }
    }

    /**
     * The scrapbook hands over the hint's answer as late as when its page closes, just before or after [scope] ends
     * with it: the write starts at once, even in an ended scope, and runs to its end.
     */
    private fun saveAnswer(write: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { withContext(NonCancellable) { write() } }
    }

    private companion object {
        private const val TAG = "AlbumDetailVM"
    }
}
