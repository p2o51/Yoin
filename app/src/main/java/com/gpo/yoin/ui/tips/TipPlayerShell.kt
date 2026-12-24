package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.navigation.back.OverlayChromeVisibility
import com.gpo.yoin.ui.navigation.back.OverlayPlayerVisibility
import com.gpo.yoin.ui.nowplaying.PlayerCornerRamp
import com.gpo.yoin.ui.nowplaying.focusPullTravel
import com.gpo.yoin.ui.nowplaying.playerCornerRadiusPx
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Library, the bar and Now Playing over them as the shell opens and closes it (NowPlayingOverlayHost): the player
 * comes up from the bar while [open], the mini player holds [track] (none: the bar at rest). For an own-root phone.
 * [player] lays the player out on the modifier it is given.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun BoxScope.DemoPlayerShell(
    open: Boolean,
    playing: Boolean,
    track: Track?,
    progress: () -> Float,
    gridState: LazyGridState,
    onOpen: () -> Unit,
    // Focus's pull: how far the finger has it down (px), and how far the scene has gone after it let go (0..1).
    pullPx: () -> Float = { 0f },
    departure: () -> Float = { 0f },
    player: @Composable AnimatedVisibilityScope.(SharedTransitionScope, Modifier) -> Unit,
) {
    // The player's own slide up from the bar, as laid out.
    var slidePx by remember { mutableFloatStateOf(0f) }
    val frame = remember { DemoFrame() }
    DemoFrameReader(frame)
    SharedTransitionLayout(modifier = Modifier.matchParentSize()) {
        val shared = this
        Box(modifier = Modifier.fillMaxSize()) {
            DemoLibraryPage(gridState = gridState, onSearch = {}, withBar = false)
            OverlayChromeVisibility(
                expanded = open,
                enter = YoinMotion.fadeIn(YoinMotionRole.Standard) + YoinMotion.slideInVertically(YoinMotionRole.Standard) { it },
                exit = YoinMotion.fadeOut(YoinMotionRole.Standard) + YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                YoinButtonGroup(
                    selectedSection = YoinSection.LIBRARY,
                    currentTrackId = track?.id?.toString(),
                    currentTrackTitle = track?.title,
                    currentTrackArtist = track?.artist,
                    currentTrackCoverArtUrl = (track?.coverArt as? CoverRef.Url)?.url,
                    isPlaybackReady = track != null,
                    connectionErrorMessage = null,
                    playbackProgress = if (track != null) progress() else 0f,
                    isPlaying = playing && track != null,
                    onHomeClick = {},
                    onNowPlayingClick = onOpen,
                    onLibraryClick = {},
                    sharedTransitionScope = shared,
                    animatedVisibilityScope = this,
                    modifier = Modifier.demoTarget("bar"),
                )
            }
            val scrim by animateFloatAsState(
                targetValue = if (open) 0.5f else 0f,
                animationSpec = YoinMotion.defaultEffectsSpec(YoinMotionRole.Standard),
                label = "demoPlayerScrim",
            )
            if (scrim > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 1f - departure().coerceIn(0f, 1f) }
                        .background(Color.Black.copy(alpha = scrim)),
                )
            }
            OverlayPlayerVisibility(
                expanded = open,
                alreadyOffscreen = !open && departure() >= 1f,
                modifier = Modifier.fillMaxSize(),
            ) {
                player(
                    shared,
                    Modifier
                        .onGloballyPositioned { slidePx = abs(it.positionInRoot().y) }
                        .offset { IntOffset(0, focusPullTravel(pullPx(), frame.size.height.toFloat()).roundToInt()) }
                        .graphicsLayer {
                            translationY = departure() * (size.height - focusPullTravel(pullPx(), size.height))
                            val radius = playerCornerRadiusPx(
                                travelPx = slidePx + pullPx() + translationY,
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
