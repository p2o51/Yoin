package com.gpo.yoin.ui.memories

import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyDoodleColumn
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.detail.AlbumNeoDbSync
import com.gpo.yoin.ui.detail.NeoDbVoicesActivity
import com.gpo.yoin.ui.experience.EdgeAdvanceDirection
import com.gpo.yoin.ui.experience.MemoriesSessionState
import com.gpo.yoin.ui.experience.RevealState
import com.gpo.yoin.ui.experience.rememberEdgeAdvanceState
import com.gpo.yoin.ui.experience.rememberEdgeHintShiftPx
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.voteHighFrameRate
import com.gpo.yoin.ui.experience.withSteadyFrames
import com.gpo.yoin.ui.memories.award.MemoriesAwardLifecycle
import com.gpo.yoin.ui.memories.award.rememberMemoriesAwardLifecycle
import com.gpo.yoin.ui.memories.emblem.rememberGrooveReducedMotion
import com.gpo.yoin.ui.memories.showcase.MemoriesDeckWashLayer
import com.gpo.yoin.ui.memories.showcase.MemoriesDiaryHost
import com.gpo.yoin.ui.memories.showcase.MemoriesDiaryState
import com.gpo.yoin.ui.memories.showcase.MemoriesGestureRouter
import com.gpo.yoin.ui.memories.showcase.MemoriesShowcase
import com.gpo.yoin.ui.memories.showcase.MemoriesShowcaseFixtures
import com.gpo.yoin.ui.memories.showcase.MemoryTitleEditor
import com.gpo.yoin.ui.memories.showcase.memoriesGestures
import com.gpo.yoin.ui.memories.showcase.rememberMemoriesDiaryState
import com.gpo.yoin.ui.memories.showcase.rememberMemoriesGestureRouter
import com.gpo.yoin.ui.memories.showcase.rememberMemoryTitleEditor
import com.gpo.yoin.ui.navigation.back.MemoriesBackLevel
import com.gpo.yoin.ui.navigation.back.MemoriesPredictiveBack
import com.gpo.yoin.ui.navigation.back.memoriesDismissCorners
import com.gpo.yoin.ui.navigation.back.rememberMemoriesDismissRules
import com.gpo.yoin.ui.nowplaying.StageBackPreview
import com.gpo.yoin.ui.nowplaying.backPreviewTransform
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val MemoriesAdjacentDeckTrigger = 72.dp

/** How far the card gives under a pull past the deck's end, at the trigger: it follows, but holds back. */
private val MemoriesEdgePullTravel = 24.dp

/**
 * Letting go past the deck's last (or first) card also turns the deck when the pull is at least this far to
 * its trigger, or when the release flings on outward at [MemoriesAdjacentDeckFlingVelocity] (per second): an
 * ordinary swipe or flick past the end goes to the next group, not only a long drag (owner, 2026-10-05).
 */
private const val MemoriesAdjacentDeckReleaseFraction = 0.5f
private val MemoriesAdjacentDeckFlingVelocity = 600.dp

/** No award starts while its deck is still further than this from the page (in page widths). */
private const val AwardBlockedPastTurn = 0.05f

/**
 * Memories (ShellOverlayUp). The host translates this page by its reveal q; here live the page's two
 * controllers — q ([RevealState], the retreat to Home) and p ([MemoriesDiaryState], card ⇄ diary) — the one
 * gesture router that feeds them ([memoriesGestures]), the predictive back over both, and the state
 * switching (loading / empty / error / the deck). The deck itself is [MemoriesShowcase].
 */
