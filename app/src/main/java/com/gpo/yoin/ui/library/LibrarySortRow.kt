@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.minimumTouchTarget
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget

/** The press area reaches this far past the label each side, the label staying on the page edge. */
private val SortRowPressBleed = 8.dp

/** The layout switch's 48dp button around a 20dp mark: its padding reaches into the page margin. */
private val LayoutTogglePressBleed = 14.dp

/**
 * The head of Library's collection, Spotify's "↕ Recents ……… ⊞": the view's
 * order on the left (only where it offers two or more, [LibrarySortRow]; Songs
 * as a random sample shows "Random mix ⤮" there instead, a tap drawing another,
 * [onReshuffle]) and the grid / list switch at the right end, on every view.
 * One row for every filter (one key in the grid), so a filter switch leaves it
 * in place: the order's name cross-fades, and a view without orders lets it
 * fade out. The views' own sub-views live in the chip row above (YOI-92), so
 * this is every view's one tools line, the Inbox's included (its 已归档).
 */
@Composable
internal fun LibraryCollectionHead(
    sort: LibrarySort?,
    options: List<LibrarySort>,
    onSortSelected: (LibrarySort) -> Unit,
    layout: LibraryLayout,
    onLayoutChange: (LibraryLayout) -> Unit,
    modifier: Modifier = Modifier,
    onReshuffle: (() -> Unit)? = null
) {
    val haptics = rememberYoinHaptics()
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val shownSort = sort?.takeIf { options.size > 1 }
        AnimatedVisibility(
            visible = shownSort == null && onReshuffle != null,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        ) {
            LibraryHeadTool(
                label = stringResource(R.string.library_songs_random_mix),
                icon = YoinSymbols.Shuffle,
                onClick = {
                    haptics.performTick()
                    onReshuffle?.invoke()
                },
                onClickLabel = stringResource(R.string.library_cd_reshuffle)
            )
        }
        AnimatedVisibility(
            visible = shownSort != null,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        ) {
            // The last order shown stays while the label fades out.
            var lastSort by remember { mutableStateOf(shownSort ?: LibrarySort.Recents) }
            if (shownSort != null) lastSort = shownSort
            AnimatedContent(
                targetState = lastSort to options,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                contentKey = { it.first },
                label = "librarySort"
            ) { (shown, offered) ->
                LibrarySortRow(sort = shown, options = offered, onSortSelected = onSortSelected)
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        LibraryLayoutToggle(layout = layout, onLayoutChange = onLayoutChange)
    }
}

/**
 * A tool on the head line, in the order's look ([LibrarySortRow]): its name and its mark. Its press area reaches
 * past the label each side, the label staying on the page edge at whichever end it sits ([endAligned]).
 */
@Composable
internal fun LibraryHeadTool(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
    endAligned: Boolean = false
) {
    Row(
        modifier = modifier
            .offset(x = if (endAligned) SortRowPressBleed else -SortRowPressBleed)
            .minimumTouchTarget()
            .clip(RoundedCornerShape(12.dp))
            .handPointer()
            .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = SortRowPressBleed, vertical = 10.dp)
            .seamFade(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Grid ↔ list, at the sort row's end (Spotify's Your Library). The mark is the
 * layout a tap switches to: rows while the grid shows, cards while the list does.
 */
@Composable
internal fun LibraryLayoutToggle(
    layout: LibraryLayout,
    onLayoutChange: (LibraryLayout) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberYoinHaptics()
    val next = if (layout == LibraryLayout.Grid) LibraryLayout.List else LibraryLayout.Grid
    val label = stringResource(
        if (next == LibraryLayout.List) R.string.library_layout_show_list else R.string.library_layout_show_grid
    )
    IconButton(
        onClick = {
            haptics.performTick()
            onLayoutChange(next)
        },
        // The mark's own edge sits on the page's: the button's padding reaches into the margin.
        modifier = modifier
            .offset(x = LayoutTogglePressBleed)
            .minimumTouchTarget()
            .demoTarget("libraryLayoutToggle")
            .handPointer()
            .seamFade()
    ) {
        AnimatedContent(
            targetState = next,
            transitionSpec = {
                (YoinMotion.fadeIn(role = YoinMotionRole.Standard) + YoinMotion.scaleIn(role = YoinMotionRole.Standard, initialScale = 0.6f)) togetherWith
                    (YoinMotion.fadeOut(role = YoinMotionRole.Standard) + YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.6f))
            },
            label = "libraryLayoutMark"
        ) { target ->
            Icon(
                imageVector = if (target == LibraryLayout.List) YoinSymbols.ViewList else YoinSymbols.ViewCards,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * The order a Library view is in, at the top of its list (it scrolls away with
 * it): the order's name and the sort mark. A tap opens the orders the view
 * offers ([librarySortOptions]); the one in use carries a check.
 */
@Composable
internal fun LibrarySortRow(
    sort: LibrarySort,
    options: List<LibrarySort>,
    onSortSelected: (LibrarySort) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val haptics = rememberYoinHaptics()
    val label = sort.label()
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .offset(x = -SortRowPressBleed)
                .minimumTouchTarget()
                .clip(RoundedCornerShape(12.dp))
                .handPointer()
                .clickable(
                    onClickLabel = stringResource(R.string.library_sort_action),
                    role = Role.DropdownList
                ) { expanded = true }
                .padding(horizontal = SortRowPressBleed, vertical = 10.dp)
                .seamFade(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Icon(
                imageVector = YoinSymbols.Sort,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        YoinDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                YoinDropdownMenuItem(
                    text = option.label(),
                    onClick = {
                        expanded = false
                        if (option != sort) {
                            haptics.performTick()
                            onSortSelected(option)
                        }
                    },
                    trailingIcon = if (option == sort) {
                        { Icon(imageVector = YoinSymbols.Check, contentDescription = null) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@Composable
internal fun LibrarySort.label(): String = when (this) {
    LibrarySort.Recents -> stringResource(R.string.library_sort_recents)
    LibrarySort.RecentlyAdded -> stringResource(R.string.library_sort_recently_added)
    LibrarySort.Alphabetical -> stringResource(R.string.library_sort_alphabetical)
    LibrarySort.Creator -> stringResource(R.string.library_sort_creator)
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LibrarySortRowPreview() {
    YoinTheme {
        var sort by remember { mutableStateOf(LibrarySort.Recents) }
        LibrarySortRow(
            sort = sort,
            options = LibrarySort.entries,
            onSortSelected = { sort = it },
            modifier = Modifier.padding(16.dp)
        )
    }
}
