package com.gpo.yoin.ui.library

import com.gpo.yoin.ui.component.shownAlbum
import com.gpo.yoin.ui.component.ProvideFullScreenSearchBarIcons
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import com.gpo.yoin.data.model.albumNameWithoutVersion
import com.gpo.yoin.ui.component.RowEndBadges
import com.gpo.yoin.ui.component.coverKindTag
import com.gpo.yoin.ui.component.nameWithoutKindSuffix
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import com.gpo.yoin.ui.home.HomeAccountAvatarHold
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.home.HomeAccountDeferredPick
import com.gpo.yoin.ui.home.HomeAccountHold
import com.gpo.yoin.ui.home.HomeAccountSwitcherHost
import com.gpo.yoin.R
import com.gpo.yoin.ui.blend.BlendListPane
import com.gpo.yoin.ui.blend.BlendListViewModel
import com.gpo.yoin.ui.inbox.InboxAddSheet
import com.gpo.yoin.ui.inbox.InboxCapacityActivity
import com.gpo.yoin.ui.inbox.InboxFoundUi
import com.gpo.yoin.ui.inbox.InboxPane
import com.gpo.yoin.ui.inbox.InboxRowUi
import com.gpo.yoin.ui.inbox.InboxTextListActions
import com.gpo.yoin.ui.inbox.InboxViewModel
import com.gpo.yoin.ui.inbox.TakeInboxLaunch
import com.gpo.yoin.ui.inbox.openKeptElsewhere
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
// VisualizerData intentionally removed: LibraryScreen consumes a
// pre-smoothed playbackSignal from AudioVisualizerManager instead.
import com.gpo.yoin.symbols.YoinSymbols
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.gpo.yoin.ui.detail.AlbumTrackFocusRequest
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
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.ExpressiveSectionPanel
import com.gpo.yoin.ui.component.ExpressiveSegmentChip
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.durationMetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.SongListItem
import com.gpo.yoin.ui.component.TrackLibraryButton
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinPullToRefreshBox
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.minimumTouchTarget
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyDoodleColumn
import com.gpo.yoin.ui.component.doodle.EmptyStateDoodle
import com.gpo.yoin.ui.component.doodle.doodleSize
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

