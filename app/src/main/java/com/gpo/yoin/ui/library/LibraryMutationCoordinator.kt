package com.gpo.yoin.ui.library

import com.gpo.yoin.R
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.component.toUserMessage
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates user-initiated Library mutations: adding tracks to the library (with per-profile
 * in-flight deduplication and pending Apple Music rechecks), creating playlists, invalidating
 * stale playlist lists, and applying in-place favorite overrides to UI state.
 */
internal class LibraryMutationCoordinator(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val uiState: MutableStateFlow<LibraryUiState>,
    private val trackLibraryStates: StateFlow<Map<MediaId, LibraryMembership>>,
    private val messages: MutableSharedFlow<String>,
    private val copyResolver: LibraryCopyResolver,
    private val onPlaylistMutated: () -> Unit,
    private val currentDataGeneration: () -> Long,
    private val isDataLoadCurrent: (generation: Long, profileId: String?) -> Boolean,
    private val isSpotifyProvider: () -> Boolean,
    private val markPlaylistsStale: () -> Unit,
    private val hasCachedPlaylists: () -> Boolean,
    private val loadPlaylists: suspend () -> List<Playlist>,
    private val onPlaylistsLoaded: (List<Playlist>) -> Unit,
    private val onPlaylistCreated: (Playlist) -> Unit,
) {
    private data class LibraryOperationKey(val profileId: String, val trackId: MediaId)

    private val _workingLibraryTrackIds = MutableStateFlow<Set<MediaId>>(emptySet())
    val workingLibraryTrackIds: StateFlow<Set<MediaId>> = _workingLibraryTrackIds.asStateFlow()

    private val libraryOperations = mutableMapOf<LibraryOperationKey, Long>()
    private var libraryOperationToken = 0L
    private var pendingLibraryCheck: Track? = null

    fun onProfileChanged() {
        updateWorkingLibraryTrackIds()
    }

    /** Re-queries library membership for the most recent pending Apple Music addition. */
    fun checkPendingLibraryAddition() {
        pendingLibraryCheck?.let(::addSongToLibrary)
    }

    fun addSongToLibrary(track: Track) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        if (!current.canAddToLibrary) return
        val profileId = repository.currentProfileId() ?: return
        val operationKey = LibraryOperationKey(profileId, track.id)
        if (operationKey in libraryOperations) return
        if (trackLibraryStates.value[track.id] == LibraryMembership.Added) return
        updateContent { copy(libraryActionFeedback = libraryActionFeedback - track.id) }
        val operationToken = ++libraryOperationToken
        libraryOperations[operationKey] = operationToken
        updateWorkingLibraryTrackIds()
        scope.launch {
            try {
                // Pending additions recheck membership without re-posting; only confirmed membership marks Added.
                repository.addToLibrary(track)
                    .onSuccess { membership ->
                        if (repository.currentProfileId() != profileId) return@onSuccess
                        when (membership) {
                            LibraryMembership.Added -> {
                                if (pendingLibraryCheck?.id == track.id) pendingLibraryCheck = null
                                val message = copyResolver.shown(
                                    R.string.library_feedback_added,
                                    "Added to library",
                                )
                                showLibraryActionFeedback(track.id, message)
                                messages.tryEmit(message)
                            }
                            LibraryMembership.Pending -> {
                                pendingLibraryCheck = track
                                val message = copyResolver.shown(
                                    R.string.library_feedback_apple_music_pending,
                                    APPLE_MUSIC_PENDING_ENGLISH,
                                )
                                showLibraryActionFeedback(track.id, message)
                                messages.tryEmit(message)
                            }
                            else -> Unit
                        }
                    }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        if (repository.currentProfileId() != profileId) return@onFailure
                        val message = error.toUserMessage(
                            copyResolver.shown(
                                R.string.library_error_add_song,
                                "Couldn't add this song to the library.",
                            ),
                        )
                        showLibraryActionFeedback(track.id, message, isError = true)
                        messages.tryEmit(message)
                    }
            } finally {
                if (libraryOperations[operationKey] == operationToken) {
                    libraryOperations.remove(operationKey)
                    updateWorkingLibraryTrackIds()
                }
            }
        }
    }

    fun applyFavoriteOverrides(
        overrides: Map<MediaId, Boolean>,
        songsAreLikedSongs: Boolean,
        updateCaches: (Map<MediaId, Boolean>, Boolean) -> Unit = { _, _ -> },
    ) {
        if (overrides.isEmpty()) return
        updateCaches(overrides, songsAreLikedSongs)
        updateContent {
            copy(
                songs = songs?.applySongsOverrides(overrides, songsAreLikedSongs),
                favorites = favorites?.applyFavoriteOverrides(overrides),
                searchResults = searchResults?.applyFavoriteOverrides(overrides),
            )
        }
    }

    /**
     * Marks cached playlists stale and re-reads them in place when a playlist-bearing tab is
     * visible. On Spotify's All view the existing rows stay visible rather than triggering a full
     * library sync; visiting the Playlists tab reads the list fresh.
     */
    fun invalidatePlaylists() {
        markPlaylistsStale()
        val current = uiState.value as? LibraryUiState.Content ?: return
        val rereads = when (current.selectedTab) {
            LibraryTab.Playlists -> true
            LibraryTab.All -> !isSpotifyProvider()
            else -> false
        }
        if (!rereads || !hasCachedPlaylists()) return
        val generation = currentDataGeneration()
        val profileId = repository.currentProfileId()
        scope.launch {
            runSuspendCatching { loadPlaylists() }
                .onSuccess { playlists ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    onPlaylistsLoaded(playlists)
                }
        }
    }

    /**
     * Creates an empty playlist on the active source and splices it into the cached list without
     * wiping unrelated tabs.
     */
    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val generation = currentDataGeneration()
        val profileId = repository.currentProfileId()
        scope.launch {
            repository.createPlaylist(trimmed)
                .onSuccess { created ->
                    if (!isDataLoadCurrent(generation, profileId)) return@onSuccess
                    onPlaylistCreated(created)
                    onPlaylistMutated()
                    messages.tryEmit(
                        copyResolver.shown(R.string.library_playlist_created, "Created \"$trimmed\"", trimmed),
                    )
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (!isDataLoadCurrent(generation, profileId)) return@onFailure
                    messages.tryEmit(
                        error.message ?: copyResolver.shown(
                            R.string.library_playlist_create_failed,
                            "Couldn't create \"$trimmed\"",
                            trimmed,
                        ),
                    )
                }
        }
    }

    private fun updateWorkingLibraryTrackIds() {
        val profileId = repository.currentProfileId()
        _workingLibraryTrackIds.value = libraryOperations.keys
            .filter { it.profileId == profileId }
            .mapTo(linkedSetOf()) { it.trackId }
    }

    private fun showLibraryActionFeedback(id: MediaId, message: String, isError: Boolean = false) {
        updateContent {
            copy(libraryActionFeedback = libraryActionFeedback + (id to LibraryActionFeedback(message, isError)))
        }
    }

    private inline fun updateContent(
        transform: LibraryUiState.Content.() -> LibraryUiState.Content,
    ) {
        val current = uiState.value as? LibraryUiState.Content ?: return
        uiState.value = current.transform()
    }
}

internal const val APPLE_MUSIC_PENDING_ENGLISH =
    "Waiting for Apple Music" // i18n-allow: LibraryViewModelTest asserts this English

internal fun List<Track>.applyFavoriteOverrides(
    overrides: Map<MediaId, Boolean>,
): List<Track> = map { track ->
    overrides[track.id]?.let { isStarred -> track.copy(isStarred = isStarred) } ?: track
}

/** Applies favorite overrides to the Songs list, dropping unliked tracks when Songs is the liked list. */
internal fun List<Track>.applySongsOverrides(
    overrides: Map<MediaId, Boolean>,
    songsAreLikedSongs: Boolean,
): List<Track> {
    val applied = applyFavoriteOverrides(overrides)
    return if (songsAreLikedSongs) applied.filter(Track::isStarred) else applied
}

internal fun SearchResults.applyFavoriteOverrides(
    overrides: Map<MediaId, Boolean>,
): SearchResults = copy(
    tracks = tracks.applyFavoriteOverrides(overrides),
)

internal fun Starred.applyFavoriteOverrides(
    overrides: Map<MediaId, Boolean>,
): Starred = copy(
    tracks = tracks
        .applyFavoriteOverrides(overrides)
        .filter(Track::isStarred),
)
