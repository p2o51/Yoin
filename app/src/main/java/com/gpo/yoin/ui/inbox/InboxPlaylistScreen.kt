@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.moving
import com.gpo.yoin.ui.component.pressSqueeze
import com.gpo.yoin.ui.component.rememberListStateFor
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.withoutShortWaits
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.openin.serviceNameRes
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.settings.SettingsHeadline
import com.gpo.yoin.ui.settings.SettingsPageBackground
import com.gpo.yoin.ui.settings.handoffProgress
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/** Shared NetEase / QQ Music playlist page opened from the Inbox (auto-matched per account). */
@Composable
internal fun InboxPlaylistRoute(
    viewModel: InboxPlaylistViewModel,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val replaceSearch by viewModel.replaceSearch.collectAsState()
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    InboxPlaylistScreen(
        state = state,
        onBackClick = onBackClick,
        onSelectAccount = viewModel::selectAccount,
        onPlayAll = { viewModel.play(startTrackId = null) },
        onPlayTrack = { trackId -> viewModel.play(startTrackId = trackId) },
        onSavePlaylist = viewModel::saveAsPlaylist,
        onPlayOriginal = viewModel::playOriginal,
        onContinueMatching = viewModel::continueMatching,
        onReplaceMissing = viewModel::openReplaceSearch,
        onRemoveMissing = viewModel::removeUnmatched,
        modifier = modifier,
    )
    // A picked song closes it from the view model: it still slides down, with the results it was picked from.
    SheetPresence(replaceSearch) { search ->
        InboxPlaylistReplaceSheet(
            search = search,
            onQueryChange = viewModel::updateReplaceQuery,
            onPick = viewModel::pickReplacement,
            onDismiss = viewModel::closeReplaceSearch,
        )
    }
}

