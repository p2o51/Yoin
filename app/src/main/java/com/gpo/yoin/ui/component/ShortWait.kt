package com.gpo.yoin.ui.component

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * What to show of [target]: a wait ([waiting]: a spinner in place of what is there) only once it has lasted
 * [afterMs], and what stood there before it until then. A quick answer is then one change, from what was there to
 * the answer. Something that opens on a wait shows it at once: there is nothing to keep.
 *
 * What is kept is not what was asked for any more: where a tap on it would be wrong, it wears [leaving].
 */
@Composable
internal fun <T> withoutShortWaits(target: T, waiting: Boolean, afterMs: Long = SHORT_WAIT_MS): T {
    var long by remember(waiting) { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) {
            delay(afterMs)
            long = true
        }
    }
    val last = remember { LastShown(target, waiting) }
    if (!waiting || long || last.waiting) {
        last.value = target
        last.waiting = waiting
    }
    return last.value
}

/** Written while composing, by the one composable that reads it. */
private class LastShown<T>(var value: T, var waiting: Boolean)

/** An answer from the device is there by then; a wait that goes on is still told soon enough. */
internal const val SHORT_WAIT_MS = 140L

/**
 * The scroll of a list whose rows are [answer], or come from it: another answer in its place starts at the top, where its
 * best matches are. With [withoutShortWaits] the list itself stays, and would keep the old rows' place.
 */
@Composable
internal fun rememberListStateFor(vararg answer: Any?): LazyListState =
    rememberSaveable(inputs = answer, saver = LazyListState.Saver) { LazyListState() }
