package com.gpo.yoin.ui.nowplaying

import kotlin.math.exp

// The whole Focus scene follows the pull, including after release. Only the overlay
// travels on commit. A cancelled drag returns the same scene without a cover handoff.

/**
 * The share of the close a pull previews while the finger is down: the same 20% (and the same px cap) as
 * the close-level predictive back's preview ([nowPlayingBackPreviewTravelPx]) — one preview for both.
 */
const val FocusPullPreviewShare = NowPlayingBackPreviewFraction

/**
 * How far (px) the player moves for a pull of [pullPx] with the close travelling [closeTravelPx]: 1:1
 * at first, easing toward the back preview's full travel ([FocusPullPreviewShare] of the close, at most
 * [NowPlayingBackPreviewMaxPx]) and never past it.
 */
fun focusPullTravel(pullPx: Float, closeTravelPx: Float): Float {
    if (pullPx <= 0f || closeTravelPx <= 0f) return 0f
    val cap = nowPlayingBackPreviewTravelPx(1f, closeTravelPx)
    return cap * (1f - exp(-pullPx / cap))
}
