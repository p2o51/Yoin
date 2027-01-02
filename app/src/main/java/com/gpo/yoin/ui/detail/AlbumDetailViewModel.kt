package com.gpo.yoin.ui.detail

import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.albumArtistLinks
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.diagnosticReport
import com.gpo.yoin.ui.component.toUserMessageText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModel(
    private val albumId: String,
    private val repository: YoinRepository,
    private val scrapbookSource: AlbumScrapbookSource = AlbumScrapbookSource.None,
    private val playback: AlbumScrapbookPlayback? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val memoryTitleStore: AlbumMemoryTitleStore? = null,
    private val memoryTitles: (MediaId) -> Flow<ScrapTitle?> = { flowOf(null) },
    private val albumLinks: AlbumLinkStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow<AlbumDetailUiState>(AlbumDetailUiState.Loading)
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    // Debug-only: `detail.content` marks the first Content only. Declared before
    // init, whose load can publish a mem-cached Content synchronously.
    private var perfContentMarked = false

    private var loadedAlbum: Album? = null

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)

    /** One-line notices for the window's snackbar (album link, save, or NeoDB sync feedback). */
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val albumTrackIds = MutableStateFlow<List<MediaId>>(emptyList())

    val notedSongIds: StateFlow<Set<String>> = albumTrackIds
        .flatMapLatest(repository::observeTracksWithNotes)
        .map { ids -> ids.mapTo(linkedSetOf(), MediaId::toString) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** This album's own score / review row (excluding linked copies); gates the empty-album link hint. */
    private val ownRating = MutableStateFlow<AlbumRating?>(null)

    /** Shared live scrapbook snapshot observed by both [linkCoordinator] and [scrapbookCoordinator]. */
    private val scrapbookData = MutableStateFlow<AlbumScrapbookData?>(null)

    private val favoritesCoordinator = AlbumTrackFavoritesCoordinator(
        scope = viewModelScope,
        repository = repository,
        uiState = _uiState,
        onMessage = { _messages.tryEmit(it) },
    )

    private val neoDbCoordinator = AlbumNeoDbCoordinator(
        scope = viewModelScope,
        repository = repository,
        currentAlbum = { loadedAlbum },
        currentContent = { _uiState.value as? AlbumDetailUiState.Content },
        clearUnsavedReviewEdits = {
            val content = _uiState.value as? AlbumDetailUiState.Content ?: return@AlbumNeoDbCoordinator
            _uiState.value = content.copy(reviewHasUnsavedEdits = false)
        },
        onMessage = { _messages.tryEmit(it) },
    )

    private val linkCoordinator = AlbumLinkCoordinator(
        scope = viewModelScope,
        repository = repository,
        albumLinks = albumLinks,
        scrapbookData = scrapbookData.asStateFlow(),
        ownRating = ownRating,
        onMessage = { _messages.tryEmit(it) },
    )

    private val scrapbookCoordinator = AlbumScrapbookCoordinator(
        scope = viewModelScope,
        albumId = albumId,
        repository = repository,
        scrapbookSource = scrapbookSource,
        playback = playback,
        clock = clock,
        memoryTitleStore = memoryTitleStore,
        memoryTitles = memoryTitles,
        currentAlbum = { loadedAlbum },
        currentSongs = { favoritesCoordinator.songs },
        onLinkAlbum = linkCoordinator::linkTo,
        onDismissLinkHint = linkCoordinator::dismissLinkHint,
        scrapbookDataState = scrapbookData,
    )

    /** Where NeoDB stands for this album on the rate sheet's status line. */
    val neoDb: StateFlow<AlbumNeoDbSync> = neoDbCoordinator.neoDb

    /** Whether the album is linked to another copy. */
    val albumLinked: StateFlow<Boolean> = linkCoordinator.albumLinked

    /** Whether the menu offers linking to another copy. */
    val canLinkAlbum: StateFlow<Boolean> = linkCoordinator.canLinkAlbum

    /** The link-picker state; null while closed. */
    val linkPicker: StateFlow<AlbumLinkPickerState?> = linkCoordinator.linkPicker

    /** Page 2 (the scrapbook), rebuilt whenever album content or scrapbook data changes. */
    val scrapbook: StateFlow<AlbumScrapbookUiState> = scrapbookCoordinator.observeUiState(
        uiState = _uiState,
        linkHint = linkCoordinator.linkHint,
        linkedCopies = linkCoordinator.linkedCopies,
    )

    /** Auxiliary feeds read by the scrapbook track sheet: timed lyrics, AI work state, and events. */
    val scrapFeeds: ScrapSheetFeeds = scrapbookCoordinator.scrapFeeds

    init {
        loadAlbum()
        favoritesCoordinator.startObserving()
    }

    fun getAlbumSongs(): List<Track> = favoritesCoordinator.songs

    /** Debug-only `detail.content`: marks the first Content published by this ViewModel. */
    private fun markPerfContent(resolvedId: String) {
        if (!YoinPerf.enabled || perfContentMarked) return
        perfContentMarked = true
        YoinPerf.mark(
            "detail.content",
            "kind" to "album",
            "id" to albumId,
            "resolved" to resolvedId.takeIf { it != albumId },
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
                val openingCheck = favoritesCoordinator.prepareAlbumTracks(album.tracks)
                val songs = favoritesCoordinator.songs
                albumTrackIds.value = songs.map(Track::id)
                launch { repository.recordAlbumVisit(album) }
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
                    coverArtUrl = album.coverArt?.let { repository.resolveCoverUrl(it, CoverSizes.heroPx) },
                    year = album.year,
                    releaseDate = album.releaseDate,
                    recordLabels = album.recordLabels,
                    originalReleaseDate = album.originalReleaseDate,
                    editorialNotes = album.editorialNotes,
                    songCount = album.songCount,
                    totalDuration = album.durationSec,
                    songs = favoritesCoordinator.applyLibraryMembership(
                        songs = songs.map { song -> song.toAlbumSong(album.artist) },
                        states = repository.trackLibraryStates.first(),
                    ),
                )
                markPerfContent(album.id.toString())

                favoritesCoordinator.onAlbumPublished(album, openingCheck)
                linkCoordinator.onAlbumLoaded(album)

                launch {
                    combine(
                        repository.observeAlbumRating(parsedAlbumId),
                        linkCoordinator.linkedMarks(),
                    ) { own, linked -> own to linked }
                        .collect { (rating, linked) ->
                            neoDbCoordinator.setRatingRow(rating)
                            ownRating.value = rating
                            val current = _uiState.value as? AlbumDetailUiState.Content ?: return@collect
                            val ownReview = rating?.review?.takeIf(String::isNotBlank)
                            val shownReview = ownReview ?: linked.review.orEmpty()
                            val nextReview = if (current.reviewHasUnsavedEdits) current.userReview else shownReview
                            _uiState.value = current.copy(
                                userRating = rating?.rating?.takeIf { it > 0f } ?: linked.rating,
                                userReview = nextReview,
                                userReviewAt = if (ownReview != null) rating.reviewUpdatedAt else linked.reviewAt,
                                reviewHasUnsavedEdits = current.reviewHasUnsavedEdits && nextReview != shownReview,
                            )
                            neoDbCoordinator.refreshNeoDbLine()
                        }
                }

                scrapbookCoordinator.startObserving(
                    album = album,
                    songs = songs,
                    linkedIds = linkCoordinator.linkedIds,
                    resolveLinked = linkCoordinator::linkedQuery,
                    onLinkedCopies = linkCoordinator::updateLinkedCopies,
                    onData = ::mergeRatingSummary,
                )

                launch {
                    val first = scrapbookCoordinator.scrapbookData.filterNotNull().first()
                    if (!first.ownHasRecords) linkCoordinator.loadLinkOptions()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                Log.w(TAG, "Album load failed for $albumId", e)
                _uiState.value = AlbumDetailUiState.Error(
                    e.toDetailMessage(R.string.detail_album_error_load),
                    diagnostics = e.diagnosticReport(),
                )
            }
        }
    }

    /** Opens the link picker and refreshes its candidate list. */
    fun openLinkPicker() = linkCoordinator.openLinkPicker()

    fun setLinkPickerQuery(query: String) = linkCoordinator.setLinkPickerQuery(query)

    fun closeLinkPicker() = linkCoordinator.closeLinkPicker()

    /** Links this album to [otherId]. */
    fun linkTo(otherId: String) = linkCoordinator.linkTo(otherId)

    /** Removes this album from its link group while preserving each copy's own records. */
    fun unlinkAlbum() = linkCoordinator.unlinkAlbum()

    /** Toggles track favorite state, or adds the track to the library on library-add-only providers. */
    fun toggleStar(songId: String) = favoritesCoordinator.toggleStar(songId)

    /** Re-queries track favorite states and the album's library state when the screen returns to the foreground. */
    fun onResumed() = favoritesCoordinator.onResumed(loadedAlbum)

    /** The library row's tap: saves or removes the current album, where the row offers that. */
    fun toggleLibrarySaved() = favoritesCoordinator.toggleLibrarySaved(loadedAlbum)

    /** The key beside the score ([AlbumKeep]): the library row's own tap, or the album's heart where there is no row. */
    fun toggleAlbumKept() {
        val content = _uiState.value as? AlbumDetailUiState.Content ?: return
        if (content.libraryRow != null) toggleLibrarySaved() else favoritesCoordinator.toggleAlbumFavorite(loadedAlbum)
    }

    /** Projects page-1 track rating summary and last-play timestamp from live scrapbook data. */
    private fun mergeRatingSummary(data: AlbumScrapbookData) {
        val current = _uiState.value as? AlbumDetailUiState.Content ?: return
        val songs = favoritesCoordinator.songs
        val ratedValues = songs.mapNotNull { data.ratings[it.id] }
        val ratedIds = songs.filter { it.id in data.ratings }.mapTo(linkedSetOf()) { it.id.toString() }
        _uiState.value = current.copy(
            averageTrackRating = ratedValues.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            ratedTrackCount = ratedValues.size,
            ratedSongIds = ratedIds,
            lastPlayedAt = data.plays.lastPlayedAt,
        )
    }

    /** Seeks to [positionMs] for [songId] (immediately if prepared, otherwise once ready within [SEEK_TIMEOUT_MS]). */
    fun requestNoteSeek(songId: String, positionMs: Long): Boolean =
        scrapbookCoordinator.requestNoteSeek(songId, positionMs)

    /** Persists the album score (0..10 in 0.1 steps; 0 clears the rating). */
    fun setUserRating(rating: Float) {
        val album = loadedAlbum ?: return
        viewModelScope.launch {
            repository.setAlbumRating(album, rating)
        }
    }

    /** Updates the in-memory review draft without persisting until the rate sheet closes. */
    fun onReviewDraftChange(text: String) {
        val current = _uiState.value as? AlbumDetailUiState.Content ?: return
        _uiState.value = current.copy(
            userReview = text,
            reviewHasUnsavedEdits = true,
        )
        neoDbCoordinator.refreshNeoDbLine()
    }

    /** Reads NeoDB sync state when the rate sheet opens. */
    fun onRateSheetOpened() = neoDbCoordinator.onRateSheetOpened()

    /** Persists any unsaved review edits on close and pushes pending changes to NeoDB. */
    fun onRateSheetClosed() = neoDbCoordinator.onRateSheetClosed()

    /** Retries a failed NeoDB sync from the rate sheet. */
    fun retryNeoDbSync() = neoDbCoordinator.retryNeoDbSync()

    /** Renames the album's Memory title; blank restores Yoin's generated title. */
    fun renameMemoryTitle(title: String) = scrapbookCoordinator.renameMemoryTitle(title)

    /** Applies a scrapbook edit from page 2 or its track/album sheets. */
    fun editScrapbook(edit: ScrapEdit) = scrapbookCoordinator.editScrapbook(edit)

    /** Clears the user's custom Memory title so the generated title is shown again. */
    fun restoreMemoryTitle() = scrapbookCoordinator.restoreMemoryTitle()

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
    isNotStreamed = extras[Track.EXTRA_CATALOG_UNAVAILABLE] == "true",
    featArtist = artist?.takeIf {
        it.isNotBlank() && !it.equals(albumArtist, ignoreCase = true)
    },
)

/**
 * How long a detail page's first load waits for the active source on cold start before proceeding
 * (allowing disk cache reads or surfacing an error if no profile is configured).
 */
internal const val DETAIL_SOURCE_WAIT_MS = 4_000L

/** Maps a failed album library save/removal into a user-facing snackbar message. */
internal fun Throwable.toLibrarySaveMessage(@StringRes fallback: Int): UiText =
    if (this is SpotifyRateLimitException) UiText.Res(R.string.cmp_error_spotify_busy) else toDetailMessage(fallback)

/** Maps a detail load failure using [toUserMessageText], falling back to [fallback]. */
internal fun Throwable.toDetailMessage(@StringRes fallback: Int): UiText = toUserMessageText() ?: UiText.Res(fallback)
