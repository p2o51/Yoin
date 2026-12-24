package com.gpo.yoin.ui.blend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendAddResult
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface BlendDetailUiState {
    data object Loading : BlendDetailUiState

    data object NotFound : BlendDetailUiState

    data class Content(
        val detail: BlendDetail,
        val playableEntries: List<BlendQueueEntry>,
        val playableIndexByEntryId: Map<String, Int>,
        val coverRefs: List<BlendCoverRef>,
        val providers: Set<String>,
        val isRefreshing: Boolean = false,
        val isReorderMode: Boolean = false,
        val expandedHiddenBlocks: Set<String> = emptySet(),
    ) : BlendDetailUiState
}

class BlendViewModel(
    val blendId: String,
    private val blendRepository: BlendRepository,
    val coverResolver: BlendCoverResolver,
    private val onPlayBlend: (
        detail: BlendDetail,
        entries: List<BlendQueueEntry>,
        startIndex: Int,
        shuffled: Boolean,
    ) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val isRefreshing = MutableStateFlow(false)
    private val isReorderMode = MutableStateFlow(false)
    private val expandedHiddenBlocks = MutableStateFlow<Set<String>>(emptySet())

    val uiState: StateFlow<BlendDetailUiState> = combine(
        blendRepository.observeBlendDetail(blendId),
        isRefreshing,
        isReorderMode,
        expandedHiddenBlocks,
    ) { detail, refreshing, reorderMode, expandedHidden ->
        if (detail == null) {
            BlendDetailUiState.NotFound
        } else {
            val playableEntries = blendRepository.flattenPlayableQueue(detail)
            BlendDetailUiState.Content(
                detail = detail,
                playableEntries = playableEntries,
                playableIndexByEntryId = buildPlayableIndexMap(playableEntries),
                coverRefs = extractBlendHeaderCovers(detail),
                providers = detail.blocks.mapTo(linkedSetOf()) { it.provider },
                isRefreshing = refreshing,
                isReorderMode = reorderMode && detail.blocks.size > 1,
                expandedHiddenBlocks = expandedHidden,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BlendDetailUiState.Loading,
    )

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 6)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val _deleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val deleted: SharedFlow<Unit> = _deleted.asSharedFlow()

    fun nowMs(): Long = clock()

    fun playAll(shuffled: Boolean) {
        val content = uiState.value as? BlendDetailUiState.Content ?: return
        if (content.playableEntries.isEmpty()) {
            _messages.tryEmit(UiText.Res(R.string.blend_msg_no_playable))
            return
        }
        onPlayBlend(content.detail, content.playableEntries, 0, shuffled)
    }

    fun playTrackBlock(blockId: String) {
        val content = uiState.value as? BlendDetailUiState.Content ?: return
        val index = content.playableIndexByEntryId[trackBlockEntryId(blockId)]
        if (index == null) {
            _messages.tryEmit(UiText.Res(R.string.blend_block_unavailable_snackbar))
            return
        }
        onPlayBlend(content.detail, content.playableEntries, index, false)
    }

    fun playPlaylistTrack(blockId: String, trackRowId: String) {
        val content = uiState.value as? BlendDetailUiState.Content ?: return
        val index = content.playableIndexByEntryId[playlistTrackEntryId(blockId, trackRowId)]
        if (index == null) {
            _messages.tryEmit(UiText.Res(R.string.blend_block_unavailable_snackbar))
            return
        }
        onPlayBlend(content.detail, content.playableEntries, index, false)
    }

    fun notifyUnavailableTrack() {
        _messages.tryEmit(UiText.Res(R.string.blend_block_unavailable_snackbar))
    }

    fun refresh() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                val summary = runSuspendCatching { blendRepository.refreshBlend(blendId) }.getOrNull()
                when {
                    summary == null -> Unit
                    summary.checked == 0 -> _messages.tryEmit(UiText.Res(R.string.blend_msg_refreshed_empty))
                    summary.updated > 0 -> _messages.tryEmit(
                        UiText.Res(R.string.blend_msg_refreshed_updated, listOf(summary.updated)),
                    )
                    else -> _messages.tryEmit(UiText.Res(R.string.blend_msg_refreshed_up_to_date))
                }
            } finally {
                isRefreshing.value = false
            }
        }
    }

    fun rename(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runSuspendCatching { blendRepository.renameBlend(blendId, trimmed) }
                .onSuccess {
                    _messages.tryEmit(UiText.Res(R.string.blend_msg_renamed, listOf(trimmed)))
                }
        }
    }

    fun delete() {
        val currentTitle = (uiState.value as? BlendDetailUiState.Content)?.detail?.title.orEmpty()
        viewModelScope.launchToTheEnd {
            // The confirm dialog fades first; saving takes the last of its fade.
            delay(DialogFadeMs)
            runSuspendCatching { blendRepository.deleteBlend(blendId) }
                .onSuccess {
                    if (currentTitle.isNotEmpty()) {
                        _messages.tryEmit(UiText.Res(R.string.blend_msg_deleted, listOf(currentTitle)))
                    }
                    _deleted.tryEmit(Unit)
                }
        }
    }

    fun removeBlock(blockId: String) {
        viewModelScope.launchToTheEnd {
            runSuspendCatching { blendRepository.removeBlock(blendId, blockId) }
        }
    }

    fun unlinkPlaylistBlock(blockId: String) {
        viewModelScope.launchToTheEnd {
            runSuspendCatching { blendRepository.unlinkPlaylistBlock(blendId, blockId) }
                .onSuccess { count ->
                    _messages.tryEmit(UiText.Res(R.string.blend_msg_unlinked, listOf(count)))
                }
        }
    }

    fun setPlaylistTrackHidden(trackRowId: String, hidden: Boolean) {
        viewModelScope.launchToTheEnd {
            runSuspendCatching { blendRepository.setPlaylistTrackHidden(blendId, trackRowId, hidden) }
        }
    }

    fun toggleHiddenTracksVisible(blockId: String) {
        expandedHiddenBlocks.update { current ->
            if (blockId in current) current - blockId else current + blockId
        }
    }

    fun toggleReorderMode() {
        isReorderMode.update { !it }
    }

    fun setReorderMode(enabled: Boolean) {
        isReorderMode.value = enabled
    }

    fun moveBlock(fromIndex: Int, toIndex: Int) {
        val content = uiState.value as? BlendDetailUiState.Content ?: return
        val currentIds = content.detail.blocks.map { it.id }
        val updated = reorderBlockIds(currentIds, fromIndex, toIndex) ?: return
        viewModelScope.launch {
            runSuspendCatching { blendRepository.reorderBlocks(blendId, updated) }
        }
    }

    fun moveBlockByDelta(blockId: String, delta: Int) {
        val content = uiState.value as? BlendDetailUiState.Content ?: return
        val currentIds = content.detail.blocks.map { it.id }
        val fromIndex = currentIds.indexOf(blockId)
        if (fromIndex < 0) return
        val toIndex = (fromIndex + delta).coerceIn(0, currentIds.lastIndex)
        if (toIndex == fromIndex) return
        moveBlock(fromIndex, toIndex)
    }

    suspend fun addTrackBlock(track: Track, profile: Profile): BlendAddResult {
        val result = blendRepository.addTrackBlock(blendId, track, profile)
        emitAddResultMessage(result, isPlaylist = false)
        return result
    }

    suspend fun addPlaylistBlock(playlist: Playlist, profile: Profile): BlendAddResult {
        val result = blendRepository.addPlaylistBlock(blendId, playlist, profile)
        emitAddResultMessage(result, isPlaylist = true)
        return result
    }

    private fun emitAddResultMessage(result: BlendAddResult, isPlaylist: Boolean) {
        val blendTitle = (uiState.value as? BlendDetailUiState.Content)?.detail?.title.orEmpty()
        when (result) {
            is BlendAddResult.Added -> {
                val msg = if (isPlaylist) {
                    UiText.Res(R.string.blend_msg_added_playlist, listOf(result.trackCount))
                } else {
                    UiText.Res(R.string.blend_msg_added_track, listOf(blendTitle))
                }
                _messages.tryEmit(msg)
            }
            is BlendAddResult.UnsupportedProvider -> {
                _messages.tryEmit(UiText.Res(R.string.blend_msg_unsupported_provider))
            }
            is BlendAddResult.Failed -> {
                _messages.tryEmit(UiText.Res(R.string.blend_msg_add_failed))
            }
        }
    }

    class Factory(
        private val blendId: String,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BlendViewModel(
                blendId = blendId,
                blendRepository = container.blendRepository,
                coverResolver = BlendCoverResolver(container.profileManager),
                onPlayBlend = { detail, entries, startIndex, shuffled ->
                    container.playbackManager.playBlend(
                        detail = detail,
                        entries = entries,
                        startIndex = startIndex,
                        shuffled = shuffled,
                    )
                },
            ) as T
    }
}

