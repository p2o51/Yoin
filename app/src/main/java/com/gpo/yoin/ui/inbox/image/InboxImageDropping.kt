package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlinx.coroutines.launch

/**
 * The songs sent off while words are chosen and the list is folded away: each falls into 完成, which counts it once it is
 * there ([count]) and gives a little under it ([stir]); one that was on the list already only does that.
 */
@Stable
internal class ImageDropping {
    class Drop(val n: Int, val words: String) {
        val fall = Animatable(0f)
    }

    val air = mutableStateListOf<Drop>()
    var count by mutableIntStateOf(0)
    val stir = Animatable(0f)
}

/** [folds]: the list is out of sight; else what is sent to it falls into it ([ImageFalling]). */
@Composable
internal fun rememberDropping(state: InboxImageScreenState, folds: Boolean): ImageDropping {
    val springs = rememberInboxSprings()
    val scope = rememberCoroutineScope()
    val dropping = remember { ImageDropping().apply { count = state.added.size } }
    // What fell or stirred before the page was built has done so.
    val seen = remember { intArrayOf(state.dropped?.n ?: 0, state.nudged?.n ?: 0) }
    suspend fun stirs() {
        if (springs.reduced) return
        dropping.stir.animateTo(1f, springs.quick)
        dropping.stir.animateTo(0f, springs.place)
    }
    LaunchedEffect(state.dropped) {
        val beat = state.dropped?.takeIf { it.n > seen[0] } ?: return@LaunchedEffect
        seen[0] = beat.n
        if (!folds || springs.reduced) return@LaunchedEffect
        val drop = ImageDropping.Drop(beat.n, beat.words)
        dropping.air += drop
        scope.launch {
            drop.fall.animateTo(1f, springs.place)
            dropping.air -= drop
        }
    }
    LaunchedEffect(state.nudged) {
        val beat = state.nudged?.takeIf { it.n > seen[1] } ?: return@LaunchedEffect
        seen[1] = beat.n
        if (folds) stirs()
    }
    val still = dropping.air.isEmpty()
    LaunchedEffect(state.added.size, still, state.mode) {
        // Once 完成 is pressed it goes as it is.
        if (state.mode != ImageMode.Words || !still || dropping.count == state.added.size) return@LaunchedEffect
        val more = state.added.size > dropping.count
        dropping.count = state.added.size
        if (more) stirs()
    }
    return dropping
}

/** The words in the air: out of the field they were in ([fieldWidth]), down behind the key that ends it. */
@Composable
internal fun BoxScope.ImageDropping(dropping: ImageDropping, live: LivePlan, fieldLeft: () -> Float, fieldWidth: () -> Float) {
    val scheme = MaterialTheme.colorScheme
    dropping.air.forEach { drop ->
        key(drop.n) {
            val at = { drop.fall.value }
            fun wide() = lerp(fieldWidth(), minOf(fieldWidth(), live.columnWidth.value * .6f), at())
            fun high() = lerp(live.toolsHeight.value, ImageBarHeight * .6f, at())
            Box(
                Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .at(
                        { lerp(fieldLeft() + fieldWidth() / 2, live.columnLeft.value + live.columnWidth.value / 2, at()) - wide() / 2 },
                        { lerp(live.toolsTop.value + live.toolsHeight.value / 2, live.barTop.value + ImageBarHeight / 2, at()) - high() / 2 },
                        { wide() },
                        { high() },
                    )
                    .clip(CircleShape)
                    .drawBehind { drawRect(scheme.surfaceContainerHighest) }
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    drop.words,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
    }
}
