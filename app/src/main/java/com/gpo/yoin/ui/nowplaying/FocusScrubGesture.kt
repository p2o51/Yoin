package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.YoinHaptics
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.FocusScrub
import com.gpo.yoin.ui.nowplaying.focusink.FocusScrubParams
import com.gpo.yoin.ui.nowplaying.focusink.focusScrubOnCancel

/*
 * YOI-70 (51): press and hold the lyrics, then drag — the lyrics follow the finger as a preview; let go and the song
 * jumps to the line the preview shows; let go on the oval × that came up above the finger and nothing changes. The
 * hold waits out the long-press timeout without moving (a drag before it is the pull-down's, a swipe's); from then
 * on the gesture is the scrub's (its moves are consumed on the way in, so the pull-down never sees them).
 */
internal fun Modifier.focusInkScrub(
    host: FocusInkHost,
    haptics: YoinHaptics,
    onSeek: (Long) -> Unit,
    coverRoot: () -> Rect?,
): Modifier = pointerInput(host) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // (the stage's lyrics, fully in; not the ink pool's state: a device on the lighter route has no pool)
        if (host.stageProgress < 0.999f || host.lyricsOwned < 0.99f) return@awaitEachGesture
        val p = down.position
        if (host.onControls(p.x, p.y, 16.dp.toPx()) || coverRoot()?.contains(p) == true || !host.onLyrics(p.x, p.y)) {
            return@awaitEachGesture
        }
        // the hold: still for the long-press timeout (a move past the slop, or a lift, is something else)
        val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed || (ch.position - p).getDistance() > viewConfiguration.touchSlop) break
            }
            true
        }
        if (endedEarly != null) return@awaitEachGesture
        val scrub = FocusScrub(p.x, p.y)
        host.scrub = scrub
        haptics.performLongPress()
        val dp = density
        var released = false
        try {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                ch.consume()
                scrub.dyPx = ch.position.y - p.y
                val onCancel = focusScrubOnCancel(ch.position.x / dp, ch.position.y / dp, p.x / dp, p.y / dp)
                if (onCancel != scrub.cancel) {
                    scrub.cancel = onCancel
                    haptics.performSegmentTick()
                }
                if (!ch.pressed) {
                    released = true
                    break
                }
            }
        } finally {
            host.scrub = null
        }
        if (released && !scrub.cancel && scrub.targetLine >= 0 && scrub.targetLine != scrub.anchorLine) {
            host.scrubReleased = scrub
            onSeek(scrub.targetMs)
        }
    }
}

/**
 * The scrub's ×: an oval above where the hold began, on a surface colour; filled with [hot] while the finger is
 * on it (letting go there cancels).
 */
internal fun Modifier.focusScrubCancelMark(host: FocusInkHost, surface: Color, ink: Color, hot: Color, onHot: Color): Modifier =
    drawWithContent {
        drawContent()
        val scrub = host.scrub ?: return@drawWithContent
        drawScrubCancelMark(scrub.startX, scrub.startY, scrub.cancel, surface, ink, hot, onHot)
    }

/** The oval × above a hold at ([holdX], [holdY]) px; [on] = the finger is on it (filled [hot]). */
internal fun DrawScope.drawScrubCancelMark(holdX: Float, holdY: Float, on: Boolean, surface: Color, ink: Color, hot: Color, onHot: Color) {
    val w = 64.dp.toPx()
    val h = 44.dp.toPx()
    val cx = holdX
    val cy = holdY - FocusScrubParams.CancelLift.dp.toPx()
    drawRoundRect(
        color = if (on) hot else surface,
        topLeft = Offset(cx - w / 2f, cy - h / 2f),
        size = Size(w, h),
        cornerRadius = CornerRadius(h / 2f, h / 2f),
    )
    val r = 7.dp.toPx()
    val stroke = 2.5.dp.toPx()
    val c = if (on) onHot else ink
    drawLine(c, Offset(cx - r, cy - r), Offset(cx + r, cy + r), stroke, StrokeCap.Round)
    drawLine(c, Offset(cx - r, cy + r), Offset(cx + r, cy - r), stroke, StrokeCap.Round)
}
