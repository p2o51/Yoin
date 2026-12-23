package com.gpo.yoin.ui.nowplaying

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.navigation.back.BackMotionTokens
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The Now Playing stage's predictive-back preview (Expanded → Compact, Full → panel): the AOSP cross-activity
 * pose the detail pages use, applied to the stage. [progress] is the EASED gesture progress, snapped on every
 * back event (the finger drives it directly — no chase); only the release springs it home. It scales the stage
 * toward [BackMotionTokens.PopPageScaleTarget], shifts it toward the side the swipe came from and follows the
 * finger vertically (AOSP `getYOffset`), each within the 8dp display margin. Read in the draw phase only.
 */
@Stable
class StageBackPreview {
    internal val progress = Animatable(0f)
    internal var swipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    /** The finger's vertical travel since the gesture began, px. */
    internal var touchYDelta by mutableFloatStateOf(0f)

    /**
     * YOI-62: the top bar's back arrow preview (0..1), the same eased gesture progress as [progress] — or, for a
     * tap on the arrow or the docked cover, a short run to 1 before the commit. It turns the arrow a fifth of the
     * way from left to down ([stageBackArrowRotation]). Unlike [progress] it does NOT spring home on a commit:
     * it holds while the stage's detail spring carries the arrow the rest of the way down (the product keeps the
     * turn monotonic), and is cleared once the arrow points down. A cancel springs it home.
     */
    internal val collapseArrow = Animatable(0f)

    /** The finger's speed (preview / s) when it let go, either way; 0 once it has rested. */
    internal var releaseSpeed = 0f
        private set

    /**
     * Follows one back gesture: the pose snaps to every event (AOSP: no chase), going on from where it is when it
     * was caught on its way home. False: no progress came (3-button and TalkBack back). [onPose] gets the eased
     * progress.
     */
    internal suspend fun follow(events: Flow<BackEventCompat>, uptimeMs: () -> Long, onPose: suspend (Float) -> Unit = {}): Boolean {
        val from = progress.value.coerceIn(0f, 1f)
        val speed = VelocityTracker1D(isDataDifferential = false)
        var startY = Float.NaN
        var last = 0L
        releaseSpeed = 0f
        try {
            events.collect { event ->
                if (startY.isNaN()) startY = event.touchY
                swipeEdge = event.swipeEdge
                touchYDelta = event.touchY - startY
                val eased = YoinMotion.backGestureEasing.transform(event.progress)
                val pose = from + (1f - from) * eased
                last = uptimeMs()
                speed.addDataPoint(last, pose)
                progress.snapTo(pose)
                onPose(eased)
            }
        } finally {
            if (uptimeMs() - last <= FingerRestMs) releaseSpeed = focusBackReleaseVelocity(speed.calculateVelocity())
        }
        return !startY.isNaN()
    }

    companion object {
        /** No preview (previews, the layouts that never take one). */
        val Rest = StageBackPreview()
    }
}

/**
 * Applies [preview] as a DRAW transform. As a graphicsLayer scale/translation it would be a positional property:
 * every gesture frame re-mapped the bounds of every node under the stage, scheduled a layout pass and re-ran
 * every onGloballyPositioned below it. Drawn, the layout never moves: each frame re-records only the outer layer
 * (a transform and the inner layer), and the inner layer keeps the content's display list. Hit testing stays
 * unmoved for the small preview, which no finger can reach mid-gesture.
 *
 * [corner]: a full-bleed stage (Focus's ink) is a card while it shrinks, its corners growing to this.
 */
