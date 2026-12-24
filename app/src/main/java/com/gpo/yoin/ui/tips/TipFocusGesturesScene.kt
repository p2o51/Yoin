package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.LocalFocusInkHost
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingStageProgress
import com.gpo.yoin.ui.nowplaying.focusPullTravel
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.LocalFocusInkInline
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One opening of the demo's Now Playing: its Focus stage, its stage progress and its way out, all fresh. */
private class DemoPlayerVisit(mode: NowPlayingStageMode) {
    val host = FocusInkHost()
    val progress = NowPlayingStageProgress(
        initialDetail = 0f,
        initialImmersive = if (mode == NowPlayingStageMode.Immersive) 1f else 0f,
    )
    val departure = Animatable(0f).apply { updateBounds(0f, 1f) }
    var pullPx by mutableFloatStateOf(0f)
}

/**
 * Focus as it is (the ink stage, FocusInkStage, in the real Now Playing): tap the cover and it opens, a double tap
 * on it likes the song (the heart in the ink), a pull down leaves for the page beneath, where the mini player
 * brings Now Playing back. The stage runs in this demo and [FocusCoverDemo] alone, and only while their page is the
 * settled one; every other demo phone keeps it out.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun FocusGesturesDemo(playing: Boolean) {
    // Held still (reduced motion): Focus itself, not the page before it.
    val still = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val restMode = if (still) NowPlayingStageMode.Immersive else NowPlayingStageMode.Compact
    val position by rememberDemoPlayhead(playing)
    val frame = remember { DemoFrame() }
    val starred = remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    var open by remember { mutableStateOf(true) }
    var stage by remember { mutableStateOf(restMode) }
    var player by remember { mutableStateOf(DemoPlayerVisit(restMode)) }
    val departSpec = YoinMotion.slowSpatialSpec<Float>(YoinMotionRole.Standard)
    val resetSpec = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)

    val enter: () -> Unit = {
        if (!open) {
            stage = NowPlayingStageMode.Compact
            player = DemoPlayerVisit(NowPlayingStageMode.Compact)
            open = true
        }
    }
    // NowPlayingOverlayHost's own way out of Focus: the whole scene slides down from where the pull left it.
    val release: suspend (Float) -> Unit = { velocity ->
        // The app's thresholds are px of a full-size screen.
        val full = frame.size.height / AppScreenHeightPx
        if (player.pullPx > PullCommitPx * full || velocity > FlingCommitPx * full) {
            val travel = frame.size.height - focusPullTravel(player.pullPx, frame.size.height.toFloat())
            player.departure.animateTo(1.08f, departSpec, initialVelocity = (velocity / travel.coerceAtLeast(1f)).coerceIn(0f, 5f))
            open = false
        } else {
            animate(player.pullPx, 0f, animationSpec = resetSpec) { value, _ -> player.pullPx = value }
        }
    }

    DemoPhone(playing = playing, tall = true, ownRoot = true, script = {
        if (!open) enter()
        if (stage != NowPlayingStageMode.Compact) stage = NowPlayingStageMode.Compact
        player.pullPx = 0f
        delay(300)
        moveTo("cover", fy = 0.45f)
        awaitStage(player)
        tap { stage = NowPlayingStageMode.Immersive }
        lift()
        delay(1_500)
        // Focus covers the heart: the last loop's like goes out of sight, and this one's stays to the end.
        starred.value = false
        moveTo("cover", fy = LikeFy)
        delay(200)
        press.animateTo(1f, tween(60))
        press.animateTo(0f, tween(60))
        delay(40)
        press.animateTo(1f, tween(60))
        coroutineScope {
            launch {
                ripple.snapTo(0f)
                ripple.animateTo(1f, tween(420))
            }
            player.host.likeRequest = floatArrayOf(x.value * frame.size.width, y.value * frame.size.height)
            starred.value = true
            press.animateTo(0f, tween(90))
            // Out of the way: the heart comes up where the finger was.
            lift()
        }
        delay(1_500)
        moveTo("cover", fy = LikeFy)
        // The pull: the player gives a little under the finger, and goes when it lets go.
        press.animateTo(1f, tween(80))
        val from = y.value
        y.animateTo((from + PullDown).coerceAtMost(0.92f), tween(700)) {
            player.pullPx = (value - from) * frame.size.height
        }
        coroutineScope {
            launch {
                press.animateTo(0f, tween(140))
                lift()
            }
            release(0f)
        }
        delay(700)
        moveTo("bar", fx = MiniPlayerFx)
        delay(150)
        tap { enter() }
        lift()
        delay(500)
    }) {
        DemoFrameReader(frame)
        val album = DemoAlbums[0]
        DemoPlayerShell(
            open = open,
            playing = playing,
            track = demoTrack(0, album, demoCoverUrl(album)),
            progress = { position.toFloat() / DemoDurationMs },
            gridState = grid,
            onOpen = enter,
            pullPx = { player.pullPx },
            departure = { player.departure.value },
        ) { shared, slot ->
            val inFocus = stage == NowPlayingStageMode.Immersive
            DemoFocusPlayer(
                playing = playing,
                positionMs = { position },
                stage = stage,
                onStageChange = { stage = it },
                visit = player,
                still = still,
                starred = starred,
                onDismiss = { open = false },
                sharedTransitionScope = shared.takeIf { !inFocus },
                animatedVisibilityScope = this,
                modifier = Modifier
                    .draggable(
                        state = rememberDraggableState { player.pullPx = (player.pullPx + it).coerceAtLeast(0f) },
                        orientation = Orientation.Vertical,
                        enabled = inFocus,
                        onDragStopped = { release(it) },
                    )
                    .then(slot),
            )
        }
    }
}

/**
 * Tap the cover into Focus (the ink stage), tap it again and Now Playing is back as it was: the same stage and the
 * same taps as in the app, nothing else.
 */
