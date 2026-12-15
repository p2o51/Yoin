@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveSegmentChip
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.horizontalEdgeFadeOnScroll
import com.gpo.yoin.ui.component.releaseKindFilterLabel
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.inbox.InboxChip
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * YOI-92's design prototypes, render-only ([LibraryTabPrototypeRenders]): Library's two levels in ONE row (owner,
 * 2026-12-15: 两级做到同一行里). Every option shares the row's frame: the views' chips scroll, the view on is at
 * the row's start, its sub-views (M3 Expressive filter chips, m3.material.io › Chips) sit with it, and the view's
 * tools (the order, Songs' reshuffle, the Inbox's archive, grid / list) are pinned at the row's end. The options
 * differ in how the sub-views sit with the chip that is on.
 */
internal enum class LibraryTabOption {
    /** Today's Library: no prototype. */
    Current,

    /** Option 1: the chip on (ink) and, right after it, its sub-views as small outlined expressive filter chips. */
    InlineExpand,

    /** Option 2: the chip on grows into one split control holding its sub-views: 专辑 ▸ [全部 | 专辑 | 单曲与 EP]. */
    SplitChip,

    /** Option 3: the chip on names its sub-view and opens a menu of the others: [专辑 · 全部 ▾]. */
    DropdownChip,
}

internal fun LibraryTabOption.prototype(): LibraryLevelPrototype? = when (this) {
    LibraryTabOption.Current -> null
    else -> LibraryLevelPrototype { row, modifier -> OneRow(this, row, modifier) }
}

/** A first-level chip: a view of the collection, or the Inbox. */
private class LevelOne(val key: String, val label: String, val inbox: LibraryInboxChip?, val onClick: () -> Unit)

/** The view on's sub-views: [labels], the one [selected], and what picking one does. */
private class LevelTwo(val labels: List<String>, val selected: Int, val onSelect: (Int) -> Unit)

@Composable
private fun levelOnes(row: LibraryLevelRow): List<LevelOne> {
    val state = row.state
    val inbox = row.inbox
    val inboxOn = inbox?.selected == true
    val labels = mapOf(
        LibraryTab.Playlists to stringResource(R.string.library_tab_playlists),
        LibraryTab.Artists to stringResource(R.string.library_tab_artists),
        LibraryTab.Albums to stringResource(R.string.library_tab_albums),
        LibraryTab.Songs to stringResource(R.string.library_tab_songs),
        LibraryTab.Favorites to stringResource(R.string.library_tab_favorites),
    )
    return buildList {
        if (inbox != null) {
            add(
                LevelOne("inbox", stringResource(R.string.inbox_tab), inbox) {
                    if (!inboxOn && state.selectedTab != LibraryTab.All) row.onTabSelected(LibraryTab.All)
                    inbox.onSelectedChange(!inboxOn)
                },
            )
        }
        state.availableTabs.filter { it != LibraryTab.All }.forEach { tab ->
            add(
                LevelOne(tab.name, labels.getValue(tab), null) {
                    if (inboxOn) inbox?.onSelectedChange?.invoke(false)
                    // The chip on, tapped again, goes back to All (no ✕ in the one row: it would take a chip's room).
                    row.onTabSelected(if (tab == state.selectedTab && !inboxOn) LibraryTab.All else tab)
                },
            )
        }
    }
}

@Composable
private fun levelTwo(row: LibraryLevelRow): LevelTwo? {
    val state = row.state
    val all = stringResource(R.string.detail_artist_filter_all)
    if (row.inbox?.selected == true) {
        return LevelTwo(
            labels = listOf(
                all,
                stringResource(R.string.library_tab_songs),
                stringResource(R.string.library_tab_albums),
                stringResource(R.string.library_tab_playlists),
            ),
            selected = 0,
            onSelect = {},
        )
    }
    return when (state.selectedTab) {
        LibraryTab.Playlists -> if (state.playlistsByYou.available) {
            LevelTwo(
                labels = listOf(all, stringResource(R.string.library_filter_by_you)),
                selected = if (state.playlistsByYou.selected) 1 else 0,
                onSelect = { row.onPlaylistsByYouChange(it == 1) },
            )
        } else {
            null
        }
        LibraryTab.Albums -> {
            val kinds = remember(state.albums) {
                state.albums?.let { albums -> ReleaseKindFilter.offeredFor(albums.map { it.releaseType }) }.orEmpty()
            }
            val kind = LocalLibraryKindFilter.current ?: remember { mutableStateOf(ReleaseKindFilter.All) }
            if (kinds.isEmpty()) {
                null
            } else {
                LevelTwo(
                    labels = kinds.map { releaseKindFilterLabel(it) },
                    selected = kinds.indexOf(kind.value).coerceAtLeast(0),
                    onSelect = { kind.value = kinds[it] },
                )
            }
        }
        LibraryTab.Favorites -> LevelTwo(
            labels = listOf(
                all,
                stringResource(R.string.library_favorites_section_artists),
                stringResource(R.string.library_favorites_section_albums),
                stringResource(R.string.library_favorites_section_songs),
            ),
            selected = 0,
            onSelect = {},
        )
        else -> null
    }
}

