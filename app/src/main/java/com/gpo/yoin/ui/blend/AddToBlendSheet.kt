@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendAddResult
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.SHORT_WAIT_MS
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Contextual "Add to Blend" chooser sheet opened from a track menu or playlist menu when
 * Labs Blend is enabled on a supported account (Apple Music / Navidrome).
 */
@Composable
internal fun AddToBlendSheet(
    target: AddToBlendTarget,
    container: AppContainer,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // The sheet waits for the list (a frame or two): it opens at its own height, never on "no Blends" first.
    val stored by remember(container) { container.blendRepository.observeBlends() }
        .collectAsState(initial = null)
    val loaded = stored ?: return
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coverResolver = remember(container) { BlendCoverResolver(container.profileManager) }
    var showCreateDialog by remember { mutableStateOf(false) }
    // Both hold until the sheet is gone, so it goes down as it was: the spinner on its row, and the rows in the
    // order they had (the Blend just added to is now the newest).
    var workingBlendId by remember(target) { mutableStateOf<String?>(null) }
    // The row's spinner: only for an add that takes a while.
    var spinningBlendId by remember(target) { mutableStateOf<String?>(null) }
    var heldOrder by remember(target) { mutableStateOf<List<String>?>(null) }
    // One made just now isn't in the held order: it stays first, as the newest.
    val blends = heldOrder?.let { held -> loaded.sortedBy { held.indexOf(it.id) } } ?: loaded

    fun addTo(blendId: String, blendTitle: String) {
        if (workingBlendId != null) return
        val profileId = target.profileId ?: container.profileManager.activeProfileId.value
        if (profileId == null) {
            onMessage(resources.getString(R.string.blend_msg_add_failed))
            onDismiss()
            return
        }
        workingBlendId = blendId
        heldOrder = stored?.map { it.id }
        scope.launch {
            val spinner = launch {
                delay(SHORT_WAIT_MS)
                spinningBlendId = blendId
            }
            val result = runSuspendCatching {
                when (target) {
                    is AddToBlendTarget.TrackTarget ->
                        container.blendRepository.addTrackBlock(blendId, target.track, profileId)
                    is AddToBlendTarget.PlaylistTarget ->
                        container.blendRepository.addPlaylistBlock(blendId, target.playlist, profileId)
                }
            }.getOrNull()
            spinner.cancel()
            when (result) {
                is BlendAddResult.Added -> {
                    val msg = when (target) {
                        is AddToBlendTarget.TrackTarget ->
                            resources.getString(R.string.blend_msg_added_track, blendTitle)
                        is AddToBlendTarget.PlaylistTarget ->
                            resources.getString(R.string.blend_msg_added_playlist, result.trackCount)
                    }
                    onMessage(msg)
                    onDismiss()
                }
                is BlendAddResult.UnsupportedProvider -> {
                    onMessage(resources.getString(R.string.blend_msg_unsupported_provider))
                    onDismiss()
                }
                else -> {
                    workingBlendId = null
                    spinningBlendId = null
                    heldOrder = null
                    onMessage(resources.getString(R.string.blend_msg_add_failed))
                }
            }
        }
    }

    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.blend_chooser_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                YoinFilledTonalButton(
                    onClick = {
                        haptics.performContextClick()
                        showCreateDialog = true
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        imageVector = YoinSymbols.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.blend_chooser_new))
                }
            }

            AddToBlendList(
                blends = blends,
                workingBlendId = spinningBlendId,
                coverResolver = coverResolver,
                onPick = { summary ->
                    haptics.performContextClick()
                    addTo(summary.id, summary.title)
                },
            )
        }
    }

    if (showCreateDialog) {
        BlendTitleDialog(
            title = stringResource(R.string.blend_create_title),
            confirmLabel = stringResource(R.string.blend_create_confirm),
            onConfirm = { title ->
                showCreateDialog = false
                scope.launch {
                    val created = runSuspendCatching { container.blendRepository.createBlend(title) }.getOrNull()
                    if (created != null) {
                        addTo(created.id, created.title)
                    } else {
                        onMessage(resources.getString(R.string.blend_msg_add_failed))
                    }
                }
            },
            onDismiss = { showCreateDialog = false },
        )
    }
}

/** The Blends to pick from, or the line saying there are none yet. */
@Composable
internal fun AddToBlendList(
    blends: List<BlendSummary>,
    workingBlendId: String?,
    coverResolver: BlendCoverResolver,
    onPick: (BlendSummary) -> Unit,
) {
    val reduced = blendMotionReduced()
    AnimatedContent(
        targetState = blends,
        contentKey = { it.isEmpty() },
        transitionSpec = { blendSwap() },
        label = "addToBlendList",
        // A Blend made here: the sheet grows with its row.
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(if (reduced) snap() else YoinMotion.spatialSpring(IntSize.VisibilityThreshold)),
    ) { shown ->
        if (shown.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.blend_chooser_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(items = shown, key = { it.id }) { summary ->
                    AddToBlendRow(
                        summary = summary,
                        coverResolver = coverResolver,
                        working = workingBlendId == summary.id,
                        onClick = { onPick(summary) },
                        modifier = blendItemMotion(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AddToBlendRow(
    summary: BlendSummary,
    coverResolver: BlendCoverResolver,
    working: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.Card)
            .clickable(enabled = !working, onClick = onClick)
            .handPointer(enabled = !working),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlendCoverCollage(
                coverRefs = summary.coverRefs,
                resolver = coverResolver,
                size = 44.dp,
                title = summary.title,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = summary.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pluralStringResource(R.plurals.blend_track_count, summary.trackCount, summary.trackCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedContent(
                targetState = working,
                transitionSpec = { blendSwap() },
                contentAlignment = Alignment.CenterEnd,
                label = "addToBlendAction",
            ) { busy ->
                // The plus's box for both, so the row's text keeps its room.
                Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.CenterEnd) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = YoinSymbols.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
