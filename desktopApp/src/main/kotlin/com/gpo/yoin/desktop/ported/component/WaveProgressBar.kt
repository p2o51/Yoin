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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val SeekTouchHeight = 18.dp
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
    val latestPlaying = rememberUpdatedState(isPlaying)
    val latestSettled = rememberUpdatedState(settled)
    val indicatorProgress: () -> Float = remember(glided) {
        {
            when {
                isDragging -> dragFraction
                !latestPlaying.value -> latestSettled.value
                else -> glided.value
            }
        }
    }
    val base = WavyProgressIndicatorDefaults.linearIndicatorStroke
    val stroke = remember(base) { Stroke(width = base.width * 0.92f, cap = base.cap) }
    val trackStroke = remember(stroke) { Stroke(width = stroke.width, cap = StrokeCap.Butt) }
    val amplitude: (Float) -> Float = remember { { _ -> seekWaveAmplitude(latestPlaying.value) } }

    if (com.gpo.yoin.desktop.app.LatencyProbe.enabled) androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("wave") }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .latencyTarget("wave")
            .latencyLive("wave") { (indicatorProgress() * 1000).roundToInt() }
            .pointerHoverIcon(PointerIcon.Hand)
            .onPointerEvent(PointerEventType.Move) { e ->
                hoverFraction = (e.changes.first().position.x / trackWidthPx).coerceIn(0f, 1f)
            }
            .onPointerEvent(PointerEventType.Exit) { hoverFraction = null }
            .pointerInput(durationMs) {
                detectTapGestures { offset -> onSeek((offset.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        isDragging = true
                        dragFraction = (o.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        onSeek(dragFraction)
                        isDragging = false
                    },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        hoverFraction = dragFraction
                    },
                )
            },
    ) {
        val preview = if (isDragging) dragFraction else hoverFraction
        if (preview != null && durationMs > 0) {
            Surface(
                shape = YoinShapeTokens.Full,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { labelWidthPx = it.width }
                    .offset {
                        val x = trackWidthPx * preview - labelWidthPx / 2f
                        IntOffset(x.roundToInt().coerceIn(0, (trackWidthPx - labelWidthPx).coerceAtLeast(0)), -(26.dp.roundToPx()))
                    },
            ) {
                Text(
                    formatTrackDuration((durationMs * preview).roundToLong()),
                    style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        LinearWavyProgressIndicator(
            progress = indicatorProgress,
            modifier = Modifier.fillMaxWidth().height(SeekTouchHeight).align(Alignment.Center)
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

/** m:ss, or h:mm:ss past an hour (Android DurationFormat.formatTrackDurationMs). */
fun formatTrackDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
