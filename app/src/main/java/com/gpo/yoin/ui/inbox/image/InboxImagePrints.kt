@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.inbox.InboxPlaylistCandidate
import com.gpo.yoin.ui.inbox.MatchPrint
import com.gpo.yoin.ui.inbox.MatchPrintWidth
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import com.gpo.yoin.ui.theme.YoinMotion

private const val PrintsAir = 16f

/** How high the prints under the list are, with the air around them: their picture and three lines of type. */
@Composable
internal fun imagePrintsHeight(): Float {
    val type = MaterialTheme.typography
    val words = with(LocalDensity.current) { (type.titleSmall.lineHeight.toDp() * 2 + type.bodySmall.lineHeight.toDp()).value }
    return MatchPrintWidth.value + 14f + words + 2 * PrintsAir
}

/**
 * The songs that aren't sure or not there, as playlist matching pins them up: the words as the picture has them, and what
 * they may be. The newest stands first, where the falling song would have landed.
 */
@Composable
internal fun ImagePrints(songs: List<ImageSongUi>, nudged: ImageBeat?, extra: Float, actions: InboxImageActions) {
    val springs = rememberInboxSprings()
    val list = rememberLazyListState()
    val there = rememberArrival(songs.isNotEmpty())
    // On their way out they are still what they were.
    val held = remember { arrayOf(songs) }
    if (songs.isNotEmpty()) held[0] = songs
    // Read here, not in the row: a change of what an array holds would not reach it.
    val shown = held[0]
    // At the front it stays there: a new one comes in sight, not off the edge before the one that was first.
    val front = remember { arrayOf(shown.firstOrNull()?.key) }
    val first = shown.firstOrNull()?.key
    if (front[0] != first) {
        front[0] = first
        if (list.firstVisibleItemIndex == 0) list.requestScrollToItem(0)
    }
    LaunchedEffect(nudged) {
        val at = songs.indexOfFirst { it.key == nudged?.key }
        if (at >= 0) list.animateScrollToItem(at)
    }
    if (songs.isEmpty() && there.value < .01f) return
    LazyRow(
        state = list,
        // The leaning corners reach past the row's own bounds.
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = PrintsAir.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().graphicsLayer {
            alpha = there.value.coerceIn(0f, 1f)
            translationY = (1f - there.value) * 20.dp.toPx()
        },
    ) {
        items(shown, key = { it.key }) { song ->
            val unsure = song.state == ImageSongState.Review
            val stir = rememberStir(nudged?.takeIf { it.key == song.key }, springs.reduced)
            MatchPrint(
                title = song.words,
                line = stringResource(if (unsure) R.string.inbox_image_unsure_state else R.string.inbox_image_not_found),
                candidate = if (unsure) InboxPlaylistCandidate(song.title, song.artist.orEmpty(), song.coverUrl) else null,
                seed = (song.key.hashCode() and 0xFFFF),
                state = null,
                searchLabel = stringResource(R.string.inbox_image_swap),
                onSearch = { actions.openWords(song.key) },
                onTake = { actions.confirm(song.key) },
                onRemove = { actions.remove(song.key) },
                titleLines = 2,
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = YoinMotion.effectsSpring(),
                        placementSpec = YoinMotion.spatialSpring(),
                        fadeOutSpec = YoinMotion.effectsSpring(),
                    )
                    .graphicsLayer {
                        scaleX = 1f - .05f * stir()
                        scaleY = scaleX
                    }
                    .height((extra - 2 * PrintsAir).coerceAtLeast(0f).dp),
            )
        }
    }
}

/** 1 as [beat] comes, on its way back to 0: asked for again, it is here already. */
@Composable
private fun rememberStir(beat: ImageBeat?, reduced: Boolean): () -> Float {
    val springs = rememberInboxSprings()
    val value = remember { Animatable(0f) }
    val seen = remember { intArrayOf(beat?.n ?: 0) }
    LaunchedEffect(beat) {
        if (beat == null || beat.n <= seen[0]) return@LaunchedEffect
        seen[0] = beat.n
        if (reduced) return@LaunchedEffect
        value.animateTo(1f, springs.quick)
        value.animateTo(0f, springs.place)
    }
    return { value.value }
}