internal fun Modifier.backPreviewTransform(preview: StageBackPreview, corner: () -> Dp = { 0.dp }): Modifier = this
    .graphicsLayer()
    .drawWithContent {
        val p = preview.progress.value
        if (p <= 0f) {
            drawContent()
            return@drawWithContent
        }
        val scale = 1f - (1f - BackMotionTokens.PopPageScaleTarget) * p
        val margin = DisplayBoundsMarginDp * density
        // Left-edge swipes carry the stage right until its right edge sits 8dp from the edge; right-edge swipes
        // stay centred (AOSP).
        val dx = if (preview.swipeEdge == BackEventCompat.EDGE_LEFT) {
            max(0f, size.width * (1f - scale) / 2f - margin) * p
        } else {
            0f
        }
        // Vertical follow: a decelerated share of the finger's travel (capped at half the stage), scaled to the
        // room the shrunken stage has before the margin.
        val rawDy = preview.touchYDelta
        val dy = if (rawDy != 0f) {
            val half = size.height / 2f
            val ratio = min(half, abs(rawDy)) / half
            val decelerated = 1f - (1f - ratio) * (1f - ratio)
            val room = max(0f, size.height * (1f - scale) / 2f - margin)
            room * decelerated * (if (rawDy < 0f) -1f else 1f)
        } else {
            0f
        }
        val radius = corner().toPx() * p.coerceAtMost(1f)
        withTransform({
            translate(dx, dy)
            scale(scale, scale, pivot = Offset(size.width / 2f, size.height / 2f))
            if (radius > 0f) clipPath(Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))) })
        }) { this@drawWithContent.drawContent() }
    }
    .graphicsLayer()

/**
 * The speed (preview / s) a released back gesture hands to the spring that takes the preview home: the finger's,
 * short of throwing the card far past the preview's own depth.
 */
internal fun focusBackReleaseVelocity(finger: Float): Float = if (finger.isFinite()) finger.coerceIn(-MaxReleaseSpeed, MaxReleaseSpeed) else 0f

private const val MaxReleaseSpeed = 10f

/** No back event for this long: the finger is resting, and the release starts from standstill. */
private const val FingerRestMs = 60L

/**
 * The share of the arrow's left → down turn a back preview shows (YOI-62): the owner's 20% rule — the finger (or
 * a tap's preview) turns it a little; the rest of the turn plays with the collapse after release.
 */
internal const val StageBackArrowPreviewDepth = 0.2f

/**
 * The stage top bar's chevron rotation, degrees (the glyph is [com.gpo.yoin.ui.theme.YoinSymbols.ChevronDown]):
 * 0 = down (the resting player's close), 90 = left (the expanded page's back). [dismiss] (0..1) flips it up as
 * Now Playing is dragged or backed away; [dock] (0..1) is the stage's detail progress (1 = expanded, arrow left);
 * [preview] (0..1) is [StageBackPreview.collapseArrow]. The preview turns only [StageBackArrowPreviewDepth] of the
 * way down while the finger is down; on a commit the preview holds and [dock]'s spring finishes the turn, so the
 * angle only ever falls.
 */
internal fun stageBackArrowRotation(dismiss: Float, dock: Float, preview: Float): Float =
    180f * dismiss.coerceIn(0f, 1f) +
        90f * dock.coerceIn(0f, 1f) * (1f - StageBackArrowPreviewDepth * preview.coerceIn(0f, 1f))

/** What a tap on the stage's cover does (YOI-62). */
internal enum class StageCoverTap { EnterFocus, LeaveFocus, Collapse }

/**
 * The stage cover's tap: on the resting player it enters Focus where Focus is offered (unchanged); in Focus it
 * steps back to the resting player; on an expanded page (lyrics, About, Note — the cover docked beside the back
 * arrow) it is the back button's: it collapses the page and never enters Focus (owner 51, 2026-12-07). Null: the
 * tap does nothing (no Focus on this layout).
 */
internal fun stageCoverTap(stageMode: NowPlayingStageMode, focusOffered: Boolean): StageCoverTap? = when (stageMode) {
    NowPlayingStageMode.Expanded -> StageCoverTap.Collapse
    NowPlayingStageMode.Immersive -> StageCoverTap.LeaveFocus
    NowPlayingStageMode.Compact -> if (focusOffered) StageCoverTap.EnterFocus else null
}

/** AOSP `displayBoundsMargin` (8dp): the preview never passes it. */
private const val DisplayBoundsMarginDp = 8f
