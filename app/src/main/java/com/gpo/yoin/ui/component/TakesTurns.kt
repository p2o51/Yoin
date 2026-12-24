package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.gpo.yoin.ui.theme.YoinMotion

/**
 * [YoinMotion.outThenIn] for contents that are often swapped again before the last swap is over (the share sheet's
 * picks): the content fades out before the next one comes in, and turned back half-way the two still mirror each
 * other on the same spring, so that never both are seen. For an AnimatedContent with [TakingTurns].
 */
@Composable
internal fun AnimatedVisibilityScope.takesTurns(durationMillis: Int, reduced: Boolean): Modifier {
    val turn by transition.animateFloat(
        transitionSpec = { if (reduced) snap() else YoinMotion.handOverSpec(durationMillis) },
        label = "turn",
    ) { if (it == EnterExitState.Visible) 1f else -1f }
    return Modifier.graphicsLayer { alpha = turn.coerceIn(0f, 1f) }
}

/** The contents fade by themselves ([takesTurns]); each stays until its own fade is over. */
internal val TakingTurns: ContentTransform
    get() = ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
