package com.gpo.yoin.ui.component

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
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
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.QueueItem
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the queue sheet may ask the player to change ([QueueEdit] gates which apply). */
@Immutable
class QueueEditActions(
    val onMove: (from: Int, to: Int) -> Unit,
    /** The entry's index in the player's list as the sheet last saw it, and the entry itself. */
    val onRemove: (index: Int, item: QueueItem) -> Unit,
    val onClearQueued: () -> Unit,
) {
    companion object {
        val None = QueueEditActions(onMove = { _, _ -> }, onRemove = { _, _ -> }, onClearQueued = {})
    }
}

/** One queue entry in the sheet: its index in the player's list and what it shows. */
@Immutable
data class QueueRow(val index: Int, val item: QueueItem)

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

/** A finger still for this long lets a row go at rest. */
private const val FingerRestMs = 40L

/** The most a dropped row carries on with, in rows a second: its slot is chosen, so it must not shoot past it. */
private const val MaxDropRows = 10f

/** Every row is this tall, so a drag reads its slot from its offset alone. */
private val QueueRowHeight = 64.dp

/** How long a removed row stays folded for the player to report its list; then it wasn't removed, and it's back. */
internal const val QueueRemovalAnswerMs = 2_000L

/** An entry known by its place alone ("i3") is another song's once the list moves: the song tells them apart. */
private val QueueItem.removalKey: String get() = "$entryId $songId"

/**
 * The rows' swipes and the removals they ask for. A removal goes to the player once its row has folded, and the
 * queue may have moved on by then: it is looked up in the newest [rows], by entry, when it is sent. Each is sent
 * once, and a row the player doesn't take out comes back at rest.
 */
@Stable
internal class QueueRemovals {
    private val swipes = SwipePillStates()
    private val sent = mutableSetOf<String>()

    /** What is still to play, as last reported: the rows that can be removed. */
    var rows: List<QueueRow> = emptyList()
        private set

    operator fun get(item: QueueItem): SwipePillState = swipes[item.removalKey]

    /** [item]'s row is sliding off, folded, or coming back: not a slot in the list. */
    fun leaving(item: QueueItem): Boolean = swipes.peek(item.removalKey)?.leaving == true

    /** How much of [item]'s row is still there: 1 at rest, 0 once folded. */
    fun room(item: QueueItem): Float = 1f - (swipes.peek(item.removalKey)?.collapse?.value ?: 0f)

    /** The player's newest list. */
    fun update(rows: List<QueueRow>) {
        this.rows = rows
        swipes.retain(rows.mapTo(sent.toMutableSet()) { it.item.removalKey })
    }

    /**
     * [item]'s row has folded: once no row is [held] (a drag counts its slots in the list), [remove] it, then wait
     * for the list without it; still there after [QueueRemovalAnswerMs], its row unfolds with [fold].
     */
    suspend fun finish(
        item: QueueItem,
        held: () -> Boolean,
        fold: FiniteAnimationSpec<Float>,
        remove: (index: Int, item: QueueItem) -> Unit,
    ) {
        snapshotFlow(held).first { !it }
        send(item, remove)
        delay(QueueRemovalAnswerMs)
        sent -= item.removalKey
        if (rows.any { it.item.removalKey == item.removalKey }) swipes.peek(item.removalKey)?.restore(fold)
        update(rows)
    }

    /** The sheet closes: the removals still folding go now (from the end, so none shifts the next one's index). */
    fun flush(remove: (index: Int, item: QueueItem) -> Unit) {
        rows.filter { swipes.peek(it.item.removalKey)?.committed?.let { side -> side != 0 } == true }
            .sortedByDescending { it.index }
            .forEach { send(it.item, remove) }
    }

    private fun send(item: QueueItem, remove: (index: Int, item: QueueItem) -> Unit) {
        val key = item.removalKey
        if (!sent.add(key)) return
        // Not among the rows any more (it plays now, or the queue was cleared): there is nothing to remove.
        rows.firstOrNull { it.item.removalKey == key }?.let { remove(it.index, it.item) }
    }
}

