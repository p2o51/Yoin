package com.gpo.yoin.ui.component

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.QueueEdit
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberEqualizerSymbolPainter
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.YoinHaptics
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.QueueItem
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the queue sheet may ask the player to change ([QueueEdit] gates which apply). */
@Immutable
class QueueEditActions(
    val onMove: (from: Int, to: Int) -> Unit,
    val onRemove: (index: Int) -> Unit,
    val onClearQueued: () -> Unit,
) {
    companion object {
        val None = QueueEditActions(onMove = { _, _ -> }, onRemove = {}, onClearQueued = {})
    }
}

/** One queue entry in the sheet: its index in the player's list and what it shows. */
@Immutable
internal data class QueueRow(val index: Int, val item: QueueItem)

/**
 * The sheet's three parts, Spotify's queue: what plays now, what the user
 * added (Play next / Add to queue), and the rest of the album or playlist —
 * both in the order they will play. Played songs are left out.
 */
@Immutable
internal data class QueueSections(val now: QueueRow?, val queued: List<QueueRow>, val next: List<QueueRow>)

/** [queue] split into [QueueSections]; [upcoming] is the play order after [currentIndex] (empty = list order). */
internal fun queueSections(queue: List<QueueItem>, currentIndex: Int, upcoming: List<Int>): QueueSections {
    val now = queue.getOrNull(currentIndex)?.let { QueueRow(currentIndex, it) }
    val order = upcoming.ifEmpty { if (currentIndex >= 0) (currentIndex + 1 until queue.size).toList() else queue.indices.toList() }
    val rows = order.mapNotNull { index -> queue.getOrNull(index)?.let { QueueRow(index, it) } }
    val (queued, next) = rows.partition { it.item.userQueued }
    return QueueSections(now, queued, next)
}

/**
 * Why the sheet can't do what it does elsewhere, in one line under its
 * header: MusicKit's queue can't be reordered, and nothing is reordered while
 * shuffle plays (Gemini review 2026-10-20: the handles and swipes used to just
 * disappear). Spotify's read-only queue says nothing unless it is shuffled
 * (owner, YOI-90: the explanation went). Null when there's nothing to say.
 */
@StringRes
internal fun queueEditHint(edit: QueueEdit, shuffling: Boolean): Int? = when (edit) {
    QueueEdit.None -> R.string.cmp_queue_hint_spotify_shuffle.takeIf { shuffling }
    QueueEdit.Remove -> R.string.cmp_queue_hint_remove_only
    QueueEdit.Full -> R.string.cmp_queue_hint_shuffle.takeIf { shuffling }
}

/** "Next from: Lantern Letters" — or "Next up" when the songs came from no album, playlist or artist. */
internal fun queueNextFromLabel(
    context: ActivityContext,
    resources: android.content.res.Resources? = null,
): String {
    if (resources == null) {
        return when (context) {
            is ActivityContext.Album ->
                "Next from: ${context.shownAlbumName}" // i18n-allow: QueueSectionsTest asserts this English
            is ActivityContext.Playlist ->
                "Next from: ${context.playlistName}" // i18n-allow: QueueSectionsTest asserts this English
            is ActivityContext.Artist ->
                "Next from: ${context.artistName}" // i18n-allow: QueueSectionsTest asserts this English
            is ActivityContext.Blend ->
                "Next from: ${context.blendName}" // i18n-allow: QueueSectionsTest asserts this English
            else -> "Next up" // i18n-allow: QueueSectionsTest asserts this English
        }
    }
    return when (context) {
        is ActivityContext.Album -> resources.getString(R.string.cmp_queue_next_from_album, context.shownAlbumName)
        is ActivityContext.Playlist -> resources.getString(R.string.cmp_queue_next_from_playlist, context.playlistName)
        is ActivityContext.Artist -> resources.getString(R.string.cmp_queue_next_from_artist, context.artistName)
        is ActivityContext.Blend -> resources.getString(R.string.cmp_queue_next_from_blend, context.blendName)
        else -> resources.getString(R.string.cmp_queue_next_up)
    }
}

/** The header's name for what is playing; null without an album, playlist, artist, or Blend. */
internal fun queuePlayingFrom(context: ActivityContext): String? = when (context) {
    is ActivityContext.Album -> context.shownAlbumName
    is ActivityContext.Playlist -> context.playlistName
    is ActivityContext.Artist -> context.artistName
    is ActivityContext.Blend -> context.blendName
    else -> null
}

/** Every row is this tall, so a drag reads its slot from its offset alone. */
private val QueueRowHeight = 64.dp

