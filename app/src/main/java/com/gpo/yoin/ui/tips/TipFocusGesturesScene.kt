package com.gpo.yoin.ui.tips

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.navigation.back.OverlayChromeVisibility
import com.gpo.yoin.ui.navigation.back.OverlayPlayerVisibility
import com.gpo.yoin.ui.nowplaying.LocalFocusInkHost
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingStageProgress
import com.gpo.yoin.ui.nowplaying.PlayerCornerRamp
import com.gpo.yoin.ui.nowplaying.focusPullTravel
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.LocalFocusInkInline
import com.gpo.yoin.ui.nowplaying.playerCornerRadiusPx
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt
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
 * brings Now Playing back. The stage runs in this demo alone, and only while its page is the settled one; every
 * other demo phone keeps it out.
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
    // The player's own slide up from the bar, as laid out.
    var slidePx by remember { mutableFloatStateOf(0f) }
    val departSpec = YoinMotion.slowSpatialSpec<Float>(YoinMotionRole.Standard)
    val resetSpec = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val stageSpec = YoinMotion.stageSettleSpring<Float>()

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
        // A tap before the stage has the song ready starts Focus over halfway in (a tip just opened).
        withTimeoutOrNull(StageReadyMs) { snapshotFlow { player.host.armed }.first { it } }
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
        SharedTransitionLayout(modifier = Modifier.matchParentSize()) {
            val shared = this
            val album = DemoAlbums[0]
            val track = demoTrack(0, album, demoCoverUrl(album))
            Box(modifier = Modifier.fillMaxSize()) {
                DemoLibraryPage(gridState = grid, onSearch = {}, withBar = false)
                OverlayChromeVisibility(
                    expanded = open,
                    enter = YoinMotion.fadeIn(YoinMotionRole.Standard) + YoinMotion.slideInVertically(YoinMotionRole.Standard) { it },
                    exit = YoinMotion.fadeOut(YoinMotionRole.Standard) + YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    YoinButtonGroup(
                        selectedSection = YoinSection.LIBRARY,
                        currentTrackId = track.id.toString(),
                        currentTrackTitle = track.title,
                        currentTrackArtist = track.artist,
                        currentTrackCoverArtUrl = (track.coverArt as? CoverRef.Url)?.url,
                        isPlaybackReady = true,
                        connectionErrorMessage = null,
                        playbackProgress = position.toFloat() / DemoDurationMs,
                        isPlaying = playing,
                        onHomeClick = {},
                        onNowPlayingClick = enter,
                        onLibraryClick = {},
                        sharedTransitionScope = shared,
                        animatedVisibilityScope = this,
                        modifier = Modifier.demoTarget("bar"),
                    )
                }
                val scrim by animateFloatAsState(
                    targetValue = if (open) 0.5f else 0f,
                    animationSpec = YoinMotion.defaultEffectsSpec(YoinMotionRole.Standard),
                    label = "demoFocusScrim",
                )
                if (scrim > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = 1f - player.departure.value }
                            .background(Color.Black.copy(alpha = scrim)),
                    )
                }
                OverlayPlayerVisibility(
                    expanded = open,
                    alreadyOffscreen = !open && player.departure.value >= 1f,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val inFocus = stage == NowPlayingStageMode.Immersive
                    LaunchedEffect(stage, player) {
                        player.progress.animateImmersiveTo(if (inFocus) 1f else 0f, stageSpec)
                    }
                    CompositionLocalProvider(
                        LocalFocusInkHost provides player.host,
                        LocalFocusInkInline provides (LocalDemoWorkContext.current == EmptyCoroutineContext),
                    ) {
                        DemoNowPlayingScreen(
                            playing = playing,
                            positionMs = { position },
                            stageMode = stage,
                            detailPage = NowPlayingDetailPage.Lyrics,
                            starred = starred,
                            focusInk = playing || still,
                            stageProgress = player.progress,
                            onStageModeChange = { mode ->
                                if (mode != NowPlayingStageMode.Expanded) stage = mode
                            },
                            onDismiss = { open = false },
                            sharedTransitionScope = shared.takeIf { !inFocus },
                            animatedVisibilityScope = this,
                            modifier = Modifier
                                .onGloballyPositioned { slidePx = abs(it.positionInRoot().y) }
                                .draggable(
                                    state = rememberDraggableState { player.pullPx = (player.pullPx + it).coerceAtLeast(0f) },
                                    orientation = Orientation.Vertical,
                                    enabled = inFocus,
                                    onDragStopped = { release(it) },
                                )
                                .offset { IntOffset(0, focusPullTravel(player.pullPx, frame.size.height.toFloat()).roundToInt()) }
                                .graphicsLayer {
                                    val leaving = player.departure.value
                                    translationY = leaving * (size.height - focusPullTravel(player.pullPx, size.height))
                                    val radius = playerCornerRadiusPx(
                                        travelPx = slidePx + player.pullPx + translationY,
                                        rampPx = PlayerCornerRamp.toPx(),
                                        fullRadiusPx = ScreenCorners.radius.toPx(),
                                    )
                                    if (radius > 0f) shape = RoundedCornerShape(radius)
                                    clip = radius > 0f
                                },
                        )
                    }
                }
            }
        }
    }
}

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
