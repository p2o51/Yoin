package com.gpo.yoin.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * YOI-92 design prototypes, render-only: Library's review renders (LibraryTabPrototypeRenders) put one here to try
 * the views' two levels (the chips, and each view's own sub-views and tools) in ONE row. Nothing in the app
 * provides one: with none, Library draws exactly what it always has.
 *
 * With one, [row] draws in the chip row's place (phone and Medium headers; the one-row Wide and landscape headers
 * keep their own chips), and the collection leaves out its own head lines (the order and grid / list switch,
 * Albums' kind tabs, Songs' Random mix), which the row carries instead.
 */
@Immutable
internal class LibraryLevelPrototype(
    val row: @Composable (LibraryLevelRow, Modifier) -> Unit,
)

/** What the one row shows and acts through: the [state], the Inbox's chip, and the views' hands. */
@Immutable
internal class LibraryLevelRow(
    val state: LibraryUiState.Content,
    val inbox: LibraryInboxChip?,
    val onTabSelected: (LibraryTab) -> Unit,
    val layout: LibraryLayout,
    val onLayoutChange: (LibraryLayout) -> Unit,
    val onSortSelected: (view: LibraryTab, sort: LibrarySort) -> Unit,
    val onPlaylistsByYouChange: (Boolean) -> Unit,
    val onReshuffleSongs: () -> Unit,
)

internal val LocalLibraryLevelPrototype = staticCompositionLocalOf<LibraryLevelPrototype?> { null }

/** The collection's cells without the head lines a [LibraryLevelPrototype]'s row carries instead. */
internal fun LibraryCollectionModel.withoutHeadLines(): LibraryCollectionModel {
    val kept = cells.filterNot {
        it == LibraryCell.Head || it == LibraryCell.KindFilter || it == LibraryCell.RandomMix
    }
    return copy(cells = kept, leadingItems = leadingItems - (cells.size - kept.size))
}
