package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.ProvideFullScreenSearchBarIcons
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import androidx.compose.foundation.lazy.rememberLazyListState
import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.common.asString
import kotlinx.coroutines.launch

/**
 * Lyrics search, on the M3 Expressive Search API. Driven by [LyricsSearchState];
 * [state] `isOpen` programmatically expands the full-screen search surface (this
 * has no persistent collapsed bar — it's opened by the lyrics "search" action),
 * and collapsing it (back gesture / the leading arrow) reports [onDismiss]. The
 * new [SearchBarDefaults.InputField] is driven by a `TextFieldState`, bridged to
 * the existing provider search via [onQueryChange]/[onSearch].
 *
 * Always composed by the caller (no `if (isOpen)` gate): when collapsed the search
 * bar renders nothing, so the morph in/out is the official animation. The caller
 * passes the same [SearchBarState] to [LyricsActionBar], which wraps the search
 * button in a collapsed SearchBar, so opening/closing uses that button as its anchor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsSearchSheet(
    state: LyricsSearchState,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelect: (LyricsSearchResultUi) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    searchBarState: SearchBarState = rememberSearchBarState(),
    onRestoreOriginal: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val textFieldState = rememberTextFieldState(state.query)

    // Field text → existing provider search (the VM debounces / fans out), and
    // outside resets of the query → field.
    BindSearchFieldToQuery(textFieldState, state.query, onQueryChange)
    // The lyrics "search" action toggles isOpen → expand/collapse the surface.
    LaunchedEffect(state.isOpen) {
        if (state.isOpen) {
            searchBarState.animateToExpanded()
        } else {
            searchBarState.animateToCollapsed()
        }
    }
    // Collapsing (back / leading arrow) reports the dismissal upward.
    LaunchedEffect(searchBarState.currentValue) {
        if (searchBarState.currentValue == SearchBarValue.Collapsed && state.isOpen) {
            onDismiss()
        }
    }

    val inputField: @Composable () -> Unit = {
        SearchBarDefaults.InputField(
            // FullScreenSearchBar also uses the anchor height to constrain its
            // input slot. Our 52 dp icon is shorter than a standard search
            // field; retain the official field height so text is not clipped.
            modifier = Modifier.requiredHeight(SearchBarDefaults.InputFieldHeight),
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = { onSearch(it) },
            placeholder = { Text(stringResource(R.string.np_lyrics_search_placeholder)) },
            leadingIcon = {
                IconButton(onClick = { scope.launch { searchBarState.animateToCollapsed() } }, modifier = Modifier.handPointer()) {
                    Icon(
                        imageVector = YoinSymbols.Back,
                        contentDescription = stringResource(R.string.np_cd_close_lyrics_search),
                    )
                }
            },
            trailingIcon = {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else if (textFieldState.text.isNotEmpty()) {
                    IconButton(onClick = { textFieldState.setTextAndPlaceCursorAtEnd("") }, modifier = Modifier.handPointer()) {
                        Icon(
                            imageVector = YoinSymbols.Close,
                            contentDescription = stringResource(R.string.np_cd_clear),
                        )
                    }
                }
            },
        )
    }

    ProvideFullScreenSearchBarIcons {
        ExpandedFullScreenSearchBar(
            state = searchBarState,
            inputField = inputField,
            modifier = modifier,
        ) {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val resultsState = rememberLazyListState()
            // The error goes in above the row the list is resting on, and the message behind this
            // full-screen window can't be seen: bring it into view.
            LaunchedEffect(state.errorMessage) {
                if (state.errorMessage != null) resultsState.animateScrollToItem(0)
            }
            var touched by remember { mutableStateOf(false) }
            val providers = heldWhile(touched, state.providers)
            val expanded = remember { mutableStateSetOf<String>() }
            // A new search starts with every source empty, and short again.
            val searchedAnew = state.providers.all { it.results.isEmpty() }
            LaunchedEffect(searchedAnew) { if (searchedAnew) expanded.clear() }
            LazyColumn(
                state = resultsState,
                modifier = Modifier
                    .onTouchChange { touched = it }
                    .fillMaxWidth()
                    .weight(1f)
                    // Results sink under the tide line below the search field, as under any fixed chrome.
                    .sheetScrollEdge(resultsState),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = 16.dp + navBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val searchError = state.errorMessage
                if (searchError != null) {
                    item(key = "error") {
                        Text(
                            text = searchError.asString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                if (state.canRestoreOriginal) {
                    item(key = LyricsSearchState.RESTORE_ORIGINAL_KEY) {
                        LyricsSearchResultRow(
                            title = stringResource(R.string.np_lyrics_restore_original),
                            artist = null,
                            applying = state.restoringOriginal,
                            enabled = state.applyingCandidateKey == null,
                            onClick = onRestoreOriginal,
                        )
                    }
                }

                when {
                    providers.isEmpty() && state.loading -> {
                        item(key = "loading") {
                            LyricsProviderStatusRow(
                                text = stringResource(R.string.np_lyrics_searching_providers),
                                loading = true,
                            )
                        }
                    }
                    providers.isEmpty() &&
                        !state.loading &&
                        state.query.isNotBlank() &&
                        state.errorMessage == null -> {
                        item(key = "empty") {
                            Text(
                                text = stringResource(R.string.np_lyrics_none_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 18.dp),
                            )
                        }
                    }
                    else -> {
                        providers.forEachIndexed { providerIndex, provider ->
                            item(key = "header:${provider.providerName}") {
                                LyricsProviderHeader(
                                    providerName = provider.providerName,
                                    inUse = provider.providerName == state.providerInUse,
                                    modifier = Modifier.animateLyricsRow(this),
                                )
                            }
                            when {
                                provider.errorMessage != null -> {
                                    item(key = "error:${provider.providerName}") {
                                        LyricsProviderStatusRow(
                                            text = provider.errorMessage,
                                            error = true,
                                            modifier = Modifier.animateLyricsRow(this),
                                        )
                                    }
                                }
                                state.loading && provider.results.isEmpty() -> {
                                    item(key = "loading:${provider.providerName}") {
                                        LyricsProviderStatusRow(
                                            text = stringResource(R.string.np_lyrics_searching),
                                            loading = true,
                                            modifier = Modifier.animateLyricsRow(this),
                                        )
                                    }
                                }
                                provider.results.isEmpty() -> {
                                    item(key = "empty:${provider.providerName}") {
                                        LyricsProviderStatusRow(
                                            text = stringResource(R.string.np_lyrics_no_results),
                                            modifier = Modifier.animateLyricsRow(this),
                                        )
                                    }
                                }
                                else -> {
                                    val short = provider.results.size > ROWS_PER_PROVIDER &&
                                        provider.providerName !in expanded
                                    items(
                                        items = if (short) provider.results.take(ROWS_PER_PROVIDER) else provider.results,
                                        key = LyricsSearchResultUi::stableKey,
                                    ) { result ->
                                        LyricsSearchResultRow(
                                            title = result.title,
                                            artist = result.artist,
                                            applying = state.applyingCandidateKey == result.stableKey,
                                            enabled = state.applyingCandidateKey == null,
                                            onClick = { onSelect(result) },
                                            modifier = Modifier.animateLyricsRow(this),
                                        )
                                    }
                                    if (short) {
                                        item(key = "more:${provider.providerName}") {
                                            LyricsMoreRow(
                                                onClick = { expanded += provider.providerName },
                                                modifier = Modifier.animateLyricsRow(this),
                                            )
                                        }
                                    }
                                }
                            }
                            if (providerIndex != providers.lastIndex) {
                                item(key = "divider:${provider.providerName}") {
                                    Box(
                                        modifier = Modifier
                                            .animateLyricsRow(this)
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Rows shown per source before its "More". */
private const val ROWS_PER_PROVIDER = 3

