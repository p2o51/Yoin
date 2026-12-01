package com.gpo.yoin.ui.library

import com.gpo.yoin.ui.component.shownAlbum
import com.gpo.yoin.ui.component.ProvideFullScreenSearchBarIcons
import com.gpo.yoin.ui.component.pointerPressPreview
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import com.gpo.yoin.data.model.albumNameWithoutVersion
import com.gpo.yoin.ui.component.RowEndBadges
import com.gpo.yoin.ui.component.coverKindTag
import com.gpo.yoin.ui.component.nameWithoutKindSuffix
import com.gpo.yoin.ui.home.WidgetShapeKind
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.gpo.yoin.ui.component.AlbumCard
import com.gpo.yoin.ui.component.AlbumVersionTitle
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.component.releaseKindFilterLabel
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.tips.demoTarget
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import com.gpo.yoin.ui.home.HomeAccountAvatarHold
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.home.HomeAccountHold
import com.gpo.yoin.ui.home.HomeAccountSwitcherHost
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
// VisualizerData intentionally removed: LibraryScreen consumes a
// pre-smoothed playbackSignal from AudioVisualizerManager instead.
import com.gpo.yoin.symbols.YoinSymbols
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.gpo.yoin.ui.detail.ScrapbookFocusRequest
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.data.search.buildSearchPage
import com.gpo.yoin.shared.search.SearchPageBest
import com.gpo.yoin.shared.search.SearchSection
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.NoteSearchHit
import com.gpo.yoin.shared.search.MemoryAttachment
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.CopyDiagnosticsButton
import com.gpo.yoin.ui.component.ExpressiveBackdropArtwork
import com.gpo.yoin.ui.component.ExpressiveBackdropVariant
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressiveMetaPill
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.ExpressiveSectionPanel
import com.gpo.yoin.ui.component.ExpressiveSegmentChip
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.ExpressiveSegmentedTabs
import com.gpo.yoin.ui.component.FastScrollSection
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.durationMetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.SongListItem
import com.gpo.yoin.ui.component.TrackLibraryButton
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinPullToRefreshBox
import com.gpo.yoin.ui.component.expressiveEntrance
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.minimumTouchTarget
import com.gpo.yoin.ui.component.rememberExpressiveEntranceProgress
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.first

private val FloatingBottomGroupContentPaddingBase = 108.dp
private const val MaxAnimatedLibraryItems = 10

@Composable
private fun floatingBottomGroupContentPadding(): Dp =
    // Landscape handsets keep the Button Group in the cutout band (either edge) — the
    // grid only clears the nav bar at the bottom (断点交接 §2.2).
    (
        if (LocalYoinWindowInfo.current.isCompactHeight) {
            LandscapeBottomBreathing
        } else {
            FloatingBottomGroupContentPaddingBase
        }
    ) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

private val LandscapeBottomBreathing = 16.dp

// Albums/Artists grid columns (大屏适配基线).
//
// GridCells.Adaptive resolves count = floor((available + gutter) / (minSize + gutter)),
// with gutter = 12dp. Owner 2026-10-05 (Fold 8 inner screen: "a row shows only
// 5, everything is too big — a phone page shows ~9 covers, the big screen only
// 10"): past Compact the cells stay phone-sized and the COUNT follows the width
// (adaptive-principles: 数量跟宽度走，卡片内部不缩放) — a little under the
// phone's ~118dp Fixed(3) cell, since a big screen is read as a wall, not a
// shelf. Available = width − 64 (32dp gutters): 600 → 5 columns (~98dp),
// 800 (tablet portrait) → 6 (~112), the ~832dp Fold → 7 (~99), 1280 → 11 (~100).
// The canvas is no longer clamped to 720dp either (libraryPageWidth).
private val LibraryGridMinSize = 96.dp

// Landscape handset header: a fixed search pill so the chips keep the row.
private val LibraryLandscapeSearchWidth = 208.dp

// Compact keeps Fixed(3) because it also spans sub-389dp windows (360dp
// handsets, display-size scaling, split-screen narrow) where Adaptive
// would resolve to 2 columns. Medium, Tabletop and Wide share one cell.
//
// A shelf too short to fill the page (owner 2026-11-12) grows its cells
// past Compact: pass [itemCount] and the grid's [viewportHeight]
// (LibrarySparseGrid.kt). Search results keep the usual cells.
@Composable
private fun libraryGridCells(
    itemCount: Int = -1,
    viewportHeight: Dp = Dp.Unspecified,
    leading: Dp = 0.dp,
): GridCells {
    val windowInfo = LocalYoinWindowInfo.current
    // Height first (断点交接 §4): a landscape handset's short window takes
    // ~100dp cells — 6 columns, two whole rows on the first screen — whether
    // its width reads Medium (780) or Wide (844).
    if (windowInfo.isCompactHeight) return GridCells.Adaptive(minSize = LibraryGridLandscapeMinSize)
    return when (windowInfo.layoutMode) {
        LayoutMode.Compact -> GridCells.Fixed(3)
        LayoutMode.Medium, LayoutMode.Tabletop, LayoutMode.Wide ->
            if (itemCount > 0 && viewportHeight.isSpecified) {
                LibrarySparseCells(LibraryGridMinSize, itemCount, viewportHeight, leading)
            } else {
                GridCells.Adaptive(minSize = LibraryGridMinSize)
            }
    }
}

// Landscape handset cell (LibLandscape: ~100–108dp → 6 columns at 844).
private val LibraryGridLandscapeMinSize = 100.dp

// 宽度策略:Compact 走原 yoinPageContentWidth 限宽链(手机上本来就是
// no-op);Compact 以上(Medium / Tabletop / Wide)不再夹 720dp —— 内容铺满
// 画布,外加 16dp 把子项自带的 16dp 页边抬成 32dp gutter(Wide 自 2026-07-28
// A-prime 起如此;Medium 自 2026-10-05 owner 密度反馈起跟上,网格按宽度
// 加列,见 LibraryGridMinSize)。LayoutMode 读的是本页所在的列(适配原则 1)。
private fun Modifier.libraryPageWidth(fillCanvas: Boolean): Modifier =
    if (fillCanvas) {
        padding(horizontal = LibraryCanvasGutter)
    } else {
        yoinPageContentWidth()
    }

// What libraryPageWidth adds outside the content past Compact; the fast
// scroller reaches across it to hug the page's edge.
private val LibraryCanvasGutter = 16.dp

