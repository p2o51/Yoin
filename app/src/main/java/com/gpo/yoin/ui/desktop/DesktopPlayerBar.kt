@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.gpo.yoin.R
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.symbols.SymbolPlayMode
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberFavoriteSymbolPainter
import com.gpo.yoin.symbols.rememberPlayModeSymbolPainter
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import com.gpo.yoin.ui.component.ColumnBarFill
import com.gpo.yoin.ui.component.ColumnBarLabel
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.WaveProgressBar
import com.gpo.yoin.ui.component.columnBarTrack
import com.gpo.yoin.ui.component.formatTrackDurationMs
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.ratingFillFraction
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.repeatOffSlash
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    /** The song's album can be opened (a click on the title and artist). */
    val canOpenAlbum: Boolean = false,
    /** The account writes playlists: a long-press on the heart adds the song to one. */
    val canAddToPlaylist: Boolean = false,
)

/** Which of the bar's tools are lit, and the play mode its shuffle and repeat keys show. */
@Immutable
internal data class DesktopBarTools(
    val focusOpen: Boolean = false,
    val noteOpen: Boolean = false,
    val panelOpen: Boolean = false,
    val showDevices: Boolean = true,
    val playMode: PlayMode = PlayMode.RepeatAll,
)

/** The bar's actions. */
internal class DesktopBarActions(
    val onTogglePlayPause: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onSeek: (Float) -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    /** A long-press on the heart: the song into a playlist (Now Playing's heart long-press, the same picker). */
    val onAddToPlaylist: () -> Unit = {},
    /** A hold on the ring released in the rising bar: the score (0…10, 0.1 steps). */
    val onRate: (Float) -> Unit = {},
    /** A hold released on the ring turned clear button: back to not rated (the host offers Undo). */
    val onClearRating: () -> Unit = {},
    /** The cover and its arrow: opens or closes the Now Playing panel. */
    val onTogglePanel: () -> Unit = {},
    val onFocus: () -> Unit = {},
    val onQueue: () -> Unit = {},
    val onDevices: () -> Unit = {},
    val onNote: () -> Unit = {},
    val onSetPlayMode: (PlayMode) -> Unit = {},
    val onVolumeChange: (Float) -> Unit = {},
    val onToggleMute: () -> Unit = {},
    /** The title and artist: the song's album. */
    val onOpenAlbum: () -> Unit = {},
    /** A click on the score ring (let go before the hold): how to rate. */
    val onRingClick: () -> Unit = {},
)

/** Test tags for the bar's pieces (UI tests and renders). */
internal object DesktopBarTags {
    const val PLAY = "desktopBar.play"
    const val HEART = "desktopBar.heart"
    const val RING = "desktopBar.ring"
    const val RATE_BAR = "desktopBar.rateBar"
    const val RATE_LABEL = "desktopBar.rateLabel"
    const val COVER = "desktopBar.cover"
    const val TITLE = "desktopBar.title"
    const val SHUFFLE = "desktopBar.shuffle"
    const val REPEAT = "desktopBar.repeat"
}

/**
 * The desktop shell's playback bar, bar v3e (owner 2026-12-04, YOI-18; the prototype's dkBar3, as the
 * Mac app): a [DesktopShellMetrics.BarHeight] room framed [DesktopShellMetrics.Gap] in from the window.
 *
 * - **Left**: Now Playing's two rows — the play key (a pill while playing, a circle while paused; the
 *   width springs) and plain NEXT, shuffle and repeat at the row's end (YOI-153); under them plain PREVIOUS, the
 *   elapsed time, the wave (20 % of the window, 200–340dp) and the length — then the speaker and its
 *   slim slider (the slider gives way first on a narrow window).
 * - **Right**, from the window's edge in: the arrow and the cover (a click opens or closes the Now
 *   Playing panel; the arrow turns to point right once it is open), the title and artist
 *   right-aligned, the score ring stacked above a round-backed heart, then Note, Devices, Queue and
 *   Focus.
 * - **The score ring never moves** (bar v3f, owner 2026-12-05, YOI-43). Held
 *   [DesktopRateGeometry.HOLD_MS] (touch or mouse) a rating bar rises above it and, for a rated song,
 *   the ring morphs in place into the clear button; see [DesktopRateHoldState] for what a release
 *   does. A click on it shows how to rate.
 * - **The heart**: a click likes; a long-press puts the song into a playlist (Now Playing's heart).
 *
 * [positionMs] / [bufferedMs] are read only in the transport's own scope. [volume] null: no volume
 * control.
 */
@Composable
internal fun DesktopPlayerBar(
    playing: DesktopNowPlaying?,
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    tools: DesktopBarTools,
    actions: DesktopBarActions,
    modifier: Modifier = Modifier,
    volume: DesktopVolume? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = desktopBarLayout(
            windowWidth = maxWidth + DesktopShellMetrics.Gap * 2,
            showDevices = tools.showDevices,
            hasVolume = volume != null,
        )
        val enabled = playing != null
        // No clip: the rating bar rises out of the room, over the page.
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = DesktopShellMetrics.BarStartPadding, end = DesktopShellMetrics.BarEndPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarTransport(
                playing = playing,
                positionMs = positionMs,
                bufferedMs = bufferedMs,
                playMode = tools.playMode,
                waveWidth = metrics.waveWidth,
                actions = actions,
            )
            if (volume != null) {
                BarVolume(volume = volume, showSlider = metrics.volumeSlider, actions = actions)
            }
            Spacer(Modifier.weight(1f).widthIn(min = 12.dp))
            BarTool(
                icon = YoinSymbols.OpenInFull,
                label = stringResource(R.string.desktop_focus),
                shortcut = "Ctrl L",
                selected = tools.focusOpen,
                enabled = enabled,
                iconSize = 20.dp,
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
            if (playing != null) {
                BarRateColumn(playing = playing, actions = actions, modifier = Modifier.padding(start = 12.dp))
            } else {
                Spacer(Modifier.width((12f + DesktopRateGeometry.HEART).dp))
            }
            BarTitle(playing = playing, maxWidth = metrics.titleWidth, onOpenAlbum = actions.onOpenAlbum)
            BarCoverKey(
                coverUrl = playing?.coverUrl,
                panelOpen = tools.panelOpen,
                enabled = enabled,
                onClick = actions.onTogglePanel,
            )
        }
    }
}

