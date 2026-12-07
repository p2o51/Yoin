package com.gpo.yoin.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/*
 * The bar's playback keys (owner 2026-12-03, after the Mac Spotify and Apple Music players): on the
 * centred bar of a Medium or Expanded window the now-playing pill carries previous / play-pause / next
 * at its end, and a thin progress line along its foot in place of the progress wash; an Expanded
 * window with room adds the time played and the time left beside the keys. The portrait bar of a
 * phone never shows them. The keys call the same actions as Now Playing's controls.
 */

/** Where the playhead is, for the times beside the bar's keys. */
@Immutable
data class BarPlayhead(val positionMs: Long, val durationMs: Long)

/** The bar's playback actions and playhead, handed down from the window that owns the player. */
@Stable
class BarTransport(
    val onTogglePlayPause: () -> Unit,
    val onSkipNext: () -> Unit,
    val onSkipPrevious: () -> Unit,
    /** The playhead; read only while the times show. */
    val playhead: Flow<BarPlayhead>,
    val initialPlayhead: () -> BarPlayhead,
)

/** The window's bar transport; null where the window has none (the keys never show). */
val LocalBarTransport = compositionLocalOf<BarTransport?> { null }

/** How much of the bar's playback keys and of their times a pill shows, each 0 … 1. */
@Immutable
data class BarTransportReveal(val keys: Float, val times: Float) {
    companion object {
        val None = BarTransportReveal(0f, 0f)
    }
}

/**
 * The keys grow in as the pill widens past [BarKeysFrom] (they are whole from [BarKeysFull]); the
 * times join on an Expanded ([wide]) window from [BarTimesFrom] to [BarTimesFull]. Only the centred
 * bar, and only while a song is there. Pure, so the bar's morph and the detail windows' twin agree.
 */
fun barTransportReveal(pillWidth: Dp, centered: Boolean, wide: Boolean, hasTrack: Boolean): BarTransportReveal {
    if (!centered || !hasTrack) return BarTransportReveal.None
    val keys = ((pillWidth - BarKeysFrom) / (BarKeysFull - BarKeysFrom)).coerceIn(0f, 1f)
    val times = if (wide) ((pillWidth - BarTimesFrom) / (BarTimesFull - BarTimesFrom)).coerceIn(0f, 1f) else 0f
    return BarTransportReveal(keys = keys, times = minOf(times, keys))
}

/**
 * Previous, play / pause and next, with the time played before them and the time left after them as
 * [times] reveals it. [contentColor] is the pill's ink; play / pause sits in a filled [accent] circle.
 */
@Composable
internal fun BarTransportKeys(
    transport: BarTransport,
    isPlaying: Boolean,
    times: Float,
    contentColor: Color,
    accent: Color,
    onAccent: Color,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (times > 0f) {
            BarTimes(transport = transport, times = times, contentColor = contentColor) { elapsed, _ -> elapsed }
        }
        BarKey(
            label = stringResource(R.string.np_cd_skip_previous),
            onClick = {
                haptics.performTick()
                transport.onSkipPrevious()
            },
        ) {
            Icon(
                imageVector = YoinSymbols.SkipPreviousFilled,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(BarKeyIconSize),
            )
        }
        BarKey(
            label = stringResource(if (isPlaying) R.string.np_cd_transport_pause else R.string.np_cd_transport_play),
            onClick = {
                haptics.performClick()
                transport.onTogglePlayPause()
            },
        ) {
            Box(
                modifier = Modifier
                    .size(BarPlayDisc)
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberPlayPauseSymbolPainter(playing = isPlaying),
                    contentDescription = null,
                    tint = onAccent,
                    modifier = Modifier.size(BarKeyIconSize),
                )
            }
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
        if (times > 0f) {
            BarTimes(transport = transport, times = times, contentColor = contentColor) { _, left -> left }
        }
    }
}

@Composable
private fun BarKey(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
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
            .semantics { contentDescription = label }
            .handPointer(),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** One of the two times, [pick]ed from (played, left); it reads the playhead in its own scope. */
@Composable
private fun BarTimes(
    transport: BarTransport,
    times: Float,
    contentColor: Color,
    pick: (String, String) -> String,
) {
    val playhead by remember(transport) {
        transport.playhead
            .map { BarPlayhead(it.positionMs / 1000L * 1000L, it.durationMs) }
            .distinctUntilChanged()
    }.collectAsState(initial = transport.initialPlayhead())
    val elapsed = formatTrackDurationMs(playhead.positionMs)
    val left = "-" + formatTrackDurationMs((playhead.durationMs - playhead.positionMs).coerceAtLeast(0L))
    Text(
        text = pick(elapsed, left),
        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
        color = contentColor.copy(alpha = BarTimeAlpha * times),
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(BarTimeWidth * times),
    )
}

/** The keys' touch width: the centred bar's 44dp buttons. */
private val BarKeySize = 44.dp
private val BarKeyIconSize = 20.dp
private val BarPlayDisc = 34.dp
private val BarTimeWidth = 44.dp
private const val BarTimeAlpha = 0.72f

/** The keys' full width, and the two times'. */
internal val BarKeysWidth = BarKeySize * 3
internal val BarTimesWidth = BarTimeWidth * 2

/** The pill widths the keys and times grow in over. */
private val BarKeysFrom = 300.dp
private val BarKeysFull = 340.dp
private val BarTimesFrom = 420.dp
private val BarTimesFull = 450.dp
