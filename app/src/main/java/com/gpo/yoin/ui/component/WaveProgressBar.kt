package com.gpo.yoin.ui.component
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

private val SeekTouchHeight = 18.dp
private val BubbleAboveGap = 4.dp
private val SeekWaveLength = 24.dp
internal const val SeekWaveAmplitudeScale = 0.28f

/** The largest step (of the song) the playhead glides over; more than that is a seek or another song, and it snaps. */
private const val GlideReach = 0.06f

// M3E's own amplitude easing (WavyProgressIndicatorKt's Increasing/
// DecreasingAmplitudeAnimationSpec: tween 500ms at 1x), plus a few frames of
// slack before the recheck re-sends the final target.
private const val M3E_AMPLITUDE_TWEEN_NANOS = 500_000_000L
private const val AMPLITUDE_RECHECK_SLACK_NANOS = 50_000_000L

/**
 * The amplitude fraction the scrubber hands M3E's wavy indicator: a step on
 * play state alone. Progress never shapes it, so there is no M3-default flat
 * stretch over a song's first 10% or last 5%.
 */
internal fun seekWaveAmplitude(isPlaying: Boolean): Float = if (isPlaying) SeekWaveAmplitudeScale else 0f

/**
 * Suspends until an amplitude tween M3E starts now has finished, timed the
 * way that tween is timed: frames of this composition's frame clock, against
 * a length stretched by the animator duration scale (re-read every frame, as
 * Compose's own animations do). A wall-clock delay is wrong twice over: at a
 * 2x or 5x animator scale the tween outlasts it, and while
 * CoveredWindowAnimationGate pauses a covered window's frame clock (Now
 * Playing under a detail page) the tween stands still while the delay runs
 * out. Either way the recheck lands inside the tween and is dropped too.
 * Waiting on frames only asks for frame callbacks; it draws nothing, and the
 * tween is asking for the same frames anyway.
 */
private suspend fun awaitM3eAmplitudeTween() {
    val start = withFrameNanos { it }
    do {
        val elapsedNanos = withFrameNanos { it } - start
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        val waitNanos = (M3E_AMPLITUDE_TWEEN_NANOS * scale).toLong() + AMPLITUDE_RECHECK_SLACK_NANOS
    } while (elapsedNanos < waitNanos)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    // The playhead only updates at 4Hz — glide linearly between ticks so the
    // wave head moves continuously instead of stepping. Big deltas (seek,
    // track change) snap: a 300ms backwards sweep would read as a glitch.
    val glidedProgress = remember { Animatable(settledProgress) }
    LaunchedEffect(settledProgress, animating) {
        // Hidden: snap. Shown again: the first tick snaps too, so the head
        // never sweeps over the time it spent hidden.
        if (!animating || kotlin.math.abs(settledProgress - glidedProgress.value) > GlideReach) {
            glidedProgress.snapTo(settledProgress)
        } else {
            glidedProgress.animateTo(
                targetValue = settledProgress,
                animationSpec = tween(durationMillis = 300, easing = LinearEasing),
            )
        }
    }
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
    val baseIndicatorStroke = WavyProgressIndicatorDefaults.linearIndicatorStroke
    val indicatorStroke = remember(baseIndicatorStroke) {
        Stroke(
            width = baseIndicatorStroke.width * 0.92f,
            cap = baseIndicatorStroke.cap,
        )
    }
    val trackStroke = remember(indicatorStroke) {
        Stroke(
            width = indicatorStroke.width,
            cap = StrokeCap.Butt,
        )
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

    // The amplitude is a step on play state and nothing else: a full wave
    // while playing, flat while paused. Two things are deliberately left out.
    // - M3's default indicatorAmplitude, which flattens the first 10% and the
    //   last 5% of every song. The owner wants the scrubber wave flowing for
    //   the whole song (10-08, 10-10), so progress never shapes it.
    // - Any value that moves frame by frame (the old effect-spring
    //   multiplier). M3E eases amplitude changes itself with a 500ms tween
    //   and DROPS every new target that arrives while that tween runs, so a
    //   moving value only had its first frame sampled: the wave went flat
    //   after a resume and stayed wavy after a pause.
    // A step survives a single toggle, but a second one inside the tween (a
    // quick pause/resume, a Spotify isPaused blip) is still dropped, and a
    // paused bar has nothing else that rebuilds M3E's draw cache. So once
    // the tween has had time to finish, amplitudeRecheck is bumped: the
    // amplitude lambda reads it inside M3E's observed cache block, the cache
    // rebuilds, and M3E receives the final target once more. "Had time" is
    // counted on the tween's own clock (awaitM3eAmplitudeTween), never on
    // the wall clock.
    val amplitudeRecheck = remember { mutableIntStateOf(0) }
    LaunchedEffect(isPlaying) {
        awaitM3eAmplitudeTween()
        amplitudeRecheck.intValue++
    }
    val waveAmplitude: (Float) -> Float = remember {
        { _ ->
            // Read only to be observed; see amplitudeRecheck above.
            amplitudeRecheck.intValue
            seekWaveAmplitude(isPlaying = latestPlaying.value)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (bubbleAbove) SeekTouchHeight else 40.dp)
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
            val noteLabel = stringResource(R.string.cmp_wave_note)
            val onNote = noteAnchorFractions.any {
                kotlin.math.abs(activePreviewFraction - it) <= noteWindow
            }
            PreviewTimeBubble(
                timeText = if (onNote) {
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

        LinearWavyProgressIndicator(
            progress = indicatorProgress,
            modifier = Modifier
                .fillMaxWidth()
                .height(SeekTouchHeight)
                .align(Alignment.BottomCenter)
                .onSizeChanged { trackWidthPx = it.width },
            color = progressColor,
            trackColor = resolvedTrackColor,
            stroke = indicatorStroke,
            trackStroke = trackStroke,
            gapSize = 1.dp,
            stopSize = 0.dp,
            amplitude = waveAmplitude,
            wavelength = SeekWaveLength,
            waveSpeed = if (isPlaying && animating) SeekWaveLength else 0.dp,
        )
    }
}

@Composable
private fun PreviewTimeBubble(
    timeText: String,
    colors: Pair<Color, Color>,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = colors.first,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "previewBubble",
    )
    Surface(
        modifier = modifier,
        shape = YoinShapeTokens.Full,
        color = container,
        tonalElevation = 4.dp,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelLarge.withTabularFigures(),
            color = colors.second,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun WaveProgressBarPreview() {
    YoinTheme {
        Box(modifier = Modifier.padding(24.dp)) {
            WaveProgressBar(
                progress = 0.42f,
                buffered = 0.72f,
                durationMs = 220_000L,
                onSeek = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// YOI-70: the drag's ×, centred this far above the bar's top, and how far below its centre the finger already counts as on it
internal val CancelMarkLift = 72.dp
internal val CancelMarkReach = 30.dp

/** The drag's × (an oval, YOI-70). */
internal val CancelMarkWidth = 64.dp
internal val CancelMarkHeight = 44.dp
