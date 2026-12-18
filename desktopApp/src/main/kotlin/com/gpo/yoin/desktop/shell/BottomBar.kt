package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.LibraryMembership
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.component.RatingColumnBar
import com.gpo.yoin.desktop.ported.component.WaveProgressBar
import com.gpo.yoin.desktop.ported.component.formatTrackDuration
import com.gpo.yoin.desktop.ported.component.ratingLabel
import com.gpo.yoin.desktop.ported.component.ratingSemantics
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.a11y_not_rated
import com.gpo.yoin.desktop.res.bar_score_name
import com.gpo.yoin.desktop.res.bar_score_name_unrated
import com.gpo.yoin.desktop.res.a11y_position
import com.gpo.yoin.desktop.res.a11y_position_value
import com.gpo.yoin.desktop.res.kc_space
import com.gpo.yoin.desktop.res.menu_clear_score
import com.gpo.yoin.desktop.res.sc_add_to_playlist
import com.gpo.yoin.desktop.theme.LocalYoinDark
import com.gpo.yoin.desktop.res.bar_devices
import com.gpo.yoin.desktop.res.bar_focus
import com.gpo.yoin.desktop.res.bar_heart_menu_hint
import com.gpo.yoin.desktop.res.bar_heart_menu_hint_win
import com.gpo.yoin.desktop.res.bar_like
import com.gpo.yoin.desktop.res.bar_unlike
import com.gpo.yoin.desktop.res.bar_library_add
import com.gpo.yoin.desktop.res.bar_library_added
import com.gpo.yoin.desktop.res.bar_library_pending
import com.gpo.yoin.desktop.res.bar_mode_repeat_all
import com.gpo.yoin.desktop.res.bar_mode_repeat_off
import com.gpo.yoin.desktop.res.bar_mode_repeat_one
import com.gpo.yoin.desktop.res.bar_mode_shuffle
import com.gpo.yoin.desktop.res.bar_mode_shuffle_repeat_one
import com.gpo.yoin.desktop.res.bar_mute
import com.gpo.yoin.desktop.res.bar_next
import com.gpo.yoin.desktop.res.bar_not_rated
import com.gpo.yoin.desktop.res.bar_note
import com.gpo.yoin.desktop.res.bar_panel_close
import com.gpo.yoin.desktop.res.bar_panel_open
import com.gpo.yoin.desktop.res.bar_pause_pill
import com.gpo.yoin.desktop.res.bar_play_mode
import com.gpo.yoin.desktop.res.bar_play_pill
import com.gpo.yoin.desktop.res.bar_previous
import com.gpo.yoin.desktop.res.bar_queue
import com.gpo.yoin.desktop.res.bar_ring_hint
import com.gpo.yoin.desktop.res.bar_score
import com.gpo.yoin.desktop.res.text_with_state
import com.gpo.yoin.desktop.res.bar_unmute
import com.gpo.yoin.desktop.res.bar_volume
import com.gpo.yoin.desktop.res.bar_volume_apple_music
import com.gpo.yoin.desktop.res.nothing_playing
import com.gpo.yoin.desktop.res.rate_drag_up
import com.gpo.yoin.desktop.res.rate_release
import com.gpo.yoin.desktop.res.rate_release_clear
import com.gpo.yoin.desktop.res.snack_rating_cleared
import com.gpo.yoin.desktop.res.snack_rating_restored
import com.gpo.yoin.desktop.res.snack_undo
import com.gpo.yoin.symbols.SymbolPlayMode
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberFavoriteSymbolPainter
import com.gpo.yoin.symbols.rememberPlayModeSymbolPainter
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import com.gpo.yoin.desktop.app.latencyMark
import com.gpo.yoin.desktop.app.latencyTarget

/** The playback position now, ticking while playing (the player samples it; the UI extrapolates). */
@Composable
fun rememberPositionMs(s: DesktopPlaybackState): Long {
    val pos by rememberPositionState(s)
    return pos
}

/**
 * [rememberPositionMs] as a state driven directly from [playback] inside [produceState] (YOI-61 phase 4): readers
 * that only need a derived value (Focus's and LyricsTab's current line through `derivedStateOf`) recompose 0 times/s
 * on both the player's 4 Hz position samples and the UI's 5 Hz extrapolation ticks.
 */
@Composable
fun rememberPositionState(playback: StateFlow<DesktopPlaybackState>): androidx.compose.runtime.State<Long> =
    produceState(playback.value.positionMs, playback) {
        playback.collectLatest { s ->
            value = s.positionMs
            while (s.isPlaying) {
                value = (s.positionMs + (System.nanoTime() / 1_000_000 - s.positionSampledAtMs)).coerceAtMost(s.durationMs ?: Long.MAX_VALUE)
                delay(200)
            }
        }
    }

/**
 * [rememberPositionMs] as a state, for a reader that only needs what it implies (Focus's current lyric line through
 * `derivedStateOf`), so the 5 Hz tick doesn't recompose it (YOI-61 phase 3).
 */
@Composable
fun rememberPositionState(s: DesktopPlaybackState): androidx.compose.runtime.State<Long> =
    produceState(s.positionMs, s) {
        value = s.positionMs
        while (s.isPlaying) {
            value = (s.positionMs + (System.nanoTime() / 1_000_000 - s.positionSampledAtMs)).coerceAtMost(s.durationMs ?: Long.MAX_VALUE)
            delay(200)
        }
    }

