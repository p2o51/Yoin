@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * What search lists besides the service's types (YOI-146): the Inbox's entries and Yoin Blend's mixes, the two views
 * Library's row leads with. Neither is a [LibrarySearchFilter] (iOS shares those); the surface keeps which is on.
 */
enum class LibrarySearchExtra { Inbox, Blend }

/** The type chips in Library's own row order ([LibraryTab]), Memories (search's own) last. */
private val SearchChipOrder = listOf(
    LibrarySearchFilter.Playlists,
    LibrarySearchFilter.Artists,
    LibrarySearchFilter.Albums,
    LibrarySearchFilter.Songs,
    LibrarySearchFilter.Memories,
)

/**
 * The search surface's chip row, made like Library's ([LibraryFilterRow], owner YOI-146: 搜索要和真实的资料库选项对齐,
 * UI 一样): the scope pair (catalog | library, only where the account searched has a catalog) and a hairline, then
 * Library's views in its order — 收件箱, 播放列表, 拼配, 艺术家, 专辑, 歌曲 — and Memories. The same chips
 * ([LibraryTabChip]); none on is All, and a ✕ unfolds in front of the row while one is, as in Library. Tapping the
 * chip that is on turns it off again. A chip turned on comes into view as the ✕ narrows the row, as in Library.
 *
 * Full bleed — it scrolls under the surface's edges with the scroll-aware fade — while its resting first chip sits
 * on the results' left edge.
 *
 * The pickers that search the same library (YOI-146: the note's @ picker, Blend's add sources) use this row too,
 * with the chips that name what they can pick.
 *
 * @param showInbox whether the Inbox has a chip (it does wherever Library has its Inbox).
 * @param showBlend whether Blend has a chip (Labs Blend on, as in Library).
 * @param clearable whether no chip on (All) is a choice: false keeps one on (Blend's Playlists | Songs), no ✕.
 */
@Composable
internal fun LibrarySearchChipRow(
    catalogScope: LibrarySearchScope?,
    selectedScope: LibrarySearchScope,
    onScopeSelected: (LibrarySearchScope) -> Unit,
    filters: List<LibrarySearchFilter>,
    selectedFilter: LibrarySearchFilter,
    onFilterSelected: (LibrarySearchFilter) -> Unit,
    extra: LibrarySearchExtra?,
    onExtraSelected: (LibrarySearchExtra?) -> Unit,
    fillCanvas: Boolean,
    modifier: Modifier = Modifier,
    showInbox: Boolean = false,
    showBlend: Boolean = false,
    clearable: Boolean = true,
) {
    val haptics = rememberYoinHaptics()
    // The search surface is a step brighter than Library's page (M3's surfaceContainerHigh), so the chips at rest
    // are too: the same step up from what is under them as Library's.
    val rest = MaterialTheme.colorScheme.surfaceContainerHighest
    val filtered = clearable && (extra != null || selectedFilter != LibrarySearchFilter.All)
    val clear = {
        haptics.performTick()
        if (extra != null) onExtraSelected(null)
        if (selectedFilter != LibrarySearchFilter.All) onFilterSelected(LibrarySearchFilter.All)
    }
    val clearVisibility = remember { MutableTransitionState(filtered) }
    clearVisibility.targetState = filtered
    var rowWidth by remember { mutableIntStateOf(0) }
    val revealWhen: @Composable (Boolean) -> Modifier = { on ->
        if (on) rememberRevealOnArrival(arriving = { !clearVisibility.isIdle }, rowWidth = { rowWidth }) else Modifier
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Where libraryPageWidth puts the results column, plus the rows' own 16dp.
        val columnStart = if (fillCanvas) 16.dp else ((maxWidth - YoinPageWidths.Feed) / 2).coerceAtLeast(0.dp)
        val pageStart = columnStart + 16.dp
        // As in Library: the ✕ brings its own margin, the chips' inset gives way to the gap after it.
        val chipsStart by animateDpAsState(
            targetValue = if (filtered) 8.dp else pageStart,
            animationSpec = YoinMotion.spatialSpring(),
            label = "searchChipsStart",
        )
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visibleState = clearVisibility,
                enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                LibraryClearFilterChip(
                    onClick = clear,
                    modifier = Modifier.padding(start = pageStart),
                    restContainer = rest,
                )
            }
            ExpressiveSegmentRow(
                modifier = Modifier.weight(1f).onSizeChanged { rowWidth = it.width },
                contentPadding = PaddingValues(start = chipsStart, end = pageStart),
            ) {
                if (catalogScope != null) {
                    Row(
                        modifier = Modifier.selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(catalogScope, LibrarySearchScope.CurrentLibrary).forEach { scope ->
                            key(scope) {
                                LibraryTabChip(
                                    label = scope.searchChipLabel(),
                                    selected = scope == selectedScope,
                                    onClick = {
                                        if (scope != selectedScope) {
                                            haptics.performTick()
                                            onScopeSelected(scope)
                                        }
                                    },
                                    restContainer = rest,
                                )
                            }
                        }
                    }
                    VerticalDivider(
                        modifier = Modifier
                            .height(SearchChipDividerHeight)
                            .align(Alignment.CenterVertically),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                Row(
                    modifier = Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val extraChip: @Composable (LibrarySearchExtra, String) -> Unit = { which, label ->
                        key(which) {
                            val on = extra == which
                            LibraryTabChip(
                                label = label,
                                selected = on,
                                onClick = {
                                    haptics.performTick()
                                    if (!on && selectedFilter != LibrarySearchFilter.All) {
                                        onFilterSelected(LibrarySearchFilter.All)
                                    }
                                    onExtraSelected(if (on) null else which)
                                },
                                modifier = revealWhen(on),
                                restContainer = rest,
                            )
                        }
                    }
                    if (showInbox) extraChip(LibrarySearchExtra.Inbox, stringResource(R.string.inbox_tab))
                    val blendChip: @Composable () -> Unit = {
                        if (showBlend) extraChip(LibrarySearchExtra.Blend, stringResource(R.string.blend_tab))
                    }
                    if (LibrarySearchFilter.Playlists !in filters) blendChip()
                    SearchChipOrder.filter { it in filters }.forEach { filter ->
                        key(filter) {
                            val on = extra == null && filter == selectedFilter
                            LibraryTabChip(
                                label = filter.searchChipLabel(),
                                selected = on,
                                onClick = {
                                    if (!on || clearable) {
                                        haptics.performTick()
                                        if (extra != null) onExtraSelected(null)
                                        onFilterSelected(if (on) LibrarySearchFilter.All else filter)
                                    }
                                },
                                modifier = revealWhen(on),
                                restContainer = rest,
                            )
                        }
                        if (filter == LibrarySearchFilter.Playlists) blendChip()
                    }
                }
            }
        }
    }
}