@Composable
fun MemoriesScreen(
    viewModel: MemoriesViewModel,
    revealState: RevealState,
    onDismissed: () -> Unit,
    onPlayMemoryTrack: (MemoryEntry, Int) -> Unit,
    onOpenAlbum: (MemoryEntry) -> Unit,
    onNavigateToNeoDbSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    // The shell grants back while Memories owns it (ShellBackResolver). Off
    // by default so a test or harness host never intercepts back.
    backEnabled: Boolean = false,
    // Chrome the host keeps over this page's bottom edge (the shell bar while
    // the detail column is open): the deck's content stays clear of it.
    bottomInset: Dp = 0.dp,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberYoinHaptics()

    // ── The two controllers and the router that feeds them ──
    // q: one vertical drag on the whole page, judged in dp — from the top bar
    // 56dp / 450dp/s, from the card body 112dp / 600dp/s; a 350dp/s flick back
    // returns even past the threshold. System back scrubs the same q.
    // p: card ⇄ diary — the Diary button, the diary's pull past its top, the
    // bar as its handle, the bar cover / ⌄, and back at the diary level.
    val dismissRules = rememberMemoriesDismissRules()
    // the user's reduced motion only (MemoriesMotionPolicy): adaptive pressure never swaps the choreography
    val reducedMotion = rememberGrooveReducedMotion()
    val diaryState = rememberMemoriesDiaryState(reducedMotion = reducedMotion)
    // One award lifecycle per open: Memories unmounts when it closes.
    val awards = rememberMemoriesAwardLifecycle()
    val router = rememberMemoriesGestureRouter(revealState, diaryState, dismissRules)
    // a memory's title being edited: an in-page mode the router, the pager and back all hold for
    val titleEditor = rememberMemoryTitleEditor()
    SideEffect {
        router.awards = awards
        router.onDismissed = onDismissed
        router.onCommitted = haptics::performConfirm
        // CLOCK_TICK as a drag crosses its commit line (56 / 112dp, p .5), and back
        router.onThresholdCrossed = { haptics.performTick() }
        router.titleEditing = { titleEditor.isEditing }
    }
    // Derived: each flips twice per motion, never per frame (invariant 10).
    val dismissMoving by remember(revealState) {
        derivedStateOf { revealState.fraction > 0.001f && revealState.fraction < 0.999f }
    }
    val diaryMoving by remember(diaryState) { derivedStateOf { abs(diaryState.fraction) > 0.001f } }
    val diaryLevel by remember(diaryState) { derivedStateOf { diaryState.isDiaryLevel } }

    // Back at the diary level previews the whole page in the AOSP pose (MemoriesPredictiveBack).
    val diaryBackPreview = remember { StageBackPreview() }
    MemoriesPredictiveBack(
        enabled = backEnabled,
        // a title being edited takes back first (cancel the edit); a spread has one level otherwise: its
        // diary is always open beside the exhibit, so back goes Home
        level = when {
            titleEditor.isEditing -> MemoriesBackLevel.TitleEdit
            diaryLevel && !router.isSpread -> MemoriesBackLevel.Diary
            else -> MemoriesBackLevel.Card
        },
        reveal = revealState,
        containerHeightPx = { router.heightPx },
        onDismiss = {
            awards.onDismissCommitted()
            onDismissed()
        },
        diary = diaryState,
        onCardBackStarted = router::onBackStarted,
        onCardBackFinished = router::onBackFinished,
        titleEditor = titleEditor,
        diaryPreview = diaryBackPreview,
    )

    // The diary's window on the ViewModel: the playhead (narrowed, distinct), drafts, NeoDB.
    val litNoteId = viewModel.litNoteId.collectAsStateWithLifecycle()
    val playingTrackId = viewModel.playingTrackId.collectAsStateWithLifecycle()
    val reviewDrafts = viewModel.reviewDrafts.collectAsStateWithLifecycle()
    val neoDbConfigured = viewModel.neoDbConfigured.collectAsStateWithLifecycle()
    val playMemoryTrack by rememberUpdatedState(onPlayMemoryTrack)
    val hostContext = LocalContext.current
    val diaryHost = remember(viewModel, hostContext) {
        object : MemoriesDiaryHost {
            override val litNoteId: String? get() = litNoteId.value
            override val playingTrackId: String? get() = playingTrackId.value

            override fun reviewDraft(memory: MemoryEntry): String? = reviewDrafts.value[memory.stableId]

            override fun saveReview(memory: MemoryEntry, text: String) = viewModel.saveReview(memory, text)

            override val titlesEditable: Boolean get() = true

            override fun saveMemoryTitle(memory: MemoryEntry, title: String) = viewModel.saveMemoryTitle(memory, title)

            override fun restoreMemoryTitle(memory: MemoryEntry) = viewModel.restoreMemoryTitle(memory)

            override fun playTrack(memory: MemoryEntry, track: MemoryTrack) {
                track.playbackIndex?.let { index -> playMemoryTrack(memory, index) }
            }

            override fun playNote(memory: MemoryEntry, track: MemoryTrack, note: MemoryWriting) {
                val trackId = track.trackId ?: return
                val at = note.positionMs ?: 0L
                // already playing this song: seek there; otherwise start it, then seek once it is current
                if (playingTrackId.value != trackId) {
                    val index = track.playbackIndex ?: return
                    playMemoryTrack(memory, index)
                }
                viewModel.requestSeek(trackId, at)
            }

            override val neoDbConfigured: Boolean get() = neoDbConfigured.value

            override fun neoDbSync(memory: MemoryEntry): Flow<AlbumNeoDbSync> = viewModel.neoDbSync(memory)

            override fun pushNeoDb(memory: MemoryEntry) = viewModel.pushToNeoDb(memory)

            override val neoDbVoicesAvailable: Boolean get() = true

            override fun openNeoDbVoices(memory: MemoryEntry) {
                hostContext.startActivity(
                    NeoDbVoicesActivity.intent(
                        hostContext,
                        albumName = memory.title,
                        // Album memories put the artist here, or the "Album" stand-in when there is none.
                        artistName = memory.supportingText.takeUnless { it == MemoryAlbumFallback },
                        coverArtUrl = memory.coverArtUrl,
                    ),
                )
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.ensureLoaded()
    }
    // NeoDB is signed in and out in Settings (another Activity): read it again whenever the shell comes back.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshNeoDbState()
        onPauseOrDispose { }
    }

    // One-shot NeoDB 同步事件 → snackbar。未登录事件带一个 "Sign in" action，
    // 点击后通过 [onNavigateToNeoDbSettings] 退出 Memory 层、跳 Settings。
    // Sync is automatic (a saved review goes on its own); the diary's last line
    // shows where it stands and retries. A diary review that didn't save reports
    // here too (its draft is kept).
    val context = LocalContext.current
    LaunchedEffect(viewModel, context) {
        viewModel.events.collect { event ->
            when (event) {
                MemoriesOneShotEvent.NeoDBNotConfigured -> {
                    val result = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.mem_snackbar_neodb_signin),
                        actionLabel = context.getString(R.string.mem_snackbar_neodb_signin_action),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        onNavigateToNeoDbSettings()
                    }
                }

                is MemoriesOneShotEvent.NeoDBSyncResult -> {
                    snackbarHostState.showSnackbar(
                        message = event.message.asString(context),
                        duration = SnackbarDuration.Short,
                    )
                }

                is MemoriesOneShotEvent.ReviewSaveFailed -> {
                    snackbarHostState.showSnackbar(
                        message = event.message.asString(context),
                        duration = SnackbarDuration.Long,
                    )
                }

                is MemoriesOneShotEvent.TitleSaveFailed -> {
                    snackbarHostState.showSnackbar(
                        message = event.message.asString(context),
                        duration = SnackbarDuration.Short,
                    )
                }
            }
        }
    }

    // No ReportMotionPressure: a load here is one small indicator, not pressure, and the report flips the
    // app-wide LocalMotionProfile (a whole-tree recomposition) in the middle of the open.

    ProvideYoinMotionRole(role = YoinMotionRole.Expressive) {
        ExpressivePageBackground(
            modifier = modifier
                // reduced motion: the host fades the page in place, so no retreating corners either
                .then(
                    if (reducedMotion) {
                        Modifier
                    } else {
                        Modifier.memoriesDismissCorners(revealState) { router.cornerThresholdPx }
                    },
                )
                .voteHighFrameRate(dismissMoving || diaryMoving)
                .onPlaced(router::onRootPlaced)
                // The page's one gesture input. Being a pointer node on the
                // root also makes Memories the hit target, so a tap on blank
                // page (the bar band) never falls through to Home's settings
                // gear underneath; taps are never consumed. It rides the
                // host's translation, so the strip of Home a half-open reveal
                // uncovers stays tappable.
                .memoriesGestures(router),
        ) {
            AnimatedContent(
                targetState = uiState,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                // Keyed on the state CLASS: Content-to-Content data updates
                // (deck advance, refreshes) must not re-run the fade.
                contentKey = { it::class },
                label = "memoriesState",
                modifier = Modifier.fillMaxSize(),
            ) { state ->
                when (state) {
                    MemoriesUiState.Loading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            YoinLoadingIndicator()
                        }
                    }

                    MemoriesUiState.Empty -> {
                        MemoriesEmptyState()
                    }

                    is MemoriesUiState.Error -> {
                        MemoriesErrorState(
                            message = state.message.asString(),
                            onRetry = viewModel::refresh,
                        )
                    }

                    is MemoriesUiState.Content -> {
                        MemoriesContent(
                            contentState = state,
                            sessionState = sessionState,
                            revealState = revealState,
                            diaryState = diaryState,
                            awards = awards,
                            router = router,
                            onHome = {
                                haptics.performClick()
                                awards.onDismissCommitted()
                                onDismissed()
                            },
                            onOpenAlbum = onOpenAlbum,
                            onAdvanceDeck = viewModel::advanceDeck,
                            onCurrentPageChange = viewModel::setCurrentPage,
                            diaryHost = diaryHost,
                            reducedMotion = reducedMotion,
                            bottomInset = bottomInset,
                            titleEditor = titleEditor,
                            diaryBackPreview = diaryBackPreview,
                        )
                    }
                }
            }
            YoinSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp),
            )
        }
    }
}

