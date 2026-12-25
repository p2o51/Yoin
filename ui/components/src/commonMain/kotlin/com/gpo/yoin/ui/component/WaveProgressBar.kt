package com.gpo.yoin.ui.component

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.text.UiText
import com.gpo.yoin.ui.text.uiText
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.delay

private val BubbleAboveGap = 4.dp

/**
 * The progress bar under a finger: a tap seeks, a drag previews and seeks when it lets go. The desktop's bar, which
 * a mouse points at and presses, is its own (`SeekBar`), drawn with the same [SeekWave] and [SeekTimeBubble].
 */
@Composable
fun WaveProgressBar(
    progress: Float,
    buffered: Float,
    durationMs: Long,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    progressColor: Color = MaterialTheme.colorScheme.primary,
    // The scrub's time bubble, and the same on a note.
    bubbleColors: Pair<Color, Color> =
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
    noteColors: Pair<Color, Color> = MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary,
    // Song-moment note anchors: scrubbing across one ticks the haptics and
    // the preview bubble reads "Note" while the thumb sits on it.
    noteAnchorsMs: List<Long> = emptyList(),
    // False while the bar is hidden (Now Playing's transport under the
    // expanded lyrics: 0 dp tall, alpha 0): the wave stops travelling and the
    // playhead snaps instead of gliding, so nothing draws for an invisible bar.
    animating: Boolean = true,
    // The tip page's demo: a scrub it acts out, as a fraction of the bar (null
    // = none). Null in the app, where only the finger scrubs.
    actedScrub: (() -> Float?)? = null,
    // The fraction under a finger on the bar while it presses or drags, null
    // once it lifts (Now Playing's background lights the spot).
    onScrubPreview: ((Float?) -> Unit)? = null,
    // The desktop playback bar: the bar is only the wave's own height, and the
    // scrub's time bubble floats above it (over the keys) instead of in a
    // 22dp band reserved over the wave.
    bubbleAbove: Boolean = false,
    // YOI-70 (51): while the bar is dragged, an oval × rides above the finger; slide up onto it and let go, and the
    // drag is called off (no seek; the preview goes back to the song's own time while the finger is on it). The ×
    // is drawn by the screen (nothing clips it there): [onCancelMark] gets its centre in root px and whether the
    // finger is on it, null once the drag ends. Null = no ×.
    onCancelMark: ((center: Offset?, hot: Boolean) -> Unit)? = null,
) {
    val cancelMark = onCancelMark != null
    val haptics = rememberYoinHaptics()
    val noteAnchorFractions = remember(noteAnchorsMs, durationMs) {
        if (durationMs <= 0L) emptyList()
        else noteAnchorsMs.map { (it.toFloat() / durationMs).coerceIn(0f, 1f) }.sorted()
    }
    // "On a note" window: ±1.5s of song, floored at 1% of the bar so short
    // songs stay hittable and long songs don't turn the whole bar into Note.
    val noteWindow = if (durationMs > 0L) {
        (1_500f / durationMs).coerceAtLeast(0.01f)
    } else {
        0f
    }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    // True finger position; dragFraction is its magnetized projection.
    var rawDragFraction by remember { mutableFloatStateOf(0f) }
    var snappedAnchor by remember { mutableStateOf<Float?>(null) }
    var previewFraction by remember { mutableStateOf<Float?>(null) }
    // YOI-70: the finger is on the ×, and where it is along the bar (px) for the × to ride above
    var cancelHover by remember { mutableStateOf(false) }
    var fingerX by remember { mutableFloatStateOf(0f) }
    var barRoot by remember { mutableStateOf(Offset.Zero) }
    val latestOnScrubPreview by rememberUpdatedState(onScrubPreview)
    val latestActedScrub by rememberUpdatedState(actedScrub)
    LaunchedEffect(Unit) {
        snapshotFlow { previewFraction ?: latestActedScrub?.invoke() }.collect { latestOnScrubPreview?.invoke(it) }
    }
    // Magnetic note snapping: inside the inner half of the note window the
    // thumb sticks to the anchor; over the outer half it eases back to the
    // finger on a t² ramp that reaches the window edge exactly, so capture
    // and escape are both continuous — a notch, not a wall.
    val magnetized: (Float) -> Float = { raw ->
        val nearest = noteAnchorFractions.minByOrNull { kotlin.math.abs(it - raw) }
        if (nearest == null || noteWindow <= 0f) {
            raw
        } else {
            val d = raw - nearest
            val ad = kotlin.math.abs(d)
            val inner = noteWindow * 0.5f
            when {
                ad >= noteWindow -> raw
                ad <= inner -> nearest
                else -> {
                    val t = (ad - inner) / (noteWindow - inner)
                    (nearest + kotlin.math.sign(d) * noteWindow * t * t).coerceIn(0f, 1f)
                }
            }
        }
    }
    var trackWidthPx by remember { mutableIntStateOf(1) }
    var labelWidthPx by remember { mutableIntStateOf(0) }
    var labelHeightPx by remember { mutableIntStateOf(0) }
    val latestOnCancelMark by rememberUpdatedState(onCancelMark)
    val density = LocalDensity.current
    LaunchedEffect(cancelMark) {
        if (!cancelMark) return@LaunchedEffect
        snapshotFlow {
            if (!isDragging) {
                null
            } else {
                val lift = with(density) { CancelMarkLift.toPx() }
                val half = with(density) { (CancelMarkWidth / 2).toPx() }
                val x = fingerX.coerceIn(half, (trackWidthPx - half).coerceAtLeast(half))
                Offset(barRoot.x + x, barRoot.y - lift) to cancelHover
            }
        }.collect { mark -> latestOnCancelMark?.invoke(mark?.first, mark?.second == true) }
    }
    val acted = actedScrub?.invoke()?.let { magnetized(it.coerceIn(0f, 1f)) }
    val latestActed = rememberUpdatedState(acted)

    val settledProgress = progress.coerceIn(0f, 1f)
    val displayProgress = when {
        isDragging && cancelHover -> settledProgress
        isDragging -> dragFraction
        acted != null -> acted
        previewFraction != null -> previewFraction!!.coerceIn(0f, 1f)
        else -> settledProgress
    }
    val glidedProgress = rememberPlayhead(settledProgress, animating)
    // Read when the indicator draws, not here: the glide moves every frame,
    // and reading it in composition recomposed the bar (and the M3 indicator)
    // on every one of them. The lambda is stable, so the indicator skips.
    val latestSettled = rememberUpdatedState(settledProgress)
    val latestDisplay = rememberUpdatedState(displayProgress)
    val latestPlaying = rememberUpdatedState(isPlaying)
    val indicatorProgress: () -> Float = remember(glidedProgress) {
        {
            when {
                !latestPlaying.value -> latestSettled.value
                isDragging || previewFraction != null || latestActed.value != null -> latestDisplay.value
                // The snap above comes a frame or two after the time beside the bar: a new song's bar starts with it.
                kotlin.math.abs(latestSettled.value - glidedProgress.value) > GlideReach -> latestSettled.value
                else -> glidedProgress.value
            }
        }
    }
    val resolvedTrackColor =
        if (buffered > settledProgress + 0.02f) {
            trackColor.copy(alpha = 0.2f)
        } else {
            trackColor.copy(alpha = 0.14f)
        }

    LaunchedEffect(previewFraction, isDragging) {
        if (!isDragging && previewFraction != null) {
            delay(650)
            previewFraction = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (bubbleAbove) SeekWaveHeight else 40.dp)
            .onGloballyPositioned { barRoot = it.positionInRoot() }
            // YOI-70: the finger's height, seen on the way in (the horizontal drag only reports sideways moves)
            .pointerInput(cancelMark) {
                if (!cancelMark) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull() ?: continue
                        if (!isDragging || !ch.pressed) continue
                        fingerX = ch.position.x.coerceIn(0f, size.width.toFloat())
                        val onMark = ch.position.y <= -(CancelMarkLift - CancelMarkReach).toPx()
                        if (onMark != cancelHover) {
                            cancelHover = onMark
                            previewFraction = if (onMark) null else dragFraction
                            haptics.performTick()
                        }
                    }
                }
            }
            .pointerInput(durationMs) {
                detectTapGestures(
                    onPress = { offset ->
                        val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                        dragFraction = fraction
                        previewFraction = fraction
                        val released = tryAwaitRelease()
                        if (released) {
                            haptics.performLightTick()
                            onSeek(fraction)
                        } else if (!isDragging) {
                            previewFraction = null
                        }
                    },
                )
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        cancelHover = false
                        fingerX = offset.x
                        rawDragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        dragFraction = magnetized(rawDragFraction)
                        previewFraction = dragFraction
                    },
                    onDragEnd = {
                        if (cancelHover) {
                            // let go on the ×: nothing changes
                            haptics.performLightTick()
                            previewFraction = null
                        } else {
                            haptics.performTick()
                            onSeek(dragFraction)
                        }
                        isDragging = false
                        cancelHover = false
                        snappedAnchor = null
                    },
                    onDragCancel = {
                        isDragging = false
                        cancelHover = false
                        previewFraction = null
                        snappedAnchor = null
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        fingerX = change.position.x.coerceIn(0f, size.width.toFloat())
                        val beforeRaw = rawDragFraction
                        rawDragFraction =
                            (rawDragFraction + dragAmount / size.width).coerceIn(0f, 1f)
                        dragFraction = magnetized(rawDragFraction)
                        previewFraction = if (cancelHover) null else dragFraction
                        // Light tick the moment a note captures the thumb…
                        val captured = noteAnchorFractions
                            .minByOrNull { kotlin.math.abs(it - rawDragFraction) }
                            ?.takeIf {
                                kotlin.math.abs(it - rawDragFraction) <= noteWindow * 0.5f
                            }
                        if (captured != null && captured != snappedAnchor) {
                            haptics.performLightTick()
                        }
                        snappedAnchor = captured
                        // …and a full tick per anchor the FINGER sweeps across,
                        // either direction — the notches you feel are your notes.
                        val lo = minOf(beforeRaw, rawDragFraction)
                        val hi = maxOf(beforeRaw, rawDragFraction)
                        if (beforeRaw != rawDragFraction &&
                            noteAnchorFractions.any { it > lo && it <= hi }
                        ) {
                            haptics.performTick()
                        }
                    },
                )
            },
    ) {

        val activePreviewFraction = previewFraction ?: acted
        if (activePreviewFraction != null) {
            val noteLabel = uiText(UiText.wave_note)
            val onNote = noteAnchorFractions.any {
                kotlin.math.abs(activePreviewFraction - it) <= noteWindow
            }
            SeekTimeBubble(
                text = if (onNote) {
                    noteLabel
                } else {
                    formatTrackDurationMs((durationMs.toFloat() * activePreviewFraction).roundToLong())
                },
                colors = if (onNote) noteColors else bubbleColors,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged {
                        labelWidthPx = it.width
                        labelHeightPx = it.height
                    }
                    .offset {
                        val x = (trackWidthPx * activePreviewFraction) - (labelWidthPx / 2f)
                        IntOffset(
                            x = x.roundToInt().coerceIn(0, (trackWidthPx - labelWidthPx).coerceAtLeast(0)),
                            y = if (bubbleAbove) -labelHeightPx - BubbleAboveGap.roundToPx() else 0,
                        )
                    },
            )
        }

        SeekWave(
            progress = indicatorProgress,
            isPlaying = isPlaying,
            animating = animating,
            color = progressColor,
            trackColor = resolvedTrackColor,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .onSizeChanged { trackWidthPx = it.width },
        )
    }
}

// YOI-70: the drag's ×, centred this far above the bar's top, and how far below its centre the finger already counts as on it
val CancelMarkLift = 72.dp
val CancelMarkReach = 30.dp

/** The drag's × (an oval, YOI-70). */
val CancelMarkWidth = 64.dp
val CancelMarkHeight = 44.dp