// ------------------------------------------------------------------------------------------ left

/**
 * Now Playing's two rows (prototype .b3-ctl): the play key and NEXT, shuffle and repeat at the row's
 * end (YOI-153); below, PREVIOUS, the position, the wave and the length. The column is the wave's width and
 * [DesktopShellMetrics.BarTransportExtra] (no intrinsic measuring: the wave can't answer one).
 */
@Composable
private fun BarTransport(
    playing: DesktopNowPlaying?,
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    playMode: PlayMode,
    waveWidth: Dp,
    actions: DesktopBarActions,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val enabled = playing != null
    val isPlaying = playing?.isPlaying == true
    val duration = playing?.durationMs ?: 0L
    Column(modifier = Modifier.width(waveWidth + DesktopShellMetrics.BarTransportExtra)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(38.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarPlayKey(
                playing = isPlaying,
                enabled = enabled,
                onClick = {
                    haptics.performClick()
                    actions.onTogglePlayPause()
                },
            )
            Spacer(Modifier.width(2.dp))
            BarPlainKey(
                icon = rememberVectorPainter(YoinSymbols.SkipNextFilled),
                label = stringResource(R.string.np_cd_skip_next),
                enabled = enabled,
                tint = scheme.onSurface,
                onClick = {
                    haptics.performTick()
                    actions.onNext()
                },
            )
            Spacer(Modifier.weight(1f))
            // Shuffle and repeat, two keys (owner's YOI-18 sketch, YOI-153): each steps its own axis.
            BarModeKey(
                icon = rememberPlayModeSymbolPainter(SymbolPlayMode.Shuffle),
                label = stringResource(R.string.np_transport_shuffle),
                lit = playMode.shuffle,
                role = Role.Switch,
                tag = DesktopBarTags.SHUFFLE,
                shortcut = ShuffleShortcut,
                onClick = {
                    haptics.performTick()
                    actions.onSetPlayMode(playMode.withShuffle(!playMode.shuffle))
                },
            )
            Spacer(Modifier.width(2.dp))
            BarModeKey(
                icon = rememberPlayModeSymbolPainter(
                    if (playMode.repeatOne) SymbolPlayMode.RepeatOne else SymbolPlayMode.RepeatAll,
                ),
                label = stringResource(R.string.np_transport_repeat),
                state = stringResource(
                    when {
                        playMode.repeatOne -> R.string.np_transport_repeat_one
                        playMode.repeatOff -> R.string.np_transport_repeat_off
                        else -> R.string.np_transport_repeat_all
                    },
                ),
                lit = !playMode.repeatOff,
                struck = playMode.repeatOff,
                tag = DesktopBarTags.REPEAT,
                shortcut = RepeatShortcut,
                onClick = {
                    haptics.performTick()
                    // off → all → one → off, shuffle kept (as Ctrl R).
                    actions.onSetPlayMode(playMode.nextRepeat())
                },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarPlainKey(
                icon = rememberVectorPainter(YoinSymbols.SkipPreviousFilled),
                label = stringResource(R.string.np_cd_skip_previous),
                enabled = enabled,
                tint = scheme.onSurface,
                height = 26.dp,
                onClick = {
                    haptics.performTick()
                    actions.onPrevious()
                },
            )
            Spacer(Modifier.width(2.dp))
            val position = positionMs()
            val buffered = bufferedMs()
            BarTime(
                text = formatTrackDurationMs(if (duration > 0L) position.coerceIn(0L, duration) else 0L),
                textAlign = TextAlign.Start,
                modifier = Modifier.widthIn(min = 34.dp),
            )
            Spacer(Modifier.width(6.dp))
            WaveProgressBar(
                progress = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                buffered = if (duration > 0L) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                durationMs = duration,
                onSeek = actions.onSeek,
                isPlaying = isPlaying,
                // Always a visible track, a flat line while paused: the bar's room is darker than Now Playing's.
                trackColor = scheme.onSurfaceVariant.copy(alpha = 0.38f),
                bubbleAbove = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            BarTime(
                text = formatTrackDurationMs(duration),
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 30.dp),
            )
            Spacer(Modifier.width(2.dp))
        }
    }
}

/**
 * PLAY / PAUSE: a pill while playing, a circle while paused (Now Playing's morph, prototype
 * .b3-play); the width springs between the two and the symbol morphs.
 */
@Composable
private fun BarPlayKey(playing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val width by animateDpAsState(
        targetValue = if (playing) DesktopShellMetrics.BarPlayPillWidth else DesktopShellMetrics.BarPlaySize,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "desktopPlayWidth",
    )
    val veil by animateFloatAsState(
        targetValue = if (!enabled) 0f else if (pressed) 0.14f else if (hovered) 0.08f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "desktopPlayVeil",
    )
    val label = stringResource(if (playing) R.string.np_cd_transport_pause else R.string.np_cd_transport_play)
    val fg = scheme.onPrimary
    Box(
        modifier = Modifier
            .testTag(DesktopBarTags.PLAY)
            .size(width, DesktopShellMetrics.BarPlaySize)
            .clip(YoinShapeTokens.Full)
            .background(if (enabled) scheme.primary else scheme.primary.copy(alpha = 0.4f))
            .drawBehind { if (veil > 0f) drawRect(fg.copy(alpha = veil)) }
            .hoverable(source, enabled)
            .handPointer(enabled)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = rememberPlayPauseSymbolPainter(playing = playing),
            contentDescription = null,
            tint = if (enabled) fg else fg.copy(alpha = 0.6f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * A plain icon key in the bar (prototype .b3-i): no fill, a soft veil of the glyph's colour on hover
 * and press; [height] lets PREVIOUS stay as short as its row.
 */
@Composable
private fun BarPlainKey(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    width: Dp = 36.dp,
    height: Dp = 36.dp,
    iconSize: Dp = 20.dp,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val veil by animateFloatAsState(
        targetValue = if (!enabled) 0f else if (pressed) 0.14f else if (hovered) 0.08f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "desktopKeyVeil",
    )
    Box(
        modifier = Modifier
            .size(width, height)
            .clip(YoinShapeTokens.Full)
            .drawBehind { if (veil > 0f) drawRect(tint.copy(alpha = veil)) }
            .hoverable(source, enabled)
            .handPointer(enabled)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Shuffle or repeat (YOI-153): a bare 32dp symbol, `onSurfaceVariant` at rest, `primary` with a
 * 4dp dot under it while [lit] (the Mac app's keys), struck through while [struck] (repeat off, as
 * on the phone). Shuffle is a switch; repeat, three states, is a button that reads its [state] (its
 * tip shows the state).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarModeKey(
    icon: Painter,
    label: String,
    lit: Boolean,
    tag: String,
    shortcut: String,
    onClick: () -> Unit,
    role: Role = Role.Button,
    state: String? = null,
    struck: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val tint by animateColorAsState(
        targetValue = if (lit) scheme.primary else scheme.onSurfaceVariant,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopModeTint",
    )
    val dot by animateFloatAsState(
        targetValue = if (lit) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopModeDot",
    )
    val slash by animateFloatAsState(
        targetValue = if (struck) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopRepeatOff",
    )
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val veil by animateFloatAsState(
        targetValue = if (pressed) 0.14f else if (hovered) 0.08f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "desktopModeVeil",
    )
    BarTooltip(text = state ?: label, shortcut = shortcut) {
        Box(
            modifier = Modifier
                .testTag(tag)
                .size(BarModeKeySize)
                .clip(YoinShapeTokens.Full)
                .drawBehind { if (veil > 0f) drawRect(tint.copy(alpha = veil)) }
                .hoverable(source)
                .handPointer()
                .clickable(source, indication = null, role = role, onClick = onClick)
                .semantics {
                    contentDescription = label
                    if (role == Role.Switch) toggleableState = ToggleableState(lit)
                    state?.let { stateDescription = it }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp).repeatOffSlash(slash, tint),
            )
            if (dot > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = 10.dp + BarModeDotGap + BarModeDotSize / 2)
                        .size(BarModeDotSize)
                        .graphicsLayer { alpha = dot }
                        .background(tint, CircleShape),
                )
            }
        }
    }
}

private val BarModeKeySize = 32.dp
private val BarModeDotSize = 4.dp
private val BarModeDotGap = 2.dp

// The keys' chords (ShellShortcuts), as the bar's other keys show theirs.
private const val ShuffleShortcut = "Ctrl Alt S"
private const val RepeatShortcut = "Ctrl R"

@Composable
private fun BarTime(text: String, textAlign: TextAlign, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal)
            .withTabularFigures(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

/**
 * The speaker (a click mutes / unmutes) and a slim slider for the level (prototype .b3-vol). While
 * dragging, the slider follows the pointer; the system's steps take over again on release.
 */
@Composable
private fun BarVolume(volume: DesktopVolume, showSlider: Boolean, actions: DesktopBarActions) {
    val silent = volume.muted || volume.level <= 0f
    Row(
        modifier = Modifier.padding(start = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarPlainKey(
            icon = rememberVectorPainter(if (silent) YoinSymbols.VolumeMute else YoinSymbols.VolumeUp),
            label = stringResource(if (volume.muted) R.string.desktop_unmute else R.string.desktop_mute),
            enabled = volume.adjustable,
            tint = MaterialTheme.colorScheme.onSurface,
            onClick = actions.onToggleMute,
        )
        if (showSlider) {
            Spacer(Modifier.width(2.dp))
            var dragging by remember { mutableStateOf<Float?>(null) }
            val shown = dragging ?: if (volume.muted) 0f else volume.level
            BarVolumeSlider(
                value = shown,
                enabled = volume.adjustable,
                onChange = {
                    dragging = it
                    actions.onVolumeChange(it)
                },
                onDone = { dragging = null },
                modifier = Modifier.width(DesktopShellMetrics.BarVolumeSliderWidth),
            )
        }
    }
}

/**
 * A slim horizontal slider: a 4dp track filled to [value] in onSurfaceVariant; under the pointer
 * (hover) or while dragging the fill turns primary and a knob grows at its end.
 */
@Composable
private fun BarVolumeSlider(
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val knob by animateFloatAsState(
        targetValue = if (enabled && (hovered || dragging)) 1f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "desktopVolumeKnob",
    )
    val scheme = MaterialTheme.colorScheme
    val track = scheme.onSurface.copy(alpha = 0.14f)
    val idleFill = if (enabled) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = 0.38f)
    val activeFill = scheme.primary
    val label = stringResource(R.string.desktop_volume)
    Box(
        modifier = modifier
            .height(24.dp)
            .hoverable(source, enabled)
            .handPointer(enabled)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        change(target.coerceIn(0f, 1f))
                        done()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    change((down.position.x / size.width).coerceIn(0f, 1f))
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            change((c.position.x / size.width).coerceIn(0f, 1f))
                        }
                    } finally {
                        dragging = false
                        done()
                    }
                }
            }
            .drawBehind {
                val h = 4.dp.toPx()
                val y = size.height / 2
                val r = CornerRadius(h / 2)
                drawRoundRect(track, Offset(0f, y - h / 2), Size(size.width, h), r)
                val x = size.width * value.coerceIn(0f, 1f)
                val fill = lerp(idleFill, activeFill, knob)
                drawRoundRect(fill, Offset(0f, y - h / 2), Size(x, h), r)
                if (knob > 0.01f) {
                    val k = 6.dp.toPx()
                    drawCircle(fill, radius = k * knob, center = Offset(x.coerceIn(k, size.width - k), y))
                }
            },
    )
}

