package com.gpo.yoin.desktop.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.queue_clear
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

/**
 * Keeps [YoinApp.typing] true while this text field has focus. A field that leaves the window focused lets go of it too,
 * and one that had already lost focus leaves it to the field that took it.
 */
fun Modifier.reportsTyping(app: YoinApp): Modifier = this then ReportsTyping(app)

private data class ReportsTyping(val app: YoinApp) : ModifierNodeElement<ReportsTypingNode>() {
    override fun create() = ReportsTypingNode(app)

    override fun update(node: ReportsTypingNode) {
        node.app = app
    }
}

private class ReportsTypingNode(var app: YoinApp) : Modifier.Node(), FocusEventModifierNode {
    private var focused = false

    override fun onFocusEvent(focusState: FocusState) = report(focusState.isFocused)

    override fun onDetach() = report(false)

    private fun report(now: Boolean) {
        if (now == focused) return
        focused = now
        app.typing = now
    }
}

/**
 * Esc in a search field: empties it, goes back to the page before the search and lets go of the field. One press is one
 * step back: the key's release is taken without doing anything.
 */
fun Modifier.escLeavesSearch(app: YoinApp, focusManager: FocusManager): Modifier = onPreviewKeyEvent { e ->
    if (e.key != Key.Escape) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown) {
        app.searchQuery = ""
        if (app.nav.current is Route.Search) app.nav.back()
        focusManager.clearFocus()
    }
    true
}

/** A search field lets go once the Search page is left, so Space plays and pauses again. [focused]: this field has the focus now. */
@Composable
fun ReleaseSearchField(app: YoinApp, focused: () -> Boolean) {
    val focusManager = LocalFocusManager.current
    val hasFocus by rememberUpdatedState(focused)
    val searching = app.nav.current is Route.Search && !app.libraryFullScreen
    LaunchedEffect(searching) { if (!searching && hasFocus()) focusManager.clearFocus() }
}

/** A search field's ✕, there while it holds [query]: empties it and leaves the keyboard in [field]. */
@Composable
fun SearchClearKey(query: String, field: FocusRequester, size: Dp = 32.dp, onClear: () -> Unit) {
    if (query.isEmpty()) return
    RoundKey(YoinSymbols.Close, stringResource(Res.string.queue_clear), { onClear(); field.requestFocus() }, size = size, iconSize = 16.dp)
}

/** On what a search found: a press there (open, play, the menu) takes the keyboard from the search field. */
fun Modifier.pressEndsTyping(app: YoinApp, focusManager: FocusManager): Modifier = pointerInput(app, focusManager) {
    awaitPointerEventScope {
        while (true) {
            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press && app.typing) focusManager.clearFocus()
        }
    }
}
