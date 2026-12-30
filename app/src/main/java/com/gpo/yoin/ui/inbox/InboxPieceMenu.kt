@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.library.EntityMenuColumn
import com.gpo.yoin.ui.library.EntityRow
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import kotlinx.coroutines.launch

/**
 * A held piece's sheet, as an album's in Library is: the piece, then what its pulls do (加入资料库 or 核对歌曲, 归档) and
 * 删除. Each acts once the sheet is away, so the piece is seen to go.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxPieceMenu(
    row: InboxRowUi,
    onAdd: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    YoinModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        InboxPieceMenuBody(
            row = row,
            onAdd = onAdd,
            onArchive = onArchive,
            onDelete = onDelete,
            onRowClick = { item ->
                haptics.performContextClick()
                scope.launch { sheetState.hidePaced() }.invokeOnCompletion {
                    if (!sheetState.isVisible) {
                        onDismissRequest()
                        item.onClick()
                    }
                }
            },
            modifier = Modifier.padding(bottom = 16.dp + navBottom),
        )
    }
}

/** The sheet's content, on its own so renders can draw it in place. */
@Composable
internal fun InboxPieceMenuBody(
    row: InboxRowUi,
    onAdd: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onRowClick: (EntityRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reviews = row.playlistAdd == InboxPlaylistAdd.Review
    val rows = listOfNotNull(
        EntityRow(
            label = stringResource(if (reviews) R.string.inbox_playlist_check else R.string.inbox_add_to_library),
            icon = if (reviews) YoinSymbols.Playlist else YoinSymbols.LibraryAdd,
            onClick = onAdd,
        ).takeIf { row.addable },
        EntityRow(stringResource(R.string.inbox_archive), YoinSymbols.Folder, onClick = onArchive),
        EntityRow(stringResource(R.string.np_note_delete), YoinSymbols.Delete, onClick = onDelete),
    )
    EntityMenuColumn(
        title = rowTitle(row),
        subtitle = if (row.pending) stringResource(R.string.share_inbox_match_later) else row.artist,
        groups = listOf(rows),
        onRowClick = onRowClick,
        modifier = modifier,
    ) {
        val shape = if (row.kind == InboxKind.Artist) CircleShape else YoinArtworkShapes.Thumb
        val image = row.image
        if (image != null) {
            PrintPicture(image.filePath, InboxCoverPx, Modifier.size(56.dp).clip(shape))
        } else {
            ExpressiveMediaArtwork(
                model = row.coverUrl,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                shape = shape,
                fallbackIcon = row.kind.fallbackIcon(),
                tonalElevation = 0.dp,
                requestSizePx = InboxCoverPx,
                fallbackName = row.title.takeIf { row.kind == InboxKind.Playlist },
            )
        }
    }
}