@Composable
private fun rememberLibraryItemEntrance(
    key: Any,
    index: Int,
    delayStepMillis: Long,
    enabled: Boolean = true,
): Float {
    if (!enabled || index >= MaxAnimatedLibraryItems) {
        return 1f
    }
    return rememberExpressiveEntranceProgress(
        key = key,
        delayMillis = index * delayStepMillis,
    )
}

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    activeSongId: String? = null,
    isPlaying: Boolean = false,
    onNavigateToSettings: () -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSongClick: (Track) -> Unit,
    onFavoriteSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit = { track, _, _ ->
        onSongClick(track)
    },
    // Songs-tab rows only: the tapped row plus the whole list it sits in, so
    // the list plays on from there. Search and Favorites keep their own.
    onSongsListClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit = { track, _, _ ->
        onSongClick(track)
    },
    // Search's song rows: the tapped row plus the songs found with it, which play on from there.
    onSearchSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit = { track, _, _ ->
        onSongClick(track)
    },
    // A note found by search: its song from where the note was written ([track] = the song returned, if any).
    onSearchNoteClick: (note: NoteSearchHit, track: Track?) -> Unit = { _, track -> track?.let(onSongClick) },
    // A memory found by search on an album only the ledger knows (perhaps another account's): its scrapbook.
    onSearchLedgerAlbumClick: (MemoryLedgerAlbum) -> Unit = {},
    // [leave]: run before the song's menu opens another page (Wide search collapses first, as a result tap does).
    onSongLongClick: (song: Track, leave: () -> Unit) -> Unit = { _, _ -> },
    // The Wide shell opens results as its detail column, BEHIND the
    // full-window search dialog: a result tap must collapse the search (the
    // query is kept) so the page it opened is seen.
    collapseSearchOnOpen: Boolean = false,
    modifier: Modifier = Modifier,
    // Home's account switcher, behind the header avatar (null = the plain Settings gear).
    accountSwitcher: AccountSwitcherViewModel? = null,
) {
    val uiState by viewModel.uiState.collectAsState()
    val notedSongIds by viewModel.notedSongIds.collectAsState()
    val trackLibraryStates by viewModel.trackLibraryStates.collectAsState()
    val workingLibraryTrackIds by viewModel.workingLibraryTrackIds.collectAsState()
    val copyResources = LocalContext.current.resources
    SideEffect { viewModel.updateCopyResources(copyResources) }
    // Library is on screen: the view it shows loads now if it hasn't (All's
    // albums and playlists wait for this, not the app's cold start).
    val isContent = uiState is LibraryUiState.Content
    val shownTab = (uiState as? LibraryUiState.Content)?.selectedTab
    LaunchedEffect(isContent, shownTab) {
        if (isContent) viewModel.ensureSelectedTabLoaded()
    }
    // Recents re-sort only as Library comes into view, never under the user.
    val inView = rememberLibraryInView(onShown = viewModel::onLibraryShown)
    // What Library opens counts for Recents by the id Library lists it under.
    val openArtist = remember(viewModel, onArtistClick) {
        { id: String ->
            viewModel.recordOpened(LibraryOpenKind.Artist, id)
            onArtistClick(id)
        }
    }
    val openAlbum = remember(viewModel, onAlbumClick) {
        { id: String ->
            viewModel.recordOpened(LibraryOpenKind.Album, id)
            onAlbumClick(id)
        }
    }
    val openPlaylist = remember(viewModel, onPlaylistClick) {
        { id: String ->
            viewModel.recordOpened(LibraryOpenKind.Playlist, id)
            onPlaylistClick(id)
        }
    }
    // A search result counts only in the library's own scope (recordOpened).
    val openSearchArtist = remember(viewModel, onArtistClick) {
        { id: String ->
            viewModel.recordOpened(LibraryOpenKind.Artist, id, fromSearch = true)
            onArtistClick(id)
        }
    }
    val openSearchAlbum = remember(viewModel, onAlbumClick) {
        { id: String ->
            viewModel.recordOpened(LibraryOpenKind.Album, id, fromSearch = true)
            onAlbumClick(id)
        }
    }
    val openSearchPlaylist = remember(viewModel, onPlaylistClick) {
        { id: String ->
            viewModel.recordOpened(LibraryOpenKind.Playlist, id, fromSearch = true)
            onPlaylistClick(id)
        }
    }
    var searchCollapseTrigger by remember { mutableStateOf(0L) }
    LaunchedEffect(viewModel) {
        viewModel.searchNavigations.collect { navigation ->
            searchCollapseTrigger += 1L
            when (navigation) {
                is LibrarySearchNavigation.OpenAlbum -> openSearchAlbum(navigation.id.toString())
                is LibrarySearchNavigation.OpenArtist -> openSearchArtist(navigation.id.toString())
                is LibrarySearchNavigation.OpenPlaylist -> openSearchPlaylist(navigation.id.toString())
            }
        }
    }

    // The account in use in the header's corner, as on Home (owner 2026-10-13:
    // 资料库也要显示当前的账号). Same card, minus Home's own Edit Home.
    HomeAccountSwitcherHost(
        accountSwitcher = accountSwitcher,
        onNavigateToSettings = onNavigateToSettings,
        onEditHome = null,
    ) { account ->
        // A switch begun here sends Library to Loading and back: a stand-in holds
        // the avatar's spot from the tap until the page is back under it (Home's
        // HomeAccountHold), so the avatar never blinks out.
        val avatarHold = remember { HomeAccountHold() }
        LaunchedEffect(account.switchPending) {
            if (account.switchPending) avatarHold.begin()
        }
        val holdingAvatar = account.switchPending || avatarHold.latched
        val currentUiState by rememberUpdatedState(uiState)
        val currentPending by rememberUpdatedState(account.switchPending)
        val holdFadeSpec = YoinMotion.defaultEffectsSpec<Float>()
        LaunchedEffect(avatarHold.generation) {
            if (avatarHold.generation == 0) return@LaunchedEffect
            avatarHold.fade.snapTo(1f)
            snapshotFlow { currentPending }.first { !it }
            // The page under it: back with its header, or an error page (no header).
            val page = snapshotFlow { currentUiState }.first { it !is LibraryUiState.Loading }
            when {
                avatarHold.abandoned -> Unit
                page is LibraryUiState.Content -> avatarHold.handBack(holdFadeSpec)
                else -> avatarHold.fadeAway(holdFadeSpec)
            }
            avatarHold.release()
        }
        val accountButton: (@Composable (Modifier) -> Unit)? = account.account?.let { card ->
            { buttonModifier ->
                HomeAccountButton(
                    card = card,
                    onClick = account.onOpen,
                    hidden = account.windowUp || (holdingAvatar && !avatarHold.headerAvatarBack),
                    onAvatarPositioned = account.onAnchor,
                    needsReconnect = account.needsReconnect,
                    quickSwitch = account.quickSwitch,
                    modifier = buttonModifier,
                )
            }
        }
        Box(modifier = modifier.then(inView)) {
            LibraryContent(
                uiState = uiState,
                activeSongId = activeSongId,
                isPlaying = isPlaying,
                notedSongIds = notedSongIds,
                trackLibraryStates = trackLibraryStates,
                workingLibraryTrackIds = workingLibraryTrackIds,
                onTabSelected = viewModel::selectTab,
                onPlaylistsByYouChange = viewModel::selectPlaylistsByYou,
                onSortSelected = viewModel::selectSort,
                onSearchScopeSelected = viewModel::selectSearchScope,
                onSearchFilterSelected = viewModel::selectSearchFilter,
                onSearchQueryChanged = viewModel::search,
                onSearchSubmitted = viewModel::submitSearch,
                onClearSearch = viewModel::clearSearch,
                onRetrySearch = viewModel::retrySearch,
                onLoadMoreSearch = viewModel::loadMoreSearchResults,
                onReshuffleSongs = viewModel::reshuffleSongs,
                onLoadMoreSongs = viewModel::loadMoreSongs,
                onNavigateToSettings = onNavigateToSettings,
                onArtistClick = openArtist,
                onAlbumClick = openAlbum,
                onPlaylistClick = openPlaylist,
                onSearchArtistClick = openSearchArtist,
                onSearchAlbumClick = openSearchAlbum,
                onSearchPlaylistClick = openSearchPlaylist,
                onSongClick = onSongClick,
                onFavoriteSongClick = onFavoriteSongClick,
                onSongsListClick = onSongsListClick,
                onSearchSongClick = onSearchSongClick,
                onSearchNoteClick = onSearchNoteClick,
                onSearchLedgerAlbumClick = onSearchLedgerAlbumClick,
                onSongLongClick = onSongLongClick,
                collapseSearchOnOpen = collapseSearchOnOpen,
                searchCollapseTrigger = searchCollapseTrigger,
                onAddSongToLibrary = viewModel::addSongToLibrary,
                onCreatePlaylist = viewModel::createPlaylist,
                onRetry = viewModel::refresh,
                onRefresh = viewModel::pullRefresh,
                coverArtUrlBuilder = viewModel::buildCoverArtUrl,
                headerAction = accountButton,
                modifier = Modifier.fillMaxSize(),
            )
            HomeAccountAvatarHold(
                hold = avatarHold,
                holding = holdingAvatar,
                card = account.account,
                anchor = account.anchor,
                anchorLive = uiState is LibraryUiState.Content,
                shown = !account.windowUp,
                landed = account.landed,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
fun LibraryContent(
    uiState: LibraryUiState,
    activeSongId: String? = null,
    isPlaying: Boolean = false,
    notedSongIds: Set<String> = emptySet(),
    trackLibraryStates: Map<MediaId, LibraryMembership> = emptyMap(),
    workingLibraryTrackIds: Set<MediaId> = emptySet(),
    onTabSelected: (LibraryTab) -> Unit,
    onPlaylistsByYouChange: (Boolean) -> Unit = {},
    onSortSelected: (view: LibraryTab, sort: LibrarySort) -> Unit = { _, _ -> },
    onSearchScopeSelected: (LibrarySearchScope) -> Unit = {},
    onSearchFilterSelected: (LibrarySearchFilter) -> Unit = {},
    onSearchQueryChanged: (String) -> Unit,
    onSearchSubmitted: (String) -> Unit = onSearchQueryChanged,
    onClearSearch: () -> Unit,
    onRetrySearch: () -> Unit = {},
    // A search type's next page, where the service has more (SearchResults.more).
    onLoadMoreSearch: () -> Unit = {},
    onReshuffleSongs: () -> Unit = {},
    // Songs' next page, where it comes a page at a time (LibrarySongsMore).
    onLoadMoreSongs: () -> Unit = {},
    onNavigateToSettings: () -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    // Search results' own opens (LibraryScreen records them only in the library's scope).
    onSearchArtistClick: (String) -> Unit = onArtistClick,
    onSearchAlbumClick: (String) -> Unit = onAlbumClick,
    onSearchPlaylistClick: (String) -> Unit = onPlaylistClick,
    onSongClick: (Track) -> Unit,
    onFavoriteSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit = { track, _, _ ->
        onSongClick(track)
    },
    onSongsListClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit = { track, _, _ ->
        onSongClick(track)
    },
    // Search's song rows: the tapped row plus the songs found with it, which play on from there.
    onSearchSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit = { track, _, _ ->
        onSongClick(track)
    },
    // A note found by search: its song from where the note was written ([track] = the song returned, if any).
    onSearchNoteClick: (note: NoteSearchHit, track: Track?) -> Unit = { _, track -> track?.let(onSongClick) },
    // A memory found by search on an album only the ledger knows (perhaps another account's): its scrapbook.
    onSearchLedgerAlbumClick: (MemoryLedgerAlbum) -> Unit = {},
    collapseSearchOnOpen: Boolean = false,
    searchCollapseTrigger: Long = 0L,
    onSongLongClick: (song: Track, leave: () -> Unit) -> Unit = { _, _ -> },
    onAddSongToLibrary: (Track) -> Unit = {},
    onCreatePlaylist: (name: String) -> Unit = {},
    onRetry: () -> Unit,
    // A pull on the view shown reads it again; null = no pull (previews, the tip page's demo).
    onRefresh: (() -> Unit)? = null,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
    // The header's corner control (the account avatar); null = the Settings gear.
    headerAction: (@Composable (Modifier) -> Unit)? = null,
    // The All view's grid: the tip page's demo scrolls it on cue.
    allGridState: LazyGridState? = null,
) {
    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        val haptics = rememberYoinHaptics()
        ExpressivePageBackground(modifier = modifier) {
            // contentKey = state class: only Loading/Error/Content changes
            // cross-fade — Content-to-Content data updates recompose in place.
            AnimatedContent(
                targetState = uiState,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                contentKey = { it::class },
                label = "libraryState",
                modifier = Modifier.fillMaxSize(),
            ) { state ->
                when (state) {
                    is LibraryUiState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            YoinLoadingIndicator()
                        }
                    }

                    is LibraryUiState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = state.message.asString(),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TextButton(
                                        onClick = {
                                            haptics.performReject()
                                            onRetry()
                                        },
                                        modifier = Modifier.handPointer(),
                                    ) {
                                        Text(stringResource(R.string.library_error_retry))
                                    }
                                    TextButton(
                                        onClick = {
                                            haptics.performContextClick()
                                            onNavigateToSettings()
                                        },
                                        modifier = Modifier.handPointer(),
                                    ) {
                                        Text(stringResource(R.string.library_error_settings))
                                    }
                                }
                                state.diagnostics?.let { CopyDiagnosticsButton(report = it) }
                            }
                        }
                    }

                    is LibraryUiState.Content -> {
                        LibraryContentBody(
                            state = state,
                            activeSongId = activeSongId,
                            isPlaying = isPlaying,
                            notedSongIds = notedSongIds,
                            trackLibraryStates = trackLibraryStates,
                            workingLibraryTrackIds = workingLibraryTrackIds,
                            onTabSelected = onTabSelected,
                            onPlaylistsByYouChange = onPlaylistsByYouChange,
                            onSortSelected = onSortSelected,
                            onSearchScopeSelected = onSearchScopeSelected,
                            onSearchFilterSelected = onSearchFilterSelected,
                            onSearchQueryChanged = onSearchQueryChanged,
                            onSearchSubmitted = onSearchSubmitted,
                            onClearSearch = onClearSearch,
                            onRetrySearch = onRetrySearch,
                            onLoadMoreSearch = onLoadMoreSearch,
                            onReshuffleSongs = onReshuffleSongs,
                            onLoadMoreSongs = onLoadMoreSongs,
                            onNavigateToSettings = onNavigateToSettings,
                            onArtistClick = onArtistClick,
                            onAlbumClick = onAlbumClick,
                            onPlaylistClick = onPlaylistClick,
                            onSearchArtistClick = onSearchArtistClick,
                            onSearchAlbumClick = onSearchAlbumClick,
                            onSearchPlaylistClick = onSearchPlaylistClick,
                            onSongClick = onSongClick,
                            onFavoriteSongClick = onFavoriteSongClick,
                            onSongsListClick = onSongsListClick,
                            onSearchSongClick = onSearchSongClick,
                            onSearchNoteClick = onSearchNoteClick,
                            onSearchLedgerAlbumClick = onSearchLedgerAlbumClick,
                            onSongLongClick = onSongLongClick,
                            onAddSongToLibrary = onAddSongToLibrary,
                            onCreatePlaylist = onCreatePlaylist,
                            onRefresh = onRefresh,
                            coverArtUrlBuilder = coverArtUrlBuilder,
                            collapseSearchOnOpen = collapseSearchOnOpen,
                            searchCollapseTrigger = searchCollapseTrigger,
                            headerAction = headerAction,
                            allGridState = allGridState,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryContentBody(
    state: LibraryUiState.Content,
    activeSongId: String? = null,
    isPlaying: Boolean = false,
    notedSongIds: Set<String>,
    trackLibraryStates: Map<MediaId, LibraryMembership>,
    workingLibraryTrackIds: Set<MediaId>,
    onTabSelected: (LibraryTab) -> Unit,
    onPlaylistsByYouChange: (Boolean) -> Unit,
    onSortSelected: (view: LibraryTab, sort: LibrarySort) -> Unit,
    onSearchScopeSelected: (LibrarySearchScope) -> Unit,
    onSearchFilterSelected: (LibrarySearchFilter) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSearchSubmitted: (String) -> Unit = onSearchQueryChanged,
    onClearSearch: () -> Unit,
    onRetrySearch: () -> Unit,
    onLoadMoreSearch: () -> Unit,
    onReshuffleSongs: () -> Unit,
    onLoadMoreSongs: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSearchArtistClick: (String) -> Unit,
    onSearchAlbumClick: (String) -> Unit,
    onSearchPlaylistClick: (String) -> Unit,
    onSongClick: (Track) -> Unit,
    onFavoriteSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSongsListClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSearchSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSearchNoteClick: (note: NoteSearchHit, track: Track?) -> Unit,
    onSearchLedgerAlbumClick: (MemoryLedgerAlbum) -> Unit,
    onSongLongClick: (song: Track, leave: () -> Unit) -> Unit,
    onAddSongToLibrary: (Track) -> Unit,
    onCreatePlaylist: (name: String) -> Unit,
    onRefresh: (() -> Unit)?,
    coverArtUrlBuilder: ((String) -> String)?,
    collapseSearchOnOpen: Boolean = false,
    searchCollapseTrigger: Long = 0L,
    headerAction: (@Composable (Modifier) -> Unit)? = null,
    allGridState: LazyGridState? = null,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()

    // Wide 桌面档(A-prime):LayoutMode 读本页所在列的宽度,列 ≥ 840 才是
    // Wide —— 整窗、或被把手拖宽的 shell 列。
    // Height before width (断点交接 §4): landscape handsets get their own
    // one-row header whatever their width reads.
    val isLandscapePhone = LocalYoinWindowInfo.current.isCompactHeight
    val isDesktopWide = !isLandscapePhone && LocalYoinWindowInfo.current.layoutMode == LayoutMode.Wide
    // Past Compact the page fills its column (libraryPageWidth).
    val fillCanvas = !isLandscapePhone && LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact
    val scrollerEndOverhang = if (fillCanvas) LibraryCanvasGutter else 0.dp
    // Medium (tablet portrait, a 600–839 column): a left-anchored header —
    // the page title, then the pill — instead of the phone's centred pill
    // floating in a band far wider than itself.
    val isMediumHeader = !isLandscapePhone && LocalYoinWindowInfo.current.layoutMode == LayoutMode.Medium

    // One remembered scroll state per tab, hoisted above the tab
    // AnimatedContent: exited tab content is disposed, so a lazy state
    // created inside a tab body would reset and returning to that tab
    // would land back at the top instead of where the user left off.
    val allGrid = allGridState ?: rememberLazyGridState()
    val artistsGridState = rememberLazyGridState()
    val albumsGridState = rememberLazyGridState()
    val songsListState = rememberLazyListState()
    // Songs' first row as last shown, beside its state: a new like at the head lands in sight.
    val songsHead = remember { LibraryListHead() }
    val playlistsListState = rememberLazyListState()
    val favoritesListState = rememberLazyListState()

    // M3 Expressive Search. The collapsed bar lives in the page header; tapping
    // it morphs the input into a full-screen results surface (the official
    // SearchBarState animation + predictive-back). The new InputField is driven
    // by a TextFieldState, which we bridge to the existing debounced
    // viewModel.search()/clearSearch() so the data layer is untouched.
    val searchBarState = rememberSearchBarState()
    val textFieldState = rememberTextFieldState(state.searchQuery)
    val expanded = searchBarState.targetValue == SearchBarValue.Expanded
    // Search keeps its own scroll positions, one per (query, scope, filter).
    // They key on the query and scope the SHOWN results answer, which trail
    // the typed query until its results land: typing doesn't throw the old
    // list back to the top a beat before it is replaced.
    val searchScrollMemory = remember { LibrarySearchScrollMemory() }
    val searchResultsAnchor = remember(state.searchResults) { state.searchQuery to state.searchScope }
    // A blank query ends the search, and its positions with it.
    LaunchedEffect(state.searchQuery) { searchScrollMemory.onSearchQuery(state.searchQuery) }

    // Queries the field sent that the VM may still echo back, late. Plain set,
    // not state: only these two effects touch it.
    val sentQueries = remember { mutableSetOf<String>() }
    var activeRewrite by remember { mutableStateOf<SearchLinkRewrite?>(null) }
    val rewriteProgress = remember { Animatable(1f) }
    val reducedMotion = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val rewriteSpec = YoinMotion.slowEffectsSpec<Float>(YoinMotionRole.Expressive)
    // Field text → debounced VM search (mirrors the old per-keystroke onValueChange).
    LaunchedEffect(Unit) {
        snapshotFlow { textFieldState.text.toString() }
            .collect { query ->
                val ongoing = activeRewrite
                if (ongoing != null && query != ongoing.fromQuery && query != ongoing.toQuery) {
                    activeRewrite = null
                    rewriteProgress.snapTo(1f)
                }
                sentQueries += query
                onSearchQueryChanged(query)
            }
    }
    // External query resets (clear / link rewrite) → field, so the two never drift apart. A
    // late echo of an earlier keystroke is NOT a reset: writing it back ate
    // characters while typing ("you seem pretty sad" → "yo sem prtt sd",
    // device QA 2026-10-05).
    LaunchedEffect(state.searchQuery) {
        val query = state.searchQuery
        when (searchFieldSync(query, textFieldState.text.toString(), sentQueries)) {
            SearchFieldSync.InSync -> sentQueries.clear()
            SearchFieldSync.LateEcho -> Unit
            SearchFieldSync.ExternalReset -> {
                sentQueries.clear()
                textFieldState.setTextAndPlaceCursorAtEnd(query)
            }
        }
    }
    // Animate the pasted/submitted music URL morphing into readable keywords.
    LaunchedEffect(state.searchLinkRewrite?.id, reducedMotion) {
        val rewrite = state.searchLinkRewrite
        if (rewrite == null || reducedMotion || rewrite.fromQuery == rewrite.toQuery) {
            activeRewrite = null
            rewriteProgress.snapTo(1f)
            return@LaunchedEffect
        }
        activeRewrite = rewrite
        rewriteProgress.snapTo(0f)
        rewriteProgress.animateTo(targetValue = 1f, animationSpec = rewriteSpec)
        activeRewrite = null
    }
    // A focus request from elsewhere (e.g. a "search" shortcut) opens the bar.
    var handledFocusRequestId by remember { mutableStateOf(0L) }
    LaunchedEffect(state.searchFocusRequestId) {
        val requestId = state.searchFocusRequestId
        if (requestId <= 0L) {
            handledFocusRequestId = 0L
        } else if (requestId > handledFocusRequestId) {
            handledFocusRequestId = requestId
            // Wait a frame so freshly mounted SearchBar pills have laid out before animating open.
            withFrameNanos { }
            searchBarState.animateToExpanded()
        }
    }
    // Auto-run Open in Yoin / link-morph searches shouldn't leave the soft keyboard over results.
    var handledHideKeyboardId by remember { mutableStateOf(0L) }
    var pendingHideKeyboard by remember { mutableStateOf(false) }
    var inputFocusTick by remember { mutableStateOf(0) }
    LaunchedEffect(state.searchHideKeyboardRequestId) {
        val requestId = state.searchHideKeyboardRequestId
        if (requestId <= 0L) {
            handledHideKeyboardId = 0L
            pendingHideKeyboard = false
        } else if (requestId > handledHideKeyboardId) {
            handledHideKeyboardId = requestId
            pendingHideKeyboard = true
        }
    }
    // Collapsing the bar (back gesture / close) leaves the search context —
    // the query and the type filter — except when a result opened the Wide
    // shell's detail column, which keeps both for the way back.
    var keepQueryOnCollapse by remember { mutableStateOf(false) }
    var wasSearchExpanded by remember { mutableStateOf(searchBarState.currentValue != SearchBarValue.Collapsed) }
    LaunchedEffect(searchBarState.currentValue) {
        if (searchBarState.currentValue != SearchBarValue.Collapsed) {
            wasSearchExpanded = true
        } else if (wasSearchExpanded) {
            wasSearchExpanded = false
            pendingHideKeyboard = false
            if (keepQueryOnCollapse) {
                keepQueryOnCollapse = false
            } else if (
                state.searchQuery.isNotBlank() ||
                state.searchFilter != LibrarySearchFilter.All ||
                state.searchUnresolvedUrl != null
            ) {
                onClearSearch()
            }
        }
    }
    val leaveSearch: () -> Unit = {
        if (collapseSearchOnOpen && searchBarState.currentValue == SearchBarValue.Expanded) {
            keepQueryOnCollapse = true
            scope.launch { searchBarState.animateToCollapsed() }
        }
    }
    LaunchedEffect(searchCollapseTrigger) {
        if (searchCollapseTrigger > 0L && collapseSearchOnOpen && searchBarState.currentValue == SearchBarValue.Expanded) {
            keepQueryOnCollapse = false
            searchBarState.animateToCollapsed()
        }
    }
    val fromSearch: ((String) -> Unit) -> (String) -> Unit = { open ->
        { id ->
            leaveSearch()
            open(id)
        }
    }

    val inputField: @Composable () -> Unit = {
        val rewrite = activeRewrite
        val animatingRewrite = rewrite != null
        val defaultInputColors = SearchBarDefaults.inputFieldColors()
        val inputColors = if (animatingRewrite) {
            SearchBarDefaults.inputFieldColors(
                focusedTextColor = Color.Transparent,
                unfocusedTextColor = Color.Transparent,
                cursorColor = Color.Transparent,
            )
        } else {
            defaultInputColors
        }
        Box(
            modifier = Modifier.onFocusChanged { focusState ->
                if (focusState.hasFocus && pendingHideKeyboard) {
                    inputFocusTick += 1
                }
            },
        ) {
            SearchBarDefaults.InputField(
                textFieldState = textFieldState,
                searchBarState = searchBarState,
                onSearch = { onSearchSubmitted(it) },
                placeholder = { Text(state.searchScope.placeholder()) },
                colors = inputColors,
                leadingIcon = {
                    if (expanded) {
                        IconButton(
                            onClick = {
                                haptics.performTick()
                                scope.launch { searchBarState.animateToCollapsed() }
                            },
                            modifier = Modifier.handPointer(),
                        ) {
                            Icon(
                                imageVector = YoinSymbols.Back,
                                contentDescription = stringResource(R.string.library_cd_close_search),
                            )
                        }
                    } else {
                        Icon(imageVector = YoinSymbols.Search, contentDescription = null)
                    }
                },
                trailingIcon = {
                    if (state.isSearching) {
                        YoinLoadingIndicator(modifier = Modifier.size(18.dp), size = 18.dp)
                    } else if (textFieldState.text.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                haptics.performTick()
                                textFieldState.setTextAndPlaceCursorAtEnd("")
                            },
                            modifier = Modifier.handPointer(),
                        ) {
                            Icon(
                                imageVector = YoinSymbols.Close,
                                contentDescription = stringResource(R.string.library_cd_clear_search),
                            )
                        }
                    }
                },
            )
            if (rewrite != null) {
                SearchLinkRewriteText(
                    fromQuery = rewrite.fromQuery,
                    toQuery = rewrite.toQuery,
                    progress = rewriteProgress.value,
                    modifier = Modifier
                        .matchParentSize()
                        .padding(start = 52.dp, end = 48.dp),
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 大屏限宽:夹的是内容列(搜索 pill、chips、各 tab 网格/列表共享
            // 一个边缘);ExpressivePageBackground 留在上层全出血。Wide 桌面
            // 档不夹、铺满 —— 见 libraryPageWidth。
            .then(if (isLandscapePhone) Modifier else Modifier.libraryPageWidth(fillCanvas)),
    ) {
        if (isLandscapePhone) {
            // Landscape handset (LibLandscape): ONE header row — search pill
            // 208 · chips (scrolling) · settings — and no title: the Button
            // Group in the cutout band already says Library.
            LibraryWideHeaderRow(
                searchBarState = searchBarState,
                inputField = inputField,
                tabs = state.availableTabs,
                selectedTab = state.selectedTab,
                onTabSelected = onTabSelected,
                playlistsByYou = state.playlistsByYou,
                onPlaylistsByYouChange = onPlaylistsByYouChange,
                onNavigateToSettings = onNavigateToSettings,
                headerAction = headerAction,
                showTitle = false,
                searchMaxWidth = LibraryLandscapeSearchWidth,
                horizontalPadding = 16.dp,
                topPadding = 8.dp,
            )
        } else if (isDesktopWide) {
            // 桌面头排:标题、搜索 pill、tab chips、settings 一行左对齐排开。
            // pill 绑的还是同一个 searchBarState —— 点击照旧 morph 进下面的
            // ExpandedFullScreenSearchBar,预测性返回不变。
            LibraryWideHeaderRow(
                searchBarState = searchBarState,
                inputField = inputField,
                tabs = state.availableTabs,
                selectedTab = state.selectedTab,
                onTabSelected = onTabSelected,
                playlistsByYou = state.playlistsByYou,
                onPlaylistsByYouChange = onPlaylistsByYouChange,
                onNavigateToSettings = onNavigateToSettings,
                headerAction = headerAction,
            )
        } else if (isMediumHeader) {
            // [Library][pill ———][settings]; the chips keep their own row
            // below (a Medium column is too narrow for all of it in one).
            LibraryWideHeaderRow(
                searchBarState = searchBarState,
                inputField = inputField,
                tabs = state.availableTabs,
                selectedTab = state.selectedTab,
                onTabSelected = onTabSelected,
                onNavigateToSettings = onNavigateToSettings,
                headerAction = headerAction,
                showChips = false,
                titleStyle = MaterialTheme.typography.headlineLarge,
                topPadding = 8.dp,
            )
        } else {
            AppBarWithSearch(
                state = searchBarState,
                inputField = inputField,
                // Transparent app-bar band (drops the tonal/shadow elevation seam)
                // over the ExpressivePageBackground gradient. The pill itself is a
                // step BRIGHTER than the page's top stop: surfaceContainer matched
                // the gradient exactly and the pill dissolved into the background
                // (design review: 对比度太低) — surfaceContainerHighest stays in the
                // surface family but reads as a control.
                colors = SearchBarDefaults.appBarWithSearchColors(
                    appBarContainerColor = Color.Transparent,
                    scrolledAppBarContainerColor = Color.Transparent,
                    searchBarColors = SearchBarDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                    scrolledSearchBarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
                actions = {
                    if (headerAction != null) {
                        headerAction(Modifier)
                    } else {
                        IconButton(
                            onClick = {
                                haptics.performContextClick()
                                onNavigateToSettings()
                            },
                            modifier = Modifier.minimumTouchTarget().handPointer(),
                        ) {
                            Icon(
                                imageVector = YoinSymbols.Settings,
                                contentDescription = stringResource(R.string.library_cd_settings),
                            )
                        }
                    }
                },
            )
        }

        // Browse (collapsed): filter chips + the per-tab grid/list. No column
        // padding here — every child carries its own 16dp so the chips, the
        // grid covers, the list rows and the search pill all share ONE left
        // edge (the old outer 16dp stacked with the children's 16dp into a
        // misaligned 32dp).
        // Tight 4dp under the chips: items dissolve into the seam instead of
        // being cut at it, so the fixed gap no longer has to hide a hard edge.
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Wide 桌面档与手机横屏的 chips 已并进头排,这里不再重复渲染一份。
            if (!isDesktopWide && !isLandscapePhone) {
                LibraryFilterChips(
                    tabs = state.availableTabs,
                    selectedTab = state.selectedTab,
                    onTabSelected = onTabSelected,
                    playlistsByYou = state.playlistsByYou,
                    onPlaylistsByYouChange = onPlaylistsByYouChange,
                )
            }
            // A pull on any view reads that view again (iOS's .refreshable). The
            // views never move for it: the indicator alone comes down from under
            // this box's top edge, the same line their items dissolve into
            // (seamDissolveViewport), so at rest the seam has nothing to cut and
            // the fixed header and chips above stay as they are.
            YoinPullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = {
                    haptics.performTick()
                    onRefresh?.invoke()
                },
                enabled = onRefresh != null,
                modifier = Modifier.weight(1f),
            ) {
                val tabSizeSpec = YoinMotion.spatialSpring<IntSize>()
                AnimatedContent(
                    targetState = state.selectedTab,
                    // Unclipped: every view fills this box, so there is no size
                    // change to clip, and the fast scroller's handle reaches
                    // past the box across the page gutter (LibraryGridFastScroller)
                    // — a clipped cross-fade would cut it to a sliver. The fades
                    // draw each view through a layer of the view's own size, which
                    // clips just the same: so each view spans the gutter too
                    // (overhangEnd), and keeps its content off it with padding.
                    transitionSpec = {
                        (
                            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                            ) using SizeTransform(clip = false) { _, _ -> tabSizeSpec }
                    },
                    label = "tabContent",
                    modifier = Modifier
                        .fillMaxSize()
                        .overhangEnd(scrollerEndOverhang),
                ) { tab ->
                    // Each view's order and the orders it offers; under two, no sort row.
                    val sort = state.sorts[tab]
                    val sortOptions = state.sortOptions[tab].orEmpty()
                    val sortRow = remember(tab, sort, sortOptions, onSortSelected) {
                        LibrarySortRowSpec(
                            sort = sort,
                            options = sortOptions,
                            onSortSelected = { picked -> onSortSelected(tab, picked) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(LIBRARY_VIEW_TAG)
                            .padding(end = scrollerEndOverhang)
                    ) {
                        when (tab) {
                            LibraryTab.All -> AllTabContent(
                                items = state.allItems,
                                gridState = allGrid,
                                sortRow = sortRow,
                                scrollSections = state.scrollSections[tab].orEmpty(),
                                scrollerEndOverhang = scrollerEndOverhang,
                                onArtistClick = onArtistClick,
                                onAlbumClick = onAlbumClick,
                                onPlaylistClick = onPlaylistClick,
                                coverArtUrlBuilder = coverArtUrlBuilder
                            )
                            LibraryTab.Artists -> ArtistsTabContent(
                                artists = state.artists,
                                gridState = artistsGridState,
                                sortRow = sortRow,
                                scrollSections = state.scrollSections[tab].orEmpty(),
                                scrollerEndOverhang = scrollerEndOverhang,
                                onArtistClick = onArtistClick,
                                coverArtUrlBuilder = coverArtUrlBuilder,
                            )
                            LibraryTab.Albums -> AlbumsTabContent(
                                albums = state.albums,
                                gridState = albumsGridState,
                                sortRow = sortRow,
                                scrollSections = state.scrollSections[tab].orEmpty(),
                                scrollerEndOverhang = scrollerEndOverhang,
                                onAlbumClick = onAlbumClick,
                                coverArtUrlBuilder = coverArtUrlBuilder,
                            )
                            LibraryTab.Songs -> SongsTabContent(
                                songs = state.songs,
                                listState = songsListState,
                                head = songsHead,
                                activeSongId = activeSongId,
                                isPlaying = isPlaying,
                                notedSongIds = notedSongIds,
                                onSongClick = onSongsListClick,
                                onSongLongClick = { song -> onSongLongClick(song) {} },
                                onReshuffle = onReshuffleSongs,
                                canReshuffle = state.canReshuffleSongs,
                                more = state.songsMore,
                                onLoadMore = onLoadMoreSongs,
                                coverArtUrlBuilder = coverArtUrlBuilder,
                            )
                            LibraryTab.Playlists -> PlaylistsTabContent(
                                playlists = remember(state.playlists, state.playlistsByYou) {
                                    shownPlaylists(state.playlists, state.playlistsByYou)
                                },
                                listState = playlistsListState,
                                sortRow = sortRow,
                                onPlaylistClick = onPlaylistClick,
                                onCreatePlaylist = onCreatePlaylist.takeIf { state.canCreatePlaylists },
                                coverArtUrlBuilder = coverArtUrlBuilder,
                            )
                            LibraryTab.Favorites -> FavoritesTabContent(
                                favorites = state.favorites,
                                listState = favoritesListState,
                                activeSongId = activeSongId,
                                isPlaying = isPlaying,
                                notedSongIds = notedSongIds,
                                onArtistClick = onArtistClick,
                                onAlbumClick = onAlbumClick,
                                onSongClick = onSongClick,
                                onFavoriteSongClick = onFavoriteSongClick,
                                onSongLongClick = { song -> onSongLongClick(song) {} },
                                coverArtUrlBuilder = coverArtUrlBuilder,
                            )
                        }
                    }
                }
            }
        }
    }

    // Expanded: the full-screen search surface (scope chips + live results).
    // Edge-to-edge like every page: the surface keeps the status bar and the
    // cutouts clear (and yields to the keyboard), but NOT the bottom — the
    // results list runs under the gesture bar with its own bottom padding
    // instead of stopping on a hard inset line above it.
    ProvideFullScreenSearchBarIcons {
        ExpandedFullScreenSearchBar(
            state = searchBarState,
            inputField = inputField,
            windowInsets = {
                WindowInsets.safeDrawing
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    .union(WindowInsets.ime)
            },
        ) {
            // Full bleed, unlike the results column below: the chips rest on the
            // results' left edge and scroll out under the surface's edges.
            // A non-editable focus target inside the Search dialog holds focus while auto-run
            // searches settle so Android View focus search never bounces focus back to InputField.
            val neutralFocus = remember { FocusRequester() }
            val dialogKeyboard = LocalSoftwareKeyboardController.current
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .focusRequester(neutralFocus)
                    .focusable(),
            )
            LaunchedEffect(pendingHideKeyboard, searchBarState.currentValue, inputFocusTick) {
                if (pendingHideKeyboard && searchBarState.currentValue == SearchBarValue.Expanded) {
                    withFrameNanos { }
                    neutralFocus.requestFocus()
                    dialogKeyboard?.hide()
                }
            }
            LaunchedEffect(pendingHideKeyboard, searchBarState.currentValue) {
                if (pendingHideKeyboard && searchBarState.currentValue == SearchBarValue.Expanded) {
                    delay(350L)
                    withFrameNanos { }
                    neutralFocus.requestFocus()
                    dialogKeyboard?.hide()
                    pendingHideKeyboard = false
                }
            }
            LibrarySearchFilterRow(
                catalogScope = when {
                    state.canSearchAppleMusicCatalog -> LibrarySearchScope.AppleMusicGlobal
                    state.canSearchSpotifyCatalog -> LibrarySearchScope.SpotifyGlobal
                    else -> null
                },
                selectedScope = state.searchScope,
                onScopeSelected = onSearchScopeSelected,
                filters = state.availableSearchFilters,
                selectedFilter = state.searchFilter,
                onFilterSelected = onSearchFilterSelected,
                fillCanvas = fillCanvas,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            val unresolvedUrl = state.searchUnresolvedUrl?.takeIf { state.searchQuery.isEmpty() }
            if (unresolvedUrl != null) {
                val uriHandler = LocalUriHandler.current
                UnresolvedLinkSearchNote(
                    onOpenInBrowser = { openHttpUrlSafely(uriHandler, unresolvedUrl) },
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .libraryPageWidth(fillCanvas),
                )
            }
            SearchResultsContent(
                searchResults = state.searchResults,
                isSearching = state.isSearching,
                searchError = state.searchError,
                onRetrySearch = onRetrySearch,
                more = searchMoreFor(state.searchResults, state.searchFilter, state.searchPaging),
                onLoadMore = onLoadMoreSearch,
                filter = state.searchFilter,
                resultsQuery = searchResultsAnchor.first,
                resultsScope = searchResultsAnchor.second,
                scrollMemory = searchScrollMemory,
                activeSongId = activeSongId,
                isPlaying = isPlaying,
                notedSongIds = notedSongIds,
                canAddToLibrary = state.canAddToLibrary,
                trackLibraryStates = trackLibraryStates,
                workingLibraryTrackIds = workingLibraryTrackIds,
                libraryActionFeedback = state.libraryActionFeedback,
                onArtistClick = fromSearch(onSearchArtistClick),
                onAlbumClick = fromSearch(onSearchAlbumClick),
                onPlaylistClick = fromSearch(onSearchPlaylistClick),
                onSongClick = onSearchSongClick,
                onSongLongClick = { song -> onSongLongClick(song, leaveSearch) },
                onAddSongToLibrary = onAddSongToLibrary,
                coverArtUrlBuilder = coverArtUrlBuilder,
                memories = state.searchMemories,
                memoryAttachments = state.searchMemoryAttachments,
                profileId = state.searchProfileId,
                providerName = state.searchProviderName,
                pinnedBest = state.searchPinnedBest,
                pinnedRelevantKeys = state.searchPinnedRelevantKeys,
                onNoteClick = { note, track -> leaveSearch(); onSearchNoteClick(note, track) },
                onMemoryAlbumClick = { albumId ->
                    ScrapbookFocusRequest.requestAlbum(albumId)
                    fromSearch(onSearchAlbumClick)(albumId)
                },
                onLedgerAlbumClick = { album -> leaveSearch(); onSearchLedgerAlbumClick(album) },
                onShowAll = onSearchFilterSelected,
                // 全屏搜索面是独立 surface,不在上面的限宽列里 —— 结果列表
                // 单独走同一套宽度策略(Wide 铺满、其余夹宽,helper 自带
                // fillMaxWidth)。
                modifier = Modifier
                    .weight(1f)
                    .libraryPageWidth(fillCanvas),
            )
        }
    }
}

@Composable
private fun LibraryFilterChips(
    tabs: List<LibraryTab>,
    selectedTab: LibraryTab,
    onTabSelected: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
    playlistsByYou: PlaylistsByYou = PlaylistsByYou(),
    onPlaylistsByYouChange: (Boolean) -> Unit = {},
) {
    // Render only tabs the active source supports (e.g. drop Playlists on a
    // provider without PLAYLISTS_READ). Callers pass
    // `LibraryUiState.Content.availableTabs`; no chip on is All.
    // Full-width row; the resting chips keep the 16dp page margin while
    // scrolled chips run under the screen edges with the scroll-aware fade.
    val labels = libraryTabLabels()
    LibraryFilterRow(
        tabs = tabs,
        selectedTab = selectedTab,
        label = { labels.getValue(it) },
        onTabSelected = onTabSelected,
        modifier = modifier,
        playlistsByYou = playlistsByYou,
        onPlaylistsByYouChange = onPlaylistsByYouChange
    )
}

/**
 * The search surface's one filter row: the scope pair (catalog | library,
 * only where the provider searches a catalog), a hairline, then the result
 * types. Full bleed — it scrolls under the surface's edges with the
 * scroll-aware fade — while its resting first chip sits on the results'
 * left edge.
 */
@Composable
internal fun LibrarySearchFilterRow(
    catalogScope: LibrarySearchScope?,
    selectedScope: LibrarySearchScope,
    onScopeSelected: (LibrarySearchScope) -> Unit,
    filters: List<LibrarySearchFilter>,
    selectedFilter: LibrarySearchFilter,
    onFilterSelected: (LibrarySearchFilter) -> Unit,
    fillCanvas: Boolean,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Where libraryPageWidth puts the results column, plus the rows' own 16dp.
        val columnStart = if (fillCanvas) 16.dp else ((maxWidth - YoinPageWidths.Feed) / 2).coerceAtLeast(0.dp)
        ExpressiveSegmentRow(contentPadding = PaddingValues(horizontal = columnStart + 16.dp)) {
            if (catalogScope != null) {
                Row(
                    modifier = Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(catalogScope, LibrarySearchScope.CurrentLibrary).forEach { scope ->
                        ExpressiveSegmentChip(
                            label = scope.chipLabel(),
                            selected = scope == selectedScope,
                            onClick = { onScopeSelected(scope) }
                        )
                    }
                }
                VerticalDivider(
                    modifier = Modifier
                        .height(SearchFilterDividerHeight)
                        .align(Alignment.CenterVertically),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { filter ->
                    ExpressiveSegmentChip(
                        label = filter.chipLabel(),
                        selected = filter == selectedFilter,
                        onClick = { onFilterSelected(filter) }
                    )
                }
            }
        }
    }
}

/** The hairline between the scope pair and the type chips: about the chips' label height. */
private val SearchFilterDividerHeight = 24.dp

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, widthDp = 400)
@Composable
private fun LibrarySearchFilterRowPreview() {
    YoinTheme {
        LibrarySearchFilterRow(
            catalogScope = LibrarySearchScope.SpotifyGlobal,
            selectedScope = LibrarySearchScope.SpotifyGlobal,
            onScopeSelected = {},
            filters = LibrarySearchFilter.entries,
            selectedFilter = LibrarySearchFilter.Songs,
            onFilterSelected = {},
            fillCanvas = false,
            modifier = Modifier.padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun LibrarySearchFilter.chipLabel(): String = when (this) {
    LibrarySearchFilter.All -> stringResource(R.string.library_search_filter_all)
    LibrarySearchFilter.Artists -> stringResource(R.string.library_search_section_artists)
    LibrarySearchFilter.Albums -> stringResource(R.string.library_search_section_albums)
    LibrarySearchFilter.Songs -> stringResource(R.string.library_search_section_songs)
    LibrarySearchFilter.Playlists -> stringResource(R.string.library_search_section_playlists)
    LibrarySearchFilter.Memories -> stringResource(R.string.library_search_filter_memories)
}

// Wide 桌面头排的搜索 pill 宽度上限(mockup 360px 直译;M3 搜索栏本身的
// min width 也是 360dp,两者相等 → pill 恒为 360dp)。
private val LibraryWideSearchBarMaxWidth = 360.dp

/** Air under the last search result, past the gesture bar (no floating bar in the search surface). */
private val SearchResultsBottomReserve = 24.dp

// Wide 桌面档头排:[Library 标题][搜索 pill][tab chips][settings] 一行
// 左对齐。Medium 用同一排去掉 chips(showChips = false):pill 占满标题与
// 齿轮之间,chips 仍在下一行。全部由既有件重排组成 —— pill 是同一个 searchBarState/inputField
// 的 M3 collapsed SearchBar(全屏搜索面照旧从它 morph 展开),chips 直接
// 复用 LibraryFilterChips(weight 占满中段,内建横向滚动 + 边缘渐隐在
// 840dp 一类窄 Wide 窗继续成立),齿轮与 AppBarWithSearch actions 里同款。
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryWideHeaderRow(
    searchBarState: SearchBarState,
    inputField: @Composable () -> Unit,
    tabs: List<LibraryTab>,
    selectedTab: LibraryTab,
    onTabSelected: (LibraryTab) -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    headerAction: (@Composable (Modifier) -> Unit)? = null,
    playlistsByYou: PlaylistsByYou = PlaylistsByYou(),
    onPlaylistsByYouChange: (Boolean) -> Unit = {},
    showTitle: Boolean = true,
    // Without the chips the pill takes the row between title and settings.
    showChips: Boolean = true,
    titleStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    searchMaxWidth: Dp = LibraryWideSearchBarMaxWidth,
    horizontalPadding: Dp = 16.dp,
    topPadding: Dp = 16.dp,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .topBarsPadding()
            // 外层 libraryPageWidth 已有 16dp,这里再补 16dp → 32dp 桌面
            // gutter,与下方网格 contentPadding 的合计边距对齐一条线。
            .padding(start = horizontalPadding, top = topPadding, end = horizontalPadding, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (showTitle) {
            Text(
                text = stringResource(R.string.library_title),
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        SearchBar(
            state = searchBarState,
            inputField = inputField,
            // 同 AppBarWithSearch 分支:pill 比页面渐变的顶端亮一档,才能
            // 读成控件(设计评审裁定,见上)。
            colors = SearchBarDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = if (showChips) Modifier.widthIn(max = searchMaxWidth) else Modifier.weight(1f),
        )
        if (showChips) {
            LibraryFilterChips(
                tabs = tabs,
                selectedTab = selectedTab,
                onTabSelected = onTabSelected,
                modifier = Modifier.weight(1f),
                playlistsByYou = playlistsByYou,
                onPlaylistsByYouChange = onPlaylistsByYouChange,
            )
        }
        if (headerAction != null) {
            headerAction(Modifier)
        } else {
            IconButton(
                onClick = {
                    haptics.performContextClick()
                    onNavigateToSettings()
                },
                modifier = Modifier.minimumTouchTarget().handPointer(),
            ) {
                Icon(
                    imageVector = YoinSymbols.Settings,
                    contentDescription = stringResource(R.string.library_cd_settings_header),
                )
            }
        }
    }
}

@Composable
private fun libraryTabLabels(): Map<LibraryTab, String> = mapOf(
    LibraryTab.Artists to stringResource(R.string.library_tab_artists),
    LibraryTab.Albums to stringResource(R.string.library_tab_albums),
    LibraryTab.Songs to stringResource(R.string.library_tab_songs),
    LibraryTab.Playlists to stringResource(R.string.library_tab_playlists),
    LibraryTab.Favorites to stringResource(R.string.library_tab_favorites),
)

@Composable
private fun LibrarySearchScope.placeholder(): String = when (this) {
    LibrarySearchScope.SpotifyGlobal -> stringResource(R.string.library_search_placeholder_spotify)
    LibrarySearchScope.AppleMusicGlobal -> stringResource(R.string.library_search_placeholder_apple_music)
    LibrarySearchScope.CurrentLibrary -> stringResource(R.string.library_search_placeholder_library)
}

@Composable
private fun LibrarySearchScope.chipLabel(): String = when (this) {
    LibrarySearchScope.SpotifyGlobal -> stringResource(R.string.library_search_scope_spotify)
    LibrarySearchScope.AppleMusicGlobal -> stringResource(R.string.library_search_scope_apple_music)
    LibrarySearchScope.CurrentLibrary -> stringResource(R.string.library_search_scope_library)
}

// ── Tab content composables ─────────────────────────────────────────────

@Composable
private fun ArtistsTabContent(
    artists: List<Artist>?,
    gridState: LazyGridState,
    sortRow: LibrarySortRowSpec,
    scrollSections: List<FastScrollSection>,
    scrollerEndOverhang: Dp,
    onArtistClick: (String) -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
) {
    if (artists == null) {
        TabLoadingState(modifier = modifier)
        return
    }
    if (artists.isEmpty()) {
        EmptyState(message = stringResource(R.string.library_empty_artists), modifier = modifier, pullable = true)
        return
    }
    val anchor = KeepGridAnchorAcrossWidthChanges(gridState)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 3-column portrait grid on phones (one artist per row wasted most of
        // the width); adaptive at Medium+ — see libraryGridCells.
        LazyVerticalGrid(
            columns = libraryGridCells(
                itemCount = artists.size,
                viewportHeight = if (constraints.hasBoundedHeight) maxHeight - 8.dp - floatingBottomGroupContentPadding() else Dp.Unspecified,
                leading = if (sortRow.shown) LibrarySparseSortRow else 0.dp,
            ),
            state = gridState,
            // Items dissolve (artwork) and fade (text) into the chips above
            // instead of being cut at the grid's top edge.
            modifier = Modifier
                .fillMaxSize()
                .seamDissolveViewport(
                    background = expressivePageSeamBackground(),
                    remainingPx = { gridState.seamRemainingPx() },
                ) { gridState.seamScrolledPx() },
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = floatingBottomGroupContentPadding(),
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            librarySortRow(sortRow)
            itemsIndexed(artists, key = { _, artist -> artist.id.toString() }) { index, artist ->
                val entranceProgress = rememberLibraryItemEntrance(
                    key = artist.id,
                    index = index,
                    delayStepMillis = 24L,
                )
                ArtistGridItem(
                    artist = artist,
                    coverArtUrl = libraryCoverArtUrl(artist.coverArt, coverArtUrlBuilder),
                    onClick = { onArtistClick(artist.id.toString()) },
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = YoinMotion.spatialSpring(),
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .expressiveEntrance(
                            progress = entranceProgress,
                            initialOffsetY = 22.dp,
                            initialScale = 0.92f,
                        ),
                )
            }
        }
        LibraryGridFastScroller(
            state = gridState,
            sections = scrollSections,
            leadingItems = sortRow.leadingItems,
            anchor = anchor,
            endOverhang = scrollerEndOverhang,
            bottomInset = floatingBottomGroupContentPadding(),
            modifier = Modifier.matchParentSize()
        )
    }
}

@Composable
private fun ArtistGridItem(
    artist: Artist,
    coverArtUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier.pointerPressPreview(interactionSource).noRippleClickable(interactionSource = interactionSource, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The shared artwork: its fallback icon on a failed load, and the retry
        // that brings the portrait back.
        ExpressiveMediaArtwork(
            model = coverArtUrl,
            contentDescription = artist.name,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .seamDissolve(),
            shape = CircleShape,
            fallbackIcon = YoinSymbols.Artist,
            interactionSource = interactionSource,
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().seamFade(),
        )
        val albumCount = artist.albumCount
        if (albumCount != null) {
            Text(
                text = pluralStringResource(
                    R.plurals.library_artist_grid_album_count,
                    albumCount,
                    albumCount,
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().seamFade(),
            )
        }
    }
}

@Composable
private fun ArtistListItem(
    artist: Artist,
    coverArtUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().handPointer(),
        shape = YoinContainerShapes.ListRow,
        color = androidx.compose.ui.graphics.Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveMediaArtwork(
                model = coverArtUrl,
                contentDescription = artist.name,
                modifier = Modifier.size(48.dp).seamDissolve(),
                shape = CircleShape,
                fallbackIcon = YoinSymbols.Artist,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = artist.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).seamFade(),
            )
            val albumCount = artist.albumCount
            if (albumCount != null) {
                Spacer(modifier = Modifier.width(8.dp))
                ExpressiveMetaPill(
                    text = pluralStringResource(
                        R.plurals.library_artist_row_album_count,
                        albumCount,
                        albumCount,
                    ),
                    modifier = Modifier.seamFade(),
                )
            }
        }
    }
}

@Composable
private fun AlbumsTabContent(
    albums: List<Album>?,
    gridState: LazyGridState,
    sortRow: LibrarySortRowSpec,
    scrollSections: List<FastScrollSection>,
    scrollerEndOverhang: Dp,
    onAlbumClick: (String) -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
) {
    if (albums == null) {
        TabLoadingState(modifier = modifier)
        return
    }
    if (albums.isEmpty()) {
        EmptyState(message = stringResource(R.string.library_empty_albums), modifier = modifier, pullable = true)
        return
    }
    // The artist page's kind filter (owner 2026-11-26: "EP 和专辑能不能试着分开？"), offered only when
    // the shelf holds at least two kinds the services named.
    val filters = remember(albums) { ReleaseKindFilter.offeredFor(albums.map { it.releaseType }) }
    var filter by rememberSaveable { mutableStateOf(ReleaseKindFilter.All) }
    val activeFilter = filter.takeIf { it in filters } ?: ReleaseKindFilter.All
    val shownAlbums = if (activeFilter == ReleaseKindFilter.All) albums else albums.filter { activeFilter.accepts(it.releaseType) }
    val filterLabels = filters.associateWith { releaseKindFilterLabel(it) }
    val readColors = libraryColorGate(gridState)
    val anchor = KeepGridAnchorAcrossWidthChanges(gridState)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = libraryGridCells(
                itemCount = shownAlbums.size,
                viewportHeight = if (constraints.hasBoundedHeight) maxHeight - 8.dp - floatingBottomGroupContentPadding() else Dp.Unspecified,
                leading = if (sortRow.shown) LibrarySparseSortRow else 0.dp,
            ),
            state = gridState,
            // Items dissolve (artwork) and fade (text) into the chips above
            // instead of being cut at the grid's top edge.
            modifier = Modifier
                .fillMaxSize()
                .seamDissolveViewport(
                    background = expressivePageSeamBackground(),
                    remainingPx = { gridState.seamRemainingPx() },
                ) { gridState.seamScrolledPx() },
            // 16dp page margins to match the home feed; 12dp gutters, and a
            // tighter row gap now that the cards no longer reserve dead space.
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = floatingBottomGroupContentPadding(),
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            librarySortRow(sortRow)
            if (filters.isNotEmpty()) {
                item(key = "library-kind-filter", span = { GridItemSpan(maxLineSpan) }, contentType = "library-kind-filter") {
                    ExpressiveSegmentedTabs(
                        items = filters,
                        selectedItem = activeFilter,
                        label = { filterLabels.getValue(it) },
                        onSelectedChange = { filter = it },
                        modifier = Modifier.demoTarget("kindFilterRow"),
                    )
                }
            }
            itemsIndexed(shownAlbums, key = { _, album -> album.id.toString() }) { index, album ->
                val entranceProgress = rememberLibraryItemEntrance(
                    key = album.id,
                    index = index,
                    delayStepMillis = 24L,
                )
                AlbumGridItem(
                    album = album,
                    onClick = { onAlbumClick(album.id.toString()) },
                    coverArtUrl =
                        libraryCoverArtUrl(album.coverArt, coverArtUrlBuilder)
                            ?: album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                            ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                    extractColors = readColors.value,
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = YoinMotion.spatialSpring(),
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .expressiveEntrance(
                            progress = entranceProgress,
                            initialOffsetY = 22.dp,
                            initialScale = 0.92f,
                        ),
                )
            }
        }
        LibraryGridFastScroller(
            state = gridState,
            // A filtered shelf has no letter sections of its own: the bare scroller.
            sections = if (activeFilter == ReleaseKindFilter.All) scrollSections else emptyList(),
            leadingItems = sortRow.leadingItems + if (filters.isNotEmpty()) 1 else 0,
            anchor = anchor,
            endOverhang = scrollerEndOverhang,
            bottomInset = floatingBottomGroupContentPadding(),
            modifier = Modifier.matchParentSize()
        )
    }
}

/**
 * Library's palette gate, Home's rule: covers are read for their colour only while [state] rests, so a
 * fling never decodes and quantises covers; the gate reopening reads the ones on screen once. Read
 * `.value` inside the item, so only the cells recompose when it flips.
 */
@Composable
internal fun libraryColorGate(state: ScrollableState): State<Boolean> =
    remember(state) { derivedStateOf { !state.isScrollInProgress } }

@Composable
private fun AlbumGridItem(
    album: Album,
    onClick: () -> Unit,
    coverArtUrl: String?,
    // The grid's scroll gate (libraryColorGate): the shape takes the cover's colour once scrolling
    // stops, as Home's tiles do.
    extractColors: Boolean,
    modifier: Modifier = Modifier,
) {
    // The shape behind the cover wears the cover's colour, as on Home and in search (owner
    // 2026-11-26). Off since 2026-04-19 (`e08ac3779`): each card then ran its own Coil loader and an
    // unbounded Palette pass. Now the read is the shared one (the app's image loader, one read per
    // cover across every card, the result cached by cover), runs at most two passes at once off the
    // main thread (BackdropPaletteDispatcher), and waits for the grid to stop scrolling.
    AlbumCard(
        coverArtUrl = coverArtUrl,
        title = album.name,
        subtitle = album.artist,
        version = album.version,
        explicit = album.isExplicit,
        releaseType = album.releaseType,
        onClick = onClick,
        extractBackdropColors = extractColors,
        modifier = modifier.fillMaxWidth(),
        fixedWidth = null,
    )
}

/** A playlist as a square cover in the All grid, beside the albums (the same card). */
@Suppress("ktlint:standard:function-naming") // a Composable
@Composable
private fun PlaylistGridItem(
    playlist: Playlist,
    onClick: () -> Unit,
    coverArtUrl: String?,
    extractColors: Boolean,
    modifier: Modifier = Modifier
) {
    AlbumCard(
        coverArtUrl = coverArtUrl,
        title = playlist.name,
        subtitle = playlist.owner?.takeIf { it.isNotBlank() } ?: stringResource(R.string.library_playlist_fallback),
        onClick = onClick,
        extractBackdropColors = extractColors,
        modifier = modifier.fillMaxWidth(),
        fixedWidth = null,
        fallbackIcon = YoinSymbols.Playlist,
        backdropKind = WidgetShapeKind.Playlist,
    )
}

/**
 * All, the view with no chip on: artists, albums and playlists in one grid,
 * in the view's sort order, and no songs (Spotify's Your Library). Artists are
 * round, albums and playlists square — the same cells the Artists and Albums
 * grids use, so the columns follow the width the same way at every size.
 */
@Suppress("ktlint:standard:function-naming") // a Composable
@Composable
private fun AllTabContent(
    items: List<LibraryItem>?,
    gridState: LazyGridState,
    sortRow: LibrarySortRowSpec,
    scrollSections: List<FastScrollSection>,
    scrollerEndOverhang: Dp,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier
) {
    if (items == null) {
        TabLoadingState(modifier = modifier)
        return
    }
    if (items.isEmpty()) {
        EmptyState(message = stringResource(R.string.library_empty_all), modifier = modifier, pullable = true)
        return
    }
    val readColors = libraryColorGate(gridState)
    val anchor = KeepGridAnchorAcrossWidthChanges(gridState)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = libraryGridCells(
                itemCount = items.size,
                viewportHeight = if (constraints.hasBoundedHeight) maxHeight - 8.dp - floatingBottomGroupContentPadding() else Dp.Unspecified,
                leading = if (sortRow.shown) LibrarySparseSortRow else 0.dp,
            ),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .seamDissolveViewport(
                    background = expressivePageSeamBackground(),
                    remainingPx = { gridState.seamRemainingPx() }
                ) { gridState.seamScrolledPx() },
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = floatingBottomGroupContentPadding()
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            librarySortRow(sortRow)
            itemsIndexed(
                items = items,
                key = { _, item -> item.key },
                contentType = { _, item -> item::class }
            ) { index, item ->
                val entranceProgress = rememberLibraryItemEntrance(
                    key = item.key,
                    index = index,
                    delayStepMillis = 24L
                )
                // A new sort moves each cell to its new place on the spatial spring.
                val itemModifier = Modifier
                    .animateItem(
                        fadeInSpec = YoinMotion.effectsSpring(),
                        placementSpec = YoinMotion.spatialSpring(),
                        fadeOutSpec = YoinMotion.effectsSpring()
                    )
                    .expressiveEntrance(
                        progress = entranceProgress,
                        initialOffsetY = 22.dp,
                        initialScale = 0.92f
                    )
                when (item) {
                    is LibraryItem.ArtistItem -> ArtistGridItem(
                        artist = item.artist,
                        coverArtUrl = libraryCoverArtUrl(item.artist.coverArt, coverArtUrlBuilder),
                        onClick = { onArtistClick(item.artist.id.toString()) },
                        modifier = itemModifier
                    )
                    is LibraryItem.AlbumItem -> AlbumGridItem(
                        album = item.album,
                        onClick = { onAlbumClick(item.album.id.toString()) },
                        coverArtUrl = libraryCoverArtUrl(item.album.coverArt, coverArtUrlBuilder)
                            ?: item.album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                                ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                        extractColors = readColors.value,
                        modifier = itemModifier
                    )
                    is LibraryItem.PlaylistItem -> PlaylistGridItem(
                        playlist = item.playlist,
                        onClick = { onPlaylistClick(item.playlist.id.toString()) },
                        coverArtUrl = playlistBackdropArtUrl(item.playlist, coverArtUrlBuilder),
                        extractColors = readColors.value,
                        modifier = itemModifier
                    )
                }
            }
        }
        LibraryGridFastScroller(
            state = gridState,
            sections = scrollSections,
            leadingItems = sortRow.leadingItems,
            anchor = anchor,
            endOverhang = scrollerEndOverhang,
            bottomInset = floatingBottomGroupContentPadding(),
            modifier = Modifier.matchParentSize()
        )
    }
}

/** A view's sort row: its order, the orders it offers, and where a choice goes. */
private class LibrarySortRowSpec(
    val sort: LibrarySort?,
    val options: List<LibrarySort>,
    val onSortSelected: (LibrarySort) -> Unit
) {
    val shown: Boolean get() = sort != null && options.size > 1

    /** The rows it adds before a grid's first item: the fast scroller counts past them. */
    val leadingItems: Int get() = if (shown) 1 else 0
}

private const val LIBRARY_SORT_ROW_KEY = "library-sort-row"

/** The sort row as a grid's first, full-width item: it scrolls away with the cells. */
private fun LazyGridScope.librarySortRow(spec: LibrarySortRowSpec) {
    val sort = spec.sort ?: return
    if (!spec.shown) return
    item(key = LIBRARY_SORT_ROW_KEY, span = { GridItemSpan(maxLineSpan) }, contentType = LIBRARY_SORT_ROW_KEY) {
        LibrarySortRow(sort = sort, options = spec.options, onSortSelected = spec.onSortSelected)
    }
}

/** [librarySortRow] for a list, whose rows carry their own 16dp margin. */
private fun LazyListScope.librarySortRow(spec: LibrarySortRowSpec) {
    val sort = spec.sort ?: return
    if (!spec.shown) return
    item(key = LIBRARY_SORT_ROW_KEY, contentType = LIBRARY_SORT_ROW_KEY) {
        LibrarySortRow(
            sort = sort,
            options = spec.options,
            onSortSelected = spec.onSortSelected,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

@Composable
private fun SongsTabContent(
    songs: List<Track>?,
    listState: LazyListState,
    head: LibraryListHead,
    activeSongId: String? = null,
    isPlaying: Boolean = false,
    notedSongIds: Set<String>,
    onSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSongLongClick: ((Track) -> Unit)?,
    onReshuffle: () -> Unit,
    canReshuffle: Boolean = true,
    // A list read a page at a time reads on near its end; its foot shows how.
    more: LibrarySongsMore = LibrarySongsMore.None,
    onLoadMore: () -> Unit = {},
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
) {
    if (songs == null) {
        TabLoadingState(modifier = modifier)
        return
    }
    val scope = rememberCoroutineScope()
    LoadMoreSongsEffect(listState = listState, more = more, songCount = songs.size, onLoadMore = onLoadMore)
    KeepListTopForANewHead(listState, headKey = songs.firstOrNull()?.id, last = head)
    Column(modifier = modifier.fillMaxSize()) {
        // The tab is a random 50-song sample, not the whole library — say so,
        // and offer a reshuffle (the only way to redraw; favorite toggles
        // deliberately never reshuffle the visible list).
        if (canReshuffle) {
            RandomMixHeader(
                onReshuffle = {
                    onReshuffle()
                    // A fresh sample shares nothing with the old one; restoring
                    // the retained mid-list offset into it would be meaningless.
                    scope.launch { listState.scrollToItem(0) }
                },
            )
        }
        if (songs.isEmpty()) {
            EmptyState(
                message = stringResource(R.string.library_empty_songs),
                modifier = Modifier.weight(1f),
                pullable = true,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamDissolveViewport(
                        background = expressivePageSeamBackground(),
                        remainingPx = { listState.seamRemainingPx() },
                    ) { listState.seamScrolledPx() },
                contentPadding = PaddingValues(
                    start = 0.dp,
                    top = 8.dp,
                    end = 0.dp,
                    bottom = floatingBottomGroupContentPadding(),
                ),
            ) {
                itemsIndexed(songs, key = { _, song -> song.id.toString() }) { index, song ->
                    val entranceProgress = rememberLibraryItemEntrance(
                        key = song.id,
                        index = index,
                        delayStepMillis = 20L,
                    )
                    SongListItem(
                        title = song.title.orEmpty(),
                        artist = song.artist.orEmpty(),
                        album = song.shownAlbum,
                        durationSeconds = song.durationSec,
                        coverArtUrl = libraryCoverArtUrl(song.coverArt, coverArtUrlBuilder),
                        // Known limit (Subsonic, read a page at a time): the queue is the rows read
                        // so far, around this one (startWindowQueue's 100), and pages read later
                        // don't join it. A tap in the last rows before the next page lands queues
                        // only what follows on screen; Repeat All then comes back round to the
                        // window's start. Spotify plays its Liked Songs context and Apple Music's
                        // list is read whole, so neither stops short.
                        onClick = { onSongClick(song, songs, index) },
                        onLongClick = onSongLongClick?.let { open -> { open(song) } },
                        isCurrentTrack = song.id.toString() == activeSongId,
                        isPlaying = isPlaying,
                        extractBackdropColors = false,
                        hasNote = song.id.toString() in notedSongIds,
                        isExplicit = song.isExplicit,
                        isUnavailable = song.isUnplayableAppleImport,
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.effectsSpring(),
                                placementSpec = YoinMotion.spatialSpring(),
                                fadeOutSpec = YoinMotion.effectsSpring(),
                            )
                            .expressiveEntrance(entranceProgress),
                    )
                }
                librarySongsFoot(more = more, onRetry = onLoadMore)
            }
        }
    }
}

@Composable
private fun RandomMixHeader(
    onReshuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.library_songs_random_mix),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
                haptics.performTick()
                onReshuffle()
            },
            modifier = Modifier.minimumTouchTarget().handPointer(),
        ) {
            Icon(
                imageVector = YoinSymbols.Shuffle,
                contentDescription = stringResource(R.string.library_cd_reshuffle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PlaylistsTabContent(
    playlists: List<Playlist>?,
    listState: LazyListState,
    sortRow: LibrarySortRowSpec,
    onPlaylistClick: (String) -> Unit,
    /** `null` hides the "+" FAB (provider without PLAYLISTS_WRITE). */
    onCreatePlaylist: ((name: String) -> Unit)?,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
) {
    if (playlists == null) {
        TabLoadingState(modifier = modifier)
        return
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    val haptics = rememberYoinHaptics()
    val canCreate = onCreatePlaylist != null

    // Scroll-aware FAB visibility. NestedScrollConnection.onPreScroll fires
    // for every gesture delta before the LazyColumn consumes it: negative y
    // = content moving up (user scrolling down) → hide; positive y = user
    // scrolling up → show. The 1px threshold ignores micro-jitter from
    // overscroll snap that would otherwise flicker the FAB. Stays visible
    // when the list is short / not scrollable.
    var fabVisible by remember { mutableStateOf(true) }
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                when {
                    available.y < -1f -> fabVisible = false
                    available.y > 1f -> fabVisible = true
                }
                return Offset.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection),
    ) {
        if (playlists.isEmpty()) {
            EmptyState(
                message = stringResource(R.string.library_empty_playlists),
                modifier = Modifier.fillMaxSize(),
                pullable = true,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .seamDissolveViewport(
                        background = expressivePageSeamBackground(),
                        remainingPx = { listState.seamRemainingPx() },
                    ) { listState.seamScrolledPx() },
                contentPadding = PaddingValues(
                    start = 0.dp,
                    top = 8.dp,
                    end = 0.dp,
                    bottom = floatingBottomGroupContentPadding(),
                ),
            ) {
                librarySortRow(sortRow)
                itemsIndexed(playlists, key = { _, playlist -> playlist.id.toString() }) { index, playlist ->
                    val entranceProgress = rememberLibraryItemEntrance(
                        key = playlist.id,
                        index = index,
                        delayStepMillis = 24L,
                    )
                    PlaylistListItem(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist.id.toString()) },
                        coverArtUrl = playlistBackdropArtUrl(playlist, coverArtUrlBuilder),
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.effectsSpring(),
                                placementSpec = YoinMotion.spatialSpring(),
                                fadeOutSpec = YoinMotion.effectsSpring(),
                            )
                            .expressiveEntrance(entranceProgress),
                    )
                }
            }
        }

        // Bottom-right FAB. Instead of fully hiding on scroll, we use
        // Material's scroll-aware `ExtendedFloatingActionButton` pattern:
        // `expanded = fabVisible` keeps the button on screen the whole
        // time, but collapses the "New playlist" label away and slides
        // back to a bare icon when the user scrolls down. The label
        // re-expands the moment they scroll up or stop. It's the M3
        // canonical answer for "hide a FAB while browsing a list
        // without making it feel like the entry point vanished."
        if (canCreate) {
            ExtendedFloatingActionButton(
                onClick = {
                    haptics.performTick()
                    showCreateDialog = true
                },
                // An empty list has nothing to scroll: a drag over it (a pull to refresh) doesn't fold the label.
                expanded = fabVisible || playlists.isEmpty(),
                // The label row is hidden from accessibility (M3 keeps the
                // name steady whether it is expanded or not): the icon names
                // the button, in both states.
                icon = {
                    Icon(
                        imageVector = YoinSymbols.Add,
                        contentDescription = stringResource(R.string.library_playlist_fab),
                    )
                },
                text = { Text(stringResource(R.string.library_playlist_fab)) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 16.dp,
                        bottom = floatingBottomGroupContentPadding(),
                    ).handPointer(),
            )
        }
    }

    if (showCreateDialog && onCreatePlaylist != null) {
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                haptics.performConfirm()
                showCreateDialog = false
                onCreatePlaylist(name)
            },
        )
    }
}

@Composable
private fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_playlist_dialog_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.library_playlist_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.handPointer(enabled = name.trim().isNotEmpty()),
            ) { Text(stringResource(R.string.library_playlist_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) { Text(stringResource(R.string.library_playlist_cancel)) }
        },
    )
}

