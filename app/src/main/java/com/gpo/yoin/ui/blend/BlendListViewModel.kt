package com.gpo.yoin.ui.blend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface BlendListUiState {
    data object Loading : BlendListUiState

    data class Ready(val blends: List<BlendSummary>) : BlendListUiState
}

class BlendListViewModel(
    private val blendRepository: BlendRepository,
    val coverResolver: BlendCoverResolver,
) : ViewModel() {

    val uiState: StateFlow<BlendListUiState> = blendRepository.observeBlends()
        .map { BlendListUiState.Ready(it) as BlendListUiState }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BlendListUiState.Loading,
        )

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    fun createBlend(title: String, onCreated: ((String) -> Unit)? = null) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val created = if (onCreated == null) {
                runSuspendCatching { blendRepository.createBlend(trimmed) }
            } else {
                // Its page slides over Library: the list, and the message, wait until that is in.
                blendRepository.keepingListStill {
                    runSuspendCatching { blendRepository.createBlend(trimmed) }.onSuccess { entity ->
                        onCreated(entity.id)
                        delay(PageInMs)
                    }
                }
            }
            created.onSuccess { entity ->
                _messages.tryEmit(UiText.Res(R.string.blend_msg_created, listOf(entity.title)))
            }
        }
    }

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

    /** From the confirm dialog: the Blend goes once that has faded, so the cells closing up don't pass under it. */
    fun deleteBlend(blendId: String, title: String) {
        viewModelScope.launchToTheEnd {
            delay(DialogFadeMs)
            runSuspendCatching { blendRepository.deleteBlend(blendId) }
                .onSuccess {
                    _messages.tryEmit(UiText.Res(R.string.blend_msg_deleted, listOf(title)))
                }
        }
    }

    private companion object {
        /** The system's fade of a dialog's window, and a frame. */
        const val DialogFadeMs = 170L

        /** A page sliding in, all of it. */
        const val PageInMs = 600L
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BlendListViewModel(
                blendRepository = container.blendRepository,
                coverResolver = BlendCoverResolver(container.profileManager),
            ) as T
    }
}
