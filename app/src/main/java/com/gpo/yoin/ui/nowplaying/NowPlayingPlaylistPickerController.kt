package com.gpo.yoin.ui.nowplaying

import androidx.annotation.StringRes
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.AddToPlaylistRow
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Coordinates the Add-to-playlist sheet and shell snackbar messages for [NowPlayingViewModel]:
 * target track snapshots, fresh writable-playlist fetching, adding to an existing playlist, and
 * creating a new playlist with the target tracks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NowPlayingPlaylistPickerController(
    private val scope: CoroutineScope,
    private val currentSongId: StateFlow<MediaId?>,
    private val repository: YoinRepository,
    private val onPlaylistMutated: () -> Unit,
) {

    private val _addToPlaylistTarget = MutableStateFlow<List<MediaId>?>(null)
    val addToPlaylistTarget: StateFlow<List<MediaId>?> = _addToPlaylistTarget.asStateFlow()

    private val _addToPlaylistMessages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)

    /** One-shot confirmations and errors surfaced by the shell SnackbarHost. */
    val addToPlaylistMessages: SharedFlow<UiText> = _addToPlaylistMessages.asSharedFlow()

    /** Refetches writable playlists each time [addToPlaylistTarget] becomes non-null. */
    val writablePlaylists: StateFlow<List<AddToPlaylistRow>> = _addToPlaylistTarget
        .flatMapLatest { target ->
            if (target == null) flowOf(emptyList()) else flowOf(fetchWritablePlaylists())
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun emitMessage(message: UiText) {
        _addToPlaylistMessages.tryEmit(message)
    }

    fun postMessage(message: String) {
        emitMessage(UiText.Raw(message))
    }

    fun requestAddTracksToPlaylist(trackIds: List<MediaId>) {
        val distinctTargets = trackIds.distinct()
        if (distinctTargets.isEmpty()) return
        _addToPlaylistTarget.value = distinctTargets
    }

    fun requestAddCurrentToPlaylist() {
        val songId = currentSongId.value ?: return
        requestAddTracksToPlaylist(listOf(songId))
    }

    fun dismissAddToPlaylistSheet() {
        _addToPlaylistTarget.value = null
    }

    fun addTargetsToExistingPlaylist(playlistId: MediaId) {
        val targets = _addToPlaylistTarget.value ?: return
        val playlistName = writablePlaylists.value.firstOrNull { it.id == playlistId }?.name
        _addToPlaylistTarget.value = null
        scope.launch {
            repository.addTracksToPlaylist(playlistId, targets)
                .onSuccess {
                    onPlaylistMutated()
                    emitMessage(addedTo(playlistName))
                }
                .onFailure {
                    emitMessage(couldntAddTo(it.message, playlistName))
                }
        }
    }

    fun createPlaylistAndAddTargets(name: String) {
        val targets = _addToPlaylistTarget.value ?: return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            _addToPlaylistTarget.value = null
            return
        }
        _addToPlaylistTarget.value = null
        scope.launch {
            repository.createPlaylist(trimmedName)
                .onFailure {
                    emitMessage(
                        userMessage(it.message, R.string.np_msg_couldnt_create, listOf(trimmedName)),
                    )
                }
                .onSuccess { playlist ->
                    // Keep the created playlist even if adding tracks fails afterward.
                    repository.addTracksToPlaylist(playlist.id, targets)
                        .onSuccess {
                            onPlaylistMutated()
                            emitMessage(addedTo(trimmedName))
                        }
                        .onFailure {
                            onPlaylistMutated()
                            emitMessage(
                                userMessage(it.message, R.string.np_msg_created_but_failed, listOf(trimmedName)),
                            )
                        }
                }
        }
    }

    private suspend fun fetchWritablePlaylists(): List<AddToPlaylistRow> =
        runSuspendCatching { repository.getPlaylists() }
            .getOrDefault(emptyList())
            .filter { it.canWrite }
            .map { playlist ->
                AddToPlaylistRow(
                    id = playlist.id,
                    name = playlist.name,
                    songCount = playlist.songCount,
                    coverArtUrl = repository.resolveCoverUrl(playlist.coverArt, CoverSizes.rowPx),
                )
            }
}

internal fun userMessage(
    raw: String?,
    @StringRes fallback: Int,
    args: List<Any> = emptyList(),
): UiText = raw?.takeIf { it.isNotBlank() }?.let { UiText.Raw(it) } ?: UiText.Res(fallback, args)

private fun addedTo(name: String?): UiText =
    if (name.isNullOrBlank()) {
        UiText.Res(R.string.np_msg_added_to_playlist)
    } else {
        UiText.Res(R.string.np_msg_added_to, listOf(name))
    }

private fun couldntAddTo(raw: String?, name: String?): UiText =
    if (name.isNullOrBlank()) {
        userMessage(raw, R.string.np_msg_couldnt_add_to_playlist)
    } else {
        userMessage(raw, R.string.np_msg_couldnt_add_to, listOf(name))
    }