// ----------------------------------------------------------------------------------------- right

/**
 * The score ring stacked above the heart (prototype .b3-rate): the ring takes the hold-to-rate
 * gesture, the heart likes and, held, adds to a playlist. The hold is the song's own: a new song ends
 * it without a release.
 */
@Composable
private fun BarRateColumn(playing: DesktopNowPlaying, actions: DesktopBarActions, modifier: Modifier = Modifier) {
    val hold = remember(playing.songId) { DesktopRateHoldState() }
    val latestActions by rememberUpdatedState(actions)
    DesktopRateStack(
        score = playing.rating,
        liked = playing.isStarred,
        canLike = playing.canLike,
        canAddToPlaylist = playing.canAddToPlaylist,
        hold = hold,
        gestureKey = playing.songId,
        onToggleLike = { latestActions.onToggleFavorite() },
        onAddToPlaylist = { latestActions.onAddToPlaylist() },
        onRelease = { outcome ->
            when (outcome) {
                is DesktopRateOutcome.Rated -> latestActions.onRate(outcome.score)
                DesktopRateOutcome.Cleared -> latestActions.onClearRating()
                DesktopRateOutcome.Cancelled -> Unit
            }
        },
        onRingClick = { latestActions.onRingClick() },
        modifier = modifier,
    )
}

