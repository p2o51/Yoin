@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddLoader
import com.gpo.yoin.ui.addpanel.AddPanelSymbols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.SwipePillAction
import com.gpo.yoin.ui.component.SwipePillFrame
import com.gpo.yoin.ui.component.SwipePillState
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.swipePillActions
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.LibraryAddedSolid
import com.gpo.yoin.ui.inbox.LiveCorner
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What lies under the picture's keys: its songs, what a song may be, or the playlists. */
@Immutable
internal sealed interface ImageRow {
    val key: String

    data class Song(val song: ImageSongUi, val now: Boolean, val playing: Boolean) : ImageRow {
        override val key get() = songKey(song.key)
    }

    /** Words copied in Google Lens, on offer. */
    data class Clip(val words: String) : ImageRow {
        override val key get() = "clip"
    }

    /** Songs couldn't be looked for: why, and the way on. */
    data class Trouble(val trouble: ImageLookupTrouble) : ImageRow {
        override val key get() = "trouble"
    }

    /** The words read went: the way to read them again. */
    data object Unread : ImageRow {
        override val key get() = "unread"
    }

    data class Hit(val hit: ImageHitUi) : ImageRow {
        override val key get() = "hit:${hit.key}"
    }

    data class List(val list: ImageListUi) : ImageRow {
        override val key get() = "list:${list.key}"
    }

    /** A line of words alone. */
    data class Said(val text: UiText) : ImageRow {
        override val key get() = "said"
    }

    data object Seeking : ImageRow {
        override val key get() = "seeking"
    }
}

internal fun songKey(key: String) = "song:$key"

internal fun rowsOf(state: InboxImageScreenState): List<ImageRow> = when (state.mode) {
    ImageMode.Songs, ImageMode.Words -> buildList {
        state.clip?.let { add(ImageRow.Clip(it)) }
        state.list.mapTo(this) { ImageRow.Song(it, it.key == state.nowKey, it.key == state.nowKey && state.playing) }
        if (!state.busy) {
            if (state.lookupTrouble != null) add(ImageRow.Trouble(state.lookupTrouble))
            if (state.unread) add(ImageRow.Unread)
            // One of several still being read: more may come.
            if (state.more) add(ImageRow.Seeking)
        }
    }
    ImageMode.Fix -> state.words.let { words ->
        when {
            words == null -> emptyList()
            words.running && words.hits.none { !it.current } -> words.hits.map(ImageRow::Hit) + ImageRow.Seeking
            words.unreached -> words.hits.map(ImageRow::Hit) + ImageRow.Trouble(state.lookupTrouble ?: ImageLookupTrouble.Unreachable)
            words.query.isNotBlank() && words.hits.none { !it.current } -> words.hits.map(ImageRow::Hit) + ImageRow.Said(UiText.Res(R.string.inbox_image_not_found))
            else -> words.hits.map(ImageRow::Hit)
        }
    }
    ImageMode.Playlists -> state.playlists.let { lists ->
        when {
            lists == null -> emptyList()
            lists.failed -> listOf(ImageRow.Said(UiText.Res(R.string.cmp_playlist_load_failed)))
            lists.loading -> listOf(ImageRow.Seeking)
            else -> listOfNotNull(lists.note?.let(ImageRow::Said)) + lists.lists.map(ImageRow::List)
        }
    }
}

@Stable
internal class ImageRowSlot(val id: Int, row: ImageRow, at: Float, shown: Float) {
    var row by mutableStateOf(row)
    var leaving by mutableStateOf(false)

    /** Its place in the list, counted in rows. */
    val at = Animatable(at)
    val shown = Animatable(shown)
    val swipe = SwipePillState()

    /** On its way down from the keys: 0 there, 1 in its place. Null: it isn't. */
    var fall by mutableStateOf<Animatable<Float, *>?>(null)

    /** Its way in, under way. */
    var entrance: Job? = null

    /** How much of it is there while it falls: it may be answered, and leave, before it has landed. */
    val air = Animatable(1f)

