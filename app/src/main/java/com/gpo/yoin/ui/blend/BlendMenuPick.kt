package com.gpo.yoin.ui.blend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * What was picked in a row's own menu, when it takes the row away: done once the menu has faded. Done with the tap,
 * the row would take its menu with it in one frame.
 */
@Stable
internal class BlendMenuPick {
    private var picked by mutableStateOf<(() -> Unit)?>(null)
    private var taken = false

    /** The first pick counts: a menu on its way out still takes taps. */
    fun pick(action: () -> Unit) {
        if (taken) return
        taken = true
        picked = action
    }

    private fun run() {
        val action = picked
        picked = null
        action?.invoke()
    }

    /**
     * Inside the menu: once nothing of it is seen any more, or when the page goes before that. Its content stays for
     * a while after its fade, until its scale has come to rest: waiting that out, the list stood still.
     */
    @Composable
    fun RunsWhenMenuIsGone() {
        LaunchedEffect(picked) {
            if (picked == null) return@LaunchedEffect
            delay(MenuFadeMs)
            run()
        }
        DisposableEffect(this) {
            onDispose {
                run()
                taken = false
            }
        }
    }
}

/** A menu's fade, seen from the tap. */
private const val MenuFadeMs = 90L

@Composable
internal fun rememberBlendMenuPick(): BlendMenuPick = remember { BlendMenuPick() }
