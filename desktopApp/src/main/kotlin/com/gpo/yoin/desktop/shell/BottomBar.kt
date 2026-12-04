package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.PanelTab
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.ported.component.RatingColumnBar
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.WaveProgressBar
import com.gpo.yoin.desktop.ported.component.formatTrackDuration
import com.gpo.yoin.desktop.ported.component.ratingAt
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.bar_devices
import com.gpo.yoin.desktop.res.bar_focus
import com.gpo.yoin.desktop.res.bar_hold_to_rate
import com.gpo.yoin.desktop.res.bar_like
import com.gpo.yoin.desktop.res.bar_next
import com.gpo.yoin.desktop.res.bar_note
import com.gpo.yoin.desktop.res.bar_panel
import com.gpo.yoin.desktop.res.bar_pause_pill
import com.gpo.yoin.desktop.res.bar_play_pill
import com.gpo.yoin.desktop.res.bar_previous
import com.gpo.yoin.desktop.res.bar_queue
import com.gpo.yoin.desktop.res.nothing_playing
import com.gpo.yoin.symbols.YoinSymbols
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.res.bar_mode_repeat_all
import com.gpo.yoin.desktop.res.bar_mode_repeat_off
import com.gpo.yoin.desktop.res.bar_mode_repeat_one
import com.gpo.yoin.desktop.res.bar_mode_shuffle
import com.gpo.yoin.desktop.res.bar_mode_shuffle_repeat_one
import com.gpo.yoin.desktop.res.bar_mute
import com.gpo.yoin.desktop.res.bar_play_mode
import com.gpo.yoin.desktop.res.bar_unmute
import com.gpo.yoin.desktop.res.bar_volume
import com.gpo.yoin.desktop.res.bar_volume_apple_music
import com.gpo.yoin.symbols.SymbolPlayMode
import com.gpo.yoin.symbols.rememberPlayModeSymbolPainter
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The playback position now, ticking while playing (the player samples it; the UI extrapolates). */
@Composable
fun rememberPositionMs(s: DesktopPlaybackState): Long {
    val pos by produceState(s.positionMs, s) {
        value = s.positionMs
        while (s.isPlaying) {
            value = (s.positionMs + (System.nanoTime() / 1_000_000 - s.positionSampledAtMs)).coerceAtMost(s.durationMs ?: Long.MAX_VALUE)
            delay(200)
        }
    }
    return pos
}

/**
 * The persistent bottom bar, Spotify-height (owner 2026-12-04): a little taller than its 56 dp cover.
 * Left the song (cover, title / artist, score cookie, heart — hold the heart for the vertical rating
 * bar); centre Previous · a short PLAY / PAUSE pill · Next over the wave with its times; right the
 * play-mode key, the volume, then Note, panel, queue, devices and Focus.
 */
@Composable
fun BottomBar(app: YoinApp, m: ShellLayout.Metrics, modifier: Modifier = Modifier) {
    val s by app.playback.collectAsState()
    val store by app.store.data.collectAsState()
    val item = s.current?.let(app::itemFor)
    val pos = rememberPositionMs(s)
    val dur = s.durationMs ?: item?.track?.durationMs ?: 0L
    val key = ShellLayout.BAR_KEY.dp
    Box(modifier.fillMaxWidth().height(ShellLayout.BOTTOM_BAR.dp).padding(horizontal = ShellLayout.BAR_PADDING.dp)) {
        // Left: the song.
        Row(
            Modifier.align(Alignment.CenterStart).widthIn(max = m.barSideWidth.coerceAtLeast(180f).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item == null) {
                Box(Modifier.size(ShellLayout.BAR_COVER.dp).clip(YoinArtworkShapes.Thumb).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                Text(
                    stringResource(Res.string.nothing_playing), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp),
                )
            } else {
                SongBlock(app, item, store.ratings[item.key], item.key in store.likes, m.barShowsScore)
            }
        }
        // Centre: the transport over the wave.
        Transport(app, s, pos, dur, m.waveWidth.dp, Modifier.align(Alignment.Center))
        // Right: play mode and volume by the wave, then the tools, on the top row's end axis.
        Row(
            Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShellLayout.BAR_KEY_GAP.dp),
        ) {
            PlayModeKey(s.playMode, key) { app.cyclePlayMode() }
            VolumeControl(app, s, key, m.barVolumeSlider)
            RoundKey(YoinSymbols.EditNote, stringResource(Res.string.bar_note), { app.writeNoteNow() }, keys = "$CMD N", tipAbove = true, enabled = item != null, size = key, iconSize = 20.dp)
            RoundKey(YoinSymbols.Lyrics, stringResource(Res.string.bar_panel), { app.togglePanel() }, keys = "$CMD ⇧ P", selected = m.panelOpen, tipAbove = true, size = key, iconSize = 20.dp)
            RoundKey(YoinSymbols.Queue, stringResource(Res.string.bar_queue), { app.overlay = if (app.overlay == Overlay.Queue) null else Overlay.Queue }, selected = app.overlay == Overlay.Queue, tipAbove = true, size = key, iconSize = 20.dp)
            RoundKey(YoinSymbols.Devices, stringResource(Res.string.bar_devices), { app.overlay = if (app.overlay == Overlay.Devices) null else Overlay.Devices }, selected = app.overlay == Overlay.Devices, tipAbove = true, size = key, iconSize = 20.dp)
            RoundKey(YoinSymbols.OpenInFull, stringResource(Res.string.bar_focus), { app.focusMode = true }, keys = "$CMD L", tipAbove = true, size = key, iconSize = 18.dp)
        }
    }
}