    /** 1 as it is asked for again, on its way back to 0. */
    val stir = Animatable(0f)
}

/** The rows on the page, those on their way in and out too; [ImageFalling] draws the ones in the air. */
@Stable
internal class ImageRowList {
    val slots = mutableStateListOf<ImageRowSlot>()
    var next = 0
    val scroll = ScrollState(0)
}

/**
 * [rows], each coming, going and moving on its own, in the window [live] has for them, [under] them the prints
 * ([underHeight]; [extra] of it counts, nothing once they go); they scroll in it when there are more. [landed]: this one was picked at row [landedFrom] of the list before, and
 * goes to its place from there. [dropped]: this one falls in from the keys. [nudged]: this one is there already, and stirs.
 * [added]: the list comes back with these new on it, and in sight.
 */
@Composable
internal fun BoxScope.ImageRows(
    list: ImageRowList,
    rows: List<ImageRow>,
    live: LivePlan,
    rowHeight: Float,
    extra: Float,
    underHeight: Float,
    landed: String?,
    landedFrom: () -> Float,
    added: Set<String>,
    dropped: ImageBeat?,
    nudged: ImageBeat?,
    under: @Composable () -> Unit,
    content: ImageRowContent,
) {
    val springs = rememberInboxSprings()
    val scope = rememberCoroutineScope()
    val slots = list.slots
    val scroll = list.scroll
    val density = LocalDensity.current
    val window = remember(density) { with(density) { LiveCorner { 24.dp.toPx() } } }
    val kind = rows.firstOrNull { it !is ImageRow.Clip }?.let { it::class }
    // What fell or stirred before the page was built has done so.
    val seen = remember { intArrayOf(dropped?.n ?: 0, nudged?.n ?: 0) }
    val foot = remember { Animatable(rows.size.toFloat()) }
    LaunchedEffect(kind) { if (rows.firstOrNull() is ImageRow.Hit || rows.firstOrNull() is ImageRow.List) scroll.scrollTo(0) }
    LaunchedEffect(rows.size) { foot.animateTo(rows.size.toFloat(), springs.place) }
    LaunchedEffect(rows) {
        val here = slots.filterNot { it.leaving }.associateBy { it.row.key }
        val first = here.isEmpty()
        if (first && rows.isNotEmpty() && added.isNotEmpty()) {
            // They stand on top; or, not sure or not there, as prints under it.
            val top = rows.any { row -> row is ImageRow.Song && row.song.key in added }
            scope.launch {
                withFrameNanos { }
                if (top) scroll.scrollTo(0) else scroll.animateScrollTo(scroll.maxValue, springs.place)
            }
        }
        rows.forEachIndexed { i, row ->
            val old = here[row.key]
            if (old != null) {
                old.row = row
                if (old.at.targetValue != i.toFloat()) scope.launch { old.at.animateTo(i.toFloat(), springs.place) }
                return@forEachIndexed
            }
            val lands = row.key == landed
            val falls = !springs.reduced && dropped != null && dropped.n > seen[0] && row.key == songKey(dropped.key)
            val slot = ImageRowSlot(list.next++, row, if (lands) landedFrom() else i.toFloat(), if (lands) 1f else 0f)
            if (falls) {
                seen[0] = dropped.n
                slot.fall = Animatable(0f)
                scope.launch { scroll.animateScrollTo(0, springs.place) }
            }
            slots += slot
            slot.entrance = scope.launch {
                val fall = slot.fall
                when {
                    lands -> slot.at.animateTo(i.toFloat(), springs.place)
                    fall != null -> {
                        fall.animateTo(1f, springs.place)
                        // Leaving, it goes from the air.
                        if (slot.leaving) return@launch
                        slot.shown.snapTo(1f)
                        slot.fall = null
                    }
                    else -> {
                        if (!springs.reduced) delay((if (first) FirstRowMs else NextRowsMs) + minOf(i, 8) * NextRowMs)
                        slot.shown.animateTo(1f, springs.place)
                    }
                }
            }
        }
        val keys = rows.mapTo(HashSet()) { it.key }
        here.values.filter { it.row.key !in keys }.forEach { slot ->
            slot.leaving = true
            scope.launch {
                if (slot.fall != null) {
                    slot.air.animateTo(0f, springs.close)
                } else {
                    // One still on its way in would take the row back, and it would stay.
                    slot.entrance?.cancel()
                    slot.shown.animateTo(0f, springs.close)
                }
                slots.remove(slot)
            }
        }
    }
    LaunchedEffect(nudged) {
        if (nudged == null || nudged.n <= seen[1]) return@LaunchedEffect
        seen[1] = nudged.n
        val at = rows.indexOfFirst { it.key == songKey(nudged.key) }
        if (at < 0) return@LaunchedEffect
        val top = with(density) { (at * rowHeight).dp.roundToPx() }
        val high = with(density) { live.rowsHeight.value.dp.roundToPx() }
        if (top < scroll.value || top + with(density) { rowHeight.dp.roundToPx() } > scroll.value + high) scroll.animateScrollTo(top, springs.place)
        slots.firstOrNull { !it.leaving && it.row.key == songKey(nudged.key) }?.stir?.run {
            animateTo(1f, springs.quick)
            animateTo(0f, springs.place)
        }
    }
    Layout(
        modifier = Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.columnLeft.value }, { live.rowsTop.value }, { live.columnWidth.value }, { live.rowsHeight.value })
            .clip(window)
            .verticalScroll(scroll),
        content = {
            slots.forEach { slot ->
                key(slot.id) {
                    // An account may have hundreds of playlists: those far out of sight are only their place.
                    val near by remember(slot, rowHeight) {
                        derivedStateOf {
                            val top = slot.at.value * rowHeight - with(density) { scroll.value.toDp() }.value
                            top > -RowsBeyond * rowHeight && top < live.rowsHeight.value + RowsBeyond * rowHeight
                        }
                    }
                    Box(
                        Modifier.graphicsLayer {
                            val v = slot.shown.value
                            translationY = slot.at.value * rowHeight.dp.toPx() + if (slot.leaving) 0f else (1f - v) * Rise.toPx()
                            alpha = step(.05f, .75f, v)
                            val s = 1f - .04f * slot.stir.value
                            scaleX = s
                            scaleY = s
                        },
                    ) { if (near) content(slot.row, { slot.shown.value }, slot.swipe, scope) }
                }
            }
            Box(Modifier.graphicsLayer { translationY = foot.value * rowHeight.dp.toPx() }) { under() }
        },
    ) { measurables, constraints ->
        val high = rowHeight.dp.roundToPx()
        val rest = underHeight.dp.roundToPx()
        val places = measurables.mapIndexed { i, m -> m.measure(Constraints.fixed(constraints.maxWidth, if (i < measurables.lastIndex) high else rest)) }
        layout(constraints.maxWidth, high * rows.size + extra.dp.roundToPx()) { places.forEach { it.place(0, 0) } }
    }
}