/** Test tags for the bar's pieces (UI tests and screenshots). */
object BarTags {
    const val BAR = "bar"
    const val PLAY = "bar.play"
    const val HEART = "bar.heart"
    const val RING = "bar.ring"
    const val RATE_BAR = "bar.rateBar"
    const val RATE_LABEL = "bar.rateLabel"
    const val COVER = "bar.cover"
    const val TITLE = "bar.title"
}

/**
 * The bottom bar, bar v3e (owner 2026-12-04, YOI-18; prototype desktop.js dkBar3): a 72 dp room framed
 * 8 dp in from the window's sides and bottom. Left, Now Playing's two rows — [play pill][Next] … [play
 * mode] over [Previous] 0:36 ~~~ 4:07 — then the volume. Right: Focus · Queue · Devices · Note, the
 * score ring stacked above the heart (hold the ring to rate, [RateHoldState]; hold the heart to add to a playlist), the title and artist
 * right-aligned, the cover and the arrow that opens / closes the panel.
 *
 * [translucent]: Focus's copy, over the aurora.
 */
/** The subset of [DesktopPlaybackState] that [BottomBar] renders outside the progress wave (excludes 4 Hz positionMs). */
private data class BarPlaybackSlice(
    val current: com.gpo.yoin.desktop.player.DesktopTrack?,
    val isPlaying: Boolean,
    val playMode: PlayMode,
    val durationMs: Long?,
    val volume: Float,
    val playingOn: String?,
)

private fun DesktopPlaybackState.barSlice() = BarPlaybackSlice(current, isPlaying, playMode, durationMs, volume, playingOn)

@Composable
fun BottomBar(app: YoinApp, m: ShellLayout.Metrics, modifier: Modifier = Modifier, translucent: Boolean = false) {
    // Counted always (an atomic increment): verifies 0 recompositions/s during playback ticks and unrelated store writes.
    androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("bar") }
    // YOI-61 phase 4: exclude 4 Hz positionMs/positionSampledAtMs from BottomBar's playback slice and narrow store &
    // heart subscriptions so only TransportProgressRow recomposes while a song plays (BottomBar: 0.0 recompositions/s).
    val s by remember(app) { app.playback.map { it.barSlice() }.distinctUntilChanged() }
        .collectAsState(app.playback.value.barSlice())
    val item = remember(s.current) { s.current?.let(app::itemFor) }
    val itemKey = item?.key
    val accountKind by remember(app) { app.store.data.map { it.activeAccount?.kind }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.activeAccount?.kind)
    val trackScore by remember(app, itemKey) { app.store.data.map { d -> itemKey?.let { d.ratings[it] } }.distinctUntilChanged() }
        .collectAsState(itemKey?.let { app.store.data.value.ratings[it] })
    val trackHeart by remember(app, item) {
        app.marks.hearts.map { hearts -> item?.let { app.marks.heartOf(it, hearts) } ?: Heart.None }.distinctUntilChanged()
    }.collectAsState(item?.let { app.marks.heartOf(it, app.marks.hearts.value) } ?: Heart.None)
    val dur = s.durationMs ?: item?.track?.durationMs ?: 0L
    val room = MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        modifier.fillMaxWidth().height(ShellLayout.BAR_BAND.dp)
            .padding(start = ShellLayout.BAR_FRAME.dp, end = ShellLayout.BAR_FRAME.dp, top = ShellLayout.BAR_FRAME.dp, bottom = ShellLayout.BAR_FRAME.dp),
    ) {
        Row(
            // No clip: the rating bar rises out of the room, over the page.
            Modifier.testTag(BarTags.BAR).fillMaxSize()
                .background(if (translucent) room.copy(alpha = 0.6f) else room, BarShape)
                .padding(start = ShellLayout.BAR_START.dp, end = ShellLayout.BAR_END.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportColumn(app, s, dur, m.waveWidth.dp)
            VolumeControl(app, s, m.barVolumeSlider)
            Spacer(Modifier.weight(1f).widthIn(min = 12.dp))
            RoundKey(YoinSymbols.OpenInFull, stringResource(Res.string.bar_focus), { app.focusMode = !app.focusMode }, keys = "$CMD L", tipAbove = true, size = ToolKey, iconSize = 20.dp)
            RoundKey(
                YoinSymbols.Queue, stringResource(Res.string.bar_queue), { app.togglePopover(Popover.Queue()) },
                selected = app.popover is Popover.Queue, tipAbove = true, size = ToolKey, iconSize = 22.dp, fire = ClickFire.Press,
                modifier = Modifier.popAnchor(app, Anchors.QUEUE).latencyTarget("queue"),
            )
            // Apple Music plays on this Mac only (prototype: no Devices key for an Apple Music account).
            if (accountKind != com.gpo.yoin.desktop.data.AccountKind.APPLE_MUSIC) {
                RoundKey(
                    YoinSymbols.Devices, s.playingOn?.let { stringResource(Res.string.text_with_state, stringResource(Res.string.bar_devices), it) } ?: stringResource(Res.string.bar_devices), { app.togglePopover(Popover.Devices()) },
                    selected = app.popover is Popover.Devices, tipAbove = true, size = ToolKey, iconSize = 22.dp, fire = ClickFire.Press,
                    modifier = Modifier.popAnchor(app, Anchors.DEVICES),
                )
            }
            RoundKey(
                YoinSymbols.EditNote, stringResource(Res.string.bar_note), { app.writeNoteNow() }, keys = "$CMD N",
                tipAbove = true, enabled = item != null, size = ToolKey, iconSize = 22.dp,
            )
            if (item != null) {
                RateColumn(app, item, trackScore, trackHeart, Modifier.padding(start = 12.dp))
            } else {
                Spacer(Modifier.width((12 + RateGeometry.HEART).dp))
            }
            TitleBlock(app, item, m.barTitleWidth.dp)
            CoverKey(app, item?.track?.coverUrl, m.panelOpen)
        }
    }
}

