package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.handPointer
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.blend.AddToBlendSheet
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.QueueEditActions
import com.gpo.yoin.ui.component.ShowAppNotices
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.showYoinSnackbar
import com.gpo.yoin.ui.detail.ScrapbookFocusRequest
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.navigation.back.OverlayPlayerVisibility
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Runs [onReopen] when the player opens again after it was closed — never when it is recreated while open
 * (a rotation, a configuration change): the last state is saved with the composition.
 */
@Composable
internal fun NowPlayingReopenEffect(expanded: Boolean, onReopen: () -> Unit) {
    var wasExpanded by rememberSaveable { mutableStateOf(expanded) }
    val latest by rememberUpdatedState(onReopen)
    LaunchedEffect(expanded) {
        if (expanded && !wasExpanded) latest()
        wasExpanded = expanded
    }
}

/**
 * The complete Now Playing overlay — scrim, slide-up visibility, drag-to-
 * dismiss, stage reshape ownership, layered (predictive) back handling — as a
 * host-agnostic composable. The shell mounts it over the nav content; the
 * detail Activities mount it over their pages so the pill opens NP IN PLACE
 * and back returns to the page beneath (no shell relaunch, no home cameo).
 *
 * The host owns only the expanded flag ([expanded]/[onExpandedChange]) and
 * where its nav callbacks go; everything NP-internal (stage animatable, back
 * layering, per-tick readers) lives here. Back handlers are all gated on
 * [expanded], so a closed overlay never intercepts the host's native back.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingOverlayHost(
    viewModel: NowPlayingViewModel,
    container: AppContainer,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onBlendClick: ((String) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    // Where the panel's live travel is published for the content beside it
    // (see NowPlayingPanelMotion / besideNowPlayingPanel).
    panelMotion: NowPlayingPanelMotion? = null,
    // The floor the host keeps beside a side panel (two columns while the
    // Wide shell shows its detail column) — the same value the host passes
    // to its own rememberNowPlayingFrame.
    panelMinContentWidth: Dp = NowPlayingPanelMinContentWidth,
    // The side panel open beside a surface opened AFTER it (Memories, the
    // detail column): back belongs to that newer surface first, so every
    // level here stands down (ShellBackResolver, reverse opening order).
    backYields: Boolean = false,
) {
    val nowPlayingUiState by viewModel.uiState.collectAsState()
    val aboutUiState by viewModel.aboutUiState.collectAsState()
    val askState by viewModel.askState.collectAsState()
    val queueSheetOpen by viewModel.queueSheetOpen.collectAsState()
    val requestedMode by viewModel.stageMode.collectAsState()
    // Keep the departing stage alive for the flight to the pill. Even if that flight reverses
    // before disposal, a new open must never inherit its ink clock or its immersive spring.
    var lastHost by remember { mutableStateOf<FocusInkHost?>(null) }
    val focusInkHost = remember(expanded) {
        if (expanded) FocusInkHost() else lastHost ?: FocusInkHost()
    }
    val reopening = remember(expanded, requestedMode) {
        expanded && lastHost != null && lastHost !== focusInkHost
    }
    SideEffect { lastHost = focusInkHost }
    val stageMode = if (reopening && requestedMode == NowPlayingStageMode.Immersive) {
        NowPlayingStageMode.Compact
    } else {
        requestedMode
    }
    val panelPreferred by viewModel.panelPreferred.collectAsState()
    val detailPage by viewModel.detailPage.collectAsState()
    val notesState by viewModel.notesState.collectAsState()
    val devicesState by viewModel.devicesState.collectAsState()
    val lyricsSearchState by viewModel.lyricsSearchState.collectAsState()
    val skipDirection by viewModel.skipDirection.collectAsState()
    val singMode by container.singController.mode.collectAsState()
    val singVocalLevel by container.singController.vocalLevel.collectAsState()
    val singAvailability by container.singController.availability.collectAsState()
    val singFailureTick by container.singController.failureTick.collectAsState()
    // The cover's long-press song menu (LocalNowPlayingCoverMenu): this
    // window's navigation, playlist sheet and snackbar.
    val currentOnAlbumClick by rememberUpdatedState(onAlbumClick)
    val currentOnArtistClick by rememberUpdatedState(onArtistClick)
    val coverMenuHost = remember(container, viewModel) {
        TrackMenuHost(
            container = container,
            trackFor = { id ->
                container.playbackManager.playbackState.value.currentTrack?.takeIf { it.id.toString() == id }
            },
            onMessage = viewModel::postMessage,
            onAddToPlaylist = viewModel::requestAddTracksToPlaylist,
            onGoToAlbum = { id -> currentOnAlbumClick(id) },
            onGoToArtist = { id -> currentOnArtistClick(id) },
        )
    }
    // Share as image from About and Note (LocalShareSheetHost); what it can
    // share is read from here when a sheet opens (LocalShareSources).
    // Held by the ViewModel: a rotation keeps an open sheet, its choices and the lyrics pick.
    val shareRetained = viewModel.shareRetained
    val shareHost = shareRetained.host
    val latestShareState by rememberUpdatedState(nowPlayingUiState)
    val latestShareAbout by rememberUpdatedState(aboutUiState)
    val latestShareNotes by rememberUpdatedState(notesState)
    val shareSources = remember(container, viewModel) {
        ShareSources(
            state = { latestShareState as? NowPlayingUiState.Playing },
            aboutEntries = { (latestShareAbout as? AboutUiState.Ready)?.entries.orEmpty() },
            notes = { latestShareNotes },
            positionMs = { viewModel.positionMs.value },
            aiProvider = { container.aiProviderStore.prefs.value.provider },
        )
    }
    // A long-pressed About row's sheet (LocalAboutEntryActions): the row in
    // its album's scrapbook, opened at its editor, or Gemini's answer again.
    val aboutActions = remember(container, viewModel) {
        val currentTrack = { container.playbackManager.playbackState.value.currentTrack }
        AboutEntryActions(
            regenerating = viewModel.aboutRegenerating,
            canManage = { currentTrack()?.albumId != null },
            onManage = { entry ->
                // Only the playing song's own row: one picked just before the song moved on stays put.
                currentTrack()?.takeIf { track ->
                    entry.titleKey == SongAboutEntry.normalize(track.title.orEmpty()) &&
                        entry.artistKey == SongAboutEntry.normalize(track.artist.orEmpty()) &&
                        entry.albumKey == SongAboutEntry.normalize(track.album.orEmpty())
                }?.let { track ->
                    track.albumId?.let { albumId ->
                        ScrapbookFocusRequest.request(track.id.toString(), edit = entry.aboutRef())
                        currentOnAlbumClick(albumId.toString())
                    }
                }
            },
            onRegenerate = viewModel::regenerateAbout,
            onShare = { entry -> shareHost.open(ShareRequest(ShareTab.About, aboutFocus = entry)) },
        )
    }

    // The frame this window gives Now Playing (断点交接 §3.4 / §14.1) — the
    // same resolution the host content beside a side panel reads.
    val liveFrame = rememberNowPlayingFrame(viewModel, panelMinContentWidth)
    // The player leaves in the frame it was last SHOWN in (see
    // rememberShownNowPlayingFrame); the bar's morph gate reads the same.
    val frame = rememberShownNowPlayingFrame(expanded, liveFrame)
    val presentation = frame.presentation
    // The pill → cover morph for this open or close, as the bar computes it.
    // Read only while the player enters or leaves — see coverMorph below.
    val pillMorph = rememberPillMorph(expanded, presentation)
    val dualPaneNowPlaying = presentation == NowPlayingPresentation.DualPane
    // The two-column player (DualPane, a landscape handset, Tabletop): the page is always on screen.
    val pageAtRest = presentation.showsPageAtRest
    val panelMode = presentation == NowPlayingPresentation.Panel
    // Medium or Wide full window: panel ⇄ Full (enlarged phone / two columns)
    // share one container that slides in from the right; everything else
    // rises from the bottom.
    val panelFamily = frame.panelAvailable &&
        (panelMode || presentation == NowPlayingPresentation.Enlarged || dualPaneNowPlaying)
    // Focus reads the whole window (layout v4): entered from the side panel, the container opens to
    // the window's own player and goes back to the panel when focus ends.
    val focusFromPanel = panelMode && stageMode == NowPlayingStageMode.Immersive

    // Size switches while open: unfolding a phone lands in the Full state,
    // Medium ⇄ Wide keeps the user's choice, any other arrival (and a fresh
    // open) starts as the user keeps it, full window by default. The flag lives in the
    // ViewModel, so a recreated detail Activity keeps the user's choice.
    val windowInfo = LocalYoinWindowInfo.current
    val layoutMode = windowInfo.layoutMode
    // Height first (adaptive principle 1): a short window is a handset whatever
    // its width — so unfolding from a landscape outer screen also counts as
    // growing out of Compact. Saveable: the detail Activities are recreated on
    // fold / unfold, and the rule needs the size class before it.
    val npSizeClass = if (!windowInfo.isHeightAtLeastMedium && layoutMode != LayoutMode.Tabletop) {
        LayoutMode.Compact
    } else {
        layoutMode
    }
    var lastLayoutMode by rememberSaveable { mutableStateOf(npSizeClass) }
    LaunchedEffect(npSizeClass) {
        val previous = lastLayoutMode
        lastLayoutMode = npSizeClass
        if (previous != npSizeClass) {
            viewModel.setMediumFullscreen(
                fullscreenAfterLayoutChange(
                    previous = previous,
                    current = npSizeClass,
                    expanded = expanded,
                    wasFullscreen = viewModel.mediumFullscreen.value,
                    panelPreferred = viewModel.panelPreferred.value,
                ),
            )
        }
    }
    // A re-open (not a recreation while open: rotation keeps everything) starts full window, or in the
    // panel where the user keeps it, and on the resting player — not in Focus (YOI-47).
    NowPlayingReopenEffect(expanded) {
        viewModel.resetFullscreenForOpen()
        viewModel.resetFocusForOpen()
    }
    val expandedNow by rememberUpdatedState(expanded)
    var dismissDragPx by remember { mutableStateOf(0f) }
    var predictiveBackProgress by remember { mutableStateOf(0f) }
    // Expanded-collapse (and enlarged → panel) predictive back drives a
    // uniform SCALE-down preview (below) instead of scrubbing a layout
    // reshape — a partial reshape freezes a half-built, truncated stage; a
    // uniform scale of the complete layout cannot.
    // The stage's back preview pose: snapped from the finger on every back
    // event, sprung home only on release (StageBackPreview).
    val stageBack = remember { StageBackPreview() }
    // Focus v15's stage host, shared with the screen: the stage's back gesture is driven from here (YOI-47)
    val focusBack = remember(focusInkHost) { Animatable(0f) }
    // Moving the whole live layer first keeps the expensive change to the mini player off
    // the release frame. A fresh open always owns a fresh translation, even on reversal.
    val inkDeparture = remember(focusInkHost) { Animatable(0f).apply { updateBounds(0f, 1f) } }
    val departureSpec = YoinMotion.slowSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val stageBackScope = rememberCoroutineScope()
    val stageProgress = key(focusInkHost) { rememberNowPlayingStageProgress(initialMode = stageMode) }
    val dragResetSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    // A fresh open starts full window, or in the panel where the user keeps
    // it (layout v4). (The flag is also reset once a closed player's exit has
    // finished — see the content's DisposableEffect — so a re-open never
    // resolves the other state for its first frames.) A re-open
    // during the exit takes the dismiss pose back on the drag-reset spring.
    LaunchedEffect(expanded) {
        if (expanded) {
            predictiveBackProgress = 0f
            if (dismissDragPx != 0f) {
                animate(dismissDragPx, 0f, animationSpec = dragResetSpec) { value, _ -> dismissDragPx = value }
            }
        }
    }
    // Fast, near-critical spring owns the whole stage reshape (expand, collapse,
    // and gesture-release settle). Non-bouncy so the open never overshoots past
    // 1.0 (which would re-trigger the cover-flight flash); fast so a released
    // back gesture reads as a continuation rather than a slow snap.
    val stageAnimationSpec = YoinMotion.stageSettleSpring<Float>()
    // The close preview only shows the start of the exit (the owner's 20% rule, YOI-65): a fifth of the
    // window's height at full progress, never the old flat 1200px (nearly half a tablet; PAUSE went off-screen).
    val windowHeightPx = LocalWindowInfo.current.containerSize.height.toFloat()
    val overlayOffsetPx by animateFloatAsState(
        targetValue = nowPlayingBackPreviewTravelPx(predictiveBackProgress, windowHeightPx),
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "overlayOffsetPx",
    )
    // The release spring that takes the preview home (commit or cancel). The
    // gesture itself snaps — the old chase (a spring restarted on every back
    // event) kept the stage trailing the finger: "不跟手" (owner, 2026-10-07).
    val stageBackSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    fun releaseStageBack() {
        stageBackScope.launch { stageBack.progress.animateTo(0f, stageBackSpec) }
    }

    // YOI-62 (51): ONE back controller for the expanded page (lyrics, About, Note) — the top bar's arrow, the
    // docked cover beside it and system back. The arrow (pointing left) turns a fifth of the way down as the
    // preview (StageBackPreview.collapseArrow; the gesture snaps it from the finger below), then the collapse
    // turns it the rest of the way while the page returns to the resting player. A tap (or a back with no
    // progress, 3-button / a11y) plays that preview on its own, then commits.
    val collapseTap = remember { arrayOfNulls<Job>(1) }
    val collapseTapSpec = YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val stageModeNow by rememberUpdatedState(stageMode)
    val collapseStage: () -> Boolean = remember(viewModel, stageBack, stageBackScope) {
        {
            if (stageModeNow != NowPlayingStageMode.Expanded) {
                viewModel.stepBackStage()
            } else {
                if (collapseTap[0]?.isActive != true) {
                    collapseTap[0] = stageBackScope.launch {
                        stageBack.collapseArrow.animateTo(1f, collapseTapSpec)
                        viewModel.stepBackStage()
                    }
                }
                true
            }
        }
    }
    // The arrow preview's settle owner outside a gesture: a cancel (or a re-expand) springs it home; after a
    // commit it holds while the detail spring turns the arrow down, then clears where it can't show (detail 0).
    LaunchedEffect(stageMode, stageProgress, stageProgress.isGestureDriving) {
        if (stageProgress.isGestureDriving) return@LaunchedEffect
        if (stageMode == NowPlayingStageMode.Expanded) {
            if (collapseTap[0]?.isActive != true) stageBack.collapseArrow.animateTo(0f, stageBackSpec)
        } else {
            snapshotFlow { stageProgress.detail }.first { it <= 0f }
            stageBack.collapseArrow.snapTo(0f)
        }
    }

    // isGestureDriving is a KEY, not just an early-return guard: when a gesture
    // ends (endGesture flips the flag) this effect re-runs and reconciles the
    // shared progress to the CURRENT stageMode. That re-convergence is what
    // (a) restores a cancelled back gesture — stageMode is still Expanded, so
    // detail springs back to 1 (velocity-continuous via the Animatable) without
    // needing a settle inside the already-cancelled handler coroutine — and
    // (b) recovers any stageMode change that landed mid-gesture (e.g. a tap to
    // re-expand during the post-commit settle), which a one-shot guard would
    // silently drop, wedging stageMode and stageProgress apart.
    LaunchedEffect(stageMode, stageProgress, stageProgress.isGestureDriving) {
        if (stageProgress.isGestureDriving) return@LaunchedEffect
        launch {
            stageProgress.animateDetailTo(
                target = if (stageMode == NowPlayingStageMode.Expanded) 1f else 0f,
                spec = stageAnimationSpec,
            )
        }
        launch {
            stageProgress.animateImmersiveTo(
                target = if (stageMode == NowPlayingStageMode.Immersive) 1f else 0f,
                spec = stageAnimationSpec,
            )
        }
    }

    // The two-column player (DualPane, a landscape handset, Tabletop) has no
    // Expanded substate for the lyrics (its page is always on screen), so collapse
    // a stale Expanded to Compact when entering it. The one exception is the wide
    // form's left page: About or Notes opened from its shelf is the Expanded stage
    // (it collapses on back, like the phone's). Writes ONLY stageMode; the
    // reconcile effect above stays the sole driver of the stage Animatable.
    val leftPage = dualPaneNowPlaying && detailPage != NowPlayingDetailPage.Lyrics
    LaunchedEffect(pageAtRest, leftPage, stageMode) {
        if (pageAtRest && !leftPage && stageMode == NowPlayingStageMode.Expanded) {
            // Remembered for the way back: a rotation to one column reopens it (below).
            viewModel.expandedBeforeTwoColumns = true
            viewModel.setStageMode(NowPlayingStageMode.Compact)
        }
    }
    // Back to one column (a tablet or a phone turned to portrait): the stage the lyrics were expanded in before
    // the two columns comes back, and so does the lyrics page when select mode or a pick's share sheet is on —
    // the pick must survive the turn either way (owner device check 2026-11-25).
    LaunchedEffect(pageAtRest) {
        if (pageAtRest || !expanded) return@LaunchedEffect
        val keepPick = shareRetained.pickInProgress
        if (viewModel.expandedBeforeTwoColumns || keepPick) {
            viewModel.expandedBeforeTwoColumns = false
            if (keepPick) viewModel.setDetailPage(NowPlayingDetailPage.Lyrics)
            viewModel.setStageMode(NowPlayingStageMode.Expanded)
        }
    }

    val closeNowPlaying = {
        dismissDragPx = 0f
        predictiveBackProgress = 0f
        collapseTap[0]?.cancel()
        stageBackScope.launch {
            stageBack.progress.snapTo(0f)
            stageBack.collapseArrow.snapTo(0f)
        }
        viewModel.setStageMode(NowPlayingStageMode.Compact)
        onExpandedChange(false)
    }

    // Layered back, one level at a time (断点交接 §3.4): the Expanded stage
    // collapses in place first (single column, and the two-column left page's
    // About / Notes — Immersive is a transient
    // cover-focus variant of Compact and never enters the chain); the Full
    // player (enlarged phone / two columns) steps back to its side panel; then
    // Now Playing closes. The three levels' `enabled` flags are mutually
    // exclusive, so a closed overlay — or a level that doesn't exist here —
    // never swallows the host's back.
    // Focus is a level of its own (owner 2026-11-03): lyrics opened from focus
    // step back to focus, and focus steps back to the resting player — in two
    // columns too, before the Full player steps back to its side panel.
    val backLive = expanded && !backYields
    val stageBackLevel = backLive && (
        stageMode == NowPlayingStageMode.Immersive ||
            (!pageAtRest || leftPage) && stageMode == NowPlayingStageMode.Expanded
        )
    val fullscreenBackLevel = backLive && !stageBackLevel &&
        (presentation == NowPlayingPresentation.Enlarged || dualPaneNowPlaying) &&
        frame.panelAvailable && panelPreferred
    val closeBackLevel = backLive && !stageBackLevel && !fullscreenBackLevel

    BackHandler(enabled = stageBackLevel) {
        collapseStage()
    }
    BackHandler(enabled = fullscreenBackLevel) {
        viewModel.setMediumFullscreen(false)
    }
    BackHandler(enabled = closeBackLevel, onBack = closeNowPlaying)

    // Predictive-back drive for stage collapse (Expanded → Compact). Uniform
    // SCALE-DOWN preview, NOT a layout scrub: the finger peeks the WHOLE expanded
    // stage toward ~90% (the platform's min back-scale) while the layout stays
    // fully expanded (detail = 1, held there by the gesture-gated reconcile).
    // COMMIT runs the real detail 1→0 reshape and the scale springs back to 1;
    // CANCEL just springs the scale back, detail stays 1.
    PredictiveBackHandler(enabled = stageBackLevel) { progress ->
        // YOI-47 (51): Focus drawn by the ink stage scrubs its own exit with the finger instead of the stage
        // peek — the stage (and the app's pose, on its clock) runs the exit's curve backwards; let go, Focus
        // leaves from there (the scrub holds until the exit request reaches the stage); cancelled, it settles
        // back in. Older systems: a plain back (no progress comes, the exit runs as before).
        if (stageMode == NowPlayingStageMode.Immersive && focusInkHost.drivesFocus) {
            var committed = false
            try {
                progress.collect { event ->
                    val amount = YoinMotion.backGestureEasing.transform(event.progress)
                    focusInkHost.backScrub = amount
                    focusBack.snapTo(amount)
                }
                committed = true
                focusInkHost.backCommitted = true
                viewModel.stepBackStage()
            } finally {
                // The same spring returns the frame, corners and artwork together on cancel.
                // On commit the stage keeps the last preview until it sees the new mode.
                stageBackScope.launch {
                    focusBack.animateTo(0f, stageBackSpec) {
                        if (!committed) focusInkHost.backScrub = value.coerceIn(0f, 1f)
                    }
                    if (!committed) focusInkHost.backScrub = Float.NaN
                }
            }
            return@PredictiveBackHandler
        }
        stageProgress.beginGesture()
        try {
            var startY = Float.NaN
            progress.collect { event ->
                // Peek the whole stage; detail is NOT scrubbed (stays 1). The
                // pose follows the finger directly (snap), AOSP-style.
                if (startY.isNaN()) startY = event.touchY
                stageBack.swipeEdge = event.swipeEdge
                stageBack.touchYDelta = event.touchY - startY
                val eased = YoinMotion.backGestureEasing.transform(event.progress)
                stageBack.progress.snapTo(eased)
                // YOI-62: the top bar's arrow turns with the finger (a fifth of its turn at most).
                stageBack.collapseArrow.snapTo(eased)
            }
            // COMMIT: run the real reshape (detail 1→0) via the reconcile; the
            // scale springs back to 1 (below) as the stage un-scales into Compact.
            // No progress came (3-button / a11y back): the tap's path, preview turn then collapse.
            if (startY.isNaN()) collapseStage() else viewModel.stepBackStage()
        } catch (e: CancellationException) {
            throw e
        } finally {
            stageProgress.endGesture()
            releaseStageBack()
        }
    }

    // Full → panel (enlarged phone or two columns): the same uniform scale
    // preview of the complete stage; the container's width change runs only
    // on commit, on its own spring.
    PredictiveBackHandler(enabled = fullscreenBackLevel) { progress ->
        try {
            var startY = Float.NaN
            progress.collect { event ->
                if (startY.isNaN()) startY = event.touchY
                stageBack.swipeEdge = event.swipeEdge
                stageBack.touchYDelta = event.touchY - startY
                stageBack.progress.snapTo(YoinMotion.backGestureEasing.transform(event.progress))
            }
            viewModel.setMediumFullscreen(false)
        } catch (e: CancellationException) {
            throw e
        } finally {
            releaseStageBack()
        }
    }

    // Predictive-back drive for the dismissal: slides down (right, for the
    // side panel) on the same channel as the drag-to-dismiss.
    PredictiveBackHandler(enabled = closeBackLevel) { progress ->
        try {
            progress.collectLatest { event ->
                predictiveBackProgress = event.progress
            }
            // Commit: the exit continues from the previewed pose — the panel
            // (and the content following it) never jumps back first. The pose
            // resets once the player is gone (the content's DisposableEffect).
            onExpandedChange(false)
        } catch (e: CancellationException) {
            predictiveBackProgress = 0f
            throw e
        }
    }

    // The panel's horizontal travel — back preview + drag — handed to the
    // content beside it as a READER, installed once per presentation: it is
    // called only in that content's layout pass, so a drag or back frame
    // re-lays the column without recomposing this host or the shell, and the
    // two edges move in the same frame (no bare window background between
    // them). Zero whenever the panel is not the presentation.
    val panelTravelReader: () -> Float = remember(panelMode) {
        if (panelMode) {
            { overlayOffsetPx * PanelBackTravelFraction + dismissDragPx }
        } else {
            { 0f }
        }
    }
    DisposableEffect(panelMotion, panelTravelReader) {
        panelMotion?.travelReader = panelTravelReader
        onDispose { panelMotion?.travelReader = { 0f } }
    }

    // ── Background scrim ─────────────────────────────────────────────────
    // None beside the side panel: the host content stays usable next to it.
    val scrimAlpha by animateFloatAsState(
        targetValue = if (expanded && !panelMode) 0.5f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "scrimAlpha",
    )
    if (scrimAlpha > 0f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1f - inkDeparture.value }
                .background(Color.Black.copy(alpha = scrimAlpha)),
        )
    }

    // Panel (0) ⇄ Full (1) — enlarged phone or two columns: one container,
    // one spatial spring.
    val fullFraction by animateFloatAsState(
        targetValue = if (panelMode && !focusFromPanel) 0f else 1f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "nowPlayingPanelFull",
    )
    // Panel ⇄ two columns: the body swaps at the container spring's
    // midpoint, so the two-column player is never laid out at panel width
    // (a sliver of a cover column) and the phone column never stretches to
    // the window. Panel ⇄ enlarged phone keeps one body throughout.
    val containerPastMidpoint by remember { derivedStateOf { fullFraction > 0.5f } }
    // Full → panel: the enlarged phone shrinks WITH the container and
    // hands over to the panel body at rest (its spec already lerps with
    // fullFraction); swapping at the start popped the cover 520 → 312dp.
    val containerLeavingFull by remember { derivedStateOf { fullFraction > 0f } }
    val bodyPresentation = when {
        frame.fullPresentation == NowPlayingPresentation.DualPane && panelFamily && (panelMode || dualPaneNowPlaying) ->
            if (containerPastMidpoint) NowPlayingPresentation.DualPane else NowPlayingPresentation.Panel
        frame.fullPresentation == NowPlayingPresentation.Enlarged && panelMode && containerLeavingFull ->
            NowPlayingPresentation.Enlarged
        else -> presentation
    }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val panelTravelPx = with(LocalDensity.current) { frame.panelWidth.roundToPx() }

    // ── Now Playing overlay ──────────────────────────────────────────────
    val playerTravel = remember { PlayerTravel() }
    // The enlarged phone / two columns are dragged DOWN to close: a release
    // carries on down, like the phone's, instead of turning to leave by the
    // end edge from a pose half off the bottom. Read as a flag, so a drag
    // doesn't recompose the host per frame.
    val draggedDown by remember { derivedStateOf { dismissDragPx > 0f } }
    OverlayPlayerVisibility(
        expanded = expanded,
        alreadyOffscreen = !expanded && inkDeparture.value >= 1f,
        fromEnd = panelFamily && (panelMode || !draggedDown),
        // The panel travels exactly its own width (the content beside it moves
        // that far on the same spring); the full-window states the window.
        endTravel = { full -> if (panelMode) panelTravelPx else full },
        modifier = Modifier
            .fillMaxSize()
            .onPlaced { playerTravel.host = it },
    ) {
        val npAvScope = this
        // The cover's end of the pill morph. At rest it follows the shown
        // presentation, so a cover toggled into a full state already carries
        // its shared element (idle at rest) when a close starts — enabling it
        // only in the close's first frame left the shared bounds nothing to
        // animate from, and the cover jumped into the pill. While the player
        // enters or leaves it takes the bar's latch, so a presentation change
        // mid-transition drops the morph on both ends together.
        val coverMorph = if (npAvScope.transition.currentState != npAvScope.transition.targetState) {
            pillMorph
        } else {
            presentation.pillMorph
        }
        // YOI-65: Focus asked for while the player is still rising starts once it has settled
        // (FocusEntryGate) — never over a cover still flying in from the pill.
        var focusAfterRise by remember { mutableStateOf(false) }
        val onStageModeChange: (NowPlayingStageMode) -> Unit = remember(viewModel, npAvScope) {
            { mode ->
                val t = npAvScope.transition
                if (mode == NowPlayingStageMode.Immersive) {
                    when (focusEntryDecision(t.currentState, t.targetState)) {
                        FocusEntryDecision.Now -> {
                            focusAfterRise = false
                            viewModel.setStageMode(mode)
                        }
                        FocusEntryDecision.AfterRise -> focusAfterRise = true
                        FocusEntryDecision.Drop -> focusAfterRise = false
                    }
                } else {
                    focusAfterRise = false
                    viewModel.setStageMode(mode)
                }
            }
        }
        LaunchedEffect(focusAfterRise) {
            if (!focusAfterRise) return@LaunchedEffect
            val t = npAvScope.transition
            snapshotFlow { t.currentState == t.targetState }.first { it }
            focusAfterRise = false
            if (t.targetState == EnterExitState.Visible) viewModel.setStageMode(NowPlayingStageMode.Immersive)
        }
        // The player is gone (its exit finished): clear the dismiss pose and
        // the Full flag, so the next open starts as it should from frame one.
        DisposableEffect(Unit) {
            onDispose {
                dismissDragPx = 0f
                predictiveBackProgress = 0f
                if (!expandedNow) {
                    viewModel.resetFullscreenForOpen()
                    viewModel.resetFocusForOpen()
                }
            }
        }
        // The 4Hz playhead is collected HERE (not in the host body) and
        // handed to the screen as reader lambdas, so only the leaves that
        // invoke them (progress bar, lyrics) recompose per tick.
        // Tagged with its song: at a song change the playhead moves on a few
        // dispatches before uiState does, and the screen must keep reading the
        // song it is still drawing (see SongScopedPosition).
        val nowPlayingPlayhead = viewModel.playhead.collectAsState()
        val renderedSongId = rememberUpdatedState(
            (nowPlayingUiState as? NowPlayingUiState.Playing)?.songId,
        )
        val songScopedPosition = remember { SongScopedPosition() }
        val nowPlayingBufferedMs = viewModel.bufferedMs.collectAsState()
        val nowPlayingIsPlaying by viewModel.isPlayingLive.collectAsState()
        // Keep screen on (the cover menu's player setting): only while Now
        // Playing is open and music plays.
        val keepScreenOn = rememberNowPlayingKeepScreenOn()
        KeepScreenOnWhile(active = expanded && keepScreenOn && nowPlayingIsPlaying)
        // The raw FFT stream updates 10–30Hz; NowPlayingScreen only needs
        // "is a spectrum present", so subscribe to that distinct Boolean
        // and keep the frames out of composition entirely.
        val hasAudioSpectrum by remember(container) {
            container.audioVisualizerManager.visualizerData
                .map { it.fft.isNotEmpty() }
                .distinctUntilChanged()
        }.collectAsState(
            // Read inside remember so the StateFlow is not touched from
            // composition; this only seeds the first frame.
            initial = remember(container) {
                container.audioVisualizerManager.visualizerData.value.fft.isNotEmpty()
            },
        )
        // ONE dismiss controller: drag and predictive back both feed
        // dismissFraction. Down on the phone / enlarged phone, rightward on
        // the side panel ("swipe right to close", §3.4).
        val draggableState = rememberDraggableState { delta ->
            if (delta > 0f || dismissDragPx > 0f) {
                dismissDragPx = (dismissDragPx + delta).coerceAtLeast(0f)
            }
        }
        // Drag-to-dismiss is a single-column affordance. In Expanded/Immersive panes have their own
        // vertical scroll / IME interactions; letting draggable eat those deltas is what causes Lyrics
        // scroll to fight dismiss. The two-column player has no bar beneath and closes via explicit
        // affordances (its top bar + system back), so the drag is gated off there.
        val dismissDragEnabled = stageMode != NowPlayingStageMode.Expanded && !dualPaneNowPlaying && !focusFromPanel
        // Letting go of a pull-down, by the drag itself or by a scroll that handed it on (below).
        // YOI-65: in Focus the pull previews only the close's first fifth (FocusPullDown).
        val focusPull = stageMode == NowPlayingStageMode.Immersive && dismissDragEnabled && !panelMode
        val settleDismissDrag: suspend (Float) -> Unit = { velocity ->
            if (inkDeparture.isRunning) {
                // The committed flight owns the gesture until the player is off screen.
            } else if (dismissDragPx > 240f || velocity > 800f) {
                // The exit continues from the dragged pose.
                predictiveBackProgress = 0f
                if (focusPull) {
                    // Aim just beyond the bound so the spring stops at the edge instead of
                    // waiting for its invisible tail. Do not move or fade the cover separately.
                    val speed = (velocity / playerTravel.closeTravelPx.coerceAtLeast(1f)).coerceIn(0f, 5f)
                    inkDeparture.animateTo(1.08f, departureSpec, initialVelocity = speed)
                }
                if (expandedNow) onExpandedChange(false)
            } else {
                animate(
                    initialValue = dismissDragPx,
                    targetValue = 0f,
                    animationSpec = dragResetSpec,
                ) { value, _ ->
                    dismissDragPx = value
                }
            }
        }
        // Something that scrolls on the resting player (the collapsed About, unsynced lyrics) keeps its
        // own drags; once it reaches its top, the rest of a downward pull becomes the pull-down-to-close,
        // and an upward drag first takes a started pull back (owner 2026-11-27: the scrolling About must
        // not fight the sheet). Vertical only: the side panel closes sideways.
        // Not on a page that is always on screen (the two-column forms): its lists scroll, and a pull
        // past their top must not close the player.
        val pullDownEnabled by rememberUpdatedState(dismissDragEnabled && !panelMode && !pageAtRest)
        val currentSettleDismissDrag by rememberUpdatedState(settleDismissDrag)
        val pullDownToClose = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (!pullDownEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                    if (available.y >= 0f || dismissDragPx <= 0f) return Offset.Zero
                    val taken = maxOf(available.y, -dismissDragPx)
                    dismissDragPx += taken
                    return Offset(0f, taken)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (!pullDownEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                    if (available.y <= 0f) return Offset.Zero
                    dismissDragPx += available.y
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (dismissDragPx <= 0f) return Velocity.Zero
                    currentSettleDismissDrag(available.y)
                    return available
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned(playerTravel::update),
        ) {
            val density = LocalDensity.current
            val containerWidth = if (panelFamily) {
                frame.panelWidth + (maxWidth - frame.panelWidth) * fullFraction
            } else {
                maxWidth
            }
            val panelCorner = if (panelFamily) NowPlayingPanelCornerRadius * (1f - fullFraction) else 0.dp
            val panelShape = RoundedCornerShape(topStart = panelCorner, bottomStart = panelCorner)
            val panelShadowPx = with(density) { PanelShadowElevation.toPx() }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(containerWidth)
                    .fillMaxHeight()
                    // Panel: back / drag carry the WHOLE container right —
                    // corners, clip and shadow with it — so the content beside
                    // it meets a real panel edge.
                    .offset {
                        if (panelMode) {
                            IntOffset(
                                x = (overlayOffsetPx * PanelBackTravelFraction + dismissDragPx).roundToInt(),
                                y = 0,
                            )
                        } else {
                            IntOffset.Zero
                        }
                    }
                    .graphicsLayer {
                        if (panelFamily) {
                            shape = panelShape
                            clip = true
                            shadowElevation = panelShadowPx * (1f - fullFraction)
                        }
                    }
                    .draggable(
                        state = draggableState,
                        orientation = if (panelMode) Orientation.Horizontal else Orientation.Vertical,
                        enabled = dismissDragEnabled,
                        // RTL mirrors the panel's end edge (vertical drags never reverse).
                        reverseDirection = panelMode && isRtl,
                        onDragStopped = { velocity -> settleDismissDrag(velocity) },
                    )
                    .nestedScroll(pullDownToClose),
            ) {
                // Capture the identity rendered with the bar. Playback can advance
                // before this composition catches up; a late release still owns
                // the displayed song, never whichever song is current by then.
                val ratingSongId = (nowPlayingUiState as? NowPlayingUiState.Playing)?.songId
                val singProvider = ratingSongId?.let { com.gpo.yoin.data.model.MediaId.parseOrNull(it)?.provider }
                val singSupported = container.singController.isSupported(singProvider) && (
                    singAvailability is com.gpo.yoin.player.sing.SingAvailability.Available ||
                        singMode !is com.gpo.yoin.player.sing.SingMode.Off
                    )
                val singUi = remember(singMode, singVocalLevel, singSupported, singFailureTick, pageAtRest) {
                    NowPlayingSingUi(
                        mode = singMode,
                        vocalLevel = singVocalLevel,
                        isSupported = singSupported,
                        failureTick = singFailureTick,
                        onEnter = { expandToLyrics ->
                            if (container.singController.enter() && expandToLyrics) {
                                viewModel.setDetailPage(NowPlayingDetailPage.Lyrics)
                                if (!pageAtRest) {
                                    viewModel.setStageMode(NowPlayingStageMode.Expanded)
                                }
                            }
                        },
                        onExit = { container.singController.exit() },
                        onSetVocalLevel = { pos -> container.singController.setVocalLevel(pos) },
                    )
                }
                CompositionLocalProvider(
                    LocalNowPlayingCoverMenu provides coverMenuHost,
                    LocalAboutEntryActions provides aboutActions,
                    LocalShareSheetHost provides shareHost,
                    LocalShareRetained provides shareRetained,
                    LocalShareSources provides shareSources,
                    LocalNowPlayingSing provides singUi,
                    // An Inbox entry's own audio (Inbox phase 2): 收进资料库 and the locked rating's hint.
                    LocalNowPlayingTemporary provides remember(viewModel) {
                        NowPlayingTemporaryActions(onKeep = viewModel::openKeep, onLockedHint = viewModel::showLockedHint)
                    },
                    LocalFocusInkHost provides focusInkHost,
                    LocalNowPlayingQueueSheet provides
                        NowPlayingQueueSheetHost(queueSheetOpen, viewModel::setQueueSheetOpen),
                ) {
                    NowPlayingScreen(
                        // Playing.isPlaying is overridden with the EAGER projection:
                        // uiState's combine can serve a stale cached snapshot after a
                        // cold resubscribe (see isPlayingLive) and the wave bar must
                        // never disagree with the ticking playhead.
                        uiState = when (val s = nowPlayingUiState) {
                            is NowPlayingUiState.Playing ->
                                if (s.isPlaying == nowPlayingIsPlaying) s
                                else s.copy(isPlaying = nowPlayingIsPlaying)
                            else -> s
                        },
                        // Mirrors the dismissFraction pattern below: reader lambdas
                        // over collected State, invoked only at the consuming leaves.
                        positionMs = {
                            songScopedPosition.resolve(nowPlayingPlayhead.value, renderedSongId.value)
                        },
                        bufferedMs = { nowPlayingBufferedMs.value },
                        hasAudioSpectrum = hasAudioSpectrum,
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onOpenSpotify = viewModel::openSpotify,
                        onSkipNext = viewModel::skipNext,
                        onSkipPrevious = viewModel::skipPrevious,
                        onSeek = viewModel::seekTo,
                        onSeekToMs = viewModel::seekToMs,
                        lyricsSearchState = lyricsSearchState,
                        onOpenLyricsSearch = viewModel::openLyricsSearch,
                        onLyricsSearchQueryChange = viewModel::updateLyricsSearchQuery,
                        onSearchLyrics = viewModel::searchLyrics,
                        onApplyLyricsSearchResult = viewModel::applyLyricsSearchResult,
                        onDismissLyricsSearch = viewModel::dismissLyricsSearch,
                        onTranslateLyrics = viewModel::translateLyrics,
                        onApplyLyrics = viewModel::applyLyrics,
                        onLyricsMessage = viewModel::showMessage,
                        onRatingChange = { rating -> ratingSongId?.let { viewModel.setRating(it, rating) } },
                        onRatingClear = { was -> ratingSongId?.let { viewModel.clearRating(it, was) } },
                        onToggleFavorite = viewModel::toggleFavorite,
                        onAddCurrentToLibrary = viewModel::addCurrentToLibrary,
                        onAddCurrentToPlaylist = viewModel::requestAddCurrentToPlaylist,
                        onSkipToQueueItem = viewModel::skipToQueueItem,
                        queueEditor = remember(viewModel) {
                            QueueEditActions(
                                onMove = viewModel::moveQueueItem,
                                onRemove = viewModel::removeQueueItem,
                                onClearQueued = viewModel::clearUserQueue,
                            )
                        },
                        onSetPlayMode = viewModel::setPlayMode,
                        onAlbumClick = onAlbumClick,
                        onArtistClick = onArtistClick,
                        onPlaylistClick = onPlaylistClick,
                        onBlendClick = onBlendClick,
                        onDismiss = closeNowPlaying,
                        // Slide the entire ink scene out. The ordinary card must never appear
                        // between the last dragged frame and the mini player.
                        dismissFraction = if (focusPull) {
                            { 0f }
                        } else {
                            {
                                val dragProgress = (dismissDragPx / 240f).coerceIn(0f, 1f)
                                maxOf(dragProgress, predictiveBackProgress).coerceIn(0f, 1f)
                            }
                        },
                        aboutUiState = aboutUiState,
                        onRetryFetchSongInfo = viewModel::retryFetchSongInfo,
                        askState = askState,
                        onAboutOpened = viewModel::onAboutOpened,
                        onAskQuestion = viewModel::askQuestion,
                        onAskBarFocused = viewModel::onAskBarFocused,
                        onAskBarCollapseRequested = viewModel::onAskBarCollapseRequested,
                        onDismissAskError = viewModel::dismissAskError,
                        stageMode = stageMode,
                        stageProgress = stageProgress,
                        detailPage = detailPage,
                        onStageModeChange = onStageModeChange,
                        onStageBack = collapseStage,
                        onDetailPageChange = viewModel::setDetailPage,
                        notesState = notesState,
                        noteDraft = viewModel.noteDraft,
                        onSaveNote = viewModel::saveCurrentNote,
                        onDeleteNote = viewModel::deleteNote,
                        onToggleNoteChecklist = viewModel::toggleNoteChecklist,
                        devicesState = devicesState,
                        onRefreshDevices = viewModel::refreshDevices,
                        onSelectDevice = viewModel::selectDevice,
                        // The pill → cover morph wherever the player covers the bar
                        // (PillMorph); the side panel opens beside it and drops it.
                        sharedTransitionScope = sharedTransitionScope.takeIf {
                            // Detach before the gesture starts so the shared overlay cannot
                            // lift the invisible square cover out of the moving ink scene.
                            !focusPull && coverMorph != PillMorph.None
                        },
                        animatedVisibilityScope = npAvScope,
                        // Collapse PREVIEW recedes the CONTENT (inside NowPlayingScreen,
                        // over the full-screen aurora) — NOT the whole overlay, which
                        // would reveal the host behind and read as the app shrinking.
                        backPreview = stageBack,
                        skipDirection = skipDirection,
                        presentation = bodyPresentation,
                        // Built only where it is used (the enlarged phone): on Wide
                        // a per-frame spec would recompose the player all spring long.
                        enlarged = if (bodyPresentation != NowPlayingPresentation.Enlarged) null else nowPlayingEnlargedSpec(frame.windowWidth).let { spec ->
                            // The controls step up once the container is mostly full
                            // screen; the rating column is 56dp either way.
                            spec.copy(controlSize = if (fullFraction > 0.5f) spec.controlSize else 56.dp)
                        },
                        topBarAction = if (panelFamily) {
                            {
                                PanelToggleButton(
                                    fullscreen = !panelMode,
                                    onClick = { viewModel.togglePanel(toPanel = !panelMode) },
                                )
                            }
                        } else {
                            null
                        },
                        onClaimLyricIdleHint = { viewModel.claimLyricIdleHint() },
                        modifier = Modifier
                            .fillMaxSize()
                            .offset {
                                // Phone / enlarged: back / drag carry the player
                                // down; the panel's travel is on its container.
                                if (panelMode) {
                                    IntOffset.Zero
                                } else {
                                    IntOffset(
                                        x = 0,
                                        y = (
                                            overlayOffsetPx + if (focusPull) {
                                                focusPullTravel(dismissDragPx, playerTravel.closeTravelPx)
                                            } else {
                                                dismissDragPx
                                            }
                                            ).roundToInt(),
                                    )
                                }
                            }
                            // While the full-window player moves — rising, leaving,
                            // dragged or back-previewed down — it is the screen
                            // sliding, so it carries the screen's corners
                            // (ScreenCorners). At rest it clips nothing: its corners
                            // are the glass's own there, and a screenshot is a full
                            // rectangle (owner, 2026-11-25). The corners follow
                            // where the player IS — its laid-out travel plus the
                            // drag / back offset — not the enter/exit transition,
                            // which runs on well after the slide has landed. They
                            // grow with that travel ([playerCornerRadiusPx]): a
                            // drag's first pixels, a cancelled drag's spring home
                            // and the last of a landing never jump between square
                            // and the full radius (owner: 往下拉的时候不要漏破绽).
                            // The enlarged phone / two columns drag inside their
                            // square full-window container, so they take the same
                            // corners; the side panel shapes its container (above).
                            .graphicsLayer {
                                if (panelMode) return@graphicsLayer
                                // The panel family's own entrance / exit slides the
                                // container sideways; Full is square there (its
                                // container corner is 0), so it rounds with it too.
                                val travel = playerTravel.px + abs(overlayOffsetPx + dismissDragPx)
                                val peek = focusBack.value.coerceIn(0f, 1f)
                                translationY = inkDeparture.value * (size.height - focusPullTravel(dismissDragPx, size.height))
                                scaleX = 1f - 0.045f * peek
                                scaleY = scaleX
                                val radiusPx = playerCornerRadiusPx(
                                    travelPx = maxOf(travel, PlayerCornerRamp.toPx() * peek * 2f),
                                    rampPx = PlayerCornerRamp.toPx(),
                                    fullRadiusPx = ScreenCorners.radius.toPx(),
                                )
                                if (radiusPx > 0f) {
                                    shape = RoundedCornerShape(radiusPx)
                                }
                                clip = radiusPx > 0f
                            },
                    )
                    ShareSheetRequestHost(
                        host = shareHost,
                        sources = shareSources,
                        onMessage = viewModel::postMessage,
                        container = container,
                    )
                }
            }
        }
    }
}

/**
 * The panel's corner button: full screen (the enlarged phone on Medium, the
 * two columns on Wide), or back to the side panel.
 */
