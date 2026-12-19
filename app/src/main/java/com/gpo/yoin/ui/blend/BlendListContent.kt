@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.ui.platform.LocalFocusManager
import com.gpo.yoin.ui.newname.NewNameCover
import com.gpo.yoin.ui.newname.NewNameDraftEffects
import com.gpo.yoin.ui.newname.NewNameDraftState
import com.gpo.yoin.ui.newname.NewNameDraftTitle
import com.gpo.yoin.ui.newname.NewNameEntry
import com.gpo.yoin.ui.newname.NewNameKind
import com.gpo.yoin.ui.newname.NewNameVariant
import com.gpo.yoin.ui.newname.newNameDraftBounds
import com.gpo.yoin.ui.newname.newNameTapAway
import com.gpo.yoin.ui.newname.rememberNewNameDraftState
import com.gpo.yoin.ui.newname.rememberNewNameVariant
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding
import com.gpo.yoin.ui.theme.YoinContainerShapes

@Composable
internal fun BlendListPane(
    viewModel: BlendListViewModel,
    onBlendClick: (String) -> Unit,
    onMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(viewModel, context) {
        viewModel.messages.collect { message -> onMessage(message.asString(context)) }
    }
    BlendListContent(
        state = state,
        coverResolver = viewModel.coverResolver,
        nowMs = viewModel.nowMs(),
        onBlendClick = onBlendClick,
        onCreateBlend = { title -> viewModel.createBlend(title, onCreated = onBlendClick) },
        onRenameBlend = viewModel::renameBlend,
        onDeleteBlend = viewModel::deleteBlend,
        modifier = modifier,
    )
}

@Composable
internal fun BlendListContent(
    state: BlendListUiState,
    coverResolver: BlendCoverResolver,
    nowMs: Long,
    onBlendClick: (String) -> Unit,
    onCreateBlend: (String) -> Unit,
    onRenameBlend: (blendId: String, title: String) -> Unit,
    onDeleteBlend: (blendId: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    // YOI-146 prototypes (a debug build's Labs switch; release = the dialog): how New Blend is named.
    val newNameVariant = rememberNewNameVariant()
    val draft = rememberNewNameDraftState()
    val startCreate: () -> Unit = {
        if (newNameVariant == NewNameVariant.InPlace) {
            draft.start()
        } else {
            showCreateDialog = true
        }
    }
    NewNameDraftEffects(state = draft, listKey = (state as? BlendListUiState.Ready)?.blends)
    var renameTarget by remember { mutableStateOf<BlendSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<BlendSummary?>(null) }

    when (state) {
        BlendListUiState.Loading -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                YoinLoadingIndicator()
            }
        }

        is BlendListUiState.Ready -> {
            if (state.blends.isEmpty() && !draft.shown) {
                BlendListEmptyState(
                    onCreateClick = startCreate,
                    modifier = modifier,
                )
            } else {
                BlendListBody(
                    blends = state.blends,
                    coverResolver = coverResolver,
                    nowMs = nowMs,
                    onBlendClick = onBlendClick,
                    onCreateClick = startCreate,
                    draft = draft,
                    onCreateDraft = onCreateBlend,
                    onRenameRequest = { renameTarget = it },
                    onDeleteRequest = { deleteTarget = it },
                    modifier = modifier,
                )
            }
        }
    }

    NewNameEntry(
        kind = NewNameKind.Blend,
        variant = newNameVariant,
        open = showCreateDialog,
        onDismiss = { showCreateDialog = false },
        onCreate = { title ->
            showCreateDialog = false
            onCreateBlend(title)
        },
    ) {
        BlendTitleDialog(
            title = stringResource(R.string.blend_create_title),
            confirmLabel = stringResource(R.string.blend_create_confirm),
            onConfirm = { title ->
                showCreateDialog = false
                onCreateBlend(title)
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    renameTarget?.let { target ->
        BlendTitleDialog(
            title = stringResource(R.string.blend_rename_title),
            confirmLabel = stringResource(R.string.blend_rename_confirm),
            initialValue = target.title,
            onConfirm = { newTitle ->
                renameTarget = null
                onRenameBlend(target.id, newTitle)
            },
            onDismiss = { renameTarget = null },
        )
    }

    deleteTarget?.let { target ->
        BlendDeleteDialog(
            blendTitle = target.title,
            onConfirm = {
                deleteTarget = null
                onDeleteBlend(target.id, target.title)
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun BlendListEmptyState(
    onCreateClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = floatingBottomGroupContentPadding()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YoinSymbols.Waves,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(32.dp),
                )
            }
            Text(
                text = stringResource(R.string.blend_empty_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.blend_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            YoinButton(
                onClick = {
                    haptics.performContextClick()
                    onCreateClick()
                },
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    imageVector = YoinSymbols.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.blend_empty_cta))
            }
        }
    }
}

@Composable
private fun BlendListBody(
    blends: List<BlendSummary>,
    coverResolver: BlendCoverResolver,
    nowMs: Long,
    onBlendClick: (String) -> Unit,
    onCreateClick: () -> Unit,
    onRenameRequest: (BlendSummary) -> Unit,
    onDeleteRequest: (BlendSummary) -> Unit,
    modifier: Modifier = Modifier,
    draft: NewNameDraftState? = null,
    onCreateDraft: (String) -> Unit = {},
) {
    val listState = rememberLazyListState()
    val haptics = rememberYoinHaptics()
    val bottomPadding = floatingBottomGroupContentPadding()
    val focusManager = LocalFocusManager.current
    LaunchedEffect(draft?.drafting) {
        if (draft?.drafting == true) listState.animateScrollToItem(0)
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxSize()
            .seamDissolveViewport(top = SeamTop.Chrome) { listState.seamScrolledPx() }
            .then(if (draft != null) Modifier.newNameTapAway(draft, onTapAway = focusManager::clearFocus) else Modifier),
    ) {
        item(key = "blend-list-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .seamFade(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = pluralStringResource(R.plurals.blend_block_count, blends.size, blends.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                YoinFilledTonalButton(
                    onClick = {
                        haptics.performContextClick()
                        onCreateClick()
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        imageVector = YoinSymbols.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.blend_new_button))
                }
            }
        }

        if (draft?.shown == true) {
            item(key = "blend-new-draft") {
                BlendDraftCard(
                    state = draft,
                    onCreate = { title ->
                        haptics.performConfirm()
                        onCreateDraft(title)
                    },
                    modifier = Modifier.animateItem().seamDissolve(),
                )
            }
        }

        items(items = blends, key = { it.id }) { summary ->
            BlendSummaryCard(
                summary = summary,
                coverResolver = coverResolver,
                nowMs = nowMs,
                onClick = {
                    haptics.performTick()
                    onBlendClick(summary.id)
                },
                onRename = { onRenameRequest(summary) },
                onDelete = { onDeleteRequest(summary) },
                modifier = Modifier.seamDissolve(),
            )
        }
    }
}