@Composable
private fun OneRow(option: LibraryTabOption, row: LibraryLevelRow, modifier: Modifier) {
    val ones = levelOnes(row)
    val two = levelTwo(row)
    val selectedKey = when {
        row.inbox?.selected == true -> "inbox"
        row.state.selectedTab != LibraryTab.All -> row.state.selectedTab.name
        else -> null
    }
    val scroll = rememberScrollState()
    // The view on comes to the row's start (today's row brings it into view the same way).
    var selectedX by remember { mutableFloatStateOf(0f) }
    val startPx = with(LocalDensity.current) { 16.dp.toPx() }
    LaunchedEffect(selectedKey, selectedX) {
        if (selectedKey != null) scroll.animateScrollTo((selectedX - startPx).toInt().coerceAtLeast(0))
    }
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalEdgeFadeOnScroll(scroll)
                .horizontalScroll(scroll)
                .padding(start = 16.dp, end = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ones.forEach { one ->
                val selected = one.key == selectedKey
                val placed = if (selected) Modifier.onPlaced { selectedX = it.positionInParent().x } else Modifier
                when (option) {
                    LibraryTabOption.InlineExpand -> InlineGroup(one, selected, two.takeIf { selected }, placed)
                    LibraryTabOption.SplitChip -> SplitGroup(one, selected, two.takeIf { selected }, placed)
                    LibraryTabOption.DropdownChip -> DropdownGroup(one, selected, two.takeIf { selected }, placed)
                    LibraryTabOption.Current -> Unit
                }
            }
        }
        Row(
            modifier = Modifier.padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = { Tools(row) },
        )
    }
}

/** A first-level chip in today's dress, the one on in the ink. */
@Composable
private fun LevelOneChip(one: LevelOne, selected: Boolean, modifier: Modifier = Modifier, label: String = one.label, trailing: ImageVector? = null) {
    val ink = MaterialTheme.colorScheme.primary
    val onInk = MaterialTheme.colorScheme.onPrimary
    if (one.inbox != null && trailing == null) {
        InboxChip(
            selected = selected,
            full = one.inbox.full,
            onClick = one.onClick,
            onFullClick = one.inbox.onFullClick,
            modifier = modifier,
            selectedContainerColor = ink,
            selectedContentColor = onInk,
        )
    } else {
        ExpressiveSegmentChip(
            label = label,
            selected = selected,
            onClick = one.onClick,
            modifier = modifier,
            trailingIcon = trailing,
            selectedContainerColor = ink,
            selectedContentColor = onInk,
        )
    }
}

/** Option 1: the chip, then its sub-views unfolding after it on the spatial spring. */
@Composable
private fun InlineGroup(one: LevelOne, selected: Boolean, two: LevelTwo?, modifier: Modifier) {
    var shown by remember { mutableStateOf(two) }
    if (two != null) shown = two
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        LevelOneChip(one, selected)
        AnimatedVisibility(
            visible = two != null,
            enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            shown?.let { sub ->
                Row(
                    modifier = Modifier.padding(start = 6.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sub.labels.forEachIndexed { index, label ->
                        LevelTwoChip(label, index == sub.selected, { sub.onSelect(index) }, FilterChipDefaults.filterChipColors(), outlined = true)
                    }
                }
            }
        }
    }
}