/**
 * The play queue (owner Q1, 2026-10-06: its own button, Spotify's UX, a nicer
 * look): Now playing, Next in queue (what the user added, clearable), Next
 * from the album or playlist. Tap a song to play it. Where [edit] allows,
 * drag a row's handle to move it within its part and swipe it left to take
 * it out; Spotify's queue is read only, MusicKit's can't be reordered, and
 * nothing is reordered while shuffle plays (the list isn't the play order).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    queue: List<QueueItem>,
    currentIndex: Int,
    upcoming: List<Int>,
    activityContext: ActivityContext,
    isPlaying: Boolean,
    edit: QueueEdit,
    shuffling: Boolean,
    onItemClick: (Int) -> Unit,
    editor: QueueEditActions,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val haptics = rememberYoinHaptics()
    val sections = remember(queue, currentIndex, upcoming) { queueSections(queue, currentIndex, upcoming) }
    val canRemove = edit != QueueEdit.None
    val canMove = edit == QueueEdit.Full && !shuffling

    // Conventions for every YoinModalBottomSheet in this codebase: no outer
    // bottom padding and no height cap; the nav-bar inset is folded into the
    // list's contentPadding so the sheet runs edge to edge.
    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
        modifier = modifier,
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val resources = LocalContext.current.resources
        val listState = rememberLazyListState()
        val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
        val reorderQueued = rememberQueueReorderState(sections.queued, listState, reduced)
        val reorderNext = rememberQueueReorderState(sections.next, listState, reduced)
        LazyColumn(
            state = listState,
            // Rows sink under the tide line at the sheet's top instead of being cut flat (owner 2026-11-06).
            // A list shorter than the sheet changes its height as its rows glide, on the same spring.
            modifier = Modifier
                .then(if (reduced) Modifier else Modifier.animateContentSize(YoinMotion.spatialSpring()))
                .sheetScrollEdge(listState),
            contentPadding = PaddingValues(bottom = 16.dp + navBottom),
        ) {
            item(key = "header") {
                QueueHeader(
                    playingFrom = queuePlayingFrom(activityContext),
                    hint = queueEditHint(edit, shuffling)?.let { stringResource(it) },
                    modifier = queueItemMotion(moves = !reduced),
                )
            }
            sections.now?.let { now ->
                item(key = "now-label") {
                    QueueSectionLabel(
                        text = stringResource(R.string.cmp_queue_section_now),
                        modifier = queueItemMotion(moves = !reduced),
                    )
                }
                item(key = "now:${now.item.entryId}") {
                    QueueTrackRow(
                        row = now,
                        current = true,
                        isPlaying = isPlaying,
                        onClick = null,
                        modifier = queueItemMotion(moves = !reduced),
                    )
                }
            }
            if (sections.queued.isNotEmpty()) {
                item(key = "queued-label") {
                    QueueSectionLabel(
                        text = stringResource(R.string.cmp_queue_section_queued),
                        action = if (canRemove) {
                            {
                                haptics.performConfirm()
                                editor.onClearQueued()
                            }
                        } else {
                            null
                        },
                        modifier = queueItemMotion(moves = !reduced),
                    )
                }
                queueSection(sections.queued, reorderQueued, canMove, canRemove, reduced, haptics, onItemClick, editor)
            }
            if (sections.next.isNotEmpty()) {
                item(key = "next-label") {
                    QueueSectionLabel(
                        text = queueNextFromLabel(activityContext, resources),
                        modifier = queueItemMotion(moves = !reduced),
                    )
                }
                queueSection(sections.next, reorderNext, canMove, canRemove, reduced, haptics, onItemClick, editor)
            }
        }
    }
}

/**
 * One part's drag. Every row is drawn some way off its slot ([shift]): the held one where the finger has it, its
 * neighbours making way, all of them gliding home on [glide] once it is let go. A drop changes the order and those
 * distances together, so the frame of the drop looks like the one before it and each row goes on from there.
 *
 * [pendingOrder] is the order a drop asked for, shown until the player reports its next list, so the dropped row
 * never flicks back to its old slot.
 */