@Composable
internal fun FocusCoverDemo(playing: Boolean) {
    // Held still (reduced motion): Focus itself, not the page before it.
    val still = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val restMode = if (still) NowPlayingStageMode.Immersive else NowPlayingStageMode.Compact
    val position by rememberDemoPlayhead(playing)
    var stage by remember { mutableStateOf(restMode) }
    val visit = remember { DemoPlayerVisit(restMode) }
    val starred = remember { mutableStateOf(true) }
    DemoPhone(playing = playing, tall = true, ownRoot = true, script = {
        stage = NowPlayingStageMode.Compact
        starred.value = true
        delay(600)
        moveTo("cover", fy = 0.45f)
        awaitStage(visit)
        tap { stage = NowPlayingStageMode.Immersive }
        lift()
        delay(3_000)
        moveTo("cover", fy = 0.45f)
        delay(150)
        coroutineScope {
            launch {
                // In Focus the cover also takes a double tap, so one tap counts once a second could no longer come.
                delay(SingleTapMs)
                stage = NowPlayingStageMode.Compact
            }
            tap {}
            lift()
        }
        delay(1_800)
    }) {
        DemoFocusPlayer(
            playing = playing,
            positionMs = { position },
            stage = stage,
            onStageChange = { stage = it },
            visit = visit,
            still = still,
            starred = starred,
        )
    }
}

/** The real Now Playing with Focus's ink stage, [visit]'s stage progress led to [stage] as NowPlayingOverlayHost leads it. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DemoFocusPlayer(
    playing: Boolean,
    positionMs: () -> Long,
    stage: NowPlayingStageMode,
    onStageChange: (NowPlayingStageMode) -> Unit,
    visit: DemoPlayerVisit,
    still: Boolean,
    starred: MutableState<Boolean>,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val stageSpec = YoinMotion.stageSettleSpring<Float>()
    LaunchedEffect(stage, visit) {
        visit.progress.animateImmersiveTo(if (stage == NowPlayingStageMode.Immersive) 1f else 0f, stageSpec)
    }
    CompositionLocalProvider(
        LocalFocusInkHost provides visit.host,
        LocalFocusInkInline provides (LocalDemoWorkContext.current == EmptyCoroutineContext),
    ) {
        DemoNowPlayingScreen(
            playing = playing,
            positionMs = positionMs,
            stageMode = stage,
            detailPage = NowPlayingDetailPage.Lyrics,
            starred = starred,
            focusInk = playing || still,
            stageProgress = visit.progress,
            onStageModeChange = { mode -> if (mode != NowPlayingStageMode.Expanded) onStageChange(mode) },
            onDismiss = onDismiss,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            modifier = modifier,
        )
    }
}

/** Until the stage has the song ready: a tap before it (a tip just opened) starts Focus over halfway in. */
private suspend fun awaitStage(visit: DemoPlayerVisit) {
    withTimeoutOrNull(StageReadyMs) { snapshotFlow { visit.host.armed }.first { it } }
}

/** From the finger going down to a single tap counting: the tap itself and the system's double-tap timeout. */
private const val SingleTapMs = 370L

/** Where on the cover the demo taps twice: its plain foot, where the heart reads. */
private const val LikeFy = 0.82f

/** How far down the screen the demo pulls Focus (a fraction of it). */
private const val PullDown = 0.36f

/** The overlay host's release thresholds, and the height of the screen they are px of. */
private const val PullCommitPx = 240f
private const val FlingCommitPx = 800f
private const val AppScreenHeightPx = 2_400f

/** The longest wait for the stage to have the song ready, on a tip just opened. */
private const val StageReadyMs = 3_000L
