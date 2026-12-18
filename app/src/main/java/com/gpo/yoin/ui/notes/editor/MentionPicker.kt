package com.gpo.yoin.ui.notes.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.ExpressiveSegmentChip
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.library.LibrarySearchFilter
import com.gpo.yoin.ui.library.LibrarySearchFilterRow
import com.gpo.yoin.ui.library.LibrarySearchScope
import com.gpo.yoin.ui.library.SearchResultsContent
import com.gpo.yoin.ui.library.SectionHeader
import com.gpo.yoin.ui.settings.AccountAvatar
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.settings.serviceIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/*
 * The @ picker (YOI-94, owner: "why not just reuse the Library search? Why build a separate UI for it?"): typing
 * `@` in a note opens the Library search itself — its field, its type chips, its tiles and rows — as a sheet over
 * the editor, and a tapped result is mentioned instead of opened. Above the chips, every account on this device:
 * another one's library can be searched and its song mentioned without leaving the account in use (the mention
 * names that account, `acc`, so it resolves to it later).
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
    YoinModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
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
 * The picker's page: Library search's field (starting with [initialQuery], the words typed after the `@`), the
 * accounts, Library's type chips, and Library's results. A blank query lists what the account played lately.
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
                shown = shown.copy(searching = query.isNotEmpty(), failed = false)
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
        MentionPickerField(field, searching = shown.searching, modifier = Modifier.focusRequester(focus))
        if (accounts.size > 1 && profileId != null) {
            MentionPickerAccounts(
                accounts = accounts,
                selected = profileId,
                onSelect = { id ->
                    haptics.performTick()
                    chosen = id
                },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        LibrarySearchFilterRow(
            catalogScope = null,
            selectedScope = LibrarySearchScope.CurrentLibrary,
            onScopeSelected = {},
            filters = MentionPickerFilters,
            selectedFilter = filter,
            onFilterSelected = { filter = it },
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

/** Library search's field, as its collapsed pill draws it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MentionPickerField(field: TextFieldState, searching: Boolean, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    Surface(
        shape = SearchBarDefaults.inputFieldShape,
        color = SearchBarDefaults.colors().containerColor,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
    ) {
        SearchBarDefaults.InputField(
            state = field,
            onSearch = { keyboard?.hide() },
            expanded = false,
            onExpandedChange = {},
            modifier = modifier.fillMaxWidth().testTag(MentionPickerFieldTag),
            placeholder = { Text(stringResource(R.string.notes_mention_search_hint)) },
            leadingIcon = { Icon(YoinSymbols.Search, contentDescription = null) },
            trailingIcon = {
                if (searching) {
                    YoinLoadingIndicator(modifier = Modifier.size(18.dp), size = 18.dp)
                } else if (field.text.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            haptics.performTick()
                            field.setTextAndPlaceCursorAtEnd("")
                        },
                        modifier = Modifier.handPointer(),
                    ) {
                        Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.library_cd_clear_search))
                    }
                }
            },
        )
    }
}

/** Every account on this device, as chips: its avatar and name; the one searched is selected. */
@Composable
private fun MentionPickerAccounts(
    accounts: List<ProfileCard>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ExpressiveSegmentRow(modifier = modifier, contentPadding = PaddingValues(horizontal = 16.dp)) {
        Row(modifier = Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { card ->
                val identity = card.provider.serviceIdentity
                val isSelected = card.id == selected
                ExpressiveSegmentChip(
                    label = card.title,
                    selected = isSelected,
                    onClick = { onSelect(card.id) },
                    modifier = Modifier.testTag(mentionPickerAccountTag(card.id)),
                    leading = {
                        AccountAvatar(
                            monogram = monogramOf(card.title, stringResource(identity.nameRes)),
                            shapeIndex = card.avatarShape,
                            identity = identity,
                            ringColor = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            photoUrl = card.photoUrl,
                            size = AccountAvatarSize,
                        )
                    },
                )
            }
        }
    }
}

internal const val MentionPickerTag = "mentionPicker"
internal const val MentionPickerFieldTag = "mentionPickerField"

internal fun mentionPickerAccountTag(profileId: String) = "mentionPickerAccount-$profileId"

private val AccountAvatarSize = 24.dp
private const val SearchDebounceMs = 250L

/** After the sheet has risen: the field takes the keyboard from the note. */
private const val FocusDelayMs = 120L
