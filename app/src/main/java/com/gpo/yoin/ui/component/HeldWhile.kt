package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** [value] while [live]; after that, the last one it had. For content on its way out, which shows what it showed. */
@Composable
internal fun <T> heldWhile(live: Boolean, value: T): T {
    val held = remember { Held(value) }
    if (live) held.value = value
    return held.value
}

private class Held<T>(var value: T)
