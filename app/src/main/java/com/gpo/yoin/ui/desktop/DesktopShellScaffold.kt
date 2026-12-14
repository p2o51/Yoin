@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The tints of the desktop shell's surfaces (prototype V1): every one takes the playing cover's hue, none is grey. */
@Immutable
internal data class DesktopShellColors(
    val window: Color,
    val room: Color,
    val stageTop: Color,
    val stageMid: Color,
) {
    val stageBrush: Brush get() = Brush.verticalGradient(0f to stageTop, 0.5f to stageMid, 1f to stageMid)
}

internal fun desktopShellColors(scheme: ColorScheme): DesktopShellColors {
    val dark = scheme.background.luminance() < 0.5f
    return if (dark) {
        DesktopShellColors(
            window = lerp(scheme.surfaceContainerLowest, scheme.primary, 0.05f),
            room = lerp(scheme.surfaceContainerLow, scheme.primary, 0.06f),
            stageTop = lerp(scheme.surfaceContainerLow, scheme.primary, 0.14f),
            stageMid = lerp(scheme.surfaceContainerLow, scheme.primary, 0.04f),
        )
    } else {
        DesktopShellColors(
            window = lerp(scheme.surfaceContainerHigh, scheme.primary, 0.08f),
            room = lerp(scheme.surfaceContainerLowest, scheme.primaryContainer, 0.30f),
            stageTop = lerp(scheme.surfaceContainerLowest, scheme.primaryContainer, 0.70f),
            stageMid = scheme.surfaceContainerLowest,
        )
    }
}

/** How long the pointer may rest in Focus before the bar fades out (the prototype's 4 s). */
internal const val DesktopFocusIdleMs = 4_000L

/**
 * The desktop shell's frame: the title row (in the caption bar where the
 * window has one, [DesktopTitleRow]), rail, stage, optional Now Playing panel
 * and the playback bar, with full-window Focus over the rooms. Only places
 * things; every slot is the app's own content.
 *
 * The panel opens and closes on one spatial spring, read in the layout phase
 * only: the stage gives up exactly the width the panel takes, frame by frame.
 * [stage] gets the stage's width at rest (the panel's target), so pages
 * re-tier once when the panel starts to move, never mid-spring.
 *
 * In Focus the bar stays over the room and fades away after
 * [DesktopFocusIdleMs] without pointer movement; any movement brings it back.
 */
