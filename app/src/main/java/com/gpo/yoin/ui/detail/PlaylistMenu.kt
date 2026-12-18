package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.PlayMenuItem

/**
 * A playlist page's dialogs, opened from its ▾ menu (owner 2026-12-07, YOI-54: the page's own
 * actions live in the Play split's menu; the header has no ⋮). Hoisted so the shell's detail
 * column — whose bar is the shell's one bar, not the page's — opens the same dialogs from its menu.
 */
@Stable
class PlaylistPageMenuState {
    var renaming by mutableStateOf(false)
    var confirmingDelete by mutableStateOf(false)
}

@Composable
fun rememberPlaylistPageMenuState(): PlaylistPageMenuState = remember { PlaylistPageMenuState() }

/**
 * A playlist's rows in the ▾ menu, after Shuffle play, in the Play menu's own look: Download
 * ([offline] non-null), Cloud backup ([onBackUp] non-null; waits while [backingUp]), and Rename
 * and Delete where the account can edit the playlist ([canWrite]; Spotify followed-but-not-owned
 * playlists leave them out rather than show them disabled). Delete still asks first.
 */
@Composable
internal fun ColumnScope.PlaylistMenuRows(
    canWrite: Boolean,
    offline: OfflineToggle?,
    onBackUp: (() -> Unit)?,
    backingUp: Boolean,
    state: PlaylistPageMenuState,
    dismissMenu: () -> Unit,
    onAddToBlend: (() -> Unit)? = null,
) {
    onAddToBlend?.let { addToBlend ->
        PlayMenuItem(
            text = stringResource(R.string.blend_menu_add),
            icon = YoinSymbols.Waves,
            dismissMenu = dismissMenu,
            onClick = addToBlend,
        )
    }
    offline?.let { PlayMenuItem(it.label, it.icon, dismissMenu, it.onClick) }
    onBackUp?.let { backUp ->
        PlayMenuItem(
            text = stringResource(R.string.detail_playlist_backup_menu),
            icon = YoinSymbols.Cloud,
            dismissMenu = dismissMenu,
            enabled = !backingUp,
            onClick = backUp,
        )
    }
    if (canWrite) {
        PlayMenuItem(stringResource(R.string.detail_playlist_rename), YoinSymbols.Edit, dismissMenu) {
            state.renaming = true
        }
        PlayMenuItem(stringResource(R.string.detail_playlist_delete_menu), YoinSymbols.Delete, dismissMenu) {
            state.confirmingDelete = true
        }
    }
}
