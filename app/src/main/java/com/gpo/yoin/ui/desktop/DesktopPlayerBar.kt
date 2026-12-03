@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.RatingSlider
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.PlaybackControls
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlin.math.abs
import kotlin.math.roundToInt

/** The song the playback bar shows; null fields where the provider has none. */
@Immutable
internal data class DesktopNowPlaying(
    val songId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val rating: Float?,
    val isStarred: Boolean,
    val canLike: Boolean,
    val isPlaying: Boolean,
    val durationMs: Long,
)

/** Which of the bar's right-hand tools are lit. */
@Immutable
internal data class DesktopBarTools(
    val focusOpen: Boolean = false,
    val noteOpen: Boolean = false,
    val showDevices: Boolean = true,
)

/** The bar's actions. */
internal class DesktopBarActions(
    val onTogglePlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSeek: (Float) -> Unit,
    val onToggleFavorite: () -> Unit,
    val onRatingCommit: (Float) -> Unit,
    val onOpenPanel: () -> Unit,
    val onFocus: () -> Unit,
    val onQueue: () -> Unit,
    val onDevices: () -> Unit,
    val onNote: () -> Unit,
)

/**
 * The desktop shell's playback bar (owner 2026-12-03):
 *
 * - **Start**: the cover, title and artist (a click opens the Now Playing
 *   panel), the score in its cookie, and the heart. Pressing and holding the
 *   heart raises a vertical rating bar above it; dragging up or down sets the
 *   score and letting go writes it once, as Now Playing's bar does.
 * - **Centre**: Now Playing's own transport ([PlaybackControls]): the PAUSE
 *   pill and NEXT on top, PREVIOUS and the wave with its times below.
 * - **End**: Focus, Queue, Devices and Note (write at this second).
 *
 * [positionMs] / [bufferedMs] are read only in the transport's own scope.
 */
@Composable
internal fun DesktopPlayerBar(
    playing: DesktopNowPlaying?,
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    tools: DesktopBarTools,
    actions: DesktopBarActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val centreWidth = desktopBarCentreWidth(maxWidth)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = DesktopShellMetrics.BarStartPadding, end = DesktopShellMetrics.BarEndPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                if (playing != null) BarIdentity(playing = playing, actions = actions)
            }
            Box(
                modifier = Modifier
                    .width(centreWidth)
                    .padding(vertical = DesktopShellMetrics.BarVerticalPadding),
                contentAlignment = Alignment.Center,
            ) {
                BarTransport(
                    playing = playing,
                    positionMs = positionMs,
                    bufferedMs = bufferedMs,
                    actions = actions,
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                BarTools(tools = tools, enabled = playing != null, actions = actions)
            }
        }
    }
}

@Composable
private fun BarIdentity(playing: DesktopNowPlaying, actions: DesktopBarActions) {
    val openLabel = stringResource(R.string.shortcut_now_playing)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .handPointer()
                .clickable(onClickLabel = openLabel, onClick = actions.onOpenPanel)
                .padding(4.dp)
                .widthIn(max = 260.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveMediaArtwork(
                model = playing.coverUrl,
                contentDescription = null,
                modifier = Modifier.size(52.dp),
                shape = YoinArtworkShapes.Thumb,
                fallbackIcon = YoinSymbols.MusicNote,
                tonalElevation = 0.dp,
                requestSizePx = 156,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = playing.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = playing.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        ScoreCookie(rating = playing.rating)
        Spacer(Modifier.width(6.dp))
        HeartWithRating(playing = playing, actions = actions)
    }
}

/** The score in its 12-sided cookie (the Memories seal's shape); an outline where the song isn't rated. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScoreCookie(rating: Float?) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialShapes.Cookie12Sided.toShape()
    val label = ratingLabel(rating)
    val state = label?.let { stringResource(R.string.cmp_rating_state, it) }
        ?: stringResource(R.string.cmp_rating_state_unrated)
    Box(
        modifier = Modifier
            .size(34.dp)
            .semantics { contentDescription = state }
            .then(
                if (label != null) {
                    Modifier.background(scheme.tertiaryContainer, shape)
                } else {
                    Modifier.border(1.5.dp, scheme.outlineVariant, shape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                fontWeight = FontWeight.Bold,
                color = scheme.onTertiaryContainer,
            )
        }
    }
}

/**
 * The heart: a click likes, a press and hold rates. While held, a vertical
 * rating bar stands above the heart and follows the pointer up and down
 * ([RatingDragPerPoint] per point); the value is written once, on release.
 */
@Composable
private fun HeartWithRating(playing: DesktopNowPlaying, actions: DesktopBarActions) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val density = LocalDensity.current
    var held by remember(playing.songId) { mutableStateOf(false) }
    var draft by remember(playing.songId) { mutableFloatStateOf(playing.rating ?: 0f) }
    val latestRating by rememberUpdatedState(playing.rating)
    val latestActions by rememberUpdatedState(actions)
    val canLike = playing.canLike
    val likeLabel = stringResource(R.string.shortcut_like)
    val rateHint = stringResource(R.string.desktop_hold_to_rate)
    val scale by animateFloatAsState(
        targetValue = if (held) 1.12f else 1f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "heartHold",
    )
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(if (playing.isStarred) scheme.tertiary else Color.Transparent)
                .handPointer()
                .semantics {
                    role = Role.Button
                    contentDescription = likeLabel
                    stateDescription = rateHint
                    if (canLike) {
                        onClick { latestActions.onToggleFavorite(); true }
                    }
                }
                .pointerInput(playing.songId, canLike) {
                    val pxPerPoint = with(density) { RatingDragPerPoint.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val long = awaitLongPressOrCancellation(down.id)
                        if (long == null) {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (canLike && up != null && !up.pressed && !up.isConsumed) {
                                up.consume()
                                haptics.performClick()
                                latestActions.onToggleFavorite()
                            }
                            return@awaitEachGesture
                        }
                        haptics.performLongPress()
                        val stored = latestRating
                        val startValue = stored ?: 0f
                        val startY = long.position.y
                        draft = startValue
                        held = true
                        // Only a drag rates: a hold let go where it started leaves the score as it was
                        // (an unrated song stays unrated).
                        var moved = false
                        val lifted = drag(long.id) { change ->
                            val dy = change.position.y - startY
                            if (!moved && abs(dy) < viewConfiguration.touchSlop) return@drag
                            moved = true
                            val value = (startValue - dy / pxPerPoint).coerceIn(0f, 10f)
                            val stepped = (value * 10f).roundToInt() / 10f
                            if (stepped != draft) haptics.performSegmentTick()
                            draft = stepped
                            change.consume()
                        }
                        held = false
                        if (shouldCommitHeldRating(lifted, moved, stored, draft)) latestActions.onRatingCommit(draft)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (playing.isStarred) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite,
                contentDescription = null,
                tint = if (playing.isStarred) scheme.onTertiary else scheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        if (held) {
            Popup(
                alignment = Alignment.BottomCenter,
                offset = IntOffset(0, -with(density) { 48.dp.roundToPx() }),
                properties = PopupProperties(focusable = false, clippingEnabled = false),
            ) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = scheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                ) {
                    RatingSlider(
                        rating = draft,
                        onRatingChange = {},
                        modifier = Modifier
                            .padding(6.dp)
                            .size(width = 48.dp, height = RatingBarHeight),
                    )
                }
            }
        }
    }
}

