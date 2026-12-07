package com.gpo.yoin.ui.navigation

import com.gpo.yoin.data.memory.mediaId
import com.gpo.yoin.ui.memories.MemoryOtherProfile
import com.gpo.yoin.ui.library.seekWhenCurrent
import com.gpo.yoin.ui.detail.AlbumTrackFocusRequest
import com.gpo.yoin.ui.detail.ScrapbookFocusRequest
import com.gpo.yoin.shared.data.model.MediaRef
import com.gpo.yoin.shared.search.NoteOpenAction
import com.gpo.yoin.shared.search.NoteSearchHit
import com.gpo.yoin.shared.search.noteOpenTarget
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.lifecycle.withResumed
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.OpenInHitAction
import com.gpo.yoin.data.openin.OpenInRequest
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.ui.openin.OpenInCard
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.player.PlayableQueue
import com.gpo.yoin.player.PlaybackEvent
import com.gpo.yoin.player.SpotifyConnectFailure
import com.gpo.yoin.player.startWindowQueue
import com.gpo.yoin.ui.component.BarEditPose
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.LocalSharedPageBackground
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.rememberNeutralPageWash
import com.gpo.yoin.ui.detail.AlbumDetailActivity
import com.gpo.yoin.ui.detail.ArtistDetailActivity
import com.gpo.yoin.ui.detail.DetailLaunchMode
import com.gpo.yoin.ui.detail.PlaylistDetailActivity
import com.gpo.yoin.ui.detail.findActivityOrNull
import com.gpo.yoin.ui.detail.hasOverlayHidingBottomBar
import com.gpo.yoin.ui.detail.launchDetailFromShell
import com.gpo.yoin.ui.detail.prefetchAlbumDetail
import com.gpo.yoin.ui.detail.prefetchArtistDetail
import com.gpo.yoin.ui.detail.prefetchPlaylistDetail
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.TrackMenuSheet
import com.gpo.yoin.ui.experience.DetailBackPhase
import com.gpo.yoin.ui.experience.EdgeSplitSide
import com.gpo.yoin.ui.experience.HomeSurface
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalPaneWidthInMotion
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.LocalWindowCovered
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import com.gpo.yoin.ui.experience.hasChromeHandoff
import com.gpo.yoin.ui.experience.hasDetailPane
import com.gpo.yoin.ui.experience.rememberEdgeSplitSide
import com.gpo.yoin.ui.experience.reconcileMemoriesSurface
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.experience.voteHighFrameRate
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import com.gpo.yoin.ui.home.HomeScreen
import com.gpo.yoin.ui.home.HomeSongTap
import com.gpo.yoin.ui.home.HomeViewModel
import com.gpo.yoin.ui.home.LocalMemoryBubbleShell
import com.gpo.yoin.ui.home.LyricHighlightViewModel
import com.gpo.yoin.ui.home.MadeForYouViewModel
import com.gpo.yoin.ui.echoes.EchoesViewModel
import com.gpo.yoin.ui.home.OtherProfilesViewModel
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerViewModel
import com.gpo.yoin.ui.home.edit.HomeEditExitReason
import com.gpo.yoin.ui.home.edit.rememberHomeEditController
import com.gpo.yoin.ui.home.rememberMemoryBubbleShell
import com.gpo.yoin.ui.home.reportMemoryBubbleShellPresses
import com.gpo.yoin.ui.library.LibraryScreen
import com.gpo.yoin.ui.library.LibrarySearchScope
import com.gpo.yoin.ui.library.LibraryViewModel
import com.gpo.yoin.ui.memories.MemoriesScreen
import com.gpo.yoin.ui.memories.MemoriesViewModel
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.MemoryEntry
import com.gpo.yoin.ui.memories.MemorySwitchGate
import com.gpo.yoin.ui.memories.MemorySwitchNotice
import com.gpo.yoin.ui.memories.rememberMemoriesHomeBehind
import com.gpo.yoin.ui.memories.rememberMemoriesHostPose
import com.gpo.yoin.ui.memories.rememberMemorySwitchGate
import com.gpo.yoin.ui.memories.toPlaybackActivityContext
import com.gpo.yoin.ui.navigation.back.OverlayChromeVisibility
import com.gpo.yoin.ui.navigation.back.ShellBackOwner
import com.gpo.yoin.ui.navigation.back.rememberDetailBackEnteringModifier
import com.gpo.yoin.ui.navigation.back.rememberShellBarChromeMorph
import com.gpo.yoin.ui.navigation.back.noteShellSurface
import com.gpo.yoin.ui.navigation.back.resolveShellBackOwner
import com.gpo.yoin.ui.navigation.keyboard.ShellShortcut
import com.gpo.yoin.ui.navigation.keyboard.ShellShortcutHost
import com.gpo.yoin.ui.navigation.keyboard.ShellShortcutSink
import com.gpo.yoin.ui.navigation.keyboard.isAvailable
import com.gpo.yoin.ui.navigation.pane.DetailColumnsLayout
import com.gpo.yoin.ui.navigation.pane.DetailPaneCloseHandler
import com.gpo.yoin.ui.navigation.pane.DetailPaneDivider
import com.gpo.yoin.ui.navigation.pane.DetailPaneHost
import com.gpo.yoin.ui.navigation.pane.DetailPaneRoute
import com.gpo.yoin.ui.navigation.pane.DetailPaneViewModelStoreOwner
import com.gpo.yoin.ui.navigation.pane.PaneBarRegistry
import com.gpo.yoin.ui.navigation.pane.TwoColumnsMinWidth
import com.gpo.yoin.ui.navigation.pane.animateOpen
import com.gpo.yoin.ui.navigation.pane.awaitPrewarm
import com.gpo.yoin.ui.navigation.pane.awaitSteadyFrames
import com.gpo.yoin.ui.navigation.pane.detailPaneClosePreview
import com.gpo.yoin.ui.navigation.pane.rememberColumnWindowInfos
import com.gpo.yoin.ui.navigation.pane.rememberDetailPaneState
import com.gpo.yoin.ui.navigation.pane.rememberPaneSplitState
import com.gpo.yoin.ui.navigation.pane.requestColumn
import com.gpo.yoin.ui.navigation.pane.snapClosed
import com.gpo.yoin.ui.detail.DetailPageKind
import com.gpo.yoin.ui.navigation.zoom.DetailZoomController
import com.gpo.yoin.ui.navigation.zoom.DetailZoomPage
import com.gpo.yoin.ui.navigation.zoom.DetailZoomTransitions
import com.gpo.yoin.ui.navigation.zoom.LocalDetailZoom
import com.gpo.yoin.ui.navigation.zoom.ZoomBackLog
import com.gpo.yoin.ui.nowplaying.NowPlayingAccessories
import com.gpo.yoin.ui.nowplaying.LocalNowPlayingPanelBeside
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingPanelMinContentWidth
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.PillMorph
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.rememberBarTransport
import com.gpo.yoin.ui.nowplaying.besideNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.canOpenNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.nowPlayingCoversHome
import com.gpo.yoin.ui.nowplaying.pageBesideNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelInset
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelMotion
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingStageProgress
import com.gpo.yoin.ui.nowplaying.rememberPillMorph
import com.gpo.yoin.ui.nowplaying.rememberShownNowPlayingFrame
import com.gpo.yoin.ui.nowplaying.rememberWindowWidthDp
import com.gpo.yoin.ui.settings.SettingsActivity
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.widget.TakeWidgetDetailRequest
import com.gpo.yoin.widget.WidgetDetailRequest
import com.gpo.yoin.widget.WidgetEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun YoinNavHost(
    modifier: Modifier = Modifier,
    widgetDetailRequest: WidgetDetailRequest? = null,
    onWidgetDetailConsumed: (WidgetDetailRequest) -> Boolean = { false },
) {
    SharedTransitionLayout(modifier = modifier) {
        val sharedTransitionScope = this
        val context = LocalContext.current
        val app = context.applicationContext as YoinApplication
        // Activity launches serve every window WITHOUT a detail column (Wide +
        // tall windows host details as a column inside YoinShell instead —
        // adaptive principle 3). INVARIANT: cross-window bar choreography
        // exists ONLY when the shell is Compact, has a bottom bar, and will
        // be fully covered — every other configuration launches without the
        // hand-off.
        val shellWindowInfo = LocalYoinWindowInfo.current
        val detailLaunchMode = {
            when {
                // 竖屏底栏（Compact、非 Tabletop）与手机横屏的分离式组：两个
                // 窗口的 Button Group 逐像素同位，完整交接。居中底栏（Medium
                // 整窗）的详情形态换了排布（外提动作 + 定宽 pill），不做跨窗口
                // morph → 纯推入；Tabletop 照旧纯推入。
                shellWindowInfo.hasChromeHandoff -> DetailLaunchMode.FullChoreography
                else -> DetailLaunchMode.PlainPush
            }
        }
        val nowPlayingViewModel: NowPlayingViewModel = viewModel(
            factory = NowPlayingViewModel.Factory(app.container),
        )

        // Album / Artist / Playlist pages on a window without the Wide detail column:
        // under the Zoom (default) and Slide page transitions they push onto this
        // Navigation 3 NavDisplay, so push, pop, and predictive back run inside one
        // window with 1:1 finger tracking; Standard launches them as Activities.
        val transitionStyle = DetailNav3Transitions.style
        val nav3DetailEnabled = transitionStyle != DetailTransitionStyle.Standard
        val zoomEnabled = transitionStyle == DetailTransitionStyle.Zoom
        // The card ↔ page hand-off of the zoom (ui/navigation/zoom): taps note their
        // card here, shell pushes claim it into the route.
        val zoomController = remember { DetailZoomController() }
        val backStack = rememberNavBackStack(YoinRoute.Shell)
        // The page on top has finished arriving and covers the shell (it then skips drawing).
        // Cleared by every push and pop before their first frame; entries set it once settled.
        var topPageSettled by remember { mutableStateOf(false) }
        var nextRouteInstance by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(1L) }
        var pendingBackAfterFlight by remember { mutableStateOf(false) }
        val popPage: () -> Boolean = remember(backStack) {
            {
                if (backStack.size > 1) {
                    // A committed back gesture on a zoom page is taken over: the page keeps its
                    // route while it flies into its card, and pops itself once it has landed.
                    ZoomBackLog.d { "popPage top=${backStack.lastOrNull()} size=${backStack.size} flying=${zoomController.flying}" }
                    if (zoomController.flying != null) {
                        // Back again while a page flies home: it is already going; the page under it
                        // goes back too, once it has landed (rapid double back).
                        pendingBackAfterFlight = true
                    } else if (!zoomController.takeOverPop((backStack.lastOrNull() as? YoinRoute)?.zoomKeyOrNull)) {
                        topPageSettled = false
                        backStack.removeLastOrNull()
                    }
                    true
                } else {
                    false
                }
            }
        }
        // A card tapped while a page flies home (Home takes touches once a back is committed): the
        // flying page lands now and its route goes, then the new page opens over Home alone.
        val landFlightForOpen: () -> Unit = remember(zoomController) {
            {
                if (zoomController.finishFlightNow()) {
                    pendingBackAfterFlight = false
                    ZoomBackLog.d { "open during a flight: landed it first, top=${backStack.lastOrNull()}" }
                }
            }
        }
        val currentZoomEnabled by rememberUpdatedState(zoomEnabled)
        val zoomKeyFor: (DetailPageKind, String) -> String? = remember(zoomController) {
            { kind, id -> if (currentZoomEnabled) zoomController.claim(kind, id) else null }
        }
        // A push takes the tapped card's zoom key when there is one (a Home / Library card, an
        // artist page's release): the page zooms out of it. Every other push slides.
        val pushNav3Album: (String) -> Unit = remember(backStack) {
            { albumId ->
                landFlightForOpen()
                // The same page again right on top of itself (a double tap): nothing to open.
                if ((backStack.lastOrNull() as? YoinRoute.Album)?.albumId != albumId) {
                    topPageSettled = false
                    val id = nextRouteInstance++
                    // A card on the page tapped for it (an artist's release): the page zooms out of it.
                    val zoomKey = zoomKeyFor(DetailPageKind.Album, albumId)
                    backStack.add(YoinRoute.Album(albumId = albumId, instanceId = id, zoomKey = zoomKey))
                }
            }
        }
        val pushNav3Artist: (String) -> Unit = remember(backStack) {
            { artistId ->
                landFlightForOpen()
                // The same page again right on top of itself (a double tap): nothing to open.
                if ((backStack.lastOrNull() as? YoinRoute.Artist)?.artistId != artistId) {
                    topPageSettled = false
                    val id = nextRouteInstance++
                    // A card on the page tapped for it (an artist's release): the page zooms out of it.
                    val zoomKey = zoomKeyFor(DetailPageKind.Artist, artistId)
                    backStack.add(YoinRoute.Artist(artistId = artistId, instanceId = id, zoomKey = zoomKey))
                }
            }
        }
        val pushNav3Playlist: (String) -> Unit = remember(backStack) {
            { playlistId ->
                landFlightForOpen()
                // The same page again right on top of itself (a double tap): nothing to open.
                if ((backStack.lastOrNull() as? YoinRoute.Playlist)?.playlistId != playlistId) {
                    topPageSettled = false
                    val id = nextRouteInstance++
                    // A card on the page tapped for it (an artist's release): the page zooms out of it.
                    val zoomKey = zoomKeyFor(DetailPageKind.Playlist, playlistId)
                    backStack.add(YoinRoute.Playlist(playlistId = playlistId, instanceId = id, zoomKey = zoomKey))
                }
            }
        }
        // Diagnostics (ZoomBack, off unless enabled on the device): the window's back gesture as
        // NavDisplay's dispatcher sees it, and the back stack's top.
        val windowBackOwner = LocalNavigationEventDispatcherOwner.current
        LaunchedEffect(windowBackOwner) {
            windowBackOwner?.navigationEventDispatcher?.transitionState?.collect { gesture ->
                ZoomBackLog.d {
                    when (gesture) {
                        is androidx.navigationevent.NavigationEventTransitionState.InProgress ->
                            "window dispatcher InProgress progress=%.3f".format(gesture.latestEvent.progress)
                        else -> "window dispatcher $gesture"
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            androidx.compose.runtime.snapshotFlow { backStack.lastOrNull() to backStack.size }.collect { (top, size) ->
                ZoomBackLog.d { "backStack top=$top size=$size" }
            }
        }
        // A page that flew home pops its own route on landing (no transition left to see).
        SideEffect {
            zoomController.onLanded = { key ->
                ZoomBackLog.d { "onLanded key=$key top=${backStack.lastOrNull()}" }
                if ((backStack.lastOrNull() as? YoinRoute)?.zoomKeyOrNull == key && backStack.size > 1) {
                    topPageSettled = false
                    backStack.removeLastOrNull()
                }
                if (pendingBackAfterFlight) {
                    pendingBackAfterFlight = false
                    ZoomBackLog.d { "back queued during the flight -> popPage" }
                    popPage()
                }
            }
        }
        val pushShellAlbum: (String) -> Unit = remember(backStack) {
            { albumId ->
                landFlightForOpen()
                if ((backStack.lastOrNull() as? YoinRoute.Album)?.albumId != albumId) {
                    topPageSettled = false
                    val id = nextRouteInstance++
                    val zoomKey = zoomKeyFor(DetailPageKind.Album, albumId)
                    backStack.add(YoinRoute.Album(albumId = albumId, instanceId = id, zoomKey = zoomKey))
                }
            }
        }
        val pushShellArtist: (String) -> Unit = remember(backStack) {
            { artistId ->
                landFlightForOpen()
                if ((backStack.lastOrNull() as? YoinRoute.Artist)?.artistId != artistId) {
                    topPageSettled = false
                    val id = nextRouteInstance++
                    val zoomKey = zoomKeyFor(DetailPageKind.Artist, artistId)
                    backStack.add(YoinRoute.Artist(artistId = artistId, instanceId = id, zoomKey = zoomKey))
                }
            }
        }
        val pushShellPlaylist: (String) -> Unit = remember(backStack) {
            { playlistId ->
                landFlightForOpen()
                if ((backStack.lastOrNull() as? YoinRoute.Playlist)?.playlistId != playlistId) {
                    topPageSettled = false
                    val id = nextRouteInstance++
                    val zoomKey = zoomKeyFor(DetailPageKind.Playlist, playlistId)
                    backStack.add(YoinRoute.Playlist(playlistId = playlistId, instanceId = id, zoomKey = zoomKey))
                }
            }
        }
        val musicConfigRev by app.container.musicConfigurationRevision.collectAsState()
        LaunchedEffect(musicConfigRev) {
            if (musicConfigRev == 0L) return@LaunchedEffect
            while (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        }
        val topRoute = backStack.lastOrNull()
        val isShellTop = topRoute == YoinRoute.Shell

        // Home's Memories bubble hears every press in the window — the bar,
        // the Now Playing pill, the snackbars all sit outside Home — and keeps
        // its once-per-foreground reminder above the shell's section switch.
        val memoryBubbleShell = rememberMemoryBubbleShell()

        // A page pushed over the shell (Zoom / Slide) covers it; settled on top, the shell
        // needn't draw (DetailZoomPage / the slide entries report it).
        val shellCovered = !isShellTop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .reportMemoryBubbleShellPresses(memoryBubbleShell),
        ) {
            CompositionLocalProvider(LocalDetailZoom provides zoomController) {
            // The shell stays composed for the whole session, under every in-window page:
            // going back reveals Home exactly as it was left — its scroll, its decoded covers,
            // its seams at rest — instead of composing it again under the gesture (device QA
            // 2026-12-05: dot-grid covers and white thumbnails under predictive back).
            ShellUnderPages(
                covered = shellCovered,
                // A page flying home keeps its route (and its settled transition) until it lands:
                // the shell under it draws all the while.
                // Under two pages or more the shell is never seen (the page directly over it is opaque).
                pageSettled = { backStack.size > 2 || (topPageSettled && zoomController.flying == null) },
                // A page going back to the shell: the shell's bar over it, from the gesture's first
                // frame through the flight, so it is there all along (device QA 2026-12-05).
                chromeOverPages = { if (backStack.size == 2) zoomController.shellChromeOverPages() else 0f },
                // A page flying home: Home takes touches already (a second card opens at once).
                takesInput = !shellCovered || (backStack.size == 2 && zoomController.flying != null),
                slideOver = { zoomController.slideOverShell() },
                shell = {
                    // At rest, always visible: the scope Home's Now Playing morph reads.
                    AnimatedVisibility(visible = true, enter = EnterTransition.None, exit = ExitTransition.None) {
                        val shellAnimatedVisibilityScope: AnimatedVisibilityScope = this
                            val homeViewModel: HomeViewModel = viewModel(
                                factory = HomeViewModel.Factory(app.container),
                            )
                            val libraryViewModel: LibraryViewModel = viewModel(
                                factory = LibraryViewModel.Factory(app.container),
                            )
                            val memoriesViewModel: MemoriesViewModel = viewModel(
                                factory = MemoriesViewModel.Factory(app.container),
                            )

                            // Home's Memories bubble: every press in the window and the
                            // once-per-foreground reminder (LocalMemoryBubbleShell).
                            CompositionLocalProvider(LocalMemoryBubbleShell provides memoryBubbleShell) {
                                YoinShell(
                                    app = app,
                                    homeViewModel = homeViewModel,
                                    libraryViewModel = libraryViewModel,
                                    memoriesViewModel = memoriesViewModel,
                                    nowPlayingViewModel = nowPlayingViewModel,
                                    widgetDetailRequest = widgetDetailRequest,
                                    onWidgetDetailConsumed = onWidgetDetailConsumed,
                                    nav3DetailEnabled = nav3DetailEnabled,
                                    isShellTop = isShellTop,
                                    coveredAtRest = shellCovered && topPageSettled,
                                    onNavigateToSettings = { focusSection ->
                                        context.startActivity(SettingsActivity.intent(context, focusSection))
                                    },
                                    onNavigateToAlbum = { albumId, _ ->
                                        if (nav3DetailEnabled) {
                                            pushShellAlbum(albumId)
                                        } else {
                                            launchDetailFromShell(
                                                context,
                                                AlbumDetailActivity.intent(context, albumId),
                                                mode = detailLaunchMode(),
                                            )
                                        }
                                    },
                                    onNavigateToArtist = { artistId, _ ->
                                        if (nav3DetailEnabled) {
                                            pushShellArtist(artistId)
                                        } else {
                                            launchDetailFromShell(
                                                context,
                                                ArtistDetailActivity.intent(context, artistId),
                                                mode = detailLaunchMode(),
                                            )
                                        }
                                    },
                                    onNavigateToPlaylist = { playlistId, _ ->
                                        if (nav3DetailEnabled) {
                                            pushShellPlaylist(playlistId)
                                        } else {
                                            launchDetailFromShell(
                                                context,
                                                PlaylistDetailActivity.intent(context, playlistId),
                                                mode = detailLaunchMode(),
                                            )
                                        }
                                    },
                                    sharedTransitionScope = sharedTransitionScope,
                                    shellAnimatedVisibilityScope = shellAnimatedVisibilityScope,
                                )
                            }

                    }
                },
            ) {
            val pageStackStrategy = remember(zoomController) {
                PageStackSceneStrategy<NavKey>(
                    PageStackHost(
                        topSettled = { topPageSettled && zoomController.flying == null },
                        chromeOverPages = { zoomController.shellChromeOverPages() },
                        slideOver = { zoomController.slideOverProgress() },
                        topFlying = { zoomController.flying != null },
                    ),
                )
            }
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.fillMaxSize(),
                onBack = { popPage() },
                // The detail pages as one stack, each composed under the one above (PageStackScene).
                // No sharedTransitionScope: with one, Navigation 3 wraps every entry in a shared
                // element keyed by the entry, and a page beneath (an entry of both scenes in a push or
                // a pop) would draw in the shared-transition overlay, above the page moving over it.
                // The pages' own shared elements (Now Playing) live in their own windows' scopes.
                sceneStrategies = listOf(pageStackStrategy),
                // SaveableStateHolder preserves composable state per entry;
                // ViewModelStore scopes ViewModels to each NavEntry instance,
                // so navigating to the same route twice gives a fresh VM.
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                // A page opened from a card zooms out of it and back into it
                // (DetailZoomTransitions); every other detail push / pop slides.
                transitionSpec = {
                    with(DetailZoomTransitions) {
                        push(zoomController, zoomEnabled) {
                            if (nav3DetailEnabled || targetState.entries.size > 1 || initialState.entries.size > 1) {
                                DetailNav3Transitions.pushTransform(targetState.entries.size)
                            } else {
                                YoinMotion.navHostStableEnter togetherWith YoinMotion.navHostStableExit
                            }
                        }
                    }
                },
                popTransitionSpec = {
                    with(DetailZoomTransitions) {
                        pop(zoomController, zoomEnabled, predictive = false) {
                            if (nav3DetailEnabled || targetState.entries.size > 1 || initialState.entries.size > 1) {
                                DetailNav3Transitions.popTransform(targetState.entries.size)
                            } else {
                                YoinMotion.navHostStableEnter togetherWith YoinMotion.navHostStableExit
                            }
                        }
                    }
                },
                predictivePopTransitionSpec = {
                    with(DetailZoomTransitions) {
                        pop(zoomController, zoomEnabled, predictive = true) {
                            if (nav3DetailEnabled || targetState.entries.size > 1 || initialState.entries.size > 1) {
                                DetailNav3Transitions.predictivePopTransform(targetState.entries.size)
                            } else {
                                YoinMotion.navHostStableEnter togetherWith YoinMotion.navHostStableExit
                            }
                        }
                    }
                },
                entryProvider = entryProvider {
                    // The shell is composed once, under NavDisplay (shellLayer above): the root
                    // entry only holds its place, transparent and touch-through.
                    entry<YoinRoute.Shell> { Box(modifier = Modifier.fillMaxSize()) }
                    entry<YoinRoute.Album>(
                        metadata = { route -> DetailZoomTransitions.metadata(route.zoomKey.takeIf { zoomEnabled }, page = route.toString()) },
                    ) { route ->
                        ReportPageSettled(isTop = topRoute == route) { settled ->
                            if (topPageSettled != settled) ZoomBackLog.d { "top page settled=$settled ($route)" }
                            topPageSettled = settled
                        }
                        DetailZoomPage(zoomKey = route.zoomKey.takeIf { zoomEnabled }, pageKey = route.toString()) {
                            Nav3AlbumDetailEntry(
                                route = route,
                                app = app,
                                nowPlayingViewModel = nowPlayingViewModel,
                                isTop = topRoute == route,
                                onBack = { popPage() },
                                onPushAlbum = pushNav3Album,
                                onPushArtist = pushNav3Artist,
                                onPushPlaylist = pushNav3Playlist,
                            )
                        }
                    }
                    entry<YoinRoute.Artist>(
                        metadata = { route -> DetailZoomTransitions.metadata(route.zoomKey.takeIf { zoomEnabled }, page = route.toString()) },
                    ) { route ->
                        ReportPageSettled(isTop = topRoute == route) { settled ->
                            if (topPageSettled != settled) ZoomBackLog.d { "top page settled=$settled ($route)" }
                            topPageSettled = settled
                        }
                        DetailZoomPage(zoomKey = route.zoomKey.takeIf { zoomEnabled }, pageKey = route.toString()) {
                            Nav3ArtistDetailEntry(
                                route = route,
                                app = app,
                                nowPlayingViewModel = nowPlayingViewModel,
                                isTop = topRoute == route,
                                onBack = { popPage() },
                                onPushAlbum = pushNav3Album,
                                onPushArtist = pushNav3Artist,
                                onPushPlaylist = pushNav3Playlist,
                            )
                        }
                    }
                    entry<YoinRoute.Playlist>(
                        metadata = { route -> DetailZoomTransitions.metadata(route.zoomKey.takeIf { zoomEnabled }, page = route.toString()) },
                    ) { route ->
                        ReportPageSettled(isTop = topRoute == route) { settled ->
                            if (topPageSettled != settled) ZoomBackLog.d { "top page settled=$settled ($route)" }
                            topPageSettled = settled
                        }
                        DetailZoomPage(zoomKey = route.zoomKey.takeIf { zoomEnabled }, pageKey = route.toString()) {
                            Nav3PlaylistDetailEntry(
                                route = route,
                                app = app,
                                nowPlayingViewModel = nowPlayingViewModel,
                                isTop = topRoute == route,
                                onBack = { popPage() },
                                onPushAlbum = pushNav3Album,
                                onPushArtist = pushNav3Artist,
                                onPushPlaylist = pushNav3Playlist,
                            )
                        }
                    }
                },
            )
            }
            }

            NowPlayingAccessories(
                viewModel = nowPlayingViewModel,
                container = app.container,
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun YoinShell(
    app: YoinApplication,
    homeViewModel: HomeViewModel,
    libraryViewModel: LibraryViewModel,
    memoriesViewModel: MemoriesViewModel,
    nowPlayingViewModel: NowPlayingViewModel,
    widgetDetailRequest: WidgetDetailRequest?,
    onWidgetDetailConsumed: (WidgetDetailRequest) -> Boolean,
    nav3DetailEnabled: Boolean,
    isShellTop: Boolean,
    // An in-window page has fully arrived over the shell: nothing of the shell is seen.
    coveredAtRest: Boolean,
    onNavigateToSettings: (focusSection: String?) -> Unit,
    onNavigateToAlbum: (String, String?) -> Unit,
    onNavigateToArtist: (String, String?) -> Unit,
    onNavigateToPlaylist: (String, String?) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    shellAnimatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    val experienceSessionStore = app.container.experienceSessionStore
    val experienceSession by experienceSessionStore.state.collectAsState()
    val selectedSection = experienceSession.selectedSection
    val homeSurface = experienceSession.homeSurface
    val showNowPlaying = experienceSession.nowPlayingExpanded

    val musicConfigurationRevision by app.container.musicConfigurationRevision.collectAsState()
    val playlistMutationRevision by app.container.playlistMutationRevision.collectAsState()
    val playbackManager = app.container.playbackManager
    // PlaybackState carries `position`, which ticks 4×/s while music plays.
    // Collecting the FULL state here re-executed the whole shell body (Home/
    // Library + bottom nav) on every tick, even with Now Playing collapsed.
    // The shell only needs these rarely-changing slices, so collect narrow
    // distinct projections instead; the 4Hz progress for the mini player is
    // derived inside the bottom-nav subtree below, and Now Playing reads the
    // ViewModel's positionMs/bufferedMs flows inside its own overlay subtree.
    // One snapshot seeds all four projections. Reading `.value` per projection
    // would take four independent reads that can straddle a state emission, so
    // the first frame could mix slices from two different PlaybackStates — and
    // a bare `.value` inside composition is a lint error besides. The seed only
    // feeds the first composition; every later value arrives through the flow.
    val playbackSeed = remember(playbackManager) { playbackManager.playbackState.value }
    val currentTrack by remember(playbackManager) {
        playbackManager.playbackState.map { it.currentTrack }.distinctUntilChanged()
    }.collectAsState(initial = playbackSeed.currentTrack)
    val isPlaying by remember(playbackManager) {
        playbackManager.playbackState.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsState(initial = playbackSeed.isPlaying)
    val isPlaybackReady by remember(playbackManager) {
        playbackManager.playbackState.map { it.controllerReady }.distinctUntilChanged()
    }.collectAsState(initial = playbackSeed.controllerReady)
    val playbackConnectionError by remember(playbackManager) {
        playbackManager.playbackState.map { it.connectionErrorMessage }.distinctUntilChanged()
    }.collectAsState(initial = playbackSeed.connectionErrorMessage)
    val windowInfo = LocalYoinWindowInfo.current
    // One Button Group, three forms (断点交接 §1): portrait bar, edge-split
    // capsules for short windows, centred capped bar from Medium up. The old
    // Medium+ left rail is gone — tall windows no longer ration height.
    val chromeForm = windowInfo.chromeForm
    val edgeSplit = chromeForm == ShellChromeForm.EdgeSplit
    val edgeSplitSide = rememberEdgeSplitSide()
    val shellChromeInsets = LocalShellChromeInsets.current
    val shellLayoutDirection = LocalLayoutDirection.current
    val edgeContentPadding = if (edgeSplit) {
        Modifier.padding(
            start = shellChromeInsets.calculateStartPadding(shellLayoutDirection),
            end = shellChromeInsets.calculateEndPadding(shellLayoutDirection),
        )
    } else {
        Modifier
    }
    // The detail COLUMN (adaptive principle 3): on a Wide + tall window the
    // detail pages open as a second column of THIS window — a Navigation 3
    // stack beside the shell content — instead of as Activities. One bar then
    // spans both columns and the Now Playing panel slides in beside both.
    val hasDetailPane = windowInfo.hasDetailPane
    val paneState = rememberDetailPaneState()
    val paneSplit = rememberPaneSplitState()
    val paneStack = rememberNavBackStack()
    val paneViewModels: DetailPaneViewModelStoreOwner = viewModel()
    val paneRegistry = remember { PaneBarRegistry() }
    val paneSpring = YoinMotion.defaultSpatialSpec<Float>()
    val paneHasEntries = paneStack.isNotEmpty()
    val paneOpen = paneHasEntries && !paneState.closing
    // Now Playing's frame in this window: on a Medium or Wide full window the
    // pill opens a phone-width side panel and the shell content keeps working
    // beside it, narrower and read by its own width (adaptive principle 4).
    // Beside the panel the shell keeps a phone column — two phone columns and
    // the gutter while the detail column is open; where that cannot fit, the
    // player goes straight to its full state.
    val npPanelMinContent = if (paneHasEntries) TwoColumnsMinWidth else NowPlayingPanelMinContentWidth
    val npFrame = rememberNowPlayingFrame(nowPlayingViewModel, npPanelMinContent)
    val npPanelMotion = rememberNowPlayingPanelMotion()
    val npPanel = rememberNowPlayingPanelInset(npFrame, showNowPlaying, npPanelMotion)
    // The bar's end of the pill morph: the same shown frame and open/close
    // latch as NowPlayingOverlayHost, so the two ends never disagree.
    val npShownFrame = rememberShownNowPlayingFrame(showNowPlaying, npFrame)
    val npPillMorph = rememberPillMorph(showNowPlaying, npShownFrame.presentation)
    val npSharesCover = npPillMorph != PillMorph.None
    val memoriesReveal = rememberRevealState(
        initialFraction = if (homeSurface == HomeSurface.Memories) 0f else 1f,
    )
    // Derived: a pull or spring frame invalidates the shell only when the
    // deck's mounted-ness flips, never per frame.
    val memoriesVisible by remember(memoriesReveal) { derivedStateOf { memoriesReveal.isVisible } }
    val memoriesMounted = homeSurface == HomeSurface.Memories || memoriesVisible
    val shellScope = rememberCoroutineScope()
    // The mini player's song menu: the song it was opened on, null while closed.
    var miniMenuSongIdState by rememberSaveable { mutableStateOf<String?>(null) }
    val miniMenuSongId = miniMenuSongIdState
    // A Library song's menu (its row's long-press): the song as the row had it, null while closed.
    // With what to do before the menu opens a page (Wide search collapses first).
    var librarySongMenu by remember { mutableStateOf<Pair<Track, () -> Unit>?>(null) }
    val homeSongTap = remember(shellScope) {
        HomeSongTap(
            scope = shellScope,
            currentSource = { app.container.profileManager.activeSource.value },
            awaitSource = { timeoutMs -> app.container.repository.awaitActiveSource(timeoutMs) },
            play = { track, source -> app.container.playbackManager.playSingle(track = track, source = source) }
        )
    }
    // Home edit mode: the only writer of the Edit surface and its progress P.
    // Hoisted here so back, the bar and every exit trigger below reach it.
    val homeEdit = rememberHomeEditController(experienceSessionStore, homeViewModel)
    // The system media controls' tap, while the shell is in front.
    if (isShellTop) {
        TakeNowPlayingRequests(experienceSessionStore) {
            homeEdit.snapExit()
            experienceSessionStore.setNowPlayingExpanded(true)
        }
    }
    LaunchedEffect(homeEdit) {
        homeViewModel.homeLayout.collect(homeEdit::onVmLayout)
    }
    // A profile switch ends edit mode: the draft belongs to the old profile.
    // Not musicConfigurationRevision — that also ticks on credential edits and
    // replays on every recreated shell.
    LaunchedEffect(homeEdit) {
        homeViewModel.activeProfileId.drop(1).collect { homeEdit.onProfileSwitched() }
    }

    val coverArtUrl = currentTrack?.coverArt?.let { coverArt ->
        // The playback theme's URL (YoinActivityRoot): one cover, one cache entry.
        app.container.repository.resolveCoverUrl(coverArt, com.gpo.yoin.data.model.CoverSizes.heroPx)
    }

    LaunchedEffect(Unit) {
        app.container.playbackManager.connectInBackground()
    }

    LaunchedEffect(musicConfigurationRevision) {
        if (musicConfigurationRevision == 0L) return@LaunchedEffect
        // A profile switch (Settings is reachable beside an open column):
        // the column's pages hold the old profile's ids, while play / star /
        // go-to-artist would act on the new source. The column ends.
        if (paneStack.isNotEmpty()) {
            paneStack.clear()
            paneState.snapClosed()
        }
        // Not Home: it reloads on its own profile|provider scope and takes an
        // edit of the active account's credentials from this revision itself,
        // so a switch (or a delete of the active profile) loads it once, not twice.
        libraryViewModel.refresh()
        memoriesViewModel.refresh()
    }

    LaunchedEffect(playlistMutationRevision) {
        if (playlistMutationRevision == 0L) return@LaunchedEffect
        libraryViewModel.invalidatePlaylists()
    }

    // The side-by-side surfaces in the order they opened: back closes the
    // newest first (ShellBackResolver).
    val backRecency = remember { mutableStateListOf<ShellBackOwner>() }
    val memoriesOpen = selectedSection == YoinSection.HOME && homeSurface == HomeSurface.Memories
    LaunchedEffect(showNowPlaying) { backRecency.noteShellSurface(ShellBackOwner.NowPlaying, showNowPlaying) }
    LaunchedEffect(paneOpen) { backRecency.noteShellSurface(ShellBackOwner.DetailPane, paneOpen) }
    LaunchedEffect(memoriesOpen) { backRecency.noteShellSurface(ShellBackOwner.Memories, memoriesOpen) }
    // Going further inside a surface that is already open is the newest thing
    // the user entered: a page shown in the column (openPane / pushPane) and
    // the player's lyrics or focus make that surface the newest again, so
    // back undoes that step before it closes one opened in between. The stage
    // is collected here, not read as state: a stage change must not recompose
    // the shell.
    LaunchedEffect(showNowPlaying, nowPlayingViewModel) {
        if (!showNowPlaying) return@LaunchedEffect
        nowPlayingViewModel.stageMode.drop(1).collect { mode ->
            if (mode != NowPlayingStageMode.Compact) {
                backRecency.noteShellSurface(ShellBackOwner.NowPlaying, open = true)
            }
        }
    }
    // Under an in-window page (the shell stays composed beneath it) the shell owns no back:
    // its surfaces' handlers registered after NavDisplay's would otherwise outrank the pop.
    val shellBackOwner = if (!isShellTop) {
        ShellBackOwner.None
    } else {
        resolveShellBackOwner(
            showNowPlaying = showNowPlaying,
            selectedSection = selectedSection,
            homeSurface = homeSurface,
            detailPaneOpen = paneOpen,
            nowPlayingIsPanel = npPanel.panelOpen,
            recency = backRecency,
        )
    }
    // The column's back handlers (NavDisplay's stacked pop, the last page's
    // close) register on a CHILD dispatcher that is live only while the
    // column owns back. Handler priority is registration order, and the
    // column mounts after Now Playing — without this gate a stacked page
    // would pop under the open player.
    val paneBackOwner = rememberNavigationEventDispatcherOwner(
        enabled = shellBackOwner == ShellBackOwner.DetailPane,
    )
    // Column open / close: ONE spring drives the width (DetailPaneState is
    // the single owner). Closing keeps the last entry on screen until the
    // column has slid out, then clears the stack; opening another page
    // mid-close simply retargets the spring.
    LaunchedEffect(paneHasEntries, paneState.closing) {
        when {
            !paneHasEntries -> paneState.snapClosed()
            paneState.closing -> {
                paneState.animateOpen(open = false, spec = paneSpring)
                paneStack.clear()
                paneState.closing = false
            }
            else -> {
                paneState.awaitPrewarm()
                paneState.animateOpen(open = true, spec = paneSpring)
            }
        }
    }
    val openPane: (DetailPaneRoute) -> Unit = { route ->
        // From the shell's content or Now Playing the column shows the
        // tapped page as its root; pushes come only from inside the column.
        // The shell re-tiers in this same frame, beside the new page's first
        // composition — all before the open spring starts (awaitPrewarm).
        paneState.requestColumn()
        if (paneStack.lastOrNull() != route || paneState.closing) {
            paneState.closing = false
            paneStack.clear()
            paneStack.add(route)
        }
        // The page just asked for is the newest thing entered, also when the
        // column was already open (paneOpen does not flip then): back leaves
        // it before Memories or a side panel opened before the tap.
        backRecency.noteShellSurface(ShellBackOwner.DetailPane, open = true)
        // The page the user asked for must be visible. A full-window player
        // would cover the column: step it back to the side panel — or, where
        // the panel cannot sit beside two columns, close it.
        if (showNowPlaying) {
            val panelFitsBesideColumns = canOpenNowPlayingPanel(
                layoutMode = windowInfo.layoutMode,
                heightAtLeastMedium = windowInfo.isHeightAtLeastMedium,
                windowWidth = npFrame.windowWidth,
                minContentWidth = TwoColumnsMinWidth,
            )
            if (!panelFitsBesideColumns) {
                experienceSessionStore.setNowPlayingExpanded(false)
            } else if (npFrame.presentation != NowPlayingPresentation.Panel) {
                nowPlayingViewModel.setMediumFullscreen(false)
            }
        }
    }
    val pushPane: (DetailPaneRoute) -> Unit = { route ->
        markDetailClick(route, via = "pane-push")
        app.container.repository.prefetchPaneDetail(route)
        paneStack.add(route)
        backRecency.noteShellSurface(ShellBackOwner.DetailPane, open = true)
    }
    // Opening or closing the column re-tiers the shell — never mid-edit: edit
    // mode animates out first (P settles at 0), then the column moves.
    val currentOpenPane by rememberUpdatedState(openPane)
    val openPaneFromShell: (DetailPaneRoute) -> Unit = { route ->
        if (homeEdit.isEditing) {
            shellScope.launch {
                homeEdit.commitAndExitAndAwait()
                currentOpenPane(route)
            }
        } else {
            openPane(route)
        }
    }
    val closePane: () -> Unit = {
        if (homeEdit.isEditing) {
            shellScope.launch {
                homeEdit.commitAndExitAndAwait()
                if (paneStack.isNotEmpty()) paneState.closing = true
            }
        } else if (paneHasEntries) {
            paneState.closing = true
        }
    }
    val popPaneEntry = {
        if (paneStack.size > 1) paneStack.removeLastOrNull() else closePane()
    }
    val homeEditing = selectedSection == YoinSection.HOME && homeSurface == HomeSurface.Edit
    // Scrolling the Home feed down takes the bottom bar out; up brings it back.
    // Only the plain feed under a bottom-bar form: the edge capsules stay, and
    // edit mode, Memories, Now Playing and the detail column all keep the bar.
    val barScrollHide = rememberShellBarScrollHide()
    // A page opened over the shell (a detail page above all) hands its bar
    // back to this one when it leaves, predictive back included, so the bar
    // has to be there under it. The page's own bar rises into place on open
    // (DETAIL_EXTRA_BAR_RISES); this one comes back unseen while nothing of
    // this window is seen, and rises on return only if nothing did that.
    // An opaque page (Settings) stops the shell: ON_STOP. A detail Activity
    // is translucent and only PAUSES it (CoveredWindowAnimationGate), so
    // ON_STOP never came and the bar stayed scrolled away under the page,
    // then rose again on ON_RESUME after the page's bar had already risen
    // and handed back — the second pop on return to Home (owner 2026-11-21).
    // Its back revealing this window is the unseen moment: the page still
    // covers it all on that first frame, its bar resting on this one's spot.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { barScrollHide.showUnseen() }
    // The same for an in-window page (Zoom / Slide): once it has fully arrived, the bar comes back
    // unseen under it, so its back gesture reveals the shell's one bar already in place — not
    // nothing, then the bar popping in when the page is gone (device QA 2026-12-05).
    LaunchedEffect(coveredAtRest, isShellTop) {
        ZoomBackLog.d { "shell isShellTop=$isShellTop coveredAtRest=$coveredAtRest barHide=${barScrollHide.fraction}" }
        if (coveredAtRest) {
            ZoomBackLog.d { "shell bar reset (showUnseen) under the page, was ${barScrollHide.fraction}" }
            barScrollHide.showUnseen()
        }
    }
    LaunchedEffect(barScrollHide) {
        experienceSessionStore.windowBeneathRevealed.collect(barScrollHide::onWindowRevealed)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { barScrollHide.show() }
    LaunchedEffect(barScrollHide) {
        snapshotFlow { barScrollHide.fraction >= 0.5f }
            .collect {
                ZoomBackLog.d { "shell bar scrolledAway=$it (fraction=${barScrollHide.fraction})" }
                experienceSessionStore.shellBarScrolledAway = it
            }
    }
    val barScrollHideEnabled = selectedSection == YoinSection.HOME &&
        homeSurface == HomeSurface.Feed &&
        !showNowPlaying &&
        !paneHasEntries &&
        chromeForm != ShellChromeForm.EdgeSplit
    LaunchedEffect(barScrollHide, barScrollHideEnabled) {
        barScrollHide.enabled = barScrollHideEnabled
    }
    // The shell bar's [Undo|Add] [Done] pose: it reads P and the left slot
    // from the controller and acts only through its two clicks.
    val barEditPose = remember(homeEdit) {
        BarEditPose(
            progress = homeEdit.progressReader,
            leftSlot = { homeEdit.leftSlot },
            onLeftSlotClick = homeEdit::barLeftSlotClick,
            onDone = homeEdit::barDone,
        )
    }
    // Memories is a Home-owned overlay. If we leave Home for another shell
    // surface while it is active, collapse it first so closing the new
    // surface returns to Feed instead of unexpectedly revealing Memories.
    val dismissMemoriesIfActive = {
        if (selectedSection == YoinSection.HOME && homeSurface == HomeSurface.Memories) {
            experienceSessionStore.setHomeSurface(HomeSurface.Feed)
        }
    }
    val navigateToSettingsFromShell: (String?) -> Unit = { focusSection ->
        dismissMemoriesIfActive()
        homeEdit.snapExit()
        onNavigateToSettings(focusSection)
    }
    // The bar's taps, which the keyboard shortcuts take as well.
    val showHomeFeed: () -> Unit = {
        experienceSessionStore.setSelectedSection(YoinSection.HOME)
        experienceSessionStore.setHomeSurface(HomeSurface.Feed)
        // LaunchedEffect(homeSurface) handles the close animation.
    }
    val openNowPlayingFromShell: () -> Unit = open@{
        val playback = playbackManager.playbackState.value
        if (playback.currentTrack == null && playback.pendingTrack == null) {
            // Nothing to play: no empty "Nothing playing" page (owner 2026-12-02). The pill and the
            // shortcut go to Library, where something can be picked.
            dismissMemoriesIfActive()
            homeEdit.snapExit()
            libraryViewModel.showLibraryHome()
            experienceSessionStore.setSelectedSection(YoinSection.LIBRARY)
            experienceSessionStore.setHomeSurface(HomeSurface.Feed)
            return@open
        }
        dismissMemoriesIfActive()
        if (homeEdit.isEditing && !nowPlayingCoversHome(npFrame.presentation)) {
            // The side panel leaves Home in view: animate out
            // of edit, then open once P has settled.
            shellScope.launch {
                homeEdit.commitAndExitAndAwait()
                experienceSessionStore.setNowPlayingExpanded(true)
            }
        } else {
            homeEdit.snapExit()
            experienceSessionStore.setNowPlayingExpanded(true)
        }
    }
    val showLibraryHome: () -> Unit = {
        libraryViewModel.showLibraryHome()
        experienceSessionStore.setSelectedSection(YoinSection.LIBRARY)
        experienceSessionStore.setHomeSurface(HomeSurface.Feed)
    }
    // A Now Playing that covers the window: the Go keys, Search, and Open in Yoin close it first.
    val closeCoveringNowPlaying: () -> Unit = {
        if (showNowPlaying && !npPanel.panelOpen) {
            nowPlayingViewModel.setStageMode(NowPlayingStageMode.Compact)
            experienceSessionStore.setNowPlayingExpanded(false)
        }
    }
    // Library / catalog search, empty (the shortcut) or already searching [query] (shared text or cross-service link).
    val openSearchFor: (
        provider: String?,
        query: String,
        targetProfileId: String?,
        matchMetadata: com.gpo.yoin.data.openin.MusicLinkMetadata?,
        unresolvedUrl: String?,
    ) -> Unit = { provider, query, targetProfileId, matchMetadata, unresolvedUrl ->
        val scope = when (provider) {
            MediaId.PROVIDER_SPOTIFY -> LibrarySearchScope.SpotifyGlobal
            MediaId.PROVIDER_APPLE_MUSIC -> LibrarySearchScope.AppleMusicGlobal
            else -> LibrarySearchScope.CurrentLibrary
        }
        closeCoveringNowPlaying()
        dismissMemoriesIfActive()
        homeEdit.snapExit()
        libraryViewModel.openSearchShortcut(
            scope = scope,
            query = query,
            targetProfileId = targetProfileId,
            matchMetadata = matchMetadata,
            unresolvedUrl = unresolvedUrl,
        )
        experienceSessionStore.setSelectedSection(YoinSection.LIBRARY)
        experienceSessionStore.setHomeSurface(HomeSurface.Feed)
    }
    val openLibrarySearchFor: (String) -> Unit = { query ->
        openSearchFor(app.container.repository.currentProviderId(), query, null, null, null)
    }
    val openLibrarySearch: () -> Unit = { openLibrarySearchFor("") }
    // Flip the bar to detail chrome the moment the tap lands — the nav→split
    // morph IS the tap feedback; the detail window's delayed slide then lands
    // on its own identical bar (see detail_bar_handoff_enter.xml). The flag
    // stays up while the detail stack is on top so the predictive-back
    // preview reveals a matching bar; the restore effect below flips it back.
    // With Now Playing or Memories open the shell bar is hidden and the back reveal
    // is the overlay itself — arming chrome would only queue a phantom morph (and a
    // wrong split→nav scrub on the detail's back), so skip it.
    val shellContext = LocalContext.current
    val shellHostActivity = remember(shellContext) { shellContext.findActivityOrNull() }
    // Keyboard shortcuts (tablet keyboard, desktop window): the shell window
    // reads the keys, and the shell answers them here with what its own taps
    // do. Back goes through the dispatcher, so whoever the resolver gave back
    // to answers it, exactly as a system back would.
    val shellShortcutSink = ShellShortcutSink { shortcut ->
        val track = playbackManager.playbackState.value.currentTrack
        val available = shortcut.isAvailable(
            hasTrack = track != null,
            nowPlayingOpen = showNowPlaying,
            canLike = track != null && ServiceFeatureCatalog.forProvider(track.id.provider).supportsFavorites,
            canGoBack = shellBackOwner != ShellBackOwner.None,
        )
        if (!available) return@ShellShortcutSink false
        when (shortcut) {
            ShellShortcut.PlayPause -> nowPlayingViewModel.togglePlayPause()
            ShellShortcut.Next -> nowPlayingViewModel.skipNext()
            ShellShortcut.Previous -> nowPlayingViewModel.skipPrevious()
            ShellShortcut.Shuffle -> {
                val mode = playbackManager.playbackState.value.playMode
                nowPlayingViewModel.setPlayMode(mode.withShuffle(!mode.shuffle))
            }
            ShellShortcut.Like -> nowPlayingViewModel.toggleFavoriteOfPlaying()
            ShellShortcut.NowPlaying -> if (showNowPlaying) {
                nowPlayingViewModel.setStageMode(NowPlayingStageMode.Compact)
                experienceSessionStore.setNowPlayingExpanded(false)
            } else {
                openNowPlayingFromShell()
            }
            ShellShortcut.Search -> {
                closeCoveringNowPlaying()
                homeEdit.snapExit()
                openLibrarySearch()
            }
            ShellShortcut.Back -> (shellHostActivity as? ComponentActivity)?.onBackPressedDispatcher?.onBackPressed()
                ?: return@ShellShortcutSink false
            ShellShortcut.Settings -> navigateToSettingsFromShell(null)
            ShellShortcut.Home -> {
                closeCoveringNowPlaying()
                showHomeFeed()
            }
            ShellShortcut.Library -> {
                closeCoveringNowPlaying()
                homeEdit.snapExit()
                showLibraryHome()
            }
            ShellShortcut.AllMemories -> {
                // Memories never opens over edit mode (as Home's own way in).
                if (homeEdit.isEditing) return@ShellShortcutSink false
                closeCoveringNowPlaying()
                experienceSessionStore.setSelectedSection(YoinSection.HOME)
                experienceSessionStore.setHomeSurface(HomeSurface.Memories)
            }
        }
        true
    }
    val currentShellShortcutSink by rememberUpdatedState(shellShortcutSink)
    DisposableEffect(shellHostActivity) {
        val host = shellHostActivity as? ShellShortcutHost
        val sink = ShellShortcutSink { currentShellShortcutSink.perform(it) }
        host?.shellShortcutSink = sink
        onDispose { if (host?.shellShortcutSink === sink) host.shellShortcutSink = null }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var detailLaunchPending by remember { mutableStateOf(false) }
    var detailLaunchSawPause by remember { mutableStateOf(false) }

    // A lifecycle gate alone still has a short hole between startActivity()
    // and MainActivity receiving ON_PAUSE. Two taps inside that hole used to
    // launch two translucent detail windows into the same WM transition. Arm
    // this latch synchronously with the first tap and retire it only after the
    // shell really returns. Embedded/no-op launches never pause the shell, so
    // release those after a bounded grace period.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> detailLaunchSawPause = true
                Lifecycle.Event.ON_RESUME -> {
                    if (detailLaunchSawPause) {
                        detailLaunchPending = false
                        detailLaunchSawPause = false
                    }
                }
                // Returning to the app never finds Home still in edit mode.
                Lifecycle.Event.ON_STOP -> homeEdit.snapExit()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(detailLaunchPending, detailLaunchSawPause) {
        if (detailLaunchPending && !detailLaunchSawPause) {
            delay(DETAIL_LAUNCH_PAUSE_GRACE_MS)
            if (!detailLaunchSawPause &&
                lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED
            ) {
                detailLaunchPending = false
            }
        }
    }
    val canLaunchDetail = {
        shellHostActivity?.let {
            canLaunchDetailFromShell(
                lifecycleState = lifecycleOwner.lifecycle.currentState,
                backPhase = experienceSessionStore.detailBackPhase.value,
                launchPending = detailLaunchPending,
            )
        } == true
    }
    val armDetailChrome = {
        // Edit mode never meets detail chrome (its morph forces the pill to
        // compose, and the hand-off needs the plain nav pose): snap out first.
        homeEdit.snapExit()
        // INVARIANT: cross-window bar choreography exists ONLY when both
        // windows draw the SAME group geometry and the shell will be fully
        // covered: the portrait bar (Compact, not Tabletop) or the edge-split
        // capsules (hasChromeHandoff). The centred bar's detail pose differs
        // (→ PlainPush) — it may not arm; one-to-one with detailLaunchMode's
        // choice. (A Wide window never gets here: its details are a column.)
        if (!experienceSessionStore.state.value.hasOverlayHidingBottomBar &&
            windowInfo.hasChromeHandoff
        ) {
            // The launched detail carries this generation and retires it when
            // its window is destroyed, whether or not this shell still exists.
            experienceSessionStore.beginDetailHandoff()
        }
    }
    // Each entry starts the page's load before any gate (ui/detail/DetailPrefetch.kt).
    val navigateToAlbumFromShell: (String, String?) -> Unit = { albumId, sharedTransitionKey ->
        app.container.repository.prefetchAlbumDetail(albumId)
        if (hasDetailPane) {
            YoinPerf.detailClick("album", albumId, via = "pane")
            openPaneFromShell(DetailPaneRoute.Album(albumId))
        } else if (nav3DetailEnabled) {
            YoinPerf.detailClick("album", albumId, via = "nav3")
            dismissMemoriesIfActive()
            onNavigateToAlbum(albumId, sharedTransitionKey)
        } else if (canLaunchDetail()) {
            YoinPerf.detailClick("album", albumId, via = "activity")
            detailLaunchPending = true
            try {
                armDetailChrome()
                dismissMemoriesIfActive()
                onNavigateToAlbum(albumId, sharedTransitionKey)
            } catch (error: RuntimeException) {
                detailLaunchPending = false
                experienceSessionStore.setDetailChromeActive(false)
                throw error
            }
        }
    }
    val navigateToArtistFromShell: (String, String?) -> Unit = { artistId, sharedTransitionKey ->
        app.container.repository.prefetchArtistDetail(artistId)
        if (hasDetailPane) {
            YoinPerf.detailClick("artist", artistId, via = "pane")
            openPaneFromShell(DetailPaneRoute.Artist(artistId))
        } else if (nav3DetailEnabled) {
            YoinPerf.detailClick("artist", artistId, via = "nav3")
            dismissMemoriesIfActive()
            onNavigateToArtist(artistId, sharedTransitionKey)
        } else if (canLaunchDetail()) {
            YoinPerf.detailClick("artist", artistId, via = "activity")
            detailLaunchPending = true
            try {
                armDetailChrome()
                dismissMemoriesIfActive()
                onNavigateToArtist(artistId, sharedTransitionKey)
            } catch (error: RuntimeException) {
                detailLaunchPending = false
                experienceSessionStore.setDetailChromeActive(false)
                throw error
            }
        }
    }
    val navigateToPlaylistFromShell: (String, String?) -> Unit = { playlistId, sharedTransitionKey ->
        app.container.repository.prefetchPlaylistDetail(playlistId)
        if (hasDetailPane) {
            YoinPerf.detailClick("playlist", playlistId, via = "pane")
            openPaneFromShell(DetailPaneRoute.Playlist(playlistId))
        } else if (nav3DetailEnabled) {
            YoinPerf.detailClick("playlist", playlistId, via = "nav3")
            dismissMemoriesIfActive()
            onNavigateToPlaylist(playlistId, sharedTransitionKey)
        } else if (canLaunchDetail()) {
            YoinPerf.detailClick("playlist", playlistId, via = "activity")
            detailLaunchPending = true
            try {
                armDetailChrome()
                dismissMemoriesIfActive()
                onNavigateToPlaylist(playlistId, sharedTransitionKey)
            } catch (error: RuntimeException) {
                detailLaunchPending = false
                experienceSessionStore.setDetailChromeActive(false)
                throw error
            }
        }
    }

    // External widget taps use the very same column / Activity decision and
    // origin-sensitive bar choreography as taps inside the shell. Keep a
    // request pending through a pause or another detail's return settle.
    TakeWidgetDetailRequest(
        request = widgetDetailRequest,
        enabled = isShellTop && (
            hasDetailPane || nav3DetailEnabled || (
                !detailLaunchPending && experienceSessionStore.detailBackPhase.value == DetailBackPhase.Idle
            )
        ),
        canOpen = { isShellTop && (hasDetailPane || nav3DetailEnabled || canLaunchDetail()) },
        onConsumed = onWidgetDetailConsumed,
        onOpen = { request ->
            when (request.entity) {
                WidgetEntity.ALBUM -> navigateToAlbumFromShell(request.id.toString(), null)
                WidgetEntity.ARTIST -> navigateToArtistFromShell(request.id.toString(), null)
                WidgetEntity.PLAYLIST -> navigateToPlaylistFromShell(request.id.toString(), null)
            }
        },
    )

    // Leaving the Wide tier with a column open (rotating a tablet to portrait,
    // a window snapped narrower): the column cannot exist there, so it is gone
    // before the next frame and its top page continues as the pushed window
    // page that tier uses — launched through the same gate and chrome
    // hand-off as a tap, once the shell is resumed.
    LaunchedEffect(hasDetailPane) {
        if (!hasDetailPane && paneStack.isNotEmpty()) {
            val top = paneStack.last() as DetailPaneRoute
            // A column the user is already closing is dropped, not relaunched.
            val relaunch = !paneState.closing
            paneStack.clear()
            paneState.snapClosed()
            // Now Playing outranks the column (it was the front surface):
            // leave it in front instead of pushing the page over it.
            if (!relaunch || showNowPlaying) return@LaunchedEffect
            lifecycleOwner.lifecycle.withResumed {
                // The tap gate and chrome hand-off, but Memories stays where
                // it was (as an album opened from Memories keeps it).
                if (nav3DetailEnabled) {
                    when (top) {
                        is DetailPaneRoute.Album -> onNavigateToAlbum(top.albumId, null)
                        is DetailPaneRoute.Artist -> onNavigateToArtist(top.artistId, null)
                        is DetailPaneRoute.Playlist -> onNavigateToPlaylist(top.playlistId, null)
                    }
                } else if (canLaunchDetail()) {
                    detailLaunchPending = true
                    try {
                        armDetailChrome()
                        when (top) {
                            is DetailPaneRoute.Album -> onNavigateToAlbum(top.albumId, null)
                            is DetailPaneRoute.Artist -> onNavigateToArtist(top.artistId, null)
                            is DetailPaneRoute.Playlist -> onNavigateToPlaylist(top.playlistId, null)
                        }
                    } catch (error: RuntimeException) {
                        detailLaunchPending = false
                        experienceSessionStore.setDetailChromeActive(false)
                        throw error
                    }
                }
            }
        }
    }

    // Reverse morph BACKSTOP: restore nav chrome when a detail window leaves
    // the screen while the shell is visible (the outer shell-launched detail
    // publishes an onStop tick after its exit animation) — the primary
    // restores are the detail's own onBackClick and the commit settle above.
    // Keep drop(1) INSIDE repeatOnLifecycle so a replayed old completion tick
    // is discarded on every app foreground resubscription. A detail destroyed
    // without that finishing onStop (it was already stopped: task swiped from
    // recents, a CLEAR_TOP launch) retires its hand-off itself in onDestroy
    // (DetailShellHandoff.kt), and a new shell starts clean (MainActivity).
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            experienceSessionStore.detailWindowSettledGeneration
                .drop(1)
                .collect { generation -> generation?.let(experienceSessionStore::endDetailHandoff) }
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    // The app's notices while the shell is in front: a page shown in its
    // column included, and a page that closed and revealed it.
    ShowAppNotices(app.container.appNotices, snackbarHostState)
    LaunchedEffect(Unit) {
        app.container.playbackManager.events.collect { event ->
            when (event) {
                is PlaybackEvent.SpotifyConnectError -> {
                    val actionLabel = actionLabelForFailure(event.failure, shellContext)
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = actionLabel,
                        withDismissAction = actionLabel == null,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        when {
                            event.failure.shouldOpenSpotifySettings() -> navigateToSettingsFromShell("spotify")
                            event.failure.opensSpotifyApp() -> app.container.playbackManager.openSpotify()
                        }
                    }
                }

                is PlaybackEvent.SpotifyActionRequired -> {
                    val actionLabel = actionLabelForFailure(event.failure, shellContext)
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = actionLabel,
                        withDismissAction = actionLabel == null,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        when {
                            event.failure.shouldOpenSpotifySettings() -> navigateToSettingsFromShell("spotify")
                            event.failure.opensSpotifyApp() -> app.container.playbackManager.openSpotify()
                        }
                    }
                }
            }
        }
    }
    // Home's account switcher. A switch begun there that fails puts Home's
    // feed back on its own (HomeViewModel) and says so here, once.
    val accountSwitcher: AccountSwitcherViewModel = viewModel(factory = AccountSwitcherViewModel.Factory(app.container))
    // Library search's memories and notes (#Yoin:#18): another account's switches there first, behind
    // the one-off notice the Memories deck and the ledger use.
    val searchSwitchGate = rememberMemorySwitchGate()
    val searchProfiles by app.container.profileManager.profiles.collectAsState(initial = emptyList())
    val openInAccount: (profileId: String, subject: String, open: () -> Unit) -> Unit = { profileId, subject, open ->
        val owner = searchProfiles.firstOrNull { it.id == profileId }
        if (owner == null || profileId == app.container.profileManager.activeProfileId.value) {
            open()
        } else {
            searchSwitchGate.request(MemoryOtherProfile(owner.id, owner.displayName), subject, opensAlbum = true) {
                accountSwitcher.switchTo(owner.id, onLanded = open)
            }
        }
    }
    val openSearchLedgerAlbum: (MemoryLedgerAlbum) -> Unit = { album ->
        openInAccount(album.profileId, album.name) {
            ScrapbookFocusRequest.requestAlbum(album.mediaId.toString())
            navigateToAlbumFromShell(album.mediaId.toString(), null)
        }
    }
    // Where a note leads is :shared's (noteOpenTarget, the same iOS follows); playing, switching and opening are here.
    val openSearchNote: (NoteSearchHit, Track?) -> Unit = { note, track ->
        val target = noteOpenTarget(
            note,
            track?.id?.let { MediaRef(it.provider, it.rawId) },
            app.container.profileManager.activeProfileId.value,
        )
        when (target.action) {
            NoteOpenAction.PlaySong -> if (track != null) {
                app.container.playSearchResults(listOf(track), 0)
                target.seekToMs?.let { position ->
                    shellScope.launch { app.container.playbackManager.seekWhenCurrent(track.id.rawId, position) }
                }
            }
            NoteOpenAction.OpenAlbum -> {
                val album = target.album
                if (album != null) {
                    openInAccount(target.profileId, target.subject ?: "") {
                        target.song?.let { ScrapbookFocusRequest.request(MediaId(it.provider, it.rawId).toString()) }
                        navigateToAlbumFromShell(MediaId(album.provider, album.rawId).toString(), null)
                    }
                }
            }
            NoteOpenAction.None -> Unit
        }
    }
    MemorySwitchNotice(searchSwitchGate)
    // "Open in Yoin" and the clipboard prompt (docs/open-in-yoin.md): a hit opens in the account on the link's
    // service (switching to it through Home's switcher), a found link opens Catalog/Library Search directly,
    // and other shared text searches the Library.
    val openIn = app.container.openInCoordinator
    val openInPrompt by openIn.prompt.collectAsState()
    val openInSongLoadError = stringResource(R.string.detail_album_error_load)
    val openInHit: (OpenInRequest.OpenHit) -> Unit = { request ->
        val action = OpenInRouting.hitAction(request.link)
        if (action != null) {
            val open: () -> Unit = {
                closeCoveringNowPlaying()
                when (action) {
                    is OpenInHitAction.OpenTrack -> shellScope.launch {
                        app.container.openOpenInTrack(
                            id = action.id,
                            openAlbum = { albumId, songId ->
                                AlbumTrackFocusRequest.request(songId = songId.toString(), albumId = albumId.toString())
                                navigateToAlbumFromShell(albumId.toString(), null)
                            },
                            openSearchFallback = { query ->
                                openSearchFor(action.id.provider, query, request.target.profileId, null, null)
                            },
                            onLoadError = {
                                snackbarHostState.showSnackbar(openInSongLoadError)
                            },
                        )
                    }
                    is OpenInHitAction.OpenAlbum -> navigateToAlbumFromShell(action.id.toString(), null)
                    is OpenInHitAction.OpenArtist -> navigateToArtistFromShell(action.id.toString(), null)
                    is OpenInHitAction.OpenPlaylist -> navigateToPlaylistFromShell(action.id.toString(), null)
                }
            }
            if (request.target.profileId == app.container.profileManager.activeProfileId.value) {
                open()
            } else {
                accountSwitcher.switchTo(request.target.profileId, onLanded = open)
            }
        }
    }
    val currentOpenInHit by rememberUpdatedState(openInHit)
    val currentOpenSearchFor by rememberUpdatedState(openSearchFor)
    LaunchedEffect(openIn, lifecycleOwner) {
        // A share can start Yoin cold: the accounts are read first, so the account in use is known.
        app.container.profileStartupDone.first { it }
        // Held until the shell is in front: a share brings it forward first.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            openIn.requests.collect { request ->
                when (request) {
                    is OpenInRequest.OpenHit -> currentOpenInHit(request)
                    is OpenInRequest.SearchTarget -> {
                        val openSearch: () -> Unit = {
                            currentOpenSearchFor(
                                request.target.provider,
                                request.query,
                                request.target.profileId,
                                request.metadata,
                                request.unresolvedLink?.url,
                            )
                        }
                        if (request.target.profileId == app.container.profileManager.activeProfileId.value) {
                            openSearch()
                        } else {
                            accountSwitcher.switchTo(request.target.profileId, onLanded = openSearch)
                        }
                    }
                    is OpenInRequest.SearchLibrary -> currentOpenSearchFor(
                        app.container.repository.currentProviderId(),
                        request.query,
                        null,
                        null,
                        null,
                    )
                }
            }
        }
    }
    // Home's On Your Other Accounts shelf: a tap switches here, then plays.
    val otherProfiles: OtherProfilesViewModel = viewModel(factory = OtherProfilesViewModel.Factory(app.container, app))
    // Home's 「歌词一句」: the Gemini Nano lyric line, on devices that have Nano.
    val lyricHighlights: LyricHighlightViewModel = viewModel(factory = LyricHighlightViewModel.Factory(app.container))
    // Home's Memories grid: every account's memories, kept fresh as they're written.
    val memoryLedger: MemoryLedgerViewModel = viewModel(factory = MemoryLedgerViewModel.Factory(app.container))
    // Home's Made For You: Spotify's playlists for the account, read from the Spotify app.
    val madeForYou: MadeForYouViewModel = viewModel(factory = MadeForYouViewModel.Factory(app.container, app))
    // Home's 回响 / Echoes: on this day in years past (read only while the section is on).
    val echoes: EchoesViewModel = viewModel(factory = EchoesViewModel.Factory(app.container, app))
    val switchFailedMessage by rememberUpdatedState(stringResource(R.string.settings_switch_failed))
    LaunchedEffect(accountSwitcher) {
        accountSwitcher.switchFailures.collect {
            snackbarHostState.showSnackbar(
                message = switchFailedMessage,
                duration = SnackbarDuration.Short
            )
        }
    }
    // Library-side playlist mutations (currently: create from the "+" FAB).
    // PlaylistDetail ViewModel has its own messages flow wired at its
    // composable scope since it's a short-lived push page.
    LaunchedEffect(Unit) {
        libraryViewModel.messages.collect { message ->
            val pending = shellContext.getString(R.string.library_feedback_apple_music_pending)
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (message == pending) {
                    shellContext.getString(R.string.library_action_check)
                } else {
                    null
                },
                duration = if (message == pending) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                libraryViewModel.checkPendingLibraryAddition()
            }
        }
    }

    val closeMemories = remember(experienceSessionStore) {
        {
            experienceSessionStore.setHomeSurface(HomeSurface.Feed)
        }
    }

    // Drive open/close animation from the surface flag. If a gesture has
    // already brought the reveal to the matching endpoint, the guard skips
    // the no-op animation so the gesture-driven settle isn't interrupted.
    // launchAnimateTo is settleJob-tracked, so a drag that starts while the
    // panel is animating cancels the spring instead of fighting it.
    // The surface-driven ride crosses the whole screen, so it takes the slow
    // spatial spring (Standard: no overshoot past the top) — on the shorter
    // gesture settle a tap-open read as a cut (2026-11-12). Drags and back
    // cancels keep RevealState's own settle.
    val memoriesRideSpec = YoinMotion.slowSpatialSpec<Float>(role = YoinMotionRole.Standard)
    // A gesture settle already heading for the surface's endpoint keeps the
    // ride (Home commits at release, before its spring lands): one settle
    // owner, and the fling's velocity is kept.
    LaunchedEffect(homeSurface) {
        when (homeSurface) {
            HomeSurface.Memories -> if (memoriesReveal.fraction > 0.001f && memoriesReveal.settleTarget != 0f) {
                // Opening from closed mounts the whole deck in this frame: let
                // its first layout and raster land before the spring's clock
                // starts, or the spring covers most of the screen in one frame.
                if (memoriesReveal.fraction >= 0.999f) awaitSteadyFrames()
                memoriesReveal.launchAnimateTo(this, 0f, memoriesRideSpec)
            }
            HomeSurface.Feed, HomeSurface.Edit -> if (memoriesReveal.fraction < 0.999f && memoriesReveal.settleTarget != 1f) {
                memoriesReveal.launchAnimateTo(this, 1f, memoriesRideSpec)
            }
        }
    }
    // Safety net: the reveal and the surface the back resolver reads never stay
    // out of step. Reacts only when the reveal comes to rest somewhere new
    // (drop(1): not the state it mounted in) — never on a surface change, so a
    // back that sets Feed while the page still sits open is not undone. State
    // only: the reveal is already where the surface says, so no ride starts.
    LaunchedEffect(memoriesReveal) {
        snapshotFlow { memoriesReveal.restingEndpoint }
            .drop(1)
            .collect { restedAt ->
                if (restedAt == null || homeEdit.isEditing) return@collect
                val live = experienceSessionStore.state.value.homeSurface
                reconcileMemoriesSurface(live, restedAt)?.let(experienceSessionStore::setHomeSurface)
            }
    }
    // Consistency heal: whatever replaced the Edit surface ends the session —
    // without writing the surface back over it. Reads the live surface, not
    // this effect's key: an enter() that lands before the effect runs is
    // already Edit again and must survive.
    LaunchedEffect(homeSurface) {
        val live = experienceSessionStore.state.value.homeSurface
        if (live != HomeSurface.Edit && homeEdit.isEditing) homeEdit.onSurfaceLost()
    }

    LaunchedEffect(selectedSection) {
        if (selectedSection != YoinSection.HOME) {
            memoriesReveal.snapTo(1f)
            if (homeEdit.isEditing) homeEdit.snapExit()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            // The pages' own neutral wash, not a flat background: the shell
            // shows through beside the Now Playing panel's rounded corners,
            // and a flat fill there read as a dark notch (Discord, 10-18).
            .background(rememberNeutralPageWash()),
    ) {
        // The columns region: everything beside the Now Playing panel. The
        // shell column takes what the detail column (gutter + page) leaves,
        // on the column's open/close spring; each column reads its OWN width.
        // Column tiers come from the region at rest (window − a settled
        // panel); the live widths are the layout's (measure phase only).
        val windowWidth = rememberWindowWidthDp()
        // The columns re-tier when the panel starts opening, but only after it
        // has finished closing (the columns are then at rest at their new
        // width): a page swapping to its wide layout mid-slide doubled the
        // album cover and jumped (2026-11-12). Derived: flips twice, not per frame.
        val holdsNpPanel by remember(npPanel) {
            derivedStateOf { npPanel.panelOpen || npPanel.isMoving }
        }
        val restingRegionWidth = (windowWidth - if (holdsNpPanel) npPanel.panelWidth else 0.dp)
            .coerceAtLeast(0.dp)
        val columnWindowInfos = rememberColumnWindowInfos(restingRegionWidth, paneState, paneSplit)
        // Post-release settles have no touch boost: vote High while the
        // column or the panel beside it moves (ARR panels pace them at 60Hz).
        val columnsMoving by remember(paneState, npPanel) {
            derivedStateOf { paneState.openFraction.isRunning || npPanel.isMoving }
        }
        // The shell column's width is moving (springs, a gesture carrying the
        // panel, or the handle): feeds whose height follows width place their
        // items 1:1 meanwhile. One State for the shell's lifetime — the panel
        // inset is re-created when it opens or closes, and a new object in
        // this static local would invalidate the whole shell subtree.
        val currentNpPanel by rememberUpdatedState(npPanel)
        val paneWidthInMotion = remember(paneState, paneSplit) {
            derivedStateOf {
                paneState.openFraction.isRunning || currentNpPanel.isMoving ||
                    currentNpPanel.isCarried || paneSplit.dragging
            }
        }
        DetailColumnsLayout(
            paneState = paneState,
            split = paneSplit,
            modifier = Modifier
                .fillMaxSize()
                .voteHighFrameRate(columnsMoving)
                // The detail column's page fills the panel's corners with its
                // edge; the shell pages alone keep the wash below (their
                // full-bleed rows run under the panel and would streak).
                .pageBesideNowPlayingPanel(npPanel, fillCorners = { paneState.isVisible }),
            shell = {
        CompositionLocalProvider(
            LocalYoinWindowInfo provides columnWindowInfos.shell.value,
            LocalPaneWidthInMotion provides paneWidthInMotion,
        ) {
            AnimatedContent<YoinSection>(
                targetState = selectedSection,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                // AOSP "entering target": while a detail page's predictive back
                // collapses its card above this (now-visible) window, the shell
                // CONTENT sits 96dp left, scales in sync and follows the finger,
                // then settles on commit. The bar below stays put — it is the
                // static twin under the detail window's bar.
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        rememberDetailBackEnteringModifier(
                            experienceSessionStore,
                            experienceSession.detailChromeActive,
                        ),
                    ),
                label = "shellSection",
            ) { section: YoinSection ->
                when (section) {
                    YoinSection.HOME -> {
                        // The page wash runs full-bleed, under the edge-split
                        // capsules and into the cutout band too: the page
                        // itself is inset past them (edgeContentPadding), and
                        // the wash is a vertical gradient with Home's own
                        // parameters, so the two meet without a seam.
                        ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
                            HomeScreen(
                                viewModel = homeViewModel,
                                accountSwitcher = accountSwitcher,
                                otherProfiles = otherProfiles,
                                lyricHighlights = lyricHighlights,
                                memoryLedger = memoryLedger,
                                madeForYou = madeForYou,
                                echoes = echoes,
                                isPlaying = isPlaying,
                                activeSongId = currentTrack?.id?.toString(),
                                // Something above Home owns the screen (Now
                                // Playing, the detail column): Home keeps quiet
                                // and leaves back to it.
                                // paneHasEntries, not paneOpen: Home re-tiers once
                                // the column has left, never in its close spring.
                                homeCovered = showNowPlaying || paneHasEntries,
                                editController = homeEdit,
                                onNavigateToSettings = { navigateToSettingsFromShell(null) },
                                // Memories never opens over edit mode (the surface
                                // heal would end the edit under the deck).
                                onNavigateToMemories = {
                                    if (!homeEdit.isEditing) {
                                        experienceSessionStore.setHomeSurface(HomeSurface.Memories)
                                    }
                                },
                                onOpenMemoryFocus = { sessionId ->
                                    if (!homeEdit.isEditing) {
                                        // Park the focus, then open — MemoriesViewModel's
                                        // observer builds the deck stopped on this album.
                                        experienceSessionStore.requestMemoriesFocus(sessionId)
                                        experienceSessionStore.setHomeSurface(HomeSurface.Memories)
                                    }
                                },
                                memoriesRevealState = memoriesReveal,
                                onCommitMemoriesReveal = {
                                    if (homeEdit.isEditing) {
                                        memoriesReveal.launchAnimateTo(shellScope, 1f)
                                    } else {
                                        experienceSessionStore.setHomeSurface(HomeSurface.Memories)
                                    }
                                },
                                onAlbumClick = navigateToAlbumFromShell,
                                onArtistClick = { artistId -> navigateToArtistFromShell(artistId, null) },
                                onPlaylistClick = { playlistId -> navigateToPlaylistFromShell(playlistId, null) },
                                // Its snapshot can be up before the source: a tap then waits for it.
                                onSongClick = homeSongTap::tap,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = shellAnimatedVisibilityScope,
                                // Edge-split: the feed starts past the capsules (84dp)
                                // and stops short of a right cutout; the background
                                // above stays full-bleed. Memories below is NOT
                                // shifted — the group hides there, it only clears
                                // the cutout band (§6).
                                modifier = Modifier
                                    .fillMaxSize()
                                    // Behind Memories: 0.94 / 0.5 → 1 / 1 as it retreats (q, layer only).
                                    .then(rememberMemoriesHomeBehind(memoriesReveal))
                                    .nestedScroll(barScrollHide.connection)
                                    .then(edgeContentPadding),
                            )

                            if (memoriesMounted) {
                                // Switching accounts from a memory asks once first (it stops playback).
                                val memorySwitchGate = rememberMemorySwitchGate()
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        // −q·H, or a fade in place under reduced motion (layer only).
                                        .then(rememberMemoriesHostPose(memoriesReveal)),
                                ) {
                                    MemoriesScreen(
                                        viewModel = memoriesViewModel,
                                        revealState = memoriesReveal,
                                        onDismissed = closeMemories,
                                        // Memories mounts its own predictive back
                                        // (card level: q scrubs toward Home) here,
                                        // where the plain BackHandler used to be.
                                        backEnabled = shellBackOwner == ShellBackOwner.Memories,
                                        // The detail column keeps the bar up (it carries the
                                        // column's Play): the deck stays clear of it.
                                        // Until the column has left (paneHasEntries): a
                                        // re-layout of the deck in the close spring's
                                        // first frame made the column jump.
                                        bottomInset = if (paneHasEntries) {
                                            shellChromeInsets.calculateBottomPadding()
                                        } else {
                                            0.dp
                                        },
                                        // 印章卡唯一的导航出口：走 shell 的标准
                                        // detail 前进推入（隐藏底栏不参与 morph 交接）。
                                        // 不 dismiss —— Memories 留在原地，back
                                        // 从专辑页回来时它还在。
                                        // Another account's memory switches to that account first.
                                        onOpenAlbum = rememberMemoryAlbumOpen(
                                            app.container.repository,
                                            accountSwitcher,
                                            memorySwitchGate,
                                        ) { memory ->
                                            // MemoryEntry.entityId is the RAW id
                                            // (the coordinator strips the provider
                                            // prefix); AlbumDetailViewModel parses a
                                            // full MediaId — recombine or parse throws
                                            // and the page lands on "Couldn't load
                                            // this album." (memory → goto album).
                                            if (hasDetailPane) {
                                                markMemoryAlbumClick(memory, via = "pane")
                                                openPane(
                                                    DetailPaneRoute.Album("${memory.entityProvider}:${memory.entityId}"),
                                                )
                                            } else if (nav3DetailEnabled) {
                                                // In-window page over the deck: Memories stays
                                                // where it is, back lands on it.
                                                markMemoryAlbumClick(memory, via = "nav3")
                                                onNavigateToAlbum("${memory.entityProvider}:${memory.entityId}", null)
                                            } else if (canLaunchDetail()) {
                                                markMemoryAlbumClick(memory, via = "activity")
                                                detailLaunchPending = true
                                                try {
                                                    // Keep the deck mounted. Its hidden bottom bar must
                                                    // not participate in a shell chrome hand-off.
                                                    armDetailChrome()
                                                    onNavigateToAlbum(
                                                        "${memory.entityProvider}:${memory.entityId}",
                                                        null,
                                                    )
                                                } catch (error: RuntimeException) {
                                                    detailLaunchPending = false
                                                    experienceSessionStore.setDetailChromeActive(false)
                                                    throw error
                                                }
                                            }
                                        },
                                        onNavigateToNeoDbSettings = {
                                            navigateToSettingsFromShell("neodb")
                                        },
                                        onPlayMemoryTrack = { memory, trackIndex ->
                                            val owner = memory.otherProfile
                                            if (owner == null) {
                                                app.container.profileManager.activeSource.value?.let { source ->
                                                    playMemoryTrack(app.container, memory, trackIndex, source)
                                                }
                                            } else {
                                                // Another account's track: switch there (as Home's
                                                // other-accounts shelf does), then play once its source is up.
                                                val subject = memory.playbackSongs.getOrNull(trackIndex)?.title
                                                    ?: memory.title
                                                memorySwitchGate.request(owner, subject, opensAlbum = false) {
                                                    accountSwitcher.switchTo(owner.id, onLanded = {
                                                        shellScope.launch {
                                                            val source = withTimeoutOrNull(OtherProfileSourceWaitMs) {
                                                                app.container.profileManager.activeSource.first {
                                                                    it?.id == memory.entityProvider
                                                                }
                                                            } ?: return@launch
                                                            playMemoryTrack(app.container, memory, trackIndex, source)
                                                        }
                                                    })
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    MemorySwitchNotice(memorySwitchGate)
                                }
                            }
                        }
                    }

                    // Full-bleed page wash under the capsule / cutout band, as Home.
                    YoinSection.LIBRARY -> ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
                        LibraryScreen(
                            viewModel = libraryViewModel,
                            // The expanded search is a full-window dialog: a
                            // result opened as a column must close it to be seen.
                            // So is an in-window page (Zoom / Slide), which opens under it.
                            collapseSearchOnOpen = hasDetailPane || nav3DetailEnabled,
                            activeSongId = currentTrack?.id?.toString(),
                            isPlaying = isPlaying,
                            onNavigateToSettings = { navigateToSettingsFromShell(null) },
                            onArtistClick = { artistId -> navigateToArtistFromShell(artistId, null) },
                            onAlbumClick = { albumId -> navigateToAlbumFromShell(albumId, null) },
                            onPlaylistClick = { playlistId -> navigateToPlaylistFromShell(playlistId, null) },
                            onSongClick = { song ->
                                app.container.profileManager.activeSource.value?.let { source ->
                                    app.container.playbackManager.playSingle(
                                        track = song,
                                        source = source,
                                    )
                                }
                            },
                            onFavoriteSongClick = { song, queue, startIndex ->
                                val safeQueue = queue.ifEmpty { listOf(song) }
                                val safeIndex = startIndex.takeIf { it in safeQueue.indices }
                                    ?: safeQueue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                                app.container.profileManager.activeSource.value?.let { source ->
                                    app.container.playbackManager.play(
                                        tracks = safeQueue,
                                        startIndex = safeIndex,
                                        source = source,
                                        activityContext = ActivityContext.LikedSongs(
                                            coverArtId = safeQueue
                                                .firstOrNull()
                                                ?.let(::trackCoverArtId),
                                        ),
                                    )
                                }
                            },
                            onSongsListClick = { _, queue, index -> app.container.playSongsList(queue, index) },
                            onSearchSongClick = { _, queue, index -> app.container.playSearchResults(queue, index) },
                            onSearchNoteClick = openSearchNote,
                            onSearchLedgerAlbumClick = openSearchLedgerAlbum,
                            onSongLongClick = { song, leave -> librarySongMenu = song to leave },
                            accountSwitcher = accountSwitcher,
                            inboxViewModel = viewModel(factory = com.gpo.yoin.ui.inbox.InboxViewModel.Factory(app.container)),
                            modifier = Modifier
                                .fillMaxSize()
                                .then(edgeContentPadding),
                        )
                    }
                }
            }
        }
            },
            pane = {
            // The column's page knows when the Now Playing side panel sits
            // beside it (Panel, not Full): the album page then drops its hero
            // cover for the one in the panel (LocalNowPlayingPanelBeside).
            CompositionLocalProvider(LocalNowPlayingPanelBeside provides npPanel.panelOpen) {
                // ── Detail column: gutter (the M3 drag handle) + page, laid
                // out at the column's full width; DetailColumnsLayout slides
                // and clips it at the region's end.
                if (paneHasEntries) {
                    // The column ends when this branch leaves: its pages' view
                    // models end with it (a stack clear never pops entries).
                    val hostActivity = LocalActivity.current
                    DisposableEffect(Unit) {
                        onDispose {
                            if (hostActivity?.isChangingConfigurations != true) paneViewModels.endColumn()
                        }
                    }
                    // The gutter and the column sit on the shell's own neutral
                    // page wash (the column's page draws the same one), so the
                    // two columns meet as one surface — no pale strip between.
                    ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        DetailPaneDivider(split = paneSplit)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                // A page leaving the column (a push's 96dp
                                // recede) never draws over the gutter or the
                                // shell column (owner 2026-10-05, Fold).
                                .clipToBounds()
                                .detailPaneClosePreview(paneState, rtl = LocalLayoutDirection.current == LayoutDirection.Rtl),
                        ) {
                            // The page builds with the open request, during the
                            // prewarm (see DetailPaneState.pageReady), and rides
                            // in with the column — never a blank column first.
                            if (paneState.pageReady) {
                            CompositionLocalProvider(
                                LocalYoinWindowInfo provides columnWindowInfos.pane.value,
                                LocalNavigationEventDispatcherOwner provides paneBackOwner,
                                LocalViewModelStoreOwner provides paneViewModels,
                                LocalSharedPageBackground provides true,
                            ) {
                                DetailPaneHost(
                                    backStack = paneStack,
                                    app = app,
                                    isPlaying = isPlaying,
                                    currentTrackId = currentTrack?.id?.toString(),
                                    registry = paneRegistry,
                                    onPopEntry = { popPaneEntry() },
                                    onPush = pushPane,
                                    onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
                                    onMessage = { message ->
                                        shellScope.launch {
                                            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            }
                        }
                    }
                    }
                }
            }
            },
        )
        // The column's last page closes it — on the column's gated child
        // dispatcher, beside its NavDisplay (which pops stacked pages).
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides paneBackOwner) {
            DetailPaneCloseHandler(
                state = paneState,
                enabled = shellBackOwner == ShellBackOwner.DetailPane && paneStack.size == 1,
                onClose = closePane,
            )
        }
        // Home edit mode: back is a discrete Done without the haptic. On the
        // ROOT dispatcher, outside the section and column content, so it is
        // live whenever the resolver names it.
        BackHandler(enabled = isShellTop && shellBackOwner == ShellBackOwner.HomeEdit) {
            homeEdit.commitAndExit(HomeEditExitReason.Back)
        }

        // ── Now Playing overlay (scrim + slide-up + back layering) ───────
        NowPlayingOverlayHost(
            viewModel = nowPlayingViewModel,
            container = app.container,
            expanded = showNowPlaying,
            onExpandedChange = experienceSessionStore::setNowPlayingExpanded,
            backYields = showNowPlaying && shellBackOwner != ShellBackOwner.NowPlaying,
            // Keep Now Playing expanded across the push. NP is a shell-scoped
            // overlay, so when a detail Activity covers the shell, NP stops
            // rendering with it; returning restores NP in whatever stage the
            // user left it (Compact or Expanded Lyrics/About/Note) — the
            // Apple Music behaviour.
            onAlbumClick = { albumId -> navigateToAlbumFromShell(albumId, null) },
            onArtistClick = { artistId -> navigateToArtistFromShell(artistId, null) },
            onPlaylistClick = { playlistId -> navigateToPlaylistFromShell(playlistId, null) },
            sharedTransitionScope = sharedTransitionScope,
            panelMotion = npPanelMotion,
            panelMinContentWidth = npPanelMinContent,
        )

        // ── The mini player's long-press: the playing song's menu ─────────
        // (owner 2026-11-03, as Apple Music's mini player): the same song
        // sheet as a row's long-press, without the queue actions.
        if (miniMenuSongId != null) {
            val miniMenuHost = remember(app.container, nowPlayingViewModel) {
                TrackMenuHost(
                    container = app.container,
                    // The song as playback has it: the menu is about the one playing.
                    trackFor = { id ->
                        playbackManager.playbackState.value.currentTrack?.takeIf { it.id.toString() == id }
                    },
                    onMessage = { message ->
                        shellScope.launch { snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short) }
                    },
                    onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
                    onGoToAlbum = { albumId -> navigateToAlbumFromShell(albumId, null) },
                    onGoToArtist = { artistId -> navigateToArtistFromShell(artistId, null) },
                )
            }
            TrackMenuSheet(
                songId = miniMenuSongId,
                onDismissRequest = { miniMenuSongIdState = null },
                host = miniMenuHost,
                nowPlaying = true,
            )
        }

        // ── A Library song's long-press: the same song sheet as an album row's ──
        // (owner 2026-11-07: Library rows had no long-press where the account can't
        // write playlists; the sheet carries Add to Playlist where it can.)
        librarySongMenu?.let { (song, leave) ->
            val librarySongHost = remember(app.container, nowPlayingViewModel, song, leave) {
                TrackMenuHost(
                    container = app.container,
                    trackFor = { id -> song.takeIf { it.id.toString() == id } },
                    onMessage = { message ->
                        shellScope.launch { snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short) }
                    },
                    onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
                    onGoToAlbum = { albumId ->
                        leave()
                        navigateToAlbumFromShell(albumId, null)
                    },
                    onGoToArtist = { artistId ->
                        leave()
                        navigateToArtistFromShell(artistId, null)
                    },
                )
            }
            TrackMenuSheet(
                songId = song.id.toString(),
                onDismissRequest = { librarySongMenu = null },
                host = librarySongHost,
            )
        }

        // ── Navigation chrome: the Button Group in the window's form ──────
        // Bar forms slide the group fully off-screen BELOW the nav bar when
        // Now Playing rises: the group carries the nav-bar inset as internal
        // bottom padding, so a plain slide of `it` (its own height) would
        // leave it starting part-way up the screen. The edge capsules slide
        // off to the left instead. A form change (rotate, fold) crossfades.
        val navBarBottomPx = with(LocalDensity.current) {
            WindowInsets.navigationBars.getBottom(this)
        }
        // NOTE: a dock hand-off (shell → detail morph) deliberately does NOT
        // touch the bar. The detail window fades in with a group at the exact
        // same bounds/color, so the true crossfade happens between the two
        // windows; the real group stays put beneath and is simply there again
        // on return (including the predictive-back preview).
        // Cold-launch entrance: start hidden for one frame so the same
        // slide+fade that plays after a Now Playing dismiss also greets the
        // app open — the group rises in instead of just being there.
        var barEntered by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { barEntered = true }
        // The column's top page publishes its Play actions; while the column
        // swaps pages the old entry retires before the new one publishes, so
        // the bar keeps the last actions for that gap instead of falling back
        // to the theme stand-in for a frame.
        val livePaneBarActions = paneStack.lastOrNull()?.let { paneRegistry[it] }
        val lastPaneBarActions = remember { arrayOfNulls<BarPlaySplitActions>(1) }
        SideEffect {
            when {
                livePaneBarActions != null -> lastPaneBarActions[0] = livePaneBarActions
                !paneHasEntries -> lastPaneBarActions[0] = null
            }
        }
        // While a new column's page is still building, the bar shows the
        // theme stand-in, never the last column's page.
        val paneBarActions = livePaneBarActions
            ?: lastPaneBarActions[0].takeIf { paneHasEntries && paneState.pageReady }
        Crossfade(
            targetState = chromeForm,
            animationSpec = YoinMotion.effectsSpring(),
            label = "shellChromeForm",
        ) { form ->
            val formIsEdge = form == ShellChromeForm.EdgeSplit
            // Edge capsules slide over their own edge — the cutout's.
            val edgeOut = if (edgeSplitSide == EdgeSplitSide.Right) 1 else -1
            ZoomBackLog.d {
                "shell bar gate form=$form showNowPlaying=$showNowPlaying panelOpen=${npPanel.panelOpen} " +
                    "barEntered=$barEntered isShellTop=$isShellTop"
            }
            OverlayChromeVisibility(
                // Beside the side panel the group stays: the content it
                // navigates is still usable (it folds to Home / Library).
                expanded = showNowPlaying && !npPanel.panelOpen,

                enabled = barEntered,
                enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) + if (formIsEdge) {
                    YoinMotion.slideInHorizontally(role = YoinMotionRole.Standard) { edgeOut * it }
                } else {
                    YoinMotion.slideInVertically(role = YoinMotionRole.Standard) { it + navBarBottomPx }
                },
                exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) + if (formIsEdge) {
                    YoinMotion.slideOutHorizontally(role = YoinMotionRole.Standard) { edgeOut * it }
                } else {
                    YoinMotion.slideOutVertically(role = YoinMotionRole.Standard) { it + navBarBottomPx }
                },
            ) {
                val bgAvScope = this
                DisposableEffect(Unit) {
                    ZoomBackLog.d { "shell bar composed" }
                    onDispose { ZoomBackLog.d { "shell bar DISPOSED" } }
                }
                // The mini player's progress is the ONLY shell consumer of the
                // 4Hz position tick. Derive it inside this chrome subtree so
                // ticks recompose just this block — and stop entirely while Now
                // Playing is open (this AnimatedVisibility content is disposed).
                // Held while a detail window covers the shell: the tick would
                // otherwise redraw the frozen shell 4 times a second, each draw
                // stalling the main thread the visible window shares on the
                // busy RenderThread. Catches up on the first uncovered frame.
                val windowCovered = LocalWindowCovered.current
                val playbackProgress by remember(playbackManager, windowCovered) {
                    playbackManager.playbackState
                        .map { state ->
                            if (state.duration > 0L) {
                                (state.position.toFloat() / state.duration).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        }
                        .distinctUntilChanged()
                        .combine(snapshotFlow { windowCovered.value }) { progress, covered -> progress to covered }
                        .filter { (_, covered) -> !covered }
                        .map { (progress, _) -> progress }
                        .distinctUntilChanged()
                }.collectAsState(
                    // Seed from the live state, not 0f: this subtree remounts every
                    // time Now Playing closes, and a 0% first frame reads as a blip.
                    // Read inside remember so the StateFlow is not touched from
                    // composition; the seed matters only for that first frame.
                    initial = remember(playbackManager) {
                        playbackManager.playbackState.value.let { state ->
                            if (state.duration > 0L) {
                                (state.position.toFloat() / state.duration).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        }
                    },
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .besideNowPlayingPanel(npPanel)
                        // Drawn through a layer the pages' host can draw again over a page
                        // going back (ShellUnderPages).
                        .mirroredShellChrome()
                        .graphicsLayer {
                            // Couple the group to the Memories reveal so it
                            // slides/fades out together with the open gesture
                            // instead of waiting for the surface flip — down
                            // for the bar forms, left for the edge capsules.
                            // With the detail column open the one bar carries
                            // the column page's Play split; Memories then covers
                            // only the shell column and must not take the bar.
                            // The Home feed's scroll-hide rides the same pose.
                            val memoriesHide = (1f - memoriesReveal.fraction).coerceIn(0f, 1f)
                            val scrollHide = if (formIsEdge) 0f else barScrollHide.fraction
                            val hide = (1f - (1f - memoriesHide) * (1f - scrollHide)) *
                                (1f - paneState.openFraction.value).coerceIn(0f, 1f)
                            alpha = (1f - hide * 1.4f).coerceAtLeast(0f)
                            if (formIsEdge) {
                                translationX = edgeOut * hide * 120.dp.toPx()
                            } else {
                                translationY = hide * 120.dp.toPx()
                            }
                            if (!isShellTop) {
                                ZoomBackLog.tickSlot("bar") {
                                    "shell bar layer alpha=%.2f hide=%.2f memories=%.2f scroll=%.2f pane=%.2f size=%s".format(
                                        alpha, hide, memoriesHide, scrollHide, paneState.openFraction.value, size,
                                    )
                                }
                            }
                        }
                        .drawWithContent {
                            // Diagnostics: is the bar drawn at all while a page is on top?
                            if (!isShellTop) {
                                ZoomBackLog.tickSlot("barDraw") { "shell bar DRAWN size=$size" }
                            }
                            drawContent()
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    YoinChromeGroup(
                        form = form,
                        wide = windowInfo.layoutMode == LayoutMode.Wide,
                        // The centred bar's playback keys: the player's own actions.
                        transport = rememberBarTransport(nowPlayingViewModel, playbackManager),
                        // The pill became the side panel: the bar keeps only
                        // the two destinations, centred in the content pane.
                        navOnly = npPanel.panelOpen,
                        // Detail column open: the one bar spans both columns —
                        // nav on the shell's side, the column's page Play on
                        // its side — on the column's own open/close spring.
                        paneProgress = { paneState.openFraction.value },
                        // Home edit mode: [Undo|Add] [Done] on P; clicks route
                        // on the discrete editing flag.
                        editPose = barEditPose,
                        editing = homeEditing,
                        playSplitActions = paneBarActions,
                        selectedSection = selectedSection,
                        // Single settle owner for the group pose: open/restore
                        // morphs AND the detail-back commit settle (seeded from
                        // the frozen scrub pose bridged through the store, so the
                        // dissolve above crossfades onto a matching group).
                        chromeProgress = rememberShellBarChromeMorph(
                            experienceSessionStore,
                            experienceSession.detailChromeActive,
                        ),
                        currentTrackId = currentTrack?.id?.toString(),
                        currentTrackTitle = currentTrack?.title,
                        currentTrackArtist = currentTrack?.artist,
                        currentTrackCoverArtUrl = coverArtUrl,
                        isPlaybackReady = isPlaybackReady,
                        connectionErrorMessage = playbackConnectionError,
                        playbackProgress = playbackProgress,
                        isPlaying = isPlaying,
                        onHomeClick = showHomeFeed,
                        onNowPlayingLongClick = {
                            miniMenuSongIdState = currentTrack?.id?.toString()
                        },
                        onNowPlayingClick = openNowPlayingFromShell,
                        onLibraryClick = showLibraryHome,
                        onLibraryLongClick = openLibrarySearch,
                        // The mini-player → player morph wherever the player covers
                        // the bar (PillMorph): the phone column, the enlarged phone and
                        // the two columns (opened where no panel fits, or closed from
                        // their full state), and landscape; the side panel drops it, and
                        // so does the bar moving for the corner toggle (rememberPillMorph).
                        // Leaving the mini cover's shared element where NP has none
                        // would make it a no-peer shared element, which the
                        // SharedTransitionLayout lookahead measures with degenerate
                        // constraints — so the shell's side follows NP's exactly.
                        sharedTransitionScope = if (npSharesCover) {
                            sharedTransitionScope
                        } else {
                            null
                        },
                        animatedVisibilityScope = if (npSharesCover) {
                            bgAvScope
                        } else {
                            null
                        },
                        morphPillText = npPillMorph == PillMorph.CoverAndText,
                    )
                }
            }
        }

        // ── Shell-level snackbar host ────────────────────────────────────
        // Anchored bottom, overlaid above Now Playing / bottom nav. Spotify
        // connect failures surface here with actionable labels.
        // Beside the Now Playing panel and clear of the bar (its reserve).
        Box(
            modifier = Modifier
                .matchParentSize()
                .besideNowPlayingPanel(npPanel),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val windowCovered = LocalWindowCovered.current.value
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val openInBottom = maxOf(shellChromeInsets.calculateBottomPadding(), navBottom)
            // Show over every shell surface (Home, Library, Search, Memories, Now Playing);
            // only suppress when a detail/settings Activity is covering MainActivity (which draws its own).
            OpenInCard(
                prompt = openInPrompt.takeUnless { windowCovered },
                onAccept = openIn::accept,
                onAcceptProfile = openIn::acceptProfile,
                onDismiss = openIn::dismiss,
                currentProvider = app.container.profileManager.activeSource.collectAsState().value?.id,
                modifier = Modifier.padding(bottom = openInBottom),
                inbox = com.gpo.yoin.ui.openin.rememberOpenInCardInbox(app.container.openInInbox),
            )
            YoinSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(
                    bottom = shellChromeInsets.calculateBottomPadding(),
                    start = 12.dp,
                    end = 12.dp,
                ),
            )
        }
    }
}

/**
 * Action label shown on the shell snackbar for a given Spotify connect
 * failure. Returns null when the failure has no user-actionable recovery
 * yet (UX will just show a dismiss affordance instead).
 */
private fun actionLabelForFailure(
    failure: SpotifyConnectFailure,
    context: Context,
): String? = when (failure) {
    SpotifyConnectFailure.NoClientId ->
        context.getString(R.string.shell_snackbar_open_settings_no_client_id)
    SpotifyConnectFailure.SpotifyAppMissing -> null // phase 3 wires Play Store intent
    SpotifyConnectFailure.PremiumRequired -> null
    is SpotifyConnectFailure.AuthFailure ->
        context.getString(R.string.shell_snackbar_open_settings_auth)
    is SpotifyConnectFailure.TransportFailure -> null
    SpotifyConnectFailure.SpotifyAsleep -> context.getString(R.string.shell_snackbar_open_spotify)
}

private fun SpotifyConnectFailure.shouldOpenSpotifySettings(): Boolean = when (this) {
    SpotifyConnectFailure.NoClientId -> true
    is SpotifyConnectFailure.AuthFailure -> true
    SpotifyConnectFailure.SpotifyAppMissing -> false
    SpotifyConnectFailure.PremiumRequired -> false
    is SpotifyConnectFailure.TransportFailure -> false
    SpotifyConnectFailure.SpotifyAsleep -> false
}

/** The asleep hint's action opens the Spotify app ([com.gpo.yoin.player.PlaybackManager.openSpotify]). */
private fun SpotifyConnectFailure.opensSpotifyApp(): Boolean = this == SpotifyConnectFailure.SpotifyAsleep

/**
 * Flatten a track's cover art into the storage-key shape used by
 * `ActivityEvent` / `PlayHistory`. On Subsonic this is the classic raw id;
 * on Spotify it's the direct image URL. Falls back to the Subsonic album
 * id only when the track has no cover ref *and* the provider is Subsonic
 * (Spotify album ids aren't URL-shaped and would poison the storage key).
 */
internal fun trackCoverArtId(track: Track): String? =
    CoverRef.toStorageKey(track.coverArt)
        ?: track.albumId?.rawId?.takeIf { track.id.provider == MediaId.PROVIDER_SUBSONIC }

/**
 * A Library Songs row: the list plays on from the tapped song. Where Songs is
 * the service's liked list ([com.gpo.yoin.data.source.ServiceFeatures.favoritesAreLibrary],
 * Spotify, newest like first) it starts as Liked Songs — Spotify plays its own
 * collection from the tapped song (`spotify:collection:tracks` + `offset.uri`)
 * and its queue is left alone. Elsewhere Songs is no collection: context None.
 *
 * Only the window around the tapped row is handed over ([startWindowQueue]),
 * on every provider. Apple's Songs list runs to 500 songs, and MusicKit
 * prepares a queue with ONE catalog request for all its ids, which Apple
 * caps at 300 — a large library would fail the start a single song used to
 * play. Spotify cuts its `uris` fallback to the same window anyway.
 */
internal fun AppContainer.playSongsList(queue: List<Track>, startIndex: Int) {
    val source = profileManager.activeSource.value ?: return
    val window = startQueueFor(source.id, queue, startIndex)
    val activityContext = if (ServiceFeatureCatalog.forProvider(source.id).favoritesAreLibrary) {
        // The collection's cover, as Favorites gives it: the newest like's.
        ActivityContext.LikedSongs(coverArtId = queue.firstOrNull()?.let(::trackCoverArtId))
    } else {
        ActivityContext.None
    }
    playbackManager.play(window.tracks, window.startIndex, source, activityContext)
}

/**
 * A search result's song, with the songs found with it next (Gemini review
 * 2026-10-20: it used to play alone and stop). They come from no album or
 * playlist: nothing to say they play from.
 */
internal fun AppContainer.playSearchResults(songs: List<Track>, startIndex: Int) {
    val source = profileManager.activeSource.value ?: return
    if (startIndex !in songs.indices) return
    val window = startQueueFor(source.id, songs, startIndex)
    playbackManager.play(window.tracks, window.startIndex, source, ActivityContext.None)
}

/**
 * A song opened from a music link on its own service ("Open in Yoin", docs/open-in-yoin.md), once its
 * account is the one in use: read whole where the service can, else started by its id alone (Spotify and
 * Apple Music start by id; the player fills in the rest).
 */
/**
 * Resolves a song link on its own service and opens its album with the track highlighted instead of
 * starting playback automatically. Falls back to Search if the track carries a title without an album ID.
 */
internal suspend fun AppContainer.openOpenInTrack(
    id: MediaId,
    openAlbum: (albumId: MediaId, songId: MediaId) -> Unit,
    openSearchFallback: (query: String) -> Unit,
    onLoadError: suspend () -> Unit,
) {
    // Just switched (or started cold by a share): the account's source may still be on its way.
    val source = withTimeoutOrNull(OPEN_IN_SOURCE_WAIT_MS) {
        profileManager.activeSource.first { it?.id == id.provider }
    } ?: return
    val track = try {
        source.library().getTrack(id)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
        val albumId = track?.albumId
        val fallbackQuery = listOfNotNull(track?.title, track?.artist)
            .map(String::trim)
            .filter(String::isNotBlank)
            .joinToString(" ")
        when {
            albumId != null -> openAlbum(albumId, track.id)
            fallbackQuery.isNotBlank() -> openSearchFallback(fallbackQuery)
            else -> onLoadError()
        }
    }
}

private const val OPEN_IN_SOURCE_WAIT_MS = 10_000L

/**
 * [queue] as a start hands it over: whole on Subsonic, whose player takes any
 * length, else the [startWindowQueue] Spotify's `uris` start and MusicKit's
 * catalog request are held to. Library Songs used to cut Subsonic too.
 */
private fun startQueueFor(provider: String, queue: List<Track>, startIndex: Int): PlayableQueue =
    if (provider == MediaId.PROVIDER_SUBSONIC) PlayableQueue(queue, startIndex) else startWindowQueue(queue, startIndex)

internal fun canLaunchDetailFromShell(
    lifecycleState: Lifecycle.State,
    backPhase: DetailBackPhase,
    launchPending: Boolean = false,
): Boolean = lifecycleState == Lifecycle.State.RESUMED &&
    backPhase == DetailBackPhase.Idle &&
    !launchPending

private const val DETAIL_LAUNCH_PAUSE_GRACE_MS = 500L

/** Tap-time prefetch for a page opened into the shell's detail column (ui/detail/DetailPrefetch.kt). */
private fun YoinRepository.prefetchPaneDetail(route: DetailPaneRoute) = when (route) {
    is DetailPaneRoute.Album -> prefetchAlbumDetail(route.albumId)
    is DetailPaneRoute.Artist -> prefetchArtistDetail(route.artistId)
    is DetailPaneRoute.Playlist -> prefetchPlaylistDetail(route.playlistId)
}

/** Debug-only `detail.click` for a page opened into the shell's detail column. */
private fun markDetailClick(route: DetailPaneRoute, via: String) {
    val kind = when (route) {
        is DetailPaneRoute.Album -> "album"
        is DetailPaneRoute.Artist -> "artist"
        is DetailPaneRoute.Playlist -> "playlist"
    }
    YoinPerf.detailClick(kind, route.entityId, via)
}

/**
 * [open] for a Memories stamp's album, starting the album's tap-time prefetch first (ui/detail/DetailPrefetch.kt).
 * Remembered per [open] — a lambda the compiler already memoizes on what it captures — so the deck keeps getting
 * the same callback instance across recompositions and can still skip them.
 */
@Composable
private fun rememberMemoryAlbumOpen(
    repository: YoinRepository,
    accountSwitcher: AccountSwitcherViewModel,
    switchGate: MemorySwitchGate,
    open: (MemoryEntry) -> Unit,
): (MemoryEntry) -> Unit =
    remember(repository, accountSwitcher, switchGate, open) {
        { memory ->
            val go = {
                repository.prefetchAlbumDetail("${memory.entityProvider}:${memory.entityId}")
                open(memory)
            }
            // Another account's memory: its album is that account's, so switch there first (the deck keeps
            // the card in view across the switch) and open the album once the account is in use. The first
            // time, the one-off notice asks before switching.
            val owner = memory.otherProfile
            if (owner == null) {
                go()
            } else {
                switchGate.request(owner, memory.title, opensAlbum = true) {
                    accountSwitcher.switchTo(owner.id, onLanded = go)
                }
            }
        }
    }

/** How long playing another account's memory track waits for that account's source after the switch. */
private const val OtherProfileSourceWaitMs = 10_000L

/** Play [memory]'s track at [trackIndex] (its queue, or the one song) on [source]. */
private fun playMemoryTrack(container: AppContainer, memory: MemoryEntry, trackIndex: Int, source: MusicSource) {
    val queue = memory.playbackSongs
    if (queue.isEmpty()) return
    val startIndex = trackIndex.coerceIn(0, queue.lastIndex)
    val activityContext = memory.toPlaybackActivityContext()
    if (memory.entityType == MemoryEntityType.SONG || queue.size <= 1) {
        container.playbackManager.playSingle(
            track = queue[startIndex],
            source = source,
            activityContext = activityContext,
        )
    } else {
        container.playbackManager.play(
            tracks = queue,
            startIndex = startIndex,
            source = source,
            activityContext = activityContext,
        )
    }
}

/** Debug-only `detail.click` for a Memories stamp's album (its full MediaId, as the page is opened with). */
private fun markMemoryAlbumClick(memory: MemoryEntry, via: String) {
    YoinPerf.detailClick("album", "${memory.entityProvider}:${memory.entityId}", via)
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun YoinNavHostPreview() {
    YoinTheme {
        YoinNavHost()
    }
}