@Composable
private fun PlaylistListItem(
    playlist: Playlist,
    onClick: () -> Unit,
    coverArtUrl: String?,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().handPointer(),
        shape = YoinContainerShapes.ListRow,
        color = androidx.compose.ui.graphics.Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveBackdropArtwork(
                model = coverArtUrl,
                contentDescription = playlist.name,
                variant = ExpressiveBackdropVariant.Ghostish,
                modifier = Modifier.size(48.dp).seamDissolve(),
                shape = YoinArtworkShapes.Thumb,
                fallbackIcon = YoinSymbols.Playlist,
                // Full-bleed: the sub-1f fractions were placeholders for the
                // removed animated backdrop shape and just left ghost margins.
                fillFraction = 1f,
                tonalElevation = 0.dp,
                extractBackdropColors = false,
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f).seamFade()) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                PlaylistMeta(playlist)
            }
        }
    }
}

@Composable
private fun FavoritesTabContent(
    favorites: Starred?,
    listState: LazyListState,
    activeSongId: String? = null,
    isPlaying: Boolean = false,
    notedSongIds: Set<String>,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onSongClick: (Track) -> Unit,
    onFavoriteSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSongLongClick: ((Track) -> Unit)?,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
) {
    if (favorites == null) {
        TabLoadingState(modifier = modifier)
        return
    }
    val hasContent = favorites.artists.isNotEmpty() ||
        favorites.albums.isNotEmpty() ||
        favorites.tracks.isNotEmpty()

    if (!hasContent) {
        EmptyState(message = stringResource(R.string.library_empty_favorites), modifier = modifier, pullable = true)
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .seamDissolveViewport(
                background = expressivePageSeamBackground(),
                remainingPx = { listState.seamRemainingPx() },
            ) { listState.seamScrolledPx() },
        contentPadding = PaddingValues(
            start = 0.dp,
            top = 8.dp,
            end = 0.dp,
            bottom = floatingBottomGroupContentPadding(),
        ),
    ) {
        if (favorites.artists.isNotEmpty()) {
            item {
                SectionHeader(title = stringResource(R.string.library_favorites_section_artists))
            }
            itemsIndexed(
                items = favorites.artists,
                key = { _, artist -> "fav-artist-${artist.id}" },
            ) { index, artist ->
                val entranceProgress = rememberLibraryItemEntrance(
                    key = "fav-artist-${artist.id}",
                    index = index,
                    delayStepMillis = 24L,
                )
                ArtistListItem(
                    artist = artist,
                    coverArtUrl = libraryCoverArtUrl(artist.coverArt, coverArtUrlBuilder),
                    onClick = { onArtistClick(artist.id.toString()) },
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = YoinMotion.spatialSpring(),
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .expressiveEntrance(entranceProgress),
                )
            }
        }
        if (favorites.albums.isNotEmpty()) {
            item {
                SectionHeader(title = stringResource(R.string.library_favorites_section_albums))
            }
            itemsIndexed(
                items = favorites.albums,
                key = { _, album -> "fav-album-${album.id}" },
            ) { index, album ->
                val entranceProgress = rememberLibraryItemEntrance(
                    key = "fav-album-${album.id}",
                    index = index,
                    delayStepMillis = 24L,
                )
                AlbumListItem(
                    album = album,
                    onClick = { onAlbumClick(album.id.toString()) },
                    coverArtUrl =
                        libraryCoverArtUrl(album.coverArt, coverArtUrlBuilder)
                            ?: album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                                ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = YoinMotion.spatialSpring(),
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .expressiveEntrance(entranceProgress),
                )
            }
        }
        if (favorites.tracks.isNotEmpty()) {
            item {
                SectionHeader(title = stringResource(R.string.library_favorites_section_songs))
            }
            itemsIndexed(
                items = favorites.tracks,
                key = { _, song -> "fav-song-${song.id}" },
            ) { index, song ->
                val entranceProgress = rememberLibraryItemEntrance(
                    key = "fav-song-${song.id}",
                    index = index,
                    delayStepMillis = 20L,
                )
                SongListItem(
                    title = song.title.orEmpty(),
                    artist = song.artist.orEmpty(),
                    album = song.shownAlbum,
                    durationSeconds = song.durationSec,
                    coverArtUrl = libraryCoverArtUrl(song.coverArt, coverArtUrlBuilder),
                    onClick = {
                        onFavoriteSongClick(song, favorites.tracks, index)
                    },
                    onLongClick = onSongLongClick?.let { open -> { open(song) } },
                    isCurrentTrack = song.id.toString() == activeSongId,
                    isPlaying = isPlaying,
                    extractBackdropColors = false,
                    hasNote = song.id.toString() in notedSongIds,
                    isExplicit = song.isExplicit,
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = YoinMotion.spatialSpring(),
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .expressiveEntrance(entranceProgress),
                )
            }
        }
    }
}

