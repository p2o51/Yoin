package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.delay

/**
 * Focus with or without lyrics (YOI-47): 1 lays Focus out around its lyrics, 0 is the layout without them
 * (the cover and the title, no empty lyric column). Lines decide at once. Loading holds the last layout
 * for [FocusLyricsLoadingHoldMs] (a quick fetch moves nothing), then counts as none. A song with no lyrics,
 * or none yet, is 0.
 */
internal fun focusLyricsLaidTarget(hasLines: Boolean, loading: Boolean, loadingHeld: Boolean, last: Float): Float = when {
    hasLines -> 1f
    !loading -> 0f
    loadingHeld -> 0f
    else -> last
}

/**
 * The composition's share of the lyric layout, 0..1, eased: when lyrics turn up late (or turn out to be
 * none) the layout shifts between the two, never pops. The stage reads the same value
 * ([com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost.lyricsLaid]).
 */
@Composable
internal fun rememberFocusLyricsLaid(songId: String?, hasLines: Boolean, loading: Boolean): Float {
    var target by remember { mutableFloatStateOf(if (hasLines || loading) 1f else 0f) }
    LaunchedEffect(songId, hasLines, loading) {
        target = focusLyricsLaidTarget(hasLines, loading, loadingHeld = false, last = target)
        if (!hasLines && loading) {
            delay(FocusLyricsLoadingHoldMs)
            target = focusLyricsLaidTarget(hasLines, loading, loadingHeld = true, last = target)
        }
    }
    val laid by animateFloatAsState(
        targetValue = target,
        animationSpec = YoinMotion.stageSettleSpring(),
        label = "focusLyricsLaid",
    )
    return laid.coerceIn(0f, 1f)
}

/** How long a fetch may take before Focus lays out the centred composition instead. */
internal const val FocusLyricsLoadingHoldMs = 1_200L

/** Keep the artwork clear of the status bar while leaving more room for timed lines. */
internal const val FocusPortraitInsetFraction = 0.08f
internal const val FocusTimedPortraitInsetFraction = 0.05f

internal fun focusPortraitInset(linePresence: Float): Float =
    androidx.compose.ui.util.lerp(FocusPortraitInsetFraction, FocusTimedPortraitInsetFraction, linePresence)

/** A preview should never wake the transport. After commit it returns with the cover. */
internal fun focusIdleAmount(idle: Float, pose: Float): Float =
    minOf(idle, pose).coerceIn(0f, 1f)

/**
 * How much of the keys shows with the transport this far [away]: they come in once the lyrics have begun to make room,
 * and are gone before those take it back, so a line and a key are never drawn over each other.
 */
internal fun focusKeysAlpha(away: Float): Float = ((1f - away - FocusKeysAfter) / (1f - FocusKeysAfter)).coerceIn(0f, 1f)

private const val FocusKeysAfter = 0.3f

private fun lerpD(a: Dp, b: Dp, t: Float): Dp = a + (b - a) * t

/** The column's pose part way between [a] (no lyrics) and [b] (lyrics). */
internal fun lerpStageColumnPose(a: StageColumnPose, b: StageColumnPose, t: Float): StageColumnPose = StageColumnPose(
    topBar = lerpD(a.topBar, b.topBar, t),
    cover = lerpD(a.cover, b.cover, t),
    coverGap = lerpD(a.coverGap, b.coverGap, t),
    tabs = lerpD(a.tabs, b.tabs, t),
    tabGap = lerpD(a.tabGap, b.tabGap, t),
    lyricSlot = lerpD(a.lyricSlot, b.lyricSlot, t),
    lyricFrame = if (t < 0.5f) a.lyricFrame else b.lyricFrame,
    controls = lerpD(a.controls, b.controls, t),
    hero = lerpD(a.hero, b.hero, t),
    accessory = lerpD(a.accessory, b.accessory, t),
    lower = a.lower + (b.lower - a.lower) * t,
    upper = a.upper + (b.upper - a.upper) * t,
)

/**
 * The single column's budget for lyrics laid [t] (0 none, 1 lyrics): the focus pose and its width blend;
 * the rest pose is the same either way. The short-window fold ([StageColumnBudget.compactFocus]) is the
 * lyric layout's: callers scale its progress by [t].
 */
internal fun blendStageColumnBudget(none: StageColumnBudget, with: StageColumnBudget, t: Float): StageColumnBudget {
    if (t >= 1f) return with
    if (t <= 0f) return none
    val focus = when {
        none.focus != null && with.focus != null -> lerpStageColumnPose(none.focus, with.focus, t)
        t < 0.5f -> none.focus
        else -> with.focus
    }
    return with.copy(
        focus = focus,
        focusStageWidth = lerpD(none.focusStageWidth, with.focusStageWidth, t),
        focusLyricInset = with.focusLyricInset * t,
    )
}