internal typealias ImageRowContent = @Composable BoxScope.(row: ImageRow, shown: () -> Float, swipe: SwipePillState, scope: CoroutineScope) -> Unit

/**
 * The songs in the air: each leaves the field its words were in ([fieldWidth]) and grows into its row on the way. Drawn
 * over the list and under the keys, so it comes out from behind them. Only layout and drawing run while it falls.
 */
@Composable
internal fun BoxScope.ImageFalling(list: ImageRowList, live: LivePlan, rowHeight: Float, fieldLeft: () -> Float, fieldWidth: () -> Float, content: ImageRowContent) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    list.slots.forEach { slot ->
        val fall = slot.fall ?: return@forEach
        key(slot.id) {
            Box(
                Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .at(
                        { lerp(fieldLeft(), live.columnLeft.value, fall.value) },
                        { lerp(live.toolsTop.value, live.rowsTop.value + slot.at.value * rowHeight, fall.value) },
                        { lerp(fieldWidth(), live.columnWidth.value, fall.value) },
                        { lerp(live.toolsHeight.value, rowHeight, fall.value) },
                    )
                    .graphicsLayer {
                        alpha = slot.air.value
                        clip = true
                        shape = CircleShape
                    }
                    .drawBehind { drawRect(scheme.surfaceContainerHighest, alpha = 1f - step(.55f, 1f, fall.value)) }
                    .clearAndSetSemantics {},
            ) { content(slot.row, { 1f }, slot.swipe, scope) }
        }
    }
}

