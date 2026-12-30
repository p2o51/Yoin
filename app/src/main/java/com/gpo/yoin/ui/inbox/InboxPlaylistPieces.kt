@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.SwipePillAction
import com.gpo.yoin.ui.component.SwipePillFrame
import com.gpo.yoin.ui.component.SwipePillState
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.pressSqueeze
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.swipePillActions
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.openin.serviceNameRes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope

/*
 * What a playlist's page is made of: the opened card's own language (its cover to the edge, on the cover's colour,
 * with its keys), the songs as slabs under it, and the ones no account's search was sure of as prints, like the
 * pictures on the wall.
 */

/** The page's edge, for everything but what scrolls sideways through it. */
internal val PlaylistEdge = 16.dp

/** How far each song of the list is, in its order: 1 found, a half looked for just now, next to nothing the rest. Null without its songs. */
internal fun playlistStrip(state: InboxPlaylistPageState.Content): List<Float>? {
    // Nothing to mark yet; the strip's place is kept.
    if (state.playlist == null) return null
    val found = state.matched.mapTo(HashSet()) { it.position }
    val missing = state.unmatched.mapTo(HashSet()) { it.position }
    val running = state.activeProgress != null
    return (0 until state.totalTracks).mapNotNull { position ->
        when {
            position in found -> 1f
            position in missing -> 0f
            position in state.removed -> null
            position >= state.checkedCount -> 0f
            running -> 0.5f
            else -> null
        }
    }
}

/** The playlist as a card: its cover to the edge, its name, how much of it was found, and what can be done with it. */
@Composable
internal fun PlaylistHead(
    state: InboxPlaylistPageState.Content,
    /** The cover over the words, as wide as the card, where there is height for it. */
    tall: Boolean,
    onPlayAll: () -> Unit,
    onSave: () -> Unit,
    onContinueMatching: () -> Unit,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
) {
    val title = state.heading.title
    val ground by animateColorAsState(
        rememberInboxColor(state.coverUrl, InboxKind.Playlist, title),
        YoinMotion.effectsSpring(),
        label = "playlistHead",
    )
    val ink = inboxInkOn(ground)
    val quiet = lerp(ink, ground, 0.2f)
    val cover: @Composable (Modifier) -> Unit = { at ->
        ExpressiveMediaArtwork(
            model = state.coverUrl,
            contentDescription = null,
            shape = RectangleShape,
            fallbackIcon = InboxKind.Playlist.fallbackIcon(),
            tonalElevation = 0.dp,
            fallbackName = title,
            modifier = at,
        )
    }
    val words: @Composable (Modifier) -> Unit = { at ->
        Column(at) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = titleModifier.seamFade(),
            )
            val from = listOfNotNull(
                state.heading.service?.let { stringResource(serviceNameRes(it)) },
                state.heading.owner?.takeIf(String::isNotBlank),
            ).joinToString(" · ")
            if (from.isNotEmpty()) {
                Text(
                    text = from,
                    style = MaterialTheme.typography.bodyMedium,
                    color = quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp).seamFade(),
                )
            }
        }
    }
    Column(modifier.fillMaxWidth().seamDissolve().clip(RoundedCornerShape(CardCorner)).background(ground)) {
        if (tall) {
            cover(Modifier.fillMaxWidth().aspectRatio(1f))
            words(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                cover(Modifier.size(136.dp))
                words(Modifier.weight(1f).padding(horizontal = 20.dp, vertical = 12.dp))
            }
        }
        PlaylistFound(state, ink, ground, onContinueMatching)
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(CardInset),
        ) {
            val saves = state.selectedAccount?.canSavePlaylist == true
            HeadKey(
                icon = YoinSymbols.PlayFilled,
                label = stringResource(R.string.inbox_playlist_play_all),
                ink = ground,
                ground = ink,
                enabled = state.matched.isNotEmpty(),
                first = true,
                last = !saves,
                modifier = Modifier.weight(1f),
                onClick = onPlayAll,
            )
            if (saves) {
                HeadKey(
                    icon = if (state.saved) YoinSymbols.LibraryAdded else YoinSymbols.LibraryAdd,
                    label = stringResource(if (state.saved) R.string.inbox_added_to_library else R.string.inbox_playlist_save),
                    ink = ink,
                    ground = lerp(ground, ink, 0.16f),
                    enabled = state.matched.isNotEmpty() && !state.saving && !state.saved,
                    dims = state.matched.isEmpty(),
                    working = state.saving,
                    last = true,
                    modifier = Modifier.width(80.dp),
                    onClick = onSave,
                )
            }
        }
    }
}