private val BarShape = RoundedCornerShape(20.dp)
private val ToolKey = ShellLayout.BAR_TOOL_KEY.dp

// ------------------------------------------------------------------------------------------ left

/**
 * Now Playing's two rows (prototype .b3-ctl): the play pill and Next, the play-mode key at the row's
 * end; below, Previous, the position, the wave and the length.
 */
@Composable
private fun TransportColumn(app: YoinApp, s: BarPlaybackSlice, dur: Long, waveWidth: Dp) {
    val enabled = s.current != null
    val on = MaterialTheme.colorScheme.onSurface
    Column(Modifier.width(IntrinsicSize.Max)) {
        Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayKey(s.isPlaying, enabled) { app.togglePlay() }
            Spacer(Modifier.width(2.dp))
            BarKey(
                rememberVectorPainter(YoinSymbols.SkipNextFilled), stringResource(Res.string.bar_next), { app.player.next() },
                keys = "$CMD →", enabled = enabled, tint = on, modifier = Modifier.latencyTarget("next"),
            )
            Spacer(Modifier.weight(1f))
            PlayModeKey(s.playMode) { app.cyclePlayMode() }
        }
        Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
            BarKey(
                rememberVectorPainter(YoinSymbols.SkipPreviousFilled), stringResource(Res.string.bar_previous), { app.player.previous() },
                keys = "$CMD ←", enabled = enabled, tint = on, height = 26.dp,
            )
            Spacer(Modifier.width(2.dp))
            TransportProgressRow(app, s.isPlaying, dur, waveWidth)
        }
    }
}

/**
 * Leaf composable that owns the 4 Hz / 5 Hz position tick so only the elapsed timestamp and [WaveProgressBar]
 * recompose while a song plays (YOI-61 phase 4).
 */
@Composable
private fun TransportProgressRow(app: YoinApp, isPlaying: Boolean, dur: Long, waveWidth: Dp) {
    val pos by rememberPositionState(app.playback)
    val timeStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal).withTabularFigures()
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Text(formatTrackDuration(pos), style = timeStyle, color = dim, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = 34.dp))
    Spacer(Modifier.width(6.dp))
    val positionLabel = stringResource(Res.string.a11y_position)
    val total = dur.coerceAtLeast(0)
    val positionState = stringResource(Res.string.a11y_position_value, formatTrackDuration(pos), formatTrackDuration(total))
    WaveProgressBar(
        progress = if (dur > 0) pos.toFloat() / dur else 0f,
        durationMs = dur,
        onSeek = { f -> app.lyricTools.follow(); app.player.seekTo((f * dur).toLong()) },
        isPlaying = isPlaying,
        height = 20.dp,
        // YOI-70: the lyrics show the line at the drag while the bar is dragged.
        onPreview = { f -> app.lyricTools.previewMs = f?.let { (it * dur).toLong() } },
        // VoiceOver: the song's position as a slider in seconds ("1:02 of 4:22"); increment / decrement seek 5 s.
        modifier = Modifier.width(waveWidth).sliderSemantics(
            positionLabel, (pos / 1000).toFloat(), 0f..total / 1000f, state = positionState,
            onStep = { d -> if (total > 0) app.player.seekTo((pos + d * SEEK_STEP_MS).coerceIn(0L, total)) },
        ) { sec -> if (total > 0) app.player.seekTo((sec * 1000).toLong()) },
    )
    Spacer(Modifier.width(8.dp))
    Text(
        formatTrackDuration(dur.coerceAtLeast(0)), style = timeStyle, color = dim, maxLines = 1, softWrap = false,
        textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 30.dp),
    )
    Spacer(Modifier.width(2.dp))
}

/**
 * The play key: a pill while playing, a circle while paused (the phone's morph, prototype .b3-play);
 * the width springs between the two and the symbol morphs.
 */
