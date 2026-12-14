package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.R
import com.gpo.yoin.data.album.LinkedSongRatings
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.FavoriteState
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.FavoriteGlyph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Sentinel id assigned to a Spotify App Remote track with a blank URI; cannot be saved. */
private const val REMOTE_UNKNOWN_TRACK_ID = "spotify-remote-unknown"

internal data class TrackActionsState(
    val favorite: FavoriteGlyph,
    val membershipTrackId: MediaId?,
    val membership: LibraryMembership,
    val workingTrackIds: Set<MediaId>,
)

/**
 * Coordinates per-track actions on Now Playing: favorite heart state & toggles, Apple Music
 * library membership observation/additions, and track rating writes/clears with undo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NowPlayingTrackActionsController(
    private val scope: CoroutineScope,
    private val playbackState: StateFlow<PlaybackState>,
    private val currentSongId: StateFlow<MediaId?>,
    private val repository: YoinRepository,
    private val linkedSongRatings: LinkedSongRatings,
    private val onMessage: (UiText) -> Unit,
) {

    private data class LibraryActionKey(val profileId: String, val trackId: MediaId)

    private class TrackHeart(val trackId: MediaId?, val glyph: FavoriteGlyph)

    private val _isStarred = MutableStateFlow(false)
    private val _libraryActions = MutableStateFlow<Map<LibraryActionKey, Any>>(emptyMap())

    private val _ratingCleared = MutableSharedFlow<RatingCleared>(extraBufferCapacity = 4)

    /** A rating cleared back to "not rated" ([clearRating]), emitted for snackbar Undo. */
    val ratingCleared: SharedFlow<RatingCleared> = _ratingCleared.asSharedFlow()

    /** Current track's own score, falling back to a linked album copy's rating when unrated. */
    val ratingFlow: Flow<Float?> = playbackState
        .map { it.currentTrack }
        .distinctUntilChanged { old, new -> old?.id == new?.id && old?.albumId == new?.albumId }
        .flatMapLatest { track ->
            if (track != null) {
                combine(
                    repository.getRating(track.id).map { it?.rating },
                    linkedSongRatings.observe(track).onStart { emit(null) },
                ) { own, linked -> own ?: linked }
            } else {
                flowOf(null)
            }
        }

    /**
     * Folds repository favorite updates for the current track into [FavoriteGlyph] so late Spotify
     * answers crossfade quietly while user taps, rollbacks, library syncs, and track changes beat.
     */
    private val favoriteFlow: Flow<FavoriteGlyph> = playbackState
        .map { it.currentTrack }
        .distinctUntilChanged { old, new -> old?.id == new?.id && old?.isStarred == new?.isStarred }
        .flatMapLatest { track ->
            val states = if (track == null) {
                flowOf(FavoriteState(isStarred = false))
            } else {
                repository.observeFavoriteState(track)
            }
            states.map { state -> track?.id to state }
        }
        .runningFold(null as TrackHeart?) { shown, (trackId, state) ->
            val glyph = when {
                shown == null -> FavoriteGlyph.of(state)
                trackId != shown.trackId -> shown.glyph.forTrack(state)
                else -> shown.glyph.next(state)
            }
            TrackHeart(trackId, glyph)
        }
        .filterNotNull()
        .map { it.glyph }

    private val libraryMembershipFlow = currentSongId.flatMapLatest { songId ->
        if (songId == null) {
            flowOf(null to LibraryMembership.Unknown)
        } else {
            repository.observeLibraryMembership(songId).map { songId to it }
        }
    }

    val trackActionsFlow: Flow<TrackActionsState> = combine(
        favoriteFlow,
        libraryMembershipFlow,
        _libraryActions,
        repository.currentProfileIdFlow,
    ) { favorite, (membershipId, membership), operations, profileId ->
        val workingIds = operations.keys.filter { it.profileId == profileId }.mapTo(linkedSetOf()) { it.trackId }
        TrackActionsState(favorite, membershipId, membership, workingIds)
    }

    /** Refreshes library membership when the playing track or active profile changes. */
    fun startObservingLibraryMembership() {
        scope.launch {
            combine(currentSongId, repository.currentProfileIdFlow) { songId, profileId -> songId to profileId }
                .distinctUntilChanged()
                .collectLatest { (songId, _) ->
                    val track = playbackState.value.currentTrack
                    if (track != null &&
                        !track.isTemporary &&
                        track.id == songId &&
                        Capability.LIBRARY_ADD in repository.currentCapabilities()
                    ) {
                        repository.refreshLibraryMembership(track)
                    }
                }
        }
    }

    /** Updates the fallback starred flag synchronously on track change. */
    fun onSongChanged(track: Track?) {
        _isStarred.value = track?.isStarred == true
    }

    /** Persists a committed track rating when [songId] matches the live playing track. */
    fun setRating(songId: String, rating: Float) {
        // A temporary track (an Inbox entry's own audio) is rated once it is kept in a library.
        if (playbackState.value.currentTrack?.isTemporary == true) return
        val currentId = playbackState.value.currentTrack?.id ?: return
        if (currentId.toString() != songId) return
        repository.setRating(currentId, rating)
    }

    /** Clears the playing track's rating back to unrated and emits [ratingCleared] when [was] is non-null. */
    fun clearRating(songId: String, was: Float?) {
        if (playbackState.value.currentTrack?.isTemporary == true) return
        val currentId = playbackState.value.currentTrack?.id ?: return
        if (currentId.toString() != songId) return
        repository.clearRating(currentId)
        if (was != null) _ratingCleared.tryEmit(RatingCleared(currentId, was))
    }

    /** Restores a rating cleared via [clearRating]. */
    fun undoRatingClear(done: RatingCleared) {
        repository.setRating(done.trackId, done.was)
    }

    fun toggleFavorite(currentUiState: NowPlayingUiState) {
        val track = playbackState.value.currentTrack?.takeUnless { it.isTemporary } ?: return
        val songId = track.id
        if (songId.rawId.isBlank() || songId.rawId == REMOTE_UNKNOWN_TRACK_ID) {
            onMessage(UiText.Res(R.string.np_msg_cant_save))
            return
        }
        val currentFavorite = (currentUiState as? NowPlayingUiState.Playing)?.isStarred ?: _isStarred.value
        scope.launch { setFavorite(track, !currentFavorite) }
    }

    /** Toggles favorite state for the playing track even while Now Playing is closed (keyboard shortcut). */
    fun toggleFavoriteOfPlaying() {
        val track = playbackState.value.currentTrack?.takeUnless { it.isTemporary } ?: return
        if (track.id.rawId.isBlank() || track.id.rawId == REMOTE_UNKNOWN_TRACK_ID) {
            onMessage(UiText.Res(R.string.np_msg_cant_save))
            return
        }
        scope.launch {
            val starred = repository.observeFavoriteState(track).first().isStarred
            setFavorite(track, !starred)
        }
    }

    fun addCurrentToLibrary(currentUiState: NowPlayingUiState) {
        val track = playbackState.value.currentTrack?.takeUnless { it.isTemporary } ?: return
        val profileId = repository.currentProfileId() ?: return
        val key = LibraryActionKey(profileId, track.id)
        if (Capability.LIBRARY_ADD !in repository.currentCapabilities() || key in _libraryActions.value) return
        if ((currentUiState as? NowPlayingUiState.Playing)?.libraryMembership == LibraryMembership.Added) return
        val operation = Any()
        _libraryActions.update { it + (key to operation) }
        scope.launch {
            try {
                repository.addToLibrary(track)
                    .onSuccess { membership ->
                        if (repository.currentProfileId() != profileId) return@onSuccess
                        onMessage(
                            if (membership == LibraryMembership.Added) {
                                UiText.Res(R.string.np_msg_added_apple)
                            } else {
                                UiText.Res(R.string.np_msg_apple_pending)
                            },
                        )
                    }
                    .onFailure { error ->
                        if (repository.currentProfileId() != profileId) return@onFailure
                        onMessage(userMessage(error.message, R.string.np_msg_couldnt_add_apple))
                    }
            } finally {
                _libraryActions.update { operations ->
                    if (operations[key] === operation) operations - key else operations
                }
            }
        }
    }

    private suspend fun setFavorite(track: Track, nextFavorite: Boolean) {
        repository.setFavorite(track, nextFavorite)
            .onSuccess {
                _isStarred.value = nextFavorite
            }
            .onFailure { error ->
                onMessage(
                    userMessage(
                        error.message,
                        if (nextFavorite) {
                            R.string.np_msg_couldnt_save_favorite
                        } else {
                            R.string.np_msg_couldnt_remove_favorite
                        },
                    ),
                )
            }
    }
}

/** A rating cleared back to unrated via [NowPlayingViewModel.clearRating]; [was] restores it on undo. */
data class RatingCleared(val trackId: MediaId, val was: Float)