@Composable
internal fun floatingBottomGroupContentPadding(): Dp =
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
internal fun libraryGridCells(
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

/**
 * The Inbox wired to its view model: the chip (on or off is kept across configuration changes and process death),
 * the list, the "+" sheet, and the capacity page (its own Activity) behind the red mark and the footnote.
 */
@Composable
private fun rememberLibraryInboxSlot(viewModel: InboxViewModel, onOpenArtist: (String) -> Unit): LibraryInboxSlot {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val sheet by viewModel.sheet.collectAsState()
    val landing by viewModel.landing.collectAsState()
    val found by viewModel.found.collectAsState()
    val reveal by viewModel.reveal.collectAsState()
    val landingTarget = remember { com.gpo.yoin.ui.inbox.InboxLandingTarget() }
    var selected by rememberSaveable { mutableStateOf(false) }
    // The kind picked in the chip's split pill (YOI-92), kept for the session; one no longer held reads as All.
    var kind by rememberSaveable { mutableStateOf<com.gpo.yoin.data.inbox.InboxKind?>(null) }
    val kinds = remember(state.rows, state.archived) {
        inboxKindsOffered(state.rows.mapTo(HashSet()) { it.kind } + state.archived.map { it.kind })
    }
    val shownKind = kind?.takeIf { it in kinds }
    // 听歌识曲's haptics (the found confirm is the sheet's own, timed to its cover): out here, so the landing's tick
    // still plays once the sheet has gone.
    val haptics = com.gpo.yoin.ui.experience.rememberYoinHaptics()
    // An artist from Yoin's menus with no link: its own page (YOI-63).
    val currentOpenArtist by rememberUpdatedState(onOpenArtist)
    LaunchedEffect(viewModel) {
        viewModel.artistPages.collect { currentOpenArtist(it) }
    }
    LaunchedEffect(viewModel, context) {
        viewModel.elsewhere.collect { context.openKeptElsewhere(it.way, it.entryId) }
    }
    LaunchedEffect(viewModel) {
        viewModel.recognizeEvents.collect { event ->
            when (event) {
                com.gpo.yoin.ui.inbox.InboxRecognizeEvent.ListeningStarted -> haptics.performLightTick()
                com.gpo.yoin.ui.inbox.InboxRecognizeEvent.NoMatch -> haptics.performPluck(opening = false)
                com.gpo.yoin.ui.inbox.InboxRecognizeEvent.Landed -> haptics.performTick()
                com.gpo.yoin.ui.inbox.InboxRecognizeEvent.Found -> Unit
            }
        }
    }
    val openCapacity = remember(context) { { context.startActivity(InboxCapacityActivity.intent(context)) } }
    // 选图片 (YOI-97): the system photo picker, no permission asked; up to the most one share keeps.
    val pickImages = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(
            com.gpo.yoin.data.inbox.image.InboxImages.MAX_PER_SHARE,
        ),
    ) { uris ->
        viewModel.keepPictures(
            uris.map { com.gpo.yoin.data.inbox.image.sharedImageOf(context.contentResolver, it) },
            com.gpo.yoin.data.inbox.InboxOrigin.Picked,
        )
    }
    TakeInboxLaunch(viewModel, onShowInbox = { selected = true })
    val chip = LibraryInboxChip(
        selected = selected,
        full = state.full,
        onSelectedChange = { selected = it },
        onFullClick = openCapacity,
        parts = inboxTabParts(kinds, shownKind) { kind = it },
    )
    // Library search's Inbox hits (YOI-97): a picture opens its own page over the search; anything else is shown in
    // the Inbox (the search closes, the chip comes on, every kind shown, the entry opened where it is).
    val openFound: (com.gpo.yoin.ui.inbox.InboxRowUi, Boolean) -> Unit = { row, archived ->
        if (row.image != null && !archived) {
            context.startActivity(com.gpo.yoin.ui.inbox.image.InboxImageActivity.intent(context, row.id))
        } else {
            selected = true
            kind = null
            viewModel.reveal(row.id)
        }
    }
    return LibraryInboxSlot(chip, found = found, onOpenFound = openFound) { modifier ->
        InboxPane(
            state = state,
            onAddToLibrary = viewModel::addToLibrary,
            onResearch = viewModel::research,
            onAddClick = { viewModel.openSheet() },
            onCapacityClick = openCapacity,
            modifier = modifier,
            debugCapacityLink = com.gpo.yoin.BuildConfig.DEBUG,
            onArchive = viewModel::archive,
            onUnarchive = viewModel::unarchive,
            onArchiveNoteDismiss = viewModel::dismissArchiveNote,
            // Open in Yoin's routing for kept links: a NetEase / QQ Music playlist no account opens comes back as its
            // page of songs (YOI-63), a playlist or artist nothing in Yoin opens as its link ([viewModel.elsewhere]).
            onOpen = viewModel::open,
            onPlayPlaylist = viewModel::playPlaylist,
            onSavePlaylist = viewModel::savePlaylist,
            actions = com.gpo.yoin.ui.inbox.rememberInboxOriginalActions(viewModel),
            landing = landing,
            landingTarget = landingTarget,
            onLandingShown = viewModel::onLandingShown,
            kindFilter = shownKind,
            onPaste = {
                // A picture on the clipboard goes in as one; text (a link, a song list) through the sheet's paste.
                val picture = com.gpo.yoin.ui.inbox.readClipboardImage(context)
                if (picture != null) {
                    viewModel.keepPictures(
                        listOf(com.gpo.yoin.data.inbox.image.sharedImageOf(context.contentResolver, picture)),
                        com.gpo.yoin.data.inbox.InboxOrigin.Pasted,
                    )
                } else {
                    viewModel.openSheet()
                    viewModel.pasteLink(com.gpo.yoin.ui.inbox.readClipboardText(context))
                }
            },
            onPickImages = {
                pickImages.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                    ),
                )
            },
            onListen = { viewModel.openSheet(com.gpo.yoin.ui.inbox.InboxSheetMode.Recognize) }.takeIf { sheet.canRecognize },
            onOpenImage = { id -> context.startActivity(com.gpo.yoin.ui.inbox.image.InboxImageActivity.intent(context, id)) },
            reveal = reveal,
            onRevealed = viewModel::onRevealed,
        )
        if (sheet.open) {
            InboxAddSheet(
                state = sheet,
                onDismiss = viewModel::closeSheet,
                onPasteText = viewModel::pasteLink,
                onAdd = viewModel::add,
                onBarcode = viewModel::onBarcode,
                onModeChange = viewModel::showMode,
                onIdentify = viewModel::identify,
                onMicPermission = viewModel::onMicPermission,
                onCancelRecognition = viewModel::cancelRecognition,
                recognizeLevel = viewModel.recognizeLevel,
                onAddRecognized = viewModel::addRecognized,
                landingTarget = landingTarget,
                onLandingFlown = viewModel::onLandingFlown,
                onPasteTyping = viewModel::clearPasteProblem,
                onOpenShared = viewModel::openShared,
                textListActions = remember(viewModel) {
                    InboxTextListActions(
                        toggle = viewModel::toggleTextSong,
                        swap = viewModel::swapTextSong,
                        swapAll = viewModel::swapAllTextSongs,
                        save = viewModel::saveTextList,
                    )
                },
            )
        }
    }
}

