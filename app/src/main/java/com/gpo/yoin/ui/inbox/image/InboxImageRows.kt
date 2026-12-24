@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.Role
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
import com.gpo.yoin.ui.inbox.KeyShape
import com.gpo.yoin.ui.inbox.LibraryAddedSolid
import com.gpo.yoin.ui.inbox.LiveCorner
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What lies under the picture: its songs, what the picked words found, or the playlists. */
@Immutable
internal sealed interface ImageRow {
    val key: String

    data class Song(val song: ImageSongUi, val now: Boolean, val playing: Boolean) : ImageRow {
        override val key get() = songKey(song.key)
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

    /** The words' other ways on: Google, and the clipboard. */
    data object Tools : ImageRow {
        override val key get() = "tools"
    }
}

internal fun songKey(key: String) = "song:$key"

internal fun rowsOf(state: InboxImageScreenState): List<ImageRow> = when (state.mode) {
    ImageMode.Songs -> if (state.busy) emptyList() else state.rows.map { ImageRow.Song(it, it.key == state.nowKey, it.key == state.nowKey && state.playing) }
    ImageMode.Words -> state.words.let { words ->
        when {
            words == null || words.query.isBlank() -> emptyList()
            words.running && words.hits.isEmpty() -> listOf(ImageRow.Seeking, ImageRow.Tools)
            else -> words.hits.map(ImageRow::Hit) + ImageRow.Tools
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
private class RowSlot(val id: Int, row: ImageRow, at: Float, shown: Float) {
    var row by mutableStateOf(row)
    var leaving by mutableStateOf(false)

    /** Its place in the list, counted in rows. */
    val at = Animatable(at)
    val shown = Animatable(shown)
    val swipe = SwipePillState()
}

/**
 * [rows], each coming, going and moving on its own, in the window [live] has for them (they scroll in it when there are
 * more). [landed]: this one was picked at row [landedFrom] of the list before, and goes to its place from there.
 */
@Composable
internal fun BoxScope.ImageRows(
    rows: List<ImageRow>,
    live: LivePlan,
    rowHeight: Float,
    landed: String?,
    landedFrom: () -> Float,
    content: @Composable BoxScope.(row: ImageRow, shown: () -> Float, swipe: SwipePillState, scope: CoroutineScope) -> Unit,
) {
    val springs = rememberInboxSprings()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val slots = remember { mutableStateListOf<RowSlot>() }
    var next by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val window = remember(density) { with(density) { LiveCorner { 24.dp.toPx() } } }
    val kind = rows.firstOrNull()?.let { it::class }
    LaunchedEffect(kind) { scroll.scrollTo(0) }
    LaunchedEffect(rows) {
        val here = slots.filterNot { it.leaving }.associateBy { it.row.key }
        val first = here.isEmpty()
        rows.forEachIndexed { i, row ->
            val old = here[row.key]
            if (old != null) {
                old.row = row
                if (old.at.targetValue != i.toFloat()) scope.launch { old.at.animateTo(i.toFloat(), springs.place) }
                return@forEachIndexed
            }
            val lands = row.key == landed
            val slot = RowSlot(next++, row, if (lands) landedFrom() else i.toFloat(), if (lands) 1f else 0f)
            slots += slot
            scope.launch {
                if (lands) {
                    slot.at.animateTo(i.toFloat(), springs.place)
                    return@launch
                }
                if (!springs.reduced) delay((if (first) FirstRowMs else NextRowsMs) + minOf(i, 8) * NextRowMs)
                slot.shown.animateTo(1f, springs.place)
            }
        }
        val keys = rows.mapTo(HashSet()) { it.key }
        here.values.filter { it.row.key !in keys }.forEach { slot ->
            slot.leaving = true
            scope.launch {
                slot.shown.animateTo(0f, springs.close)
                slots.remove(slot)
            }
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
                        },
                    ) { if (near) content(slot.row, { slot.shown.value }, slot.swipe, scope) }
                }
            }
        },
    ) { measurables, constraints ->
        val high = rowHeight.dp.roundToPx()
        val places = measurables.map { it.measure(Constraints.fixed(constraints.maxWidth, high)) }
        layout(constraints.maxWidth, high * rows.size) { places.forEach { it.place(0, 0) } }
    }
}

/**
 * A song found: a tap plays it (the cover turns while it does) and pauses it. Its one key keeps it, or says that it is
 * the one while that isn't sure. Pulled to the start it is kept too, to the end it is swapped. A name nothing was found
 * for has no key: a tap picks its words.
 */
