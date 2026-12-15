@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ChipShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ReleaseKindFilter
import androidx.compose.material3.IconButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.horizontalEdgeFadeOnScroll
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.component.releaseKindFilterLabel

/**
 * YOI-92's design prototypes for Library's second level, render-only ([LibraryTabPrototypeRenders]). Every option
 * shares one rule: under the chips, one 48dp row for every view, the Inbox's too: the view's sub-views on the left
 * (where it has any), its tools on the right (the order, Songs' reshuffle, the Inbox's archive, grid / list). The
 * options differ only in what draws the sub-views.
 */
internal enum class LibraryTabOption {
    /** Today's Library: no prototype. */
    Current,

    /**
     * Option A, the owner's pick (YOI-92): M3 Expressive's filter chip (m3.material.io › Chips, the Aug 2026
     * expressive update; Compose Material 3 1.5.0's FilterChip with [ChipShapes]): 32dp, 12dp corners at rest that
     * morph to a full pill when on, outlined at rest, the one on filled with a check.
     */
    ExpressiveChips,

    /** Option A′: the same expressive filter chip in its tonal colours (no outline, a filled rest state). */
    ExpressiveChipsTonal,

    /** Option B: M3 Expressive's connected button group: ToggleButtons, 2dp apart, the one on turning into a pill. */
    ConnectedGroup,

    /** Option C: M3's secondary tabs: text tabs over an underline. */
    SecondaryTabs,
}

internal fun LibraryTabOption.prototype(): LibraryLevelPrototype? = when (this) {
    LibraryTabOption.Current -> null
    else -> LibraryLevelPrototype(inkFirstLevel = true) { two, modifier -> LevelTwoRow(this, two, modifier) }
}

/** One view's second level: its sub-views ([labels], [selected] on) and its tools. */
private class LevelTwoSpec(
    val labels: List<String>,
    val selected: Int,
    val onSelect: (Int) -> Unit,
    val tools: @Composable RowScope.() -> Unit,
)

@Composable
private fun levelTwoSpec(two: LibraryLevelTwo): LevelTwoSpec {
    val state = two.state
    // On a phone the tools are their marks alone (the order's name is in its menu), so the sub-views keep the row.
    val compact = LocalYoinWindowInfo.current.layoutMode == LayoutMode.Compact
    val layoutToggle: @Composable RowScope.() -> Unit = {
        LibraryLayoutToggle(layout = two.layout, onLayoutChange = two.onLayoutChange)
    }
    if (two.inboxOn) {
        // The Inbox: what kind of entry, and its archive one tap away (today folded at the list's very end).
        return LevelTwoSpec(
            labels = listOf(
                stringResource(R.string.detail_artist_filter_all),
                stringResource(R.string.library_tab_songs),
                stringResource(R.string.library_tab_albums),
                stringResource(R.string.library_tab_playlists),
            ),
            selected = 0,
            onSelect = {},
            tools = { LevelTwoTool(stringResource(R.string.inbox_archived), YoinSymbols.Folder, compact) },
        )
    }
    val tab = state.selectedTab
    val sort = state.sorts[tab]
    val options = state.sortOptions[tab].orEmpty()
    val sortTool: @Composable RowScope.() -> Unit = {
        if (sort != null && options.size > 1) {
            if (compact) {
                SortMarkTool(sort = sort, options = options, onSortSelected = { two.onSortSelected(tab, it) })
            } else {
                LibrarySortRow(sort = sort, options = options, onSortSelected = { two.onSortSelected(tab, it) })
            }
        }
    }
    return when (tab) {
        LibraryTab.Playlists -> LevelTwoSpec(
            labels = if (state.playlistsByYou.available) {
                listOf(stringResource(R.string.detail_artist_filter_all), stringResource(R.string.library_filter_by_you))
            } else {
                emptyList()
            },
            selected = if (state.playlistsByYou.selected) 1 else 0,
            onSelect = { two.onPlaylistsByYouChange(it == 1) },
            tools = {
                sortTool()
                layoutToggle()
            },
        )
        LibraryTab.Albums -> {
            val kinds = remember(state.albums) {
                state.albums?.let { albums -> ReleaseKindFilter.offeredFor(albums.map { it.releaseType }) }.orEmpty()
            }
            val kind = LocalLibraryKindFilter.current ?: remember { mutableStateOf(ReleaseKindFilter.All) }
            LevelTwoSpec(
                labels = kinds.map { releaseKindFilterLabel(it) },
                selected = kinds.indexOf(kind.value).coerceAtLeast(0),
                onSelect = { kind.value = kinds[it] },
                tools = {
                    sortTool()
                    layoutToggle()
                },
            )
        }
        LibraryTab.Songs -> LevelTwoSpec(
            labels = emptyList(),
            selected = 0,
            onSelect = {},
            tools = {
                // A random sample's order is the sample: its name, and a tap draws another.
                if (state.canReshuffleSongs) {
                    LevelTwoTool(stringResource(R.string.library_songs_random_mix), YoinSymbols.Shuffle, compact)
                }
                layoutToggle()
            },
        )
        LibraryTab.Favorites -> LevelTwoSpec(
            labels = listOf(
                stringResource(R.string.detail_artist_filter_all),
                stringResource(R.string.library_favorites_section_artists),
                stringResource(R.string.library_favorites_section_albums),
                stringResource(R.string.library_favorites_section_songs),
            ),
            selected = 0,
            onSelect = {},
            tools = { layoutToggle() },
        )
        else -> LevelTwoSpec(
            labels = emptyList(),
            selected = 0,
            onSelect = {},
            tools = {
                sortTool()
                layoutToggle()
            },
        )
    }
}