/** Rows found later push the others along instead of making them jump. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Modifier.animateLyricsRow(scope: LazyItemScope): Modifier = with(scope) {
    animateItem(
        fadeInSpec = YoinMotion.defaultEffectsSpec(),
        placementSpec = YoinMotion.spatialSpring(),
        fadeOutSpec = YoinMotion.defaultEffectsSpec(),
    )
}

/** [value], standing still while [hold]: the row under a finger is the one that gets the tap. */
@Composable
private fun <T> heldWhile(hold: Boolean, value: T): T {
    val held = remember { arrayOf<Any?>(value) }
    if (!hold) held[0] = value
    @Suppress("UNCHECKED_CAST")
    return held[0] as T
}

private fun Modifier.onTouchChange(onChange: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) onChange(awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed })
    }
}

/**
 * Binds the search field to the model's [query], the FIELD being the source of
 * truth for what is typed: every edit goes up through [onQueryChange], and
 * [query] is written back only when it changed from outside (opening the
 * search seeds it, a song change resets it). The model's query trails the
 * field by a few frames — writing that echo back while typing fast dropped
 * the letters typed since ("Viva La Vida Coldplay" → "Viv L Vi Codpl").
 */
@Composable
internal fun BindSearchFieldToQuery(
    textFieldState: TextFieldState,
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val echoes = remember { SearchFieldEchoes() }
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .collect { text ->
                echoes.sent(text)
                latestOnQueryChange(text)
            }
    }
    LaunchedEffect(query) {
        if (echoes.isOutsideChange(query, textFieldState.text.toString())) {
            textFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }
}

