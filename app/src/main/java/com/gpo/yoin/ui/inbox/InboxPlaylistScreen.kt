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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.component.SHORT_WAIT_MS
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.SwipePillStates
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.YoinSearchField
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.moving
import com.gpo.yoin.ui.component.rememberListStateFor
import com.gpo.yoin.ui.component.rememberSwipePillStates
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.withoutShortWaits
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.settings.SettingsPageBackground
import com.gpo.yoin.ui.settings.handoffProgress
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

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
        onTakeCandidate = viewModel::takeCandidate,
        onAddSong = viewModel::addSong,
        onRefresh = viewModel::refresh,
        notices = viewModel.notices,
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
    onTakeCandidate: (InboxPlaylistUnmatchedRow) -> Unit = {},
    onAddSong: (InboxPlaylistMatchedRow) -> Unit = {},
    onRefresh: () -> Unit = {},
    notices: AppNotices? = null,
) {
    val content = state as? InboxPlaylistPageState.Content
    val title = content?.heading?.title ?: stringResource(R.string.inbox_tab)
    val viewportTop = remember { mutableFloatStateOf(0f) }
    val headlineTop = remember { mutableFloatStateOf(Float.NaN) }
    val headlineHeight = remember { mutableFloatStateOf(1f) }
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    notices?.let { ShowAppNotices(it, snackbar) }

    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        SettingsPageBackground(modifier = modifier) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { YoinSnackbarHost(hostState = snackbar, modifier = Modifier.navigationBarsPadding()) },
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
                        actions = { content?.takeIf { it.playlist != null }?.let { PlaylistMenu(it, onRefresh) } },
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
                    ) { SlowWait() }

                    InboxPlaylistPageState.Missing -> Box(
                        Modifier.fillMaxSize().padding(innerPadding),
                        contentAlignment = Alignment.Center,
                    ) { Unreadable() }

                    is InboxPlaylistPageState.Content -> PlaylistContent(
                        state = state,
                        listState = listState,
                        actions = PlaylistActions(
                            selectAccount = onSelectAccount,
                            playAll = onPlayAll,
                            playTrack = onPlayTrack,
                            save = onSavePlaylist,
                            continueMatching = onContinueMatching,
                            search = onReplaceMissing,
                            take = onTakeCandidate,
                            remove = { onRemoveMissing(it.position) },
                            add = onAddSong,
                            playOriginal = onPlayOriginal,
                        ),
                        bottom = navBottom + 24.dp,
                        modifier = Modifier.padding(innerPadding),
                        listModifier = Modifier
                            .onGloballyPositioned { viewportTop.floatValue = it.positionInWindow().y }
                            .seamDissolveViewport(top = SeamTop.Chrome) { listState.seamScrolledPx() },
                        titleModifier = Modifier.onGloballyPositioned {
                            headlineTop.floatValue = it.positionInWindow().y
                            headlineHeight.floatValue = it.size.height.toFloat().coerceAtLeast(1f)
                        },
                    )
                }
            }
        }
    }
}

/** The spinner, once the wait is one: what comes from the device is there before it. */
@Composable
private fun SlowWait() {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SHORT_WAIT_MS)
        long = true
    }
    AnimatedVisibility(
        visible = long,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = ExitTransition.None,
    ) { YoinLoadingIndicator() }
}

@Composable
private fun Unreadable() {
    Text(
        text = stringResource(R.string.inbox_playlist_unreadable),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 32.dp),
    )
}

/** The top bar's "…": what is done with the whole page. */
@Composable
private fun PlaylistMenu(state: InboxPlaylistPageState.Content, onRefresh: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.handPointer()) {
            Icon(
                YoinSymbols.MoreVertical,
                contentDescription = stringResource(R.string.inbox_image_more),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        // As it was while the menu was open: the run starts at once, and the row would turn grey as the menu fades.
        val held = remember { arrayOf(state.refreshable) }
        if (open) held[0] = state.refreshable
        YoinDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            YoinDropdownMenuItem(
                text = stringResource(R.string.inbox_match_again),
                leadingIcon = { Icon(YoinSymbols.Refresh, contentDescription = null) },
                enabled = held[0],
                onClick = {
                    open = false
                    onRefresh()
                },
            )
        }
    }
}