@Composable
internal fun AlbumListItem(
    album: Album,
    onClick: () -> Unit,
    coverArtUrl: String?,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().handPointer(),
        shape = YoinContainerShapes.ListRow,
        color = androidx.compose.ui.graphics.Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveBackdropArtwork(
                model = coverArtUrl,
                contentDescription = album.name,
                variant = ExpressiveBackdropVariant.Bun,
                // 48dp aligns these covers with the artist avatars beside
                // them in the Favorites mixed list; full-bleed kills the
                // ghost margin left by the removed backdrop shape.
                modifier = Modifier.size(48.dp).seamDissolve(),
                shape = YoinArtworkShapes.Thumb,
                fallbackIcon = YoinSymbols.Album,
                fillFraction = 1f,
                tonalElevation = 0.dp,
                extractBackdropColors = false,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f).seamFade()) {
                // The title is the name alone (Apple Music's " - EP" / " - Single" too); the kind, the
                // version tag and the "E" sit at the row's end (owner 2026-11-26; a 48dp thumb has no
                // room for the backdrop band).
                AlbumVersionTitle(
                    name = nameWithoutKindSuffix(albumNameWithoutVersion(album.name, album.version), album.releaseType),
                    version = null,
                    titleStyle = MaterialTheme.typography.titleSmall,
                ) { text, titleModifier ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleModifier,
                    )
                }
                album.artist?.let { artist ->
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            RowEndBadges(
                version = album.version,
                explicit = album.isExplicit,
                kind = coverKindTag(album.releaseType),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun PlaylistMeta(playlist: Playlist, modifier: Modifier = Modifier) {
    val groups = buildList {
        playlist.owner?.takeIf { it.isNotBlank() }?.let { add(MetaGroup.Plain(it)) }
        playlist.songCount?.let { count ->
            add(
                MetaGroup.Stat(
                    count.toString(),
                    pluralStringResource(R.plurals.library_playlist_track_unit, count),
                ),
            )
        }
        playlist.durationSec?.takeIf { it > 0 }?.let { seconds ->
            add(
                durationMetaGroup(
                    seconds = seconds,
                    hourUnit = stringResource(R.string.library_duration_hour_unit),
                    minuteUnit = stringResource(R.string.library_duration_minute_unit),
                ),
            )
        }
    }
    if (groups.isEmpty()) {
        Text(
            text = stringResource(R.string.library_playlist_fallback),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    } else {
        MetaLine(
            groups = groups,
            style = MaterialTheme.typography.bodySmall,
            modifier = modifier,
        )
    }
}

@Composable
private fun SearchResultsContent(
    searchResults: SearchResults?,
    isSearching: Boolean,
    searchError: UiText? = null,
    onRetrySearch: () -> Unit = {},
    // What follows the shown type's rows (searchMoreFor), and how to read it.
    more: LibrarySongsMore = LibrarySongsMore.None,
    onLoadMore: () -> Unit = {},
    filter: LibrarySearchFilter = LibrarySearchFilter.All,
    // The query and scope [searchResults] answer: with the filter, the key of
    // each remembered scroll position.
    resultsQuery: String = "",
    resultsScope: LibrarySearchScope = LibrarySearchScope.CurrentLibrary,
    scrollMemory: LibrarySearchScrollMemory = remember { LibrarySearchScrollMemory() },
    activeSongId: String? = null,
    isPlaying: Boolean = false,
    notedSongIds: Set<String>,
    canAddToLibrary: Boolean = false,
    trackLibraryStates: Map<MediaId, LibraryMembership> = emptyMap(),
    workingLibraryTrackIds: Set<MediaId> = emptySet(),
    libraryActionFeedback: Map<MediaId, LibraryActionFeedback> = emptyMap(),
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSongLongClick: ((Track) -> Unit)?,
    onAddSongToLibrary: (Track) -> Unit = {},
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
    // The listener's notes and memories the query met (#Yoin:#18): merged into All, listed under Memories.
    memories: MemorySearchMatches = MemorySearchMatches.Empty,
    memoryAttachments: Map<MediaId, MemoryAttachment> = emptyMap(),
    profileId: String? = null,
    // The service's name, for "N less relevant from Spotify"; null hides that line.
    providerName: String? = null,
    pinnedBest: SearchPageBest? = null,
    pinnedRelevantKeys: Set<String> = emptySet(),
    onNoteClick: (note: NoteSearchHit, track: Track?) -> Unit = { _, _ -> },
    onMemoryAlbumClick: (albumId: String) -> Unit = onAlbumClick,
    onLedgerAlbumClick: (MemoryLedgerAlbum) -> Unit = {},
    onShowAll: (LibrarySearchFilter) -> Unit = {},
) {
    val haptics = rememberYoinHaptics()
    // The ledger answers first: its hits show while the service is still searching.
    if (isSearching && memories.isEmpty) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            YoinLoadingIndicator()
        }
        return
    }

    // A failed search is not "No results found" — surface the failure with a
    // way back in (same message/Retry language as the page-level Error state).
    if (searchError != null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = searchError.asString(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                TextButton(
                    onClick = {
                        haptics.performReject()
                        onRetrySearch()
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Text(stringResource(R.string.library_search_retry))
                }
            }
        }
        return
    }

    if (searchResults == null && memories.isEmpty) return
    val results = searchResults ?: SearchResults()

    val songRow: @Composable (Track, Modifier) -> Unit = { song, rowModifier ->
        SearchSongRow(
            song = song,
            isCurrentTrack = song.id.toString() == activeSongId,
            isPlaying = isPlaying,
            hasNote = song.id.toString() in notedSongIds,
            canAddToLibrary = canAddToLibrary,
            membership = trackLibraryStates[song.id] ?: LibraryMembership.Unknown,
            isWorking = song.id in workingLibraryTrackIds,
            feedback = libraryActionFeedback[song.id],
            onClick = {
                // Plays on through the songs found, as a list does, not just this one.
                val songs = results.tracks
                onSongClick(song, songs, songs.indexOfFirst { it.id == song.id })
            },
            onLongClick = onSongLongClick?.let { open -> { open(song) } },
            onAddToLibrary = { onAddSongToLibrary(song) },
            coverArtUrlBuilder = coverArtUrlBuilder,
            modifier = rowModifier
        )
    }
    // A type lists only what the mixed search already returned, so switching
    // fetches nothing: the lists cross-fade, each back at its own position.
    AnimatedContent(
        targetState = filter,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        },
        label = "searchFilter",
        modifier = modifier.fillMaxSize()
    ) { shownFilter ->
        val shown = results.shownFor(shownFilter)
        // Only the type the chips show now reads more; one fading out keeps its foot still.
        val shownMore = if (shownFilter == filter) more else LibrarySongsMore.None
        val query = remember(resultsQuery) { SearchQuery(resultsQuery) }
        val page = remember(query, results, memories, memoryAttachments, profileId, pinnedBest, pinnedRelevantKeys) {
            buildSearchPage(
                query = query,
                results = results,
                memories = memories,
                attachments = memoryAttachments,
                activeProfileId = profileId,
                pinnedBest = pinnedBest,
                pinnedRelevantKeys = pinnedRelevantKeys,
            )
        }
        val actions = remember(results, onSongClick, onAlbumClick, onMemoryAlbumClick, onLedgerAlbumClick, onNoteClick) {
            SearchTileActions(
                onSong = { song ->
                    val songs = results.tracks
                    onSongClick(song, songs, songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0))
                },
                onSongLongClick = onSongLongClick,
                onNote = onNoteClick,
                onAlbum = { album, memory ->
                    if (memory != null) onMemoryAlbumClick(album.id.toString()) else onAlbumClick(album.id.toString())
                },
                onLedgerAlbum = onLedgerAlbumClick,
                onArtist = { onArtistClick(it.id.toString()) },
                onPlaylist = { onPlaylistClick(it.id.toString()) },
                onShowAll = { section ->
                    onShowAll(
                        when (section) {
                            SearchSection.Songs -> LibrarySearchFilter.Songs
                            SearchSection.Albums -> LibrarySearchFilter.Albums
                            SearchSection.Artists -> LibrarySearchFilter.Artists
                            SearchSection.Playlists -> LibrarySearchFilter.Playlists
                        },
                    )
                },
            )
        }
        when {
            shownFilter == LibrarySearchFilter.Memories -> SearchMemoriesList(
                page = page,
                query = query,
                listState = scrollMemory.listState(resultsQuery, resultsScope, shownFilter),
                actions = actions,
                coverArtUrlBuilder = coverArtUrlBuilder,
                bottomReserve = SearchResultsBottomReserve,
            )
            shownFilter == LibrarySearchFilter.All && page.isEmpty ->
                EmptyState(message = stringResource(R.string.library_empty_search))
            shownFilter == LibrarySearchFilter.All -> SearchAllTiles(
                page = page,
                query = query,
                providerName = providerName,
                listState = scrollMemory.listState(resultsQuery, resultsScope, shownFilter),
                actions = actions,
                coverArtUrlBuilder = coverArtUrlBuilder,
                columns = searchTileColumns(),
                bottomReserve = SearchResultsBottomReserve,
            )
            shown.isEmpty -> EmptyState(message = stringResource(R.string.library_empty_search))
            shownFilter == LibrarySearchFilter.Artists || shownFilter == LibrarySearchFilter.Albums ->
                SearchResultsGrid(
                    results = shown,
                    gridState = scrollMemory.gridState(resultsQuery, resultsScope, shownFilter),
                    anchor = scrollMemory.gridAnchor(resultsQuery, resultsScope, shownFilter),
                    onArtistClick = onArtistClick,
                    onAlbumClick = onAlbumClick,
                    coverArtUrlBuilder = coverArtUrlBuilder,
                    more = shownMore,
                    onLoadMore = onLoadMore
                )
            else -> SearchResultsList(
                results = shown,
                listState = scrollMemory.listState(resultsQuery, resultsScope, shownFilter),
                onPlaylistClick = onPlaylistClick,
                coverArtUrlBuilder = coverArtUrlBuilder,
                songRow = songRow,
                more = shownMore,
                onLoadMore = onLoadMore
            )
        }
    }
}