/**
 * The host's pose for Memories (ShellOverlayUp), for the Box the shell mounts it in: the page rides q up and
 * out — translationY = −q·H, its only displacement — or, under the user's reduced motion, fades out in place
 * (alpha 1 − q) on the same q. Adaptive pressure never picks the fade (MemoriesMotionPolicy): the spatial
 * model must not change under an open in flight. Read only in the layer.
 */
@Composable
fun rememberMemoriesHostPose(reveal: RevealState): Modifier {
    val reduced = rememberGrooveReducedMotion()
    return remember(reveal, reduced) {
        Modifier.graphicsLayer {
            val q = reveal.fraction
            if (reduced) {
                alpha = 1f - q.coerceIn(0f, 1f)
            } else {
                translationY = -q * size.height
            }
        }
    }
}

/**
 * Home behind Memories (prototype `.ts-home`): it waits at scale 0.94 / alpha 0.5 under the open deck and
 * comes up to 1 / 1 as Memories retreats (q 0 → 1), scaled from its top centre; reduced motion keeps the
 * alpha only. Identity once Memories is closed. Read only in the layer.
 */
@Composable
fun rememberMemoriesHomeBehind(reveal: RevealState): Modifier {
    val reduced = rememberGrooveReducedMotion()
    return remember(reveal, reduced) {
        Modifier.graphicsLayer {
            val q = reveal.fraction.coerceIn(0f, 1f)
            if (q >= 1f) return@graphicsLayer
            if (!reduced) {
                val scale = HomeBehindScale + (1f - HomeBehindScale) * q
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 0f)
            }
            alpha = HomeBehindAlpha + (1f - HomeBehindAlpha) * q
        }
    }
}

