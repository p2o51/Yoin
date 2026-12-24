package com.gpo.yoin.ui.blend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember

/**
 * What was picked in a row's own menu, when it takes the row away: done once the menu has faded. Done with the tap,
 * the row would take its menu with it in one frame.
 */
@Stable
internal class BlendMenuPick {
    private var picked: (() -> Unit)? = null

    /** The first pick counts: a menu on its way out still takes taps. */
    fun pick(action: () -> Unit) {
        if (picked == null) picked = action
    }

    /** Inside the menu: its content leaves when the fade is over, or when the page goes before that. */
    @Composable
    fun RunsWhenMenuIsGone() {
        DisposableEffect(this) {
            onDispose {
                val action = picked
                picked = null
                action?.invoke()
            }
        }
    }
}

@Composable
internal fun rememberBlendMenuPick(): BlendMenuPick = remember { BlendMenuPick() }