/** The All page's tile columns: Home's three on a phone, the Library grid's count wider. */
@Composable
private fun searchTileColumns(): Int {
    val windowInfo = LocalYoinWindowInfo.current
    if (windowInfo.layoutMode == LayoutMode.Compact && !windowInfo.isCompactHeight) return 3
    val width = LocalConfiguration.current.screenWidthDp.dp
    val minimum = if (windowInfo.isCompactHeight) LibraryGridLandscapeMinSize else LibraryGridMinSize
    return ((width - 32.dp + 12.dp) / (minimum + 12.dp)).toInt().coerceIn(3, 8)
}

/** Every type, sectioned: artists, albums, playlists, then songs. */
@Composable
private fun SearchAllResults(
    searchResults: SearchResults,
    listState: LazyListState,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    songRow: @Composable (Track, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val readColors = libraryColorGate(listState)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val windowInfo = LocalYoinWindowInfo.current
        val minimumAlbumWidth = when {
            windowInfo.isCompactHeight -> LibraryGridLandscapeMinSize
            else -> LibraryGridMinSize
        }
        // Match Library's grid: Compact keeps three columns, while larger
        // search surfaces use their actual available width and the same cells.
        val albumColumns = if (windowInfo.layoutMode == LayoutMode.Compact && !windowInfo.isCompactHeight) {
            3
        } else {
            ((maxWidth - 32.dp + 12.dp) / (minimumAlbumWidth + 12.dp)).toInt().coerceAtLeast(1)
        }
        // Results dissolve into the chips above like every other Library
        // list (seam-dissolve top); no floating bar lives in the search
        // surface, so there is no bottom field — just the nav-bar reserve.
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .seamDissolveViewport { listState.seamScrolledPx() },
            contentPadding = PaddingValues(
                start = 0.dp,
                top = 8.dp,
                end = 0.dp,
                bottom = navBarBottom + SearchResultsBottomReserve,
            ),
        ) {
            if (searchResults.artists.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.library_search_section_artists))
                }
                itemsIndexed(
                    items = searchResults.artists,
                    key = { _, artist -> "search-artist-${artist.id}" },
                ) { index, artist ->
                    val entranceProgress = rememberLibraryItemEntrance(
                        key = "search-artist-${artist.id}",
                        index = index,
                        delayStepMillis = 24L,
                        enabled = false,
                    )
                    ArtistListItem(
                        artist = artist,
                        coverArtUrl = libraryCoverArtUrl(artist.coverArt, coverArtUrlBuilder),
                        onClick = { onArtistClick(artist.id.toString()) },
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.effectsSpring(),
                                placementSpec = YoinMotion.spatialSpring(),
                                fadeOutSpec = YoinMotion.effectsSpring(),
                            )
                            .expressiveEntrance(entranceProgress),
                    )
                }
            }
            if (searchResults.albums.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.library_search_section_albums))
                }
                // Keep cover sizes consistent with the main Library grid.
                items(
                    items = searchResults.albums.chunked(albumColumns),
                    key = { row -> row.joinToString("|") { "search-album-${it.id}" } },
                ) { row ->
                    Row(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.effectsSpring(),
                                placementSpec = YoinMotion.spatialSpring(),
                                fadeOutSpec = YoinMotion.effectsSpring(),
                            )
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { album ->
                            AlbumGridItem(
                                album = album,
                                onClick = { onAlbumClick(album.id.toString()) },
                                coverArtUrl =
                                    libraryCoverArtUrl(album.coverArt, coverArtUrlBuilder)
                                        ?: album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                                            ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                                extractColors = readColors.value,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(albumColumns - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            if (searchResults.playlists.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.library_search_section_playlists))
                }
                itemsIndexed(
                    items = searchResults.playlists,
                    key = { _, playlist -> "search-playlist-${playlist.id}" },
                ) { index, playlist ->
                    val entranceProgress = rememberLibraryItemEntrance(
                        key = "search-playlist-${playlist.id}",
                        index = index,
                        delayStepMillis = 24L,
                        enabled = false,
                    )
                    PlaylistListItem(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist.id.toString()) },
                        coverArtUrl = playlistBackdropArtUrl(playlist, coverArtUrlBuilder),
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.effectsSpring(),
                                placementSpec = YoinMotion.spatialSpring(),
                                fadeOutSpec = YoinMotion.effectsSpring(),
                            )
                            .expressiveEntrance(entranceProgress),
                    )
                }
            }
            if (searchResults.tracks.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.library_search_section_songs))
                }
                itemsIndexed(
                    items = searchResults.tracks,
                    key = { _, song -> "search-song-${song.id}" },
                ) { index, song ->
                    val entranceProgress = rememberLibraryItemEntrance(
                        key = "search-song-${song.id}",
                        index = index,
                        delayStepMillis = 20L,
                        enabled = false,
                    )
                    songRow(
                        song,
                        Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.effectsSpring(),
                                placementSpec = YoinMotion.spatialSpring(),
                                fadeOutSpec = YoinMotion.effectsSpring(),
                            )
                            .expressiveEntrance(entranceProgress)
                    )
                }
            }
        }
    }
}

