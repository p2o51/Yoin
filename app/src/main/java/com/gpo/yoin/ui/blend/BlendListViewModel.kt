package com.gpo.yoin.ui.blend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.library.LibraryPinKey
import com.gpo.yoin.ui.library.LibraryPinStore
import com.gpo.yoin.ui.library.LibraryPins
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface BlendListUiState {
    data object Loading : BlendListUiState

    /** [blends] in their own order; the page lists the pinned ones first ([pinnedFirst]). */
    data class Ready(val blends: List<BlendSummary>, val pins: LibraryPins = LibraryPins.None) : BlendListUiState {
        val pinnedFirst: List<BlendSummary> get() = pins.first(blends) { LibraryPinKey.blend(it.id) }
    }
}

class BlendListViewModel(
    private val blendRepository: BlendRepository,
    val coverResolver: BlendCoverResolver,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pinStore: LibraryPinStore = LibraryPinStore.InMemory(),
) : ViewModel() {

    val uiState: StateFlow<BlendListUiState> = combine(
        blendRepository.observeBlends(),
        // A Blend's pin is every account's, so none is named.
        pinStore.observe(profileId = null),
    ) { blends, pins -> BlendListUiState.Ready(blends, pins) as BlendListUiState }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BlendListUiState.Loading,
        )

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    fun nowMs(): Long = clock()

    fun createBlend(title: String, onCreated: ((String) -> Unit)? = null) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runSuspendCatching { blendRepository.createBlend(trimmed) }
                .onSuccess { entity ->
                    _messages.tryEmit(UiText.Res(R.string.blend_msg_created, listOf(entity.title)))
                    onCreated?.invoke(entity.id)
                }
        }
    }

    fun setPinned(blendId: String, pinned: Boolean) =
        pinStore.setPinned(profileId = null, key = LibraryPinKey.blend(blendId), pinned = pinned)

    fun renameBlend(blendId: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runSuspendCatching { blendRepository.renameBlend(blendId, trimmed) }
                .onSuccess {
                    _messages.tryEmit(UiText.Res(R.string.blend_msg_renamed, listOf(trimmed)))
                }
        }
    }

    fun deleteBlend(blendId: String, title: String) {
        viewModelScope.launch {
            runSuspendCatching { blendRepository.deleteBlend(blendId) }
                .onSuccess {
                    _messages.tryEmit(UiText.Res(R.string.blend_msg_deleted, listOf(title)))
                }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BlendListViewModel(
                blendRepository = container.blendRepository,
                coverResolver = BlendCoverResolver(container.profileManager),
                pinStore = container.libraryPinStore,
            ) as T
    }
}
