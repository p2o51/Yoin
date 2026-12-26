@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.flow.dropWhile

/**
 * The search field of a picker or a sheet: Library's collapsed pill (its shape, and its step up from the page under
 * it), so none of them drifts from it. The end is [SearchFieldEnd] once there is text; the keyboard's search key puts
 * the keyboard away, then calls [onSearch] with the text (nothing more to do where the search runs as you type).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YoinSearchField(
    field: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    searching: Boolean = false,
    onSearch: (String) -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    SearchPill(modifier) {
        SearchBarDefaults.InputField(
            state = field,
            onSearch = {
                keyboard?.hide()
                onSearch(it)
            },
            expanded = false,
            onExpandedChange = {},
            modifier = fieldModifier.fillMaxWidth(),
            placeholder = { SearchPlaceholder(placeholder) },
            leadingIcon = { Icon(YoinSymbols.Search, contentDescription = null) },
            trailingIcon = {
                if (field.text.isNotEmpty()) {
                    SearchFieldEnd(searching = searching, onClear = { field.setTextAndPlaceCursorAtEnd("") })
                }
            },
        )
    }
}

/**
 * [YoinSearchField] as the input field of an M3 full-screen search ([searchBarState]): the same pill, with [leadingIcon]
 * for the way back. The search bar sizes its input to the control it opened from, which can be lower than a field: the
 * pill takes that height, and the field in it keeps its own, so its text is never cut.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YoinSearchField(
    field: TextFieldState,
    searchBarState: SearchBarState,
    placeholder: String,
    leadingIcon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    searching: Boolean = false,
    onSearch: (String) -> Unit = {},
) {
    // The search's own window has a keyboard of its own.
    val keyboard = LocalSoftwareKeyboardController.current
    SearchPill(modifier) {
        SearchBarDefaults.InputField(
            textFieldState = field,
            searchBarState = searchBarState,
            onSearch = {
                keyboard?.hide()
                onSearch(it)
            },
            modifier = Modifier.requiredHeight(SearchBarDefaults.InputFieldHeight),
            placeholder = { SearchPlaceholder(placeholder) },
            leadingIcon = leadingIcon,
            trailingIcon = {
                if (field.text.isNotEmpty()) {
                    SearchFieldEnd(searching = searching, onClear = { field.setTextAndPlaceCursorAtEnd("") })
                }
            },
        )
    }
}

/** What every [YoinSearchField] is drawn on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchPill(modifier: Modifier, field: @Composable () -> Unit) {
    Surface(
        shape = SearchBarDefaults.inputFieldShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier,
        content = field,
    )
}

/** [YoinSearchField] for a [query] a model holds ([BindSearchFieldToQuery]). */
@Composable
internal fun YoinSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    searching: Boolean = false,
    onSearch: (String) -> Unit = {},
) {
    val field = rememberTextFieldState(query)
    BindSearchFieldToQuery(field, query, onQueryChange)
    YoinSearchField(field, placeholder, modifier, searching = searching, onSearch = onSearch)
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

/**
 * Binds the search field to the model's [query], the FIELD being the source of
 * truth for what is typed: every edit goes up through [onQueryChange], and
 * [query] is written back only when it changed from outside (opening the
 * search seeds it, a song change resets it). The model's query trails the
 * field by a few frames — writing that echo back while typing fast dropped
 * the letters typed since ("Viva La Vida Coldplay" → "Viv L Vi Codpl").
 * The text the field starts with is the model's own, so it isn't sent back.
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
            .dropWhile { it == query }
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