/**
 * One song of the search results: the row, its library button where the
 * provider adds to a library, and the inline add feedback under it.
 */
@Composable
private fun SearchSongRow(
    song: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    hasNote: Boolean,
    canAddToLibrary: Boolean,
    membership: LibraryMembership,
    isWorking: Boolean,
    feedback: LibraryActionFeedback?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onAddToLibrary: () -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        SongListItem(
            title = song.title.orEmpty(),
            artist = song.artist.orEmpty(),
            album = song.shownAlbum,
            durationSeconds = song.durationSec,
            coverArtUrl = libraryCoverArtUrl(song.coverArt, coverArtUrlBuilder),
            onClick = onClick,
            onLongClick = onLongClick,
            isCurrentTrack = isCurrentTrack,
            isPlaying = isPlaying,
            extractBackdropColors = false,
            hasNote = hasNote,
            isExplicit = song.isExplicit,
            isUnavailable = song.isUnplayableAppleImport,
            trailingContent = if (canAddToLibrary && !song.isUnplayableAppleImport) {
                {
                    TrackLibraryButton(
                        membership = membership,
                        onClick = onAddToLibrary,
                        isWorking = isWorking,
                    )
                }
            } else {
                null
            },
        )
        AnimatedVisibility(
            visible = canAddToLibrary && feedback != null,
            enter = expandVertically(YoinMotion.spatialSpring()) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = shrinkVertically(YoinMotion.spatialSpring()) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            val addedLabel = stringResource(R.string.library_search_added)
            feedback?.let { action ->
                val added = membership == LibraryMembership.Added
                Text(
                    text = if (added) addedLabel else action.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        added -> MaterialTheme.colorScheme.primary
                        action.isError -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(start = 76.dp, end = 16.dp, bottom = 10.dp),
                )
            }
        }
    }
}

