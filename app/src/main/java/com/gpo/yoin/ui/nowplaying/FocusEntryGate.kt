package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.EnterExitState

/*
 * YOI-65 (51): a tap on the cover while Now Playing is still rising entered Focus over a cover that was
 * still flying in from the pill. The flying cover is a shared element drawn in the transition's overlay,
 * where the layout's "Focus owns the cover" fade can't reach it, so the app's cover stayed on top of the
 * ink until the rise ended. Focus is never entered mid-rise: the tap is held and Focus starts the frame
 * the player has settled (no lost tap, no cover left behind). A tap while the player is leaving is dropped.
 */

/** What a request for Focus does while the player's own enter / exit transition is where it is. */
internal enum class FocusEntryDecision { Now, AfterRise, Drop }

internal fun focusEntryDecision(current: EnterExitState, target: EnterExitState): FocusEntryDecision = when {
    target != EnterExitState.Visible -> FocusEntryDecision.Drop
    current != EnterExitState.Visible -> FocusEntryDecision.AfterRise
    else -> FocusEntryDecision.Now
}