/**
 * A change the user has confirmed, made to the end: the motion around it (a menu fading, a dialog closing) can leave
 * it to the moment the page goes, and the view model's scope with it.
 */
internal fun CoroutineScope.launchToTheEnd(change: suspend () -> Unit) {
    // Undispatched: begun at once, so a scope that is cancelled in the same breath can't drop it.
    launch(start = CoroutineStart.UNDISPATCHED) { withContext(NonCancellable) { change() } }
}

internal fun trackBlockEntryId(blockId: String): String = "blend:$blockId"

internal fun playlistTrackEntryId(blockId: String, trackRowId: String): String = "blend:$blockId:$trackRowId"

internal fun buildPlayableIndexMap(entries: List<BlendQueueEntry>): Map<String, Int> =
    buildMap(entries.size) {
        entries.forEachIndexed { index, entry ->
            put(entry.entryId, index)
        }
    }

/** The part of a dialog's fade the save doesn't cover. */
private const val DialogFadeMs = 90L

internal fun reorderBlockIds(ids: List<String>, fromIndex: Int, toIndex: Int): List<String>? {
    if (fromIndex !in ids.indices || toIndex !in ids.indices || fromIndex == toIndex) return null
    val mutable = ids.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable
}

internal fun extractBlendHeaderCovers(detail: BlendDetail): List<BlendCoverRef> {
    val refs = mutableListOf<BlendCoverRef>()
    detail.blocks.forEach { block ->
        val cover = when (block.kind) {
            BlendBlockKind.TRACK -> block.coverArt
            BlendBlockKind.PLAYLIST -> block.coverArt
                ?: block.tracks.firstOrNull { !it.isHidden }?.track?.coverArt
        }
        if (cover != null) {
            refs += BlendCoverRef(
                provider = block.provider,
                profileId = block.resolvedProfileId,
                coverRef = cover,
            )
        }
    }
    return refs.distinctBy { it.provider to CoverRef.toStorageKey(it.coverRef) }.take(4)
}
