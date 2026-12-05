/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/theme/Shape.kt and ui/theme/Motion.kt (Android).
 * Changes: the continuous-curvature (squircle) corners become plain RoundedCornerShape until the
 * shared UI module brings ContinuousRoundedCornerShape over; motion keeps only the expressive
 * springs (YoinTokens.Motion), no motion-role CompositionLocal.
 */
package com.gpo.yoin.desktop.ported.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.theme.ReduceMotion
import com.gpo.yoin.shared.tokens.YoinTokens

object YoinShapeTokens {
    val ExtraSmall = RoundedCornerShape(4.dp)
    val Small = RoundedCornerShape(8.dp)
    val Medium = RoundedCornerShape(12.dp)
    val Large = RoundedCornerShape(16.dp)
    val LargeIncreased = RoundedCornerShape(20.dp)
    val ExtraLarge = RoundedCornerShape(28.dp)
    val ExtraLargeIncreased = RoundedCornerShape(32.dp)
    val Full = RoundedCornerShape(50)
}

object YoinArtworkShapes {
    val Thumb = RoundedCornerShape(YoinTokens.Shape.THUMB.dp)
    val Cover = RoundedCornerShape(YoinTokens.Shape.COVER.dp)
    val Hero = RoundedCornerShape(YoinTokens.Shape.HERO.dp)
    val NowPlayingCover = RoundedCornerShape(YoinTokens.Shape.NOW_PLAYING_COVER.dp)
}

object YoinContainerShapes {
    val Card = RoundedCornerShape(YoinTokens.Shape.CARD.dp)
    val Panel = RoundedCornerShape(YoinTokens.Shape.PANEL.dp)
    val ListRow = RoundedCornerShape(YoinTokens.Shape.LIST_ROW.dp)
}

/**
 * Expressive springs (YoinTokens.Motion): spatial for movement and size, effects for colour and alpha.
 * With macOS's Reduce motion on ([ReduceMotion], Android's MotionProfile.AdaptiveReduced) the spatial springs settle as
 * the effects springs of the same speed (critically damped: no overshoot, as Android's reduced paths swap
 * `defaultSpatialSpec(Expressive)` for `defaultEffectsSpec(Standard)`), and [reduced] lets a surface fade instead of
 * scaling or sliding in.
 */
object YoinMotion {
    private fun <T> s(t: YoinTokens.Motion.Spring): FiniteAnimationSpec<T> =
        spring(dampingRatio = t.damping.toFloat(), stiffness = t.stiffness.toFloat())

    /** macOS's Reduce motion is on. Snapshot state: reading it in composition follows a change. */
    val reduced: Boolean get() = ReduceMotion.enabled

    /** [from] for a scale-in or slide-in's start, or no movement (1 for a scale, 0 for an offset) under Reduce motion. */
    fun scaleFrom(from: Float): Float = if (reduced) 1f else from
    fun offsetFrom(from: Float): Float = if (reduced) 0f else from

    fun <T> spatialSpring(): FiniteAnimationSpec<T> = s(if (reduced) YoinTokens.Motion.expressiveDefaultEffects else YoinTokens.Motion.expressiveDefaultSpatial)
    fun <T> fastSpatialSpring(): FiniteAnimationSpec<T> = s(if (reduced) YoinTokens.Motion.expressiveFastEffects else YoinTokens.Motion.expressiveFastSpatial)
    fun <T> slowSpatialSpring(): FiniteAnimationSpec<T> = s(if (reduced) YoinTokens.Motion.expressiveSlowEffects else YoinTokens.Motion.expressiveSlowSpatial)
    fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveDefaultEffects)
    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveFastEffects)
    fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveSlowEffects)

    // Android Motion.translationEnter / translationExit: a lyric's translation unrolls downward from its line
    // (expand from the top + a half-height slide on damping 0.92 / stiffness 170, a fade on stiffness 120) and folds
    // back into it. Reduce motion: the size still changes (rows below must move) on the critically damped spring,
    // without the slide.
    private fun <T> unroll(): FiniteAnimationSpec<T> = if (reduced) s(YoinTokens.Motion.expressiveDefaultEffects) else spring(0.92f, 170f)

    fun translationEnter(): EnterTransition =
        expandVertically(unroll(), expandFrom = Alignment.Top) +
            slideInVertically(unroll()) { if (reduced) 0 else -it / 2 } +
            fadeIn(spring(stiffness = 120f))

    fun translationExit(): ExitTransition =
        shrinkVertically(unroll(), shrinkTowards = Alignment.Top) +
            slideOutVertically(unroll()) { if (reduced) 0 else -it / 2 } +
            fadeOut(unroll())
}
