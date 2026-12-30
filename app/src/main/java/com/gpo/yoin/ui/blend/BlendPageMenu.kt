@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.PlayMenuItem

/** What a Blend page's ▾ rows open, hoisted as a playlist page's is (PlaylistPageMenuState): the shell's bar carries them too. */
@Stable
internal class BlendPageMenuState {
    var adding by mutableStateOf(false)
    var renaming by mutableStateOf(false)
    var confirmingDelete by mutableStateOf(false)
}

@Composable
internal fun rememberBlendPageMenuState(): BlendPageMenuState = remember { BlendPageMenuState() }

/**
 * A Blend's rows in the ▾ menu, after Shuffle play. A row with nothing to do is left out: reordering needs two
 * blocks, refreshing a linked playlist (it waits while one is under way).
 */
@Composable
internal fun ColumnScope.BlendMenuRows(
    content: BlendDetailUiState.Content?,
    state: BlendPageMenuState,
    onToggleReorderMode: () -> Unit,
    onRefresh: () -> Unit,
    dismissMenu: () -> Unit,
) {
    if (content == null) return
    val blocks = content.detail.blocks
    if (blocks.size > 1) {
        PlayMenuItem(
            text = stringResource(if (content.isReorderMode) R.string.blend_detail_reorder_done else R.string.blend_detail_reorder),
            icon = if (content.isReorderMode) YoinSymbols.Check else YoinSymbols.DragHandle,
            dismissMenu = dismissMenu,
            onClick = onToggleReorderMode,
        )
    }
    if (blocks.any { it.kind == BlendBlockKind.PLAYLIST }) {
        PlayMenuItem(
            text = stringResource(R.string.blend_menu_refresh),
            icon = YoinSymbols.Refresh,
            dismissMenu = dismissMenu,
            enabled = !content.isRefreshing,
            onClick = onRefresh,
        )
    }
    PlayMenuItem(stringResource(R.string.blend_menu_rename), YoinSymbols.Edit, dismissMenu) { state.renaming = true }
    PlayMenuItem(stringResource(R.string.blend_menu_delete), YoinSymbols.Delete, dismissMenu) { state.confirmingDelete = true }
}