@Composable
private fun LevelTwoRow(option: LibraryTabOption, two: LibraryLevelTwo, modifier: Modifier) {
    val spec = levelTwoSpec(two)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(end = 8.dp)) {
                if (spec.labels.isNotEmpty()) {
                    when (option) {
                        LibraryTabOption.ConnectedGroup -> ConnectedSegments(spec)
                        LibraryTabOption.SecondaryTabs -> UnderlineTabs(spec)
                        LibraryTabOption.ExpressiveChips -> ChipSegments(spec, tonal = false)
                        LibraryTabOption.ExpressiveChipsTonal -> ChipSegments(spec, tonal = true)
                        LibraryTabOption.Current -> Unit
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = spec.tools,
            )
        }
        if (option == LibraryTabOption.SecondaryTabs) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** Option A: M3 Expressive's connected button group (ButtonGroupDefaults' connected shapes over ToggleButtons). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectedSegments(spec: LevelTwoSpec) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier.horizontalEdgeFadeOnScroll(scroll).horizontalScroll(scroll).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        spec.labels.forEachIndexed { index, label ->
            ToggleButton(
                checked = index == spec.selected,
                onCheckedChange = { spec.onSelect(index) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    spec.labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp),
                elevation = null,
                modifier = Modifier.heightIn(min = 36.dp).semantics { role = Role.RadioButton },
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Option B: M3's secondary tabs, text over an underline, on the page's own background. */
@Composable
private fun UnderlineTabs(spec: LevelTwoSpec) {
    SecondaryScrollableTabRow(
        selectedTabIndex = spec.selected,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        edgePadding = 0.dp,
        minTabWidth = 0.dp,
        divider = {},
    ) {
        spec.labels.forEachIndexed { index, label ->
            Tab(
                selected = index == spec.selected,
                onClick = { spec.onSelect(index) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

/**
 * Option A / A′: M3 Expressive's filter chips. [FilterChipDefaults.shapes] is the expressive shape set (12dp at rest,
 * a full pill when on, squarer while pressed); [tonal] swaps the outline for the tonal colours.
 */
@Composable
private fun ChipSegments(spec: LevelTwoSpec, tonal: Boolean) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier.horizontalEdgeFadeOnScroll(scroll).horizontalScroll(scroll).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        spec.labels.forEachIndexed { index, label ->
            val on = index == spec.selected
            FilterChip(
                selected = on,
                onClick = { spec.onSelect(index) },
                label = { Text(label, maxLines = 1) },
                shapes = FilterChipDefaults.shapes(),
                leadingIcon = if (on) {
                    { Icon(YoinSymbols.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
                colors = if (tonal) FilterChipDefaults.tonalFilterChipColors() else FilterChipDefaults.filterChipColors(),
                border = if (tonal) null else FilterChipDefaults.filterChipBorder(enabled = true, selected = on),
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

/** A quiet tool at the row's end, the order's look ([LibrarySortRow]): its name and its mark, or the mark alone. */
@Composable
private fun LevelTwoTool(label: String, icon: ImageVector, compact: Boolean) {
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

/** The order as its mark alone (a phone's second level): a tap opens the orders, the one in use checked. */
@Composable
private fun SortMarkTool(sort: LibrarySort, options: List<LibrarySort>, onSortSelected: (LibrarySort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                YoinSymbols.Sort,
                contentDescription = sort.label(),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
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