/**
 * A song of the list. Found: a tap plays it (the cover turns while it does) and pauses it, a long press opens its menu;
 * its key keeps it, and while it plays one more swaps it. Pulled to the start it is kept too, to the end it is swapped.
 * Still being looked for, it has its words and the loader the cover will grow out of; not asked about, a cloud.
 */
@Composable
internal fun BoxScope.ImageSongRow(
    row: ImageRow.Song,
    shown: () -> Float,
    swipe: SwipePillState,
    scope: CoroutineScope,
    actions: InboxImageActions,
    onMenu: (String) -> Unit,
) {
    val song = row.song
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val quiet = scheme.imageQuiet
    val looking = song.state == ImageSongState.Looking
    val swap = stringResource(R.string.inbox_image_swap)
    val keep = SwipePillAction(
        icon = YoinSymbols.LibraryAdd,
        armedIcon = YoinSymbols.LibraryAdded,
        label = stringResource(R.string.inbox_image_save),
        doneLabel = stringResource(R.string.inbox_image_saved),
        container = quiet,
        onContainer = scheme.onSurface,
        armedContainer = scheme.primary,
        onArmedContainer = scheme.onPrimary,
        enabled = !song.saved,
        folds = false,
        onCommit = { actions.save(song.key) },
    )
    val other = SwipePillAction(
        icon = AddPanelSymbols.Swap,
        armedIcon = AddPanelSymbols.Swap,
        label = swap,
        doneLabel = swap,
        container = quiet,
        onContainer = scheme.onSurface,
        armedContainer = scheme.primary,
        onArmedContainer = scheme.onPrimary,
        opens = true,
        onCommit = { actions.openWords(song.key) },
    )
    val remove = stringResource(R.string.inbox_image_remove)
    val menu = stringResource(R.string.inbox_song_menu)
    SwipePillFrame(
        swipe = swipe,
        toStart = keep.takeIf { song.found },
        toEnd = other.takeIf { !looking },
        scope = scope,
        // Every song goes the same way; one still looked for has no other.
        moreActions = listOf(CustomAccessibilityAction(remove) { actions.remove(song.key).let { true } }),
    ) { _, _ ->
        val source = remember { MutableInteractionSource() }
        val press = rememberPress(source)
        val now = animateFloatAsState(if (row.now) 1f else 0f, springs.close, label = "inboxImageNow")
        val seeking = rememberArrival(looking)
        val said = when (song.state) {
            ImageSongState.Looking -> stringResource(R.string.inbox_image_looking_one)
            ImageSongState.Unlooked -> stringResource(R.string.inbox_image_unlooked)
            else -> null
        }
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .drawBehind {
                    val on = now.value.coerceIn(0f, 1f)
                    // At rest the page shows through (a row in the air has its own ground); pulled, it covers its pill.
                    if (on == 0f && press() == 0f && swipe.offset.value == 0f) return@drawBehind
                    drawRect(lerp(lerp(scheme.surfaceContainerLow, scheme.onSurface, .06f * press()), scheme.primaryContainer, on))
                }
                .handPointer(enabled = !looking)
                .combinedClickable(
                    interactionSource = source,
                    indication = null,
                    enabled = !looking,
                    onClickLabel = stringResource(if (!song.found) R.string.inbox_image_look_again else if (row.playing) R.string.inbox_pause else R.string.inbox_play),
                    onLongClickLabel = menu.takeIf { song.found },
                    onLongClick = if (song.found) {
                        {
                            haptics.performLongPress()
                            onMenu(song.key)
                        }
                    } else {
                        null
                    },
                ) {
                    haptics.performClick()
                    actions.play(song.key)
                }
                .swipePillActions()
                .semantics { if (said != null) stateDescription = said },
        ) {
            when (song.state) {
                ImageSongState.Unlooked -> RowMark(YoinSymbols.CloudOffline, Color.Transparent, scheme.onSurfaceVariant, shown)
                ImageSongState.Looking -> Unit
                // The cover grows out of the shape that was looking.
                else -> RowCover(song.coverUrl, { shown() * (1f - seeking.value.coerceIn(0f, 1f)) }, press, held = { now.value }, turning = row.playing)
            }
            if (looking || seeking.value > .01f) RowLoader { shown().coerceIn(0f, 1f) * seeking.value }
            val swaps = rememberArrival(row.now)
            RowText(
                title = song.title,
                line = song.artist.orEmpty(),
                shown = shown,
                color = { lerp(scheme.onSurface, scheme.onPrimaryContainer, now.value.coerceIn(0f, 1f)) },
                end = if (!song.found) 24 else if (row.now) 116 else 64,
            )
            // Whoever hears the wrong song looks here: the row that plays says it can be another.
            if (song.found && (row.now || swaps.value > .01f)) {
                RowKey(
                    icon = AddPanelSymbols.Swap,
                    label = swap,
                    of = song.title,
                    tint = scheme.onPrimaryContainer,
                    container = Color.Transparent,
                    ground = scheme.primaryContainer,
                    enabled = row.now,
                    shown = { shown() * swaps.value.coerceIn(0f, 1f) },
                    onClick = { actions.openWords(song.key) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 52.dp),
                )
            }
        }
        if (song.found) {
            RowKey(
                icon = if (song.saved) YoinSymbols.LibraryAdded else YoinSymbols.LibraryAdd,
                label = stringResource(if (song.saved) R.string.inbox_image_saved else R.string.inbox_image_save),
                of = song.title,
                tint = when {
                    row.now -> scheme.onPrimaryContainer
                    song.saved -> scheme.primary
                    else -> scheme.onSurfaceVariant
                },
                container = Color.Transparent,
                ground = if (row.now) scheme.primaryContainer else scheme.surfaceContainerLow,
                enabled = !song.saved,
                shown = shown,
                onClick = { actions.save(song.key) },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/** Words waiting for their ↓: copied in Google Lens. */
@Composable
internal fun BoxScope.ImageClipRow(words: String, shown: () -> Float, onTake: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = stringResource(R.string.inbox_image_add_to_list)
    TapRow(label, null, onTake) { _ ->
        RowMark(AddPanelSymbols.Paste, scheme.imageQuiet, scheme.onSurface, shown)
        RowText(words, "", shown)
        Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(48.dp).graphicsLayer {
                scaleX = shown().coerceAtLeast(0f)
                scaleY = scaleX
            }.clip(CircleShape).background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) { Icon(AddPanelSymbols.Down, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(24.dp)) }
    }
}

/** What is wrong in a few words, and the key that helps. */
@Composable
internal fun BoxScope.ImageWayOnRow(text: String, key: String, shown: () -> Float, onKey: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    Row(
        Modifier.align(Alignment.Center).fillMaxWidth().padding(start = 24.dp, end = 8.dp).graphicsLayer { alpha = shown().coerceIn(0f, 1f) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .graphicsLayer {
                    scaleX = 1f - .04f * press()
                    scaleY = scaleX
                }
                .clip(CircleShape)
                .background(scheme.imageQuiet)
                .handPointer()
                .clickable(source, null, role = Role.Button) {
                    haptics.performClick()
                    onKey()
                }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text(key, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** A song it may be: a tap takes it, its cover lets it be heard first. */
@Composable
internal fun BoxScope.ImageHitRow(hit: ImageHitUi, shown: () -> Float, onHear: () -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val cover = remember { MutableInteractionSource() }
    val coverPress = rememberPress(cover)
    val held = animateFloatAsState(if (hit.heard) 1f else 0f, springs.close, label = "inboxImageHeard")
    val hear = stringResource(if (hit.heard) R.string.inbox_pause else R.string.inbox_play) + " " + hit.title
    TapRow(stringResource(R.string.inbox_image_confirm), if (hit.current) stringResource(R.string.inbox_image_current) else null, onClick) { press ->
        RowCover(hit.coverUrl, shown, { maxOf(press(), 2f * coverPress()) }, held = { held.value }, turning = hit.heard)
        RowText(hit.title, hit.line, shown)
        val tail = Modifier.align(Alignment.CenterEnd).graphicsLayer { alpha = step(.05f, .75f, shown()) }
        if (hit.current) {
            Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.primary, modifier = tail.padding(end = 20.dp).size(24.dp))
        } else if (hit.length != null) {
            Text(hit.length, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = tail.padding(end = 20.dp))
        }
    }
    // Over the row, its own place for a finger and for TalkBack.
    Box(
        Modifier
            .align(Alignment.CenterStart)
            .fillMaxHeight()
            .width(64.dp)
            .handPointer()
            .clickable(cover, null, role = Role.Button) {
                haptics.performClick()
                onHear()
            }
            .semantics { contentDescription = hear },
    )
}

/** A playlist they can go into; once they are, a check and its colour. */
@Composable
internal fun BoxScope.ImageListRow(list: ImageListUi, shown: () -> Float, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val on = animateFloatAsState(if (list.on) 1f else 0f, springs.close, label = "inboxImageList")
    val quiet = scheme.imageQuiet
    TapRow(
        stringResource(R.string.inbox_image_add_all),
        if (list.on) stringResource(R.string.inbox_image_in_list) else null,
        onClick,
        ground = { press -> lerp(lerp(scheme.surfaceContainerLow, scheme.onSurface, .06f * press), quiet, on.value.coerceIn(0f, 1f)) },
    ) { press ->
        RowCover(list.coverUrl, shown, press, fallback = YoinSymbols.Playlist, name = list.name)
        RowText(list.name, "", shown)
        PoppingIcon(
            if (list.on) YoinSymbols.Check else YoinSymbols.Add,
            if (list.on) scheme.primary else scheme.onSurfaceVariant,
            Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).graphicsLayer { alpha = step(.05f, .75f, shown()) },
        )
    }
}

@Composable
private fun TapRow(
    clickLabel: String,
    state: String?,
    onClick: () -> Unit,
    ground: ((Float) -> Color)? = null,
    content: @Composable BoxScope.(press: () -> Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    Box(
        Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .drawBehind { drawRect(ground?.invoke(press()) ?: lerp(scheme.surfaceContainerLow, scheme.onSurface, .06f * press())) }
            .noRippleClickable(source, onClickLabel = clickLabel) {
                haptics.performConfirm()
                onClick()
            }
            .semantics { if (state != null) stateDescription = state },
    ) { content(press) }
}

@Composable
internal fun BoxScope.ImageSaidRow(text: UiText, shown: () -> Float) {
    Text(
        text.asString(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp).graphicsLayer { alpha = shown().coerceIn(0f, 1f) },
    )
}

@Composable
internal fun BoxScope.ImageSeekingRow(shown: () -> Float) = RowLoader(shown)

/** A cover at the row's start: square at rest, round and turning while it plays. */
@Composable
private fun BoxScope.RowCover(
    url: String?,
    shown: () -> Float,
    press: () -> Float,
    held: () -> Float = { 0f },
    turning: Boolean = false,
    fallback: ImageVector = YoinSymbols.MusicNote,
    name: String? = null,
) {
    val springs = rememberInboxSprings()
    var turn by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(turning) {
        if (!turning || springs.reduced) return@LaunchedEffect
        var last = withInfiniteAnimationFrameNanos { it }
        while (true) {
            withInfiniteAnimationFrameNanos { now ->
                turn = (turn + (now - last) / 1e9f * TurnSpeed) % 360f
                last = now
            }
        }
    }
    val density = LocalDensity.current
    val shape = remember(density) { with(density) { LiveCorner { lerp(8.dp.toPx(), 24.dp.toPx(), held().coerceIn(0f, 1f)) } } }
    ExpressiveMediaArtwork(
        model = url,
        contentDescription = null,
        shape = shape,
        fallbackIcon = fallback,
        fallbackName = name,
        tonalElevation = 0.dp,
        requestSizePx = 160,
        modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(48.dp).graphicsLayer {
            val s = lerp(.6f, 1f, shown().coerceAtLeast(0f)) * (1f - .06f * press())
            scaleX = s
            scaleY = s
            // It keeps the turn it stopped at while it is held, and is straight again once it isn't.
            rotationZ = turn * held().coerceIn(0f, 1f)
        },
    )
}

/** What is being looked for: one shape turning into the next, until the cover grows out of it. */
@Composable
private fun BoxScope.RowLoader(size: () -> Float) {
    Box(
        Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(48.dp).graphicsLayer {
            scaleX = size().coerceAtLeast(0f)
            scaleY = scaleX
        },
        contentAlignment = Alignment.Center,
    ) { AddLoader(size = 36.dp) }
}

@Composable
private fun BoxScope.RowMark(icon: ImageVector, ground: Color, tint: Color, shown: () -> Float) {
    Box(
        Modifier
            .align(Alignment.CenterStart)
            .padding(start = 8.dp)
            .size(48.dp)
            .graphicsLayer {
                val s = lerp(.6f, 1f, shown().coerceAtLeast(0f))
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(ground),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun BoxScope.RowText(title: String, line: String, shown: () -> Float, color: (() -> Color)? = null, end: Int = 64) {
    val scheme = MaterialTheme.colorScheme
    val ink = color?.invoke() ?: scheme.onSurface
    Column(
        Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(start = 72.dp, end = end.dp).graphicsLayer {
            translationX = (1f - shown().coerceIn(0f, 1f)) * -12.dp.toPx()
        },
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotBlank()) {
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = if (color == null) scheme.onSurfaceVariant else ink.copy(alpha = .78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The one key at a row's end. */
@Composable
private fun RowKey(
    icon: ImageVector,
    label: String,
    of: String,
    tint: Color,
    container: Color,
    ground: Color,
    enabled: Boolean,
    shown: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    Box(
        modifier
            .padding(end = 8.dp)
            .size(48.dp)
            .graphicsLayer {
                val s = 1f - .06f * press()
                scaleX = s
                scaleY = s
                alpha = step(.05f, .75f, shown())
            }
            .clip(CircleShape)
            .background(container)
            .handPointer(enabled = enabled)
            .clickable(source, null, enabled = enabled, role = Role.Button) {
                haptics.performConfirm()
                onClick()
            }
            .semantics { contentDescription = "$label $of" },
        contentAlignment = Alignment.Center,
    ) { PoppingIcon(icon, tint, ground = ground) }
}

/** An icon that springs up as it becomes another. Kept is solid, its tick in the [ground]'s colour. */
@Composable
internal fun PoppingIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, ground: Color = Color.Unspecified) {
    val springs = rememberInboxSprings()
    val pop = remember { Animatable(1f) }
    var before by remember { mutableStateOf(icon.name) }
    LaunchedEffect(icon.name) {
        if (before == icon.name) return@LaunchedEffect
        before = icon.name
        if (springs.reduced) return@LaunchedEffect
        pop.snapTo(.45f)
        pop.animateTo(1f, springs.quick)
    }
    val popping = modifier.graphicsLayer {
        scaleX = pop.value
        scaleY = pop.value
    }
    if (icon == YoinSymbols.LibraryAdded && ground.isSpecified) {
        LibraryAddedSolid(tint, { ground }, popping, size)
    } else {
        Icon(icon, contentDescription = null, tint = tint, modifier = popping.size(size))
    }
}

private val Rise = 20.dp
private const val RowsBeyond = 3
private const val FirstRowMs = 70L
private const val NextRowsMs = 40L
private const val NextRowMs = 34L

/** Degrees a second, a record's own. */
private const val TurnSpeed = 80f
