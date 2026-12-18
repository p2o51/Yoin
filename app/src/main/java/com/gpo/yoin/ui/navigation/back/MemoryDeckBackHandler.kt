package com.gpo.yoin.ui.navigation.back

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * All Memories' open deck (YOI-96, owner 2026-12-18): system back folds the deck, and the gesture previews it.
 *
 * Over the first half of the gesture ([MemoryDeckBackMath.FullAt]) the finger scrubs [shrink] 0 → 1 through
 * [YoinMotion.backGestureEasing], and holds it there after: the page draws the cards above and below the one in
 * view drawing in toward it, only ever downward (MemoryDecks.kt reads it). Cancel springs [shrink] back to 0 on
 * the predictive-back settle spring. Commit calls [onFold] and leaves [shrink] where the finger left it: the
 * fold starts from that pose, and the page puts [shrink] back to 0 once the deck has folded.
 *
 * [canPreview] is read when a gesture starts: false (a fold already running) consumes the back with no preview
 * and no fold. Three-button / a11y back sends no progress: the empty flow commits straight away, and [onFold]
 * learns there was no gesture (`gesture = false`), so the page can give that fold its own default speed.
 * Settles run on an outer scope; the handler's CancellationException is rethrown.
 */
@Composable
fun MemoryDeckPredictiveBack(
    enabled: Boolean,
    shrink: Animatable<Float, AnimationVector1D>,
    canPreview: Boolean,
    onFold: (gesture: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settle = YoinMotion.predictiveBackSettleSpring<Float>()
    val currentCanPreview by rememberUpdatedState(canPreview)
    val currentOnFold by rememberUpdatedState(onFold)
    PredictiveBackHandler(enabled = enabled) { events ->
        if (!currentCanPreview) {
            events.collect { }
            return@PredictiveBackHandler
        }
        var moved = false
        try {
            events.collect { event ->
                moved = true
                shrink.snapTo(MemoryDeckBackMath.shrink(event.progress))
            }
            currentOnFold(moved)
        } catch (e: CancellationException) {
            scope.launch { shrink.animateTo(0f, settle) }
            throw e
        }
    }
}

/** The open deck's back preview, pure (MemoryDeckBackMathTest). Progress is the raw system 0..1. */
internal object MemoryDeckBackMath {
    /** The gesture's progress at which the preview is all the way in; past it, it holds. */
    const val FullAt = 0.5f

    /** How far the preview is in, 0..1: ease(progress / [FullAt]), held at 1 past [FullAt]. */
    fun shrink(progress: Float): Float = YoinMotion.backGestureEasing.transform((progress / FullAt).coerceIn(0f, 1f))
}
