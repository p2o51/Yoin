@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.ui.blend.BlendCoverCollage
import com.gpo.yoin.ui.blend.BlendCoverResolver
import com.gpo.yoin.ui.blend.BlendDeleteDialog
import com.gpo.yoin.ui.blend.BlendListUiState
import com.gpo.yoin.ui.blend.BlendListViewModel
import com.gpo.yoin.ui.blend.BlendTitleDialog
import com.gpo.yoin.ui.blend.rememberBlendCoverUrl
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.RowEndBadges
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind

/**
 * Library's Blends (YOI-137), there only while Labs' Blend is on: their chip, and what their cells, the 新建 sheet
 * and the long-press menu need. They are listed in the collection itself, as playlists are (YOI-162).
 */
@Immutable
class LibraryBlendSlot(
    val chip: LibraryBlendChip,
    // What Library search found among the Blends (YOI-146); null with no query.
    val found: SearchBlendHits? = null,
    val covers: BlendCoverResolver = BlendCoverResolver.DirectOnly,
    val onOpen: (blendId: String) -> Unit = {},
    val onCreate: (name: String) -> Unit = {},
    val onRename: (BlendSummary) -> Unit = {},
    val onDelete: (BlendSummary) -> Unit = {},
)

/** The slot while [enabled], with the dialogs its menu rows open; null with Labs' Blend off. */
@Composable
internal fun rememberLibraryBlendSlot(
    viewModel: BlendListViewModel?,
    enabled: Boolean,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    onOpen: (String) -> Unit,
    onMessage: (String) -> Unit,
    query: String = "",
): LibraryBlendSlot? {
    if (!enabled || viewModel == null) return null
    // Library search looks in the Blends' names too (YOI-146).
    val blendState by viewModel.uiState.collectAsState()
    val blends = (blendState as? BlendListUiState.Ready)?.blends.orEmpty()
    val foundRows = remember(query, blends) { blendSearch(query, blends) }
    val currentOpen by rememberUpdatedState(onOpen)
    val found = remember(query, foundRows, viewModel) {
        foundRows?.let { rows -> SearchBlendHits(query, rows, viewModel.coverResolver) { id -> currentOpen(id) } }
    }
    val context = LocalContext.current
    val currentMessage by rememberUpdatedState(onMessage)
    LaunchedEffect(viewModel, context) {
        viewModel.messages.collect { message -> currentMessage(message.asString(context)) }
    }
    var renaming by remember { mutableStateOf<BlendSummary?>(null) }
    var deleting by remember { mutableStateOf<BlendSummary?>(null) }
    renaming?.let { target ->
        BlendTitleDialog(
            title = stringResource(R.string.blend_rename_title),
            confirmLabel = stringResource(R.string.blend_rename_confirm),
            initialValue = target.title,
            onConfirm = { title ->
                renaming = null
                viewModel.renameBlend(target.id, title)
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { target ->
        BlendDeleteDialog(
            blendTitle = target.title,
            onConfirm = {
                deleting = null
                viewModel.deleteBlend(target.id, target.title)
            },
            onDismiss = { deleting = null },
        )
    }
    return LibraryBlendSlot(
        chip = LibraryBlendChip(selected = selected, onSelectedChange = onSelectedChange),
        found = found,
        covers = viewModel.coverResolver,
        onOpen = { id -> currentOpen(id) },
        onCreate = { name -> viewModel.createBlend(name, onCreated = { id -> currentOpen(id) }) },
        onRename = { renaming = it },
        onDelete = { deleting = it },
    )
}

/**
 * A Blend, as a playlist's cell ([LibraryCell.PlaylistCell]) down to the shape behind its cover: its covers'
 * collage in place of the one cover, 拼配 where an album says EP, and how many songs it holds under its name.
 */
@Composable
internal fun BlendCell(
    blend: BlendSummary,
    pinned: Boolean,
    inAll: Boolean,
    covers: BlendCoverResolver,
    requestSizePx: Int,
    extractColors: Boolean,
    progress: () -> Float,
    list: Boolean,
    metrics: LibraryMorphMetrics,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val kind = stringResource(R.string.blend_tab)
    val count = MetaGroup.Stat(
        blend.trackCount.toString(),
        pluralStringResource(R.plurals.library_playlist_track_unit, blend.trackCount),
    )
    val countLine: @Composable (withKind: Boolean) -> Unit = { withKind ->
        LibraryPinnedLine(pinned) {
            MetaLine(
                groups = if (withKind) listOf(MetaGroup.Plain(kind), count) else listOf(count),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.seamFade(),
            )
        }
    }
    // Four covers share the space of one: each is read at half its size.
    val coverPx = CoverSizes.bucketUp(if (blend.coverRefs.size >= 4) requestSizePx / 2 else requestSizePx)
    val first = blend.coverRefs.firstOrNull()
    LibraryMorphCell(
        progress = progress,
        list = list,
        metrics = metrics,
        interactionSource = interactionSource,
        onClick = onClick,
        onLongClick = onLongClick,
        artwork = {
            WidgetBackdropArtwork(
                // The first cover's colours, behind them all.
                model = rememberBlendCoverUrl(covers, first?.profileId, first?.coverRef, coverPx),
                kind = WidgetShapeKind.Playlist,
                contentDescription = blend.title,
                extractBackdropColors = extractColors,
                interactionSource = interactionSource,
                kindTag = kind,
                pressMorph = false,
                bandAlpha = { 1f - progress().coerceIn(0f, 1f) },
                letterName = blend.title.takeIf { first == null },
                cover = { coverModifier ->
                    BlendCoverCollage(
                        coverRefs = blend.coverRefs,
                        resolver = covers,
                        size = Dp.Unspecified,
                        modifier = coverModifier,
                        requestSizePx = coverPx,
                        decodeSizePx = coverPx,
                        title = blend.title,
                    )
                },
            )
        },
        title = title,
        gridSubtitle = { countLine(false) },
        // All's line names the kind, as an album's does.
        listSubtitle = { countLine(inAll) },
        trailing = if (inAll) null else ({ RowEndBadges(version = null, explicit = false, kind = kind) }),
        modifier = modifier,
    )
}