/**
 * The Inbox in Library: its chip (first in the row) and the view shown while it is on; and what Library search found
 * in it ([found], YOI-97: the Inbox has no search of its own), [onOpenFound] opening one (row, whether archived).
 */
@androidx.compose.runtime.Immutable
class LibraryInboxSlot(
    val chip: LibraryInboxChip,
    val found: com.gpo.yoin.ui.inbox.InboxFoundUi? = null,
    val onOpenFound: (com.gpo.yoin.ui.inbox.InboxRowUi, Boolean) -> Unit = { _, _ -> },
    val content: @Composable (Modifier) -> Unit,
)

/** The Blend tab in Library (YOI-137): present only while Labs Blend is enabled. */
@androidx.compose.runtime.Immutable
class LibraryBlendSlot(
    val chip: LibraryBlendChip,
    // What Library search found among the Blends (YOI-146); null with no query.
    val found: SearchBlendHits? = null,
    val content: @Composable (Modifier) -> Unit,
)

private enum class LibraryBodySurface { Collection, Inbox, Blend }

@Composable
private fun rememberLibraryBlendSlot(
    viewModel: BlendListViewModel?,
    enabled: Boolean,
    onBlendClick: (String) -> Unit,
    onMessage: (String) -> Unit,
    query: String = "",
): LibraryBlendSlot? {
    var selected by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (!enabled && selected) selected = false
    }
    if (!enabled || viewModel == null) return null
    val chip = LibraryBlendChip(
        selected = selected,
        onSelectedChange = { selected = it },
    )
    // Library search looks in the Blends' names too (YOI-146).
    val blendState by viewModel.uiState.collectAsState()
    val blends = (blendState as? com.gpo.yoin.ui.blend.BlendListUiState.Ready)?.blends.orEmpty()
    val foundRows = remember(query, blends) { blendSearch(query, blends) }
    val currentOpen by rememberUpdatedState(onBlendClick)
    val found = remember(query, foundRows, viewModel) {
        foundRows?.let { rows -> SearchBlendHits(query, rows, viewModel.coverResolver) { id -> currentOpen(id) } }
    }
    return LibraryBlendSlot(chip, found = found) { modifier ->
        BlendListPane(
            viewModel = viewModel,
            onBlendClick = onBlendClick,
            onMessage = onMessage,
            modifier = modifier,
        )
    }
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
    // The Inbox (its chip first in the row); null = none.
    inboxViewModel: InboxViewModel? = null,
    // Yoin Blend (YOI-137); shown only when Labs Blend is enabled.
    blendViewModel: BlendListViewModel? = null,
    onBlendClick: (String) -> Unit = {},
    onBlendMessage: (String) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val inbox = inboxViewModel?.let { rememberLibraryInboxSlot(it, onOpenArtist = onArtistClick) }
    // One search (YOI-97): what is typed in Library search is looked for in the Inbox too, shown with the results.
    val typedQuery = (uiState as? LibraryUiState.Content)?.searchQuery.orEmpty()
    LaunchedEffect(inboxViewModel, typedQuery) { inboxViewModel?.search(typedQuery) }
    // An album's or artist's long-press (the collection, search results): its sheet, with 加入收件箱 (YOI-63).
    val appContainer = (LocalContext.current.applicationContext as? com.gpo.yoin.YoinApplication)?.container
    val blendEnabled by remember(appContainer) {
        appContainer?.blendLabsStore?.enabled ?: kotlinx.coroutines.flow.flowOf(false)
    }.collectAsState(initial = appContainer?.blendLabsStore?.isEnabled == true)
    // Library search's avatar (YOI-146, owner: keep the account avatar on the search surface and switch from it, but
    // only once the search is over, so what plays isn't stopped). An account picked there is searched at once through
    // a borrowed source (LibrarySearchAccounts) while the app stays on the one in use; the real switch — which stops
    // playback, as every switch does (ProfileManager.switchTo → PlaybackManager.disconnectForProfileChange) — runs
    // when the search is left: closed, or a result opened (which then opens in that account).
    var searchPick by rememberSaveable { mutableStateOf<String?>(null) }
    val activeProfileId by remember(appContainer) {
        appContainer?.profileManager?.activeProfileId ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    }.collectAsState()
    val pickSearchAccount: (String) -> Unit = { id ->
        val target = id.takeIf { it != activeProfileId }
        searchPick = target
        viewModel.selectSearchAccount(target)
    }
    // Search is being left: the switch its pick waited for starts now, then [after] (in that account once it has
    // landed). Nothing picked, or the account already in use: [after] at once.
    val leaveSearchAccount: (after: () -> Unit) -> Unit = { after ->
        val target = searchPick
        searchPick = null
        if (target == null || target == activeProfileId || accountSwitcher == null) {
            after()
        } else {
            viewModel.forgetSearchAccount()
            if (!accountSwitcher.switchTo(target, onLanded = after)) after()
        }
    }
    val currentLeaveSearchAccount by rememberUpdatedState(leaveSearchAccount)
    val blend = rememberLibraryBlendSlot(
        viewModel = blendViewModel,
        enabled = blendEnabled,
        onBlendClick = { id -> currentLeaveSearchAccount { onBlendClick(id) } },
        onMessage = onBlendMessage,
        query = typedQuery,
    )
    var entityMenu by remember { mutableStateOf<LibraryEntityMenuTarget?>(null) }
    val entityLongClick: ((LibraryEntityMenuTarget) -> Unit)? = remember(appContainer) {
        appContainer?.let { { target: LibraryEntityMenuTarget -> entityMenu = target } }
    }
    entityMenu?.let { target ->
        appContainer?.let { container ->
            LibraryEntityMenuSheet(target = target, container = container, onDismissRequest = { entityMenu = null })
        }
    }
    val notedSongIds by viewModel.notedSongIds.collectAsState()
    val trackLibraryStates by viewModel.trackLibraryStates.collectAsState()
    val workingLibraryTrackIds by viewModel.workingLibraryTrackIds.collectAsState()
    val copyResources = LocalContext.current.resources
    // Grid or rows, the whole collection's, kept on this device (LibraryLayoutStore).
    val layoutContext = LocalContext.current
    val layoutStore = remember(layoutContext) { SharedPrefsLibraryLayoutStore(layoutContext) }
    var libraryLayout by remember(layoutStore) { mutableStateOf(layoutStore.layout()) }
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
            currentLeaveSearchAccount {
            when (navigation) {
                is LibrarySearchNavigation.OpenAlbum -> {
                    navigation.focusTrackId?.let { songId ->
                        AlbumTrackFocusRequest.request(songId.toString(), navigation.id.toString())
                    }
                    openSearchAlbum(navigation.id.toString())
                }
                is LibrarySearchNavigation.OpenArtist -> openSearchArtist(navigation.id.toString())
                is LibrarySearchNavigation.OpenPlaylist -> openSearchPlaylist(navigation.id.toString())
            }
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
        // The search surface's own avatar (YOI-146): the same button and card as the header's, but a pick there waits
        // for the search to be left (HomeAccountDeferredPick).
        HomeAccountSwitcherHost(
            accountSwitcher = accountSwitcher,
            onNavigateToSettings = onNavigateToSettings,
            onEditHome = null,
            deferred = HomeAccountDeferredPick(target = searchPick, onPick = { card -> pickSearchAccount(card.id) }),
        ) { searchAccount ->
        val searchAccountButton: (@Composable (Modifier) -> Unit)? = searchAccount.account?.let { card ->
            { buttonModifier ->
                HomeAccountButton(
                    card = card,
                    onClick = searchAccount.onOpen,
                    hidden = searchAccount.windowUp,
                    onAvatarPositioned = searchAccount.onAnchor,
                    needsReconnect = searchAccount.needsReconnect,
                    quickSwitch = searchAccount.quickSwitch,
                    modifier = buttonModifier,
                )
            }
        }
        // Opening what search found leaves the search: in the account picked there, once the switch has landed.
        val searchInbox = inbox?.let { slot ->
            LibraryInboxSlot(
                chip = slot.chip,
                found = slot.found,
                onOpenFound = { row, archived -> leaveSearchAccount { slot.onOpenFound(row, archived) } },
                content = slot.content,
            )
        }
        Box(modifier = modifier.then(inView)) {
            CompositionLocalProvider(LocalLibraryEntityLongClick provides entityLongClick) {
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
                    onSearchArtistClick = { id -> leaveSearchAccount { openSearchArtist(id) } },
                    onSearchAlbumClick = { id -> leaveSearchAccount { openSearchAlbum(id) } },
                    onSearchPlaylistClick = { id -> leaveSearchAccount { openSearchPlaylist(id) } },
                    onSongClick = onSongClick,
                    onFavoriteSongClick = onFavoriteSongClick,
                    onSongsListClick = onSongsListClick,
                    onSearchSongClick = { track, queue, index ->
                        leaveSearchAccount { onSearchSongClick(track, queue, index) }
                    },
                    onSearchNoteClick = { note, track -> leaveSearchAccount { onSearchNoteClick(note, track) } },
                    onSearchLedgerAlbumClick = { album -> leaveSearchAccount { onSearchLedgerAlbumClick(album) } },
                    onSongLongClick = onSongLongClick,
                    collapseSearchOnOpen = collapseSearchOnOpen,
                    searchCollapseTrigger = searchCollapseTrigger,
                    onAddSongToLibrary = viewModel::addSongToLibrary,
                    onCreatePlaylist = viewModel::createPlaylist,
                    onRetry = viewModel::refresh,
                    onRefresh = viewModel::pullRefresh,
                    coverArtUrlBuilder = viewModel::buildCoverArtUrl,
                    headerAction = accountButton,
                    searchHeaderAction = searchAccountButton,
                    onSearchClosed = { leaveSearchAccount {} },
                    modifier = Modifier.fillMaxSize(),
                    libraryLayout = libraryLayout,
                    onLibraryLayoutChange = { picked ->
                        libraryLayout = picked
                        layoutStore.setLayout(picked)
                    },
                    inbox = searchInbox,
                    blend = blend,
                )
            }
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
    // The search surface's corner control (YOI-146: the account avatar, whose picks wait); null = none.
    searchHeaderAction: (@Composable (Modifier) -> Unit)? = null,
    // The search surface was left (closed): a pick on its avatar is switched to now.
    onSearchClosed: () -> Unit = {},
    // The collection's grid (every view's): the tip page's demo scrolls it on cue.
    allGridState: LazyGridState? = null,
    // Grid (the default) or rows, for the whole collection; LibraryScreen keeps the choice
    // (LibraryLayoutStore). Left unhoisted, the page keeps it itself.
    libraryLayout: LibraryLayout? = null,
    onLibraryLayoutChange: (LibraryLayout) -> Unit = {},
    // The Inbox's chip and view (docs/design.md › Inbox); null = no Inbox chip (previews, the tip pages' demos).
    inbox: LibraryInboxSlot? = null,
    // Yoin Blend's chip and view (YOI-137); null when Labs Blend is off.
    blend: LibraryBlendSlot? = null,
) {
    var ownLayout by rememberSaveable { mutableStateOf(LibraryLayout.Grid) }
    val shownLayout = libraryLayout ?: ownLayout
    val changeLayout: (LibraryLayout) -> Unit = { picked ->
        ownLayout = picked
        onLibraryLayoutChange(picked)
    }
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
                        // The cut cable over the message, where there is room for it.
                        EmptyDoodleColumn(
                            doodle = EmptyDoodle.Offline,
                            reserve = ErrorReserve,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = state.message.asString(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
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
                            searchHeaderAction = searchHeaderAction,
                            onSearchClosed = onSearchClosed,
                            allGridState = allGridState,
                            libraryLayout = shownLayout,
                            onLibraryLayoutChange = changeLayout,
                            inbox = inbox,
                            blend = blend,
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
    searchHeaderAction: (@Composable (Modifier) -> Unit)? = null,
    onSearchClosed: () -> Unit = {},
    allGridState: LazyGridState? = null,
    libraryLayout: LibraryLayout = LibraryLayout.Grid,
    onLibraryLayoutChange: (LibraryLayout) -> Unit = {},
    inbox: LibraryInboxSlot? = null,
    blend: LibraryBlendSlot? = null,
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

    // The collection's one grid (every view is a filter over it, LibraryCollection): its
    // position outlives the views, each of which comes back where it was left.
    val collectionGrid = allGridState ?: rememberLazyGridState()

    // The views' own sub-views, picked in the chip row's split pills (YOI-92) and kept for the session: Albums'
    // kind (the tips' demo phone drives it from outside, LocalLibraryKindFilter) and Favorites' group. Playlists'
    // By You is the view model's.
    val ownKindFilter = rememberSaveable { mutableStateOf(ReleaseKindFilter.All) }
    val kindFilter = LocalLibraryKindFilter.current ?: ownKindFilter
    val favoritesSection = rememberSaveable { mutableStateOf<LibraryFavoritesSection?>(null) }
    val tabParts = rememberLibraryTabParts(state, kindFilter, favoritesSection, onPlaylistsByYouChange)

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
    // The Inbox's or Blend's chip on the search surface (YOI-146): what it lists instead of the service's types.
    var searchExtra by rememberSaveable { mutableStateOf<LibrarySearchExtra?>(null) }
    val currentSearchClosed by rememberUpdatedState(onSearchClosed)
    LaunchedEffect(searchBarState.currentValue) {
        if (searchBarState.currentValue != SearchBarValue.Collapsed) {
            wasSearchExpanded = true
        } else if (wasSearchExpanded) {
            wasSearchExpanded = false
            pendingHideKeyboard = false
            // Search is left: an account picked on its avatar is switched to now (YOI-146).
            currentSearchClosed()
            if (keepQueryOnCollapse) {
                keepQueryOnCollapse = false
            } else {
                searchExtra = null
                if (
                    state.searchQuery.isNotBlank() ||
                    state.searchFilter != LibrarySearchFilter.All ||
                    state.searchUnresolvedUrl != null
                ) {
                    onClearSearch()
                }
            }
        }
    }
    val leaveSearch: () -> Unit = {
        if (collapseSearchOnOpen && searchBarState.currentValue == SearchBarValue.Expanded) {
            keepQueryOnCollapse = true
            scope.launch { searchBarState.animateToCollapsed() }
        }
    }
    // Out of search altogether (the query goes, as on close): a result that lives in Library itself, an Inbox entry
    // (YOI-97), is shown there.
    val closeSearch: () -> Unit = {
        if (searchBarState.currentValue != SearchBarValue.Collapsed) {
            keepQueryOnCollapse = false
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
        // Expanded, the account avatar sits in the surface's top-right corner, as in Library's header (YOI-146): the
        // row spans the surface and the field gives way to it. Only modifiers change, so the field keeps its focus.
        val avatarInCorner = expanded && searchHeaderAction != null
        Box(
            modifier = Modifier
                .then(if (avatarInCorner) Modifier.fillMaxWidth() else Modifier)
                .onFocusChanged { focusState ->
                    if (focusState.hasFocus && pendingHideKeyboard) {
                        inputFocusTick += 1
                    }
                },
        ) {
            SearchBarDefaults.InputField(
                modifier = if (avatarInCorner) {
                    Modifier.fillMaxWidth().padding(end = SearchAvatarReserve)
                } else {
                    Modifier
                },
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
                        .padding(start = 52.dp, end = 48.dp + if (avatarInCorner) SearchAvatarReserve else 0.dp),
                )
            }
            if (avatarInCorner) {
                searchHeaderAction?.invoke(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp))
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
                tabParts = tabParts,
                onNavigateToSettings = onNavigateToSettings,
                headerAction = headerAction,
                inbox = inbox?.chip,
                blend = blend?.chip,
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
                tabParts = tabParts,
                onNavigateToSettings = onNavigateToSettings,
                headerAction = headerAction,
                inbox = inbox?.chip,
                blend = blend?.chip,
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
                    tabParts = tabParts,
                    inbox = inbox?.chip,
                    blend = blend?.chip,
                )
            }
            // A pull on any view reads that view again (iOS's .refreshable). The
            // views never move for it: the indicator alone comes down from under
            // this box's top edge, the same line their items dissolve into
            // (seamDissolveViewport), so at rest the seam has nothing to cut and
            // the fixed header and chips above stay as they are.
            // The Inbox chip on: its own view in the collection's place, cross-faded.
            val bodySurface = when {
                inbox?.chip?.selected == true -> LibraryBodySurface.Inbox
                blend?.chip?.selected == true -> LibraryBodySurface.Blend
                else -> LibraryBodySurface.Collection
            }
            AnimatedContent(
                targetState = bodySurface,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "librarySurface",
                modifier = Modifier.weight(1f),
            ) { surface ->
                when (surface) {
                    LibraryBodySurface.Inbox -> {
                        if (inbox != null) inbox.content(Modifier.fillMaxSize())
                    }

                    LibraryBodySurface.Blend -> {
                        if (blend != null) blend.content(Modifier.fillMaxSize())
                    }

                    LibraryBodySurface.Collection -> {
                        YoinPullToRefreshBox(
                            isRefreshing = state.isRefreshing,
                            onRefresh = {
                                haptics.performTick()
                                onRefresh?.invoke()
                            },
                            enabled = onRefresh != null,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            // Spans the page gutter (overhangEnd) so the fast scroller's handle
                            // hugs the page's edge, and keeps its content off it with padding.
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .overhangEnd(scrollerEndOverhang)
                                    .testTag(LIBRARY_VIEW_TAG)
                                    .padding(end = scrollerEndOverhang),
                            ) {
                                LibraryCollection(
                                    state = state,
                                    layout = libraryLayout,
                                    onLayoutChange = onLibraryLayoutChange,
                                    gridState = collectionGrid,
                                    scrollerEndOverhang = scrollerEndOverhang,
                                    activeSongId = activeSongId,
                                    isPlaying = isPlaying,
                                    notedSongIds = notedSongIds,
                                    onSortSelected = onSortSelected,
                                    onArtistClick = onArtistClick,
                                    onAlbumClick = onAlbumClick,
                                    onPlaylistClick = onPlaylistClick,
                                    onSongsListClick = onSongsListClick,
                                    onFavoriteSongClick = onFavoriteSongClick,
                                    onSongLongClick = { song -> onSongLongClick(song) {} },
                                    onReshuffleSongs = onReshuffleSongs,
                                    onLoadMoreSongs = onLoadMoreSongs,
                                    onCreatePlaylist = onCreatePlaylist.takeIf { state.canCreatePlaylists },
                                    coverArtUrlBuilder = coverArtUrlBuilder,
                                    kindFilter = kindFilter.value,
                                    favoritesSection = favoritesSection.value,
                                )
                            }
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
            // Library's own chips and order (YOI-146): 收件箱, Blend, then the views, Memories last.
            LibrarySearchChipRow(
                catalogScope = state.searchCatalogScope(),
                selectedScope = state.searchScope,
                onScopeSelected = onSearchScopeSelected,
                filters = state.availableSearchFilters,
                selectedFilter = state.searchFilter,
                onFilterSelected = onSearchFilterSelected,
                extra = searchExtra?.takeIf { (it == LibrarySearchExtra.Inbox && inbox != null) || (it == LibrarySearchExtra.Blend && blend != null) },
                onExtraSelected = { searchExtra = it },
                fillCanvas = fillCanvas,
                showInbox = inbox != null,
                showBlend = blend != null,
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
            val otherAccount = state.searchAccount != null
            val openInboxHit: (InboxRowUi, Boolean) -> Unit = { row, archived ->
                // A picture opens its own page over the search; anything else is shown in the Inbox.
                if (row.image == null || archived) closeSearch()
                inbox?.onOpenFound?.invoke(row, archived)
            }
            val blendHits = blend?.found?.let { hits ->
                SearchBlendHits(hits.query, hits.rows, hits.coverResolver) { id ->
                    leaveSearch()
                    hits.onOpen(id)
                }
            }
            val shownExtra = searchExtra?.takeIf {
                (it == LibrarySearchExtra.Inbox && inbox != null) || (it == LibrarySearchExtra.Blend && blend != null)
            }
            val entityLongClick = LocalLibraryEntityLongClick.current
            // The Inbox's and Blend's chips list their own hits in the results' place, cross-faded (YOI-146).
            // 全屏搜索面是独立 surface,不在上面的限宽列里 —— 结果列表
            // 单独走同一套宽度策略(Wide 铺满、其余夹宽,helper 自带
            // fillMaxWidth)。
            AnimatedContent(
                targetState = shownExtra,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "searchExtra",
                modifier = Modifier
                    .weight(1f)
                    .libraryPageWidth(fillCanvas),
            ) { extra ->
                if (extra != null) {
                    val extraQuery = remember(state.searchQuery) { SearchQuery(state.searchQuery) }
                    SearchExtraList(
                        extra = extra,
                        query = extraQuery,
                        listState = rememberLazyListState(),
                        inbox = inbox?.found,
                        onInboxOpen = openInboxHit,
                        blend = blendHits,
                        bottomReserve = SearchResultsBottomReserve,
                        empty = {
                            EmptyState(message = stringResource(R.string.library_empty_search), doodle = EmptyDoodle.NoResults)
                        },
                    )
                } else {
                    CompositionLocalProvider(
                        LocalLibraryEntityLongClick provides entityLongClick.takeUnless { otherAccount },
                    ) {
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
                        // Another account's results add nothing to, and open no menu on, the account in use (YOI-146).
                        canAddToLibrary = state.canAddToLibrary && !otherAccount,
                        trackLibraryStates = trackLibraryStates,
                        workingLibraryTrackIds = workingLibraryTrackIds,
                        libraryActionFeedback = state.libraryActionFeedback,
                        onArtistClick = fromSearch(onSearchArtistClick),
                        onAlbumClick = fromSearch(onSearchAlbumClick),
                        onPlaylistClick = fromSearch(onSearchPlaylistClick),
                        onSongClick = onSearchSongClick,
                        onSongLongClick = if (otherAccount) null else { song -> onSongLongClick(song, leaveSearch) },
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
                        inboxFound = inbox?.found,
                        onInboxOpen = openInboxHit,
                        blendFound = blendHits,
                        onShowAllInbox = { searchExtra = LibrarySearchExtra.Inbox },
                        onShowAllBlend = { searchExtra = LibrarySearchExtra.Blend },
                        // 全屏搜索面是独立 surface,不在上面的限宽列里 —— 结果列表
                        // 单独走同一套宽度策略(Wide 铺满、其余夹宽,helper 自带
                        // fillMaxWidth)。
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryFilterChips(
    tabs: List<LibraryTab>,
    selectedTab: LibraryTab,
    onTabSelected: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
    tabParts: (LibraryTab) -> LibraryTabParts? = { null },
    inbox: LibraryInboxChip? = null,
    blend: LibraryBlendChip? = null,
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
        parts = tabParts,
        inbox = inbox,
        blend = blend,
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

/** The search field's room left for the account avatar in the surface's corner (48dp button, its 8dp margin). */
private val SearchAvatarReserve = 56.dp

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
    tabParts: (LibraryTab) -> LibraryTabParts? = { null },
    inbox: LibraryInboxChip? = null,
    blend: LibraryBlendChip? = null,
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
                tabParts = tabParts,
                inbox = inbox,
                blend = blend,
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
private fun ArtistGridItem(
    artist: Artist,
    coverArtUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        // The portrait lifts under the pointer itself (elasticPress); no rectangular wash over the circle (YOI-97).
        modifier = modifier.handPointer().noRippleClickable(interactionSource = interactionSource, onClick = onClick),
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

@Composable
internal fun CreatePlaylistDialog(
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
internal fun PlaylistMeta(playlist: Playlist, modifier: Modifier = Modifier) {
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
internal fun SearchResultsContent(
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
    // What the query found in the Inbox (YOI-97: it has no search of its own): a section of All, under the best match.
    inboxFound: InboxFoundUi? = null,
    onInboxOpen: (row: InboxRowUi, archived: Boolean) -> Unit = { _, _ -> },
    // The Blends the query named (YOI-146): a section of All, after the Inbox's.
    blendFound: SearchBlendHits? = null,
    // All's Show all on the Inbox's / Blend's section: their own chip (YOI-146); null = the Inbox's grows in place.
    onShowAllInbox: (() -> Unit)? = null,
    onShowAllBlend: () -> Unit = {},
) {
    val haptics = rememberYoinHaptics()
    val inboxHits = inboxFound?.takeUnless { it.isEmpty }
    val blendHits = blendFound?.takeUnless { it.rows.isEmpty() }
    // The ledger, the Inbox and Blend answer first: their hits show while the service is still searching.
    if (isSearching && memories.isEmpty && inboxHits == null && blendHits == null) {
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
        EmptyDoodleColumn(
            doodle = EmptyDoodle.Offline,
            reserve = ErrorReserve,
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = searchError.asString(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

    if (searchResults == null && memories.isEmpty && inboxHits == null && blendHits == null) return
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
            shownFilter == LibrarySearchFilter.All && page.isEmpty && inboxHits == null && blendHits == null ->
                EmptyState(message = stringResource(R.string.library_empty_search), doodle = EmptyDoodle.NoResults)
            shownFilter == LibrarySearchFilter.All -> SearchAllTiles(
                page = page,
                inbox = inboxHits,
                onInboxOpen = onInboxOpen,
                blend = blendHits,
                onShowAllInbox = onShowAllInbox,
                onShowAllBlend = onShowAllBlend,
                query = query,
                providerName = providerName,
                listState = scrollMemory.listState(resultsQuery, resultsScope, shownFilter),
                actions = actions,
                coverArtUrlBuilder = coverArtUrlBuilder,
                columns = searchTileColumns(),
                bottomReserve = SearchResultsBottomReserve,
            )
            shown.isEmpty -> EmptyState(message = stringResource(R.string.library_empty_search), doodle = EmptyDoodle.NoResults)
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

/** The All page's tile columns: Home's three on a phone, the container's cover columns wider. */
@Composable
private fun searchTileColumns(): Int {
    val windowInfo = LocalYoinWindowInfo.current
    if (windowInfo.layoutMode == LayoutMode.Compact && !windowInfo.isCompactHeight) return 3
    return windowInfo.feedCoverColumns.coerceIn(3, 8)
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
                    fadeInSpec = null,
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
                    fadeInSpec = null,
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
                    fadeInSpec = null,
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring()
                )
            )
        }
        items(results.tracks, key = { song -> "search-song-${song.id}" }) { song ->
            songRow(
                song,
                Modifier.animateItem(
                    fadeInSpec = null,
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring()
                )
            )
        }
        librarySongsFoot(more, onRetry = onLoadMore)
    }
}

internal fun playlistBackdropArtUrl(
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

internal fun libraryCoverArtUrl(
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
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        // Top-heavy: the header belongs to the group BELOW it, so it pulls
        // away from the previous list and sits close to its own.
        modifier = modifier
            .padding(start = horizontalPadding, end = horizontalPadding, top = 18.dp, bottom = 6.dp)
            .seamFade(),
    )
}

/**
 * [pullable]: a view's empty state inside Library's pull box. Nothing scrolls
 * here, so it takes the drag the way a list at its top would and hands it on:
 * an empty view can be pulled to read it again like any other. It never moves
 * (no range, no overscroll). [doodle] draws over the line where the view has
 * room for it (an empty crate for a view, the magnifier for a search).
 */
@Composable
internal fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    pullable: Boolean = false,
    doodle: EmptyDoodle = EmptyDoodle.EmptyLibrary,
    horizontalPadding: Dp = 16.dp,
) {
    // Measured outside the scroll: inside it the height is unbounded.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val doodleSize = doodleSize(maxWidth - 48.dp, maxHeight, reserve = EmptyLineReserve)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding)
                .then(
                    if (pullable) {
                        Modifier.verticalScroll(state = rememberScrollState(), overscrollEffect = null)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            // The line centred under the doodle, on the page itself: no panel (owner 2026-12-02).
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (doodleSize != null) {
                    EmptyStateDoodle(doodle, Modifier.size(doodleSize))
                    Spacer(Modifier.height(16.dp))
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Room an empty view keeps for its line (and some air) under the doodle. */
private val EmptyLineReserve = 96.dp

/** Room the error keeps for its message, buttons and diagnostics under the doodle. */
private val ErrorReserve = 180.dp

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
