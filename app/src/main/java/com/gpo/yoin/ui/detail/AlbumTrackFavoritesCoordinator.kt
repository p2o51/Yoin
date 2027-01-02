package com.gpo.yoin.ui.detail

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.FavoriteGlyph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates per-track favorite heart states (quiet catch-up vs. animated user toggles and
 * rollbacks), album library save/remove state, and Apple Music track library membership.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AlbumTrackFavoritesCoordinator(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val uiState: MutableStateFlow<AlbumDetailUiState>,
    private val onMessage: (UiText) -> Unit,
) {

    private class PendingFavoriteTap(val favorite: Boolean)

    private var albumSongs: List<Track> = emptyList()

    /** The album's tracks with the latest favorite states folded in. */
    val songs: List<Track> get() = albumSongs

    /** The album's tracks as fetched: the baseline under [YoinRepository.observeFavoriteStates]. */
    private val favoriteBase = MutableStateFlow<List<Track>>(emptyList())

    /** Heart taps whose write is still in flight; each tap holds its own identity token. */
    private val pendingFavoriteTaps = MutableStateFlow<Map<MediaId, PendingFavoriteTap>>(emptyMap())

    /**
     * Each row's heart glyph state; quiet flips track late Spotify answers and initial catch-up
     * corrections so they fade in place instead of bouncing.
     */
    private val favoriteGlyphs = HashMap<MediaId, FavoriteGlyph>()

    /**
     * Rows whose heart has caught up with known state on open; every subsequent state goes through
     * [FavoriteGlyph.next]. A row settles on its first non-user correction while the opening check
     * is in flight, on its first state once the check returns, or immediately on a user change.
     */
    private val favoriteSettledRows = HashSet<MediaId>()

    /**
     * Rows whose states during the opening check agreed with the initial album flag; settled when
     * the opening check returns so later library syncs animate normally.
     */
    private val favoriteCatchingUpRows = HashSet<MediaId>()

    /** Token for the active opening [YoinRepository.refreshFavoriteStates] call; null once finished. */
    private var favoriteOpeningCheck: Any? = null

    /** Tracks with an Apple Music library addition in flight, keyed by track id string. */
    private val workingLibraryTrackIds = MutableStateFlow<Set<String>>(emptySet())

    private var albumSavedJob: Job? = null

    /** The album's own heart in [albumOwner]; null where albums have none. */
    private val albumFavorite = MutableStateFlow<Boolean?>(null)
    private val albumFavoriteWrites = Mutex()

    /** The heart as the server has it, and the newest tap: a write that fails only turns the heart back for that one. */
    private var albumFavoriteStored = false
    private var albumFavoriteTap = 0

    /** The account the album was opened in: its library row and its heart stand for no other. */
    private var albumOwner: String? = null

    /** Starts observing repository favorite states and track library membership. */
    fun startObserving() {
        observeFavoriteStates()
        observeLibraryMembership()
    }

    /**
     * Seeds track favorite state and glyph tracking for a newly loaded album before publishing
     * [AlbumDetailUiState.Content]. Returns the opening-check token for [onAlbumPublished].
     */
    fun prepareAlbumTracks(tracks: List<Track>): Any {
        albumSongs = tracks.applyFavoriteOverrides(repository.favoriteOverrides.value)
        favoriteGlyphs.clear()
        favoriteSettledRows.clear()
        favoriteCatchingUpRows.clear()
        val openingCheck = Any()
        favoriteOpeningCheck = openingCheck
        albumSongs.forEach { track -> favoriteGlyphs[track.id] = FavoriteGlyph(track.isStarred) }
        return openingCheck
    }

    /** Projects [states] and in-flight library additions onto [songs]. */
    fun applyLibraryMembership(
        songs: List<AlbumSong>,
        states: Map<MediaId, LibraryMembership>,
    ): List<AlbumSong> = songs.withLibraryMembership(states, workingLibraryTrackIds.value)

    /**
     * Publishes [album]'s tracks to the favorite-state observer, observes the album's library
     * saved state, and runs one opening refresh so late Spotify answers settle quietly.
     */
    fun onAlbumPublished(album: Album, openingCheck: Any) {
        favoriteBase.value = album.tracks
        albumOwner = repository.currentProfileId()
        val hasHeart = Capability.ALBUM_FAVORITE in ServiceFeatureCatalog.forProvider(album.id.provider).capabilities
        albumFavorite.value = album.isStarred.takeIf { hasHeart }
        albumFavoriteStored = album.isStarred
        observeAlbumSaved(album.id)
        scope.launch { repository.refreshAlbumInLibrary(album) }
        scope.launch {
            try {
                repository.refreshFavoriteStates(album.tracks, album = album)
            } finally {
                if (favoriteOpeningCheck === openingCheck) endFavoriteCatchUp()
            }
        }
    }

    /**
     * Re-queries track favorite states on screen resume (throttled by the repository), and what the library has of the
     * album (not throttled: the listener may be back from adding or removing it in the service's own app).
     */
    fun onResumed(album: Album?) {
        if (album != null) scope.launch { repository.refreshAlbumInLibrary(album) }
        val tracks = favoriteBase.value.takeIf { it.isNotEmpty() } ?: return
        scope.launch { repository.refreshFavoriteStates(tracks, album = album) }
    }

    /**
     * Handles the trailing row action: toggles the heart for providers with favorites, or adds the
     * song to the library for library-add-only providers such as Apple Music.
     */
    fun toggleStar(songId: String) {
        val track = albumSongs.find { it.id.toString() == songId } ?: return
        val features = ServiceFeatureCatalog.forProvider(track.id.provider)
        if (!features.supportsFavorites && features.supportsLibraryAdd) {
            addToLibrary(track)
            return
        }
        val target = !(favoriteGlyphs[track.id]?.favorite ?: track.isStarred)
        val tap = PendingFavoriteTap(target)
        pendingFavoriteTaps.update { taps -> taps + (track.id to tap) }
        scope.launch {
            try {
                repository.setFavorite(track, favorite = target)
            } finally {
                pendingFavoriteTaps.update { taps -> if (taps[track.id] === tap) taps - track.id else taps }
            }
        }
    }

    /** Does what the library row says ([AlbumLibraryRow]), if anything, and emits a snackbar on failure. */
    fun toggleLibrarySaved(album: Album?) {
        val currentAlbum = album ?: return
        val row = (uiState.value as? AlbumDetailUiState.Content)?.libraryRow?.takeIf { it.acts } ?: return
        if (repository.currentProfileId() != albumOwner) return
        val target = row == AlbumLibraryRow.Save
        // The menu closes with the tap, and Apple Music takes seconds: the songs going in show it meanwhile.
        val goingIn = if (target) songsToGoIn() else emptySet()
        workingLibraryTrackIds.value += goingIn
        scope.launch {
            try {
                repository.setAlbumSaved(currentAlbum, target).onFailure { error ->
                    Log.w(TAG, "Album ${if (target) "save" else "removal"} failed for ${currentAlbum.id}", error)
                    onMessage(
                        error.toLibrarySaveMessage(
                            if (target) R.string.detail_album_save_failed else R.string.detail_album_remove_failed,
                        ),
                    )
                }
            } finally {
                workingLibraryTrackIds.value -= goingIn
            }
        }
    }

    /**
     * Turns the album's heart at once and writes it. Taps are written in their order; only the newest one's failure is
     * said and turns the heart back, to what the server has.
     */
    fun toggleAlbumFavorite(album: Album?) {
        val currentAlbum = album ?: return
        val target = !(albumFavorite.value ?: return)
        if (repository.currentProfileId() != albumOwner) return
        albumFavorite.value = target
        val tap = ++albumFavoriteTap
        scope.launch {
            albumFavoriteWrites.withLock {
                repository.setAlbumFavorite(currentAlbum, target).onSuccess { albumFavoriteStored = target }
            }.onFailure { error ->
                Log.w(TAG, "Album favorite failed for ${currentAlbum.id}", error)
                if (tap != albumFavoriteTap) return@onFailure
                albumFavorite.value = albumFavoriteStored
                onMessage(error.toDetailMessage(R.string.detail_album_favorite_failed))
            }
        }
    }

    /** The page's songs an added album brings along: neither there yet nor being added on their own. */
    private fun songsToGoIn(): Set<String> = (uiState.value as? AlbumDetailUiState.Content)?.songs.orEmpty()
        .filter { it.libraryMembership != LibraryMembership.Added && !it.isUnavailable }
        .mapTo(HashSet()) { it.id } - workingLibraryTrackIds.value

    private fun observeAlbumSaved(albumId: MediaId) {
        albumSavedJob?.cancel()
        val removable = Capability.ALBUM_REMOVE in ServiceFeatureCatalog.forProvider(albumId.provider).capabilities
        albumSavedJob = scope.launch {
            // With the account: two accounts that both lack the album are one and the same state.
            combine(
                repository.observeAlbumSaved(albumId),
                repository.currentProfileIdFlow,
                albumFavorite,
            ) { state, profileId, favorite ->
                if (profileId == albumOwner) albumLibraryRow(state, removable) to favorite else null to null
            }.collect { (row, favorite) ->
                val current = uiState.value as? AlbumDetailUiState.Content ?: return@collect
                uiState.value = current.copy(libraryRow = row, albumFavorite = favorite)
            }
        }
    }

    private fun observeFavoriteStates() {
        scope.launch {
            combine(
                favoriteBase.flatMapLatest { tracks -> repository.observeFavoriteStates(tracks) },
                pendingFavoriteTaps,
            ) { states, taps -> states to taps }
                .collect { (states, taps) -> applyFavoriteStates(states, taps) }
        }
    }

    private fun applyFavoriteStates(
        states: Map<MediaId, FavoriteState>,
        taps: Map<MediaId, PendingFavoriteTap>,
    ) {
        val current = uiState.value as? AlbumDetailUiState.Content ?: return
        albumSongs = albumSongs.map { track ->
            // Carry the latest repository answer timestamp on a pending tap so a failed write
            // falling back to that answer animates as a rollback instead of a quiet late answer.
            val tap = taps[track.id]
            val answeredAtMs = states[track.id]?.answeredAtMs ?: 0L
            val state = tap?.let { FavoriteState(it.favorite, fromUser = true, answeredAtMs = answeredAtMs) }
                ?: states[track.id]
                ?: return@map track
            val shown = favoriteGlyphs[track.id] ?: FavoriteGlyph(track.isStarred)
            val glyph = when {
                track.id in favoriteSettledRows -> shown.next(state)
                tap != null || (state.fromUser && track.id in repository.favoriteOverrides.value) -> {
                    settleFavoriteRow(track.id)
                    shown.next(state)
                }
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
        uiState.value = current.copy(
            songs = current.songs.map { song ->
                val glyph = MediaId.parseOrNull(song.id)?.let(favoriteGlyphs::get) ?: return@map song
                song.copy(isStarred = glyph.favorite, favoriteQuietFlips = glyph.quietFlips)
            },
        )
    }

    private fun settleFavoriteRow(id: MediaId) {
        favoriteSettledRows += id
        favoriteCatchingUpRows -= id
    }

    private fun endFavoriteCatchUp() {
        favoriteOpeningCheck = null
        favoriteSettledRows += favoriteCatchingUpRows
        favoriteCatchingUpRows.clear()
    }

    private fun addToLibrary(track: Track) {
        val songId = track.id.toString()
        if (songId in workingLibraryTrackIds.value) return
        val current = uiState.value as? AlbumDetailUiState.Content
        if (current?.songs?.firstOrNull { it.id == songId }?.libraryMembership == LibraryMembership.Added) return
        workingLibraryTrackIds.value += songId
        scope.launch {
            try {
                // Confirmed membership arrives through observeLibraryMembership.
                repository.addToLibrary(track)
            } finally {
                workingLibraryTrackIds.value -= songId
            }
        }
    }

    private fun observeLibraryMembership() {
        scope.launch {
            combine(repository.trackLibraryStates, workingLibraryTrackIds) { states, working -> states to working }
                .collectLatest { (states, working) ->
                    val current = uiState.value as? AlbumDetailUiState.Content ?: return@collectLatest
                    uiState.value = current.copy(songs = current.songs.withLibraryMembership(states, working))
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

    private companion object {
        private const val TAG = "AlbumDetailVM"
    }
}