/**
 * How much of the list the account has: a mark for each song, tall once it is found, and the count in words. While the
 * songs are read its place is kept, empty: what is under it doesn't move when they come.
 */
@Composable
private fun PlaylistFound(state: InboxPlaylistPageState.Content, ink: Color, ground: Color, onContinueMatching: () -> Unit) {
    val strip = remember(state.matched, state.unmatched, state.removed, state.checkedCount, state.totalTracks, state.activeProgress != null, state.playlist == null) {
        playlistStrip(state)
    }
    if (strip?.isEmpty() == true) return
    val there = animateFloatAsState(if (strip != null) 1f else 0f, YoinMotion.effectsSpring(), label = "playlistFound")
    val active = state.activeProgress
    val count = if (strip == null) {
        ""
    } else if (active != null) {
        stringResource(R.string.inbox_playlist_matching_count, active.done, active.total)
    } else {
        stringResource(R.string.inbox_playlist_found_count, state.matched.size, strip.size)
    }
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(StripHeight).graphicsLayer { alpha = there.value }) { if (strip != null) PlaylistStrip(strip, ink) }
        Text(
            text = count,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = ink,
            modifier = Modifier.padding(top = 8.dp).seamFade().graphicsLayer { alpha = there.value },
        )
        AnimatedVisibility(
            visible = active == null && !state.queued && state.remainingUnchecked > 0,
            enter = YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
        ) {
            val haptics = rememberYoinHaptics()
            val press = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .defaultMinSize(minHeight = 48.dp)
                    .pressSqueeze(press)
                    .clip(CircleShape)
                    .background(lerp(ground, ink, 0.16f))
                    .noRippleClickable(press) {
                        haptics.performClick()
                        onContinueMatching()
                    }
                    .semantics { role = Role.Button }
                    .padding(horizontal = 20.dp),
            ) {
                Text(
                    stringResource(R.string.inbox_playlist_continue_match, state.remainingUnchecked),
                    style = MaterialTheme.typography.labelLarge,
                    color = ink,
                )
            }
        }
    }
}

private val StripHeight = 28.dp