/**
 * The ring over the heart, with the ring's hold gesture and the rising bar, on its own so UI tests
 * can drive it. [onRelease] gets what a hold's release did; a click on the ring (let go before the
 * hold) is [onRingClick]. A click on the heart likes, a long-press on it is [onAddToPlaylist].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopRateStack(
    score: Float?,
    liked: Boolean,
    hold: DesktopRateHoldState,
    onToggleLike: () -> Unit,
    onRelease: (DesktopRateOutcome) -> Unit,
    modifier: Modifier = Modifier,
    canLike: Boolean = true,
    gestureKey: Any? = Unit,
    canAddToPlaylist: Boolean = false,
    onAddToPlaylist: () -> Unit = {},
    onRingClick: () -> Unit = {},
) {
    val rated = score != null
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val armed = animateFloatAsState(
        targetValue = if (hold.open && rated) 1f else 0f,
        animationSpec = if (reduced) {
            YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard)
        } else {
            YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive)
        },
        label = "desktopRingArmed",
    )
    val over = animateFloatAsState(
        targetValue = if (hold.open && hold.hit.clear) 1f else 0f,
        animationSpec = if (reduced) {
            YoinMotion.fastEffectsSpec(role = YoinMotionRole.Standard)
        } else {
            YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive)
        },
        label = "desktopRingOver",
    )
    val shown by animateFloatAsState(
        targetValue = if (hold.open) 1f else 0f,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive),
        label = "desktopRateBarShown",
    )
    Box(modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(DesktopRateGeometry.RING_GAP.dp),
        ) {
            val ringTip = if (rated) {
                stringResource(R.string.desktop_bar_score, ratingLabel(score).orEmpty())
            } else {
                stringResource(R.string.desktop_bar_not_rated)
            }
            // The tip answers the mouse's hover only, never mid-hold, and the finger's long-press is
            // the hold's. The tooltip's own input stays off for good: toggling it rebuilds the anchor
            // and would end the gesture the ring is running.
            val tip = rememberTooltipState()
            val ringSource = remember { MutableInteractionSource() }
            val ringHovered by ringSource.collectIsHoveredAsState()
            LaunchedEffect(ringHovered, hold.open) {
                if (ringHovered && !hold.open) {
                    delay(RingTipDelayMs)
                    tip.show()
                } else {
                    tip.dismiss()
                }
            }
            BarTooltip(text = ringTip, state = tip, enableUserInput = false) {
                BarHoldRing(
                    source = ringSource,
                    score = score,
                    armed = armed,
                    over = over,
                    morphs = !reduced,
                    hold = hold,
                    gestureKey = gestureKey,
                    onRelease = onRelease,
                    onClick = onRingClick,
                )
            }
            BarHeart(
                liked = liked,
                canLike = canLike,
                canAddToPlaylist = canAddToPlaylist,
                gestureKey = gestureKey,
                onToggle = onToggleLike,
                onAddToPlaylist = onAddToPlaylist,
            )
        }
        // The rising bar and its label, anchored at the ring's top centre (they take no room in the bar).
        if (shown > 0.01f) {
            val hit = hold.hit
            val value = when {
                hit.clear -> null
                hit.inBar -> hit.draft
                else -> score
            }
            Box(modifier = Modifier.align(Alignment.TopCenter)) {
                Box(
                    modifier = Modifier
                        .testTag(DesktopBarTags.RATE_BAR)
                        .floatAbove(DesktopRateGeometry.BAR_GAP.dp)
                        .graphicsLayer {
                            alpha = shown.coerceIn(0f, 1f)
                            scaleY = 0.6f + 0.4f * shown
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .shadow(14.dp, YoinShapeTokens.Full, clip = false),
                ) {
                    RisingRatingBar(value = value)
                }
                val label = stringResource(
                    when {
                        hit.clear -> R.string.desktop_rate_release_clear
                        hit.inBar -> R.string.desktop_rate_release
                        else -> R.string.desktop_rate_drag_up
                    },
                )
                Box(
                    modifier = Modifier
                        .testTag(DesktopBarTags.RATE_LABEL)
                        .floatAbove((DesktopRateGeometry.BAR_GAP + DesktopRateGeometry.BAR_HEIGHT + 6f).dp)
                        .graphicsLayer { alpha = shown.coerceIn(0f, 1f) }
                        .semantics { contentDescription = label }
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.inverseSurface)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = label,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        maxLines = 1,
                        softWrap = false,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
    }
}

/** How long the pointer rests on the ring before its tip shows (the platform's hover tooltips' pace). */
private const val RingTipDelayMs = 500L

