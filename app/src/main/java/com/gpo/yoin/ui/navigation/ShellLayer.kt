package com.gpo.yoin.ui.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.gpo.yoin.ui.navigation.zoom.ZoomBackLog
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/**
 * The shell, composed once for the session, under the in-window pages ([pages]: the NavDisplay,
 * whose root entry only holds the shell's place). Going back to it — a button, or the predictive
 * gesture that previews it under a shrinking page — reveals it exactly as it was left: its scroll,
 * its decoded covers, its seams and cards at rest, nothing composing or entering again (device QA
 * 2026-12-05). While a page is on top ([covered]) the shell takes no touch and no accessibility
 * focus, and once that page has settled ([pageSettled]) it skips drawing altogether.
 */
@Composable
internal fun ShellUnderPages(
    covered: Boolean,
    pageSettled: () -> Boolean,
    shell: @Composable () -> Unit,
    pages: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        val drawing = remember { booleanArrayOf(true) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
                .drawWithContent {
                    val draw = !(covered && pageSettled())
                    if (draw != drawing[0]) {
                        drawing[0] = draw
                        ZoomBackLog.d { "shell drawing=$draw (covered=$covered)" }
                    }
                    if (draw) drawContent()
                },
        ) {
            shell()
        }
        // Under a page, an empty spot of the page is not Home's: nothing reaches the shell.
        if (covered) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    },
            )
        }
        pages()
    }
}

/**
 * Whether this page, on top, has finished arriving (its NavDisplay transition at rest): then it
 * covers the shell, which skips drawing beneath it. Reported in the apply phase, so the frame a
 * transition starts (a push, a back gesture) already draws the shell again.
 */
@Composable
internal fun ReportPageSettled(isTop: Boolean, onSettled: (Boolean) -> Unit) {
    val transition = LocalNavAnimatedContentScope.current.transition
    // Both states are snapshot state, so this recomposes the moment the transition lands
    // (current catches up with target). Transition.isRunning is not: reading it here left a
    // finished page reported unsettled until something else recomposed it (device QA 2026-12-05).
    val settled = isTop &&
        transition.currentState == EnterExitState.Visible &&
        transition.targetState == EnterExitState.Visible
    val report by rememberUpdatedState(onSettled)
    SideEffect { if (isTop) report(settled) }
}