@Composable
internal fun InboxPlaylistScreen(
    state: InboxPlaylistPageState,
    onBackClick: () -> Unit,
    onSelectAccount: (String) -> Unit,
    onPlayAll: () -> Unit,
    onPlayTrack: (MediaId) -> Unit,
    onSavePlaylist: () -> Unit,
    onContinueMatching: () -> Unit,
    onReplaceMissing: (InboxPlaylistUnmatchedRow) -> Unit,
    onRemoveMissing: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onPlayOriginal: (index: Int) -> Unit = {},
) {
    val content = state as? InboxPlaylistPageState.Content
    val title = content?.entry?.title ?: stringResource(R.string.inbox_tab)
    val viewportTop = remember { mutableFloatStateOf(0f) }
    val headlineTop = remember { mutableFloatStateOf(Float.NaN) }
    val headlineHeight = remember { mutableFloatStateOf(1f) }
    val listState = rememberLazyListState()
    val haptics = rememberYoinHaptics()

    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        SettingsPageBackground(modifier = modifier) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.graphicsLayer {
                                    alpha = handoffProgress(viewportTop, headlineTop, headlineHeight)
                                    translationY = (1f - alpha) * size.height * 0.5f
                                },
                            )
                        },
                        navigationIcon = { SettingsBackButton(onClick = onBackClick) },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                },
            ) { innerPadding ->
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                when (state) {
                    InboxPlaylistPageState.Loading -> Box(
                        Modifier.fillMaxSize().padding(innerPadding),
                        contentAlignment = Alignment.Center,
                    ) { YoinLoadingIndicator() }

                    InboxPlaylistPageState.Missing -> Box(
                        Modifier.fillMaxSize().padding(innerPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.inbox_playlist_unreadable),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                    }

                    is InboxPlaylistPageState.Content -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = navBottom + 24.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .onGloballyPositioned { viewportTop.floatValue = it.positionInWindow().y }
                                .seamDissolveViewport(top = SeamTop.Chrome) { listState.seamScrolledPx() },
                        ) {
                            item(key = "header") {
                                Column {
                                    SettingsHeadline(
                                        title = state.entry.title,
                                        titleModifier = Modifier.onGloballyPositioned {
                                            headlineTop.floatValue = it.positionInWindow().y
                                            headlineHeight.floatValue = it.size.height.toFloat().coerceAtLeast(1f)
                                        },
                                    )
                                        val sourceLabel = state.playlist.service?.let { stringResource(serviceNameRes(it)) }
                                        val metaLine = listOfNotNull(
                                            sourceLabel,
                                            state.playlist.owner?.takeIf(String::isNotBlank),
                                        ).joinToString(" · ")
                                        if (metaLine.isNotEmpty()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.seamFade(),
                                            )
                                        }
                                        Spacer(Modifier.height(14.dp))
                                        if (state.accounts.size > 1) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                state.accounts.forEach { tab ->
                                                    // No hover shadow (M3's is 1dp): a press squeezes instead.
                                                    val chipInteraction = remember { MutableInteractionSource() }
                                                    FilterChip(
                                                        selected = tab.profileId == state.selectedAccount?.profileId,
                                                        onClick = { onSelectAccount(tab.profileId) },
                                                        label = {
                                                            Text(
                                                                tab.name,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.seamFade(),
                                                            )
                                                        },
                                                        modifier = Modifier.handPointer().pressSqueeze(chipInteraction).seamDissolve(),
                                                        elevation = FilterChipDefaults.filterChipElevation(
                                                            hoveredElevation = 0.dp,
                                                        ),
                                                        interactionSource = chipInteraction,
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(12.dp))
                                        }
                                        val active = state.activeProgress
                                        if (active != null) {
                                            val frac = if (active.total > 0) (active.done.toFloat() / active.total).coerceIn(0f, 1f) else 0f
                                            Text(
                                                text = stringResource(R.string.inbox_playlist_matching_count, active.done, active.total),
                                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.seamFade(),
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            if (active.done > 0) {
                                                LinearWavyProgressIndicator(
                                                    progress = { frac },
                                                    modifier = Modifier.fillMaxWidth().seamDissolve(),
                                                )
                                            } else {
                                                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth().seamDissolve())
                                            }
                                            Spacer(Modifier.height(14.dp))
                                        } else {
                                            val effectiveTotal = state.matched.size + state.unmatched.size + state.remainingUnchecked
                                            if (effectiveTotal > 0) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.inbox_playlist_found_count,
                                                        state.matched.size,
                                                        effectiveTotal,
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.seamFade(),
                                                )
                                                Spacer(Modifier.height(10.dp))
                                            }
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            YoinButton(
                                                onClick = {
                                                    haptics.performConfirm()
                                                    onPlayAll()
                                                },
                                                enabled = state.matched.isNotEmpty(),
                                                modifier = Modifier.handPointer().seamDissolve(),
                                            ) {
                                                Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.inbox_playlist_play_all), modifier = Modifier.seamFade())
                                            }
                                            if (state.selectedAccount?.canSavePlaylist == true) {
                                                YoinFilledTonalButton(
                                                    onClick = {
                                                        haptics.performConfirm()
                                                        onSavePlaylist()
                                                    },
                                                    enabled = state.matched.isNotEmpty() && !state.saving,
                                                    modifier = Modifier.handPointer().seamDissolve(),
                                                ) {
                                                    Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.inbox_playlist_save), modifier = Modifier.seamFade())
                                                }
                                            }
                                        }
                                        if (state.activeProgress == null && state.remainingUnchecked > 0) {
                                            Spacer(Modifier.height(10.dp))
                                            YoinFilledTonalButton(
                                                onClick = onContinueMatching,
                                                modifier = Modifier.handPointer().seamDissolve(),
                                            ) {
                                                Text(
                                                    stringResource(R.string.inbox_playlist_continue_match, state.remainingUnchecked),
                                                    modifier = Modifier.seamFade(),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(18.dp))
                                    }
                                }

                            // The share's own songs first (Inbox phase 2): they play from the share as they are.
                            val original = state.original
                            if (original != null) {
                                item(key = "original-group") {
                                    InboxPlaylistOriginalGroup(
                                        original = original,
                                        tracks = state.playlist.tracks,
                                        onPlay = { index ->
                                            haptics.performTick()
                                            onPlayOriginal(index)
                                        },
                                    )
                                }
                                item(key = "original-spacer") { Spacer(Modifier.height(18.dp)) }
                            }

                            if (state.matched.isNotEmpty()) {
                                item(key = "matched-label") {
                                    Text(
                                        text = stringResource(R.string.inbox_playlist_matched_section, state.matched.size),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).seamFade(),
                                    )
                                }
                                item(key = "matched-group") {
                                    RowsCard(state.matched) { idx, row ->
                                        MatchedTrackRow(
                                            index = idx + 1,
                                            row = row,
                                            onClick = {
                                                haptics.performTick()
                                                onPlayTrack(row.trackId)
                                            },
                                        )
                                    }
                                }
                            }

                            if (state.unmatched.isNotEmpty()) {
                                item(key = "unmatched-spacer") { Spacer(Modifier.height(18.dp)) }
                                item(key = "unmatched-label") {
                                    Text(
                                        text = stringResource(R.string.inbox_playlist_unmatched_section, state.unmatched.size),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).seamFade(),
                                    )
                                }
                                item(key = "unmatched-group") {
                                    RowsCard(state.unmatched) { _, row ->
                                        UnmatchedTrackRow(
                                            row = row,
                                            onReplace = { onReplaceMissing(row) },
                                            onRemove = {
                                                haptics.performTick()
                                                onRemoveMissing(row.position)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchedTrackRow(
    index: Int,
    row: InboxPlaylistMatchedRow,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .handPointer()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .seamFade(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = index.toString(),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = buildString {
                append(row.artist)
                if (row.picked) {
                    if (isNotEmpty()) append(" · ")
                    append(stringResource(R.string.inbox_playlist_picked_tag))
                }
            }
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        row.durationSec?.let { sec ->
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatTrackDuration(sec),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnmatchedTrackRow(
    row: InboxPlaylistUnmatchedRow,
    onReplace: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .seamFade(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.artist.isNotBlank()) {
                Text(
                    text = row.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(onClick = onReplace, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Search, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.inbox_playlist_replace), style = MaterialTheme.typography.labelMedium)
        }
        IconButton(onClick = onRemove, modifier = Modifier.handPointer()) {
            Icon(
                YoinSymbols.Delete,
                contentDescription = stringResource(R.string.inbox_playlist_remove),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** What the replace sheet shows under its field. */
private sealed interface ReplaceBody {
    data object Searching : ReplaceBody

    data object Nothing : ReplaceBody

    data class Found(val tracks: List<Track>) : ReplaceBody
}

private fun InboxPlaylistReplaceSearch.body(): ReplaceBody = when {
    loading -> ReplaceBody.Searching
    results.isEmpty() -> ReplaceBody.Nothing
    else -> ReplaceBody.Found(results)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxPlaylistReplaceSheet(
    search: InboxPlaylistReplaceSearch,
    onQueryChange: (String) -> Unit,
    onPick: (Track) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState()
    YoinModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        val focus = LocalFocusManager.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.inbox_playlist_search_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = listOf(search.originalTitle, search.originalArtist).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = search.query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.inbox_playlist_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
            AnimatedContent(
                targetState = withoutShortWaits(search.body(), waiting = search.loading),
                transitionSpec = {
                    if (sheet.moving) {
                        // Under the edge of the rising sheet, or just at it: the answer is simply there.
                        ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                    } else {
                        YoinMotion.stateSwap(heightAtOnce = reduced)
                    }
                },
                contentKey = { it::class },
                label = "inboxReplaceBody",
                modifier = Modifier.fillMaxWidth(),
            ) { body ->
                val gone = Modifier.leaving(transition.targetState == EnterExitState.PostExit)
                when (body) {
                    ReplaceBody.Searching -> Box(
                        gone.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) { YoinLoadingIndicator() }

                    ReplaceBody.Nothing -> Box(
                        gone.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.inbox_playlist_search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is ReplaceBody.Found -> LazyColumn(
                        state = rememberListStateFor(body.tracks),
                        modifier = gone.fillMaxWidth().height(320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(body.tracks, key = { it.id.toString() }) { track ->
                            Surface(
                                shape = YoinContainerShapes.Card,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // The keyboard goes with the tap, not once the sheet is down.
                                        focus.clearFocus()
                                        onPick(track)
                                    }
                                    .handPointer(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = track.title.orEmpty(),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val sub = listOfNotNull(
                                            track.artist?.takeIf(String::isNotBlank),
                                            track.album?.takeIf(String::isNotBlank),
                                        ).joinToString(" · ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    track.durationSec?.let { sec ->
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = formatTrackDuration(sec),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The share's songs, played from the share: 播原件 and each song from where it sits. */
@Composable
private fun InboxPlaylistOriginalGroup(
    original: InboxOriginalUi,
    tracks: List<com.gpo.yoin.data.inbox.InboxPlaylistTrack>,
    onPlay: (index: Int) -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        ) {
            Text(
                text = originalSourceLabel(original),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.seamFade(),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = originalStateLabel(original),
                style = MaterialTheme.typography.labelLarge,
                color = if (original.expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).seamFade(),
            )
            YoinFilledTonalButton(
                onClick = { onPlay(0) },
                enabled = original.playable,
                modifier = Modifier.handPointer().seamDissolve(),
            ) {
                Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.inbox_original_play), modifier = Modifier.seamFade())
            }
        }
        RowsCard(tracks) { index, track ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = original.playable) { onPlay(index) }
                    .handPointer()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .seamFade(),
            ) {
                Text(
                    text = (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(28.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val artist = track.artists.joinToString(", ")
                    if (artist.isNotBlank()) {
                        Text(
                            artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A card of rows painted row by row (YOI-91): each row is its own slice of the card, so under the top bar the rows
 * break up one at a time, as Settings' segments do, instead of one print the length of the list.
 */
@Composable
private fun <T> RowsCard(items: List<T>, row: @Composable (index: Int, item: T) -> Unit) {
    val card = YoinContainerShapes.Card
    val square = CornerSize(0.dp)
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { index, item ->
            val first = index == 0
            val last = index == items.lastIndex
            Surface(
                shape = card.copy(
                    topStart = if (first) card.topStart else square,
                    topEnd = if (first) card.topEnd else square,
                    bottomEnd = if (last) card.bottomEnd else square,
                    bottomStart = if (last) card.bottomStart else square,
                ),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().seamDissolve(),
            ) { row(index, item) }
        }
    }
}
