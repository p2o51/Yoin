package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Whether the Queue sheet is up over the player, and the way to put it up or down. */
data class NowPlayingQueueSheetHost(val open: Boolean, val setOpen: (Boolean) -> Unit)

/**
 * The player's Queue sheet as [NowPlayingViewModel.queueSheetOpen] holds it, so the shell's Ctrl+Alt+U
 * opens and closes the same sheet the Queue button does. Null (a preview, a tip's demo player): the
 * player keeps it itself.
 */
val LocalNowPlayingQueueSheet = compositionLocalOf<NowPlayingQueueSheetHost?> { null }

@Composable
internal fun rememberNowPlayingQueueSheet(): NowPlayingQueueSheetHost {
    val provided = LocalNowPlayingQueueSheet.current
    var open by remember { mutableStateOf(false) }
    return provided ?: NowPlayingQueueSheetHost(open) { open = it }
}