@Stable
private class QueueReorderState(
    private val scope: CoroutineScope,
    // The list keeps its place by its first row's key, which a drop may have moved.
    private val onReordered: () -> Unit,
) {
    var pendingOrder by mutableStateOf<List<String>?>(null)

    /** The entry under the finger. */
    var held by mutableStateOf<String?>(null)
        private set

    /** The entry let go last, drawn over the others until it is in its slot. */
    var landing by mutableStateOf<String?>(null)
        private set

    var glide: FiniteAnimationSpec<Float> = snap()
    private var target = -1

    /** The held row's slot. */
    private var heldAt = -1

    /** Where the player has this part's slots in its own list, top to bottom. */
    private var places = emptyList<Int>()
    private val shifts = HashMap<String, QueueRowShift>()

    fun shift(id: String): QueueRowShift = shifts.getOrPut(id) { QueueRowShift() }

    /** Picked up where it is, still on its way from the last drop or not. */
    fun grab(id: String, shown: List<QueueRow>) {
        shift(id).let {
            it.stop()
            it.speed = 0f
        }
        heldAt = shown.indexOfFirst { it.item.entryId == id }
        target = heldAt
        held = id
    }

    /** The finger moved [dy]; true when the row hovers another slot now. */
    fun drag(dy: Float, shown: List<QueueRow>, rowPx: Float): Boolean {
        val id = held ?: return false
        val from = shown.indexOfFirst { it.item.entryId == id }
        if (from < 0) return false
        val row = shift(id)
        row.px += dy
        val slot = (from + (row.px / rowPx).roundToInt()).coerceIn(0, shown.lastIndex)
        if (slot == target) return false
        target = slot
        makeWay(shown, from, rowPx)
        return true
    }

    /** The drop: the player moves the row, and the sheet shows the new order until the player reports it. */
    fun release(shown: List<QueueRow>, rowPx: Float, editor: QueueEditActions, commit: Boolean = true) {
        val id = held ?: return
        val from = shown.indexOfFirst { it.item.entryId == id }
        val to = target
        landing = id
        held = null
        target = -1
        if (commit && from >= 0 && from != to && to in shown.indices) {
            val order = shown.map { it.item.entryId }.toMutableList()
            order.add(to, order.removeAt(from))
            order.forEachIndexed { now, entry ->
                val before = when {
                    now == to -> from
                    now in from..<to -> now + 1
                    now in (to + 1)..from -> now - 1
                    else -> now
                }
                if (before != now) shift(entry).let { it.stop(); it.px += (before - now) * rowPx }
            }
            pendingOrder = order
            onReordered()
            // By place, not by row: a second drop can come before the player has numbered the first one's order.
            editor.onMove(places[from], places[to])
        }
        settle()
    }

    /** The player's list changed: a held row that left it (its song came up, or was taken out) is held no more. */
    fun onRows(rows: List<QueueRow>, rowPx: Float) {
        places = rows.map { it.index }
        pendingOrder = null
        val id = held ?: return
        val from = rows.indexOfFirst { it.item.entryId == id }
        if (from < 0) {
            held = null
            target = -1
            settle()
        } else {
            // Its slot moved under the finger (the song before it came up): the row stays with the finger.
            shift(id).px += (heldAt - from) * rowPx
            heldAt = from
            target = target.coerceIn(0, rows.lastIndex)
            makeWay(rows, from, rowPx)
        }
    }

    private fun makeWay(shown: List<QueueRow>, from: Int, rowPx: Float) {
        shown.forEachIndexed { position, row ->
            if (position == from) return@forEachIndexed
            val away = when {
                position in (from + 1)..target -> -rowPx
                position in target..<from -> rowPx
                else -> 0f
            }
            send(row.item.entryId, away)
        }
    }

    private fun settle() = shifts.keys.toList().forEach { send(it, 0f) }

    private fun send(id: String, to: Float) {
        val row = shifts[id] ?: if (to == 0f) return else shift(id)
        if (row.goal == to) return
        row.stop()
        row.goal = to
        row.run = scope.launch {
            if (row.px != to) {
                animate(row.px, to, row.speed, glide) { value, speed ->
                    row.px = value
                    row.speed = speed
                }
            }
            row.speed = 0f
            if (landing == id) landing = null
        }
    }
}

/** How far off its slot a row is drawn, and the spring taking it to [goal] (null: under the finger, or just dropped). */
@Stable
private class QueueRowShift {
    var px by mutableFloatStateOf(0f)
    var goal: Float? = 0f
    var speed = 0f
    var run: Job? = null

    fun stop() {
        run?.cancel()
        goal = null
    }
}

/** [rows] with a pending drop applied (the player's order once it reports a new list). */
private fun QueueReorderState.shown(rows: List<QueueRow>): List<QueueRow> {
    val order = pendingOrder ?: return rows
    val byId = rows.associateBy { it.item.entryId }
    return order.mapNotNull(byId::get).takeIf { it.size == rows.size } ?: rows
}