private const val HomeBehindScale = 0.94f
private const val HomeBehindAlpha = 0.5f

/** Nothing kept yet: the blank polaroid, waiting, over the line. */
@Composable
internal fun MemoriesEmptyState() {
    EmptyDoodleColumn(
        doodle = EmptyDoodle.Memories,
        reserve = 64.dp,
        modifier = Modifier
            .fillMaxSize()
            .padding(WindowInsets.systemBars.asPaddingValues())
            .yoinPageContentWidth(YoinPageWidths.Card)
            .padding(horizontal = 24.dp),
    ) {
        Text(
            text = stringResource(R.string.mem_empty_title),
            // The empty and error pages' one line: bodyLarge, onSurfaceVariant, under the doodle.
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MemoriesErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    // The cut cable over a quiet line, as every page that couldn't load (owner 2026-12-02).
    EmptyDoodleColumn(
        doodle = EmptyDoodle.Offline,
        reserve = 120.dp,
        modifier = Modifier
            .fillMaxSize()
            .padding(WindowInsets.systemBars.asPaddingValues())
            .yoinPageContentWidth(YoinPageWidths.Card)
            .padding(horizontal = 24.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = onRetry, modifier = Modifier.handPointer()) {
            Text(stringResource(R.string.mem_retry))
        }
    }
}

/** [fixtures]: drawn covers and fixed palettes for tests. */
@Composable
internal fun MemoriesContent(
    contentState: MemoriesUiState.Content,
    sessionState: MemoriesSessionState,
    revealState: RevealState,
    diaryState: MemoriesDiaryState,
    awards: MemoriesAwardLifecycle,
    router: MemoriesGestureRouter,
    onHome: () -> Unit,
    onOpenAlbum: (MemoryEntry) -> Unit,
    onAdvanceDeck: (MemoryDeckDirection) -> Unit,
    onCurrentPageChange: (Int) -> Unit,
    diaryHost: MemoriesDiaryHost,
    reducedMotion: Boolean,
    bottomInset: Dp,
    titleEditor: MemoryTitleEditor,
    diaryBackPreview: StageBackPreview,
    fixtures: MemoriesShowcaseFixtures? = null,
) {
    // Derived: the deck's pull frames flip this once, not per frame.
    val auroraVisible by remember(revealState) { derivedStateOf { revealState.fraction < 0.999f } }
    val density = LocalDensity.current
    val haptics = rememberYoinHaptics()
    val adjacentDeckTriggerPx = with(density) { MemoriesAdjacentDeckTrigger.toPx() }
    val adjacentDeckFlingPx = with(density) { MemoriesAdjacentDeckFlingVelocity.toPx() }
    val edgeAdvanceState = rememberEdgeAdvanceState(triggerPx = adjacentDeckTriggerPx)
    val dotsShiftPx = rememberEdgeHintShiftPx()
    val edgePullTravelPx = with(density) { MemoriesEdgePullTravel.toPx() }
    var pageWidthPx by remember { mutableFloatStateOf(0f) }
    val slideSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)

    val strip = remember { MemoriesDeckStrip(contentState) }
    strip.show(contentState)
    // an alpha-only turn under reduced motion rides the effects spring
    val turnSpec = if (reducedMotion) {
        YoinMotion.defaultEffectsSpec<Float>(role = YoinMotionRole.Expressive)
    } else {
        slideSpec
    }
    val turnScope = rememberCoroutineScope()
    val leadSlot = strip.lead.slot
    LaunchedEffect(leadSlot) {
        // Outside this effect: restarted by the next turn it would stop the strip first and lose its speed.
        turnScope.launch { strip.settle(leadSlot, turnSpec) }
    }

    LaunchedEffect(contentState.deckRevision) {
        edgeAdvanceState.reset()
    }
    // Let go: the drawn pull springs home from where it is. With a deck asked for it holds until that one is
    // here, so the card goes on the way it was pulled instead of home first and out again.
    val awaitingDeck by rememberUpdatedState(contentState.isLoadingAdjacentDeck)
    LaunchedEffect(edgeAdvanceState, slideSpec) {
        snapshotFlow { edgeAdvanceState.isHintLoose && !awaitingDeck }
            .collectLatest { loose ->
                // on the turn's own steady frames: the two moves are one
                if (loose) withSteadyFrames(MemoriesDeckStrip.MaxStepNanos) { edgeAdvanceState.settleHint(slideSpec) }
            }
    }
    // Only the content state has a top bar and a card face; without them the
    // whole page is card body and a pull-down has nothing to rubber-band.
    DisposableEffect(router) {
        router.cardPresent = true
        onDispose { router.onContentGone() }
    }

    Box(modifier = Modifier.fillMaxSize().onSizeChanged { pageWidthPx = it.width.toFloat() }) {
        // A deck turn slides whole decks past each other on one strip ([MemoriesDeckStrip]), as a page swipe
        // moves pages; what the decks share (the Home pill, the dots' place, the wash) stays put. Each pane
        // shows its own deck's snapshot, so the leaving one never shows the new deck's memories. Reduced
        // motion: the panes fade in place on the same value.
        // The washes first, all of them: one drawn with its own deck would tint the other deck's cards.
        strip.panes.forEach { pane ->
            key(pane.content.deckRevision) {
                val slot = pane.slot
                MemoriesDeckWashLayer(
                    wash = pane.pages.wash,
                    visible = auroraVisible,
                    turn = { if (reducedMotion) 0f else strip.turn(slot) },
                    modifier = Modifier
                        .backPreviewTransform(diaryBackPreview)
                        .then(if (reducedMotion) Modifier.deckFade { strip.turn(slot) } else Modifier),
                )
            }
        }
        strip.panes.forEach { pane ->
            key(pane.content.deckRevision) {
                val deckState = pane.content
                val slot = pane.slot
                val leads = slot == strip.lead.slot
                val turn = remember(strip, slot, reducedMotion) {
                    { if (reducedMotion) 0f else strip.turn(slot) }
                }
                // The edge pull rides on the strip's own offset: a turn sets off from wherever the pull has the card.
                val pageShift = remember(strip, slot, edgeAdvanceState, edgePullTravelPx, reducedMotion) {
                    {
                        when {
                            reducedMotion -> 0f
                            pageWidthPx <= 0f -> strip.offset(slot)
                            else -> strip.offset(slot) + edgeAdvanceState.hint * edgePullTravelPx / pageWidthPx
                        }
                    }
                }
                val memories = deckState.memories
                val pagerState = rememberPagerState(
                    initialPage = sessionState.currentPage.coerceIn(0, memories.lastIndex.coerceAtLeast(0)),
                    pageCount = { memories.size },
                )
                SideEffect { pane.pages.attach(pagerState) }
                // A deck leaving in the middle of a swipe goes as it stands: the next one lies against its edge,
                // and a pager snapping on would pull the two apart. (Reduced motion: nothing slides, let it snap.)
                LaunchedEffect(pagerState, leads, reducedMotion) {
                    val swiping = pagerState.isScrollInProgress || pagerState.currentPageOffsetFraction != 0f
                    if (!leads && !reducedMotion && swiping) {
                        pagerState.scroll(MutatePriority.PreventUserInput) { awaitCancellation() }
                    }
                }

                LaunchedEffect(pagerState, memories, leads) {
                    // the page kept for the session is the deck's in view
                    if (!leads) return@LaunchedEffect
                    snapshotFlow { pagerState.currentPage to pagerState.currentPageOffsetFraction }
                        .collect { (page, offsetFraction) ->
                            if (offsetFraction == 0f) {
                                onCurrentPageChange(page)
                            }
                        }
                }
                // This drag has asked for the next deck: what is left of it pulls no more. Kept outside the
                // connection, which is a new one each time the loading flag flips under the finger.
                var spent by remember(pagerState) { mutableStateOf(false) }
                val pagerEdgeConnection = remember(
                    pagerState,
                    memories,
                    deckState.isLoadingAdjacentDeck,
                    onAdvanceDeck,
                ) {
                    object : NestedScrollConnection {
                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource,
                        ): Offset {
                            if (source != NestedScrollSource.UserInput || deckState.isLoadingAdjacentDeck) {
                                return Offset.Zero
                            }
                            edgeAdvanceState.relaxHint(consumed.x)
                            val direction = when {
                                available.x > 0f && pagerState.currentPage == 0 -> EdgeAdvanceDirection.Backward
                                available.x < 0f && pagerState.currentPage == memories.lastIndex -> EdgeAdvanceDirection.Forward
                                else -> null
                            } ?: return Offset.Zero
                            if (spent) return Offset(available.x, 0f)

                            edgeAdvanceState.registerPull(
                                direction = direction,
                                deltaPx = abs(available.x),
                                onTriggered = { triggeredDirection ->
                                    spent = true
                                    haptics.performTick()
                                    onAdvanceDeck(triggeredDirection.toMemoryDeckDirection())
                                },
                            )
                            return Offset(available.x, 0f)
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            // here, not after the fling: the next drag may cut that short
                            spent = false
                            // the finger let go after pulling past an end of the deck: a release far enough along,
                            // or flung on outward, turns the deck (the pager still settles back on its own)
                            val direction = edgeAdvanceState.direction
                            if (direction != null && !deckState.isLoadingAdjacentDeck && strip.lead.slot == slot) {
                                val outward = when (direction) {
                                    EdgeAdvanceDirection.Forward -> -available.x
                                    EdgeAdvanceDirection.Backward -> available.x
                                }
                                if (
                                    shouldAdvanceDeckOnRelease(
                                        pullProgress = edgeAdvanceState.progress,
                                        outwardVelocity = outward,
                                        flingVelocity = adjacentDeckFlingPx,
                                    )
                                ) {
                                    edgeAdvanceState.reset()
                                    haptics.performTick()
                                    onAdvanceDeck(direction.toMemoryDeckDirection())
                                }
                            }
                            return Velocity.Zero
                        }

                        override suspend fun onPostFling(
                            consumed: Velocity,
                            available: Velocity,
                        ): Velocity {
                            edgeAdvanceState.reset()
                            return Velocity.Zero
                        }
                    }
                }
                MemoriesShowcase(
                    memories = memories,
                    pagerState = pagerState,
                    reveal = revealState,
                    diary = diaryState,
                    awards = awards,
                    onHome = onHome,
                    onOpenAlbum = onOpenAlbum,
                    onBarPlaced = router::onBarPlaced,
                    pagerConnection = pagerEdgeConnection,
                    dotsShiftPx = { edgeAdvanceState.hint * dotsShiftPx },
                    auroraVisible = auroraVisible,
                    wash = pane.pages.wash,
                    reducedMotion = reducedMotion,
                    diaryHost = diaryHost,
                    router = router,
                    awardBlocked = { router.backBusy || abs(strip.turn(slot)) > AwardBlockedPastTurn },
                    bottomInset = bottomInset,
                    titleEditor = titleEditor,
                    fixtures = fixtures,
                    turn = turn,
                    pageShift = pageShift,
                    leads = leads,
                    modifier = Modifier
                        .backPreviewTransform(diaryBackPreview)
                        .then(if (reducedMotion) Modifier.deckFade { strip.turn(slot) } else Modifier)
                        .then(if (leads) Modifier else Modifier.clearAndSetSemantics { }.blockPointers()),
                )
            }
        }

        // Edge-pull deck fetch can take a beat or two — float a small quiet
        // indicator over the deck so the wait isn't dead air.
        AnimatedVisibility(
            visible = contentState.isLoadingAdjacentDeck,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp),
        ) {
            YoinLoadingIndicator(size = 28.dp)
        }
    }
}

/**
 * Whether a release after an edge pull turns the deck: the pull got [MemoriesAdjacentDeckReleaseFraction] of the
 * way to its trigger, or the finger left still moving outward at [flingVelocity] or faster (px/s).
 */
internal fun shouldAdvanceDeckOnRelease(pullProgress: Float, outwardVelocity: Float, flingVelocity: Float): Boolean =
    pullProgress >= MemoriesAdjacentDeckReleaseFraction || (pullProgress > 0f && outwardVelocity >= flingVelocity)

private fun EdgeAdvanceDirection.toMemoryDeckDirection(): MemoryDeckDirection = when (this) {
    EdgeAdvanceDirection.Backward -> MemoryDeckDirection.Backward
    EdgeAdvanceDirection.Forward -> MemoryDeckDirection.Forward
}

/** Reduced motion: the deck fades in place as it turns; [turn] is how far it is through it. */
private fun Modifier.deckFade(turn: () -> Float): Modifier = graphicsLayer {
    alpha = (1f - abs(turn())).coerceIn(0f, 1f)
}

/** The leaving deck takes no touches while it slides out. */
private fun Modifier.blockPointers(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