/** What the page's parts can do. */
private class PlaylistActions(
    val selectAccount: (String) -> Unit,
    val playAll: () -> Unit,
    val playTrack: (MediaId) -> Unit,
    val save: () -> Unit,
    val continueMatching: () -> Unit,
    val search: (InboxPlaylistUnmatchedRow) -> Unit,
    val take: (InboxPlaylistUnmatchedRow) -> Unit,
    val remove: (InboxPlaylistUnmatchedRow) -> Unit,
    val add: (InboxPlaylistMatchedRow) -> Unit,
    val playOriginal: (index: Int) -> Unit,
)

/** Wide enough for the playlist's card beside its songs. */
private val TwoPanes = 840.dp

/** The card beside them is as wide as an opened one on the wall. */
private val HeadPane = 404.dp

/** How much of the page the wait for the songs takes, or the word that they can't be read. */
private val SongsWait = 200.dp

/** Songs in one column read no wider than this. */
private val OneColumn = 640.dp

@Composable
private fun PlaylistContent(
    state: InboxPlaylistPageState.Content,
    listState: LazyListState,
    actions: PlaylistActions,
    bottom: Dp,
    modifier: Modifier,
    listModifier: Modifier,
    titleModifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val swipes = rememberSwipePillStates()
    val several = state.accounts.size > 1
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (maxWidth >= TwoPanes) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(HeadPane + PlaylistEdge)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(start = PlaylistEdge, top = 8.dp, bottom = bottom),
                ) {
                    PlaylistHead(state, tall = true, actions.playAll, actions.save, actions.continueMatching)
                    if (several) {
                        PlaylistAccounts(
                            state.accounts,
                            state.selectedAccount?.profileId,
                            actions.selectAccount,
                            Modifier.padding(top = 12.dp),
                            edge = PaddingValues(0.dp),
                        )
                    }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                    modifier = Modifier.weight(1f).fillMaxHeight().then(listModifier),
                ) { songs(state, actions, swipes, scope) }
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                modifier = Modifier.widthIn(max = OneColumn).fillMaxSize().then(listModifier),
            ) {
                item(key = "head") {
                    PlaylistHead(
                        state,
                        tall = false,
                        actions.playAll,
                        actions.save,
                        actions.continueMatching,
                        // The card's own edge, a little out from the songs'.
                        Modifier.padding(horizontal = 8.dp),
                        titleModifier,
                    )
                }
                if (several) {
                    item(key = "accounts") {
                        PlaylistAccounts(state.accounts, state.selectedAccount?.profileId, actions.selectAccount, Modifier.padding(top = 12.dp))
                    }
                }
                item(key = "head-space") { Spacer(Modifier.height(16.dp)) }
                songs(state, actions, swipes, scope)
            }
        }
    }
}

private fun LazyListScope.songs(
    state: InboxPlaylistPageState.Content,
    actions: PlaylistActions,
    swipes: SwipePillStates,
    scope: CoroutineScope,
) {
    // Where the songs go: the wait for them, or that they can't be had.
    val tracks = state.playlist?.tracks
    if (tracks == null) {
        item(key = if (state.unreadable) "unreadable" else "reading") {
            Box(
                Modifier.fillMaxWidth().height(SongsWait).animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = null,
                    fadeOutSpec = YoinMotion.effectsSpring(),
                ),
                contentAlignment = Alignment.Center,
            ) { if (state.unreadable) Unreadable() else SlowWait() }
        }
        return
    }
    // The share's own songs first (Inbox phase 2): they play from the share as they are.
    val original = state.original
    if (original != null) {
        item(key = "original-group") {
            InboxPlaylistOriginalHead(original, onPlay = { actions.playOriginal(0) }, modifier = Modifier.padding(horizontal = PlaylistEdge))
        }
        itemsIndexed(tracks, key = { index, _ -> "original-$index" }) { index, track ->
            CardRow(first = index == 0, last = index == tracks.lastIndex, modifier = Modifier.padding(horizontal = PlaylistEdge)) {
                InboxPlaylistOriginalSong(index, track, original.playable, onPlay = { actions.playOriginal(index) })
            }
        }
        item(key = "original-space") { Spacer(Modifier.height(24.dp)) }
    }
    if (state.unmatched.isNotEmpty()) {
        item(key = "missing-heading") {
            Text(
                text = stringResource(R.string.inbox_match_none),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = PlaylistEdge).semantics { heading() }.seamFade(),
            )
        }
        item(key = "missing") {
            PlaylistMissing(state.unmatched, onSearch = actions.search, onTake = actions.take, onRemove = actions.remove)
        }
        item(key = "missing-space") { Spacer(Modifier.height(16.dp)) }
    }
    // Nothing said about any of them yet: the list as it came, each to turn into the song found for it.
    val none = state.matched.isEmpty() && state.unmatched.isEmpty()
    if (original == null && none && (state.activeProgress != null || state.remainingUnchecked > 0)) {
        itemsIndexed(tracks, key = { index, _ -> index }) { index, track ->
            PlaylistWaiting(
                title = track.title,
                artist = track.artists.joinToString(", "),
                first = index == 0,
                last = index == tracks.lastIndex,
                modifier = Modifier.padding(start = PlaylistEdge, end = PlaylistEdge, bottom = 3.dp).animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring(),
                ),
            )
        }
    }
    itemsIndexed(state.matched, key = { _, row -> row.position }) { index, row ->
        PlaylistSong(
            row = row,
            first = index == 0,
            last = index == state.matched.lastIndex,
            swipe = swipes["${state.selectedAccount?.profileId}|${row.position}"],
            scope = scope,
            onPlay = { actions.playTrack(row.trackId) },
            onAdd = { actions.add(row) },
            modifier = Modifier
                .padding(start = PlaylistEdge, end = PlaylistEdge, bottom = 3.dp)
                .animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring(),
                ),
        )
    }
}

