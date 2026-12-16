/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/theme/Shape.kt and ui/theme/Motion.kt (Android).
 * Changes: the continuous-curvature (squircle) corners become plain RoundedCornerShape until the
 * shared UI module brings ContinuousRoundedCornerShape over; motion keeps only the expressive
 * springs (YoinTokens.Motion), no motion-role CompositionLocal, and adds the desktop profile (YOI-61).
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
import androidx.compose.animation.core.snap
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
 * Which motion the desktop app runs (YOI-61). [DESKTOP] (the default): the Mac's own profile — input feedback is
 * instant, movement is short and critically damped, surfaces and pages appear in the frame after the click (owner
 * 2026-12-07: the desktop is exempt from AGENTS.md's "animation is mandatory"; only short fades ≤ 150 ms stay, for cover
 * swaps). [PHONE]: the expressive springs ported from Android, for A/B (`-Dyoin.dev.motion=phone`).
 */
enum class MotionProfile { DESKTOP, PHONE }

/**
 * Yoin's motion tokens on the Mac. Under [MotionProfile.PHONE] these are the expressive springs (YoinTokens.Motion):
 * spatial for movement and size, effects for colour and alpha; with macOS's Reduce motion on ([ReduceMotion],
 * Android's MotionProfile.AdaptiveReduced) the spatial springs settle as the effects springs of the same speed
 * (critically damped: no overshoot, as Android's reduced paths swap `defaultSpatialSpec(Expressive)` for
 * `defaultEffectsSpec(Standard)`), and [reduced] lets a surface fade instead of scaling or sliding in.
 *
 * Under [MotionProfile.DESKTOP] the same names map to the desktop budgets (docs/mac-ui.md "Desktop feel"), every
 * spring critically damped: spatial ≈ 66 ms to settle (stiffness [DESKTOP_SPATIAL]); fast effects (hover, press,
 * closes) none; default effects ≈ 86 ms; slow effects ≈ 133 ms (cover cross-fades); nothing scales or slides in.
 * Android's tokens are untouched (this file is the desktop's copy).
 */
object YoinMotion {
    private fun <T> s(t: YoinTokens.Motion.Spring): FiniteAnimationSpec<T> =
        spring(dampingRatio = t.damping.toFloat(), stiffness = t.stiffness.toFloat())

