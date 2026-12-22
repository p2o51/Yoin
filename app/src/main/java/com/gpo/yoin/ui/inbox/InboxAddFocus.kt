package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties

/**
 * Focus around the Inbox's "+" sheet (YOI-146), for a hardware keyboard. A key pressed in the sheet's field takes
 * the phone out of touch mode, and Android then hands the screen under the sheet's focus to its first focusable:
 * Library's search field, which opens search on focus. While the sheet is up that field takes none
 * ([unfocusableWhile]); once it has gone, focus goes back to the "+" that opened it ([rememberFocusOnReturn]).
 */
internal fun Modifier.unfocusableWhile(held: Boolean): Modifier = focusProperties { if (held) canFocus = false }

/**
 * A requester for what opened a sheet, given focus each time it is [shown] again after it was hidden. In touch mode
 * a button takes no focus, so this does nothing there.
 */
@Composable
internal fun rememberFocusOnReturn(shown: Boolean): FocusRequester {
    val requester = remember { FocusRequester() }
    var hidden by remember { mutableStateOf(false) }
    LaunchedEffect(shown) {
        if (!shown) {
            hidden = true
        } else if (hidden) {
            hidden = false
            // Not attached (the pane went with the sheet): nothing to give focus to.
            runCatching { requester.requestFocus() }
        }
    }
    return requester
}