/** What the replace sheet shows under its field. */
private sealed interface ReplaceBody {
    data object Searching : ReplaceBody

    /** [asked]: false while the field is empty, when there is nothing to say either. */
    data class Nothing(val failed: Boolean, val asked: Boolean = true) : ReplaceBody

    data class Found(val tracks: List<Track>, val covers: Map<String, String>) : ReplaceBody
}

private fun InboxPlaylistReplaceSearch.body(): ReplaceBody = when {
    // Those the last words found stay until the typed ones have their answer; the field says it is looking.
    loading && results.isEmpty() -> ReplaceBody.Searching
    results.isEmpty() -> ReplaceBody.Nothing(failed, asked = query.isNotBlank())
    else -> ReplaceBody.Found(results, covers)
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
            YoinSearchField(
                query = search.query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.inbox_playlist_search_hint),
                modifier = Modifier.fillMaxWidth(),
                searching = search.loading,
            )
            Spacer(Modifier.height(12.dp))
            val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
            val body = search.body()
            AnimatedContent(
                targetState = withoutShortWaits(body, waiting = body == ReplaceBody.Searching),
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

                    is ReplaceBody.Nothing -> Box(
                        gone.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (body.asked) {
                            Text(
                                text = stringResource(if (body.failed) R.string.inbox_file_offline else R.string.inbox_playlist_search_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                                    .clickable { onPick(track) }
                                    .handPointer(),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ExpressiveMediaArtwork(
                                        model = body.covers[track.id.toString()],
                                        contentDescription = null,
                                        shape = RectangleShape,
                                        fallbackIcon = YoinSymbols.MusicNote,
                                        tonalElevation = 0.dp,
                                        modifier = Modifier.size(64.dp),
                                    )
                                    Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 10.dp)) {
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
                                        Text(
                                            text = formatTrackDuration(sec),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(end = 16.dp),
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

/** Over the share's songs: what it is and how it stands, and 播原件, which plays them from the share. */
@Composable
private fun InboxPlaylistOriginalHead(original: InboxOriginalUi, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp),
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
            onClick = {
                haptics.performConfirm()
                onPlay()
            },
            enabled = original.playable,
            modifier = Modifier.handPointer().seamDissolve(),
        ) {
            Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.inbox_original_play), modifier = Modifier.seamFade())
        }
    }
}

/** One of the share's songs, played from where it sits. */
@Composable
private fun InboxPlaylistOriginalSong(index: Int, track: com.gpo.yoin.data.inbox.InboxPlaylistTrack, playable: Boolean, onPlay: () -> Unit) {
    val haptics = rememberYoinHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = playable) {
                haptics.performTick()
                onPlay()
            }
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

/**
 * A row of a card painted row by row (YOI-91): each is its own slice of the card, so under the top bar the rows break
 * up one at a time, as Settings' segments do, instead of one print the length of the list.
 */
@Composable
private fun CardRow(first: Boolean, last: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val card = YoinContainerShapes.Card
    val square = CornerSize(0.dp)
    Surface(
        shape = card.copy(
            topStart = if (first) card.topStart else square,
            topEnd = if (first) card.topEnd else square,
            bottomEnd = if (last) card.bottomEnd else square,
            bottomStart = if (last) card.bottomStart else square,
        ),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().seamDissolve(),
        content = content,
    )
}