@Composable
private fun PlayKey(playing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val width by animateDpAsState(if (playing) PlayPillWidth else PlayKeySize, YoinMotion.spatialSpring())
    val veil by animateFloatAsState(if (pressed) 0.14f else if (hovered) 0.08f else 0f, YoinMotion.fastEffectsSpec())
    val bg = MaterialTheme.colorScheme.primary
    val fg = MaterialTheme.colorScheme.onPrimary
    val label = stringResource(if (playing) Res.string.bar_pause_pill else Res.string.bar_play_pill)
    Tip(label, stringResource(Res.string.kc_space), above = true) {
        Box(
            Modifier.testTag(BarTags.PLAY).latencyMark("play", playing, settled = { width == (if (playing) PlayPillWidth else PlayKeySize) })
                .size(width, PlayKeySize).clip(YoinShapeTokens.Full)
                .background(if (enabled) bg else bg.copy(alpha = 0.4f))
                .drawBehind { if (veil > 0f) drawRect(fg.copy(alpha = veil)) }
                // Its own veil (onPrimary over the primary fill), instant on the desktop; plays / pauses on release.
                .desktopClickable(enabled = enabled, fire = ClickFire.Release, interactionSource = source, indication = null, focusShape = YoinShapeTokens.Full, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(rememberPlayPauseSymbolPainter(playing), label, tint = fg, modifier = Modifier.size(20.dp))
        }
    }
}

/** VoiceOver's increment / decrement on the bar's sliders: 5 s of the song, 5 % of the volume. */
private const val SEEK_STEP_MS = 5_000L
private const val VOLUME_STEP_PERCENT = 5

val PlayKeySize = 36.dp
val PlayPillWidth = 60.dp

/**
 * A plain icon key in the bar (prototype .b3-i): no fill, a soft veil of the glyph's colour on hover
 * and press; [height] lets the second row's Previous stay as short as its row.
 */
@Composable
private fun BarKey(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    keys: String? = null,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    width: Dp = 36.dp,
    height: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val veil by animateFloatAsState(if (!enabled) 0f else if (pressed) 0.14f else if (hovered) 0.08f else 0f, YoinMotion.fastEffectsSpec())
    Tip(label, keys, above = true) {
        Box(
            modifier.size(width, height).clip(YoinShapeTokens.Full)
                .drawBehind { if (veil > 0f) drawRect(tint.copy(alpha = veil)) }
                .desktopClickable(enabled = enabled, fire = ClickFire.Release, interactionSource = source, indication = null, focusShape = YoinShapeTokens.Full, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = 0.38f), modifier = Modifier.size(iconSize))
            content()
        }
    }
}

/**
 * Yoin's one play-mode key (Android PlayModeButton) where the prototype draws shuffle + repeat: the
 * DesktopPlayer's modes are the phone's four (repeat all → shuffle → shuffle + repeat one → repeat one),
 * lit in the primary colour with the prototype's "on" dot off repeat-all.
 */
@Composable
private fun PlayModeKey(mode: PlayMode, onClick: () -> Unit) {
    val lit = mode != PlayMode.REPEAT_ALL
    val tint by animateColorAsState(
        if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        YoinMotion.defaultEffectsSpec(),
    )
    val state = stringResource(
        when (mode) {
            PlayMode.REPEAT_ALL -> Res.string.bar_mode_repeat_all
            PlayMode.SHUFFLE -> Res.string.bar_mode_shuffle
            PlayMode.SHUFFLE_REPEAT_ONE -> Res.string.bar_mode_shuffle_repeat_one
            PlayMode.REPEAT_ONE -> Res.string.bar_mode_repeat_one
            PlayMode.REPEAT_OFF -> Res.string.bar_mode_repeat_off
        },
    )
    val dot by animateFloatAsState(if (lit) 1f else 0f, YoinMotion.fastSpatialSpring())
    BarKey(
        rememberPlayModeSymbolPainter(mode.toSymbol()), stringResource(Res.string.text_with_state, stringResource(Res.string.bar_play_mode), state), onClick,
        tint = tint, width = 32.dp, height = 32.dp,
    ) {
        if (dot > 0.01f) {
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val r = 2.dp.toPx() * dot
                    drawCircle(tint.copy(alpha = dot.coerceIn(0f, 1f)), r, Offset(size.width / 2, size.height - 2.dp.toPx()))
                },
            )
        }
    }
}

private fun PlayMode.toSymbol(): SymbolPlayMode = when (this) {
    PlayMode.REPEAT_ALL, PlayMode.REPEAT_OFF -> SymbolPlayMode.RepeatAll
    PlayMode.SHUFFLE -> SymbolPlayMode.Shuffle
    PlayMode.SHUFFLE_REPEAT_ONE -> SymbolPlayMode.ShuffleRepeatOne
    PlayMode.REPEAT_ONE -> SymbolPlayMode.RepeatOne
}

/**
 * The speaker key (mute / unmute) and a slim slider (prototype .b3-vol). It sets the app's own volume
 * (AVQueuePlayer, Navidrome / Subsonic); MusicKit has no volume API, so Apple Music follows the Mac's.
 */
@Composable
private fun VolumeControl(app: YoinApp, s: BarPlaybackSlice, showSlider: Boolean) {
    val appleMusic = s.current?.source == DesktopSource.APPLE_MUSIC
    val muted = s.volume <= 0f
    val label = when {
        appleMusic -> stringResource(Res.string.bar_volume_apple_music)
        muted -> stringResource(Res.string.bar_unmute)
        else -> stringResource(Res.string.bar_mute)
    }
    Row(Modifier.padding(start = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        BarKey(
            rememberVectorPainter(if (muted) YoinSymbols.VolumeMute else YoinSymbols.VolumeUp), label, { app.toggleMute() },
            tint = MaterialTheme.colorScheme.onSurface,
        )
        if (showSlider) {
            Spacer(Modifier.width(2.dp))
            Tip(if (appleMusic) label else stringResource(Res.string.bar_volume) + " ${(s.volume * 100).toInt()}%", null, above = true) {
                val volumeLabel = stringResource(Res.string.bar_volume)
                val percent = (s.volume * 100).roundToInt()
                VolumeSlider(
                    s.volume,
                    onChange = { app.setVolume(it, persist = false) },
                    onDone = { app.setVolume(app.playback.value.volume) },
                    // VoiceOver: the volume in percent; increment / decrement step it 5 %.
                    modifier = Modifier.width(96.dp).sliderSemantics(
                        volumeLabel, percent.toFloat(), 0f..100f, state = "$percent%", steps = 19,
                        onStep = { d -> app.setVolume(((percent + d * VOLUME_STEP_PERCENT).coerceIn(0, 100)) / 100f) },
                    ) { app.setVolume(it / 100f) },
                )
            }
        }
    }
}

/** A slim horizontal slider: a 4 dp track, filled to [value]; the knob shows on hover and while dragging. */
@Composable
private fun VolumeSlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val knob by animateFloatAsState(if (hovered || dragging) 1f else 0f, YoinMotion.fastEffectsSpec())
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val idleFill = MaterialTheme.colorScheme.onSurfaceVariant
    val activeFill = MaterialTheme.colorScheme.primary
    Box(
        modifier.height(24.dp).hoverable(source).pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    change((down.position.x / size.width).coerceIn(0f, 1f))
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        change((c.position.x / size.width).coerceIn(0f, 1f))
                    }
                    dragging = false
                    done()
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
                if (knob > 0.01f) drawCircle(fill, radius = 6.dp.toPx() * knob, center = Offset(x.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), y))
            },
    )
}