    private fun <T> still(stiffness: Float): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = stiffness)

    const val DESKTOP_SPATIAL = 10_000f
    const val DESKTOP_DEFAULT_EFFECTS = 6_000f
    const val DESKTOP_SLOW_EFFECTS = 2_500f
    const val DESKTOP_SURFACE_EXIT = 8_000f
    const val DESKTOP_MORPH = 3_800f
    const val DESKTOP_AMBIENT = 380f
    const val DESKTOP_SWAP = 500f

    /** The profile in use: [MotionProfile.DESKTOP] unless `-Dyoin.dev.motion=phone`. */
    var profile: MotionProfile =
        if (com.gpo.yoin.desktop.app.DevHooks.setting("yoin.dev.motion").equals("phone", ignoreCase = true)) MotionProfile.PHONE else MotionProfile.DESKTOP
        private set

    /** Tests: the other profile. */
    fun setProfileForTest(p: MotionProfile) {
        profile = p
    }

    /** The desktop profile is in use. */
    val desktop: Boolean get() = profile == MotionProfile.DESKTOP

    /** macOS's Reduce motion is on. Snapshot state: reading it in composition follows a change. */
    val reduced: Boolean get() = ReduceMotion.enabled

    /** Nothing moves into place: the desktop profile, or Reduce motion. */
    private val still: Boolean get() = desktop || reduced

    /** [from] for a scale-in or slide-in's start, or no movement (1 for a scale, 0 for an offset) on the desktop / under Reduce motion. */
    fun scaleFrom(from: Float): Float = if (still) 1f else from
    fun offsetFrom(from: Float): Float = if (still) 0f else from

    fun <T> spatialSpring(): FiniteAnimationSpec<T> = when {
        desktop -> still(DESKTOP_SPATIAL)
        reduced -> s(YoinTokens.Motion.expressiveDefaultEffects)
        else -> s(YoinTokens.Motion.expressiveDefaultSpatial)
    }
    fun <T> fastSpatialSpring(): FiniteAnimationSpec<T> = when {
        desktop -> still(DESKTOP_SPATIAL)
        reduced -> s(YoinTokens.Motion.expressiveFastEffects)
        else -> s(YoinTokens.Motion.expressiveFastSpatial)
    }
    fun <T> slowSpatialSpring(): FiniteAnimationSpec<T> = when {
        desktop -> still(DESKTOP_SPATIAL)
        reduced -> s(YoinTokens.Motion.expressiveSlowEffects)
        else -> s(YoinTokens.Motion.expressiveSlowSpatial)
    }
    fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = if (desktop) still(DESKTOP_DEFAULT_EFFECTS) else s(YoinTokens.Motion.expressiveDefaultEffects)
    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = if (desktop) snap() else s(YoinTokens.Motion.expressiveFastEffects)
    fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = if (desktop) still(DESKTOP_SLOW_EFFECTS) else s(YoinTokens.Motion.expressiveSlowEffects)

    /** Popovers, menus and dialogs are fully drawn in the frame after the click (no grow, no fade in). */
    val surfacesOpenInstantly: Boolean get() = desktop

    /** A surface's fade out: ≈ 74 ms on the desktop (no scale), the fast effects spring on the phone profile. */
    fun <T> surfaceExitSpec(): FiniteAnimationSpec<T> = if (desktop) still(DESKTOP_SURFACE_EXIT) else fastEffectsSpec()

    /** The rail's hover morph (Bun → Triangle; owner: kept, without the bounce): ≈ 110 ms, critically damped. */
    fun <T> morphSpec(): FiniteAnimationSpec<T> = if (desktop) still(DESKTOP_MORPH) else fastSpatialSpring()

    /**
     * The Library panel folding / unfolding and going full screen (YOI-93): its edge glides — critically damped, ≈ 300 ms
     * on the desktop (the window's largest change of shape, read as one move rather than a jump; nothing bounces), the slow spatial spring on
     * the phone profile. Reduce motion: the rooms take their sizes at once and only the contents cross-fade on this spec
     * (the shell reads [reduced]).
     */
    fun <T> swapSpec(): FiniteAnimationSpec<T> = when {
        reduced -> if (desktop) still(DESKTOP_SLOW_EFFECTS) else s(YoinTokens.Motion.expressiveDefaultEffects)
        desktop -> still(DESKTOP_SWAP)
        else -> slowSpatialSpring()
    }

    /** Ambient motion that follows the music, not a click (the lyrics' auto-scroll and line emphasis): a calm glide. */
    fun <T> ambientSpring(): FiniteAnimationSpec<T> = if (desktop) still(DESKTOP_AMBIENT) else spatialSpring()

    // Android Motion.translationEnter / translationExit: a lyric's translation unrolls downward from its line
    // (expand from the top + a half-height slide on damping 0.92 / stiffness 170, a fade on stiffness 120) and folds
    // back into it. Reduce motion: the size still changes (rows below must move) on the critically damped spring,
    // without the slide. Desktop: the size change and a short fade, no slide.
    private fun <T> unroll(): FiniteAnimationSpec<T> = when {
        desktop -> still(DESKTOP_SPATIAL)
        reduced -> s(YoinTokens.Motion.expressiveDefaultEffects)
        else -> spring(0.92f, 170f)
    }

    fun translationEnter(): EnterTransition =
        expandVertically(unroll(), expandFrom = Alignment.Top) +
            slideInVertically(unroll()) { if (still) 0 else -it / 2 } +
            fadeIn(if (desktop) defaultEffectsSpec() else spring(stiffness = 120f))

    fun translationExit(): ExitTransition =
        shrinkVertically(unroll(), shrinkTowards = Alignment.Top) +
            slideOutVertically(unroll()) { if (still) 0 else -it / 2 } +
            fadeOut(unroll())
}
