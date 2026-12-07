package com.gpo.yoin.ui.nowplaying

import kotlin.math.exp

/*
 * YOI-65 (51: Focus's pull-down "真的是很垃圾"). The pull-down that closes Now Playing from Focus used to
 * scrub the whole close with the finger: the player followed 1:1 and the ink stage faded out over the
 * first 240 px, handing its cover to the app's square one mid-drag — both covers at once, then a hard
 * cut to the app's own focus card, and a flash back to the ink on a cancel (Rebecca, build 43). The
 * doctrine (predictive-back skill, owner rule): while the finger is down only a small preview of the
 * close follows it — here the whole Focus scene, intact, moves down by at most [FocusPullPreviewShare]
 * of the close's travel, on a rubber band that never outruns the finger; let go past the line (or with
 * a flick) and the rest of the close plays on YoinMotion springs (the ink fades on an effects spring
 * and hands its cover over, the player's exit carries on from the preview's pose); let go short and the
 * preview springs home — nothing was handed over, so nothing flashes. One controller: the same drag
 * channel and commit rule as the resting player's pull-down.
 */

/** The share of the close a pull previews while the finger is down. */
const val FocusPullPreviewShare = 0.2f

/**
 * How far (px) the player moves for a pull of [pullPx] with the close travelling [closeTravelPx]: 1:1
 * at first, easing toward [FocusPullPreviewShare] of the close's travel and never past it.
 */
fun focusPullTravel(pullPx: Float, closeTravelPx: Float): Float {
    if (pullPx <= 0f || closeTravelPx <= 0f) return 0f
    val cap = closeTravelPx * FocusPullPreviewShare
    return cap * (1f - exp(-pullPx / cap))
}
