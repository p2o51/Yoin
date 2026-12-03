/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/theme/Shape.kt and ui/theme/Motion.kt (Android).
 * Changes: the continuous-curvature (squircle) corners become plain RoundedCornerShape until the
 * shared UI module brings ContinuousRoundedCornerShape over; motion keeps only the expressive
 * springs (YoinTokens.Motion), no motion-role CompositionLocal.
 */
package com.gpo.yoin.desktop.ported.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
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

/** Expressive springs (YoinTokens.Motion): spatial for movement and size, effects for colour and alpha. */
object YoinMotion {
    private fun <T> s(t: YoinTokens.Motion.Spring): FiniteAnimationSpec<T> =
        spring(dampingRatio = t.damping.toFloat(), stiffness = t.stiffness.toFloat())

    fun <T> spatialSpring(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveDefaultSpatial)
    fun <T> fastSpatialSpring(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveFastSpatial)
    fun <T> slowSpatialSpring(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveSlowSpatial)
    fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveDefaultEffects)
    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveFastEffects)
    fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = s(YoinTokens.Motion.expressiveSlowEffects)
}