@Composable
private fun BarTransport(
    playing: DesktopNowPlaying?,
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    actions: DesktopBarActions,
) {
    val playInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val duration = playing?.durationMs ?: 0L
    val position = positionMs()
    val buffered = bufferedMs()
    PlaybackControls(
        isPlaying = playing?.isPlaying == true,
        onTogglePlayPause = actions.onTogglePlayPause,
        onSkipNext = actions.onNext,
        onSkipPrevious = actions.onPrevious,
        positionMs = position,
        durationMs = duration,
        progress = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
        buffered = if (duration > 0L) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f,
        onSeek = actions.onSeek,
        playInteractionSource = playInteraction,
        nextInteractionSource = nextInteraction,
        playPressed = playPressed,
        controlSize = DesktopShellMetrics.BarControlSize,
        labelsBesideWave = true,
        showPlayMode = false,
        // Always a visible track, a flat line while paused: the bar's room is darker than Now Playing's.
        waveTrackColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun BarTools(tools: DesktopBarTools, enabled: Boolean, actions: DesktopBarActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesktopShellMetrics.ToolGap),
    ) {
        BarTool(
            icon = if (tools.focusOpen) YoinSymbols.FullscreenExit else YoinSymbols.Fullscreen,
            label = stringResource(R.string.desktop_focus),
            shortcut = "Ctrl L",
            selected = tools.focusOpen,
            enabled = enabled,
            onClick = actions.onFocus,
        )
        BarTool(
            icon = YoinSymbols.Queue,
            label = stringResource(R.string.np_pill_queue),
            enabled = enabled,
            onClick = actions.onQueue,
        )
        if (tools.showDevices) {
            BarTool(
                icon = YoinSymbols.Devices,
                label = stringResource(R.string.np_pill_devices),
                enabled = enabled,
                onClick = actions.onDevices,
            )
        }
        BarTool(
            icon = YoinSymbols.EditNote,
            label = stringResource(R.string.cmp_note_write_bar_cd),
            shortcut = "Ctrl N",
            selected = tools.noteOpen,
            enabled = enabled,
            onClick = actions.onNote,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarTool(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
    shortcut: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(if (shortcut != null) "$label  ·  $shortcut" else label) } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(DesktopShellMetrics.ToolSize)
                .handPointer(enabled),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (selected) scheme.secondaryContainer else Color.Transparent,
                contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            ),
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * Whether letting go of the heart writes [draft]: only after a drag that changed the score, and only
 * when the pointer came up on its own (not cancelled).
 */
internal fun shouldCommitHeldRating(lifted: Boolean, moved: Boolean, stored: Float?, draft: Float): Boolean =
    lifted && moved && draft != stored

/** The rating bar's height above the heart, and how far the pointer travels per point (0–10 over the bar). */
private val RatingBarHeight = 168.dp
private val RatingDragPerPoint = 16.dp
