@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.newname.NewNameKind
import com.gpo.yoin.ui.newname.NewNameSheet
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
    var naming by rememberSaveable { mutableStateOf(false) }
    val newBlendFocus = remember { FocusRequester() }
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
        // The playlist one's surface and, from Medium up, its column.
        sheetMaxWidth = if (LocalYoinWindowInfo.current.isWidthAtLeastMedium) 560.dp else BottomSheetDefaults.SheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        AddToBlendContent(
            blends = blends,
            workingBlendId = spinningBlendId,
            coverResolver = coverResolver,
            newBlendFocus = newBlendFocus,
            onNewBlend = { naming = true },
            onPick = { summary ->
                haptics.performContextClick()
                addTo(summary.id, summary.title)
            },
        )
    }

    if (naming) {
        // Named as Library's 新建 names one.
        NewNameSheet(
            kind = NewNameKind.Blend,
            returnFocus = newBlendFocus,
            onDismiss = { naming = false },
            onCreate = { title ->
                naming = false
                scope.launch {
                    val created = runSuspendCatching { container.blendRepository.createBlend(title) }.getOrNull()
                    if (created != null) {
                        addTo(created.id, created.title)
                    } else {
                        onMessage(resources.getString(R.string.blend_msg_add_failed))
                    }
                }
            },
        )
    }
}

/** What the sheet holds: its title with New Blend at the end, as 加入播放列表's, and the Blends. */
@Composable
internal fun AddToBlendContent(
    blends: List<BlendSummary>,
    workingBlendId: String?,
    coverResolver: BlendCoverResolver,
    onNewBlend: () -> Unit,
    onPick: (BlendSummary) -> Unit,
    newBlendFocus: FocusRequester = remember { FocusRequester() },
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp + navBottom)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlendSheetTitle(stringResource(R.string.blend_chooser_title), Modifier.weight(1f))
            TextButton(onClick = onNewBlend, modifier = Modifier.focusRequester(newBlendFocus).handPointer()) {
                Icon(YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.blend_chooser_new), style = MaterialTheme.typography.titleSmall)
            }
        }
        AddToBlendList(
            blends = blends,
            workingBlendId = workingBlendId,
            coverResolver = coverResolver,
            onPick = onPick,
        )
    }
}

/** A sheet's title, as 加入播放列表's. */
@Composable
internal fun BlendSheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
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
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.blend_chooser_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 432.dp)
                    .sheetScrollEdge(listState),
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .handPointer(enabled = !working)
            .clickable(enabled = !working, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BlendCoverCollage(
            coverRefs = summary.coverRefs,
            resolver = coverResolver,
            size = 56.dp,
            title = summary.title,
        )
        Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                text = summary.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pluralStringResource(R.plurals.blend_track_count, summary.trackCount, summary.trackCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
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