/** [levels] side by side, in the playlist's order; more songs than there is room for share a mark. */
@Composable
private fun PlaylistStrip(levels: List<Float>, ink: Color) {
    val springs = rememberInboxSprings()
    val way = remember { Animatable(1f) }
    var from by remember { mutableStateOf(levels) }
    var to by remember { mutableStateOf(levels) }
    LaunchedEffect(levels) {
        if (levels == to) return@LaunchedEffect
        // From where the marks stand now, not from where they were going.
        val t = way.value
        val was = from
        from = List(levels.size) { i -> to.getOrElse(i) { 0f }.let { goal -> was.getOrElse(i) { 0f }.let { it + (goal - it) * t } } }
        to = levels
        way.snapTo(0f)
        way.animateTo(1f, springs.place)
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(Modifier.fillMaxWidth().height(StripHeight).clearAndSetSemantics { }) {
        val gap = 3.dp.toPx()
        val most = ((size.width + gap) / (3.dp.toPx() + gap)).toInt().coerceAtLeast(1)
        val marks = to.size.coerceAtMost(most)
        val wide = (size.width - (marks - 1) * gap) / marks
        repeat(marks) { mark ->
            val first = mark * to.size / marks
            val end = ((mark + 1) * to.size / marks).coerceAtLeast(first + 1)
            var level = 0f
            for (i in first until end) level += from.getOrElse(i) { 0f }.let { it + (to[i] - it) * way.value }
            level /= end - first
            val tall = (6.dp.toPx() + (size.height - 6.dp.toPx()) * level).coerceIn(2.dp.toPx(), size.height)
            val x = mark * (wide + gap)
            drawRoundRect(
                color = ink,
                topLeft = Offset(if (rtl) size.width - x - wide else x, (size.height - tall) / 2),
                size = Size(wide, tall),
                cornerRadius = CornerRadius(minOf(wide / 2, 6.dp.toPx())),
                alpha = (0.28f + 0.72f * level).coerceIn(0f, 1f),
            )
        }
    }
}

@Composable
private fun HeadKey(
    icon: ImageVector,
    label: String,
    ink: Color,
    ground: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    first: Boolean = false,
    last: Boolean = false,
    working: Boolean = false,
    dims: Boolean = !enabled,
    onClick: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val springs = rememberInboxSprings()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze = remember { Animatable(0f) }
    LaunchedEffect(pressed) { squeeze.to(if (pressed) 1f else 0f, springs.quick) }
    val there by animateFloatAsState(if (dims) 0.4f else 1f, YoinMotion.effectsSpring(), label = "headKey")
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(KeyHeight)
            .graphicsLayer {
                scaleX = 1f - 0.04f * squeeze.value
                scaleY = 1f - 0.04f * squeeze.value
                alpha = there
            }
            .clip(remember(first, last) { KeyShape(first, last) { squeeze.value } })
            .background(ground)
            .noRippleClickable(press, enabled = enabled) {
                haptics.performConfirm()
                onClick()
            }
            .semantics {
                role = Role.Button
                contentDescription = label
            },
    ) {
        if (working) YoinLoadingIndicator(size = 32.dp) else InboxTurningIcon(icon, tint = ink)
    }
}

