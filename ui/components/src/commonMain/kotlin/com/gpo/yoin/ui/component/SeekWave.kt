package com.gpo.yoin.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.LocalYoinMotionSpecs
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext

/** The wave's own height. */
val SeekWaveHeight = 18.dp
private val SeekWaveLength = 24.dp
const val SeekWaveAmplitudeScale = 0.28f

/** The largest step (of the song) the playhead glides over; more than that is a seek or another song, and it snaps. */
internal const val GlideReach = 0.06f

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
fun seekWaveAmplitude(isPlaying: Boolean): Float = if (isPlaying) SeekWaveAmplitudeScale else 0f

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

/**
 * Where the wave's head is. The player reports a few times a second, so the head glides linearly between reports
 * instead of stepping. Big deltas (seek, track change) snap: a 300ms backwards sweep would read as a glitch.
 */
@Composable
fun rememberPlayhead(settled: Float, animating: Boolean = true): Animatable<Float, AnimationVector1D> {
    val playhead = remember { Animatable(settled) }
    val glide = LocalYoinMotionSpecs.current.playhead()
    LaunchedEffect(settled, animating) {
        // Hidden: snap. Shown again: the first tick snaps too, so the head
        // never sweeps over the time it spent hidden.
        if (!animating || abs(settled - playhead.value) > GlideReach) {
            playhead.snapTo(settled)
        } else {
            playhead.animateTo(targetValue = settled, animationSpec = glide)
        }
    }
    return playhead
}

/**
 * The song's wave, drawing only: M3's wavy indicator travelling while [isPlaying], flat while paused. [progress] is
 * read as it draws. False [animating] stops the travel of a wave nobody sees.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SeekWave(
    progress: () -> Float,
    isPlaying: Boolean,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    animating: Boolean = true,
) {
    val latestPlaying = rememberUpdatedState(isPlaying)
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

    LinearWavyProgressIndicator(
        progress = progress,
        modifier = modifier.height(SeekWaveHeight),
        color = color,
        trackColor = trackColor,
        stroke = indicatorStroke,
        trackStroke = trackStroke,
        gapSize = 1.dp,
        stopSize = 0.dp,
        amplitude = waveAmplitude,
        wavelength = SeekWaveLength,
        waveSpeed = if (isPlaying && animating) SeekWaveLength else 0.dp,
    )
}

/** The time a scrub would jump to, over the bar. */
@Composable
fun SeekTimeBubble(
    text: String,
    colors: Pair<Color, Color>,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = colors.first,
        animationSpec = LocalYoinMotionSpecs.current.effects(),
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
            text = text,
            style = MaterialTheme.typography.labelLarge.withTabularFigures(),
            color = colors.second,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
