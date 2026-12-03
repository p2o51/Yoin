package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.graphics.vector.ImageVector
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
 * The persistent bottom bar (SPEC items 3–5): left the song (cover, title / artist, score cookie, heart —
 * hold the heart for the vertical rating bar), centre Yoin Now Playing's layout (PAUSE pill + Next over
 * Previous + the long wave with times), right Focus / queue / devices / panel / Note.
 */
@Composable
fun BottomBar(app: YoinApp, m: ShellLayout.Metrics, modifier: Modifier = Modifier) {
    val s by app.playback.collectAsState()
    val store by app.store.data.collectAsState()
    val item = s.current?.let(app::itemFor)
    val pos = rememberPositionMs(s)
    val dur = s.durationMs ?: item?.track?.durationMs ?: 0L
    Box(modifier.fillMaxWidth().height(ShellLayout.BOTTOM_BAR.dp).padding(horizontal = 16.dp)) {
        // Left: the song.
        Row(
            Modifier.align(Alignment.CenterStart).widthIn(max = ((m.windowWidth - m.waveWidth) / 2 - 120).coerceAtLeast(180f).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item == null) {
                Box(Modifier.size(52.dp).clip(YoinArtworkShapes.Thumb).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                Text(
                    stringResource(Res.string.nothing_playing), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp),
                )
            } else {
                SongBlock(app, item, store.ratings[item.key], item.key in store.likes, m.barShowsScore)
            }
        }
        // Centre: Yoin NP's transport.
        Transport(app, s, pos, dur, m.waveWidth.dp, Modifier.align(Alignment.Center))
        // Right: tools, on the same end axis as the top row's icons.
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundKey(YoinSymbols.OpenInFull, stringResource(Res.string.bar_focus), { app.focusMode = true }, keys = "$CMD L", tipAbove = true, iconSize = 20.dp)
            RoundKey(YoinSymbols.Queue, stringResource(Res.string.bar_queue), { app.overlay = if (app.overlay == Overlay.Queue) null else Overlay.Queue }, selected = app.overlay == Overlay.Queue, tipAbove = true)
            RoundKey(YoinSymbols.Devices, stringResource(Res.string.bar_devices), { app.overlay = if (app.overlay == Overlay.Devices) null else Overlay.Devices }, selected = app.overlay == Overlay.Devices, tipAbove = true)
            RoundKey(YoinSymbols.Lyrics, stringResource(Res.string.bar_panel), { app.togglePanel() }, keys = "$CMD ⇧ P", selected = m.panelOpen, tipAbove = true)
            RoundKey(YoinSymbols.EditNote, stringResource(Res.string.bar_note), { app.writeNoteNow() }, keys = "$CMD N", tipAbove = true, enabled = item != null)
        }
    }
}

@Composable
private fun SongBlock(app: YoinApp, item: TrackItem, score: Float?, liked: Boolean, showScore: Boolean) {
    Tip(item.track.album ?: item.track.title, null, above = true) {
        CoverImage(
            item.track.coverUrl,
            Modifier.size(52.dp).pointerHoverIcon(PointerIcon.Hand).clickable { app.togglePanel(PanelTab.LYRICS) },
            YoinArtworkShapes.Thumb, requestSize = 104.dp,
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
 * Yoin Now Playing's transport, folded into the bar (SPEC item 4, the owner's sketch): the PAUSE pill and
 * Next on top; Previous and the long wave with its times below, the pill and Previous on one start edge.
 */
@Composable
fun Transport(app: YoinApp, s: DesktopPlaybackState, pos: Long, dur: Long, waveWidth: Dp, modifier: Modifier = Modifier, big: Boolean = false) {
    val enabled = s.current != null
    val keyH = if (big) 48.dp else 36.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (big) 8.dp else 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayPill(s.isPlaying, enabled, keyH) { app.togglePlay() }
            TonalKey(YoinSymbols.SkipNextFilled, stringResource(Res.string.bar_next), "$CMD →", keyH, enabled) { app.player.next() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TonalKey(YoinSymbols.SkipPreviousFilled, stringResource(Res.string.bar_previous), "$CMD ←", keyH, enabled) { app.player.previous() }
            Text(
                formatTrackDuration(pos), style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp, end = 8.dp).widthIn(min = 34.dp),
            )
            WaveProgressBar(
                progress = if (dur > 0) pos.toFloat() / dur else 0f,
                durationMs = dur,
                onSeek = { f -> app.player.seekTo((f * dur).toLong()) },
                isPlaying = s.isPlaying,
                height = 28.dp,
                modifier = Modifier.width(waveWidth),
            )
            Text(
                "-" + formatTrackDuration((dur - pos).coerceAtLeast(0)), style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp).widthIn(min = 40.dp),
            )
        }
    }
}

/** The big PAUSE / PLAY pill (Yoin NP's tr-play). */
@Composable
private fun PlayPill(playing: Boolean, enabled: Boolean, h: Dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val w by animateDpAsState(if (playing) h * 2.9f else h * 2.6f, YoinMotion.spatialSpring())
    val bg by animateColorAsState(
        if (hovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f) else MaterialTheme.colorScheme.primary,
        YoinMotion.fastEffectsSpec(),
    )
    Tip(stringResource(if (playing) Res.string.bar_pause_pill else Res.string.bar_play_pill), "Space", above = true) {
        Box(
            Modifier.width(w).height(h).clip(YoinShapeTokens.Full).background(if (enabled) bg else bg.copy(alpha = 0.4f))
                .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(playing, transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()) togetherWith fadeOut(YoinMotion.fastEffectsSpec()) }) { p ->
                Text(
                    stringResource(if (p) Res.string.bar_pause_pill else Res.string.bar_play_pill).uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = (h.value * 0.36f).sp, letterSpacing = 0.6.sp),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** A round tonal key (Yoin NP's Next / Previous). */
@Composable
private fun TonalKey(icon: ImageVector, label: String, keys: String, size: Dp, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(
        if (hovered) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        YoinMotion.fastEffectsSpec(),
    )
    Tip(label, keys, above = true) {
        Box(
            Modifier.size(size).clip(CircleShape).background(bg).hoverable(source).pointerHoverIcon(PointerIcon.Hand)
                .clickable(source, null, enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(size * 0.5f))
        }
    }
}
