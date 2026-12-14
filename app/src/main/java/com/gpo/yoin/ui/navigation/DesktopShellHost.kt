@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.BarEditLeftSlot
import com.gpo.yoin.ui.component.BarEditPose
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.component.DevicesSheet
import com.gpo.yoin.ui.component.QueueEditActions
import com.gpo.yoin.ui.component.QueueSheet
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.desktop.DesktopBarActions
import com.gpo.yoin.ui.desktop.DesktopBarTools
import com.gpo.yoin.ui.desktop.DesktopFocus
import com.gpo.yoin.ui.desktop.DesktopNowPlaying
import com.gpo.yoin.ui.desktop.DesktopNowPlayingPages
import com.gpo.yoin.ui.desktop.DesktopNowPlayingPanel
import com.gpo.yoin.ui.desktop.DesktopPagePlayActions
import com.gpo.yoin.ui.desktop.DesktopPlayerBar
import com.gpo.yoin.ui.desktop.DesktopRail
import com.gpo.yoin.ui.desktop.DesktopRailItem
import com.gpo.yoin.ui.desktop.DesktopShellScaffold
import com.gpo.yoin.ui.desktop.DesktopTitleRow
import com.gpo.yoin.ui.desktop.DesktopTitleRowState
import com.gpo.yoin.ui.desktop.LocalDesktopShell
import com.gpo.yoin.ui.desktop.desktopRailItems
import com.gpo.yoin.ui.desktop.rememberSystemMediaVolume
import com.gpo.yoin.ui.desktop.showDesktopUndo
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.forPaneWidth
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.home.HomeAccountSwitcherHost
import com.gpo.yoin.ui.home.HomeUiState
import com.gpo.yoin.ui.home.HomeViewModel
import com.gpo.yoin.ui.home.rememberHomeGreeting
import com.gpo.yoin.ui.navigation.pane.DetailPaneRoute
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.localizedForSheet
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.launch
import com.gpo.yoin.ui.component.ratingLabel
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration

/** The desktop shell's own state that the window's shortcuts also reach. */
internal class DesktopShellControls {
    var focusOpen by mutableStateOf(false)

    /** The rail opened into a list (Ctrl+B or its key). */
    var railExpanded by mutableStateOf(false)

    /** Ticks once per Note press: the panel's Note page takes the keyboard. */
    var writeRequest by mutableStateOf(0)
}

/**
 * The desktop shell (docs/design.md, "Desktop shell"; prototype V1 with the
 * owner's 2026-12-03 changes) around the app's own pages: [sectionPage] is
 * Home or Library exactly as the touch shell shows them, [panePage] the
 * detail column's stack (album, artist, playlist), here filling the stage.
 * Now Playing's open flag is the right panel's; Focus is the desktop's own.
 */