// ----------------------------------------------------------------------------------------- right

/**
 * The score ring stacked above the heart (prototype .b3-rate). Hold the ring (it stays put) and the rating bar
 * rises above it; for a rated song the ring itself becomes the clear button. The heart: a click likes, a long
 * press adds the song to a playlist (Android's Now Playing heart: `onLongClick = onAddCurrentToPlaylist`).
 */
@Composable
private fun RateColumn(app: YoinApp, item: TrackItem, score: Float?, heart: Heart, modifier: Modifier = Modifier) {
    val hold = remember { RateHoldState() }
    val currentItem by rememberUpdatedState(item)
    val currentScore by rememberUpdatedState(score)
    val texts = RateTexts(
        cleared = stringResource(Res.string.snack_rating_cleared),
        restored = stringResource(Res.string.snack_rating_restored),
        undo = stringResource(Res.string.snack_undo),
    )
    val currentTexts by rememberUpdatedState(texts)
    val onRelease: (RateOutcome) -> Unit = { o ->
        val it = currentItem
        val t = currentTexts
        when (o) {
            is RateOutcome.Rated -> {
                app.rate(it, o.score)
                // D8: the score badge and the title (it said "Rated 8.6 · title").
                app.showSnack(it.track.title, badge = com.gpo.yoin.desktop.app.ScoreBadge(o.score))
            }
            RateOutcome.Cleared -> {
                val prev = currentScore
                app.rate(it, null)
                app.showSnack(t.cleared, t.undo) {
                    app.rate(it, prev)
                    app.showSnack(t.restored)
                }
            }
            RateOutcome.Cancelled -> Unit
        }
    }
    // -Pyoin.dev.rateDemo=rate|clear: freeze a hold for screenshots (prototype demo=rate / demo=clear).
    androidx.compose.runtime.LaunchedEffect(item.key) {
        when (com.gpo.yoin.desktop.app.DevHooks.setting("yoin.dev.rateDemo")) {
            "rate" -> hold.start(RateGeometry.RING / 2 + 16f, RateGeometry.BAR_BOTTOM - 0.86f * RateGeometry.BAR_HEIGHT, score != null)
            "clear" -> {
                // Up into the bar, then back onto the ring: the clear button under the pointer.
                hold.start(RateGeometry.RING / 2, RateGeometry.BAR_BOTTOM - 0.5f * RateGeometry.BAR_HEIGHT, score != null)
                hold.move(RateGeometry.RING / 2 + 3f, RateGeometry.RING / 2 + 3f, score != null)
            }
        }
    }
    val ringHint = stringResource(Res.string.bar_ring_hint)
    val labels = menuLabels()
    RateStack(
        score = score,
        heart = heart,
        hold = hold,
        onToggleLike = { app.toggleLike(currentItem) },
        onRingClick = { app.showSnack(ringHint) },
        onRelease = onRelease,
        // YOI-61: Add to playlist is the heart's right-click menu (it was the heart's 450 ms hold).
        heartMenu = if (app.canAddToPlaylist(item)) ({ at -> heartMenu(app, labels, at, currentItem) }) else null,
        onOpenMenu = { app.openMenu(it) },
        modifier = modifier,
        heartLit = (app.popover as? Popover.AddToPlaylist)?.anchor == Anchors.HEART,
        heartModifier = Modifier.popAnchor(app, Anchors.HEART),
        onSetScore = { s -> app.rate(currentItem, s) },
    )
}

private data class RateTexts(val cleared: String, val restored: String, val undo: String)

/**
 * The ring over the heart with the hold gesture and the rising bar, without the app (UI tests drive it
 * with a fake store). Holding the ring rates: [onRelease] gets what the release did; a click on the ring
 * ([onRingClick]) only tells how. A click on the heart toggles it ([onToggleLike]: likes on Subsonic and
 * Spotify, adds to the library on Apple Music) on the press; a right-click opens [heartMenu]'s menu through
 * [onOpenMenu] (Add to playlist ›; null: no menu, where the account can't add to playlists).
 */