/**
 * The field texts sent to the model that it hasn't echoed back yet, oldest
 * first. A query the model reports that is one of them is the field's own
 * (possibly stale) echo; anything else came from outside.
 */
internal class SearchFieldEchoes {
    private val inFlight = ArrayDeque<String>()

    fun sent(text: String) {
        inFlight.addLast(text)
        while (inFlight.size > MAX_IN_FLIGHT) inFlight.removeFirst()
    }

    /** True when [query] is an outside change the field (showing [fieldText]) must adopt. */
    fun isOutsideChange(query: String, fieldText: String): Boolean {
        val echo = inFlight.indexOf(query)
        if (echo >= 0) {
            // The model has caught up to this send; older ones are moot.
            repeat(echo + 1) { inFlight.removeFirst() }
            return false
        }
        inFlight.clear()
        return query != fieldText
    }

    private companion object {
        // Far beyond any typing burst between two frames; only bounds growth.
        const val MAX_IN_FLIGHT = 64
    }
}

@Composable
private fun LyricsProviderHeader(
    providerName: String,
    inUse: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { if (inUse) selected = true }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = providerName.toLyricsProviderLabel(LocalContext.current.resources),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
        )
        // The mark the devices sheet has for the active one.
        if (inUse) {
            Icon(
                imageVector = YoinSymbols.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Opens the rest of a source's rows in place. */
@Composable
private fun LyricsMoreRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .handPointer()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.np_lyrics_more),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = YoinSymbols.ChevronDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LyricsProviderStatusRow(
    text: String,
    loading: Boolean = false,
    error: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
            )
            Spacer(modifier = Modifier.size(10.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (error) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun LyricsSearchResultRow(
    title: String,
    artist: String?,
    applying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .handPointer(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artist != null) {
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (applying) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = YoinSymbols.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun LyricsApplyDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.np_lyrics_apply_title)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 360.dp),
                placeholder = { Text(stringResource(R.string.np_lyrics_field_placeholder)) },
                minLines = 8,
            )
        },
        confirmButton = {
            TextButton(
                enabled = draft.isNotBlank(),
                onClick = { onApply(draft) },
                modifier = Modifier.handPointer(enabled = draft.isNotBlank()),
            ) {
                Text(stringResource(R.string.np_lyrics_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.np_lyrics_cancel))
            }
        },
    )
}

internal fun List<LyricLine>.toEditableLyricsText(): String {
    if (isEmpty()) return ""
    return joinToString("\n") { line ->
        val start = line.startMs
        if (start == null) {
            line.text
        } else {
            "${start.toLrcTimestamp()}${line.text}"
        }
    }
}

private fun Long.toLrcTimestamp(): String {
    val totalSeconds = this.coerceAtLeast(0L) / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val hundredths = (this.coerceAtLeast(0L) % 1_000L) / 10L
    return "[%02d:%02d.%02d]".format(minutes, seconds, hundredths)
}

/** 歌词源 id → 面向用户的名字（搜索分区标题、snackbar）；不认识的原样返回。 */
internal fun String.toLyricsProviderLabel(resources: Resources): String = when (this) {
    "qq" -> resources.getString(R.string.np_lyrics_provider_qq)
    "netease" -> resources.getString(R.string.np_lyrics_provider_netease)
    "huawei" -> resources.getString(R.string.np_lyrics_provider_huawei)
    "lrclib" -> resources.getString(R.string.np_lyrics_provider_lrclib)
    else -> this
}
