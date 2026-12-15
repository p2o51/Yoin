package com.gpo.yoin.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * YOI-92 design prototypes, render-only: Library's review renders (LibraryTabPrototypeRenders) put one here to
 * try another look for the views' second level (the row under the chips) across every view, the Inbox's too.
 * Nothing in the app provides one: with none, Library draws exactly what it always has.
 *
 * With one, the chip row leaves out Playlists' By You, the collection leaves out its own head lines (the order and
 * grid / list switch, Albums' kind tabs, Songs' Random mix), and [secondLevel] draws them once under the chips.
 *
 * @param inkFirstLevel the chip that is on takes the ink (primary) instead of the tonal secondary container, so
 *   the first level reads above the second.
 */
@Immutable
internal class LibraryLevelPrototype(
    val inkFirstLevel: Boolean,
    val secondLevel: @Composable (LibraryLevelTwo, Modifier) -> Unit,
)

/** What the second level shows for the view that is on: the [state] it reads, and the hands it acts through. */
@Immutable
internal class LibraryLevelTwo(
    val state: LibraryUiState.Content,
    val inboxOn: Boolean,
    val layout: LibraryLayout,
    val onLayoutChange: (LibraryLayout) -> Unit,
    val onSortSelected: (view: LibraryTab, sort: LibrarySort) -> Unit,
    val onPlaylistsByYouChange: (Boolean) -> Unit,
    val onReshuffleSongs: () -> Unit,
)

internal val LocalLibraryLevelPrototype = staticCompositionLocalOf<LibraryLevelPrototype?> { null }

/** The collection's cells without the head lines a [LibraryLevelPrototype]'s second level draws instead. */
internal fun LibraryCollectionModel.withoutHeadLines(): LibraryCollectionModel {
    val kept = cells.filterNot {
        it == LibraryCell.Head || it == LibraryCell.KindFilter || it == LibraryCell.RandomMix
    }
    return copy(cells = kept, leadingItems = leadingItems - (cells.size - kept.size))
}