/** Option 2: the chip on, with sub-views, grows into one split pill: its name, then the sub-views inside. */
@Composable
private fun SplitGroup(one: LevelOne, selected: Boolean, two: LevelTwo?, modifier: Modifier) {
    if (!selected || two == null) {
        LevelOneChip(one, selected, modifier)
        return
    }
    val container by animateColorAsState(
        MaterialTheme.colorScheme.primaryContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "splitContainer",
    )
    Surface(
        onClick = one.onClick,
        shape = RoundedCornerShape(22.dp),
        color = container,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.heightIn(min = 44.dp).semantics { role = Role.Tab },
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(one.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Icon(YoinSymbols.ChevronRight, contentDescription = null, modifier = Modifier.padding(horizontal = 2.dp).size(18.dp))
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                )
                two.labels.forEachIndexed { index, label ->
                    LevelTwoChip(label, index == two.selected, { two.onSelect(index) }, colors, outlined = false)
                }
            }
        }
    }
}

/** Option 3: the chip on names the sub-view in use, a ▾ after it; a tap opens the others. */
@Composable
private fun DropdownGroup(one: LevelOne, selected: Boolean, two: LevelTwo?, modifier: Modifier) {
    if (!selected || two == null) {
        LevelOneChip(one, selected, modifier)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        LevelOneChip(
            one = LevelOne(one.key, one.label, one.inbox) { expanded = true },
            selected = true,
            label = one.label + " · " + two.labels[two.selected],
            trailing = YoinSymbols.ChevronDown,
        )
        YoinDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            two.labels.forEachIndexed { index, label ->
                YoinDropdownMenuItem(
                    text = label,
                    onClick = {
                        expanded = false
                        two.onSelect(index)
                    },
                    trailingIcon = if (index == two.selected) {
                        { Icon(YoinSymbols.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/**
 * A sub-view: M3 Expressive's filter chip (Compose Material 3 1.5.0, [FilterChipDefaults.shapes]: 12dp corners at
 * rest, a full pill when on, squarer while pressed), 32dp, the one on with a check.
 */
@Composable
private fun LevelTwoChip(label: String, on: Boolean, onClick: () -> Unit, colors: SelectableChipColors, outlined: Boolean) {
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shapes = FilterChipDefaults.shapes(),
        leadingIcon = if (on) {
            { Icon(YoinSymbols.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
        colors = colors,
        border = if (outlined) FilterChipDefaults.filterChipBorder(enabled = true, selected = on) else null,
        modifier = Modifier.semantics { role = Role.RadioButton },
    )
}

/**
 * The view's tools, pinned at the row's end (the chips scroll under the fade before them): the order, Songs'
 * reshuffle, the Inbox's archive, grid / list. Marks alone on a phone; past Compact the order and the archive
 * keep their names.
 */
@Composable
private fun Tools(row: LibraryLevelRow) {
    val compact = LocalYoinWindowInfo.current.layoutMode == LayoutMode.Compact
    val state = row.state
    if (row.inbox?.selected == true) {
        Tool(stringResource(R.string.inbox_archived), YoinSymbols.Folder, compact)
        return
    }
    val tab = state.selectedTab
    val sort = state.sorts[tab]
    val options = state.sortOptions[tab].orEmpty()
    if (sort != null && options.size > 1) {
        if (compact) {
            SortMarkTool(sort, options) { row.onSortSelected(tab, it) }
        } else {
            LibrarySortRow(sort = sort, options = options, onSortSelected = { row.onSortSelected(tab, it) })
        }
    }
    if (tab == LibraryTab.Songs && state.canReshuffleSongs) {
        Tool(stringResource(R.string.library_songs_random_mix), YoinSymbols.Shuffle, compact)
    }
    LibraryLayoutToggle(layout = row.layout, onLayoutChange = row.onLayoutChange)
}

@Composable
private fun Tool(label: String, icon: ImageVector, compact: Boolean) {
    if (compact) {
        IconButton(onClick = {}) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        return
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

/** The order as its mark alone (a phone): a tap opens the orders, the one in use checked. */
@Composable
private fun SortMarkTool(sort: LibrarySort, options: List<LibrarySort>, onSortSelected: (LibrarySort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(YoinSymbols.Sort, contentDescription = sort.label(), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        YoinDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                YoinDropdownMenuItem(
                    text = option.label(),
                    onClick = {
                        expanded = false
                        onSortSelected(option)
                    },
                    trailingIcon = if (option == sort) {
                        { Icon(YoinSymbols.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
