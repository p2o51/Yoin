package com.gpo.yoin.ui.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.CenteredBarBottomMargin
import com.gpo.yoin.ui.experience.CenteredBarHeight
import com.gpo.yoin.ui.experience.FloatingBarHeight
import com.gpo.yoin.ui.experience.PortraitBarVerticalMargin
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.experience.windowChromeInfo

/*
 * No fixed, edge-attached action bars (owner 2026-12-07, YOI-54). A sheet's or a page's own
 * actions float in the floating bar's pill — FloatingBottomBar itself: its margins, surface,
 * tonal lift and insets — and the content scrolls on under it, breaking into the bar's halftone
 * field there, as Home's feed does under the Button Group. No Cancel next to the primary action:
 * back, swipe-down and the scrim already leave without acting. A secondary action rides in the
 * same pill (or the sheet's header); an escape from something irreversible stays explicit.
 */

/**
 * [content] fills the box and scrolls under [actions], which float in the bar's pill at the
 * bottom, above the navigation bar and the keyboard. [content] receives the bottom padding its
 * scroll content must end with, so the last row can scroll clear of the pill.
 *
 * The pill reports itself as this box's bar for the seams' bottom field ([SeamBarField]): mark
 * the scroll container with [floatingActionsField] (or [sheetScrollEdge]'s field overloads) and
 * its graphics (`seamDissolve()`) with the usual modifiers. The box has a field of its own — a
 * sheet is a window of its own, and must not take over the page's bar beneath it.
 *
 * The pill takes the window's bar form: the portrait bar, or the centred bar capped at 600dp on
 * Medium and Expanded windows. [actions] receives the row's button height (48dp, or 44dp centred).
 */
@Composable
internal fun FloatingActionsBox(
    actions: @Composable RowScope.(buttonHeight: Dp) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(bottomPadding: Dp) -> Unit,
) {
    val reserve = floatingActionsReserve(floatingActionsCentered()) +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    ProvideSeamBarField {
        Box(modifier = modifier) {
            content(reserve)
            FloatingActionsBar(modifier = Modifier.align(Alignment.BottomCenter), actions = actions)
        }
    }
}

/**
 * The pill alone, for a layout that places it itself (a Scaffold's `bottomBar`, whose content
 * then scrolls on under it). Wrap the pill and the scroll container in one [ProvideSeamBarField].
 */
@Composable
internal fun FloatingActionsBar(
    actions: @Composable RowScope.(buttonHeight: Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val centered = floatingActionsCentered()
    FloatingBottomBar(
        // Above the keyboard where a field is open; navigationBarsPadding (inside) then only adds
        // what the keyboard didn't already cover.
        modifier = modifier.imePadding(),
        centered = centered,
    ) { _, _ ->
        actions(floatingBarButtonHeight(centered))
    }
}

/** The window's bar form: centred and capped on Medium and Expanded windows, else the portrait bar. */
@Composable
private fun floatingActionsCentered(): Boolean = windowChromeInfo.chromeForm == ShellChromeForm.CenteredBar

/** The pill's footprint above the navigation bar, plus the gap content keeps from it at its end. */
internal fun floatingActionsReserve(centered: Boolean): Dp =
    if (centered) {
        CenteredBarHeight + PortraitBarVerticalMargin + CenteredBarBottomMargin + FloatingActionsContentGap
    } else {
        FloatingBarHeight + PortraitBarVerticalMargin * 2 + FloatingActionsContentGap
    }

private val FloatingActionsContentGap = 8.dp

/**
 * A scroll container under [FloatingActionsBox]'s pill on a page: graphics marked `seamDissolve()`
 * break into the halftone field around the pill; [background] is the colour behind the content.
 */
internal fun Modifier.floatingActionsField(
    state: ScrollState,
    background: Color,
    top: SeamTop = SeamTop.Chrome,
): Modifier = seamDissolveViewport(
    top = top,
    background = SeamBackground(listOf(background)),
    remainingPx = { state.seamRemainingPx() },
) { state.value.toFloat() }

/** [floatingActionsField] for a LazyColumn. */
internal fun Modifier.floatingActionsField(
    state: LazyListState,
    background: Color,
    top: SeamTop = SeamTop.Chrome,
): Modifier = seamDissolveViewport(
    top = top,
    background = SeamBackground(listOf(background)),
    remainingPx = { state.seamRemainingPx() },
) { state.seamScrolledPx() }