/**
 * The slot a held row hovers, [steps] rows from its own ([from]): past the rows that are [gone] (folded away, no
 * height left), never out of 0..[last].
 */
internal fun queueDropSlot(from: Int, steps: Int, last: Int, gone: (Int) -> Boolean): Int {
    var slot = from
    var at = from
    var left = abs(steps)
    while (left > 0) {
        at += steps.sign
        if (at !in 0..last) break
        if (gone(at)) continue
        slot = at
        left--
    }
    return slot
}

/**
 * The play queue (owner Q1, 2026-10-06: its own button, Spotify's UX, a nicer
 * look): Now playing, Next in queue (what the user added, clearable), Next
 * from the album or playlist. Tap a song to play it. Where [edit] allows,
 * drag a row's handle to move it within its part and pull it to the start to
 * take it out (the Inbox's pill, YOI-164); Spotify's queue is read only, MusicKit's can't be reordered, and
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
    onItemClick: (QueueRow) -> Unit,
    editor: QueueEditActions,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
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
        QueueContent(
            queue = queue,
            currentIndex = currentIndex,
            upcoming = upcoming,
            activityContext = activityContext,
            isPlaying = isPlaying,
            edit = edit,
            shuffling = shuffling,
            onItemClick = onItemClick,
            editor = editor,
            sheetMoving = { sheetState.moving },
        )
    }
}

/** The sheet's content (its own function: renders and tests show it without the sheet's window). */
@Composable
internal fun QueueContent(
    queue: List<QueueItem>,
    currentIndex: Int,
    upcoming: List<Int>,
    activityContext: ActivityContext,
    isPlaying: Boolean,
    edit: QueueEdit,
    shuffling: Boolean,
    onItemClick: (QueueRow) -> Unit,
    editor: QueueEditActions,
    /** While the sheet is on its way, the list's height changes in one step ([moving]). */
    sheetMoving: () -> Boolean = { false },
) {
    val haptics = rememberYoinHaptics()
    val sections = remember(queue, currentIndex, upcoming) { queueSections(queue, currentIndex, upcoming) }
    val canRemove = edit != QueueEdit.None
    val canMove = edit == QueueEdit.Full && !shuffling
    val removals = remember { QueueRemovals() }
    val latestEditor by rememberUpdatedState(editor)
    SideEffect { removals.update(sections.queued + sections.next) }
    // Closed while a row still slides or folds: what was let go past the line is removed all the same.
    DisposableEffect(removals) { onDispose { removals.flush { index, item -> latestEditor.onRemove(index, item) } } }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val resources = LocalContext.current.resources
    val listState = rememberLazyListState()
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val reorderQueued = rememberQueueReorderState(sections.queued, removals, listState, canMove, reduced)
    val reorderNext = rememberQueueReorderState(sections.next, removals, listState, canMove, reduced)
    // While a row folds, its height moves the rows below; a placement glide on top would chase it.
    val folding by remember(sections) {
        derivedStateOf { (sections.queued + sections.next).any { removals.leaving(it.item) } }
    }
    val glides = !reduced && !folding
    val removalScope = rememberCoroutineScope()
    val fold = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val rowRemoval = QueueRowRemoval(
        enabled = canRemove,
        removals = removals,
        scope = removalScope,
        folding = { folding },
        onFolded = { item ->
            removalScope.launch {
                removals.finish(
                    item = item,
                    held = { reorderQueued.held != null || reorderNext.held != null },
                    fold = fold,
                    remove = { index, entry -> latestEditor.onRemove(index, entry) },
                )
            }
        },
    )
    LazyColumn(
        state = listState,
        // Rows sink under the tide line at the sheet's top instead of being cut flat (owner 2026-11-06).
        // A list shorter than the sheet changes its height as its rows glide, on the same spring; a folding row
        // is the height's own motion.
        modifier = Modifier
            .listHeightGlide(listState, glides && !sheetMoving())
            .sheetScrollEdge(listState),
        contentPadding = PaddingValues(bottom = 16.dp + navBottom),
    ) {
        item(key = "header") {
            QueueHeader(
                playingFrom = queuePlayingFrom(activityContext),
                hint = queueEditHint(edit, shuffling)?.let { stringResource(it) },
                modifier = queueItemMotion(glides),
            )
        }
        sections.now?.let { now ->
            item(key = "now-label") {
                QueueSectionLabel(stringResource(R.string.cmp_queue_section_now), queueItemMotion(glides))
            }
            // The next song's own row comes up to here, over the label between them. (Played again later in the
            // queue, it has a row there too.)
            val again = (sections.queued + sections.next).any { it.item.entryId == now.item.entryId }
            item(key = if (again) "now:${now.item.entryId}" else now.item.entryId) {
                QueueTrackRow(
                    row = now,
                    current = true,
                    isPlaying = isPlaying,
                    onClick = null,
                    modifier = queueItemMotion(glides).zIndex(1f),
                )
            }
        }
        if (sections.queued.isNotEmpty()) {
            item(key = "queued-label") {
                QueueSectionLabel(
                    text = stringResource(R.string.cmp_queue_section_queued),
                    modifier = queueItemMotion(glides),
                    action = if (canRemove) {
                        {
                            haptics.performConfirm()
                            editor.onClearQueued()
                        }
                    } else {
                        null
                    },
                )
            }
            queueSection(sections.queued, reorderQueued, canMove, glides, rowRemoval, haptics::performTick, onItemClick, editor)
        }
        if (sections.next.isNotEmpty()) {
            item(key = "next-label") {
                QueueSectionLabel(queueNextFromLabel(activityContext, resources), queueItemMotion(glides))
            }
            queueSection(sections.next, reorderNext, canMove, glides, rowRemoval, haptics::performTick, onItemClick, editor)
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
    private val removals: QueueRemovals,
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

    private var finger = VelocityTracker1D(isDataDifferential = true)
    private var movedAt = 0L

    /** How far down its part the held row's slot starts (px). */
    private var heldTop = 0f

    /** Where the player has this part's slots in its own list, top to bottom. */
    private var places = emptyList<Int>()
    private val shifts = HashMap<String, QueueRowShift>()

    fun shift(id: String): QueueRowShift = shifts.getOrPut(id) { QueueRowShift() }

    /** Picked up where it is, still on its way from the last drop or not. */
    fun grab(id: String, shown: List<QueueRow>, rowPx: Float) {
        shift(id).let {
            it.stop()
            it.speed = 0f
        }
        target = shown.indexOfFirst { it.item.entryId == id }
        heldTop = tops(shown, rowPx)[id] ?: 0f
        finger = VelocityTracker1D(isDataDifferential = true)
        held = id
    }

    /** The finger's speed as it lets go (px/s), 0 once it has rested. */
    private fun fingerSpeed(rowPx: Float): Float {
        if (SystemClock.uptimeMillis() - movedAt > FingerRestMs) return 0f
        return finger.calculateVelocity().coerceIn(-MaxDropRows * rowPx, MaxDropRows * rowPx)
    }

    /** Where each row's slot starts within the part (px): a folded row takes no room. */
    private fun tops(rows: List<QueueRow>, rowPx: Float): Map<String, Float> {
        var top = 0f
        return rows.associate { row ->
            (row.item.entryId to top).also { top += removals.room(row.item) * rowPx }
        }
    }

    /** The finger moved [dy] at [atMs]; true when the row hovers another slot now. */
    fun drag(dy: Float, atMs: Long, shown: List<QueueRow>, rowPx: Float): Boolean {
        val id = held ?: return false
        finger.addDataPoint(atMs, dy)
        movedAt = atMs
        val from = shown.indexOfFirst { it.item.entryId == id }
        if (from < 0) return false
        val row = shift(id)
        row.px += dy
        val slot = queueDropSlot(
            from = from,
            steps = (row.px / rowPx).roundToInt(),
            last = shown.lastIndex,
            gone = { removals.leaving(shown[it].item) },
        )
        if (slot == target) return false
        target = slot
        makeWay(shown, from, rowPx)
        return true
    }

    /** The drop: the player moves the row, and the sheet shows the new order until the player reports it. */
    fun release(shown: List<QueueRow>, rowPx: Float, editor: QueueEditActions) {
        val id = held ?: return
        val from = shown.indexOfFirst { it.item.entryId == id }
        val to = target
        landing = id
        shift(id).speed = fingerSpeed(rowPx)
        held = null
        target = -1
        if (from >= 0 && from != to && to in shown.indices) {
            val order = shown.toMutableList().apply { add(to, removeAt(from)) }
            val before = tops(shown, rowPx)
            tops(order, rowPx).forEach { (entry, now) ->
                val moved = before.getValue(entry) - now
                if (moved != 0f) shift(entry).let { it.stop(); it.px += moved }
            }
            pendingOrder = order.map { it.item.entryId }
            onReordered()
            // By place, not by row: a second drop can come before the player has numbered the first one's order.
            editor.onMove(places[from], places[to])
        }
        settle()
    }

    /** Held no more, and nothing moved: the row glides back to its slot. */
    fun letGo() {
        landing = held ?: return
        held = null
        target = -1
        settle()
    }

    /** The player's list changed: a held row that left it (its song came up, or was taken out) is held no more. */
    fun onRows(rows: List<QueueRow>, rowPx: Float) {
        places = rows.map { it.index }
        pendingOrder = null
        val here = rows.mapTo(HashSet()) { it.item.entryId }
        shifts.entries.removeAll { (id, shift) -> (id !in here).also { gone -> if (gone) shift.stop() } }
        if (landing !in here) landing = null
        val id = held ?: return
        val from = rows.indexOfFirst { it.item.entryId == id }
        if (from < 0) {
            held = null
            target = -1
            settle()
        } else {
            // Its slot moved under the finger (the song before it came up): the row stays with the finger.
            val top = tops(rows, rowPx).getValue(id)
            shift(id).px += heldTop - top
            heldTop = top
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
                animate(row.px / GlideUnitPx, to / GlideUnitPx, row.speed / GlideUnitPx, glide) { value, speed ->
                    row.px = value * GlideUnitPx
                    row.speed = speed * GlideUnitPx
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

/** How the rows of both parts are removed. */
private class QueueRowRemoval(
    val enabled: Boolean,
    val removals: QueueRemovals,
    /** The sheet's own: a row scrolled away mid-fold is still removed. */
    val scope: CoroutineScope,
    val folding: () -> Boolean,
    val onFolded: (QueueItem) -> Unit,
)

/** [rows] with a pending drop applied (the player's order once it reports a new list). */
private fun QueueReorderState.shown(rows: List<QueueRow>): List<QueueRow> {
    val order = pendingOrder ?: return rows
    val byId = rows.associateBy { it.item.entryId }
    return order.mapNotNull(byId::get).takeIf { it.size == rows.size } ?: rows
}

@Composable
private fun rememberQueueReorderState(
    rows: List<QueueRow>,
    removals: QueueRemovals,
    listState: LazyListState,
    canMove: Boolean,
    reduced: Boolean,
): QueueReorderState {
    val scope = rememberCoroutineScope()
    val state = remember(scope, removals, listState) {
        QueueReorderState(scope, removals) {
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
    // Shuffle came on under the finger: the handle is gone, and its gesture with it, without a word.
    LaunchedEffect(state, canMove) { if (!canMove) state.letGo() }
    return state
}

/** How everything in the list comes, goes and moves, so a label or the current song never jumps over gliding rows. */
@Composable
private fun LazyItemScope.queueItemMotion(glides: Boolean): Modifier = Modifier.animateItem(
    fadeInSpec = YoinMotion.effectsSpring(),
    placementSpec = if (glides) YoinMotion.spatialSpring() else null,
    // Gone before what glides into its place reaches it.
    fadeOutSpec = YoinMotion.fastEffectsSpec(),
)

private fun androidx.compose.foundation.lazy.LazyListScope.queueSection(
    rows: List<QueueRow>,
    state: QueueReorderState,
    canMove: Boolean,
    glides: Boolean,
    removal: QueueRowRemoval,
    onSlot: () -> Unit,
    onItemClick: (QueueRow) -> Unit,
    editor: QueueEditActions,
) {
    val shown = state.shown(rows)
    items(shown, key = { it.item.entryId }) { row ->
        QueueEditableRow(
            row = row,
            shown = shown,
            state = state,
            canMove = canMove,
            glides = glides,
            removal = removal,
            onSlot = onSlot,
            onClick = { onItemClick(row) },
            editor = editor,
        )
    }
}

@Composable
private fun LazyItemScope.QueueEditableRow(
    row: QueueRow,
    shown: List<QueueRow>,
    state: QueueReorderState,
    canMove: Boolean,
    glides: Boolean,
    removal: QueueRowRemoval,
    onSlot: () -> Unit,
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
                    state.grab(latestRow.item.entryId, latestShown, rowPx)
                    onSlot()
                },
                onVerticalDrag = { change, dy ->
                    change.consume()
                    if (state.drag(dy, change.uptimeMillis, latestShown, rowPx)) onSlot()
                },
                onDragEnd = { state.release(latestShown, rowPx, editor) },
                onDragCancel = { state.letGo() },
            )
        }
    } else {
        null
    }
    val scheme = MaterialTheme.colorScheme
    // One structure whatever the drag does, so the handle's gesture survives
    // the press: swipe-to-remove only pauses while a row is held.
    SwipePillFrame(
        swipe = removal.removals[row.item],
        toStart = SwipePillAction(
            icon = YoinSymbols.Delete,
            armedIcon = YoinSymbols.Delete,
            label = stringResource(R.string.cmp_queue_cd_remove),
            doneLabel = stringResource(R.string.cmp_queue_removed),
            container = scheme.errorContainer,
            onContainer = scheme.onErrorContainer,
            armedContainer = scheme.error,
            onArmedContainer = scheme.onError,
            enabled = removal.enabled,
            onCommit = { removal.onFolded(row.item) },
        ),
        toEnd = null,
        gesturesEnabled = !anyDrag,
        scope = removal.scope,
        modifier = Modifier
            // A placement glide would replay the drop from the old slot: the rows' own shifts play it.
            .then(queueItemMotion(glides && !anyDrag && state.pendingOrder == null))
            .zIndex(if (dragging) 2f else if (landing) 1f else 0f)
            .graphicsLayer { translationY = shift.px },
    ) { _, _ ->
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

/** The room above a part's label. */
private val SectionLabelTop = 18.dp

@Composable
private fun QueueSectionLabel(text: String, modifier: Modifier = Modifier, action: (() -> Unit)? = null) {
    val clearLabel = stringResource(R.string.cmp_queue_clear)
    val sheet = MaterialTheme.colorScheme.surfaceContainer
    Row(
        modifier = modifier
            .fillMaxWidth()
            // The sheet's own colour, as the rows have: what fades under it as it glides doesn't show through.
            // Its room above the words comes in softly, or its edge would cut what it passes over.
            .drawWithCache {
                val plate = Brush.verticalGradient(listOf(sheet.copy(alpha = 0f), sheet), endY = SectionLabelTop.toPx())
                onDrawBehind { drawRect(plate) }
            }
            .padding(start = 24.dp, end = 12.dp, top = SectionLabelTop, bottom = 2.dp),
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
            .drawBehind { drawRect(lerp(scheme.surfaceContainer, scheme.surfaceContainerHighest, lift)) }
            .then(if (onClick != null) Modifier.swipePillActions().handPointer().clickable(onClick = onClick) else Modifier)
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
