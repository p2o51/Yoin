/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/WaveProgressBar.kt (Android).
 * Changes: no haptics, no note-anchor magnet, no tip-page acted scrub; the preview bubble shows on
 * hover as well as press (a pointer can point without pressing); R.string → none needed.
 */
package com.gpo.yoin.desktop.ported.component

import com.gpo.yoin.desktop.app.latencyLive
import com.gpo.yoin.desktop.app.latencyTarget
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val SeekTouchHeight = 18.dp

/** After a seek, the bar shows where it went for up to this long while the player catches up. */
private const val SEEK_HOLD_MS = 1_500L
private val SeekWaveLength = 24.dp
internal const val SeekWaveAmplitudeScale = 0.28f

/** Full wave while playing, flat while paused: never shaped by progress (Android seekWaveAmplitude). */
internal fun seekWaveAmplitude(isPlaying: Boolean): Float = if (isPlaying) SeekWaveAmplitudeScale else 0f

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalComposeUiApi::class)
@Composable
fun WaveProgressBar(
    progress: Float,
    durationMs: Long,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    trackColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    progressColor: Color = MaterialTheme.colorScheme.primary,
    height: androidx.compose.ui.unit.Dp = 40.dp,
    // YOI-70: where a drag is (0..1) while the bar is dragged, null when it lets go (the lyrics preview that line).
    onPreview: ((Float?) -> Unit)? = null,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var hoverFraction by remember { mutableStateOf<Float?>(null) }
    var trackWidthPx by remember { mutableIntStateOf(1) }
    var labelWidthPx by remember { mutableIntStateOf(0) }

    val settled = progress.coerceIn(0f, 1f)
    // The playhead ticks a few times a second: glide linearly between ticks; big jumps snap.
    val glided = remember { Animatable(settled) }
    LaunchedEffect(settled) {
        if (kotlin.math.abs(settled - glided.value) > 0.06f) {
            glided.snapTo(settled)
        } else {
            glided.animateTo(settled, tween(300, easing = LinearEasing))
        }
    }
    // YOI-61 phase 3: where the pointer let go, shown until the player reports it (no flash back to the old spot).
    var committed by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(committed, settled) {
        val c = committed ?: return@LaunchedEffect
        if (kotlin.math.abs(settled - c) < 0.01f) {
            glided.snapTo(settled)
            committed = null
        } else {
            kotlinx.coroutines.delay(SEEK_HOLD_MS)
            committed = null
        }
    }
    val latestPlaying = rememberUpdatedState(isPlaying)
    val latestSettled = rememberUpdatedState(settled)
    val indicatorProgress: () -> Float = remember(glided) {
        {
            val c = committed
            when {
                isDragging -> dragFraction
                c != null -> c
                !latestPlaying.value -> latestSettled.value
                else -> glided.value
            }
        }
    }
    val latestSeek = rememberUpdatedState(onSeek)
    val latestPreview = rememberUpdatedState(onPreview)
    val base = WavyProgressIndicatorDefaults.linearIndicatorStroke
    val stroke = remember(base) { Stroke(width = base.width * 0.92f, cap = base.cap) }
    val trackStroke = remember(stroke) { Stroke(width = stroke.width, cap = StrokeCap.Butt) }
    val amplitude: (Float) -> Float = remember { { _ -> seekWaveAmplitude(latestPlaying.value) } }

    // Counted always (an atomic increment): the latency probe and the tests read how often this recomposes.
    androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("wave") }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .latencyTarget("wave")
            .latencyLive("wave") { (indicatorProgress() * 1000).roundToInt() }
            .pointerHoverIcon(PointerIcon.Hand)
            .onPointerEvent(PointerEventType.Move) { e ->
                if (!isDragging) hoverFraction = (e.changes.first().position.x / trackWidthPx).coerceIn(0f, 1f)
            }
            .onPointerEvent(PointerEventType.Exit) { hoverFraction = null }
            // YOI-61 phase 3, Spotify's bar: the press seeks (the playhead and the sound jump there at once), the
            // pointer drags it from the first pixel (no slop), the release commits where it ended.
            .pointerInput(durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                    down.consume()
                    fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                    val start = at(down.position.x)
                    dragFraction = start
                    hoverFraction = start
                    isDragging = true
                    latestSeek.value(start)
                    var last = start
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) {
                                c.consume()
                                break
                            }
                            if (c.positionChange() != androidx.compose.ui.geometry.Offset.Zero) {
                                last = at(c.position.x)
                                dragFraction = last
                                hoverFraction = last
                                latestPreview.value?.invoke(last)
                                c.consume()
                            }
                        }
                    } finally {
                        if (last != start) latestSeek.value(last)
                        latestPreview.value?.invoke(null)
                        committed = last
                        isDragging = false
                    }
                }
            },
    ) {
        // The time bubble: only it reads where the pointer is, so moving over the bar recomposes the bubble alone.
        val previewShown by remember { derivedStateOf { isDragging || hoverFraction != null } }
        if (previewShown && durationMs > 0) {
            val previewAt = { if (isDragging) dragFraction else hoverFraction ?: 0f }
            Surface(
                shape = YoinShapeTokens.Full,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { labelWidthPx = it.width }
                    .offset {
                        val x = trackWidthPx * previewAt() - labelWidthPx / 2f
                        IntOffset(x.roundToInt().coerceIn(0, (trackWidthPx - labelWidthPx).coerceAtLeast(0)), -(26.dp.roundToPx()))
                    },
            ) {
                SeekTime(durationMs, previewAt)
            }
        }
        LinearWavyProgressIndicator(
            progress = indicatorProgress,
            // Drawing only: the caller's slider semantics speak for the bar (the indicator's own 0..1 progress node read
            // as 0 or 1 to VoiceOver, a second, unlabelled control inside the slider).
            modifier = Modifier.clearAndSetSemantics {}.fillMaxWidth().height(SeekTouchHeight).align(Alignment.Center)
                .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) },
            color = progressColor,
            trackColor = trackColor.copy(alpha = 0.22f),
            stroke = stroke,
            trackStroke = trackStroke,
            gapSize = 1.dp,
            stopSize = 0.dp,
            amplitude = amplitude,
            wavelength = SeekWaveLength,
            waveSpeed = if (isPlaying) SeekWaveLength else 0.dp,
        )
    }
}

@Composable
private fun SeekTime(durationMs: Long, at: () -> Float) {
    Text(
        formatTrackDuration((durationMs * at()).roundToLong()),
        style = MaterialTheme.typography.labelMedium.withTabularFigures(),
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** m:ss, or h:mm:ss past an hour (Android DurationFormat.formatTrackDurationMs). */
fun formatTrackDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