// The panel arrow's chord (ShellShortcuts), as the bar's other keys show theirs.
private const val PanelShortcut = "Ctrl ⇧ P"

/** Lays the content out of the flow: centred on this point, its bottom [above] above it. */
private fun Modifier.floatAbove(above: Dp): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints())
    layout(0, 0) { placeable.place(-placeable.width / 2, -above.roundToPx() - placeable.height) }
}

/**
 * The bar that rises while the heart is held: Now Playing's column bar (track, capsule fill, two-tone
 * number), 48 × 168dp, read-only — the held pointer sets it. The number is bold and rides the fill's
 * top once the score passes 8. Light: primaryContainer's track; dark: the classic T30 wash.
 */
@Composable
private fun RisingRatingBar(value: Float?) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val track = if (dark) lerp(scheme.onPrimary, scheme.surfaceContainerLowest, 0.38f) else scheme.primaryContainer
    val fraction = animateFloatAsState(
        targetValue = ratingFillFraction(value),
        animationSpec = YoinMotion.spatialSpring(),
        label = "desktopRateFill",
    )
    val label = ratingLabel(value)
    val lastLabel = remember { mutableStateOf("") }
    SideEffect { if (label != null) lastLabel.value = label }
    val labelAlpha by animateFloatAsState(
        targetValue = if (label != null) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopRateLabelAlpha",
    )
    Box(
        modifier = Modifier
            .height(DesktopRateGeometry.BAR_HEIGHT.dp)
            .columnBarTrack(isVertical = true, color = track, thickness = DesktopRateGeometry.BAR_WIDTH.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val f = { fraction.value }
        ColumnBarFill(fraction = f, isVertical = true, color = scheme.primary)
        ColumnBarLabel(
            fraction = f,
            isVertical = true,
            trackContentColor = scheme.onSurfaceVariant.copy(alpha = labelAlpha),
            fillContentColor = scheme.onPrimary.copy(alpha = labelAlpha),
            ridesFill = true,
        ) { color ->
            Text(
                text = label ?: lastLabel.value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold).withTabularFigures(),
                color = color,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * The score ring (prototype .b3-ring): a 28dp track with the score's arc in primary and the number
 * inside; unrated, a dashed ring. It takes the hold-to-rate gesture: a click (let go before
 * [DesktopRateGeometry.HOLD_MS]) is [onClick]; held, it opens [hold] and the pointer (mouse or
 * finger) drives it until release. While a rated song's ring is held ([armed]) it becomes Now
 * Playing's clear button in place — circle → rounded square in an error tint with a bin; with the
 * pointer or finger back on it ([over]) it swells 14 %, fills with error and morphs on into a 9-sided
 * cookie. It never moves: the pointer node keeps its size and place — a scaled layer would scale the
 * drag's coordinates — and only the faces inside swell. Progress is read in draw and layer blocks.
 */
@Composable
private fun BarHoldRing(
    source: MutableInteractionSource,
    score: Float?,
    armed: State<Float>,
    over: State<Float>,
    morphs: Boolean,
    hold: DesktopRateHoldState,
    gestureKey: Any?,
    onRelease: (DesktopRateOutcome) -> Unit,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ringColors = ScoreRingColors.onSurface()
    val square = lerp(scheme.surfaceContainerHigh, scheme.error, 0.22f)
    val hot = scheme.error
    val shape = remember(armed, over, morphs) { ClearMorphShape(armed, over, morphs) }
    val hovered by source.collectIsHoveredAsState()
    val haptics = rememberYoinHaptics()
    val release by rememberUpdatedState(onRelease)
    val click by rememberUpdatedState(onClick)
    val isRated by rememberUpdatedState(score != null)
    val state = ratingLabel(score)?.let { stringResource(R.string.cmp_rating_state, it) }
        ?: stringResource(R.string.cmp_rating_state_unrated)
    val clearLabel = stringResource(R.string.cmp_rating_clear)
    Box(
        modifier = Modifier
            .testTag(DesktopBarTags.RING)
            .size(DesktopRateGeometry.RING.dp)
            .semantics {
                role = Role.Button
                stateDescription = state
                onClick {
                    click()
                    true
                }
                // The hold is a drag: TalkBack and Switch Access get the clear as an action.
                if (score != null) {
                    customActions = listOf(
                        CustomAccessibilityAction(clearLabel) {
                            release(DesktopRateOutcome.Cleared)
                            true
                        },
                    )
                }
            }
            .hoverable(source)
            .handPointer()
            .pointerInput(gestureKey, hold) {
                coroutineScope {
                    val scope = this
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // A mouse's right or middle button is not a click or a hold. A press with no
                        // button reported (injected input, `adb shell input mouse`) counts as primary.
                        if (isSecondaryMousePress(down.type, currentEvent.buttons)) return@awaitEachGesture
                        down.consume()
                        var opened = false
                        var lifted = false
                        var last = down.position
                        fun hitAt(): Pair<Float, Float> = last.x / density to last.y / density
                        val timer = scope.launch {
                            delay(DesktopRateGeometry.HOLD_MS)
                            opened = true
                            haptics.performLongPress()
                            val (x, y) = hitAt()
                            hold.start(x, y, isRated)
                        }
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                last = change.position
                                if (opened) {
                                    val before = hold.hit
                                    val (x, y) = hitAt()
                                    hold.move(x, y)
                                    val now = hold.hit
                                    when {
                                        now.clear && !before.clear -> haptics.performThreshold()
                                        !now.clear && before.clear -> haptics.performLightTick()
                                        now.draft != null && now.draft != before.draft -> haptics.performSegmentTick()
                                    }
                                }
                                if (!change.pressed) {
                                    lifted = true
                                    break
                                }
                            }
                        } finally {
                            timer.cancel()
                            // Taken away mid-hold (the song changed, the pointer was cancelled): no release.
                            if (opened && !lifted) hold.cancel()
                        }
                        when {
                            opened && lifted -> {
                                val outcome = hold.release()
                                if (outcome is DesktopRateOutcome.Cleared) haptics.performConfirm()
                                release(outcome)
                            }
                            // A click: let go on the ring before the hold opened.
                            !opened && lifted &&
                                last.x in 0f..size.width.toFloat() && last.y in 0f..size.height.toFloat() -> {
                                haptics.performTick()
                                click()
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val s = 1f + if (morphs) 0.14f * over.value else 0f
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center,
        ) {
            // The ring face.
            Canvas(Modifier.matchParentSize().graphicsLayer { alpha = 1f - armed.value.coerceIn(0f, 1f) }) {
                if (hovered) drawCircle(scheme.onSurface.copy(alpha = 0.08f))
                drawScoreRing(score, ringColors)
            }
            if (score != null) {
                Text(
                    text = ratingLabel(score).orEmpty(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                    ).withTabularFigures(),
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .graphicsLayer { alpha = 1f - armed.value.coerceIn(0f, 1f) }
                        .clearAndSetSemantics {},
                )
                // The clear face.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val a = armed.value.coerceIn(0f, 1f)
                            alpha = a
                            if (morphs) {
                                val s = 0.6f + 0.4f * a
                                scaleX = s
                                scaleY = s
                                rotationZ = -30f * (1f - a)
                            }
                        }
                        .drawBehind {
                            if (armed.value <= 0.002f) return@drawBehind
                            drawOutline(
                                shape.createOutline(size, layoutDirection, this),
                                lerp(square, hot, over.value.coerceIn(0f, 1f)),
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YoinSymbols.Delete,
                        contentDescription = null,
                        tint = scheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Icon(
                        imageVector = YoinSymbols.Delete,
                        contentDescription = null,
                        tint = scheme.onError,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { alpha = over.value.coerceIn(0f, 1f) },
                    )
                }
            }
        }
    }
}

/**
 * Circle → rounded square (armed) → 9-sided cookie (pointer on it), Now Playing's RatingClearSlot
 * morph. [morphs] false (reduced motion): the rounded square throughout.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class ClearMorphShape(
    private val armed: State<Float>,
    private val over: State<Float>,
    private val morphs: Boolean,
) : Shape {
    private val toSquare = Morph(MaterialShapes.Circle, MaterialShapes.Square)
    private val toCookie = Morph(MaterialShapes.Square, MaterialShapes.Cookie9Sided)

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val o = if (morphs) over.value.coerceIn(0f, 1f) else 0f
        val path = if (o > 0.001f) {
            toCookie.toPath(o)
        } else {
            toSquare.toPath(if (morphs) armed.value.coerceIn(0f, 1f) else 1f)
        }.asComposePath()
        path.transform(Matrix().apply { scale(size.width, size.height, 1f) })
        return Outline.Generic(path)
    }
}

/**
 * The heart (prototype .b3-heart): 28dp on a round back, filled in the vivid tertiary when liked. A
 * click likes; held [DesktopRateGeometry.HOLD_MS] (touch or mouse) it puts the song into a playlist —
 * [onAddToPlaylist], Now Playing's heart long-press and the same picker. Without [canAddToPlaylist]
 * (the account can't write playlists) a hold does nothing — and still doesn't like. A hold that
 * slides off the heart before then does neither.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarHeart(
    liked: Boolean,
    canLike: Boolean,
    canAddToPlaylist: Boolean,
    gestureKey: Any?,
    onToggle: () -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val haptics = rememberYoinHaptics()
    // Liked: the vivid tertiary (prototype --vivid: tertiary in dark, the bright tertiaryContainer in light).
    val bg by animateColorAsState(
        targetValue = when {
            !liked -> scheme.onSurface.copy(alpha = 0.10f)
            dark -> scheme.tertiary
            else -> scheme.tertiaryContainer
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopHeartBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            !liked -> scheme.onSurfaceVariant
            dark -> scheme.onTertiary
            else -> scheme.onTertiaryContainer
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopHeartFg",
    )
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive),
        label = "desktopHeartPressed",
    )
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val toggle by rememberUpdatedState(onToggle)
    val addToPlaylist by rememberUpdatedState(onAddToPlaylist)
    val likeEnabled by rememberUpdatedState(canLike)
    val addEnabled by rememberUpdatedState(canAddToPlaylist)
    val label = stringResource(
        when {
            canAddToPlaylist && liked -> R.string.desktop_bar_unlike_hold
            canAddToPlaylist -> R.string.desktop_bar_like_hold
            liked -> R.string.desktop_bar_unlike
            else -> R.string.desktop_bar_like
        },
    )
    val addLabel = stringResource(R.string.detail_menu_add_to_playlist)
    // D8: the heart's tip on a mouse's hover, as the ring's (its words were only read aloud); never mid-press, and
    // the tooltip's own input stays off so a finger's long-press stays the playlist's.
    val tip = rememberTooltipState()
    LaunchedEffect(hovered, pressed) {
        if (hovered && !pressed) {
            delay(RingTipDelayMs)
            tip.show()
        } else {
            tip.dismiss()
        }
    }
    BarTooltip(text = label, state = tip, enableUserInput = false) {
        Box(
            modifier = Modifier
                .testTag(DesktopBarTags.HEART)
                .size(DesktopRateGeometry.HEART.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                    if (canLike) {
                        onClick {
                            toggle()
                            true
                        }
                    }
                    if (canAddToPlaylist) {
                        onLongClick(label = addLabel) {
                            addToPlaylist()
                            true
                        }
                    }
                }
                .hoverable(source)
                .handPointer()
                .pointerInput(gestureKey) {
                    coroutineScope {
                        val scope = this
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            // A mouse's right or middle button is not a like or a hold (see the ring).
                            if (isSecondaryMousePress(down.type, currentEvent.buttons)) return@awaitEachGesture
                            down.consume()
                            pressed = true
                            var held = false
                            var lifted = false
                            var last = down.position
                            val slop = viewConfiguration.touchSlop
                            fun onHeart() = last.x in -slop..size.width + slop && last.y in -slop..size.height + slop
                            val timer = scope.launch {
                                delay(DesktopRateGeometry.HOLD_MS)
                                held = true
                                pressed = false
                                if (addEnabled) {
                                    haptics.performLongPress()
                                    addToPlaylist()
                                }
                            }
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    last = change.position
                                    // Slid off before the hold: neither a like nor a playlist.
                                    if (!held && !onHeart()) timer.cancel()
                                    if (!change.pressed) {
                                        lifted = true
                                        break
                                    }
                                }
                            } finally {
                                timer.cancel()
                                pressed = false
                            }
                            // A click: let go on the heart before the hold.
                            if (!held && lifted && likeEnabled &&
                                last.x in 0f..size.width.toFloat() && last.y in 0f..size.height.toFloat()
                            ) {
                                haptics.performClick()
                                toggle()
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val s = 1f - 0.08f * press
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(bg)
                    .drawBehind { if (hovered) drawRect(fg.copy(alpha = 0.08f)) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberFavoriteSymbolPainter(liked),
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * A mouse press on another button than the primary one (a right or middle click): the heart neither
 * likes nor holds on it. A press that reports no button at all — `adb shell input mouse` injects
 * buttonState 0 — is taken as primary.
 */
internal fun isSecondaryMousePress(type: PointerType, buttons: PointerButtons): Boolean =
    type == PointerType.Mouse && buttons.areAnyPressed && !buttons.isPrimaryPressed

/** Title and artist, right-aligned (prototype .b3-id); a click opens the song's album. */
@Composable
private fun BarTitle(playing: DesktopNowPlaying?, maxWidth: Dp, onOpenAlbum: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val openable = playing?.canOpenAlbum == true
    Column(
        modifier = Modifier
            .testTag(DesktopBarTags.TITLE)
            .padding(horizontal = 12.dp)
            .widthIn(max = maxWidth)
            .then(
                if (openable) {
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .handPointer()
                        .clickable(onClick = onOpenAlbum)
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.End,
    ) {
        if (playing == null) {
            Text(
                text = stringResource(R.string.np_empty_nothing_playing),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
            return@Column
        }
        BarTitleLine(text = playing.title, label = "desktopBarTitle") { title ->
            Text(
                text = title,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
        BarTitleLine(text = playing.artist, label = "desktopBarArtist") { artist ->
            Text(
                text = artist,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
            )
        }
    }
}

/**
 * One line of [BarTitle] through a song change: the old words go, then the new ones come, and the line's width
 * glides, so the keys before it do too. Where the line is still narrower than its words, their first letters come
 * out of a soft edge ([BarTitleCut]). Both lines change alike; one that stays the same (the next song of an album)
 * doesn't move.
 */
@Composable
private fun BarTitleLine(text: String, label: String, content: @Composable (String) -> Unit) {
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    // Reduced motion: the width changes at once, but only when the old words are gone: sooner would cut them.
    val width = if (reduced) snap(delayMillis = BarTitleSwapMs / 2) else YoinMotion.defaultSpatialSpec<IntSize>(role = YoinMotionRole.Standard)
    val cut = remember { BarTitleCut() }
    AnimatedContent(
        targetState = text,
        modifier = Modifier.drawWithContent { with(cut) { drawSoftened() } },
        transitionSpec = {
            YoinMotion.outThenIn(BarTitleSwapMs).using(
                SizeTransform { before, after ->
                    cut.between(before.width, after.width)
                    width
                },
            )
        },
        contentAlignment = Alignment.CenterEnd,
        label = label,
    ) { shown -> content(shown) }
}

/** As long as the effects spring's cross-fade was. */
private const val BarTitleSwapMs = 160

/** The most of the line's leading edge that fades while it cuts its words. */
private val BarTitleCutFade = 16.dp

/** How much wider than the cut the fade is: only a little wider, it reads as a slice through the letter. */
private const val BarTitleCutSoftness = 5f

/** Clear to full along one pixel, eased at both ends; drawn stretched to the edge's width. */
private val BarTitleCutBrush = Brush.horizontalGradient(
    colors = listOf(0f, 0.104f, 0.352f, 0.648f, 0.896f, 1f).map { Color.Black.copy(alpha = it) },
    startX = 0f,
    endX = 1f,
)

/** The soft leading edge of a [BarTitleLine] on its way from one text's width to the other's; none at rest. */
private class BarTitleCut {
    private var narrow = 0
    private var wide = 0
    private val layer = Paint()

    /** Told when the line is measured, so the same frame's drawing knows it. */
    fun between(before: Int, after: Int) {
        narrow = min(before, after)
        wide = max(before, after)
    }

    fun ContentDrawScope.drawSoftened() {
        val fade = barTitleCutFade(size.width, narrow, wide, BarTitleCutFade.toPx())
        if (fade <= 0f) {
            drawContent()
            return
        }
        drawContext.canvas.withSaveLayer(size.toRect(), layer) {
            drawContent()
            val rtl = layoutDirection == LayoutDirection.Rtl
            withTransform({
                translate(left = if (rtl) size.width else 0f)
                scale(scaleX = if (rtl) -fade else fade, scaleY = 1f, pivot = Offset.Zero)
            }) {
                drawRect(BarTitleCutBrush, size = Size(1f, size.height), blendMode = BlendMode.DstIn)
            }
        }
    }
}

/**
 * How much of a line [width] wide fades at its leading edge, between texts [narrow] and [wide]:
 * [BarTitleCutSoftness] times what is cut off the wide one, so the last letter still comes up softly and the edge is
 * gone once it is out, but never into the narrow one, which is whole.
 */
internal fun barTitleCutFade(width: Float, narrow: Int, wide: Int, most: Float): Float = when {
    wide == narrow -> 0f
    // Narrower than both (the change was interrupted): both are cut.
    width < narrow -> BarTitleCutSoftness * (narrow - width)
    else -> min(width - narrow, BarTitleCutSoftness * (wide - width))
}.coerceIn(0f, most)

/**
 * The cover and the arrow at the bar's far right (prototype .b3-cvb): a click opens or closes the Now
 * Playing panel; the arrow points left while it is closed and turns to point right once it is open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarCoverKey(coverUrl: String?, panelOpen: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val coverScale by animateFloatAsState(
        targetValue = if (hovered) 1.04f else 1f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "desktopCoverHover",
    )
    val turn by animateFloatAsState(
        targetValue = if (panelOpen) 180f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "desktopArrowTurn",
    )
    val nudge by animateFloatAsState(
        targetValue = if (hovered) (if (panelOpen) 2f else -2f) else 0f,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Standard),
        label = "desktopArrowNudge",
    )
    val arrow by animateColorAsState(
        targetValue = when {
            panelOpen -> scheme.primary
            hovered -> scheme.onSurface
            else -> scheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "desktopArrowColor",
    )
    val label = stringResource(if (panelOpen) R.string.desktop_bar_panel_close else R.string.desktop_bar_panel_open)
    BarTooltip(text = label, shortcut = PanelShortcut) {
        Row(
            modifier = Modifier
                .testTag(DesktopBarTags.COVER)
                .clip(RoundedCornerShape(10.dp))
                .hoverable(source, enabled)
                .handPointer(enabled)
                .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveMediaArtwork(
                model = coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(DesktopShellMetrics.BarCoverSize)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    },
                shape = RoundedCornerShape(8.dp),
                fallbackIcon = YoinSymbols.MusicNote,
                tonalElevation = 0.dp,
                requestSizePx = 168,
                // The same change of song looks the same back and forth, whether the cover is still in memory or not.
                fadeCached = true,
            )
            Box(
                modifier = Modifier.size(22.dp, DesktopShellMetrics.BarCoverSize),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YoinSymbols.ChevronLeft,
                    contentDescription = null,
                    tint = arrow,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer {
                            rotationZ = turn
                            translationX = nudge.dp.toPx()
                        },
                )
            }
        }
    }
}

/**
 * A plain tooltip above its anchor (hover with a mouse, long-press with a finger); [enableUserInput]
 * false stops it answering either (the ring mid-hold).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarTooltip(
    text: String,
    state: TooltipState? = null,
    enableUserInput: Boolean = true,
    // A key chord beside the label, its own Text node (no glyph separator joining them).
    shortcut: String? = null,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            PlainTooltip {
                if (shortcut == null) {
                    Text(text)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(text)
                        Text(shortcut, modifier = Modifier.alpha(0.72f))
                    }
                }
            }
        },
        state = state ?: rememberTooltipState(),
        enableUserInput = enableUserInput,
    ) { content() }
}

/** A round 40dp key of the bar's (and the rail's) with its tooltip; lit when [selected]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarTool(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
    shortcut: String? = null,
    iconSize: Dp = 22.dp,
) {
    val scheme = MaterialTheme.colorScheme
    BarTooltip(text = label, shortcut = shortcut) {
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
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(iconSize))
        }
    }
}