@Composable
private fun SongBlock(app: YoinApp, item: TrackItem, score: Float?, liked: Boolean, showScore: Boolean) {
    Tip(item.track.album ?: item.track.title, null, above = true) {
        CoverImage(
            item.track.coverUrl,
            Modifier.size(ShellLayout.BAR_COVER.dp).pointerHoverIcon(PointerIcon.Hand).clickable { app.togglePanel(PanelTab.LYRICS) },
            YoinArtworkShapes.Thumb, requestSize = 112.dp,
        )
    }
    Column(
        Modifier.padding(start = 12.dp, end = 10.dp).widthIn(max = 200.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(enabled = item.albumId != null) { item.albumId?.let { app.nav.go(Route.Album(it, item.track.source, item.track.id)) } },
    ) {
        AnimatedContent(item.track.title, transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()) togetherWith fadeOut(YoinMotion.fastEffectsSpec()) }) {
            Text(it, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(item.track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (showScore) {
        ScoreCookie(score, size = 34.dp)
        Spacer(Modifier.width(8.dp))
    }
    HoldHeart(liked, score, onToggle = { app.toggleLike(item) }, onRate = { app.rate(item, it) })
}

/**
 * The heart: a click hearts the song; press and hold and a standing rating bar rises above it — drag up
 * and down to set the score (a draft while dragging), release to write it once (SPEC item 3).
 */
@Composable
fun HoldHeart(liked: Boolean, score: Float?, onToggle: () -> Unit, onRate: (Float) -> Unit, size: Dp = 40.dp) {
    var holding by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    val barH = 200.dp
    val gap = 12.dp
    val heartBg by animateColorAsState(
        if (liked) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        YoinMotion.defaultEffectsSpec(),
    )
    val scale by animateFloatAsState(if (holding) 1.12f else 1f, YoinMotion.fastSpatialSpring())
    Box {
        // No hover tooltip here: its popup would cancel the press-and-hold. The bar draws above the heart
        // in the same layer (the bottom bar doesn't clip), so nothing new opens mid-gesture either.
        run {
            Box(
                Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(heartBg)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(Unit) {
                        val barPx = with(density) { barH.toPx() }
                        val gapPx = with(density) { gap.toPx() }
                        val gestures = this
                        coroutineScope {
                            gestures.awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                var held = false
                                // A beat without lifting turns the press into a hold: the bar rises.
                                val timer = launch {
                                    delay(HoldToRateMs)
                                    held = true
                                    holding = true
                                }
                                try {
                                    while (true) {
                                        val e = awaitPointerEvent()
                                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                        c.consume()
                                        // Local y → the bar standing [gap] above the heart.
                                        if (held) draft = ratingAt(c.position.y + gapPx + barPx, barPx)
                                        if (!c.pressed) break
                                    }
                                } finally {
                                    timer.cancel()
                                }
                                if (held) draft?.let(onRate) else onToggle()
                                holding = false
                                draft = null
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (liked) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite, null,
                    tint = if (liked) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        val shown by animateFloatAsState(if (holding) 1f else 0f, YoinMotion.fastSpatialSpring())
        if (shown > 0.01f) {
            Box(
                // requiredSize centres the bar on the heart; lift it so its foot stands [gap] above the heart.
                Modifier.align(Alignment.Center).offset(y = -(barH / 2 + size / 2 + gap)).requiredSize(48.dp, barH)
                    .graphicsLayer {
                        alpha = shown.coerceIn(0f, 1f)
                        scaleY = 0.6f + 0.4f * shown
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                    }
                    .shadow(6.dp, YoinShapeTokens.Full),
            ) {
                RatingColumnBar(draft ?: score, Modifier.height(barH))
            }
        }
    }
}

/** How long the heart is held before the rating bar rises. */
const val HoldToRateMs = 260L

/**
 * The bar's centre column (owner 2026-12-04, Spotify's layout): Previous and Next as plain icons either
 * side of a short PLAY / PAUSE pill; below, the wave with the position on its left and the length on its right.
 */
@Composable
fun Transport(app: YoinApp, s: DesktopPlaybackState, pos: Long, dur: Long, waveWidth: Dp, modifier: Modifier = Modifier) {
    val enabled = s.current != null
    val key = ShellLayout.BAR_KEY.dp
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            RoundKey(
                YoinSymbols.SkipPreviousFilled, stringResource(Res.string.bar_previous), { app.player.previous() },
                keys = "$CMD ←", enabled = enabled, size = key, iconSize = 22.dp, tint = MaterialTheme.colorScheme.onSurface, tipAbove = true,
            )
            PlayKey(s.isPlaying, enabled) { app.togglePlay() }
            RoundKey(
                YoinSymbols.SkipNextFilled, stringResource(Res.string.bar_next), { app.player.next() },
                keys = "$CMD →", enabled = enabled, size = key, iconSize = 22.dp, tint = MaterialTheme.colorScheme.onSurface, tipAbove = true,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val timeStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp).withTabularFigures()
            Text(
                formatTrackDuration(pos), style = timeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End,
                maxLines = 1, modifier = Modifier.width(TimeWidth).padding(end = 8.dp),
            )
            WaveProgressBar(
                progress = if (dur > 0) pos.toFloat() / dur else 0f,
                durationMs = dur,
                onSeek = { f -> app.player.seekTo((f * dur).toLong()) },
                isPlaying = s.isPlaying,
                height = 20.dp,
                modifier = Modifier.width(waveWidth),
            )
            Text(
                formatTrackDuration(dur.coerceAtLeast(0)), style = timeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, modifier = Modifier.width(TimeWidth).padding(start = 8.dp),
            )
        }
    }
}

/** Each time label's slot beside the wave (ShellLayout.BAR_TIMES is both). */
private val TimeWidth = (ShellLayout.BAR_TIMES / 2).dp

/** The short PLAY / PAUSE pill: Yoin's pill kept, only a little wider than tall; the symbol morphs. */
@Composable
private fun PlayKey(playing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else if (hovered) 1.04f else 1f, YoinMotion.fastSpatialSpring())
    val bg = MaterialTheme.colorScheme.primary
    Tip(stringResource(if (playing) Res.string.bar_pause_pill else Res.string.bar_play_pill), "Space", above = true) {
        Box(
            Modifier.size(PlayKeyWidth, PlayKeyHeight).graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(YoinShapeTokens.Full).background(if (enabled) bg else bg.copy(alpha = 0.4f))
                .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                rememberPlayPauseSymbolPainter(playing),
                stringResource(if (playing) Res.string.bar_pause_pill else Res.string.bar_play_pill),
                tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp),
            )
        }
    }
}

private val PlayKeyWidth = 52.dp
private val PlayKeyHeight = 36.dp

/** Yoin's one play-mode key (Android PlayModeButton, unsplit): lit in the primary colour off repeat-all. */
@Composable
private fun PlayModeKey(mode: PlayMode, size: Dp, onClick: () -> Unit) {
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
    Box(contentAlignment = Alignment.Center) {
        RoundKey(
            rememberPlayModeSymbolPainter(mode.toSymbol()), "${stringResource(Res.string.bar_play_mode)} · $state", onClick,
            size = size, iconSize = 20.dp, tint = tint, tipAbove = true,
        )
        // Spotify's "on" dot under the key, so shuffle / repeat one read at a glance in either theme.
        if (dot > 0.01f) {
            Box(
                Modifier.align(Alignment.BottomCenter).offset(y = 5.dp).size(4.dp)
                    .graphicsLayer { scaleX = dot; scaleY = dot; alpha = dot.coerceIn(0f, 1f) }
                    .clip(CircleShape).background(MaterialTheme.colorScheme.primary),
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
 * The speaker key (mute / unmute) and, when there's room, a slim slider. It sets the app's own volume
 * (AVQueuePlayer, Navidrome / Subsonic); MusicKit has no volume API, so Apple Music follows the Mac's.
 */
@Composable
private fun VolumeControl(app: YoinApp, s: DesktopPlaybackState, size: Dp, showSlider: Boolean) {
    val appleMusic = s.current?.source == DesktopSource.APPLE_MUSIC
    val muted = s.volume <= 0f
    val label = when {
        appleMusic -> stringResource(Res.string.bar_volume_apple_music)
        muted -> stringResource(Res.string.bar_unmute)
        else -> stringResource(Res.string.bar_mute)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        RoundKey(
            if (muted) YoinSymbols.VolumeMute else YoinSymbols.VolumeUp, label, { app.toggleMute() },
            size = size, iconSize = 20.dp, tipAbove = true,
        )
        if (showSlider) {
            Tip(if (appleMusic) label else stringResource(Res.string.bar_volume), null, above = true) {
                VolumeSlider(
                    s.volume,
                    onChange = { app.setVolume(it, persist = false) },
                    onDone = { app.setVolume(app.playback.value.volume) },
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp).width(ShellLayout.BAR_VOLUME_SLIDER.dp),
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
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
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
                drawRoundRect(lerp(idleFill, activeFill, knob), Offset(0f, y - h / 2), Size(x, h), r)
                if (knob > 0.01f) drawCircle(lerp(idleFill, activeFill, knob), radius = 6.dp.toPx() * knob, center = Offset(x.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), y))
            },
    )
}
