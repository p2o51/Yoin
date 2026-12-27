package com.gpo.yoin.ui.nowplaying

import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberContainedSearchBarState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.BindSearchFieldToQuery
import com.gpo.yoin.ui.component.ProvideFullScreenSearchBarIcons
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.component.YoinSearchField
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.library.SearchFailureLine
import com.gpo.yoin.ui.settings.SettingsGroupLabel
import com.gpo.yoin.ui.settings.animateShapeAsState
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.settings.settingsSurfaces
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Lyrics search, on the M3 Expressive Search API. Driven by [LyricsSearchState];
 * [state] `isOpen` programmatically expands the full-screen search surface (this
 * has no persistent collapsed bar — it's opened by the lyrics "search" action),
 * and collapsing it (back gesture / the leading arrow) reports [onDismiss]. The
 * field ([YoinSearchField]) is driven by a `TextFieldState`, bridged to the
 * provider search via [onQueryChange]/[onSearch].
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
    searchBarState: SearchBarState = rememberContainedSearchBarState(),
    onRestoreOriginal: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val textFieldState = rememberTextFieldState(state.query)

    // Field text → the live provider search, and outside resets of the query → field.
    BindSearchFieldToQuery(textFieldState, state.query, onQueryChange)
    // The lyrics "search" action toggles isOpen → expand/collapse the surface.
    // A sheet that starts open was open before the tablet turned (portrait and landscape each lay out their own,
    // YOI-178): it is simply there again, without opening a second time.
    val startsOpen = remember { state.isOpen }
    LaunchedEffect(state.isOpen) {
        when {
            !state.isOpen -> searchBarState.animateToCollapsed()
            else -> {
                if (startsOpen && searchBarState.currentValue == SearchBarValue.Collapsed) searchBarState.snapTo(1f)
                // Also after the snap, which leaves M3's results invisible: they have a fade of their own.
                searchBarState.animateToExpanded()
            }
        }
    }
    // Collapsing (back / leading arrow) reports the dismissal upward. Only after it has been open: a sheet laid out
    // anew is collapsed for a moment while the search is already on, and that is not a dismissal.
    val isOpen by rememberUpdatedState(state.isOpen)
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(searchBarState) {
        var expanded = false
        snapshotFlow { searchBarState.currentValue }.collect { value ->
            if (value == SearchBarValue.Expanded) {
                expanded = true
            } else if (expanded) {
                expanded = false
                if (isOpen) dismiss()
            }
        }
    }

    val inputField: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.Center) {
            YoinSearchField(
                field = textFieldState,
                searchBarState = searchBarState,
                placeholder = stringResource(R.string.np_lyrics_search_placeholder),
                leadingIcon = {
                    IconButton(onClick = { scope.launch { searchBarState.animateToCollapsed() } }, modifier = Modifier.handPointer()) {
                        Icon(
                            imageVector = YoinSymbols.Back,
                            contentDescription = stringResource(R.string.np_cd_close_lyrics_search),
                        )
                    }
                },
                searching = state.loading,
                onSearch = onSearch,
                modifier = Modifier
                    .inRowsMargin(searchBarState)
                    .widthIn(max = YoinPageWidths.Prose)
                    .fillMaxSize(),
            )
        }
    }

    // The page and the groups on it are Settings' own surfaces.
    val colors = SearchBarDefaults.colors(containerColor = settingsSurfaces().page)
    ProvideFullScreenSearchBarIcons(colors) {
        ExpandedFullScreenContainedSearchBar(
            state = searchBarState,
            inputField = inputField,
            colors = colors,
            // As Library's: clear of the status bar, the cutouts and the keyboard, but not of the bottom. The list
            // runs under the gesture bar and ends above it with padding of its own.
            windowInsets = {
                WindowInsets.safeDrawing
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    .union(WindowInsets.ime)
            },
            modifier = modifier,
        ) {
            val navBottom = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
            val resultsState = rememberLazyListState()
            SearchFailureLine(
                error = state.errorMessage,
                onRetry = { onSearch(textFieldState.text.toString()) }.takeIf { state.searchFailed },
                // In line with the groups' labels.
                modifier = Modifier.yoinPageContentWidth(YoinPageWidths.Prose + RowsMargin * 2).padding(start = 8.dp),
            )
            var touched by remember { mutableStateOf(false) }
            val (providers, resultsQuery) = heldWhile(touched, state.providers to state.resultsQuery)
            // Every source is short again once another search's results are in.
            val expanded = remember(resultsQuery) { mutableStateSetOf<String>() }
            LazyColumn(
                state = resultsState,
                modifier = Modifier
                    .onTouchChange { touched = it }
                    .weight(1f)
                    .yoinPageContentWidth(YoinPageWidths.Prose + RowsMargin * 2)
                    // Results sink under the tide line below the search field, as under any fixed chrome.
                    .sheetScrollEdge(resultsState),
                contentPadding = PaddingValues(
                    start = RowsMargin,
                    top = 8.dp,
                    end = RowsMargin,
                    bottom = 24.dp + navBottom,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                if (state.canRestoreOriginal) {
                    item(key = LyricsSearchState.RESTORE_ORIGINAL_KEY) {
                        LyricsRestoreRow(
                            restoring = state.restoringOriginal,
                            enabled = state.applyingCandidateKey == null,
                            onClick = onRestoreOriginal,
                        )
                    }
                }

                when {
                    providers.isEmpty() && state.loading -> {
                        item(key = "loading") {
                            LyricsSearchingRow(stringResource(R.string.np_lyrics_searching_providers))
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
                    else -> providers.forEach { provider ->
                        lyricsProviderGroup(
                            provider = provider,
                            inUse = provider.providerName == state.providerInUse,
                            searching = state.loading,
                            applyingKey = state.applyingCandidateKey,
                            open = provider.providerName in expanded,
                            onOpen = { expanded += provider.providerName },
                            onSelect = onSelect,
                        )
                    }
                }
            }
        }
    }
}

/** Rows shown per source before its "More". */
private const val ROWS_PER_PROVIDER = 3

/** The rows' distance to the window's edges, and the field's. */
private val RowsMargin = 16.dp

/** What M3 leaves beside a full-screen search's field. */
private val SearchBarOwnMargin = 8.dp

/** Brings the open field in line with the rows; closed, it is as wide as the key it came from. */
@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.inRowsMargin(searchBarState: SearchBarState): Modifier = layout { measurable, constraints ->
    val inset = ((RowsMargin - SearchBarOwnMargin).toPx() * searchBarState.progress).roundToInt()
    val placeable = measurable.measure(constraints.offset(horizontal = -inset * 2))
    layout(placeable.width + inset * 2, placeable.height) { placeable.place(inset, 0) }
}

/** One source: its name, and what it found as one Settings group, the first few rows until it is [open]. */
private fun LazyListScope.lyricsProviderGroup(
    provider: LyricsSearchProviderUi,
    inUse: Boolean,
    searching: Boolean,
    applyingKey: String?,
    open: Boolean,
    onOpen: () -> Unit,
    onSelect: (LyricsSearchResultUi) -> Unit,
) {
    val name = provider.providerName
    item(key = "header:$name") {
        LyricsProviderHeader(providerName = name, inUse = inUse, modifier = Modifier.animateLyricsRow(this))
    }
    when {
        provider.errorMessage != null -> item(key = "error:$name") {
            LyricsProviderStatusRow(provider.errorMessage.asString(), Modifier.animateLyricsRow(this))
        }
        searching && provider.results.isEmpty() -> item(key = "loading:$name") {
            LyricsSearchingRow(stringResource(R.string.np_lyrics_searching), Modifier.animateLyricsRow(this))
        }
        provider.results.isEmpty() -> item(key = "empty:$name") {
            LyricsProviderStatusRow(stringResource(R.string.np_lyrics_no_results), Modifier.animateLyricsRow(this))
        }
        else -> {
            val short = provider.results.size > ROWS_PER_PROVIDER && !open
            val shown = if (short) provider.results.take(ROWS_PER_PROVIDER) else provider.results
            val cells = shown.size + if (short) 1 else 0
            itemsIndexed(items = shown, key = { _, result -> result.stableKey }) { index, result ->
                LyricsSearchResultRow(
                    title = result.title,
                    artist = result.artist,
                    shape = animateShapeAsState(settingsSegmentShape(index, cells)),
                    applying = applyingKey == result.stableKey,
                    enabled = applyingKey == null,
                    onClick = { onSelect(result) },
                    modifier = Modifier.animateLyricsRow(this),
                )
            }
            if (short) {
                item(key = "more:$name") {
                    LyricsMoreRow(
                        shape = settingsSegmentShape(cells - 1, cells),
                        onClick = onOpen,
                        modifier = Modifier.animateLyricsRow(this),
                    )
                }
            }
        }
    }
}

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

@Composable
private fun LyricsProviderHeader(
    providerName: String,
    inUse: Boolean,
    modifier: Modifier = Modifier,
) {
    val inUseText = stringResource(R.string.np_cd_lyrics_source_in_use)
    SettingsGroupLabel(
        title = providerName.toLyricsProviderLabel(LocalContext.current.resources),
        modifier = modifier
            .semantics(mergeDescendants = true) { if (inUse) stateDescription = inUseText }
            .padding(top = 20.dp, bottom = 6.dp),
        // The mark the devices sheet has for the active one.
        mark = if (inUse) {
            {
                Icon(
                    imageVector = YoinSymbols.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp).size(18.dp),
                )
            }
        } else {
            null
        },
    )
}

/** A cell of a source's group, on the surface of a Settings row. */
@Composable
private fun LyricsCell(
    shape: Shape,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    minHeight: Dp = 64.dp,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(12.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val clicks = if (onClick == null) {
        Modifier
    } else {
        Modifier.handPointer(enabled = enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(settingsSurfaces().row)
            .then(clicks)
            .heightIn(min = minHeight)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = horizontalArrangement,
        content = content,
    )
}

/** Opens the rest of a source's rows in place. */
@Composable
private fun LyricsMoreRow(shape: Shape, onClick: () -> Unit, modifier: Modifier = Modifier) {
    LyricsCell(
        shape = shape,
        onClick = onClick,
        minHeight = 48.dp,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.np_lyrics_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Icon(
            imageVector = YoinSymbols.ChevronDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** The way back from the user's own pick to the lyrics the song gets by itself. */
@Composable
private fun LyricsRestoreRow(restoring: Boolean, enabled: Boolean, onClick: () -> Unit) {
    LyricsCell(
        shape = YoinShapeTokens.Full,
        onClick = onClick,
        enabled = enabled,
        minHeight = 48.dp,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (restoring) {
                YoinLoadingIndicator(size = 20.dp, contained = false)
            } else {
                Icon(
                    imageVector = YoinSymbols.Undo,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.np_lyrics_restore_original),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** A source that found nothing, or did not answer. */
@Composable
private fun LyricsProviderStatusRow(text: String, modifier: Modifier = Modifier) {
    LyricsCell(shape = settingsSegmentShape(0, 1), modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A source still looking; [description] is for screen readers. */
@Composable
private fun LyricsSearchingRow(description: String, modifier: Modifier = Modifier) {
    LyricsCell(
        shape = settingsSegmentShape(0, 1),
        horizontalArrangement = Arrangement.Center,
        modifier = modifier.semantics { contentDescription = description },
    ) {
        YoinLoadingIndicator(size = 24.dp, contained = false)
    }
}

@Composable
private fun LyricsSearchResultRow(
    title: String,
    artist: String,
    shape: Shape,
    applying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LyricsCell(shape = shape, onClick = onClick, enabled = enabled, modifier = modifier) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedVisibility(
            visible = applying,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            YoinLoadingIndicator(size = 32.dp, contained = false)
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
