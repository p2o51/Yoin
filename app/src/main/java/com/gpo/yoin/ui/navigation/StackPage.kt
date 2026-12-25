@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import com.gpo.yoin.ui.component.leaving

/**
 * A page of the shell's own stack. It takes taps only while it is on top: during a slide the page beneath, and one
 * that was closed, are still in view.
 *
 * [stack] is read here and not handed down as a value: a page off the stack keeps the content it last had, with
 * whatever that content had captured, so it would never hear that it is gone.
 */
@Composable
internal fun StackPage(stack: List<NavKey>, route: NavKey, content: @Composable (isTop: Boolean) -> Unit) {
    val isTop = stack.endsWith(route)
    Box(Modifier.fillMaxSize().leaving(!isTop)) { content(isTop) }
}

/** Opens [route] over the shell, unless a page is there already: the second of two quick taps opens nothing. */
internal fun MutableList<NavKey>.pushOverShell(route: NavKey) {
    if (endsWith(YoinRoute.Shell)) add(route)
}