@Composable
internal fun DesktopShellHost(
    app: YoinApplication,
    nowPlayingViewModel: NowPlayingViewModel,
    homeViewModel: HomeViewModel,
    accountSwitcher: AccountSwitcherViewModel,
    controls: DesktopShellControls,
    selectedSection: YoinSection,
    paneTop: DetailPaneRoute?,
    panelOpen: Boolean,
    panelOwnsBack: Boolean,
    homeEditing: Boolean,
    barEditPose: BarEditPose,
    paneBarActions: BarPlaySplitActions?,
    canGoBack: Boolean,
    canGoForward: Boolean,
    sectionPage: @Composable (YoinSection) -> Unit,
    panePage: @Composable () -> Unit,
    onPanelOpenChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onLibrary: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onEditHome: () -> Unit,
    onOpenRoute: (DetailPaneRoute) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onWriteNote: () -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val uiState by nowPlayingViewModel.uiState.collectAsState()
    val isPlayingLive by nowPlayingViewModel.isPlayingLive.collectAsState()
    val playing = (uiState as? NowPlayingUiState.Playing)?.let { state ->
        if (state.isPlaying == isPlayingLive) state else state.copy(isPlaying = isPlayingLive)
    }
    val position = nowPlayingViewModel.positionMs.collectAsState()
    val buffered = nowPlayingViewModel.bufferedMs.collectAsState()
    val aboutUiState by nowPlayingViewModel.aboutUiState.collectAsState()
    val notes by nowPlayingViewModel.notesState.collectAsState()
    val detailPage by nowPlayingViewModel.detailPage.collectAsState()
    val devicesState by nowPlayingViewModel.devicesState.collectAsState()
    val homeState by homeViewModel.uiState.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }

    // Esc / back: Focus first, then the panel when it is the newest surface (the touch shell's
    // overlay host answers it there; here nothing else would).
    BackHandler(enabled = controls.focusOpen) { controls.focusOpen = false }
    BackHandler(enabled = !controls.focusOpen && panelOwnsBack) { onPanelOpenChange(false) }

    val pages = playing?.let { state ->
        DesktopNowPlayingPages(
            state = state,
            positionMs = { position.value },
            aboutUiState = aboutUiState,
            notes = notes,
            noteDraft = nowPlayingViewModel.noteDraft,
            onSeekToMs = nowPlayingViewModel::seekToMs,
            onAboutOpened = nowPlayingViewModel::onAboutOpened,
            onRetryAbout = nowPlayingViewModel::retryFetchSongInfo,
            onSaveNote = nowPlayingViewModel::saveCurrentNote,
            onDeleteNote = nowPlayingViewModel::deleteNote,
        )
    }
    val railItems = remember(homeState) {
        (homeState as? HomeUiState.Content)?.let { content ->
            desktopRailItems(content.activities, content.playlists, homeViewModel::buildCoverArtUrl)
        }.orEmpty()
    }
    // The bar's hold released on the clear button: back to not rated, with Undo for 5 s (bar v3e, as the
    // Mac app; the touch shell's NowPlayingOverlayHost does this where it is composed).
    val snackbarScope = rememberCoroutineScope()
    val ratedText = stringResource(R.string.desktop_snack_rated)
    val ringHint = stringResource(R.string.desktop_bar_ring_hint)
    val ratingClearedText by rememberUpdatedState(stringResource(R.string.np_rating_cleared))
    val undoText by rememberUpdatedState(stringResource(R.string.np_about_undo))
    LaunchedEffect(nowPlayingViewModel, snackbarHostState) {
        nowPlayingViewModel.ratingCleared.collect { done ->
            launch {
                if (snackbarHostState.showDesktopUndo(ratingClearedText, undoText)) {
                    nowPlayingViewModel.undoRatingClear(done)
                }
            }
        }
    }
    val activity = LocalActivity.current
    val greeting = rememberHomeGreeting().text

    CompositionLocalProvider(LocalDesktopShell provides true) {
        DesktopShellScaffold(
            panelOpen = panelOpen && !controls.focusOpen,
            focusOpen = controls.focusOpen,
            railExpanded = controls.railExpanded,
            modifier = modifier,
            topStrip = {
                DesktopTitleRow(
                    state = DesktopTitleRowState(
                        canGoBack = canGoBack,
                        canGoForward = canGoForward,
                        homeSelected = paneTop == null && selectedSection == YoinSection.HOME,
                        librarySelected = paneTop == null && selectedSection == YoinSection.LIBRARY,
                        greeting = greeting,
                    ),
                    onBack = onBack,
                    onForward = onForward,
                    onHome = onHome,
                    onLibrary = onLibrary,
                    onSearch = onSearch,
                    onShortcuts = { activity?.requestShowKeyboardShortcuts() },
                    onSettings = onSettings,
                    account = {
                        HomeAccountSwitcherHost(
                            accountSwitcher = accountSwitcher,
                            onNavigateToSettings = onSettings,
                            onEditHome = onEditHome,
                        ) { chrome ->
                            chrome.account?.let { card ->
                                HomeAccountButton(
                                    card = card,
                                    onClick = chrome.onOpen,
                                    hidden = chrome.windowUp,
                                    onAvatarPositioned = chrome.onAnchor,
                                )
                            }
                        }
                    },
                )
            },
            rail = { expanded ->
                DesktopRail(
                    items = railItems,
                    expanded = expanded,
                    onToggleExpanded = { controls.railExpanded = !controls.railExpanded },
                    openKey = paneTop?.entityId,
                    playingKey = playing?.albumId,
                    onOpen = { item ->
                        onOpenRoute(
                            when (item.kind) {
                                DesktopRailItem.Kind.Album -> DetailPaneRoute.Album(item.key)
                                DesktopRailItem.Kind.Artist -> DetailPaneRoute.Artist(item.key)
                                DesktopRailItem.Kind.Playlist -> DetailPaneRoute.Playlist(item.key)
                            },
                        )
                    },
                )
            },
            stage = { restingWidth ->
                val stageInfo = LocalYoinWindowInfo.current.forPaneWidth(restingWidth)
                CompositionLocalProvider(
                    LocalYoinWindowInfo provides stageInfo,
                    LocalShellChromeInsets provides PaddingValues(0.dp),
                ) {
                    Box(modifier = Modifier.fillMaxSize().consumeWindowInsets(WindowInsets.safeDrawing)) {
                        AnimatedContent(
                            targetState = paneTop ?: selectedSection,
                            contentKey = { if (it is DetailPaneRoute) "pane" else it },
                            transitionSpec = {
                                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                            },
                            label = "desktopStage",
                        ) { target ->
                            if (target is DetailPaneRoute) panePage() else sectionPage(target as YoinSection)
                        }
                        if (paneTop != null && paneBarActions != null) {
                            DesktopPagePlayActions(
                                actions = paneBarActions,
                                modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp),
                            )
                        }
                    }
                }
            },
            panel = {
                DesktopNowPlayingPanel(
                    pages = pages,
                    page = detailPage,
                    onPageChange = nowPlayingViewModel::setDetailPage,
                    onClose = { onPanelOpenChange(false) },
                    writeRequest = controls.writeRequest,
                )
            },
            focus = {
                DesktopFocus(pages = pages, onExit = { controls.focusOpen = false })
            },
            bar = {
                if (homeEditing) {
                    HomeEditBarActions(pose = barEditPose)
                } else {
                    val systemVolume = rememberSystemMediaVolume()
                    DesktopPlayerBar(
                        playing = playing?.let { state ->
                            DesktopNowPlaying(
                                songId = state.songId,
                                title = state.songTitle,
                                artist = state.artist,
                                coverUrl = state.coverArtUrl,
                                rating = state.rating,
                                isStarred = state.isStarred,
                                canLike = state.serviceFeatures.supportsFavorites,
                                isPlaying = state.isPlaying,
                                durationMs = state.durationMs,
                                canOpenAlbum = state.albumId != null,
                                canAddToPlaylist = Capability.PLAYLISTS_WRITE in state.serviceFeatures.capabilities,
                            )
                        },
                        positionMs = { position.value },
                        bufferedMs = { buffered.value },
                        tools = DesktopBarTools(
                            focusOpen = controls.focusOpen,
                            noteOpen = panelOpen && detailPage == NowPlayingDetailPage.Note,
                            panelOpen = panelOpen && !controls.focusOpen,
                            showDevices = playing?.serviceFeatures?.hasDevices ?: true,
                            playMode = playing?.playMode ?: PlayMode.RepeatAll,
                        ),
                        volume = systemVolume.state,
                        actions = DesktopBarActions(
                            onTogglePlayPause = nowPlayingViewModel::togglePlayPause,
                            onNext = nowPlayingViewModel::skipNext,
                            onPrevious = nowPlayingViewModel::skipPrevious,
                            onSeek = nowPlayingViewModel::seekTo,
                            onToggleFavorite = nowPlayingViewModel::toggleFavorite,
                            // Now Playing's heart long-press: the shell-wide add-to-playlist sheet.
                            onAddToPlaylist = nowPlayingViewModel::requestAddCurrentToPlaylist,
                            onRate = { score ->
                                playing?.let { state ->
                                    nowPlayingViewModel.setRating(state.songId, score)
                                    val text = ratedText.format(ratingLabel(score).orEmpty(), state.songTitle)
                                    snackbarScope.launch { snackbarHostState.showSnackbar(text, duration = SnackbarDuration.Short) }
                                }
                            },
                            // The ratingCleared event below offers Undo.
                            onClearRating = {
                                playing?.let { state -> nowPlayingViewModel.clearRating(state.songId, state.rating) }
                            },
                            onTogglePanel = {
                                if (panelOpen) onPanelOpenChange(false) else onOpenNowPlaying()
                            },
                            onFocus = { controls.focusOpen = !controls.focusOpen },
                            onQueue = { showQueue = true },
                            onDevices = {
                                nowPlayingViewModel.refreshDevices()
                                showDevices = true
                            },
                            onNote = onWriteNote,
                            onSetPlayMode = nowPlayingViewModel::setPlayMode,
                            onVolumeChange = systemVolume::set,
                            onToggleMute = systemVolume::toggleMute,
                            onOpenAlbum = {
                                playing?.albumId?.let { onOpenRoute(DetailPaneRoute.Album(it)) }
                            },
                            onRingClick = {
                                snackbarScope.launch {
                                    snackbarHostState.showSnackbar(ringHint, duration = SnackbarDuration.Short)
                                }
                            },
                        ),
                    )
                }
            },
        )
    }

    val state = playing
    if (showQueue && state != null) {
        QueueSheet(
            queue = state.queue,
            currentIndex = state.currentQueueIndex,
            upcoming = state.upcomingQueue,
            activityContext = state.activityContext,
            isPlaying = state.isPlaying,
            edit = state.queueEdit,
            shuffling = state.playMode.shuffle,
            onItemClick = { index ->
                nowPlayingViewModel.skipToQueueItem(index)
                showQueue = false
            },
            editor = remember(nowPlayingViewModel) {
                QueueEditActions(
                    onMove = nowPlayingViewModel::moveQueueItem,
                    onRemove = nowPlayingViewModel::removeQueueItem,
                    onClearQueued = nowPlayingViewModel::clearUserQueue,
                )
            },
            onDismiss = { showQueue = false },
        )
    }
    if (showDevices) {
        DevicesSheet(
            providerId = devicesState.providerId,
            devices = devicesState.devices.localizedForSheet(),
            loading = devicesState.loading,
            busyDeviceId = devicesState.busyDeviceId,
            errorMessage = devicesState.errorMessage?.asString(),
            onRefresh = nowPlayingViewModel::refreshDevices,
            onSelect = nowPlayingViewModel::selectDevice,
            onDismiss = { showDevices = false },
        )
    }
}

/** Home edit mode's [Undo | Add] [Done], in the bar's place while Home is being edited. */
@Composable
private fun HomeEditBarActions(pose: BarEditPose) {
    val slot = pose.leftSlot()
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YoinFilledTonalButton(
            onClick = pose.onLeftSlotClick,
            enabled = slot != BarEditLeftSlot.UndoDisabled,
            modifier = Modifier.handPointer(slot != BarEditLeftSlot.UndoDisabled),
        ) {
            Icon(
                imageVector = if (slot == BarEditLeftSlot.Add) YoinSymbols.Add else YoinSymbols.Undo,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(
                    if (slot == BarEditLeftSlot.Add) R.string.cmp_bar_label_add else R.string.cmp_bar_label_undo,
                ),
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        YoinButton(onClick = pose.onDone, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Check, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.cmp_bar_label_done),
                modifier = Modifier.padding(start = 6.dp),
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}
