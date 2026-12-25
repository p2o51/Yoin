@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.ui.component.toComposePath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Whether something fills the window over the Inbox (Now Playing): what moves here without end rests meanwhile. */
internal val LocalInboxCovered = compositionLocalOf<() -> Boolean> { { false } }

/** The empty Inbox's drawing ([InboxEmptyArt]). */
internal const val InboxEmptyTag = "inboxEmpty"

/**
 * An empty Inbox: one cover with nobody's name on it, a sun over slow water, on a shape that keeps turning into the
 * next kind's. No words but for a screen reader. It grows out of where the last piece was, and turns into the first that comes. [onSeen]: whether
 * any of it is still there to see; what belongs under the wall waits for that.
 */
@Composable
internal fun InboxEmptyArt(shown: Boolean, stage: InboxStage, springs: InboxSprings, modifier: Modifier = Modifier, onSeen: (Boolean) -> Unit = {}) {
    val seen by rememberUpdatedState(onSeen)
    val there = remember { Animatable(if (shown) 1f else 0f) }
    var drawn by remember { mutableStateOf(shown) }
    LaunchedEffect(shown) {
        if (shown) {
            drawn = true
            seen(true)
            if (there.value < 1f) {
                delay(AfterLastMs)
                there.animateTo(1f, springs.slow)
            }
        } else {
            val leaving = launch { there.to(0f, springs.slow) }
            snapshotFlow { there.value }.first { it < Unseen }
            leaving.cancelAndJoin()
            there.snapTo(0f)
            drawn = false
            seen(false)
        }
    }
    if (!drawn) return
    val scheme = MaterialTheme.colorScheme
    val still = springs.reduced || InboxInspection.still
    var time by remember { mutableFloatStateOf(StillTime) }
    var turn by remember { mutableIntStateOf(0) }
    val turning = remember { Animatable(0f) }
    if (!still && !LocalInboxCovered.current()) {
        LaunchedEffect(Unit) {
            val from = time
            val start = withInfiniteAnimationFrameNanos { it }
            while (true) withInfiniteAnimationFrameNanos { time = from + (it - start) / 1e9f }
        }
        LaunchedEffect(Unit) {
            while (true) {
                delay(TurnMs)
                turning.animateTo(1f, springs.slow)
                turn = (turn + 1) % Kinds.size
                turning.snapTo(0f)
            }
        }
    }
    val morphs = remember { Kinds.indices.map { Morph(Kinds[it].polygon(), Kinds[(it + 1) % Kinds.size].polygon()) } }
    val dark = scheme.surface.luminance() < 0.5f
    val colors = remember(scheme, dark) {
        if (dark) {
            listOf(
                scheme.surfaceContainerHighest,
                scheme.primaryContainer,
                lerp(scheme.primary, scheme.surface, 0.62f),
                lerp(scheme.primary, scheme.surface, 0.42f),
                lerp(scheme.primary, scheme.surface, 0.2f),
            )
        } else {
            listOf(
                scheme.surfaceContainerHighest,
                Color.White,
                lerp(scheme.primaryContainer, scheme.primary, 0.25f),
                lerp(scheme.primaryContainer, scheme.primary, 0.6f),
                scheme.primary,
            )
        }
    }
    val words = stringResource(R.string.inbox_empty)
    Canvas(modifier.testTag(InboxEmptyTag).semantics { if (shown) contentDescription = words }) {
        val p = there.value
        if (p < Unseen) return@Canvas
        val full = min(if (size.width >= 600.dp.toPx()) 320.dp.toPx() else 248.dp.toPx(), min(size.width, size.height) * 0.72f)
        val rest = Offset(size.width / 2, size.height * 0.46f)
        // The first piece that comes takes it over: it draws back into that place.
        val first = if (shown) null else stage.wall.plan?.slots?.firstOrNull()
        val from = first?.let { Offset(it.x + it.k / 2, it.y + it.k / 2) } ?: rest
        val least = first?.let { it.k * 0.55f } ?: 0f
        val side = (least + (full - least) * p).coerceAtLeast(1f)
        val at = Offset(from.x + (rest.x - from.x) * p, from.y + (rest.y - from.y) * p)
        val alpha = (p / 0.06f).coerceIn(0f, 1f)
        val breath = side * (1f + 0.012f * sin(time * 0.7f))
        val shape = morphs[turn].toComposePath(turning.value.coerceIn(0f, 1f))
        shape.transform(
            Matrix().apply {
                translate(at.x - breath / 2, at.y - breath / 2)
                scale(breath, breath)
            },
        )
        drawPath(shape, scheme.primaryContainer, alpha)
        val cover = side * InboxCoverShare
        val drift = Offset(3.dp.toPx() * sin(time * 0.5f), 3.dp.toPx() * cos(time * 0.43f))
        drawWater(Rect(Offset(at.x + side / 2 - cover, at.y + side / 2 - cover) + drift, Size(cover, cover)), colors, time, alpha)
    }
}

/** A sun over three waves, 200 by 200 in [box]. */
private fun DrawScope.drawWater(box: Rect, colors: List<Color>, time: Float, alpha: Float) {
    val unit = box.width / 200f
    val corner = min(12.dp.toPx(), box.width * 0.06f)
    clipPath(Path().apply { addRoundRect(RoundRect(box, CornerRadius(corner, corner))) }) {
        drawRect(colors[0], box.topLeft, box.size, alpha)
        drawCircle(colors[1], 30f * unit, box.topLeft + Offset(132f, 84f + 14f * sin(time * 0.22f)) * unit, alpha)
        drawPath(swell(box, unit, 112f, 7f, 190f, time * 0.5f), colors[2], alpha)
        drawPath(swell(box, unit, 138f, 8f, 160f, 2f - time * 0.62f), colors[3], alpha)
        drawPath(swell(box, unit, 166f, 7f, 210f, 4f + time * 0.74f), colors[4], alpha)
    }
}

private fun swell(box: Rect, unit: Float, y: Float, height: Float, length: Float, phase: Float) = Path().apply {
    moveTo(box.left, box.bottom)
    var x = 0f
    while (x <= 200f) {
        val at = y + height * sin(phase + x / length * 2 * PI.toFloat()) + 0.3f * height * sin(phase * 1.7f + x / length * 14f)
        lineTo(box.left + x * unit, box.top + at * unit)
        x += 4f
    }
    lineTo(box.right, box.bottom)
    close()
}

private val Kinds = listOf(InboxKind.Song, InboxKind.Album, InboxKind.Playlist)
/** So small that nothing of it is drawn. */
private const val Unseen = 0.004f
private const val AfterLastMs = 260L
private const val TurnMs = 4_200L

/** Where the water stands when nothing moves. */
private const val StillTime = 1.4f