/** The accounts to look at the list in, each its emblem; the one looked at says its name. */
@Composable
internal fun PlaylistAccounts(
    accounts: List<InboxPlaylistAccountTab>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    edge: PaddingValues = PaddingValues(horizontal = PlaylistEdge),
) {
    val haptics = rememberYoinHaptics()
    LazyRow(
        contentPadding = edge,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth().selectableGroup(),
    ) {
        items(accounts, key = { it.profileId }) { account ->
            val selected = account.profileId == selectedId
            val scheme = MaterialTheme.colorScheme
            val ground by animateColorAsState(
                if (selected) scheme.secondaryContainer else scheme.secondaryContainer.copy(alpha = 0f),
                YoinMotion.effectsSpring(),
                label = "playlistAccount",
            )
            val press = remember { MutableInteractionSource() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .pressSqueeze(press)
                    .seamDissolve()
                    .clip(CircleShape)
                    .background(ground)
                    .selectable(selected = selected, interactionSource = press, indication = null, role = Role.Tab) {
                        if (!selected) haptics.performTick()
                        onSelect(account.profileId)
                    }
                    .semantics { contentDescription = account.name }
                    .padding(6.dp),
            ) {
                InboxAccountEmblem(account.provider, account.face, scheme.surface, size = 40.dp)
                AnimatedVisibility(
                    visible = selected,
                    enter = YoinMotion.expandHorizontally(YoinMotionRole.Standard, expandFrom = Alignment.Start) + YoinMotion.fadeIn(YoinMotionRole.Standard),
                    exit = YoinMotion.shrinkHorizontally(YoinMotionRole.Standard, shrinkTowards = Alignment.Start) + YoinMotion.fadeOut(YoinMotionRole.Standard),
                ) {
                    Text(
                        text = account.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 10.dp, end = 14.dp).clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}

/** The songs not found for sure, each a print: a tap looks for it, its key takes the song that may be the one. */
@Composable
internal fun PlaylistMissing(
    rows: List<InboxPlaylistUnmatchedRow>,
    onSearch: (InboxPlaylistUnmatchedRow) -> Unit,
    onTake: (InboxPlaylistUnmatchedRow) -> Unit,
    onRemove: (InboxPlaylistUnmatchedRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        // The leaning corners reach past the row's own bounds.
        contentPadding = PaddingValues(horizontal = PlaylistEdge, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(rows, key = { it.position }) { row ->
            MissingPrint(
                row = row,
                onSearch = { onSearch(row) },
                onTake = { onTake(row) },
                onRemove = { onRemove(row) },
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring(),
                ),
            )
        }
    }
}

internal val MatchPrintWidth = 156.dp

@Composable
private fun MissingPrint(
    row: InboxPlaylistUnmatchedRow,
    onSearch: () -> Unit,
    onTake: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) = MatchPrint(
    title = row.title,
    line = row.artist,
    candidate = row.candidate,
    seed = row.position,
    state = stringResource(R.string.inbox_match_none),
    searchLabel = stringResource(R.string.inbox_playlist_replace),
    onSearch = onSearch,
    onTake = onTake,
    onRemove = onRemove,
    modifier = modifier,
)

/**
 * A song not found for sure, as a print pinned up ([seed]: how it leans): a tap looks for it, ✕ takes it away, and the
 * song it may be ([candidate]) is taken by its name. A playlist's page and a picture's hang the same ones.
 */
@Composable
internal fun MatchPrint(
    title: String,
    line: String,
    candidate: InboxPlaylistCandidate?,
    seed: Int,
    /** What TalkBack says of it beyond its words; null: they say it. */
    state: String?,
    searchLabel: String,
    onSearch: () -> Unit,
    onTake: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    titleLines: Int = 1,
) {
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val lean = (1.4f + (seed % 3) * 0.3f) * if (abs(seed * 31 + title.length) % 2 == 0) 1f else -1f
    val ink = inboxInkOn(PrintPaper)
    Column(
        modifier
            .width(MatchPrintWidth)
            .graphicsLayer { rotationZ = lean }
            .pressSqueeze(press)
            .seamDissolve()
            .clip(RoundedCornerShape(PrintCorner))
            .background(PrintPaper)
            .noRippleClickable(press, onClickLabel = searchLabel) {
                haptics.performTick()
                onSearch()
            }
            .semantics { if (state != null) stateDescription = state }
            .padding(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (candidate == null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Icon(
                        YoinSymbols.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(40.dp),
                    )
                }
            } else {
                ExpressiveMediaArtwork(
                    model = candidate.coverUrl,
                    contentDescription = null,
                    shape = RectangleShape,
                    fallbackIcon = YoinSymbols.MusicNote,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                TakeKey(candidate, onTake, Modifier.align(Alignment.BottomStart))
            }
            RemoveKey(onRemove, Modifier.align(Alignment.TopEnd))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = ink,
            maxLines = titleLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp).seamFade(),
        )
        Text(
            // An empty line keeps the prints one height.
            text = line,
            style = MaterialTheme.typography.bodySmall,
            color = lerp(ink, PrintPaper, 0.3f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp).seamFade(),
        )
    }
}

/** ✓ and the name of the song that may be the one meant. */
@Composable
private fun TakeKey(candidate: InboxPlaylistCandidate, onTake: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val label = stringResource(R.string.inbox_playlist_take)
    val spoken = listOf(candidate.title, candidate.artist).filter(String::isNotBlank).joinToString(", ")
    Box(
        contentAlignment = Alignment.BottomStart,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .pressSqueeze(press)
            .noRippleClickable(press, onClickLabel = label) {
                haptics.performConfirm()
                onTake()
            }
            .semantics {
                role = Role.Button
                contentDescription = spoken
            }
            .padding(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(CircleShape)
                .background(scheme.primary)
                .padding(start = 8.dp, end = 12.dp),
        ) {
            Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = candidate.title,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RemoveKey(onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val label = stringResource(R.string.inbox_playlist_remove)
    Box(
        contentAlignment = Alignment.TopEnd,
        modifier = modifier
            .size(48.dp)
            .pressSqueeze(press)
            .noRippleClickable(press) {
                haptics.performTick()
                onRemove()
            }
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .padding(6.dp),
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(PrintPaper), contentAlignment = Alignment.Center) {
            Icon(YoinSymbols.Close, contentDescription = null, tint = inboxInkOn(PrintPaper), modifier = Modifier.size(16.dp))
        }
    }
}

/** A slab of a list: round at the list's ends, nearly square between its rows. */
@Composable
internal fun PlaylistSlab(
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val top by animateDpAsState(if (first) 24.dp else 6.dp, YoinMotion.spatialSpring(), label = "slabTop")
    val bottom by animateDpAsState(if (last) 24.dp else 6.dp, YoinMotion.spatialSpring(), label = "slabBottom")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        content = content,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(
                RoundedCornerShape(
                    topStart = top.coerceAtLeast(0.dp),
                    topEnd = top.coerceAtLeast(0.dp),
                    bottomEnd = bottom.coerceAtLeast(0.dp),
                    bottomStart = bottom.coerceAtLeast(0.dp),
                ),
            )
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** A song of the list as it came, while it is looked for: its cover is still to come. */
@Composable
internal fun PlaylistWaiting(title: String, artist: String, first: Boolean, last: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    PlaylistSlab(first = first, last = last, modifier = modifier.seamDissolve().semantics(mergeDescendants = true) { }) {
        Box(Modifier.size(64.dp).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Icon(YoinSymbols.MusicNote, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        }
        SongWords(title, artist, Modifier.weight(1f))
    }
}

@Composable
private fun SongWords(title: String, line: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
        if (line.isNotEmpty()) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/**
 * A song the account has: a tap plays the list from it, a pull to the start puts it in that account's library, as on
 * the wall; it stays in the playlist, marked.
 */
@Composable
internal fun PlaylistSong(
    row: InboxPlaylistMatchedRow,
    first: Boolean,
    last: Boolean,
    swipe: SwipePillState,
    scope: CoroutineScope,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val inLibrary = stringResource(R.string.inbox_match_in_library)
    SwipePillFrame(
        swipe = swipe,
        toStart = SwipePillAction(
            icon = YoinSymbols.LibraryAdd,
            armedIcon = YoinSymbols.LibraryAdded,
            label = stringResource(R.string.inbox_add_to_library),
            doneLabel = stringResource(R.string.inbox_added_to_library),
            container = scheme.secondaryContainer,
            onContainer = scheme.onSecondaryContainer,
            armedContainer = scheme.primary,
            onArmedContainer = scheme.onPrimary,
            enabled = !row.added,
            folds = false,
            onCommit = onAdd,
        ),
        toEnd = null,
        scope = scope,
        modifier = modifier,
    ) { _, _ ->
        PlaylistSlab(
            first = first,
            last = last,
            modifier = Modifier
                .seamDissolve()
                .noRippleClickable(press) {
                    haptics.performTick()
                    onPlay()
                }
                .swipePillActions()
                .semantics { if (row.added) stateDescription = inLibrary },
        ) {
            ExpressiveMediaArtwork(
                model = row.coverUrl,
                contentDescription = null,
                shape = RectangleShape,
                fallbackIcon = YoinSymbols.MusicNote,
                tonalElevation = 0.dp,
                modifier = Modifier.size(64.dp),
            )
            SongWords(
                title = row.title,
                line = listOf(row.artist, row.album.orEmpty()).filter(String::isNotBlank).joinToString(" · "),
                modifier = Modifier.weight(1f),
            )
            val added = rememberArrival(row.added)
            if (added.value > 0f) {
                Icon(
                    YoinSymbols.LibraryAdded,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.padding(end = 20.dp).size(24.dp).graphicsLayer {
                        val s = added.value.coerceAtLeast(0f)
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }
    }
}
