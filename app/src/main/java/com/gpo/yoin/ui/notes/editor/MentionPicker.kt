package com.gpo.yoin.ui.notes.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.library.LibrarySearchFilter
import com.gpo.yoin.ui.library.LibrarySearchChipRow
import com.gpo.yoin.ui.library.LibrarySearchPickerBar
import com.gpo.yoin.ui.library.LibrarySearchScope
import com.gpo.yoin.ui.library.SearchResultsContent
import com.gpo.yoin.ui.library.SectionHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/*
 * The @ picker (YOI-94, owner: "why not just reuse the Library search? Why build a separate UI for it?"): typing
 * `@` in a note opens the Library search itself — its pill, its chip row, its tiles and rows — as a sheet over
 * the editor, and a tapped result is mentioned instead of opened. At the pill's end, Search's account avatar
 * (YOI-146): any account on this device can be picked there, its library searched and its song mentioned without
 * leaving the account in use (the mention names that account, `acc`, so it resolves to it later).
 */

/** The picker's type chips: Library's, less what a note can't name (playlists) or search here (memories). */
internal val MentionPickerFilters: List<LibrarySearchFilter> = LibrarySearchFilter.entries.filter {
    it != LibrarySearchFilter.Playlists && it != LibrarySearchFilter.Memories
}

/** The @ picker as a sheet over the editor; a pick goes back into the note at the `@`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MentionPickerSheet(
    initialQuery: String,
    source: MentionPickerSource,
    onPick: (NoteMention) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // The note takes the keyboard back as the picker goes.
    YoinModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, keyboardStays = true) {
        MentionPicker(
            initialQuery = initialQuery,
            source = source,
            onPick = onPick,
            modifier = Modifier.fillMaxSize().imePadding(),
        )
    }
}

/** What the picker lists now: whose and for which words, and how the search went. */
@Immutable
internal data class MentionPickerResults(
    val profileId: String? = null,
    val query: String = "",
    val results: SearchResults? = null,
    val searching: Boolean = false,
    val failed: Boolean = false,
)

/**
 * The picker's page: Library search's pill (starting with [initialQuery], the words typed after the `@`) with the
 * account avatar, Search's chip row, and Library's results. A blank query lists what the account played lately.
 */
@Composable
internal fun MentionPicker(
    initialQuery: String,
    source: MentionPickerSource,
    onPick: (NoteMention) -> Unit,
    modifier: Modifier = Modifier,
    focusOnOpen: Boolean = true,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val field = rememberTextFieldState(initialQuery)
    val accounts by source.accounts.collectAsState(initial = emptyList())
    var chosen by remember { mutableStateOf<String?>(null) }
    // The account searched: the one chosen, else the one in use.
    val profileId = chosen?.takeIf { id -> accounts.any { it.id == id } }
        ?: accounts.firstOrNull { it.isActive }?.id
        ?: accounts.firstOrNull()?.id
    var filter by remember { mutableStateOf(LibrarySearchFilter.All) }
    var shown by remember { mutableStateOf(MentionPickerResults()) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(source, profileId, attempt) {
        val account = profileId ?: return@LaunchedEffect
        snapshotFlow { field.text.toString().trim() }
            .distinctUntilChanged()
            .collectLatest { query ->
                // The last results stay up while the next words are searched, but never under another account.
                val kept = shown.takeIf { it.profileId == account } ?: MentionPickerResults(account, query)
                shown = kept.copy(searching = query.isNotEmpty(), failed = false)
                if (query.isNotEmpty()) delay(SearchDebounceMs)
                shown = try {
                    MentionPickerResults(account, query, source.search(account, query))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    MentionPickerResults(account, query, failed = query.isNotEmpty())
                }
            }
    }
    val pick: (suspend (String?) -> NoteMention?) -> Unit = { mentionFor ->
        val account = shown.profileId
        scope.launch {
            val key = account?.let { source.accountKey(it) }
            mentionFor(key)?.let { mention ->
                haptics.performConfirm()
                onPick(mention)
            }
        }
    }
    val focus = remember { FocusRequester() }
    if (focusOnOpen) {
        LaunchedEffect(Unit) {
            delay(FocusDelayMs)
            runCatching { focus.requestFocus() }
        }
    }
    Column(modifier = modifier.testTag(MentionPickerTag)) {
        // Search's own top (YOI-146): its pill, and the avatar of the account searched at its end.
        LibrarySearchPickerBar(
            field = field,
            placeholder = stringResource(R.string.notes_mention_search_hint),
            searching = shown.searching,
            fieldModifier = Modifier.focusRequester(focus).testTag(MentionPickerFieldTag),
            accounts = accounts,
            selectedAccount = profileId,
            onSelectAccount = { id -> chosen = id },
        )
        // Search's chip row, with the types a note can name.
        LibrarySearchChipRow(
            catalogScope = null,
            selectedScope = LibrarySearchScope.CurrentLibrary,
            onScopeSelected = {},
            filters = MentionPickerFilters,
            selectedFilter = filter,
            onFilterSelected = { filter = it },
            extra = null,
            onExtraSelected = {},
            fillCanvas = false,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        val blank = shown.query.isEmpty()
        val results = shown.results
        if (blank && results != null && results.isEmpty) {
            val name = accounts.firstOrNull { it.id == profileId }?.title.orEmpty()
            Text(
                text = stringResource(R.string.notes_mention_picker_type_to_search, name),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
            return@Column
        }
        if (blank && results != null) SectionHeader(stringResource(R.string.notes_mention_picker_recent))
        SearchResultsContent(
            searchResults = results,
            isSearching = shown.searching && results == null,
            searchError = if (shown.failed) UiText.Res(R.string.library_error_search) else null,
            onRetrySearch = { attempt++ },
            // Played lately has no best match to lead with: All lists its songs.
            filter = if (blank && filter == LibrarySearchFilter.All) LibrarySearchFilter.Songs else filter,
            resultsQuery = shown.query,
            notedSongIds = emptySet(),
            onArtistClick = { id -> pick { key -> results?.artists?.firstOrNull { it.id.toString() == id }?.let { mentionOf(it, key) } } },
            onAlbumClick = { id -> pick { key -> results?.albums?.firstOrNull { it.id.toString() == id }?.let { mentionOf(it, key) } } },
            onPlaylistClick = {},
            onSongClick = { track, _, _ -> pick { key -> mentionOf(track, key) } },
            onSongLongClick = null,
            coverArtUrlBuilder = null,
            profileId = shown.profileId,
            onShowAll = { filter = it },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

internal const val MentionPickerTag = "mentionPicker"
internal const val MentionPickerFieldTag = "mentionPickerField"

private const val SearchDebounceMs = 250L

/** After the sheet has risen: the field takes the keyboard from the note. */
private const val FocusDelayMs = 120L
