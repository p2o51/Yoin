@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyDoodleColumn
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/** What a search chip lists, and the [query] it answers. [results] null: the service hasn't answered it (or failed). */
@Immutable
internal data class LibrarySearchRows(
    val query: String = "",
    val results: SearchResults? = null,
    val memories: MemorySearchMatches = MemorySearchMatches.Empty,
    // [query] is the one typed now, so finding nothing is an answer.
    val answersTyped: Boolean = true,
)

/**
 * The rows of All and the service's types. Those the last query found stay until the typed one has its answer; with
 * none to keep, the notes and memories show ahead of the service, as [searchMemoryRows].
 */
internal fun LibraryUiState.Content.searchRows(): LibrarySearchRows {
    if (searchQuery.isBlank()) return LibrarySearchRows()
    val memories = searchResultsMemories ?: searchMemories
    val foundSomething = searchResults?.isEmpty == false || !memories.isEmpty
    if (searchResults != null && (searchResultsQuery == searchQuery || foundSomething)) {
        return LibrarySearchRows(searchResultsQuery, searchResults, memories)
    }
    return LibrarySearchRows(searchMemoriesQuery, results = null, searchMemories)
}

/** The Memories chip's rows: from the device, so they change as soon as the typed query's are read, found or not. */
internal fun LibraryUiState.Content.searchMemoryRows(): LibrarySearchRows = when {
    searchQuery.isBlank() -> LibrarySearchRows()
    // Typed back to the query the service's rows still answer.
    searchMemoriesQuery != searchQuery && searchResults != null && searchResultsQuery == searchQuery ->
        LibrarySearchRows(searchQuery, searchResults, searchResultsMemories ?: searchMemories)
    else -> LibrarySearchRows(
        query = searchMemoriesQuery,
        results = searchResults.takeIf { searchResultsQuery == searchMemoriesQuery },
        memories = searchMemories,
        answersTyped = searchMemoriesQuery == searchQuery,
    )
}

/**
 * A list at its top stays there as [page] changes: the service's rows can land above the notes that came first (the
 * best match does), and a list otherwise follows the row it had on top.
 */
@Composable
internal fun StayAtTop(listState: LazyListState, page: Any) {
    DisposableEffect(listState, page) {
        if (!listState.canScrollBackward) listState.requestScrollToItem(0)
        onDispose {}
    }
}

/** The service's failure over the rows found on this device, with the way to ask it again. */
@Composable
internal fun SearchFailureLine(error: UiText?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    // The words stay while the line leaves.
    var shown by remember { mutableStateOf(error) }
    if (error != null && error != shown) shown = error
    AnimatedVisibility(
        visible = error != null,
        modifier = modifier,
        enter = expandVertically(YoinMotion.spatialSpring()) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = shrinkVertically(YoinMotion.spatialSpring()) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = shown?.asString().orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            SearchRetryButton(onRetry)
        }
    }
}

/**
 * A failed search with nothing found on the device either: not "No results found", but the failure with a way back
 * in (same message/Retry language as the page-level Error state).
 */
@Composable
internal fun SearchFailedPage(error: UiText, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyDoodleColumn(
        doodle = EmptyDoodle.Offline,
        reserve = ErrorReserve,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = error.asString(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            SearchRetryButton(onRetry)
        }
    }
}

@Composable
private fun SearchRetryButton(onRetry: () -> Unit) {
    val haptics = rememberYoinHaptics()
    TextButton(
        onClick = {
            haptics.performReject()
            onRetry()
        },
        modifier = Modifier.handPointer(),
    ) {
        Text(stringResource(R.string.library_search_retry))
    }
}

/**
 * A search field's placeholder, always one line: the open search takes the collapsed pill's height, so one that wrapped
 * in the narrow pill left the open field a line taller (YOI-166).
 */
@Composable
internal fun SearchPlaceholder(text: String) {
    Text(text = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * The end of a search field with text in it: ✕, and before it the small loader while the search runs. The loader's
 * place is kept, so the words don't move as it comes and goes.
 */
@Composable
internal fun SearchFieldEnd(searching: Boolean, onClear: () -> Unit) {
    val haptics = rememberYoinHaptics()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(SearchFieldLoaderSize)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = searching,
                enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                YoinLoadingIndicator(size = SearchFieldLoaderSize)
            }
        }
        IconButton(
            onClick = {
                haptics.performTick()
                onClear()
            },
            modifier = Modifier.handPointer(),
        ) {
            Icon(
                imageVector = YoinSymbols.Close,
                contentDescription = stringResource(R.string.library_cd_clear_search),
            )
        }
    }
}

internal val SearchFieldLoaderSize = 18.dp
