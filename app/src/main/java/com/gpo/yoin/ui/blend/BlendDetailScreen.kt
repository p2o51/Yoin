@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinPullToRefreshBox
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.detail.DetailBottomBar
import com.gpo.yoin.ui.detail.DetailMiniPlayerState
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.settings.handoffProgress
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay

@Composable
internal fun BlendDetailRoute(
    viewModel: BlendViewModel,
    profileManager: ProfileManager,
    currentTrackId: String?,
    onBackClick: () -> Unit,
    onMessage: (String) -> Unit,
    miniPlayerState: DetailMiniPlayerState? = null,
    playbackProgress: Float = 0f,
    nowPlayingOpen: Boolean = false,
    onOpenNowPlaying: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    var deleting by remember(viewModel) { mutableStateOf<BlendDetailUiState.Content?>(null) }
    val uiState = blendShownWhileDeleting(state, deleting)
    val context = LocalContext.current
    val currentOnBack by rememberUpdatedState(onBackClick)
    val currentOnMessage by rememberUpdatedState(onMessage)
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel, context) {
        viewModel.messages.collect { message ->
            currentOnMessage(message.asString(context))
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.deleted.collect { currentOnBack() }
    }

    BlendDetailScreen(
        uiState = uiState,
        coverResolver = viewModel.coverResolver,
        currentTrackId = currentTrackId,
        nowMs = viewModel.nowMs(),
        onBackClick = onBackClick,
        onPlayAll = { viewModel.playAll(shuffled = false) },
        onShufflePlay = { viewModel.playAll(shuffled = true) },
        onAddClick = { showPicker = true },
        onRefresh = viewModel::refresh,
        onRename = viewModel::rename,
        onDelete = {
            deleting = state as? BlendDetailUiState.Content
            viewModel.delete()
        },
        onToggleReorderMode = viewModel::toggleReorderMode,
        onMoveBlockByDelta = viewModel::moveBlockByDelta,
        onPlayTrackBlock = viewModel::playTrackBlock,
        onPlayPlaylistTrack = viewModel::playPlaylistTrack,
        onUnavailableClick = viewModel::notifyUnavailableTrack,
        onRemoveBlock = viewModel::removeBlock,
        onUnlinkPlaylistBlock = viewModel::unlinkPlaylistBlock,
        onSetPlaylistTrackHidden = viewModel::setPlaylistTrackHidden,
        onToggleHiddenTracksVisible = viewModel::toggleHiddenTracksVisible,
        miniPlayerState = miniPlayerState,
        playbackProgress = playbackProgress,
        nowPlayingOpen = nowPlayingOpen,
        onOpenNowPlaying = onOpenNowPlaying,
        modifier = modifier,
    )

    SheetPresence(showPicker) {
        BlendPickerSheet(
            profileManager = profileManager,
            onAddTrack = viewModel::addTrackBlock,
            onAddPlaylist = viewModel::addPlaylistBlock,
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
internal fun BlendDetailScreen(
    uiState: BlendDetailUiState,
    coverResolver: BlendCoverResolver,
    currentTrackId: String?,
    nowMs: Long,
    onBackClick: () -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onAddClick: () -> Unit,
    onRefresh: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onToggleReorderMode: () -> Unit,
    onMoveBlockByDelta: (blockId: String, delta: Int) -> Unit,
    onPlayTrackBlock: (blockId: String) -> Unit,
    onPlayPlaylistTrack: (blockId: String, trackRowId: String) -> Unit,
    onUnavailableClick: () -> Unit,
    onRemoveBlock: (blockId: String) -> Unit,
    onUnlinkPlaylistBlock: (blockId: String) -> Unit,
    onSetPlaylistTrackHidden: (trackRowId: String, hidden: Boolean) -> Unit,
    onToggleHiddenTracksVisible: (blockId: String) -> Unit,
    miniPlayerState: DetailMiniPlayerState? = null,
    playbackProgress: Float = 0f,
    nowPlayingOpen: Boolean = false,
    onOpenNowPlaying: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val content = uiState as? BlendDetailUiState.Content
    val savedBlocks = content?.detail?.blocks.orEmpty()
    val title = content?.detail?.title ?: stringResource(R.string.blend_tab)
    // A Blend is on the device and there within a frame or two: the page then simply has it. Only a load that takes
    // longer shows the spinner, which then goes as any other state does.
    val loading = uiState == BlendDetailUiState.Loading
    val spinner = remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (!loading) return@LaunchedEffect
        spinner.value = false
        delay(SpinnerAfterMs)
        spinner.value = true
    }
    val swapFrom = { wasLoading: Boolean -> if (wasLoading && !spinner.value) blendCut() else blendSwap() }
    val viewportTop = remember { mutableFloatStateOf(0f) }
    val headlineTop = remember { mutableFloatStateOf(Float.NaN) }
    val headlineHeight = remember { mutableFloatStateOf(1f) }
    val listState = rememberLazyListState()
    val haptics = rememberYoinHaptics()
    val reorder = rememberBlendReorderState(listState, savedBlocks, onMoveBlockByDelta)
    // The reorder button makes room for itself as the second block comes; reduced motion only fades it.
    val fadeIn = YoinMotion.fadeIn(role = YoinMotionRole.Standard)
    val fadeOut = YoinMotion.fadeOut(role = YoinMotionRole.Standard)
    val reducedMotion = blendMotionReduced()
    val roomIn = if (reducedMotion) fadeIn else fadeIn + YoinMotion.expandHorizontally(role = YoinMotionRole.Standard)
    val roomOut = if (reducedMotion) fadeOut else fadeOut + YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard)
    var overflowOpen by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        ExpressivePageBackground(modifier = modifier) {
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
                        actions = {
                            AnimatedContent(
                                targetState = blendTopActions(content),
                                contentKey = { it?.reordering },
                                transitionSpec = { swapFrom(initialState == null) },
                                contentAlignment = Alignment.CenterEnd,
                                label = "blendTopActions",
                            ) { actions ->
                                Row(
                                    modifier = Modifier.leaving(isLeaving),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (actions == null) return@Row
                                    if (actions.reordering) {
                                        TextButton(
                                            onClick = {
                                                haptics.performContextClick()
                                                onToggleReorderMode()
                                            },
                                            modifier = Modifier.handPointer(),
                                        ) {
                                            Text(stringResource(R.string.blend_detail_reorder_done))
                                        }
                                    } else {
                                        IconButton(
                                            onClick = {
                                                haptics.performContextClick()
                                                onAddClick()
                                            },
                                            modifier = Modifier.handPointer(),
                                        ) {
                                            Icon(
                                                imageVector = YoinSymbols.Add,
                                                contentDescription = stringResource(R.string.blend_detail_add),
                                            )
                                        }
                                        AnimatedVisibility(
                                            visible = actions.canReorder,
                                            enter = roomIn,
                                            exit = roomOut,
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    haptics.performTick()
                                                    onToggleReorderMode()
                                                },
                                                modifier = Modifier.handPointer(),
                                            ) {
                                                Icon(
                                                    imageVector = YoinSymbols.DragHandle,
                                                    contentDescription = stringResource(R.string.blend_detail_reorder),
                                                )
                                            }
                                        }
                                        Box {
                                            IconButton(
                                                onClick = {
                                                    haptics.performTick()
                                                    overflowOpen = true
                                                },
                                                modifier = Modifier.handPointer(),
                                            ) {
                                                Icon(
                                                    imageVector = YoinSymbols.MoreVertical,
                                                    contentDescription = stringResource(R.string.blend_menu_more),
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = overflowOpen,
                                                onDismissRequest = { overflowOpen = false },
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.blend_menu_refresh)) },
                                                    leadingIcon = { Icon(YoinSymbols.Refresh, contentDescription = null) },
                                                    onClick = {
                                                        overflowOpen = false
                                                        onRefresh()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.blend_menu_rename)) },
                                                    leadingIcon = { Icon(YoinSymbols.Edit, contentDescription = null) },
                                                    onClick = {
                                                        overflowOpen = false
                                                        showRenameDialog = true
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
                                                        overflowOpen = false
                                                        showDeleteDialog = true
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                },
            ) { innerPadding ->
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                AnimatedContent(
                    targetState = uiState,
                    contentKey = { it::class },
                    transitionSpec = { swapFrom(initialState == BlendDetailUiState.Loading) },
                    label = "blendDetail",
                    modifier = Modifier.fillMaxSize(),
                ) { shown ->
                    when (shown) {
                        BlendDetailUiState.Loading -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (spinner.value) YoinLoadingIndicator()
                        }

                        BlendDetailUiState.NotFound -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.blend_detail_not_found),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            )
                        }

                        is BlendDetailUiState.Content -> {
                            YoinPullToRefreshBox(
                                isRefreshing = shown.isRefreshing,
                                onRefresh = {
                                    haptics.performTick()
                                    onRefresh()
                                },
                                enabled = !shown.isReorderMode,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .leaving(isLeaving)
                                    .padding(innerPadding),
                            ) {
                                val blocks = reorder.arrange(shown.detail.blocks)
                                val rows = remember(blocks, shown.isReorderMode, shown.expandedHiddenBlocks) {
                                    blendDetailRows(blocks, shown.isReorderMode, shown.expandedHiddenBlocks)
                                }
                                val turn = rememberBlendListTurn(shown.isReorderMode)
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        top = 8.dp,
                                        end = 16.dp,
                                        bottom = navBottom + 96.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(if (shown.isReorderMode) 8.dp else 2.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .yoinPageContentWidth()
                                        .onGloballyPositioned { viewportTop.floatValue = it.positionInWindow().y }
                                        .seamDissolveViewport(top = SeamTop.Chrome) { listState.seamScrolledPx() },
                                ) {
                                    item(key = "blend-header") {
                                        BlendDetailHeader(
                                            content = shown,
                                            coverResolver = coverResolver,
                                            nowMs = nowMs,
                                            titleModifier = Modifier.onGloballyPositioned {
                                                headlineTop.floatValue = it.positionInWindow().y
                                                headlineHeight.floatValue = it.size.height.toFloat().coerceAtLeast(1f)
                                            },
                                            onPlayAll = onPlayAll,
                                            onShufflePlay = onShufflePlay,
                                            onAddClick = onAddClick,
                                            modifier = Modifier.seamDissolve(),
                                        )
                                    }

                                    items(items = rows, key = { it.key }, contentType = { it::class }) { row ->
                                        when (row) {
                                            BlendDetailRow.ReorderHint -> BlendReorderHint(
                                                // Its place is free sooner than the songs': only one block passes it.
                                                modifier = blendItemMotion(),
                                            )

                                            BlendDetailRow.Empty -> BlendDetailEmptyBlocks(
                                                onAddClick = onAddClick,
                                                modifier = blendItemMotion(turn).padding(top = 28.dp),
                                            )

                                            is BlendDetailRow.Block -> {
                                                val card = reorder.card(row.block.id)
                                                Box(
                                                    // In hand or landing, the card's own offset moves it.
                                                    modifier = blendItemMotion(turn, glides = !card.raised)
                                                        .zIndex(reorder.zIndex(row.block.id))
                                                        .graphicsLayer { translationY = reorder.drawnOffset(row.block.id) },
                                                ) {
                                                    BlendItemFaces(
                                                        showBack = shown.isReorderMode,
                                                        front = {
                                                            BlendBlockRow(
                                                                block = row.block,
                                                                coverResolver = coverResolver,
                                                                currentTrackId = currentTrackId,
                                                                onPlayTrackBlock = onPlayTrackBlock,
                                                                onUnavailableClick = onUnavailableClick,
                                                                onRemoveBlock = onRemoveBlock,
                                                                onUnlinkPlaylistBlock = onUnlinkPlaylistBlock,
                                                            )
                                                        },
                                                        back = {
                                                            val index = blocks.indexOfFirst { it.id == row.block.id }
                                                            BlendReorderBlockCard(
                                                                block = row.block,
                                                                reorder = reorder,
                                                                canMoveUp = index > 0,
                                                                canMoveDown = index < blocks.lastIndex,
                                                                onMoveUp = {
                                                                    reorder.passInFront(row.block.id)
                                                                    onMoveBlockByDelta(row.block.id, -1)
                                                                },
                                                                onMoveDown = {
                                                                    reorder.passInFront(row.block.id)
                                                                    onMoveBlockByDelta(row.block.id, +1)
                                                                },
                                                                modifier = Modifier.seamDissolve(),
                                                            )
                                                        },
                                                    )
                                                }
                                            }

                                            is BlendDetailRow.PlaylistTrack -> {
                                                val item = row.item
                                                BlendPlaylistTrackRow(
                                                    item = item,
                                                    coverResolver = coverResolver,
                                                    isCurrentTrack = currentTrackId != null &&
                                                        item.track.id.toString() == currentTrackId,
                                                    onClick = {
                                                        if (item.isPlayable) {
                                                            onPlayPlaylistTrack(row.blockId, item.id)
                                                        } else {
                                                            onUnavailableClick()
                                                        }
                                                    },
                                                    onSkip = { onSetPlaylistTrackHidden(item.id, true) },
                                                    modifier = blendItemMotion(turn).seamDissolve(),
                                                )
                                            }

                                            is BlendDetailRow.SkippedTrack -> BlendHiddenTrackRow(
                                                item = row.item,
                                                onRestore = { onSetPlaylistTrackHidden(row.item.id, false) },
                                                modifier = blendItemMotion(turn).seamFade(),
                                            )

                                            is BlendDetailRow.SkippedToggle -> BlendHiddenTracksToggleRow(
                                                hiddenCount = row.count,
                                                expanded = row.expanded,
                                                onToggle = { onToggleHiddenTracksVisible(row.blockId) },
                                                modifier = blendItemMotion(turn).seamFade(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (miniPlayerState != null) {
                DetailBottomBar(
                    playContainer = MaterialTheme.colorScheme.primary,
                    playContent = MaterialTheme.colorScheme.onPrimary,
                    onPlay = onPlayAll,
                    onShuffle = onShufflePlay,
                    onOpenNowPlaying = onOpenNowPlaying,
                    miniPlayer = miniPlayerState,
                    playbackProgress = playbackProgress,
                    nowPlayingOpen = nowPlayingOpen,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    if (showRenameDialog && content != null) {
        BlendTitleDialog(
            title = stringResource(R.string.blend_rename_title),
            confirmLabel = stringResource(R.string.blend_rename_confirm),
            initialValue = content.detail.title,
            onConfirm = { newTitle ->
                showRenameDialog = false
                onRename(newTitle)
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    if (showDeleteDialog && content != null) {
        BlendDeleteDialog(
            blendTitle = content.detail.title,
            onConfirm = {
                showDeleteDialog = false
                onDelete()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

/** A load shorter than this shows no spinner. */
private const val SpinnerAfterMs = 200L

/** The top bar's actions; null while there is no Blend to act on. */
private data class BlendTopActions(val reordering: Boolean, val canReorder: Boolean)

private fun blendTopActions(content: BlendDetailUiState.Content?): BlendTopActions? = content?.let {
    BlendTopActions(reordering = it.isReorderMode, canReorder = it.detail.blocks.size > 1)
}

/** A block in the list: a song's row, or a playlist's header. */
@Composable
private fun BlendBlockRow(
    block: BlendBlockDetail,
    coverResolver: BlendCoverResolver,
    currentTrackId: String?,
    onPlayTrackBlock: (blockId: String) -> Unit,
    onUnavailableClick: () -> Unit,
    onRemoveBlock: (blockId: String) -> Unit,
    onUnlinkPlaylistBlock: (blockId: String) -> Unit,
) {
    when (block.kind) {
        BlendBlockKind.TRACK -> BlendStandaloneTrackRow(
            block = block,
            coverResolver = coverResolver,
            isCurrentTrack = currentTrackId != null && block.track?.id?.toString() == currentTrackId,
            onClick = {
                if (block.isAvailable) {
                    onPlayTrackBlock(block.id)
                } else {
                    onUnavailableClick()
                }
            },
            onRemove = { onRemoveBlock(block.id) },
            modifier = Modifier.seamDissolve(),
        )

        BlendBlockKind.PLAYLIST -> BlendPlaylistBlockHeader(
            block = block,
            onUnlink = { onUnlinkPlaylistBlock(block.id) },
            onRemove = { onRemoveBlock(block.id) },
            modifier = Modifier.seamDissolve(),
        )
    }
}

@Composable
private fun BlendReorderHint(modifier: Modifier = Modifier) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .seamFade(),
    ) {
        Text(
            text = stringResource(R.string.blend_detail_reorder_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlendDetailHeader(
    content: BlendDetailUiState.Content,
    coverResolver: BlendCoverResolver,
    nowMs: Long,
    titleModifier: Modifier,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val haptics = rememberYoinHaptics()
    val totalVisibleTracks = remember(content.detail.blocks) {
        content.detail.blocks.sumOf { it.visibleTrackCount }
    }
    val trackCountText = pluralStringResource(R.plurals.blend_track_count, totalVisibleTracks, totalVisibleTracks)
    val sourceCountText = if (content.providers.isNotEmpty()) {
        pluralStringResource(R.plurals.blend_source_count, content.providers.size, content.providers.size)
    } else {
        null
    }
    val refreshedText = remember(content.detail.lastRefreshedAt, nowMs, resources) {
        formatBlendRefreshedLabel(content.detail.lastRefreshedAt, nowMs, resources)
    }
    val statsGroups = remember(trackCountText, sourceCountText, refreshedText) {
        buildList {
            add(MetaGroup.Plain(trackCountText))
            sourceCountText?.let { add(MetaGroup.Plain(it, muted = true)) }
            refreshedText?.let { add(MetaGroup.Plain(it, muted = true)) }
        }
    }
    val hasPlayable = content.playableEntries.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BlendCoverCollage(
                coverRefs = content.coverRefs,
                resolver = coverResolver,
                size = 104.dp,
                title = content.detail.title,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = content.detail.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleModifier,
                )
                MetaLine(
                    groups = statsGroups,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (content.providers.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        content.providers.forEach { provider ->
                            BlendSourceBadge(provider = provider)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YoinButton(
                onClick = {
                    haptics.performContextClick()
                    onPlayAll()
                },
                enabled = hasPlayable,
                modifier = Modifier
                    .weight(1f)
                    .handPointer(enabled = hasPlayable),
            ) {
                Icon(
                    imageVector = YoinSymbols.PlayFilled,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.blend_detail_play), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            YoinFilledTonalButton(
                onClick = {
                    haptics.performContextClick()
                    onShufflePlay()
                },
                enabled = hasPlayable,
                modifier = Modifier
                    .weight(1f)
                    .handPointer(enabled = hasPlayable),
            ) {
                Icon(
                    imageVector = YoinSymbols.Shuffle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.blend_detail_shuffle), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            YoinFilledTonalButton(
                onClick = {
                    haptics.performContextClick()
                    onAddClick()
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    imageVector = YoinSymbols.Add,
                    contentDescription = stringResource(R.string.blend_detail_add),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun BlendDetailEmptyBlocks(
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Surface(
        shape = YoinContainerShapes.Panel,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = YoinSymbols.Waves,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(R.string.blend_detail_empty_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.blend_detail_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            YoinButton(
                onClick = {
                    haptics.performContextClick()
                    onAddClick()
                },
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    imageVector = YoinSymbols.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.blend_detail_add_music))
            }
        }
    }
}