@Composable
fun RateStack(
    score: Float?,
    heart: Heart,
    hold: RateHoldState,
    onToggleLike: () -> Unit,
    onRelease: (RateOutcome) -> Unit,
    modifier: Modifier = Modifier,
    onRingClick: () -> Unit = {},
    heartMenu: ((androidx.compose.ui.geometry.Offset) -> MenuSpec?)? = null,
    onOpenMenu: (MenuSpec) -> Unit = {},
    heartLit: Boolean = false,
    heartModifier: Modifier = Modifier,
    /** VoiceOver's way to rate without the hold: the ring is an adjustable 0–10 (null clears). */
    onSetScore: ((Float?) -> Unit)? = null,
) {
    val rated = score != null
    val armed by animateFloatAsState(if (hold.open && rated) 1f else 0f, YoinMotion.spatialSpring())
    val over by animateFloatAsState(if (hold.open && hold.hit.clear) 1f else 0f, YoinMotion.fastSpatialSpring())
    val shown by animateFloatAsState(if (hold.open) 1f else 0f, YoinMotion.fastSpatialSpring())
    Box(modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(RateGeometry.RING_GAP.dp)) {
            // The same composition held or not (the gesture lives on the ring); no tooltip while held: a popup
            // appearing mid-gesture would take the pointer.
            Tip(
                stringResource(if (rated) Res.string.bar_score else Res.string.bar_not_rated, ratingLabel(score).orEmpty()),
                null, above = true, enabled = !hold.open,
            ) {
                HoldRing(score, hold, { armed }, { over }, onRingClick, onRelease, onSetScore)
            }
            HeartKey(
                heart, onToggleLike, addsToPlaylist = heartMenu != null, heartLit,
                if (heartMenu != null) heartModifier.contextMenu(onOpenMenu, heartMenu) else heartModifier,
            )
        }
        // The rising bar and its label, anchored at the ring's top centre (they don't take room in the bar).
        if (shown > 0.01f) {
            val hit = hold.hit
            val value = when {
                hit.clear -> null
                hit.inBar -> hit.draft
                else -> score
            }
            Box(Modifier.align(Alignment.TopCenter)) {
                Box(
                    Modifier.testTag(BarTags.RATE_BAR).floatAbove(RateGeometry.BAR_GAP.dp)
                        .size(RateGeometry.BAR_WIDTH.dp, RateGeometry.BAR_HEIGHT.dp)
                        .graphicsLayer {
                            alpha = shown.coerceIn(0f, 1f)
                            scaleY = 0.6f + 0.4f * shown
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .shadow(14.dp, YoinShapeTokens.Full, clip = false),
                ) {
                    // Prototype .rbar: primaryContainer in light, the classic T30 wash in dark.
                    val c = MaterialTheme.colorScheme
                    RatingColumnBar(
                        value, Modifier.fillMaxHeight(), labelRidesFill = true,
                        labelStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        trackColor = if (LocalYoinDark.current) lerp(c.onPrimary, c.surfaceContainerLowest, 0.38f) else c.primaryContainer,
                    )
                }
                val label = stringResource(
                    when {
                        hit.clear -> Res.string.rate_release_clear
                        hit.inBar -> Res.string.rate_release
                        else -> Res.string.rate_drag_up
                    },
                )
                Box(
                    Modifier.testTag(BarTags.RATE_LABEL).floatAbove((RateGeometry.BAR_GAP + RateGeometry.BAR_HEIGHT + 6f).dp)
                        .graphicsLayer { alpha = shown.coerceIn(0f, 1f) }
                        .semantics { contentDescription = label }
                        .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.inverseSurface)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        label, color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 1, softWrap = false,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}

/** Lays the content out of the flow: centred on this point, its bottom [above] above it. */
private fun Modifier.floatAbove(above: Dp): Modifier = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    layout(0, 0) { p.place(-p.width / 2, -above.roundToPx() - p.height) }
}

/**
 * The score ring (prototype .b3-ring) and the hold that rates: a 28 dp track with the score's arc in the
 * primary colour and the number inside; unrated, a dashed ring. A click calls [onClick]; held
 * [RateGeometry.HOLD_MS] it opens [hold] and the pointer drives it until release ([onRelease]). The pointer
 * node keeps its size and place (a scaled layer would scale the drag's coordinates); only the face inside
 * changes. While a rated song's ring is held ([armed]) it becomes the phone's clear button in place —
 * circle → rounded square in an error tint with a bin; with the pointer on it ([over]) it swells 14 %, fills
 * with error and morphs on into a 9-sided cookie.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HoldRing(
    score: Float?,
    hold: RateHoldState,
    armed: () -> Float,
    over: () -> Float,
    onClick: () -> Unit,
    onRelease: (RateOutcome) -> Unit,
    onSetScore: ((Float?) -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val track = c.onSurface.copy(alpha = 0.16f)
    val clearLabel = stringResource(Res.string.menu_clear_score)
    val notRatedLabel = stringResource(Res.string.a11y_not_rated)
    val setScore by rememberUpdatedState(onSetScore)
    val arc = c.primary
    val dashed = c.onSurfaceVariant
    val square = lerp(c.surfaceContainerHigh, c.error, 0.22f)
    val hot = c.error
    val shape = remember { ClearMorphShape(armed, over) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val click by rememberUpdatedState(onClick)
    val release by rememberUpdatedState(onRelease)
    val isRated by rememberUpdatedState(score != null)
    val label = stringResource(if (score != null) Res.string.bar_score else Res.string.bar_not_rated, ratingLabel(score).orEmpty())
    Box(
        Modifier.testTag(BarTags.RING).size(RateGeometry.RING.dp)
            // VoiceOver (Mac 0.8 WP9, YOI-140): the hold can't be done there, so the ring is an adjustable score 0–10 in
            // tenths, read as the exact score ("8.5"), stepped a tenth by increment / decrement, with Clear score as an
            // action (Android-style; Compose desktop doesn't hand custom actions to the Mac).
            .then(
                if (onSetScore != null) {
                    Modifier.ratingSemantics(
                        name = stringResource(if (score != null) Res.string.bar_score_name else Res.string.bar_score_name_unrated),
                        nameWithValue = label,
                        rating = score,
                        state = ratingLabel(score) ?: notRatedLabel,
                        more = {
                            if (score != null) customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction(clearLabel) { setScore?.invoke(null); true })
                        },
                    ) { v -> setScore?.invoke(v) }
                } else {
                    Modifier.semantics { contentDescription = label }
                },
            )
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                val gestures = this
                coroutineScope {
                    gestures.awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var opened = false
                        var last = down.position
                        val timer = launch {
                            delay(RateGeometry.HOLD_MS)
                            opened = true
                            hold.start(last.x / density, last.y / density, isRated)
                        }
                        try {
                            while (true) {
                                val e = awaitPointerEvent()
                                val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                                ch.consume()
                                last = ch.position
                                if (opened) hold.move(last.x / density, last.y / density, isRated)
                                if (!ch.pressed) break
                            }
                        } finally {
                            timer.cancel()
                        }
                        if (opened) release(hold.release()) else click()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize().graphicsLayer { val s = 1f + 0.14f * over(); scaleX = s; scaleY = s }.clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // The ring face.
            Canvas(Modifier.matchParentSize().graphicsLayer { alpha = 1f - armed().coerceIn(0f, 1f) }) {
                val sw = size.minDimension * 2.5f / 32f
                val inset = size.minDimension * 1.5f / 32f
                val d = size.minDimension - 2 * inset
                if (hovered) drawCircle(c.onSurface.copy(alpha = 0.08f))
                if (score == null) {
                    drawCircle(dashed, d / 2, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
                } else {
                    drawCircle(track, d / 2, style = Stroke(sw))
                    drawArc(arc, -90f, 360f * (score / 10f).coerceIn(0f, 1f), false, Offset(inset, inset), Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                }
            }
            if (score != null) {
                Text(
                    ratingLabel(score).orEmpty(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp).withTabularFigures(),
                    color = c.onSurface, maxLines = 1, softWrap = false,
                    modifier = Modifier.graphicsLayer { alpha = 1f - armed().coerceIn(0f, 1f) },
                )
                // The clear face.
                Box(
                    Modifier.matchParentSize()
                        .graphicsLayer {
                            val a = armed().coerceIn(0f, 1f)
                            alpha = a
                            val s = 0.6f + 0.4f * a
                            scaleX = s
                            scaleY = s
                            rotationZ = -30f * (1f - a)
                        }
                        .drawBehind {
                            if (armed() <= 0.002f) return@drawBehind
                            drawOutline(shape.createOutline(size, layoutDirection, this), lerp(square, hot, over().coerceIn(0f, 1f)))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(YoinSymbols.Delete, null, tint = lerp(c.error, c.onError, over().coerceIn(0f, 1f)), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Circle → rounded square (armed) → 9-sided cookie (pointer on it), Android's RatingClearSlot morph. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class ClearMorphShape(private val armed: () -> Float, private val over: () -> Float) : Shape {
    private val toSquare = Morph(MaterialShapes.Circle, MaterialShapes.Square)
    private val toCookie = Morph(MaterialShapes.Square, MaterialShapes.Cookie9Sided)

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val o = over().coerceIn(0f, 1f)
        val cubics = if (o > 0.001f) toCookie.asCubics(o) else toSquare.asCubics(armed().coerceIn(0f, 1f))
        val path = Path()
        cubics.firstOrNull()?.let { path.moveTo(it.anchor0X, it.anchor0Y) }
        cubics.forEach { path.cubicTo(it.control0X, it.control0Y, it.control1X, it.control1Y, it.anchor1X, it.anchor1Y) }
        path.close()
        path.transform(Matrix().apply { scale(size.width, size.height, 1f) })
        return Outline.Generic(path)
    }
}

/**
 * The heart (prototype .b3-heart): 28 dp on a round back, filled in the tertiary colour when liked. A click likes
 * ([onToggle]) on the press (YOI-61, owner 2026-12-07: no hold any more, so nothing waits to tell a click from a hold);
 * Add to playlist is its right-click menu ([addsToPlaylist]: the caller's [contextMenu] in [modifier]; also ⇧⌘D and the
 * track menus), none where the account can't add to playlists. On Apple Music, which has no heart, the same key is Android's library button (add / in
 * library / pending).
 */
@Composable
private fun HeartKey(heart: Heart, onToggle: () -> Unit, addsToPlaylist: Boolean, lit: Boolean = false, modifier: Modifier = Modifier) {
    val liked = heart.on
    val c = MaterialTheme.colorScheme
    // Liked: the vivid tertiary (prototype --vivid: tertiary in dark, the bright tertiaryContainer in light).
    val dark = LocalYoinDark.current
    val bg by animateColorAsState(
        when {
            !liked -> c.onSurface.copy(alpha = 0.10f)
            dark -> c.tertiary
            else -> c.tertiaryContainer
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val fg by animateColorAsState(
        when {
            !liked -> c.onSurfaceVariant
            dark -> c.onTertiary
            else -> c.onTertiaryContainer
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val action = stringResource(
        when (heart) {
            is Heart.Library -> when (heart.membership) {
                LibraryMembership.ADDED -> Res.string.bar_library_added
                LibraryMembership.PENDING -> Res.string.bar_library_pending
                else -> Res.string.bar_library_add
            }
            else -> if (liked) Res.string.bar_unlike else Res.string.bar_like
        },
    )
    // YOI-141: two lines, as Android's desktop heart (Like / the menu's gesture), no " · ".
    val menuHint = stringResource(osRes(Res.string.bar_heart_menu_hint, Res.string.bar_heart_menu_hint_win))
    val label = if (heart !is Heart.Library && addsToPlaylist) "$action\n$menuHint" else action
    Tip(label, if (heart is Heart.Favorite) "$CMD D" else null, above = true) {
        Box(
            modifier.testTag(BarTags.HEART).size(RateGeometry.HEART.dp)
                // While its popover is open the heart keeps a primary halo (the popover's anchor, no scrim).
                .then(if (lit) Modifier.drawBehind { drawCircle(c.primary.copy(alpha = 0.55f), radius = size.minDimension / 2 + 3.dp.toPx()) } else Modifier)
                .clip(CircleShape).background(bg)
                .desktopClickable(onClickLabel = label, onClick = onToggle)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            when {
                heart is Heart.Library && heart.working ->
                    CircularProgressIndicator(Modifier.size(14.dp), color = fg, strokeWidth = 2.dp)
                heart is Heart.Library -> Icon(
                    when (heart.membership) {
                        LibraryMembership.ADDED -> YoinSymbols.LibraryAdded
                        LibraryMembership.PENDING -> YoinSymbols.Refresh
                        else -> YoinSymbols.LibraryAdd
                    },
                    null, tint = fg, modifier = Modifier.size(16.dp),
                )
                else -> Icon(rememberFavoriteSymbolPainter(liked), null, tint = fg.copy(alpha = if (heart is Heart.None) 0.38f else 1f), modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Title and artist, right-aligned (prototype .b3-id); a click opens the album at the song. */
@Composable
private fun TitleBlock(app: YoinApp, item: TrackItem?, maxWidth: Dp) {
    Column(
        Modifier.testTag(BarTags.TITLE).padding(horizontal = 12.dp).widthIn(max = maxWidth)
            .then(
                if (item?.albumId != null) {
                    Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { app.openAlbumOf(item) }
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.End,
    ) {
        if (item == null) {
            Text(
                stringResource(Res.string.nothing_playing), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
            return@Column
        }
        AnimatedContent(item.track.title, transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()) togetherWith fadeOut(YoinMotion.fastEffectsSpec()) }) {
            val probe = if (com.gpo.yoin.desktop.app.LatencyProbe.enabled) {
                val a = transition.animateFloat({ YoinMotion.defaultEffectsSpec() }) { s -> if (s == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
                Modifier.latencyMark("title", it, { a.value }, { !transition.isRunning && a.value >= 0.99f })
            } else {
                Modifier
            }
            Text(
                it, modifier = probe, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        Text(
            item.track.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
        )
    }
}

/**
 * The cover and the arrow at the bar's far right (prototype .b3-cvb): a click opens or closes the panel
 * (Lyrics / About / Note); the arrow points left while it's closed and turns to point right once open.
 */
@Composable
private fun CoverKey(app: YoinApp, coverUrl: String?, panelOpen: Boolean) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val turn by animateFloatAsState(if (panelOpen) 180f else 0f, YoinMotion.spatialSpring())
    val nudge by animateFloatAsState(if (hovered) (if (panelOpen) 2f else -2f) else 0f, YoinMotion.fastSpatialSpring())
    val arrow by animateColorAsState(
        when {
            panelOpen -> MaterialTheme.colorScheme.primary
            hovered -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val panelLabel = stringResource(if (panelOpen) Res.string.bar_panel_close else Res.string.bar_panel_open)
    Tip(panelLabel, "$CMD ⇧ P", above = true) {
        Row(
            Modifier.testTag(BarTags.COVER).clip(RoundedCornerShape(10.dp))
                // No hover scale on the desktop (YOI-61): the arrow's nudge and colour are the hover.
                .desktopClickable(fire = ClickFire.Release, interactionSource = source, indication = null, focusShape = RoundedCornerShape(10.dp)) { app.togglePanel() }
                // VoiceOver: the cover and arrow are pictures; the key says what it does.
                .semantics(mergeDescendants = true) { contentDescription = panelLabel },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val coverModifier = Modifier.size(ShellLayout.BAR_COVER.dp)
            if (coverUrl != null) {
                CoverImage(coverUrl, coverModifier, RoundedCornerShape(8.dp), requestSize = 112.dp)
            } else {
                Box(coverModifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            }
            Box(Modifier.size(22.dp, ShellLayout.BAR_COVER.dp), contentAlignment = Alignment.Center) {
                Icon(
                    YoinSymbols.ChevronLeft, null, tint = arrow,
                    modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = turn; translationX = nudge.dp.toPx() },
                )
            }
        }
    }
}