@Composable
internal fun DesktopShellScaffold(
    panelOpen: Boolean,
    focusOpen: Boolean,
    railExpanded: Boolean = false,
    topStrip: @Composable () -> Unit,
    rail: @Composable (expanded: Boolean) -> Unit,
    stage: @Composable (restingWidth: Dp) -> Unit,
    panel: @Composable () -> Unit,
    focus: @Composable () -> Unit,
    bar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    colors: DesktopShellColors = desktopShellColors(MaterialTheme.colorScheme),
) {
    val panelFraction = remember { Animatable(if (panelOpen) 1f else 0f) }
    val panelSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    LaunchedEffect(panelOpen) { panelFraction.animateTo(if (panelOpen) 1f else 0f, panelSpec) }
    // The panel is composed from the first frame of its opening until it has slid out.
    val panelComposed = panelOpen || panelFraction.value > 0f

    var lastPointerAt by remember { mutableLongStateOf(0L) }
    var focusIdle by remember { mutableStateOf(false) }
    LaunchedEffect(focusOpen, lastPointerAt) {
        focusIdle = false
        if (!focusOpen) return@LaunchedEffect
        delay(DesktopFocusIdleMs)
        focusIdle = true
    }
    val barAlpha by animateFloatAsState(
        targetValue = if (focusOpen && focusIdle) 0f else 1f,
        animationSpec = YoinMotion.slowEffectsSpec(role = YoinMotionRole.Standard),
        label = "desktopBarAlpha",
    )

    val captionInsets = WindowInsets.captionBar
    // The top bars (status bar ∪ caption bar, TopBarInsets.kt): what they need beyond the caption bar is the
    // status bar's share (a full-screen tablet's; a desktop window has none), the title row takes the caption's.
    val topBarsInsets = WindowInsets.topBars
    // A tablet's gesture handle (full screen) runs along the bottom: the bar stands above it.
    val navigationInsets = WindowInsets.navigationBars
    val density = LocalDensity.current
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.window)
            .pointerInput(focusOpen) {
                if (!focusOpen) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        lastPointerAt = System.nanoTime()
                    }
                }
            },
    ) {
        val windowWidth = maxWidth
        val railTarget = desktopRailWidth(windowWidth, railExpanded, panelOpen)
        val railWidth = remember { Animatable(DesktopShellMetrics.RailWidth.value) }
        LaunchedEffect(railTarget) { railWidth.animateTo(railTarget.value, panelSpec) }
        val restingStageWidth = desktopStageWidth(windowWidth, if (panelOpen) 1f else 0f, railTarget)
        val roomShape = RoundedCornerShape(DesktopShellMetrics.RoomCorner)
        Layout(
            contents = listOf(
                { Box(Modifier.layoutId(SlotStrip)) { topStrip() } },
                {
                    Box(
                        Modifier
                            .layoutId(SlotRail)
                            .clip(roomShape)
                            .background(colors.room),
                    ) { rail(railTarget > DesktopShellMetrics.RailWidth) }
                },
                {
                    Box(
                        Modifier
                            .layoutId(SlotStage)
                            .clip(roomShape)
                            .background(colors.stageBrush),
                    ) { stage(restingStageWidth) }
                },
                {
                    if (panelComposed) {
                        Box(
                            Modifier
                                .layoutId(SlotPanel)
                                .clip(roomShape)
                                .background(colors.room),
                        ) { panel() }
                    }
                },
            ),
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val gap = DesktopShellMetrics.Gap.roundToPx()
            val captionTop = captionInsets.getTop(density)
            val statusTop = (topBarsInsets.getTop(density) - captionTop).coerceAtLeast(0)
            val (rowTop, rowHeight, roomsTopDp) = desktopTitleRow(captionTop.toDp())
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val roomsTop = statusTop + roomsTopDp.roundToPx()
            val navigationBottom = navigationInsets.getBottom(density)
            val roomsBottom = height - navigationBottom - gap - DesktopShellMetrics.BarHeight.roundToPx() - gap
            val roomsHeight = (roomsBottom - roomsTop).coerceAtLeast(0)
            val panelWidth = desktopPanelWidth(width.toDp()).roundToPx()
            val panelSpace = ((panelWidth + gap) * panelFraction.value).roundToInt()
            val railPx = railWidth.value.dp.roundToPx()
            val stageStart = gap + railPx + gap
            val stageWidth = (width - stageStart - gap - panelSpace).coerceAtLeast(0)

            val strip = measurables[0].firstOrNull()?.measure(Constraints.fixed(width, rowHeight.roundToPx()))
            val rail = measurables[1].firstOrNull()?.measure(
                Constraints.fixed(railPx, roomsHeight),
            )
            val stagePlaceable = measurables[2].firstOrNull()?.measure(Constraints.fixed(stageWidth, roomsHeight))
            val panelPlaceable = measurables[3].firstOrNull()?.measure(Constraints.fixed(panelWidth, roomsHeight))
            layout(width, height) {
                strip?.place(0, statusTop + rowTop.roundToPx())
                rail?.place(gap, roomsTop)
                stagePlaceable?.place(stageStart, roomsTop)
                panelPlaceable?.place(width - panelSpace, roomsTop)
            }
        }

        AnimatedVisibility(
            visible = focusOpen,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                YoinMotion.scaleIn(role = YoinMotionRole.Standard, initialScale = 0.96f),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.96f),
            modifier = Modifier.fillMaxSize(),
        ) {
            focus()
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(navigationInsets.only(WindowInsetsSides.Bottom))
                .padding(DesktopShellMetrics.Gap)
                .fillMaxWidth()
                .height(DesktopShellMetrics.BarHeight)
                .graphicsLayer { alpha = barAlpha }
                // Not clipped: the bar's rating bar rises out of the room, over the page.
                .background(if (focusOpen) colors.room.copy(alpha = 0.72f) else colors.room, roomShape),
        ) {
            // Faded out in Focus: the bar takes no clicks until the pointer moves again.
            if (barAlpha > 0.01f) bar()
        }
    }
    }
}

private const val SlotStrip = "strip"
private const val SlotRail = "rail"
private const val SlotStage = "stage"
private const val SlotPanel = "panel"

/** The corner every room has, for content that draws to a room's edge. */
internal val DesktopRoomCorner: Dp get() = DesktopShellMetrics.RoomCorner