/**
 * One type's results as cells — Artists or Albums, whichever [results]
 * holds — on the Library grid's columns. Each cell is its own item, so a
 * last row that fills up doesn't re-key and fade the whole row.
 */
@Composable
private fun SearchResultsGrid(
    results: SearchResults,
    gridState: LazyGridState,
    anchor: LibraryGridAnchor,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
    more: LibrarySongsMore = LibrarySongsMore.None,
    onLoadMore: () -> Unit = {}
) {
    // The surface morphs to its pill and back through every width: the grid
    // comes back exactly where it was left (a result opened in a Wide column).
    KeepGridAnchorAcrossWidthChanges(gridState, anchor, exact = true)
    LoadMoreSongsEffect(gridState, more, results.artists.size + results.albums.size, onLoadMore)
    val readColors = libraryColorGate(gridState)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(
        columns = libraryGridCells(),
        state = gridState,
        // Top seam only: no floating bar lives in the search surface.
        modifier = modifier
            .fillMaxSize()
            .seamDissolveViewport { gridState.seamScrolledPx() },
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = navBarBottom + SearchResultsBottomReserve
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(results.artists, key = { artist -> "search-artist-${artist.id}" }) { artist ->
            ArtistGridItem(
                artist = artist,
                coverArtUrl = libraryCoverArtUrl(artist.coverArt, coverArtUrlBuilder),
                onClick = { onArtistClick(artist.id.toString()) },
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring()
                )
            )
        }
        items(results.albums, key = { album -> "search-album-${album.id}" }) { album ->
            AlbumGridItem(
                album = album,
                onClick = { onAlbumClick(album.id.toString()) },
                coverArtUrl = libraryCoverArtUrl(album.coverArt, coverArtUrlBuilder)
                    ?: album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                        ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                extractColors = readColors.value,
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring()
                )
            )
        }
        librarySongsFoot(more, onRetry = onLoadMore)
    }
}

