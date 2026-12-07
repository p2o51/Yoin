package com.gpo.yoin.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.symbols.SymbolPlayMode
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberPlayModeSymbolPainter
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.repeatOffSlash
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/*
 * The bar's playback keys (owner 2026-12-03, after the Mac Spotify and Apple Music players; trimmed
 * 2026-12-07, YOI-52): on the centred bar of a Medium or Expanded window the now-playing pill carries
 * play / pause, next, shuffle and repeat at its end, plain symbols with no filled disc behind play,
 * and no times or progress line. The portrait bar of a phone never shows them. The keys call the same
 * actions as Now Playing's controls, and shuffle and repeat light the way its play-mode pill's
 * segments do.
 */

/** The bar's playback actions and play mode, handed down from the window that owns the player. */
@Stable
class BarTransport(
    val onTogglePlayPause: () -> Unit,
    val onSkipNext: () -> Unit,
    /** Writes both axes at once, as Now Playing's play-mode button does. */
    val onSetPlayMode: (PlayMode) -> Unit,
    val playMode: Flow<PlayMode>,
    val initialPlayMode: () -> PlayMode,
)

/** The window's bar transport; null where the window has none (the keys never show). */
val LocalBarTransport = compositionLocalOf<BarTransport?> { null }

/** How much of the bar's playback keys a pill shows, 0 … 1. */
@Immutable
data class BarTransportReveal(val keys: Float) {
    companion object {
        val None = BarTransportReveal(0f)
    }
}

/**
 * The keys grow in as the pill widens past [BarKeysFrom] (they are whole from [BarKeysFull]). Only the
 * centred bar, and only while a song is there. Pure, so the bar's morph and the detail windows' twin
 * agree.
 */
fun barTransportReveal(pillWidth: Dp, centered: Boolean, hasTrack: Boolean): BarTransportReveal {
    if (!centered || !hasTrack) return BarTransportReveal.None
    return BarTransportReveal(keys = ((pillWidth - BarKeysFrom) / (BarKeysFull - BarKeysFrom)).coerceIn(0f, 1f))
}

/**
 * Play / pause, next, shuffle and repeat, in that order from the title, all plain symbols in the
 * pill's ink [contentColor]; a lit shuffle or repeat sits on a soft disc of it. Shuffle is a switch;
 * repeat steps all → one → off ([PlayMode.nextRepeat]) and reads its state, and repeat off is struck
 * through, as on Now Playing's split play-mode pill (lit, like its segments, off the default).
 */
@Composable
internal fun BarTransportKeys(
    transport: BarTransport,
    isPlaying: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val playMode by remember(transport) { transport.playMode.distinctUntilChanged() }
        .collectAsState(initial = transport.initialPlayMode())
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarKey(
            label = stringResource(if (isPlaying) R.string.np_cd_transport_pause else R.string.np_cd_transport_play),
            onClick = {
                haptics.performClick()
                transport.onTogglePlayPause()
            },
        ) {
            Icon(
                painter = rememberPlayPauseSymbolPainter(playing = isPlaying),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(BarKeyIconSize),
            )
        }
        BarKey(
            label = stringResource(R.string.np_cd_skip_next),
            onClick = {
                haptics.performTick()
                transport.onSkipNext()
            },
        ) {
            Icon(
                imageVector = YoinSymbols.SkipNextFilled,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(BarKeyIconSize),
            )
        }
        BarShuffleKey(
            playMode = playMode,
            contentColor = contentColor,
            onToggle = {
                haptics.performTick()
                transport.onSetPlayMode(playMode.withShuffle(!playMode.shuffle))
            },
        )
        BarRepeatKey(
            playMode = playMode,
            contentColor = contentColor,
            onClick = {
                haptics.performTick()
                transport.onSetPlayMode(playMode.nextRepeat())
            },
        )
    }
}

