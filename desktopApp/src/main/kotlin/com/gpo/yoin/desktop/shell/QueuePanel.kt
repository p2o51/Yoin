package com.gpo.yoin.desktop.shell

import androidx.compose.ui.layout.onSizeChanged
import com.gpo.yoin.desktop.ported.component.edgeFade

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.ported.component.formatTrackDuration
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.queue_clear
import com.gpo.yoin.desktop.res.queue_empty
import com.gpo.yoin.desktop.res.queue_hint_shuffle
import com.gpo.yoin.desktop.res.queue_move
import com.gpo.yoin.desktop.res.queue_next_from
import com.gpo.yoin.desktop.res.queue_next_up
import com.gpo.yoin.desktop.res.queue_playing_from
import com.gpo.yoin.desktop.res.queue_now
import com.gpo.yoin.desktop.res.queue_queued
import com.gpo.yoin.desktop.res.queue_remove
import com.gpo.yoin.desktop.res.queue_title
import com.gpo.yoin.symbols.YoinSymbols
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource

/** Test tags of the queue card. */
object QueueTags {
    const val CARD = "queue-card"
    const val CLEAR = "queue-clear"
    const val PLAYING_FROM = "queue-playing-from"
    const val NEXT_LABEL = "queue-next-label"
    fun row(entryId: Long) = "queue-row-$entryId"
    fun remove(entryId: Long) = "queue-remove-$entryId"
    fun handle(entryId: Long) = "queue-handle-$entryId"
}

/** One queue entry in the card: its index in the player's queue, its stable id and song. */
internal data class QueueRow(val index: Int, val entryId: Long, val track: DesktopTrack, val queued: Boolean)

/**
 * Android's queue sheet in three parts (`QueueSheet.queueSections`): what plays now, what the user added
 * (Play next / Add to queue — "Next in queue", clearable), and the rest; both in play order. Played songs are
 * left out. The Mac's queue is its play order (shuffle included), so the upcoming songs are the ones after the
 * current one.
 */
internal data class QueueSections(val now: QueueRow?, val queued: List<QueueRow>, val next: List<QueueRow>) {
    companion object {
        fun of(s: DesktopPlaybackState): QueueSections {
            val row = { i: Int -> QueueRow(i, s.entryId(i), s.queue[i], s.isQueued(i)) }
            val now = s.queue.getOrNull(s.index)?.let { row(s.index) }
            val upcoming = ((s.index + 1).coerceAtLeast(0) until s.queue.size).map(row)
            val (queued, next) = upcoming.partition { it.queued }
            return QueueSections(now, queued, next)
        }
    }
}

/**
 * Where the queue came from (Android `ActivityContext` in the queue sheet): the album's, playlist's or artist's name and
 * the songs it brought. The queue's last part is "Next from: <name>" while every song in it is one of those (Play next /
 * Add to queue go to "Next in queue"); once the queue holds others — Spotify moved on in its own app, say — it is "Next up".
 */
data class QueueFrom(val name: String, val trackIds: Set<String>) {
    /** "Next from"'s name for [next] (the queue's last part), or null for plain "Next up". */
    fun nameFor(next: List<DesktopTrack>): String? = name.takeIf { next.isNotEmpty() && next.all { it.id in trackIds } }

    companion object {
        /** [items] started from [from] (named by [name]); null without an album or playlist, or without a name. */
        fun of(from: com.gpo.yoin.desktop.player.PlayContext?, items: List<com.gpo.yoin.desktop.data.TrackItem>, name: (com.gpo.yoin.desktop.player.PlayContext) -> String?): QueueFrom? {
            from ?: return null
            val shown = name(from)?.takeIf(String::isNotBlank) ?: return null
            return QueueFrom(shown, items.mapTo(HashSet()) { it.track.id })
        }
    }
}

/** Every row is this tall, so a drag reads its slot from its offset alone. */
private val QueueRowHeight = 56.dp

/**
 * The queue card over the bar's right end (Android's queue sheet, owner Q1: Spotify's UX): Now playing, Next in
 * queue (Clear), Next up. Click a song to play it; hover shows its ✕ (remove) and drag handle; drag a row within
 * its part to move it (not while shuffled: the hint says so, as on Android); right-click for Play / Remove; Delete
 * removes the song under the pointer ([handleShortcut]).
 */
