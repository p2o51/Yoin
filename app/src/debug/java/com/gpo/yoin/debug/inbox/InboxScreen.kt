@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.debug.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.ExpressiveSegmentChip
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.doodle.doodleSize
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How far a row is pulled (of its width) before letting go adds it. */
private const val SwipeCommitFraction = 0.38f

/** A fling this fast to the start adds it whatever the distance (px/s). */
private const val SwipeCommitVelocity = 1_400f

/** How far across the slide is when the fold may begin, and the beat the filled pill holds first. */
private const val FoldStartFraction = 0.97f
private const val FoldHoldMs = 120L

private val RowCover = 64.dp
private val RowGap = 4.dp

/**
 * A row's swipe: [offset] (px, ≤ 0: the row pulled toward the start) and [collapse] (0 → 1: the row's height
 * folding away once added). One model for the drag, the release and the one-tap button, so all three look
 * the same; the render harness drives it directly for the frame strip.
 */
@Stable
internal class InboxSwipeState {
    val offset = Animatable(0f)
    val collapse = Animatable(0f)
    var widthPx by mutableFloatStateOf(1f)
    var committed by mutableStateOf(false)
        private set

    val armed: Boolean get() = committed || -offset.value >= widthPx * SwipeCommitFraction

    /** 0 at rest, 1 at the commit line. */
    val pull: Float get() = (-offset.value / (widthPx * SwipeCommitFraction)).coerceIn(0f, 1.6f)

    suspend fun dragBy(delta: Float) {
        if (committed) return
        offset.snapTo((offset.value + delta).coerceIn(-widthPx, 0f))
    }

    suspend fun settle(
        velocity: Float,
        slide: FiniteAnimationSpec<Float>,
        fold: FiniteAnimationSpec<Float>,
        onAdded: () -> Unit,
    ) {
        if (armed || velocity < -SwipeCommitVelocity) commit(slide, fold, onAdded) else offset.animateTo(0f, slide)
    }

    /**
     * The row slides off to the start, its pill filling the row and saying "Added"; the fold starts as the slide
     * lands (not when its spring has fully settled), so the confirmation reads for a beat and no longer.
     */
    suspend fun commit(slide: FiniteAnimationSpec<Float>, fold: FiniteAnimationSpec<Float>, onAdded: () -> Unit) {
        committed = true
        coroutineScope {
            launch { offset.animateTo(-widthPx, slide) }
            snapshotFlow { -offset.value >= widthPx * FoldStartFraction }.first { it }
            delay(FoldHoldMs)
            collapse.animateTo(1f, fold)
        }
        onAdded()
    }
}

/**
 * Library's page with the Inbox chip on: the header, the chips, then Inbox's own content — the rows (newest
 * first) or the empty doodle — and the "+" as Library's extended FAB (the one "New playlist" uses). No count
 * (owner 12-04: counting pushes); a full Inbox shows only by its oldest row dissolving and a red mark by the
 * tab's label ([onFullClick] opens the reminder). [overlay] draws over everything (the "+" sheet, a card).
 */
@Composable
internal fun InboxPage(
    entries: List<InboxEntry>,
    expandedId: String?,
    swipeState: (String) -> InboxSwipeState,
    onToggle: (InboxEntry) -> Unit,
    onAddToLibrary: (InboxEntry) -> Unit,
    onResearch: (InboxEntry, InboxMatch) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    cap: Int? = InboxRollingCap,
    onFullClick: () -> Unit = {},
    startAtOldest: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val full = cap != null && entries.size >= cap
    ExpressivePageBackground(modifier = modifier) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            InboxLibraryHeader(wide = wide)
            InboxChipRow(full = full, onFullClick = onFullClick)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = entries.isEmpty(),
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "inboxEmpty",
                ) { empty ->
                    if (empty) {
                        InboxEmpty(Modifier.fillMaxSize())
                    } else {
                        InboxList(
                            entries = entries,
                            expandedId = expandedId,
                            wide = wide,
                            full = full,
                            cap = cap,
                            onCapacityClick = onFullClick,
                            startAtOldest = startAtOldest,
                            swipeState = swipeState,
                            onToggle = onToggle,
                            onAddToLibrary = onAddToLibrary,
                            onResearch = onResearch,
                        )
                    }
                }
                ExtendedFloatingActionButton(
                    onClick = onAddClick,
                    expanded = true,
                    icon = { Icon(YoinSymbols.Add, contentDescription = stringResource(R.string.inbox_add_fab)) },
                    text = { Text(stringResource(R.string.inbox_add_fab)) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 24.dp)
                        .handPointer(),
                )
            }
        }
        overlay()
    }
}

