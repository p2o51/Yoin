package com.gpo.yoin.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.player.SPOTIFY_START_MAX_URIS
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.ui.component.diagnosticReport
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ArtistDetailViewModel(
    private val artistId: String,
    private val repository: YoinRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<ArtistDetailUiState>(ArtistDetailUiState.Loading)
    val uiState: StateFlow<ArtistDetailUiState> = _uiState.asStateFlow()

    // Debug-only: `detail.content` marks the first Content only. Declared before
    // init, whose load can publish a mem-cached Content synchronously.
    private var perfContentMarked = false

    /** The loaded artist, kept so the personal layer can be re-read on resume. */
    private var loadedArtist: ArtistDetail? = null

    /**
     * The "Most Played" rows as playable tracks (same order), rebuilt from the
     * play-history rows each time the personal layer loads.
     */
    private var mostPlayedTracks: List<Track> = emptyList()

    /** Every release the service listed, newest first, and its row; the page shows [keptReleases] of them. */
    private var loadedReleases: List<Album> = emptyList()
    private var releaseRows: List<ArtistAlbum> = emptyList()

    /** The indices of [loadedReleases] the page lists: one per explicit / clean pair ([explicitTwinsKept]). */
    private var keptReleases: List<Int> = emptyList()

    init {
        loadArtist()
        observeFollow()
    }

    fun retry() {
        _uiState.value = ArtistDetailUiState.Loading
        loadArtist()
    }

    /** Debug-only `detail.content`: the first Content this VM publishes (docs/perf/yoinperf-logging.md). */
    private fun markPerfContent(resolvedId: String) {
        if (!YoinPerf.enabled || perfContentMarked) return
        perfContentMarked = true
        YoinPerf.mark(
            "detail.content",
            "kind" to "artist",
            "id" to artistId,
            "resolved" to resolvedId.takeIf { it != artistId }
        )
    }

    private fun loadArtist() {
        viewModelScope.launch {
            try {
                repository.awaitActiveSource(DETAIL_SOURCE_WAIT_MS)
                val artist = repository.getArtist(MediaId.parse(artistId))
                if (artist == null) {
                    _uiState.value = ArtistDetailUiState.Error(UiText.Res(R.string.detail_artist_error_not_found))
                    return@launch
                }
                loadedArtist = artist
                // The visit row feeds Home's activity and the widgets, not this page:
                // Content doesn't wait on the Room insert.
                launch { repository.recordArtistVisit(artist) }
                // Newest first on every provider: the "Latest" tag, the year column,
                // Play's queue and this preload all read this order.
                val releases = artist.albums.newestReleasesFirst()
                val rows = releases.map { album ->
                    ArtistAlbum(
                        id = album.id.toString(),
                        name = album.name,
                        coverArtUrl = album.coverArt?.let { repository.resolveCoverUrl(it, CoverSizes.rowPx) },
                        year = album.year,
                        songCount = album.songCount,
                        releaseType = album.releaseType,
                        version = album.version,
                        isExplicit = album.isExplicit,
                    )
                }
                loadedReleases = releases
                releaseRows = rows
                // One row per explicit / clean pair; which one is weighed again once the
                // user's own plays and ratings are read (loadPersonal).
                val kept = releases.explicitTwinsKept()
                keptReleases = kept
                val shown = kept.map(releases::get)
                // Preload the newest releases so tapping a row opens instantly.
                shown.take(6).forEach { album -> repository.prefetchAlbum(album.id) }
                _uiState.value = ArtistDetailUiState.Content(
                    artistId = artist.id.toString(),
                    artistName = artist.name,
                    heroCoverArtUrl = artist.coverArt?.let { repository.resolveCoverUrl(it, CoverSizes.heroPx) },
                    fallbackHeroCoverArtUrl = shown.firstOrNull()?.coverArt
                        ?.let { repository.resolveCoverUrl(it, CoverSizes.heroPx) },
                    isStarred = artist.isStarred,
                    albums = kept.map(rows::get),
                )
                markPerfContent(artist.id.toString())
                loadPersonal(artist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = ArtistDetailUiState.Error(
                    e.toDetailMessage(R.string.detail_artist_error_load),
                    diagnostics = e.diagnosticReport(),
                )
            }
        }
    }

    /**
     * Re-read the personal layer (local listening) — the Activity calls this on
     * resume, so a play made meanwhile shows up when the user comes back.
     */
    fun refreshPersonal() {
        val artist = loadedArtist ?: return
        viewModelScope.launch { loadPersonal(artist) }
    }

    /**
     * The user's own layer, merged in after the page paints: local listening
     * (plays, most-played songs). Best-effort — a failed read leaves the page
     * as the provider data alone.
     */
    private suspend fun loadPersonal(artist: ArtistDetail) {
        val albumIds = artist.albums.map { it.id }
        val listening = runSuspendCatching {
            repository.getArtistListening(artist.id, artist.name, albumIds)
        }.getOrNull()
        mostPlayedTracks = listening?.topSongs.orEmpty().map { row ->
            Track(
                id = MediaId(row.provider, row.songId),
                title = row.title,
                artist = artist.name,
                artistId = artist.id,
                album = row.album,
                albumId = row.albumId.takeIf { it.isNotBlank() }?.let { MediaId(row.provider, it) },
                coverArt = CoverRef.fromStorageKey(row.coverArtId),
                durationSec = (row.durationMs / 1000).toInt().takeIf { it > 0 },
                trackNumber = null,
                year = null,
                genre = null,
                userRating = null,
            )
        }
        val summary = listening?.let {
            ArtistListeningSummary(
                playCount = it.playCount,
                mostPlayed = it.topSongs.map { row ->
                    ArtistPlayedSong(
                        id = MediaId(row.provider, row.songId).toString(),
                        title = row.title,
                        album = albumDisplayName(row.album, row.provider),
                        coverArtUrl = CoverRef.fromStorageKey(row.coverArtId)
                            ?.let { ref -> repository.resolveCoverUrl(ref, CoverSizes.rowPx) },
                        durationSec = (row.durationMs / 1000).toInt().takeIf { secs -> secs > 0 },
                        playCount = row.playCount,
                    )
                },
            )
        } ?: ArtistListeningSummary(playCount = 0, mostPlayed = emptyList())
        val kept = reweighTwins()
        (_uiState.value as? ArtistDetailUiState.Content)?.let { current ->
            _uiState.value = if (kept != null && current.artistId == artist.id.toString()) {
                current.copy(listening = summary, albums = kept.map(releaseRows::get))
            } else {
                current.copy(listening = summary)
            }
        }
    }

    /**
     * Of each explicit / clean pair, the edition the user rated a song of or played more, from this
     * profile's own plays and ratings ([YoinRepository.getAlbumEngagement]). The new indices when they
     * differ from the ones shown, else null (also when there is no pair, or the read fails).
     */
    private suspend fun reweighTwins(): List<Int>? {
        val releases = loadedReleases
        if (keptReleases.size == releases.size) return null
        val engagement = runSuspendCatching { repository.getAlbumEngagement(releases.twinCandidateIds()) }
            .getOrNull() ?: return null
        if (releases !== loadedReleases) return null
        val kept = releases.explicitTwinsKept(engagement)
        if (kept == keptReleases) return null
        keptReleases = kept
        return kept
    }

    /** The "Most Played" rows as a play queue, in row order. */
    fun getMostPlayedTracks(): List<Track> = mostPlayedTracks

    /**
     * What Play, Shuffle and a Most Played row play from: this artist, so Now
     * Playing and the queue say so. None until the artist has loaded.
     */
    fun playbackContext(): ActivityContext = loadedArtist?.toPlaybackActivityContext() ?: ActivityContext.None

    /**
     * Follow / unfollow the artist via the real follow endpoint (NOT setFavorite,
     * which is the saved-tracks like). Optimistic locally, reverted if the write
     * fails — the override observer can't revert (it bails when the override
     * clears on failure).
     */
    fun toggleFollow() {
        val current = _uiState.value as? ArtistDetailUiState.Content ?: return
        val id = MediaId.parseOrNull(artistId) ?: return
        val target = !current.isStarred
        _uiState.value = current.copy(isStarred = target)
        viewModelScope.launch {
            // The loaded artist files a new follow into Spotify's Library Artists.
            repository.setArtistFollowed(id, followed = target, artist = loadedArtist).onFailure {
                (_uiState.value as? ArtistDetailUiState.Content)?.let { c ->
                    _uiState.value = c.copy(isStarred = !target)
                }
            }
        }
    }

    /** Reflect follow state written elsewhere (or our own optimistic write). */
    private fun observeFollow() {
        viewModelScope.launch {
            val id = MediaId.parseOrNull(artistId) ?: return@launch
            repository.favoriteOverrides.collectLatest { overrides ->
                val starred = overrides[id] ?: return@collectLatest
                val current = _uiState.value as? ArtistDetailUiState.Content ?: return@collectLatest
                if (current.isStarred != starred) {
                    _uiState.value = current.copy(isStarred = starred)
                }
            }
        }
    }

    /**
     * Every track across the artist's albums, in discography order (the
     * menu's Add to queue). Albums from the artist endpoint are summaries
     * without tracks, so each is loaded on demand, a few at a time
     * ([loadArtistTracks]).
     */
    suspend fun getAllTracks(): List<Track> = loadArtistTracks(releases(), ::albumTracks)

    /**
     * The toolbar's Play ([shuffle] false) or Shuffle queue, in play order.
     * Spotify's `uris` start carries only the first [SPOTIFY_START_MAX_URIS]
     * tracks of a list, and Apple Music's start is held to the same count
     * (MusicKit asks for every id in one capped catalog request). Both
     * buttons start at the list's top, so on those providers only the albums
     * those tracks come from are loaded ([artistStartLimit],
     * [loadArtistPlayTracks]); other providers queue the whole discography.
     */
    suspend fun getPlayTracks(shuffle: Boolean): List<Track> = loadArtistPlayTracks(
        releases = releases(),
        shuffle = shuffle,
        startLimit = artistStartLimit(MediaId.parseOrNull(artistId)?.provider),
        loadAlbum = ::albumTracks
    )

    private fun releases(): List<ArtistRelease> =
        (uiState.value as? ArtistDetailUiState.Content)?.albums.orEmpty().mapNotNull { album ->
            MediaId.parseOrNull(album.id)?.let { id -> ArtistRelease(id, album.songCount) }
        }

    /** An album's tracks; empty when it can't be read, so one bad album doesn't sink Play. */
    private suspend fun albumTracks(id: MediaId): List<Track> =
        runSuspendCatching { repository.getAlbum(id)?.tracks.orEmpty() }.getOrDefault(emptyList())

    class Factory(
        private val artistId: String,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ArtistDetailViewModel(artistId, container.repository) as T
    }
}

/**
 * The artist page's Play ([shuffle] false) or Shuffle, in a window or the
 * Wide column alike. [com.gpo.yoin.player.PlaybackManager] reads the queue
 * ([ArtistDetailViewModel.getPlayTracks]) and starts it, so a rotation that
 * rebuilds the page while the releases load doesn't drop the tap, and a play
 * started meanwhile isn't overtaken when the reads land.
 */
internal fun ArtistDetailViewModel.playArtist(container: AppContainer, shuffle: Boolean) {
    val source = container.profileManager.activeSource.value ?: return
    container.playbackManager.playWhenLoaded(
        source = source,
        activityContext = playbackContext(),
        // Play / Shuffle pick no song: an Apple Music import first in line
        // gives way to the next that plays.
        explicitStart = false
    ) {
        // Already in play order: Shuffle's order is drawn before its albums load.
        getPlayTracks(shuffle)
    }
}

/**
 * An artist's releases newest first, whatever order the provider lists them
 * in: Spotify sorts them, Subsonic and Apple Music pass the server's order on
 * (Navidrome lists an artist's albums oldest first, by date inside a year).
 * A list that reads oldest first (its first dated release older than its
 * last) is turned round before the sort, so releases known only by their year
 * come out newest first too. Inside a year, a release with a month (and day)
 * sorts by them, newest first, before the ones known only by the year
 * (owner's tablet 2026-11-30: Apple Music lists an artist's albums in no date
 * order, and the explicit / clean twins collapse keeps each row in its place,
 * so the list has to be in date order first). Releases that tie keep their
 * order. A release without a year goes last.
 */
internal fun List<Album>.newestReleasesFirst(): List<Album> {
    val years = mapNotNull { album -> album.releaseYear() }
    val listedOldestFirst = years.isNotEmpty() && years.first() < years.last()
    return (if (listedOldestFirst) asReversed() else this).sortedWith(
        compareByDescending<Album> { album -> album.releaseYear() ?: Int.MIN_VALUE }
            .thenByDescending { album -> album.sameYearDate()?.month ?: 0 }
            .thenByDescending { album -> album.sameYearDate()?.day ?: 0 },
    )
}

/** The release date when it agrees with [Album.year] (a month and day only count inside that year). */
private fun Album.sameYearDate() = releaseDate?.takeIf { it.year == releaseYear() }

private fun Album.releaseYear(): Int? = year?.takeIf { it > 0 }

/**
 * The artist as a play's "playing from" context. The id is the full [MediaId]
 * string (Now Playing's label opens this page with it); the cover is a storage
 * key, as the artist's visit row stores it. Spotify still starts the list as a
 * plain `uris` list ([com.gpo.yoin.player.spotifyStartAttempts]).
 */
internal fun ArtistDetail.toPlaybackActivityContext(): ActivityContext.Artist = ActivityContext.Artist(
    artistId = id.toString(),
    artistName = name,
    coverArtId = CoverRef.toStorageKey(coverArt)
)
