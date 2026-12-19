package com.gpo.yoin.ui.newname

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay

/**
 * B (YOI-146): a new playlist / Blend named on its own card, in the grid or list it will live in. The card comes
 * in with the keyboard up; Done or a tap anywhere else creates it, an empty name or back takes it away. Once
 * created the card holds the name ([pendingName]) until the real one arrives in the list ([settle]).
 */
@Stable
internal class NewNameDraftState(drafting: Boolean = false, name: String = "") {
    /** The card is up and its name is being typed. */
    var drafting by mutableStateOf(drafting)
        private set
    var name by mutableStateOf(name)

    /** Created: the card shows this name until the list has the playlist / Blend itself. */
    var pendingName by mutableStateOf<String?>(null)
        private set

    /** The card is in the list (named or waiting for the real one). */
    val shown: Boolean get() = drafting || pendingName != null

    /** Where the card is, in the window: a press outside it is a tap away. */
    internal var bounds: Rect = Rect.Zero

    /** The list around it, for [newNameTapAway]. */
    internal var host: LayoutCoordinates? = null

    fun start() {
        name = ""
        pendingName = null
        drafting = true
    }

    fun cancel() {
        drafting = false
        name = ""
    }

    /** Ends the typing: the trimmed name to create, or null (empty: the card goes away). */
    fun commit(): String? {
        if (!drafting) return null
        drafting = false
        val picked = name.trim()
        if (picked.isEmpty()) {
            name = ""
            return null
        }
        pendingName = picked
        return picked
    }

    /** The list has changed (the real card is in it): the draft goes. */
    fun settle() {
        if (pendingName == null) return
        pendingName = null
        name = ""
    }

    companion object {
        val Saver: Saver<NewNameDraftState, Any> = Saver(
            save = { listOf(it.drafting, it.name) },
            restore = { saved ->
                val (drafting, name) = saved as List<*>
                NewNameDraftState(drafting = drafting as Boolean, name = name as String)
            },
        )
    }
}

@Composable
internal fun rememberNewNameDraftState(): NewNameDraftState =
    rememberSaveable(saver = NewNameDraftState.Saver) { NewNameDraftState() }

/**
 * The list's side of B: back takes the card away while it is being named, and the card goes once [listKey]
 * changes after creating (or after a few seconds, if creating failed and the list never changed).
 */
@Composable
internal fun NewNameDraftEffects(state: NewNameDraftState, listKey: Any?) {
    val focusManager = LocalFocusManager.current
    BackHandler(enabled = state.drafting) {
        state.cancel()
        focusManager.clearFocus()
    }
    val pending = state.pendingName
    LaunchedEffect(listKey) { state.settle() }
    LaunchedEffect(pending) {
        if (pending != null) {
            delay(PendingTimeoutMs)
            state.settle()
        }
    }
}

/**
 * On the list around the card: while it is being named, a press outside the card ends the naming ([onTapAway],
 * which clears focus and so creates); the press itself is used up, so it doesn't also open what it landed on.
 */
internal fun Modifier.newNameTapAway(state: NewNameDraftState, onTapAway: () -> Unit): Modifier {
    if (!state.drafting) return this
    return this
        .onGloballyPositioned { state.host = it }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val host = state.host?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val at = host.localToWindow(down.position)
                if (!state.drafting || state.bounds.contains(at)) return@awaitEachGesture
                down.consume()
                onTapAway()
            }
        }
}

/**
 * The card's name: focused as the card comes in, created on Done or when focus leaves (a tap away clears it).
 * [onCreate] gets the trimmed name; while the card waits for the real one, the field is read-only.
 */
@Composable
internal fun NewNameDraftTitle(
    state: NewNameDraftState,
    kind: NewNameKind,
    style: TextStyle,
    onCreate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    fun commit() {
        state.commit()?.let(onCreate)
    }
    NewNameTitleField(
        value = state.pendingName ?: state.name,
        onValueChange = { state.name = it },
        placeholder = stringResource(kind.titleRes),
        style = style,
        onDone = {
            commit()
            focusManager.clearFocus()
        },
        maxLines = 1,
        enabled = state.drafting,
        modifier = modifier
            .focusRequester(focus)
            .onFocusChanged { now ->
                if (focused && !now.isFocused) commit()
                focused = now.isFocused
            },
    )
    LaunchedEffect(state.drafting) {
        if (state.drafting) runCatching { focus.requestFocus() }
    }
}

/** Marks the card's bounds for [newNameTapAway]. */
internal fun Modifier.newNameDraftBounds(state: NewNameDraftState): Modifier =
    onGloballyPositioned { state.bounds = it.boundsInWindow() }

private const val PendingTimeoutMs = 6_000L
