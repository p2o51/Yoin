package com.gpo.yoin.ui.nowplaying.compact

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.notes.NoteBacklink
import com.gpo.yoin.ui.component.NoteLine
import com.gpo.yoin.ui.component.NoteLineEmphasis
import com.gpo.yoin.ui.component.NoteSortMode
import com.gpo.yoin.ui.component.currentAnchoredNoteId
import com.gpo.yoin.ui.component.edgeFade
import com.gpo.yoin.ui.component.formatNotePosition
import com.gpo.yoin.ui.component.sortNotes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Read-only preview of the current song's notes, in the compact lyrics
 * language: plain timeline-ordered [NoteLine]s (the same lines as the
 * expanded page, at glance emphasis), the line the playhead is inside lit
 * up, the list gliding to keep it anchored — no cards, no controls.
 * Tapping the compact pager area promotes to [NowPlayingStageMode.Expanded]
 * where notes become editable. No notes yet: [NoteCompactEmpty].
 */
@Composable
fun NoteCompactPane(
    notes: List<SongNote>,
    positionMs: () -> Long,
    modifier: Modifier = Modifier,
    onWrite: () -> Unit = {},
    backlinks: List<NoteBacklink> = emptyList(),
) {
    if (notes.isEmpty()) {
        // The notes revamp's empty pane: the doodle, 写笔记 with the live moment, where it's mentioned.
        NoteCompactEmpty(positionMs = positionMs, onWrite = onWrite, backlinks = backlinks, modifier = modifier)
        return
    }

    // Compact is always song-timeline ordered — like lyrics, the pane IS the
    // song's shape; the 先后 journal view lives in the expanded page.
    val sorted = remember(notes) { sortNotes(notes, NoteSortMode.Timeline) }
    // derivedStateOf absorbs the 4Hz tick: rows only recompose when the
    // resolved note actually changes (same pattern as the lyrics panes).
    val currentPositionMs by rememberUpdatedState(positionMs)
    val currentIndex by remember(sorted) {
        derivedStateOf {
            val id = currentAnchoredNoteId(sorted, currentPositionMs())
            sorted.indexOfFirst { it.id == id }
        }
    }

    val listState = rememberLazyListState()
    var hasCentered by remember(sorted) { mutableStateOf(false) }
    // Same settle driver as the compact lyrics window: anchor the active
    // line ~22% from the top, re-anchoring on every viewport resize (the
    // pane is resized in place as the NP stage reshapes).
    val rowSpec = YoinMotion.spatialSpring<Float>()
    LaunchedEffect(sorted, currentIndex, listState) {
        if (currentIndex < 0) return@LaunchedEffect
        val target = currentIndex.coerceIn(0, sorted.lastIndex)
        var firstAnchor = true
        snapshotFlow { listState.layoutInfo.viewportSize.height }
            .filter { it > 0 }
            .collect {
                when {
                    !hasCentered -> listState.whileRowsSettle(target, rowSpec) {
                        scrollToItem(index = target, scrollOffset = -anchorPx())
                        hasCentered = true
                    }
                    firstAnchor -> listState.whileRowsSettle(target, rowSpec) { glideToAnchor(target) }
                    else -> listState.scrollToItem(index = target, scrollOffset = -listState.anchorPx())
                }
                firstAnchor = false
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .edgeFade(top = 16.dp, bottom = 24.dp),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = false,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            itemsIndexed(sorted, key = { _, note -> note.id }) { index, note ->
                NoteLine(
                    stamp = note.positionMs?.let(::formatNotePosition),
                    text = note.content,
                    isActive = index == currentIndex && currentIndex >= 0,
                    emphasis = NoteLineEmphasis.Glance,
                    distance = if (currentIndex >= 0) abs(index - currentIndex) else null,
                    // Collapsed: a mention is not a link here; a tap anywhere expands (owner 2026-11-24).
                    interactive = false,
                )
            }
        }
    }
}

/** Where the current line's row stands, from the list's top. */
private fun LazyListState.anchorPx(): Int = (layoutInfo.viewportSize.height * 0.22f).toInt()

/** How far row [index] is from the anchor; reckoned from the rows in view while it isn't one of them. */
private fun LazyListState.wayToAnchor(index: Int): Float {
    val rows = layoutInfo.visibleItemsInfo
    val near = rows.minByOrNull { abs(it.index - index) } ?: return 0f
    val pitch = rows.sumOf { it.size } / rows.size.toFloat() + layoutInfo.mainAxisItemSpacing
    return near.offset + (index - near.index) * pitch - anchorPx()
}

/**
 * Takes row [index] [share] of the way it still has to the anchor. The list is laid out from that row (or the one in
 * view nearest to it), so a row above changing its height in this same frame doesn't push it.
 */
private fun LazyListState.approachAnchor(index: Int, share: Float) {
    val near = layoutInfo.visibleItemsInfo.minByOrNull { abs(it.index - index) } ?: return
    requestScrollToItem(near.index, (wayToAnchor(index) * share).roundToInt() - near.offset)
}

/**
 * animateScrollToItem for rows whose heights are moving: that one measures the way once and ends by snapping to the
 * row, a hop by whatever the line that was current before has given up in the meantime. Here the way is what is left.
 */
private suspend fun LazyListState.glideToAnchor(index: Int) {
    val way = wayToAnchor(index)
    // Pages away: the line that was current is long out of view when the row comes in.
    if (abs(way) > 2 * layoutInfo.viewportSize.height) {
        animateScrollToItem(index, -anchorPx())
        return
    }
    var gone = 0f
    animate(initialValue = 0f, targetValue = way) { value, _ ->
        val left = way - gone
        approachAnchor(index, if (left == 0f) 1f else (value - gone) / left)
        gone = value
    }
}

/** [move]s the list, then keeps row [index] on the anchor for as long as the rows take ([rowSpec]) to change height. */
private suspend fun LazyListState.whileRowsSettle(
    index: Int,
    rowSpec: FiniteAnimationSpec<Float>,
    move: suspend LazyListState.() -> Unit,
) = coroutineScope {
    val rows = launch { animate(initialValue = 0f, targetValue = 1f, animationSpec = rowSpec) { _, _ -> } }
    move()
    while (rows.isActive) withFrameNanos { approachAnchor(index, 1f) }
}

@Preview(name = "Note window", showBackground = true, widthDp = 360, heightDp = 200)
@Composable
private fun NoteCompactPanePreview() {
    fun note(id: String, at: Long, text: String) = SongNote(
        id = id,
        trackId = "preview",
        content = text,
        createdAt = at,
        updatedAt = at,
        title = "Streetlight Waltz",
        artist = "Mira Kade",
        positionMs = at,
    )
    YoinTheme {
        NoteCompactPane(
            notes = listOf(
                note("a", 12_000L, "Bass walks up the stairs"),
                note("b", 48_000L, "Everyone shouts here"),
                note("c", 83_000L, "Chorus comes in"),
            ),
            positionMs = { 50_000L },
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}