@Composable
internal fun PanelToggleButton(
    fullscreen: Boolean,
    onClick: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    FilledTonalIconButton(
        onClick = {
            haptics.performClick()
            onClick()
        },
        modifier = Modifier.size(44.dp).handPointer(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Icon(
            imageVector = if (fullscreen) YoinSymbols.CloseFullscreen else YoinSymbols.OpenInFull,
            contentDescription = if (fullscreen) {
                stringResource(R.string.np_cd_back_to_panel)
            } else {
                stringResource(R.string.np_cd_full_screen)
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

private val PanelShadowElevation = 16.dp

/** How far the player travels while its corners grow from square to the screen's. */
private val PlayerCornerRamp = 28.dp

/**
 * The full-window player's corner radius for [travelPx] of travel from its
 * rest: square at rest, the screen's [fullRadiusPx] from [rampPx] on, eased
 * in between so it starts and lands without a step. Under half a pixel it is
 * 0 — the player is unclipped, and a screenshot of it a full rectangle.
 */
internal fun playerCornerRadiusPx(travelPx: Float, rampPx: Float, fullRadiusPx: Float): Float {
    if (travelPx <= 0f || fullRadiusPx <= 0f) return 0f
    val fraction = if (rampPx <= 0f) 1f else (travelPx / rampPx).coerceIn(0f, 1f)
    val radius = fullRadiusPx * FastOutSlowInEasing.transform(fraction)
    return if (radius < 0.5f) 0f else radius
}

/**
 * How far the player sits from where it rests, as laid out (px, the larger
 * axis): the entrance / exit slide of [OverlayPlayerVisibility], measured
 * against the host it rests in. A snapshot read for layer blocks.
 */
@Stable
private class PlayerTravel {
    /** The visibility's own box, which the slide does not move. */
    var host: LayoutCoordinates? = null

    var px: Float by mutableFloatStateOf(0f)
        private set

    /** YOI-65: how far the phone's close carries the player (the visibility box's height, px). */
    val closeTravelPx: Float get() = host?.takeIf { it.isAttached }?.size?.height?.toFloat() ?: 0f

    fun update(player: LayoutCoordinates) {
        val host = host?.takeIf { it.isAttached } ?: return
        if (!player.isAttached) return
        val at = host.localPositionOf(player, Offset.Zero)
        px = max(abs(at.x), abs(at.y))
    }
}

/** The panel's back preview travels about a third of the full-window player's chase. */
private const val PanelBackTravelFraction = 0.35f

/** How much of the window's height the close preview travels at full back progress (the 20% rule, YOI-65). */
internal const val NowPlayingBackPreviewFraction = 0.2f

/** The close preview's travel at most, whatever the window (the old flat chase). */
internal const val NowPlayingBackPreviewMaxPx = 1200f

/**
 * Where the closing player sits at back [progress] (0..1) in a window [windowHeightPx] tall: a capped preview
 * of the slide down — the release plays the rest.
 */
internal fun nowPlayingBackPreviewTravelPx(progress: Float, windowHeightPx: Float): Float =
    progress.coerceIn(0f, 1f) *
        minOf(NowPlayingBackPreviewMaxPx, windowHeightPx.coerceAtLeast(0f) * NowPlayingBackPreviewFraction)

/**
 * The Add-to-Playlist sheet + its snackbar, bound to a [NowPlayingViewModel].
 * Hoisted separately from the overlay because the sheet also serves non-NP
 * entry points (Library rows); every window that mounts
 * [NowPlayingOverlayHost] should mount this beside it, last in its root Box.
 * [showAppNotices]: the window's app notices (AppNotices) ride this snackbar
 * too — for a window whose only snackbar this is (the album and artist pages).
 */
@Composable
fun BoxScope.NowPlayingAccessories(
    viewModel: NowPlayingViewModel,
    container: AppContainer,
    showAppNotices: Boolean = false,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    if (showAppNotices) ShowAppNotices(container.appNotices, snackbarHostState)

    LaunchedEffect(viewModel, context) {
        viewModel.addToPlaylistMessages.collect { message ->
            val text = message.asString(context)
            val pending = context.getString(R.string.np_msg_apple_pending)
            val result = snackbarHostState.showSnackbar(
                message = text,
                actionLabel = if (text == pending) context.getString(R.string.np_msg_check) else null,
                duration = if (text == pending) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.addCurrentToLibrary()
            }
        }
    }

    val regeneratedText by rememberUpdatedState(stringResource(R.string.np_about_regenerated))
    val undoText by rememberUpdatedState(stringResource(R.string.np_about_undo))
    LaunchedEffect(viewModel) {
        viewModel.aboutRegenerated.collect { done ->
            val result = snackbarHostState.showYoinSnackbar(
                message = regeneratedText,
                actionLabel = undoText,
                icon = YoinSymbols.Sparkle,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoAboutRegenerate(done)
            }
        }
    }

    // The rating dragged onto the clear button: back to not rated, with Undo (as the scrapbook's clear).
    val ratingClearedText by rememberUpdatedState(stringResource(R.string.np_rating_cleared))
    LaunchedEffect(viewModel) {
        viewModel.ratingCleared.collect { done ->
            val result = snackbarHostState.showYoinSnackbar(
                message = ratingClearedText,
                actionLabel = undoText,
                icon = YoinSymbols.Delete,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoRatingClear(done)
            }
        }
    }

    LaunchedEffect(viewModel, context) {
        viewModel.lyricsTranslationSwitchOffers.collect { offer ->
            val result = snackbarHostState.showSnackbar(
                message = translationOfferMessage(context, offer.providerName),
                actionLabel = context.getString(R.string.np_msg_switch),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.applyLyricsTranslationSwitchOffer()
            }
        }
    }

    // Add to playlist's Done: one line with Undo, then any playlist that couldn't be written, by name.
    val undoLabel by rememberUpdatedState(stringResource(R.string.np_msg_playlist_undo))
    LaunchedEffect(viewModel, context) {
        viewModel.playlistNotices.collect { notice ->
            val result = snackbarHostState.showYoinSnackbar(
                message = notice.text.asString(context),
                actionLabel = notice.undo?.let { undoLabel },
                icon = YoinSymbols.Playlist,
                duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) notice.undo?.invoke()
        }
    }

    val keepSheet by viewModel.keepSheet.collectAsState()
    keepSheet?.let { keep ->
        TemporaryKeepSheet(keep = keep, onKeep = viewModel::keep, onDismiss = viewModel::closeKeep)
    }

    val addToBlendTarget by container.blendQuickAdd.pendingTarget.collectAsState()
    addToBlendTarget?.let { target ->
        AddToBlendSheet(
            target = target,
            container = container,
            onMessage = viewModel::postMessage,
            onDismiss = container.blendQuickAdd::dismiss,
        )
    }

    val picker by viewModel.playlistPicker.collectAsState()
    picker?.let { state ->
        PlaylistPickerSheet(
            state = state,
            actions = remember(viewModel) {
                PlaylistPickerActions(
                    onToggle = viewModel::togglePickerPlaylist,
                    onToggleLiked = viewModel::togglePickerLiked,
                    onNewPlaylist = viewModel::stagePickerNewPlaylist,
                    onUnstageNew = viewModel::unstagePickerNewPlaylist,
                    onQuery = viewModel::setPickerQuery,
                    onSort = viewModel::setPickerSort,
                    onDismiss = viewModel::commitPlaylistPicker,
                )
            },
        )
    }

    YoinSnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            // Clear of the window's bar (its reserve), never over it.
            .padding(bottom = LocalShellChromeInsets.current.calculateBottomPadding(), start = 12.dp, end = 12.dp),
    )
}

@Composable
internal fun List<YoinDevice>.localizedForSheet(): List<YoinDevice> {
    val switchBack = stringResource(R.string.np_device_switch_back_cast)
    val connected = stringResource(R.string.np_device_connected_cast)
    val usePill = stringResource(R.string.np_device_use_cast_pill)
    // Two lines, not one joined by a dot: what it is, then what it may need.
    val remembered = stringResource(R.string.np_device_spotify_remembered) + "\n" +
        stringResource(R.string.np_device_spotify_remembered_detail)
    val spotifyOnly = stringResource(R.string.np_device_spotify_only)
    return map { device ->
        if (
            device is YoinDevice.SpotifyConnect && device.spotifyOnly &&
            (device.statusText == null || device.statusText == NpDeviceStatusRemembered)
        ) {
            return@map device.copy(statusText = spotifyOnly)
        }
        val status = when (device.statusText) {
            NpDeviceStatusSwitchBack -> switchBack
            NpDeviceStatusConnected -> connected
            NpDeviceStatusUsePill -> usePill
            NpDeviceStatusRemembered -> remembered
            else -> return@map device
        }
        when (device) {
            is YoinDevice.LocalPlayback -> device.copy(statusText = status)
            is YoinDevice.Chromecast -> device.copy(statusText = status)
            is YoinDevice.Dlna -> device.copy(statusText = status)
            is YoinDevice.SpotifyConnect -> device.copy(statusText = status)
        }
    }
}

private fun translationOfferMessage(context: Context, providerName: String): String {
    val resources = context.resources
    return when (providerName) {
        "qq" -> resources.getString(R.string.np_msg_translation_qq)
        "netease" -> resources.getString(R.string.np_msg_translation_netease)
        "huawei" -> resources.getString(R.string.np_msg_translation_huawei)
        "lrclib" -> resources.getString(R.string.np_msg_translation_lrclib)
        else -> resources.getString(
            R.string.np_msg_translation_available,
            providerName.toLyricsProviderLabel(resources),
        )
    }
}

/**
 * The share sheet asked for from About (a long-pressed row) or a note (its edit card): the song on show,
 * opened on the asked tab; the lyrics tab shares the current line. Closes itself when the song has nothing
 * for that tab any more.
 */
@Composable
private fun ShareSheetRequestHost(
    host: ShareSheetHost,
    sources: ShareSources,
    onMessage: (String) -> Unit,
    container: AppContainer,
) {
    val request = host.request ?: return
    val resources = LocalContext.current.resources
    // Frozen on the host when first read: a rotation redraws the same image, not the playhead's new line.
    val content = remember(request) {
        host.frozen ?: sources.content(resources, aboutFocus = request.aboutFocus, noteId = request.noteId)
            .also { host.frozen = it }
    }
    if (content == null || !content.has(request.tab)) {
        LaunchedEffect(request) { host.close() }
        return
    }
    ShareSheet(
        content = content,
        initialTab = request.tab,
        onShared = host::close,
        onDismiss = host::close,
        onMessage = onMessage,
        ui = host.ui,
        onKept = {
            content.lyrics?.let { pick ->
                container.lyricHighlightProcessor.keepUserPick(
                    songId = content.song.songId,
                    lines = pick.lines.map { it.text },
                    startMs = pick.lines.firstOrNull()?.startMs,
                )
            }
        },
    )
}