private data class QueuePlaybackSlice(
    val queue: List<DesktopTrack>,
    val index: Int,
    val entryIds: List<Long>,
    val queued: Set<Long>,
    val playMode: com.gpo.yoin.desktop.player.PlayMode,
    val queueEditable: Boolean,
    val isPlaying: Boolean,
)

private fun DesktopPlaybackState.queueSlice() = QueuePlaybackSlice(queue, index, entryIds, queued, playMode, queueEditable, isPlaying)

@Composable
fun QueueCard(app: YoinApp) {
    val slice by remember(app) { app.playback.map { it.queueSlice() }.distinctUntilChanged() }
        .collectAsState(app.playback.value.queueSlice())
    val sections = remember(slice.queue, slice.index, slice.entryIds, slice.queued) {
        QueueSections.of(app.playback.value)
    }
    // Spotify plays its own queue: rows can be played, not removed, moved or cleared (Android: read only).
    val canMove = !slice.playMode.shuffle && slice.queueEditable
    val labels = menuLabels()
    run {
        // The list runs to the popover's rounded bottom (rows fade out under its edge instead of being cut flat).
        Column(Modifier.width(380.dp).testTag(QueueTags.CARD).padding(top = 14.dp)) {
            // Android's header: "Playing from" and the album / playlist while the song playing came from it, else "Queue".
            val playingFrom = app.queueFrom?.takeIf { f -> sections.now?.track?.id?.let { it in f.trackIds } == true }?.name
            if (playingFrom != null) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 4.dp).testTag(QueueTags.PLAYING_FROM)) {
                    Text(stringResource(Res.string.queue_playing_from), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        playingFrom, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            } else {
                Text(
                    stringResource(Res.string.queue_title), color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }
            AnimatedVisibility(slice.queueEditable && !canMove && (sections.queued.size + sections.next.size) > 1, enter = fadeIn(YoinMotion.defaultEffectsSpec()), exit = fadeOut(YoinMotion.fastEffectsSpec())) {
                Text(
                    stringResource(Res.string.queue_hint_shuffle), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
            if (slice.queue.isEmpty()) {
                Text(stringResource(Res.string.queue_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(18.dp))
            }
            val reorderQueued = rememberReorderState(sections.queued)
            val reorderNext = rememberReorderState(sections.next)
            val nowLabel = stringResource(Res.string.queue_now)
            val queuedLabel = stringResource(Res.string.queue_queued)
            val nextFrom = app.queueFrom?.nameFor(sections.next.map { it.track })
            val nextLabel = nextFrom?.let { stringResource(Res.string.queue_next_from, it) } ?: stringResource(Res.string.queue_next_up)
            val clearLabel = stringResource(Res.string.queue_clear)
            // YOI-61: Yoin's scrollbar on the list (as tall as the list, which is only as tall as its rows).
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            var listHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
            Box(Modifier.weight(1f, fill = false)) {
            LazyColumn(
                Modifier.edgeFade(0.dp, 20.dp).onSizeChanged { listHeight = it.height },
                state = listState, contentPadding = PaddingValues(bottom = 14.dp),
            ) {
                sections.now?.let { now ->
                    item(key = "now-label") { SectionLabel(nowLabel) }
                    item(key = "now:${now.entryId}") {
                        QueueTrackRow(app, now, labels, current = true, playing = slice.isPlaying, canRemove = false, handle = null, lifted = false)
                    }
                }
                if (sections.queued.isNotEmpty()) {
                    item(key = "queued-label") {
                        SectionLabel(queuedLabel) {
                            if (slice.queueEditable) TextButton(onClick = { app.player.clearQueued() }, modifier = Modifier.testTag(QueueTags.CLEAR).pointerHoverIcon(PointerIcon.Hand)) {
                                Text(clearLabel, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    queueSection(app, sections.queued, reorderQueued, canMove, labels, slice.queueEditable)
                }
                if (sections.next.isNotEmpty()) {
                    item(key = "next-label") { Box(Modifier.testTag(QueueTags.NEXT_LABEL)) { SectionLabel(nextLabel) } }
                    queueSection(app, sections.next, reorderNext, canMove, labels, slice.queueEditable)
                }
            }
            val density = androidx.compose.ui.platform.LocalDensity.current
            YoinScrollbar(
                androidx.compose.foundation.rememberScrollbarAdapter(listState),
                Modifier.align(Alignment.TopEnd).padding(end = 3.dp, top = 4.dp).height(with(density) { (listHeight - 8 * density.density).coerceAtLeast(0f).toDp() }),
            )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(36.dp).padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

/**
 * One part's drag (Android's QueueReorderState): which row is held, the slot it hovers, how far it travelled, and
 * the order a drop asked for — shown until the player reports its new queue, so the row never flicks back.
 */
private class ReorderState {
    var pendingOrder by mutableStateOf<List<Long>?>(null)
    var dragging by mutableIntStateOf(-1)
    var target by mutableIntStateOf(-1)
    var offset by mutableFloatStateOf(0f)
}

private fun ReorderState.shown(rows: List<QueueRow>): List<QueueRow> {
    val order = pendingOrder ?: return rows
    val byId = rows.associateBy { it.entryId }
    return order.mapNotNull(byId::get).takeIf { it.size == rows.size } ?: rows
}

@Composable
private fun rememberReorderState(rows: List<QueueRow>): ReorderState {
    val state = remember { ReorderState() }
    // The player answered (with the dropped order or anything newer): its queue wins.
    LaunchedEffect(rows) { if (state.dragging < 0) state.pendingOrder = null }
    return state
}

private fun LazyListScope.queueSection(app: YoinApp, rows: List<QueueRow>, state: ReorderState, canMove: Boolean, labels: MenuLabels, editable: Boolean = true) {
    val shown = state.shown(rows)
    items(shown, key = { it.entryId }) { row ->
        DraggableRow(app, row, shown, state, canMove, labels, editable)
    }
}

@Composable
private fun LazyItemScope.DraggableRow(app: YoinApp, row: QueueRow, shown: List<QueueRow>, state: ReorderState, canMove: Boolean, labels: MenuLabels, editable: Boolean) {
    val rowPx = with(LocalDensity.current) { QueueRowHeight.toPx() }
    val position = shown.indexOfFirst { it.entryId == row.entryId }
    val dragging = state.dragging >= 0 && state.dragging == position
    val anyDrag = state.dragging >= 0
    // Neighbours make way while a row is held (spatial spring) and snap at the drop: the new order lands at once.
    val shift = when {
        !anyDrag || dragging -> 0f
        state.dragging < position && position <= state.target -> -rowPx
        state.target <= position && position < state.dragging -> rowPx
        else -> 0f
    }
    val shiftShown by animateFloatAsState(shift, if (anyDrag) YoinMotion.spatialSpring() else snap(), label = "queueRowShift")
    val latestRow by rememberUpdatedState(row)
    val latestShown by rememberUpdatedState(shown)
    val drag = if (canMove) {
        Modifier.pointerInput(Unit) {
            detectVerticalDragGestures(
                onDragStart = {
                    state.dragging = latestShown.indexOfFirst { it.entryId == latestRow.entryId }
                    state.target = state.dragging
                    state.offset = 0f
                },
                onVerticalDrag = { change, dy ->
                    change.consume()
                    state.offset += dy
                    state.target = (state.dragging + (state.offset / rowPx).roundToInt()).coerceIn(0, latestShown.lastIndex)
                },
                onDragEnd = { drop(app, state, latestShown) },
                onDragCancel = { drop(app, state, latestShown, commit = false) },
            )
        }
    } else {
        null
    }
    Box(
        Modifier
            .animateItem(
                fadeInSpec = YoinMotion.defaultEffectsSpec(),
                // A placement glide would replay the drop from the old slot.
                placementSpec = if (anyDrag || state.pendingOrder != null) null else YoinMotion.spatialSpring(),
                fadeOutSpec = YoinMotion.defaultEffectsSpec(),
            )
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = if (dragging) state.offset else shiftShown },
    ) {
        QueueTrackRow(app, row, labels, current = false, playing = false, canRemove = editable, handle = drag, lifted = dragging)
    }
}

/** The drop: the player moves the entry (Media3 semantics: it ends at the target's index), the card shows the new order until the player reports it. */
private fun drop(app: YoinApp, state: ReorderState, shown: List<QueueRow>, commit: Boolean = true) {
    val from = state.dragging
    val to = state.target
    if (commit && from >= 0 && to >= 0 && from != to && from in shown.indices && to in shown.indices) {
        val order = shown.map { it.entryId }.toMutableList()
        order.add(to, order.removeAt(from))
        state.pendingOrder = order
        app.player.move(shown[from].index, shown[to].index)
    }
    state.dragging = -1
    state.target = -1
    state.offset = 0f
}

/**
 * A row: cover, title / artist, and the length — on hover the length gives way to ✕ and the row shows its drag
 * handle (the whole row drags, the handle says so). [handle] is the drag gesture, null where moving isn't possible.
 */
@Composable
private fun QueueTrackRow(
    app: YoinApp,
    row: QueueRow,
    labels: MenuLabels,
    current: Boolean,
    playing: Boolean,
    canRemove: Boolean,
    handle: Modifier?,
    lifted: Boolean,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    LaunchedEffect(hovered) {
        if (hovered) app.queueHover = row.entryId else if (app.queueHover == row.entryId) app.queueHover = null
    }
    val t = row.track
    val bg by animateColorAsState(
        when {
            current -> MaterialTheme.colorScheme.secondaryContainer
            lifted -> MaterialTheme.colorScheme.surfaceContainerHighest
            hovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            else -> Color.Transparent
        },
        YoinMotion.fastEffectsSpec(),
    )
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().height(QueueRowHeight).padding(horizontal = 8.dp)
            .then(if (lifted) Modifier.shadow(8.dp, shape) else Modifier)
            .clip(shape).background(bg)
            .testTag(QueueTags.row(row.entryId))
            .hoverable(source)
            .contextMenu({ app.menu = it }) { at -> queueRowMenu(app, labels, at, row, canRemove) }
            .then(handle ?: Modifier)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, null) { if (!current) app.player.skipToIndex(row.index) }
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(t.coverUrl, Modifier.size(40.dp), YoinArtworkShapes.Thumb, requestSize = 80.dp)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                t.title, color = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(t.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (current) {
            Icon(
                if (playing) YoinSymbols.Equalizer else YoinSymbols.Pause, null, Modifier.padding(horizontal = 8.dp).size(20.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else if (hovered || lifted) {
            if (canRemove) {
                RoundKey(
                    YoinSymbols.Close, stringResource(Res.string.queue_remove), { app.player.removeAt(row.index) },
                    modifier = Modifier.testTag(QueueTags.remove(row.entryId)), keys = "⌫", size = 32.dp, iconSize = 18.dp,
                )
            }
            if (handle != null) {
                Tip(stringResource(Res.string.queue_move)) {
                    Icon(
                        YoinSymbols.DragHandle, null,
                        Modifier.testTag(QueueTags.handle(row.entryId)).padding(horizontal = 6.dp).size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            t.durationMs?.let {
                Text(
                    formatTrackDuration(it), style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
    }
}

/** Right-click on a queue row: play it / remove it, then the song's album, artist, title. */
private fun queueRowMenu(app: YoinApp, l: MenuLabels, at: androidx.compose.ui.geometry.Offset, row: QueueRow, canRemove: Boolean): MenuSpec {
    val t = row.track
    val item = app.itemFor(t)
    return MenuSpec(
        at,
        MenuHeader(t.coverUrl, t.title, listOfNotNull(t.artist.ifBlank { null }, t.album).joinToString(" · ")),
        listOf(
            listOf(MenuAction(YoinSymbols.PlayFilled, l.play, RETURN_KEY) { app.player.skipToIndex(row.index) }),
            listOfNotNull(
                item.albumId?.let { MenuAction(YoinSymbols.Album, l.goAlbum) { app.popover = null; app.openAlbumOf(item) } },
                item.artistId?.let { id -> MenuAction(YoinSymbols.Artist, l.goArtist) { app.popover = null; app.nav.go(Route.Artist(id, t.source)) } },
            ),
            listOfNotNull(
                if (canRemove) MenuAction(YoinSymbols.Delete, l.removeFromQueue, "⌫", destructive = true) { app.removeQueueEntry(row.entryId) } else null,
            ),
        ).filter { it.isNotEmpty() },
        target = "queue:${row.entryId}",
    )
}