@Composable
private fun BarShuffleKey(playMode: PlayMode, contentColor: Color, onToggle: () -> Unit) {
    val label = stringResource(R.string.np_transport_shuffle)
    val interaction = remember { MutableInteractionSource() }
    val lit by animateLit(playMode.shuffle)
    Box(
        modifier = Modifier
            .width(BarKeySize)
            .fillMaxHeight()
            .toggleable(
                value = playMode.shuffle,
                interactionSource = interaction,
                indication = ripple(bounded = false, radius = BarKeySize / 2),
                role = Role.Switch,
                onValueChange = { onToggle() },
            )
            .semantics { contentDescription = label }
            .handPointer()
            .barLitDisc({ lit }, contentColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = rememberPlayModeSymbolPainter(SymbolPlayMode.Shuffle),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(BarKeyIconSize),
        )
    }
}

@Composable
private fun BarRepeatKey(playMode: PlayMode, contentColor: Color, onClick: () -> Unit) {
    val state = stringResource(
        when {
            playMode.repeatOne -> R.string.np_transport_repeat_one
            playMode.repeatOff -> R.string.np_transport_repeat_off
            else -> R.string.np_transport_repeat_all
        },
    )
    // Lit off the default (repeat all), as Now Playing's repeat segment is.
    val lit by animateLit(playMode.repeatMode != PlayMode.RepeatAll.repeatMode)
    val slash by animateFloatAsState(
        targetValue = if (playMode.repeatOff) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "barRepeatOff",
    )
    BarKey(
        label = stringResource(R.string.np_transport_repeat),
        state = state,
        onClick = onClick,
        modifier = Modifier.barLitDisc({ lit }, contentColor),
    ) {
        Icon(
            painter = rememberPlayModeSymbolPainter(
                if (playMode.repeatOne) SymbolPlayMode.RepeatOne else SymbolPlayMode.RepeatAll,
            ),
            contentDescription = null,
            tint = contentColor,
            // No halo: the disc behind is translucent, so a halo would cut a visible gap in it.
            modifier = Modifier
                .size(BarKeyIconSize)
                .repeatOffSlash(slash, contentColor, Color.Transparent),
        )
    }
}

/**
 * A lit shuffle or repeat key: a soft disc of the pill's ink behind its symbol, [lit] of it (0 … 1).
 * The pill's own ink, not the theme's primary: on the pill's container primary barely reads, and in
 * the dark theme not at all. A resting key is a plain symbol, as play / pause and next are.
 */
private fun Modifier.barLitDisc(lit: () -> Float, color: Color): Modifier = drawBehind {
    val f = lit()
    if (f > 0f) drawCircle(color.copy(alpha = color.alpha * BarLitAlpha * f), radius = BarLitDisc.toPx() / 2f)
}

@Composable
private fun animateLit(lit: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (lit) 1f else 0f,
    animationSpec = YoinMotion.defaultEffectsSpec(),
    label = "barPlayModeLit",
)

@Composable
private fun BarKey(
    label: String,
    onClick: () -> Unit,
    state: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(BarKeySize)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = BarKeySize / 2),
                onClickLabel = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                if (state != null) stateDescription = state
            }
            .handPointer()
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * The keys' pitch: 40dp centre to centre (owner 2026-12-07, "紧凑一点儿"). Each key's layout box is that
 * wide and as tall as the pill (44dp); Compose widens a pointer target smaller than 48dp past its
 * bounds, and where two widened targets overlap a touch goes to the nearer key (a touch inside a key's
 * own box is always that key's), so the row still takes 48dp touches without stealing between keys.
 */
internal val BarKeySize = 40.dp
private val BarKeyIconSize = 20.dp

/** A lit shuffle or repeat key's disc: its diameter, and how much of the pill's ink it takes. */
private val BarLitDisc = 34.dp
private const val BarLitAlpha = 0.16f

/** The keys' full width. */
internal val BarKeysWidth = BarKeySize * 4

/** The pill widths the keys grow in over. */
private val BarKeysFrom = 300.dp
private val BarKeysFull = 340.dp