@Composable
private fun rememberQueueReorderState(rows: List<QueueRow>, listState: LazyListState, reduced: Boolean): QueueReorderState {
    val scope = rememberCoroutineScope()
    val state = remember(scope, listState) {
        QueueReorderState(scope) {
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    val glide: FiniteAnimationSpec<Float> = if (reduced) snap() else YoinMotion.spatialSpring()
    SideEffect { state.glide = glide }
    val rowPx = with(LocalDensity.current) { QueueRowHeight.toPx() }
    // The player answered (with the dropped order or anything newer): its list wins, before this frame is drawn.
    DisposableEffect(rows) {
        state.onRows(rows, rowPx)
        onDispose {}
    }
    return state
}

/** How everything in the list comes, goes and moves, so a label or the current song never jumps over gliding rows. */
@Composable
private fun LazyItemScope.queueItemMotion(moves: Boolean): Modifier = Modifier.animateItem(
    fadeInSpec = YoinMotion.effectsSpring(),
    placementSpec = if (moves) YoinMotion.spatialSpring() else null,
    fadeOutSpec = YoinMotion.effectsSpring(),
)

private fun androidx.compose.foundation.lazy.LazyListScope.queueSection(
    rows: List<QueueRow>,
    state: QueueReorderState,
    canMove: Boolean,
    canRemove: Boolean,
    reduced: Boolean,
    haptics: YoinHaptics,
    onItemClick: (Int) -> Unit,
    editor: QueueEditActions,
) {
    val shown = state.shown(rows)
    items(shown, key = { it.item.entryId }) { row ->
        QueueEditableRow(
            row = row,
            shown = shown,
            state = state,
            canMove = canMove,
            canRemove = canRemove,
            reduced = reduced,
            haptics = haptics,
            onClick = { onItemClick(row.index) },
            editor = editor,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LazyItemScope.QueueEditableRow(
    row: QueueRow,
    shown: List<QueueRow>,
    state: QueueReorderState,
    canMove: Boolean,
    canRemove: Boolean,
    reduced: Boolean,
    haptics: YoinHaptics,
    onClick: () -> Unit,
    editor: QueueEditActions,
) {
    val rowPx = with(LocalDensity.current) { QueueRowHeight.toPx() }
    val id = row.item.entryId
    val shift = remember(state, id) { state.shift(id) }
    val dragging = state.held == id
    val landing = state.landing == id
    val anyDrag = state.held != null
    val latestRow by rememberUpdatedState(row)
    val latestShown by rememberUpdatedState(shown)
    val handle = if (canMove) {
        Modifier.pointerHoverIcon(GrabPointer).pointerInput(state) {
            detectVerticalDragGestures(
                onDragStart = {
                    state.grab(latestRow.item.entryId, latestShown)
                    haptics.performTick()
                },
                onVerticalDrag = { change, dy ->
                    change.consume()
                    if (state.drag(dy, latestShown, rowPx)) haptics.performTick()
                },
                onDragEnd = { state.release(latestShown, rowPx, editor) },
                onDragCancel = { state.release(latestShown, rowPx, editor, commit = false) },
            )
        }
    } else {
        null
    }
    // Asked more than once for one swipe (as it is let go, and as it lands): the song goes once.
    val removed = remember { booleanArrayOf(false) }
    val dismiss = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                if (!removed[0]) {
                    removed[0] = true
                    haptics.performConfirm()
                    editor.onRemove(latestRow.index)
                }
                true
            } else {
                false
            }
        },
    )
    // One structure whatever the drag does, so the handle's gesture survives
    // the press: swipe-to-remove only pauses while a row is held.
    SwipeToDismissBox(
        state = dismiss,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = canRemove,
        gesturesEnabled = canRemove && !anyDrag,
        // Only a swipe shows the red: a held row's rounded corners would let it peek through.
        backgroundContent = { if (canRemove && !anyDrag && !landing) QueueRemoveBackdrop() },
        modifier = Modifier
            // A placement glide would replay the drop from the old slot: the rows' own shifts play it.
            .then(queueItemMotion(moves = !reduced && !anyDrag && state.pendingOrder == null))
            .zIndex(if (dragging) 2f else if (landing) 1f else 0f)
            .graphicsLayer { translationY = shift.px },
    ) {
        Box(
            // Held, it takes the brighter container (lifted), never a shadow (YOI-97).
            modifier = if (dragging || landing) {
                Modifier.clip(MaterialTheme.shapes.large)
            } else {
                Modifier
            },
        ) {
            QueueTrackRow(
                row = row,
                current = false,
                isPlaying = false,
                onClick = onClick,
                handle = handle,
                lifted = dragging,
            )
        }
    }
}

@Composable
private fun QueueRemoveBackdrop() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Icon(
            imageVector = YoinSymbols.Delete,
            contentDescription = stringResource(R.string.cmp_queue_cd_remove),
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun QueueHeader(playingFrom: String?, hint: String?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 4.dp),
    ) {
        if (playingFrom != null) {
            Text(
                text = stringResource(R.string.cmp_queue_playing_from),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // The album / playlist scrolls rather than ending in "…" (YOI-71).
            MarqueeText(
                text = playingFrom,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
            )
        } else {
            Text(
                text = stringResource(R.string.cmp_queue_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        // Shuffle can flip while the sheet is open: the line comes and goes with it. Its height changes at once
        // and the rows under it glide the difference; a height on a spring of its own would have them chase it.
        AnimatedContent(
            targetState = hint,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard) using
                    SizeTransform(clip = false) { _, _ -> snap() }
            },
            label = "queueEditHint",
        ) { shown ->
            if (shown != null) {
                Text(
                    text = shown,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun QueueSectionLabel(text: String, modifier: Modifier = Modifier, action: (() -> Unit)? = null) {
    val clearLabel = stringResource(R.string.cmp_queue_clear)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 12.dp, top = 18.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            TextButton(onClick = action, modifier = Modifier.handPointer()) { Text(clearLabel) }
        }
    }
}

/**
 * One song: cover, title over artist, and — where it can move — a drag
 * handle ([handle] carries the gesture). The current song reads in the
 * primary colour with the equalizer.
 */
@Composable
private fun QueueTrackRow(
    row: QueueRow,
    current: Boolean,
    isPlaying: Boolean,
    onClick: (() -> Unit)?,
    handle: Modifier? = null,
    // Held by a drag: the row lifts onto the brighter container.
    lifted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val item = row.item
    val scheme = MaterialTheme.colorScheme
    val playingDescription = stringResource(R.string.cmp_queue_cd_playing)
    val pausedDescription = stringResource(R.string.cmp_queue_cd_paused)
    val moveDescription = stringResource(R.string.cmp_queue_cd_move, item.title)
    // Mixed from the scheme's own two colours, so the row stays the sheet's colour while the scheme changes.
    val lift by animateFloatAsState(if (lifted) 1f else 0f, YoinMotion.effectsSpring(), label = "queueRowLift")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(QueueRowHeight)
            .background(lerp(scheme.surfaceContainer, scheme.surfaceContainerHighest, lift))
            .then(if (onClick != null) Modifier.handPointer().clickable(onClick = onClick) else Modifier)
            .padding(start = 24.dp, end = if (handle != null) 8.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QueueCover(url = item.coverArtUrl, size = 48.dp)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            val titleStyle = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
            )
            if (current) {
                // Only the current song scrolls (YOI-71); the rest of the list keeps its ellipsis.
                val running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
                MarqueeText(text = item.title, style = titleStyle, color = scheme.primary, running = running)
                MarqueeText(
                    text = item.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    running = running,
                )
            } else {
                Text(
                    text = item.title,
                    style = titleStyle,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (current) {
            Icon(
                painter = rememberEqualizerSymbolPainter(playing = isPlaying),
                contentDescription = if (isPlaying) playingDescription else pausedDescription,
                tint = scheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        if (handle != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .then(handle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YoinSymbols.DragHandle,
                    contentDescription = moveDescription,
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun QueueCover(url: String?, size: Dp) {
    // Missing or failed art falls back to a note on the variant box, never a blank tile.
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(YoinArtworkShapes.Thumb)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
                onError = { failed = true },
            )
        } else {
            Icon(
                imageVector = YoinSymbols.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── Previews ────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun QueueTrackRowPreview() {
    YoinTheme {
        Column {
            QueueTrackRow(
                row = QueueRow(0, QueueItem(songId = "1", title = "Starlight", artist = "Muse", coverArtUrl = null)),
                current = true,
                isPlaying = true,
                onClick = null,
            )
            QueueTrackRow(
                row = QueueRow(1, QueueItem(songId = "2", title = "Supermassive Black Hole", artist = "Muse", coverArtUrl = null)),
                current = false,
                isPlaying = false,
                onClick = {},
                handle = Modifier,
            )
        }
    }
}