/** The hairline between the scope pair and the views: about the chips' label height. */
private val SearchChipDividerHeight = 24.dp

/** A type chip's name: Library's own view names, Memories search's. */
@Composable
private fun LibrarySearchFilter.searchChipLabel(): String = when (this) {
    LibrarySearchFilter.All -> stringResource(R.string.library_search_filter_all)
    LibrarySearchFilter.Playlists -> stringResource(R.string.library_tab_playlists)
    LibrarySearchFilter.Artists -> stringResource(R.string.library_tab_artists)
    LibrarySearchFilter.Albums -> stringResource(R.string.library_tab_albums)
    LibrarySearchFilter.Songs -> stringResource(R.string.library_tab_songs)
    LibrarySearchFilter.Memories -> stringResource(R.string.library_search_filter_memories)
}

@Composable
private fun LibrarySearchScope.searchChipLabel(): String = when (this) {
    LibrarySearchScope.SpotifyGlobal -> stringResource(R.string.library_search_scope_spotify)
    LibrarySearchScope.AppleMusicGlobal -> stringResource(R.string.library_search_scope_apple_music)
    LibrarySearchScope.CurrentLibrary -> stringResource(R.string.library_search_scope_library)
}

/**
 * The catalog the scope pair offers next to the library: the picked account's service's (YOI-146), else the one in
 * use's; null where the account searched has none (Subsonic).
 */
internal fun LibraryUiState.Content.searchCatalogScope(): LibrarySearchScope? {
    val account = searchAccount
    if (account != null) {
        if (Capability.CATALOG_SEARCH !in account.capabilities) return null
        return when (account.providerId) {
            MediaId.PROVIDER_APPLE_MUSIC -> LibrarySearchScope.AppleMusicGlobal
            MediaId.PROVIDER_SPOTIFY -> LibrarySearchScope.SpotifyGlobal
            else -> null
        }
    }
    return when {
        canSearchAppleMusicCatalog -> LibrarySearchScope.AppleMusicGlobal
        canSearchSpotifyCatalog -> LibrarySearchScope.SpotifyGlobal
        else -> null
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, widthDp = 400)
@Composable
private fun LibrarySearchChipRowPreview() {
    YoinTheme {
        var filter by remember { mutableStateOf(LibrarySearchFilter.All) }
        var extra by remember { mutableStateOf<LibrarySearchExtra?>(null) }
        LibrarySearchChipRow(
            catalogScope = LibrarySearchScope.SpotifyGlobal,
            selectedScope = LibrarySearchScope.CurrentLibrary,
            onScopeSelected = {},
            filters = LibrarySearchFilter.entries,
            selectedFilter = filter,
            onFilterSelected = { filter = it },
            extra = extra,
            onExtraSelected = { extra = it },
            fillCanvas = false,
            showInbox = true,
            showBlend = true,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}