/**
 * YOI-146 B: the new Blend on a card of its own at the top of the list, as its summary card will look: the cover
 * its name makes and the name typed where the title sits. Done or a tap elsewhere creates it (and opens it, as
 * creating always has), back or an empty name takes it away.
 */
@Composable
private fun BlendDraftCard(
    state: NewNameDraftState,
    onCreate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth().newNameDraftBounds(state),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NewNameCover(
                name = state.pendingName ?: state.name,
                kind = NewNameKind.Blend,
                modifier = Modifier.size(64.dp),
            )
            Spacer(modifier = Modifier.width(14.dp))
            NewNameDraftTitle(
                state = state,
                kind = NewNameKind.Blend,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                onCreate = onCreate,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlendSummaryCard(
    summary: BlendSummary,
    coverResolver: BlendCoverResolver,
    nowMs: Long,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val haptics = rememberYoinHaptics()
    var menuExpanded by remember { mutableStateOf(false) }

    val trackCountText = pluralStringResource(R.plurals.blend_track_count, summary.trackCount, summary.trackCount)
    val blockCountText = pluralStringResource(R.plurals.blend_block_count, summary.blockCount, summary.blockCount)
    val refreshedText = remember(summary.lastRefreshedAt, nowMs, resources) {
        formatBlendRefreshedLabel(summary.lastRefreshedAt, nowMs, resources)
    }
    val metaGroups = remember(trackCountText, blockCountText, refreshedText) {
        buildList {
            add(MetaGroup.Plain(trackCountText))
            if (summary.blockCount > 0) add(MetaGroup.Plain(blockCountText, muted = true))
            refreshedText?.let { add(MetaGroup.Plain(it, muted = true)) }
        }
    }

    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.Card)
            .clickable(onClick = onClick)
            .handPointer(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlendCoverCollage(
                coverRefs = summary.coverRefs,
                resolver = coverResolver,
                size = 64.dp,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = summary.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MetaLine(
                    groups = metaGroups,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (summary.providers.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        summary.providers.forEach { provider ->
                            BlendSourceBadge(provider = provider)
                        }
                    }
                }
            }
            Box {
                IconButton(
                    onClick = {
                        haptics.performTick()
                        menuExpanded = true
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        imageVector = YoinSymbols.MoreVertical,
                        contentDescription = stringResource(R.string.blend_menu_more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.blend_menu_rename)) },
                        leadingIcon = { Icon(YoinSymbols.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.blend_menu_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                YoinSymbols.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