/** One type's results as rows — Songs or Playlists, whichever [results] holds. */
@Composable
private fun SearchResultsList(
    results: SearchResults,
    listState: LazyListState,
    onPlaylistClick: (String) -> Unit,
    coverArtUrlBuilder: ((String) -> String)?,
    songRow: @Composable (Track, Modifier) -> Unit,
    modifier: Modifier = Modifier,
    more: LibrarySongsMore = LibrarySongsMore.None,
    onLoadMore: () -> Unit = {}
) {
    LoadMoreSongsEffect(listState, more, results.playlists.size + results.tracks.size, onLoadMore)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = listState,
        // Top seam only: no floating bar lives in the search surface.
        modifier = modifier
            .fillMaxSize()
            .seamDissolveViewport { listState.seamScrolledPx() },
        contentPadding = PaddingValues(top = 8.dp, bottom = navBarBottom + SearchResultsBottomReserve)
    ) {
        items(results.playlists, key = { playlist -> "search-playlist-${playlist.id}" }) { playlist ->
            PlaylistListItem(
                playlist = playlist,
                onClick = { onPlaylistClick(playlist.id.toString()) },
                coverArtUrl = playlistBackdropArtUrl(playlist, coverArtUrlBuilder),
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring()
                )
            )
        }
        items(results.tracks, key = { song -> "search-song-${song.id}" }) { song ->
            songRow(
                song,
                Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring()
                )
            )
        }
        librarySongsFoot(more, onRetry = onLoadMore)
    }
}

private fun playlistBackdropArtUrl(
    playlist: Playlist,
    coverArtUrlBuilder: ((String) -> String)?,
): String? {
    playlist.coverArt?.let { coverArt ->
        libraryCoverArtUrl(coverArt, coverArtUrlBuilder)?.let { return it }
    }
    if (coverArtUrlBuilder == null) return null
    return playlist.tracks.firstNotNullOfOrNull { song ->
        libraryCoverArtUrl(song.coverArt, coverArtUrlBuilder)
            ?: song.albumId?.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }?.rawId?.let(coverArtUrlBuilder)
    }
}

private fun libraryCoverArtUrl(
    ref: CoverRef?,
    coverArtUrlBuilder: ((String) -> String)?,
): String? = when (ref) {
    null -> null
    is CoverRef.Url -> ref.url
    is CoverRef.SourceRelative -> coverArtUrlBuilder?.invoke(ref.coverArtId)
}

private fun previewArtist(
    rawId: String,
    name: String,
    albumCount: Int,
): Artist = Artist(
    id = MediaId.subsonic(rawId),
    name = name,
    albumCount = albumCount,
    coverArt = null,
)

private fun previewAlbum(
    rawId: String,
    name: String,
    artist: String,
): Album = Album(
    id = MediaId.subsonic(rawId),
    name = name,
    artist = artist,
    artistId = null,
    coverArt = null,
    songCount = null,
    durationSec = null,
    year = null,
    genre = null,
)

private fun previewTrack(
    rawId: String,
    title: String,
    artist: String,
    album: String,
    durationSec: Int,
): Track = Track(
    id = MediaId.subsonic(rawId),
    title = title,
    artist = artist,
    artistId = null,
    album = album,
    albumId = null,
    coverArt = null,
    durationSec = durationSec,
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
)

@Composable
private fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        // Top-heavy: the header belongs to the group BELOW it, so it pulls
        // away from the previous list and sits close to its own.
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp)
            .seamFade(),
    )
}

/**
 * A tab whose payload hasn't arrived yet (`null` in [LibraryUiState.Content]).
 * Distinct from [EmptyState]: loading must never read as "No X found".
 */
@Composable
private fun TabLoadingState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        YoinLoadingIndicator()
    }
}

/**
 * [pullable]: a view's empty state inside Library's pull box. Nothing scrolls
 * here, so it takes the drag the way a list at its top would and hands it on:
 * an empty view can be pulled to read it again like any other. It never moves
 * (no range, no overscroll).
 */
@Composable
private fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    pullable: Boolean = false,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (pullable) {
                    Modifier.verticalScroll(state = rememberScrollState(), overscrollEffect = null)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        ExpressiveSectionPanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = YoinContainerShapes.Card,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
            tonalElevation = 1.dp,
            shadowElevation = 0.dp,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            )
        }
    }
}

// ── Previews ────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryContentArtistsPreview() {
    YoinTheme {
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.Artists,
                artists = listOf(
                    previewArtist(rawId = "1", name = "Radiohead", albumCount = 9),
                    previewArtist(rawId = "2", name = "Pink Floyd", albumCount = 15),
                    previewArtist(rawId = "3", name = "Led Zeppelin", albumCount = 9),
                ),
                albums = emptyList(),
                songs = emptyList(),
                playlists = emptyList(),
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
            ),
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryContentAlbumsPreview() {
    YoinTheme {
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.Albums,
                artists = emptyList(),
                albums = listOf(
                    previewAlbum(rawId = "1", name = "OK Computer", artist = "Radiohead"),
                    previewAlbum(
                        rawId = "2",
                        name = "The Dark Side of the Moon",
                        artist = "Pink Floyd",
                    ),
                ),
                songs = emptyList(),
                playlists = emptyList(),
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
            ),
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryContentSongsPreview() {
    YoinTheme {
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.Songs,
                artists = emptyList(),
                albums = emptyList(),
                songs = listOf(
                    previewTrack(
                        rawId = "1",
                        title = "Paranoid Android",
                        artist = "Radiohead",
                        album = "OK Computer",
                        durationSec = 386,
                    ),
                    previewTrack(
                        rawId = "2",
                        title = "Comfortably Numb",
                        artist = "Pink Floyd",
                        album = "The Wall",
                        durationSec = 382,
                    ),
                ),
                playlists = emptyList(),
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
            ),
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryContentLoadingPreview() {
    YoinTheme {
        LibraryContent(
            uiState = LibraryUiState.Loading,
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryContentErrorPreview() {
    YoinTheme {
        LibraryContent(
            uiState = LibraryUiState.Error(UiText.Raw("Unable to connect to server")),
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibraryContentSearchPreview() {
    YoinTheme {
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.Artists,
                artists = emptyList(),
                albums = emptyList(),
                songs = emptyList(),
                playlists = emptyList(),
                favorites = null,
                searchQuery = "radio",
                searchResults = SearchResults(
                    artists = listOf(
                        previewArtist(rawId = "1", name = "Radiohead", albumCount = 9),
                    ),
                    albums = listOf(
                        previewAlbum(rawId = "1", name = "OK Computer", artist = "Radiohead"),
                    ),
                    tracks = listOf(
                        previewTrack(
                            rawId = "1",
                            title = "Radio Ga Ga",
                            artist = "Queen",
                            album = "The Works",
                            durationSec = 347,
                        ),
                    ),
                ),
                isSearching = false,
            ),
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
        )
    }
}

/** How the Library search field treats a query the view model publishes. */
internal enum class SearchFieldSync {
    /** Same text as the field: nothing to do. */
    InSync,

    /** A query the field itself sent earlier, arriving after newer keystrokes: ignore it. */
    LateEcho,

    /** Changed from outside (a clear, a profile switch): write it into the field. */
    ExternalReset,
}

internal fun searchFieldSync(vmQuery: String, fieldText: String, sent: Set<String>): SearchFieldSync = when (vmQuery) {
    fieldText -> SearchFieldSync.InSync
    in sent -> SearchFieldSync.LateEcho
    else -> SearchFieldSync.ExternalReset
}

@Composable
private fun UnresolvedLinkSearchNote(
    onOpenInBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.open_in_unresolved_link_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onOpenInBrowser,
                modifier = Modifier.handPointer(),
            ) {
                Text(text = stringResource(R.string.open_in_open_in_browser))
            }
        }
    }
}

private fun openHttpUrlSafely(uriHandler: UriHandler, url: String) {
    val safe = url.trim().takeIf {
        it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
    } ?: return
    runCatching { uriHandler.openUri(safe) }
}
