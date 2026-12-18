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
        .map { it.currentTrack to it.currentTrackProfileId }
        .distinctUntilChanged { (oldT, oldP), (newT, newP) ->
            oldT?.id == newT?.id && oldT?.albumId == newT?.albumId && oldP == newP
        }
        .flatMapLatest { (track, ownerProfileId) ->
            if (track != null) {
                val ownFlow = if (ownerProfileId != null) {
                    repository.getRatingForProfile(track.id, ownerProfileId).map { it?.rating }
                } else {
                    repository.getRating(track.id).map { it?.rating }
                }
                combine(
                    ownFlow,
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
        .map { it.currentTrack to it.currentTrackProfileId }
        .distinctUntilChanged { (oldT, oldP), (newT, newP) ->
            oldT?.id == newT?.id && oldT?.isStarred == newT?.isStarred && oldP == newP
        }
        .flatMapLatest { (track, ownerProfileId) ->
            val states = if (track == null) {
                flowOf(FavoriteState(isStarred = false))
            } else if (ownerProfileId != null) {
                repository.observeFavoriteStateForProfile(track, ownerProfileId)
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

    private val libraryMembershipFlow = playbackState
        .map { it.currentTrack?.id to it.currentTrackProfileId }
        .distinctUntilChanged()
        .flatMapLatest { (songId, ownerProfileId) ->
            if (songId == null) {
                flowOf(null to LibraryMembership.Unknown)
            } else if (ownerProfileId != null) {
                repository.observeLibraryMembershipForProfile(songId, ownerProfileId).map { songId to it }
            } else {
                repository.observeLibraryMembership(songId).map { songId to it }
            }
        }

    val trackActionsFlow: Flow<TrackActionsState> = combine(
        favoriteFlow,
        libraryMembershipFlow,
        _libraryActions,
        repository.currentProfileIdFlow,
        playbackState.map { it.currentTrackProfileId }.distinctUntilChanged(),
    ) { favorite, (membershipId, membership), operations, activeProfileId, ownerProfileId ->
        val effectiveProfileId = ownerProfileId ?: activeProfileId
        val workingIds = operations.keys.filter { it.profileId == effectiveProfileId }.mapTo(linkedSetOf()) { it.trackId }
        TrackActionsState(favorite, membershipId, membership, workingIds)
    }

    /** Refreshes library membership when the playing track or active profile changes. */
    fun startObservingLibraryMembership() {
        scope.launch {
            combine(
                currentSongId,
                repository.currentProfileIdFlow,
                playbackState.map { it.currentTrackProfileId }.distinctUntilChanged(),
            ) { songId, profileId, ownerProfileId -> Triple(songId, profileId, ownerProfileId) }
                .distinctUntilChanged()
                .collectLatest { (songId, _, ownerProfileId) ->
                    val track = playbackState.value.currentTrack
                    if (track == null || track.isTemporary || track.id != songId) return@collectLatest
                    if (ownerProfileId != null) {
                        val caps = com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(track.id.provider).capabilities
                        if (Capability.LIBRARY_ADD in caps) {
                            repository.refreshLibraryMembershipForProfile(track, ownerProfileId)
                        }
                    } else if (Capability.LIBRARY_ADD in repository.currentCapabilities()) {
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
        val state = playbackState.value
        if (state.currentTrack?.isTemporary == true) return
        val currentId = state.currentTrack?.id ?: return
        if (currentId.toString() != songId) return
        val ownerProfileId = state.currentTrackProfileId
        if (ownerProfileId != null) {
            repository.setRatingForProfile(currentId, rating, ownerProfileId)
        } else {
            repository.setRating(currentId, rating)
        }
    }

    /** Clears the playing track's rating back to unrated and emits [ratingCleared] when [was] is non-null. */
    fun clearRating(songId: String, was: Float?) {
        val state = playbackState.value
        if (state.currentTrack?.isTemporary == true) return
        val currentId = state.currentTrack?.id ?: return
        if (currentId.toString() != songId) return
        val ownerProfileId = state.currentTrackProfileId
        if (ownerProfileId != null) {
            repository.clearRatingForProfile(currentId, ownerProfileId)
        } else {
            repository.clearRating(currentId)
        }
        if (was != null) _ratingCleared.tryEmit(RatingCleared(currentId, was, ownerProfileId))
    }

    /** Restores a rating cleared via [clearRating]. */
    fun undoRatingClear(done: RatingCleared) {
        if (done.profileId != null) {
            repository.setRatingForProfile(done.trackId, done.was, done.profileId)
        } else {
            repository.setRating(done.trackId, done.was)
        }
    }

    fun toggleFavorite(currentUiState: NowPlayingUiState) {
        val state = playbackState.value
        val track = state.currentTrack?.takeUnless { it.isTemporary } ?: return
        val songId = track.id
        if (songId.rawId.isBlank() || songId.rawId == REMOTE_UNKNOWN_TRACK_ID) {
            onMessage(UiText.Res(R.string.np_msg_cant_save))
            return
        }
        val currentFavorite = (currentUiState as? NowPlayingUiState.Playing)?.isStarred ?: _isStarred.value
        val ownerProfileId = state.currentTrackProfileId
        scope.launch { setFavorite(track, !currentFavorite, ownerProfileId) }
    }

    /** Toggles favorite state for the playing track even while Now Playing is closed (keyboard shortcut). */
    fun toggleFavoriteOfPlaying() {
        val state = playbackState.value
        val track = state.currentTrack?.takeUnless { it.isTemporary } ?: return
        if (track.id.rawId.isBlank() || track.id.rawId == REMOTE_UNKNOWN_TRACK_ID) {
            onMessage(UiText.Res(R.string.np_msg_cant_save))
            return
        }
        val ownerProfileId = state.currentTrackProfileId
        scope.launch {
            val starred = if (ownerProfileId != null) {
                repository.observeFavoriteStateForProfile(track, ownerProfileId).first().isStarred
            } else {
                repository.observeFavoriteState(track).first().isStarred
            }
            setFavorite(track, !starred, ownerProfileId)
        }
    }

    fun addCurrentToLibrary(currentUiState: NowPlayingUiState) {
        val state = playbackState.value
        val track = state.currentTrack?.takeUnless { it.isTemporary } ?: return
        val ownerProfileId = state.currentTrackProfileId
        val profileId = ownerProfileId ?: repository.currentProfileId() ?: return
        val key = LibraryActionKey(profileId, track.id)
        val capabilities = if (ownerProfileId != null) {
            com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(track.id.provider).capabilities
        } else {
            repository.currentCapabilities()
        }
        if (Capability.LIBRARY_ADD !in capabilities || key in _libraryActions.value) return
        if ((currentUiState as? NowPlayingUiState.Playing)?.libraryMembership == LibraryMembership.Added) return
        val operation = Any()
        _libraryActions.update { it + (key to operation) }
        scope.launch {
            try {
                val result = if (ownerProfileId != null) {
                    repository.addToLibraryForProfile(track, ownerProfileId)
                } else {
                    repository.addToLibrary(track)
                }
                result
                    .onSuccess { membership ->
                        if (ownerProfileId == null && repository.currentProfileId() != profileId) return@onSuccess
                        onMessage(
                            if (membership == LibraryMembership.Added) {
                                UiText.Res(R.string.np_msg_added_apple)
                            } else {
                                UiText.Res(R.string.np_msg_apple_pending)
                            },
                        )
                    }
                    .onFailure { error ->
                        if (ownerProfileId == null && repository.currentProfileId() != profileId) return@onFailure
                        onMessage(userMessage(error.message, R.string.np_msg_couldnt_add_apple))
                    }
            } finally {
                _libraryActions.update { operations ->
                    if (operations[key] === operation) operations - key else operations
                }
            }
        }
    }

    private suspend fun setFavorite(track: Track, nextFavorite: Boolean, ownerProfileId: String? = null) {
        val result = if (ownerProfileId != null) {
            repository.setFavoriteForProfile(track, nextFavorite, ownerProfileId)
        } else {
            repository.setFavorite(track, nextFavorite)
        }
        result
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
data class RatingCleared(val trackId: MediaId, val was: Float, val profileId: String? = null)
