package com.gpo.yoin.ui.nowplaying.focusink

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.floor

/*
 * YOI-70 (51, 12-12): press and hold the lyrics, then drag — the lyrics follow the finger as a preview (the line
 * under the reading slot shows as the current one); let go and the song jumps to that line; let go on the oval ×
 * that appeared above the finger and nothing changes. Pure Kotlin, JVM-tested; the gesture is NowPlayingScreen's
 * (focusInkScrub), the drawing the stage's.
 */

/** A scrub in progress, written by the gesture, read by the stage each frame. */
class FocusScrub(
    /** Where the hold landed (root px): the × sits above it. */
    val startX: Float,
    val startY: Float,
) {
    /** How far the finger has moved since the hold (px, + down). */
    var dyPx: Float = 0f

    /** The finger is on the ×: letting go now cancels (the preview goes back to where it was). Snapshot state: the × draws it. */
    var cancel: Boolean by androidx.compose.runtime.mutableStateOf(false)

    /** The stage's: the line current when the hold began (−1 until the first frame sees it). */
    var anchorLine: Int = -1

    /** The stage's: the line the preview shows as current now (the one a release seeks to), −1 for none. */
    var targetLine: Int = -1

    /** The stage's: [targetLine]'s start on the song clock (ms). */
    var targetMs: Long = -1L
}

object FocusScrubParams {
    /** The × above the hold point (dp, its centre). */
    const val CancelLift = 72f

    /** The ×'s hit radius (dp): generous, the finger covers it. */
    const val CancelRadius = 40f

    /** One line of drag (dp) is this many lines of preview: a rest line's pitch, so the lines stay under the finger. */
    fun stepDp(): Float = (FocusInkParams.FsRest * FocusInkParams.LineHeight + FocusInkParams.Gap).toFloat()
}

/**
 * The preview's position in lines (fractional): [anchor] when the finger is where it started; dragging up (negative
 * [dyDp]) moves on through the song, as scrolling a list does; clamped to the song's lines.
 */
fun focusScrubPosition(anchor: Int, dyDp: Float, lineCount: Int, stepDp: Float = FocusScrubParams.stepDp()): Float {
    if (lineCount <= 0) return 0f
    return (anchor - dyDp / stepDp).coerceIn(0f, (lineCount - 1).toFloat())
}

/** The finger at ([x], [y]) is on the × of a hold at ([startX], [startY]) (all dp). */
fun focusScrubOnCancel(x: Float, y: Float, startX: Float, startY: Float): Boolean {
    val dx = x - startX
    val dy = y - (startY - FocusScrubParams.CancelLift)
    val r = FocusScrubParams.CancelRadius
    return dx * dx + dy * dy <= r * r
}

/**
 * The lines with the preview at [position]: the still frames with line ⌊position⌋ and the next one current, joined
 * by the fraction (a line in only one of them fades with it). [stillAt] gives a still frame with line i current.
 */
fun focusScrubLines(position: Float, lineCount: Int, stillAt: (Int) -> List<FocusLineState>): List<FocusLineState> {
    if (lineCount <= 0) return emptyList()
    val k = floor(position).toInt().coerceIn(0, lineCount - 1)
    val f = (position - k).coerceIn(0f, 1f)
    val a = stillAt(k)
    if (f < 1e-4f || k + 1 >= lineCount) return a.map { it.copy(moving = true) }
    return focusJoinLines(a, stillAt(k + 1), f)
}

/** Two frames of the same lines joined at [f] (0 = [from], 1 = [to]); a line in only one fades with it. */
fun focusJoinLines(from: List<FocusLineState>, to: List<FocusLineState>, f: Float): List<FocusLineState> {
    if (f <= 0f) return from
    if (f >= 1f) return to
    val a = from
    val b = to.associateBy { it.index }
    val out = ArrayList<FocusLineState>(a.size + 2)
    val seen = HashSet<Int>()
    for (la in a) {
        seen += la.index
        val lb = b[la.index]
        out += if (lb == null) {
            la.copy(entryOp = la.entryOp * (1f - f), moving = true)
        } else {
            la.copy(
                y = lerp(la.y, lb.y, f),
                yCenter = lerp(la.yCenter, lb.yCenter, f),
                cur = lerp(la.cur, lb.cur, f),
                scale = lerp(la.scale, lb.scale, f),
                tone = lerp(la.tone, lb.tone, f),
                soak = lerp(la.soak, lb.soak, f),
                opacityIn = lerp(la.opacityIn, lb.opacityIn, f),
                entryOp = lerp(la.entryOp, lb.entryOp, f),
                moving = true,
            )
        }
    }
    for ((i, lb) in b) if (i !in seen) out += lb.copy(entryOp = lb.entryOp * f, moving = true)
    return out
}

/**
 * After a release the still frame of line [target] holds until the live lyrics reach it: once the scroll into that
 * line and the line before's glide have run ([FocusInkParams.ScrollSec], [FocusInkParams.LeaveGlideSec]), or the
 * next line has begun, the live frame is the same but for a line still dissolving above — the stage fades from the
 * still frame to the live one over a moment, so that one comes back softly.
 */
fun focusScrubHandedOver(songSec: Double, targetStartSec: Double, nextStartSec: Double?): Boolean =
    songSec >= targetStartSec + maxOf(FocusInkParams.ScrollSec, FocusInkParams.LeaveGlideSec) ||
        (nextStartSec != null && songSec >= nextStartSec) ||
        songSec < targetStartSec - 0.5

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