/** Library's header as it stands (search pill, settings; the title too on a Medium window). */
@Composable
private fun InboxLibraryHeader(wide: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (wide) {
            Text(
                text = stringResource(R.string.inbox_proto_library),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Surface(
            shape = YoinShapeTokens.Full,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.weight(1f).height(56.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(YoinSymbols.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.inbox_proto_search_library),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = {}) {
            Icon(YoinSymbols.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Library's chips with Inbox on: the ✕ that clears a filter, then Inbox — first, since it's the one with
 * something to do, carrying the red "full" mark when it is — and the views as they are.
 */
@Composable
private fun InboxChipRow(full: Boolean, onFullClick: () -> Unit) {
    ExpressiveSegmentRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
        FilledTonalIconButton(
            onClick = {},
            modifier = Modifier.size(44.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        ) { Icon(YoinSymbols.Close, contentDescription = null, modifier = Modifier.size(20.dp)) }
        InboxTabChip(label = stringResource(R.string.inbox_tab), selected = true, full = full, onClick = {}, onFullClick = onFullClick)
        ExpressiveSegmentChip(label = stringResource(R.string.library_tab_playlists), selected = false, onClick = {})
        ExpressiveSegmentChip(label = stringResource(R.string.library_tab_artists), selected = false, onClick = {})
        ExpressiveSegmentChip(label = stringResource(R.string.library_tab_albums), selected = false, onClick = {})
        ExpressiveSegmentChip(label = stringResource(R.string.library_tab_songs), selected = false, onClick = {})
    }
}

/** The empty doodle over one line, the state pages' voice (bodyLarge, onSurfaceVariant, centred). */
@Composable
internal fun InboxEmpty(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = doodleSize(maxWidth - 48.dp, maxHeight, reserve = 120.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 72.dp)) {
            if (size != null) {
                InboxDoodle(Modifier.size(size))
                Spacer(Modifier.height(16.dp))
            }
            Text(
                text = stringResource(R.string.inbox_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

@Composable
private fun InboxList(
    entries: List<InboxEntry>,
    expandedId: String?,
    wide: Boolean,
    full: Boolean,
    cap: Int?,
    onCapacityClick: () -> Unit,
    startAtOldest: Boolean,
    swipeState: (String) -> InboxSwipeState,
    onToggle: (InboxEntry) -> Unit,
    onAddToLibrary: (InboxEntry) -> Unit,
    onResearch: (InboxEntry, InboxMatch) -> Unit,
) {
    val grid = rememberLazyGridState()
    // The debug "full" screen opens at the bottom: the dissolving row and the footnote.
    if (startAtOldest) LaunchedEffect(Unit) { grid.scrollToItem(if (cap != null) entries.size else entries.lastIndex) }
    val phase = rememberInboxDissolvePhase()
    LazyVerticalGrid(
        columns = if (wide) GridCells.Adaptive(320.dp) else GridCells.Fixed(1),
        state = grid,
        contentPadding = PaddingValues(top = 8.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(RowGap),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(entries, key = { it.id }) { entry ->
            InboxRow(
                entry = entry,
                expanded = entry.id == expandedId,
                rollsOffNext = full && entry.id == entries.last().id,
                dissolvePhase = phase,
                swipe = swipeState(entry.id),
                onToggle = { onToggle(entry) },
                onAddToLibrary = { onAddToLibrary(entry) },
                onResearch = { match -> onResearch(entry, match) },
                modifier = Modifier.animateItem(),
            )
        }
        if (cap != null) {
            item(key = "capacity", span = { GridItemSpan(maxLineSpan) }) {
                InboxCapacityFootnote(count = entries.size, cap = cap, onLearnMore = onCapacityClick, modifier = Modifier.animateItem())
            }
        }
    }
}

/**
 * The list's last word, small and out of the way (owner 12-04): "7/10", and under it, smaller, an underlined
 * link to the capacity page (the same page the red mark opens). Nothing up top counts; only this footnote does.
 */
@Composable
internal fun InboxCapacityFootnote(count: Int, cap: Int, onLearnMore: () -> Unit, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val countDescription = stringResource(R.string.inbox_footnote_count_cd, count, cap)
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.inbox_footnote_count, count, cap),
            style = MaterialTheme.typography.labelSmall,
            color = muted.copy(alpha = 0.8f),
            modifier = Modifier.semantics { contentDescription = countDescription },
        )
        Text(
            text = stringResource(R.string.inbox_footnote_learn),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, textDecoration = TextDecoration.Underline),
            color = muted,
            modifier = Modifier
                .clip(YoinShapeTokens.Full)
                .clickable(role = Role.Button, onClick = onLearnMore)
                .handPointer()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/**
 * One entry: its cover on its shape (a song's circle, an album's bun, as in Library), title, "artist ·
 * album", and the tiny line — where it came from, when, and which accounts have it. A tap opens the
 * per-account rows; the button at the end, or a pull to the start, adds it to Library (and out of Inbox).
 * [rollsOffNext] (the oldest, in a full Inbox) breaks its cover up into dots from the start edge, no words.
 */
@Composable
internal fun InboxRow(
    entry: InboxEntry,
    expanded: Boolean,
    rollsOffNext: Boolean,
    dissolvePhase: () -> Float,
    swipe: InboxSwipeState,
    onToggle: () -> Unit,
    onAddToLibrary: () -> Unit,
    onResearch: (InboxMatch) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val slide = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val fold = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val currentHasIt = entry.matches.firstOrNull()?.state is InboxMatch.State.Found
    val dissolve by animateFloatAsState(
        targetValue = if (rollsOffNext) 1f else 0f,
        animationSpec = YoinMotion.slowEffectsSpec(role = YoinMotionRole.Standard),
        label = "inboxRollsOff",
    )
    LaunchedEffect(swipe) {
        // A tick as the pull crosses the line, either way.
        var was = swipe.armed
        snapshotFlow { swipe.armed }.collect { now ->
            if (now != was && !swipe.committed) haptics.performTick()
            was = now
        }
    }
    val commit: () -> Unit = {
        haptics.performConfirm()
        scope.launch { swipe.commit(slide, fold, onAddToLibrary) }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { swipe.widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val height = (placeable.height * (1f - swipe.collapse.value)).roundToInt()
                layout(placeable.width, height) { placeable.place(0, 0) }
            },
    ) {
        InboxSwipePill(swipe, Modifier.matchParentSize())
        Column(
            modifier = Modifier
                .offset { IntOffset(swipe.offset.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = currentHasIt,
                    state = rememberDraggableState { delta -> scope.launch { swipe.dragBy(delta) } },
                    onDragStopped = { velocity -> scope.launch { swipe.settle(velocity, slide, fold, onAddToLibrary) } },
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(RowCover).inboxEdgeDissolve(amount = { dissolve }, phase = dissolvePhase)) {
                    WidgetBackdropArtwork(
                        model = entry.coverUrl,
                        kind = if (entry.kind == InboxKind.Album) WidgetShapeKind.Album else WidgetShapeKind.Song,
                        contentDescription = entry.title,
                        extractBackdropColors = true,
                        requestSizePx = 256,
                        pressMorph = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bylineOf(entry),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    InboxMarkLine(entry)
                }
                Spacer(Modifier.width(8.dp))
                if (currentHasIt) {
                    FilledTonalIconButton(onClick = commit, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.LibraryAdd, contentDescription = stringResource(R.string.inbox_add_to_library))
                    }
                } else {
                    IconButton(onClick = onToggle, modifier = Modifier.handPointer()) {
                        Icon(
                            YoinSymbols.Refresh,
                            contentDescription = stringResource(R.string.inbox_match_not_found),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                InboxMatchPanel(entry.matches, onResearch)
            }
        }
    }
}

@Composable
private fun bylineOf(entry: InboxEntry) = buildAnnotatedString {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val quieter = muted.copy(alpha = 0.72f)
    withStyle(SpanStyle(color = muted)) {
        append(if (entry.kind == InboxKind.Album) stringResource(R.string.inbox_kind_album) else entry.artist)
    }
    val second = if (entry.kind == InboxKind.Album) entry.artist else entry.album
    if (!second.isNullOrBlank()) {
        withStyle(SpanStyle(color = quieter)) {
            append(" · ")
            append(second)
        }
    }
}

/** The tiny line: the way in, its age, and a glyph per account (dim where it isn't found). */
@Composable
private fun InboxMarkLine(entry: InboxEntry) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(sourceIcon(entry.source), contentDescription = null, tint = muted, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = buildAnnotatedString {
                append(sourceLabel(entry))
                append(" · ")
                append(ageLabel(entry.addedMinutesAgo))
            },
            style = MaterialTheme.typography.labelSmall,
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        entry.matches.forEach { match ->
            val found = match.state is InboxMatch.State.Found
            Icon(
                imageVector = providerGlyph(match.provider),
                contentDescription = null,
                tint = if (found) muted else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 3.dp).size(12.dp),
            )
        }
    }
}

/**
 * Where it is, account by account: found (as that account has it, with its own Add), already in that
 * library, not found (tap: search again), or searching.
 */
@Composable
private fun InboxMatchPanel(matches: List<InboxMatch>, onResearch: (InboxMatch) -> Unit) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp + RowCover + 14.dp, end = 16.dp, bottom = 8.dp),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(
                text = stringResource(R.string.inbox_matches_header),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp),
            )
            matches.forEach { match -> InboxMatchRow(match, onResearch = { onResearch(match) }) }
        }
    }
}

@Composable
private fun InboxMatchRow(match: InboxMatch, onResearch: () -> Unit) {
    val state = match.state
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (state is InboxMatch.State.NotFound) Modifier.clickable(onClick = onResearch) else Modifier)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = providerGlyph(match.provider),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = match.accountName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            AnimatedContent(
                targetState = state,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                contentKey = { it::class },
                label = "inboxMatchLine",
            ) { shown ->
                Text(
                    text = when (shown) {
                        is InboxMatch.State.Found -> "${shown.title} · ${shown.detail}"
                        InboxMatch.State.NotFound -> stringResource(R.string.inbox_match_not_found)
                        InboxMatch.State.Searching -> stringResource(R.string.inbox_match_searching)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (shown is InboxMatch.State.NotFound) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when (state) {
            is InboxMatch.State.Found -> if (state.inLibrary) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                    Icon(
                        YoinSymbols.LibraryAdded,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.inbox_match_in_library),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                Surface(
                    onClick = {},
                    shape = YoinShapeTokens.Full,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(end = 4.dp).handPointer(),
                ) {
                    Row(
                        Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.inbox_match_add), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            InboxMatch.State.NotFound -> IconButton(onClick = onResearch, modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            InboxMatch.State.Searching -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                YoinLoadingIndicator(size = 24.dp)
            }
        }
    }
}

/**
 * The pill the row's pull opens at its end: as wide as the pull, a tonal Library-add until the line, then the
 * accent with the added mark (an effects spring for the colour, the icon popping on the expressive spring).
 * Committed, it fills the row and says so, and fades as the row folds.
 */
@Composable
private fun InboxSwipePill(swipe: InboxSwipeState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val armed = swipe.armed
    val container by animateColorAsState(
        targetValue = if (armed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "inboxPill",
    )
    val content by animateColorAsState(
        targetValue = if (armed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "inboxPillContent",
    )
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        val pulled = -swipe.offset.value
        if (pulled <= 0.5f) return@Box
        val gap = with(density) { 8.dp.toPx() }
        val widthDp = with(density) { (pulled - gap).coerceAtLeast(0f).toDp() }
        Box(
            modifier = Modifier
                .padding(vertical = 6.dp)
                .padding(end = 8.dp)
                .width(widthDp)
                .fillMaxHeight()
                .graphicsLayer {
                    val c = swipe.collapse.value
                    alpha = 1f - c
                    scaleY = 1f - c * 0.3f
                }
                .background(container, YoinShapeTokens.Full),
            contentAlignment = Alignment.Center,
        ) {
            val iconScale = (0.6f + 0.4f * swipe.pull).coerceAtMost(1.15f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = armed,
                    transitionSpec = {
                        YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.4f) +
                            YoinMotion.fadeIn(role = YoinMotionRole.Expressive) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "inboxPillIcon",
                ) { on ->
                    Icon(
                        imageVector = if (on) YoinSymbols.LibraryAdded else YoinSymbols.LibraryAdd,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(24.dp).graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    )
                }
                val labelAlpha = if (armed) ((widthDp - 150.dp) / 60.dp).coerceIn(0f, 1f) else 0f
                if (labelAlpha > 0f) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (swipe.committed) R.string.inbox_added_to_library else R.string.inbox_add_to_library,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = content.copy(alpha = content.alpha * labelAlpha),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun sourceLabel(entry: InboxEntry): String = when (entry.source) {
    InboxSource.Recognized -> stringResource(R.string.inbox_source_recognized)
    InboxSource.Scanned -> stringResource(R.string.inbox_source_scanned)
    InboxSource.Searched -> stringResource(R.string.inbox_source_searched)
    InboxSource.Shared -> stringResource(R.string.inbox_source_shared, entry.sourceService.orEmpty())
    InboxSource.Link -> stringResource(R.string.inbox_source_link, entry.sourceService.orEmpty())
    InboxSource.Tile -> stringResource(R.string.inbox_source_tile)
}

internal fun sourceIcon(source: InboxSource): ImageVector = when (source) {
    InboxSource.Recognized, InboxSource.Tile -> YoinSymbols.Waves
    InboxSource.Scanned -> YoinSymbols.Qr
    InboxSource.Searched -> YoinSymbols.Search
    InboxSource.Shared -> YoinSymbols.Share
    InboxSource.Link -> YoinSymbols.Link
}

@Composable
internal fun ageLabel(minutes: Int): String = when {
    minutes < 60 -> stringResource(R.string.inbox_time_minutes, minutes.coerceAtLeast(1))
    minutes < 60 * 24 -> stringResource(R.string.inbox_time_hours, minutes / 60)
    minutes < 60 * 48 -> stringResource(R.string.inbox_time_yesterday)
    minutes < 60 * 24 * 7 -> stringResource(R.string.inbox_time_days, minutes / (60 * 24))
    else -> stringResource(R.string.inbox_time_weeks, minutes / (60 * 24 * 7))
}

internal fun providerGlyph(provider: String): ImageVector = when (provider) {
    MediaId.PROVIDER_SPOTIFY -> ProviderKind.SPOTIFY.serviceIdentity.glyph
    MediaId.PROVIDER_APPLE_MUSIC -> ProviderKind.APPLE_MUSIC.serviceIdentity.glyph
    else -> ProviderKind.SUBSONIC.serviceIdentity.glyph
}

/** Remembered swipe states by entry id (so a row keeps its own while the list moves). */
@Composable
internal fun rememberInboxSwipeStates(): (String) -> InboxSwipeState {
    val map = remember { mutableStateMapOf<String, InboxSwipeState>() }
    return { id -> map.getOrPut(id) { InboxSwipeState() } }
}