@Composable
internal fun BoxScope.ImageSongRow(row: ImageRow.Song, shown: () -> Float, swipe: SwipePillState, scope: CoroutineScope, actions: InboxImageActions) {
    val song = row.song
    val scheme = MaterialTheme.colorScheme
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val quiet = scheme.imageQuiet
    val unsure = song.state == ImageSongState.Review
    val swap = stringResource(if (song.playable) R.string.inbox_image_swap else R.string.inbox_image_search)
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
        icon = YoinSymbols.Search,
        armedIcon = YoinSymbols.Search,
        label = swap,
        doneLabel = swap,
        container = quiet,
        onContainer = scheme.onSurface,
        armedContainer = scheme.primary,
        onArmedContainer = scheme.onPrimary,
        opens = true,
        onCommit = { actions.openWords(song.key) },
    )
    SwipePillFrame(swipe = swipe, toStart = keep.takeIf { song.playable }, toEnd = other, scope = scope) { _, _ ->
        val source = remember { MutableInteractionSource() }
        val press = rememberPress(source)
        val now = animateFloatAsState(if (row.now) 1f else 0f, springs.close, label = "inboxImageNow")
        val saidState = when {
            unsure -> stringResource(R.string.inbox_image_unsure_state)
            song.state == ImageSongState.NotFound -> stringResource(R.string.inbox_image_not_found)
            song.state == ImageSongState.Unlooked -> stringResource(R.string.inbox_image_unlooked)
            else -> null
        }
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .drawBehind { drawRect(lerp(lerp(scheme.surfaceContainerLow, scheme.onSurface, .06f * press()), scheme.primaryContainer, now.value.coerceIn(0f, 1f))) }
                .noRippleClickable(source, onClickLabel = if (!song.playable) swap else stringResource(if (row.playing) R.string.inbox_pause else R.string.inbox_play)) {
                    haptics.performClick()
                    if (song.playable) actions.play(song.key) else actions.openWords(song.key)
                }
                .swipePillActions()
                .semantics { if (saidState != null) stateDescription = saidState },
        ) {
            if (song.playable) {
                RowCover(song.coverUrl, shown, press, held = { now.value }, turning = row.playing)
            } else {
                // Nothing by that name; or it couldn't be asked yet.
                RowMark(if (song.state == ImageSongState.Unlooked) YoinSymbols.CloudOffline else YoinSymbols.Search, quiet, scheme.onSurface, shown)
            }
            RowText(
                title = if (unsure) stringResource(R.string.inbox_image_unsure, song.title) else song.title,
                line = listOfNotNull(song.artist, song.accountName).filter(String::isNotBlank).joinToString(" · "),
                shown = shown,
                color = { lerp(scheme.onSurface, scheme.onPrimaryContainer, now.value.coerceIn(0f, 1f)) },
                end = if (song.playable) 64 else 24,
            )
        }
        if (song.playable) {
            RowKey(
                icon = when {
                    unsure -> YoinSymbols.Check
                    song.saved -> YoinSymbols.LibraryAdded
                    else -> YoinSymbols.LibraryAdd
                },
                label = stringResource(if (unsure) R.string.inbox_image_confirm else if (song.saved) R.string.inbox_image_saved else R.string.inbox_image_save),
                of = song.title,
                tint = when {
                    unsure || row.now -> scheme.onPrimaryContainer
                    song.saved -> scheme.primary
                    else -> scheme.onSurfaceVariant
                },
                container = if (unsure) scheme.primaryContainer else Color.Transparent,
                ground = if (row.now) scheme.primaryContainer else scheme.surfaceContainerLow,
                enabled = unsure || !song.saved,
                shown = shown,
                onClick = { if (unsure) actions.confirm(song.key) else actions.save(song.key) },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/** A song the words may be: a tap takes it. */
@Composable
internal fun BoxScope.ImageHitRow(hit: ImageHitUi, shown: () -> Float, onClick: () -> Unit) {
    TapRow(stringResource(R.string.inbox_image_confirm), null, onClick) { press ->
        RowCover(hit.coverUrl, shown, press)
        RowText(hit.title, listOfNotNull(hit.artist, hit.accountName).filter(String::isNotBlank).joinToString(" · "), shown, end = 24)
    }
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
internal fun BoxScope.ImageSeekingRow(shown: () -> Float) {
    Box(
        Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(48.dp).graphicsLayer {
            scaleX = shown().coerceAtLeast(0f)
            scaleY = scaleX
        },
        contentAlignment = Alignment.Center,
    ) { AddLoader(size = 36.dp) }
}

/** Two halves of a row: the words on Google, and on the clipboard. The one pressed takes a little of the other. */
@Composable
internal fun ImageToolsRow(shown: () -> Float, onGoogle: () -> Unit, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val quiet = scheme.imageQuiet
    val haptics = rememberYoinHaptics()
    val sources = remember { List(2) { MutableInteractionSource() } }
    val presses = sources.map { rememberPress(it) }
    var copied by remember { mutableStateOf(false) }
    val labels = listOf(stringResource(R.string.inbox_image_google_search), stringResource(R.string.inbox_bigbang_copy))
    Layout(
        modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
        content = {
            repeat(2) { i ->
                Row(
                    Modifier
                        .clip(remember { KeyShape(first = i == 0, last = i == 1) { presses[i]() } })
                        .background(quiet)
                        .handPointer()
                        .clickable(sources[i], null, role = Role.Button, onClickLabel = labels[i]) {
                            haptics.performClick()
                            if (i == 0) {
                                onGoogle()
                            } else {
                                copied = true
                                onCopy()
                            }
                        }
                        .graphicsLayer { alpha = shown().coerceIn(0f, 1f) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PoppingIcon(if (i == 0) YoinSymbols.Search else if (copied) YoinSymbols.Check else YoinSymbols.Copy, scheme.onSurface)
                    Text(
                        if (i == 0) stringResource(R.string.inbox_image_google) else labels[1],
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val gap = 4.dp.roundToPx()
        val give = (10.dp.toPx() * (presses[0]().coerceIn(0f, 1f) - presses[1]().coerceIn(0f, 1f))).roundToInt()
        val one = (constraints.maxWidth - gap) / 2 + give
        val left = measurables[0].measure(Constraints.fixed(one.coerceAtLeast(0), constraints.maxHeight))
        val right = measurables[1].measure(Constraints.fixed((constraints.maxWidth - gap - one).coerceAtLeast(0), constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            left.placeRelative(0, 0)
            right.placeRelative(one + gap, 0)
        }
    }
}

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
