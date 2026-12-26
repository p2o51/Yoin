package com.gpo.yoin.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally as composeExpandHorizontally
import androidx.compose.animation.expandVertically as composeExpandVertically
import androidx.compose.animation.fadeIn as composeFadeIn
import androidx.compose.animation.fadeOut as composeFadeOut
import androidx.compose.animation.scaleIn as composeScaleIn
import androidx.compose.animation.scaleOut as composeScaleOut
import androidx.compose.animation.slideInHorizontally as composeSlideInHorizontally
import androidx.compose.animation.slideInVertically as composeSlideInVertically
import androidx.compose.animation.slideOutHorizontally as composeSlideOutHorizontally
import androidx.compose.animation.slideOutVertically as composeSlideOutVertically
import androidx.compose.animation.shrinkHorizontally as composeShrinkHorizontally
import androidx.compose.animation.shrinkVertically as composeShrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.navigation.back.BackMotionTokens

enum class YoinMotionRole {
    Expressive,
    Standard,
}

enum class YoinMotionSpeed {
    Fast,
    Default,
    Slow,
}

val LocalYoinMotionRole = staticCompositionLocalOf { YoinMotionRole.Standard }

@Composable
fun ProvideYoinMotionRole(
    role: YoinMotionRole,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalYoinMotionRole provides role, content = content)
}

/**
 * Material-backed motion wrapper.
 *
 * `MotionScheme` defines the semantic spring buckets; `MotionProfile` decides
 * when the app should use a lighter bucket. Business surfaces should consume
 * these helpers instead of creating raw animation specs inline.
 */
object YoinMotion {
    private val PredictiveBackSpringSpeedMultiplier = YoinTokens.Motion.PREDICTIVE_BACK_SPEED_MULTIPLIER.toFloat()
    // Fast, near-critical spring that owns the Now Playing stage reshape
    // (expand/collapse). Snappy with no overshoot — no overshoot keeps the
    // cover handoff from re-crossing its visibility threshold, and the speed
    // makes the post-gesture release read as a continuation, not a slow snap.
    private val StageSettleDamping = YoinTokens.Motion.stageSettle.damping.toFloat()
    private val StageSettleStiffness = YoinTokens.Motion.stageSettle.stiffness.toFloat()
    // Home edit mode's kick: a light, ringing spring (3.2Hz, each swing 0.37×
    // the last). Values are normalised so a kick of v = a·31.6/s peaks at a.
    private val HomeEditKickDamping = YoinTokens.Motion.homeEditKick.damping.toFloat()
    private val HomeEditKickStiffness = YoinTokens.Motion.homeEditKick.stiffness.toFloat()
    private val HomeEditKickThreshold = YoinTokens.Motion.HOME_EDIT_KICK_THRESHOLD.toFloat()
    // Artwork needs time for its fine texture to emerge before it joins up.
    // Critical damping keeps the reveal moving forward without reopening holes.
    private val ArtworkDissolveStiffness = YoinTokens.Motion.artworkDissolve.stiffness.toFloat()

    // The seam halftone's flow trails the scroll and coasts to rest after the
    // content stops. Stiffness of the equivalent critically damped spring
    // (decay rate ω = √stiffness): it never swings back, ~0.5s to settle.
    // The scroll-speed follower behind the seams' stretch and disorder shares
    // this ω, so all three settle on the same beat.
    val SeamFlowSettleStiffness = YoinTokens.Motion.SEAM_FLOW_SETTLE_STIFFNESS.toFloat()

    // 静整动乱 (dissolve-final §1.7): the halftone's disorder D only exists while
    // scrolling and settles back onto the lattice with the afterglow, so a page
    // at rest prints perfectly regular dots. false = the previous round, D ≡ 1
    // (the swirl and the ragged front stay at rest). Read ONLY by seamDisorder().
    const val SeamSettleAtRest: Boolean = true

    // dp/s: D = 1 − e^(−speed / SeamDisorderSpeed). Linear near rest, so D decays
    // exactly like the afterglow (e^(−ωt)); 200 → 0.63, 800 → 0.98.
    const val SeamDisorderSpeed: Float = 200f

    private const val AssistMorphStiffness = 60f

    private val expressiveMotionScheme = MotionScheme.expressive()
    private val standardMotionScheme = MotionScheme.standard()

    private fun <T> predictiveBackSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow * PredictiveBackSpringSpeedMultiplier,
    )

    /**
     * The M3 back-gesture curve (AOSP BackGestureInterpolator). System back
     * progress is roughly linear with finger travel; mapping it through this
     * easing makes motion eager early and saturating late. Google guidance:
     * "do not use linear progress directly".
     */
    val backGestureEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

    private fun resolveScheme(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme,
    ): MotionScheme = when (role) {
        YoinMotionRole.Expressive -> expressiveScheme
        YoinMotionRole.Standard -> standardScheme
    }

    private fun <T> spatialSpecForScheme(
        scheme: MotionScheme,
        speed: YoinMotionSpeed,
    ): FiniteAnimationSpec<T> = when (speed) {
        YoinMotionSpeed.Fast -> scheme.fastSpatialSpec()
        YoinMotionSpeed.Default -> scheme.defaultSpatialSpec()
        YoinMotionSpeed.Slow -> scheme.slowSpatialSpec()
    }

    private fun <T> effectsSpecForScheme(
        scheme: MotionScheme,
        speed: YoinMotionSpeed,
    ): FiniteAnimationSpec<T> = when (speed) {
        YoinMotionSpeed.Fast -> scheme.fastEffectsSpec()
        YoinMotionSpeed.Default -> scheme.defaultEffectsSpec()
        YoinMotionSpeed.Slow -> scheme.slowEffectsSpec()
    }

    fun <T> defaultSpatialSpec(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme = standardMotionScheme,
    ): FiniteAnimationSpec<T> = spatialSpecForScheme(
        scheme = resolveScheme(role, expressiveScheme, standardScheme),
        speed = YoinMotionSpeed.Default,
    )

    fun <T> fastSpatialSpec(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme = standardMotionScheme,
    ): FiniteAnimationSpec<T> = spatialSpecForScheme(
        scheme = resolveScheme(role, expressiveScheme, standardScheme),
        speed = YoinMotionSpeed.Fast,
    )

    fun <T> slowSpatialSpec(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme = standardMotionScheme,
    ): FiniteAnimationSpec<T> = spatialSpecForScheme(
        scheme = resolveScheme(role, expressiveScheme, standardScheme),
        speed = YoinMotionSpeed.Slow,
    )

    fun <T> defaultEffectsSpec(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme = standardMotionScheme,
    ): FiniteAnimationSpec<T> = effectsSpecForScheme(
        scheme = resolveScheme(role, expressiveScheme, standardScheme),
        speed = YoinMotionSpeed.Default,
    )

    fun <T> fastEffectsSpec(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme = standardMotionScheme,
    ): FiniteAnimationSpec<T> = effectsSpecForScheme(
        scheme = resolveScheme(role, expressiveScheme, standardScheme),
        speed = YoinMotionSpeed.Fast,
    )

    fun <T> slowEffectsSpec(
        role: YoinMotionRole,
        expressiveScheme: MotionScheme,
        standardScheme: MotionScheme = standardMotionScheme,
    ): FiniteAnimationSpec<T> = effectsSpecForScheme(
        scheme = resolveScheme(role, expressiveScheme, standardScheme),
        speed = YoinMotionSpeed.Slow,
    )

    @Composable
    fun <T> defaultSpatialSpec(
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> = defaultSpatialSpec(
        role = role,
        expressiveScheme = MaterialTheme.motionScheme,
    )

    @Composable
    fun <T> fastSpatialSpec(
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> = fastSpatialSpec(
        role = role,
        expressiveScheme = MaterialTheme.motionScheme,
    )

    @Composable
    fun <T> slowSpatialSpec(
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> = slowSpatialSpec(
        role = role,
        expressiveScheme = MaterialTheme.motionScheme,
    )

    @Composable
    fun <T> defaultEffectsSpec(
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> = defaultEffectsSpec(
        role = role,
        expressiveScheme = MaterialTheme.motionScheme,
    )

    @Composable
    fun <T> fastEffectsSpec(
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> = fastEffectsSpec(
        role = role,
        expressiveScheme = MaterialTheme.motionScheme,
    )

    @Composable
    fun <T> slowEffectsSpec(
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> = slowEffectsSpec(
        role = role,
        expressiveScheme = MaterialTheme.motionScheme,
    )

    @Composable
    fun <T> spatialSpring(): FiniteAnimationSpec<T> = defaultSpatialSpec()

    /**
     * The default spatial spring for a value whose unit isn't the pixel Compose assumes (its own threshold is 0.01):
     * it ends once what is left of the move is under [visibilityThreshold], neither before nor long after.
     */
    @Composable
    fun <T> spatialSpring(
        visibilityThreshold: T,
        role: YoinMotionRole = LocalYoinMotionRole.current,
    ): FiniteAnimationSpec<T> {
        val spec = defaultSpatialSpec<T>(role)
        return if (spec is SpringSpec) spring(spec.dampingRatio, spec.stiffness, visibilityThreshold) else spec
    }

    @Composable
    fun <T> effectsSpring(): FiniteAnimationSpec<T> = defaultEffectsSpec()

    fun artworkDissolveSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = ArtworkDissolveStiffness,
        visibilityThreshold = .005f,
    )

    /** Song recognition's springs (YoinTokens.Motion.recognition*): critically damped and slow, on purpose. */
    fun recognitionGatherSpring(): FiniteAnimationSpec<Float> = recognitionSpring(YoinTokens.Motion.recognitionGather)

    fun recognitionCircleSpring(): FiniteAnimationSpec<Float> = recognitionSpring(YoinTokens.Motion.recognitionCircle)

    fun recognitionSettleSpring(): FiniteAnimationSpec<Float> = recognitionSpring(YoinTokens.Motion.recognitionSettle)

    fun <T> recognitionRowSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> = spring(
        dampingRatio = YoinTokens.Motion.recognitionRow.damping.toFloat(),
        stiffness = YoinTokens.Motion.recognitionRow.stiffness.toFloat(),
        visibilityThreshold = visibilityThreshold,
    )

    /** A found cover breaking back into the sheet (重试): a little quicker than it gathered, still no bounce. */
    fun recognitionUngatherSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = RecognitionUngatherStiffness,
        visibilityThreshold = .002f,
    )

    /** The microphone's level, smoothed for the listening mark (critically damped: it never jitters). */
    fun recognitionLevelSpring(stiffness: Float): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = stiffness,
    )

    /** Lazy list items' own default placement (Modifier.animateItem's), for a list that sometimes overrides it. */
    fun <T> itemPlacementSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> = spring(
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = visibilityThreshold,
    )

    private const val RecognitionUngatherStiffness = 30f

    private fun recognitionSpring(token: YoinTokens.Motion.Spring): FiniteAnimationSpec<Float> = spring(
        dampingRatio = token.damping.toFloat(),
        stiffness = token.stiffness.toFloat(),
        visibilityThreshold = .002f,
    )

    @Composable
    fun <T> slowSpatialSpring(): FiniteAnimationSpec<T> = slowSpatialSpec()

    @Composable
    fun <T> stiffSpatialSpring(): FiniteAnimationSpec<T> = fastSpatialSpec()

    fun <T> predictiveBackSettleSpring(): FiniteAnimationSpec<T> = predictiveBackSpring()

    /**
     * Single spring that drives the Now Playing stage reshape (Compact↔Expanded
     * detail fraction) for both tap-driven changes and gesture-release settles.
     * Fast and near-critical: no overshoot (so the cover-flight handoff is
     * stable) and quick enough that a released back gesture continues smoothly
     * instead of snapping.
     */
    fun <T> stageSettleSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = StageSettleDamping,
        stiffness = StageSettleStiffness,
    )

    /**
     * The Home edit mode kick (the wiggle's impulse). Role-free and
     * underdamped on purpose: it rings out in about 0.8s. Its threshold is
     * on the spring itself, in normalised kick units.
     */
    fun homeEditKickSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = HomeEditKickDamping,
        stiffness = HomeEditKickStiffness,
        visibilityThreshold = HomeEditKickThreshold,
    )

    /**
     * Lyric translations unrolling under their lines (owner 2026-11-16: soft,
     * like a plucked string). Slower than the default spatial spring and
     * almost without overshoot, so a page of lines opening one after another
     * reads as one gentle wave rather than a row of snaps.
     */
    fun <T> translationUnrollSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = TranslationUnrollDamping,
        stiffness = TranslationUnrollStiffness,
    )

    /**
     * Settings › Smart assist's header: the doodle turning into an assist's own UI and back (a ribbon
     * straightening into a card, a sheet flattening into lyrics). Critically damped and slow, about a second,
     * so the change of shape itself is seen rather than a swap.
     */
    fun assistMorphSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = AssistMorphStiffness,
    )

    /** The translation text's alpha: a little slower than its row's growth. */
    fun <T> translationFadeSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = TranslationFadeStiffness,
    )

    /**
     * The AI About's reveal front (AboutMotion in ui/component/AboutGenerating.kt): critically damped and
     * slower than the effects scheme, because the text coming in is read, not flashed.
     */
    fun aboutRevealSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = AboutRevealStiffness,
    )

    private const val AboutRevealStiffness = 100f

    /**
     * All Memories' fold hint arming (YOI-96): a kick on a loose spatial spring that overshoots once and
     * settles, so the hint pops as the pull crosses the point where letting go folds the deck.
     */
    fun memoryFoldHintPopSpring(): FiniteAnimationSpec<Float> = spring(
        dampingRatio = MemoryFoldHintPopDamping,
        stiffness = Spring.StiffnessMedium,
    )

    private const val MemoryFoldHintPopDamping = 0.6f

    /** Lyric row translation unrolling downward from the line above it. */
    fun translationEnter(): EnterTransition = composeExpandVertically(
        animationSpec = translationUnrollSpring(),
        expandFrom = Alignment.Top,
    ) + composeSlideInVertically(
        animationSpec = translationUnrollSpring(),
        initialOffsetY = { -it / 2 },
    ) + composeFadeIn(animationSpec = translationFadeSpring())

    /** Lyric row translation folding back into the line above it. */
    fun translationExit(): ExitTransition = composeShrinkVertically(
        animationSpec = translationUnrollSpring(),
        shrinkTowards = Alignment.Top,
    ) + composeSlideOutVertically(
        animationSpec = translationUnrollSpring(),
        targetOffsetY = { -it / 2 },
    ) + composeFadeOut(animationSpec = translationUnrollSpring())

    private const val TranslationUnrollDamping = 0.92f
    private const val TranslationUnrollStiffness = 170f
    private const val TranslationFadeStiffness = 120f

    /**
     * The landing mascot's own springs (role-free: it is a character, not a
     * surface). Land = the fins flying into the mark; gesture = a wave, a nod,
     * a cheer; hop = the vertical kick of a nod or a cheer; shake = the head
     * ringing out a "no".
     */
    fun mascotLandSpring(): FiniteAnimationSpec<Float> = spring(MascotLandDamping, MascotLandStiffness)

    fun mascotGestureSpring(): FiniteAnimationSpec<Float> = spring(MascotGestureDamping, MascotGestureStiffness)

    fun mascotHopSpring(): FiniteAnimationSpec<Float> = spring(MascotHopDamping, MascotHopStiffness)

    fun mascotShakeSpring(): FiniteAnimationSpec<Float> = spring(MascotShakeDamping, MascotShakeStiffness)

    /** Home's cold-start mark: each arm springing open, with a little overshoot. Role-free, like the mascot's. */
    fun homeIntroBloomSpring(): FiniteAnimationSpec<Float> = spring(HomeIntroBloomDamping, HomeIntroBloomStiffness)

    private const val HomeIntroBloomDamping = 0.55f
    private const val HomeIntroBloomStiffness = 260f

    private val MascotLandDamping = YoinTokens.Motion.mascotLand.damping.toFloat()
    private val MascotLandStiffness = YoinTokens.Motion.mascotLand.stiffness.toFloat()
    private val MascotGestureDamping = YoinTokens.Motion.mascotGesture.damping.toFloat()
    private val MascotGestureStiffness = YoinTokens.Motion.mascotGesture.stiffness.toFloat()
    private val MascotHopDamping = YoinTokens.Motion.mascotHop.damping.toFloat()
    private val MascotHopStiffness = YoinTokens.Motion.mascotHop.stiffness.toFloat()
    private val MascotShakeDamping = YoinTokens.Motion.mascotShake.damping.toFloat()
    private val MascotShakeStiffness = YoinTokens.Motion.mascotShake.stiffness.toFloat()

    fun fadeIn(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
    ): EnterTransition = composeFadeIn(
        animationSpec = effectsSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
    )

    fun fadeOut(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
    ): ExitTransition = composeFadeOut(
        animationSpec = effectsSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
    )

    /**
     * One text after the other in the same place, in a crossfade's [durationMillis]: never both to be read at once.
     *
     * Both run the whole time, one from 1 to -1 and the other from -1 to 1, and below 0 nothing is drawn. So the
     * order holds without a delay, which a swap turned back half-way would lose. The curve is steep in the middle:
     * next to no time with neither.
     *
     * Turned back, Compose gives the two different springs, so they may touch for a frame, both faint. Where that
     * happens a lot: [com.gpo.yoin.ui.component.takesTurns].
     */
    fun outThenIn(durationMillis: Int): ContentTransform = ContentTransform(
        targetContentEnter = composeFadeIn(handOverSpec(durationMillis), initialAlpha = -1f),
        initialContentExit = composeFadeOut(handOverSpec(durationMillis), targetAlpha = -1f),
        sizeTransform = null,
    )

    /** [outThenIn]'s curve on a value of one's own, from 1 (there) to -1 (gone) or back. */
    fun handOverSpec(durationMillis: Int): FiniteAnimationSpec<Float> = tween(durationMillis, easing = HandOverEasing)

    /** Leaves slowly, arrives slowly and is at the half exactly half-way. */
    private val HandOverEasing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)

    fun slideInHorizontally(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        initialOffsetX: (Int) -> Int,
    ): EnterTransition = composeSlideInHorizontally(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        initialOffsetX = initialOffsetX,
    )

    fun slideOutHorizontally(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        targetOffsetX: (Int) -> Int,
    ): ExitTransition = composeSlideOutHorizontally(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        targetOffsetX = targetOffsetX,
    )

    fun slideInVertically(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        initialOffsetY: (Int) -> Int,
    ): EnterTransition = composeSlideInVertically(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        initialOffsetY = initialOffsetY,
    )

    fun slideOutVertically(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        targetOffsetY: (Int) -> Int,
    ): ExitTransition = composeSlideOutVertically(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        targetOffsetY = targetOffsetY,
    )

    fun scaleIn(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        initialScale: Float,
        transformOrigin: TransformOrigin = TransformOrigin.Center,
    ): EnterTransition = composeScaleIn(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        initialScale = initialScale,
        transformOrigin = transformOrigin,
    )

    fun scaleOut(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        targetScale: Float,
        transformOrigin: TransformOrigin = TransformOrigin.Center,
    ): ExitTransition = composeScaleOut(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        targetScale = targetScale,
        transformOrigin = transformOrigin,
    )

    // [expandFrom] / [shrinkTowards]: the edge the content stays pinned to
    // while the clip opens or closes (Compose's End by default). Start-anchored
    // content passes Start to unfold in place, in reading order.
    fun expandHorizontally(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        expandFrom: Alignment.Horizontal = Alignment.End,
        clip: Boolean = true,
    ): EnterTransition = composeExpandHorizontally(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        expandFrom = expandFrom,
        clip = clip,
    )

    fun shrinkHorizontally(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        shrinkTowards: Alignment.Horizontal = Alignment.End,
        clip: Boolean = true,
    ): ExitTransition = composeShrinkHorizontally(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        shrinkTowards = shrinkTowards,
        clip = clip,
    )

    // The same clip on the vertical axis: content pinned to [expandFrom] / [shrinkTowards] (the top by
    // default, so a row opening under a header unfolds downward). [clip] false: only the room opens.
    fun expandVertically(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        expandFrom: Alignment.Vertical = Alignment.Top,
        clip: Boolean = true,
    ): EnterTransition = composeExpandVertically(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        expandFrom = expandFrom,
        clip = clip,
    )

    fun shrinkVertically(
        role: YoinMotionRole,
        speed: YoinMotionSpeed = YoinMotionSpeed.Default,
        expressiveScheme: MotionScheme = expressiveMotionScheme,
        shrinkTowards: Alignment.Vertical = Alignment.Top,
    ): ExitTransition = composeShrinkVertically(
        animationSpec = spatialSpecForScheme(
            scheme = resolveScheme(role, expressiveScheme, standardMotionScheme),
            speed = speed,
        ),
        shrinkTowards = shrinkTowards,
    )

    /**
     * Content filling in place, its container's size and place fixed (YOI-99: a Share elsewhere tile's result
     * replacing its skeleton): a short cross-fade on the standard curve. [reduced] (the reduced profile, or the
     * system's "remove animations"): a plain swap.
     */
    fun fillInPlace(reduced: Boolean): androidx.compose.animation.ContentTransform =
        androidx.compose.animation.ContentTransform(
            targetContentEnter = if (reduced) EnterTransition.None else composeFadeIn(animationSpec = fillInPlaceSpec()),
            initialContentExit = if (reduced) ExitTransition.None else composeFadeOut(animationSpec = fillInPlaceSpec()),
            sizeTransform = null,
        )

    /** [fillInPlace]'s timing, for what fades beside it. */
    fun <T> fillInPlaceSpec(reduced: Boolean = false): FiniteAnimationSpec<T> =
        if (reduced) snap() else tween(durationMillis = FILL_IN_PLACE_MS, easing = StandardEasing)

    /**
     * One state of a sheet or panel giving way to another in the same place (searching, nothing, results), each of
     * its own height: the leaving one fades out and then the next one in ([outThenIn]: one's words are not read over
     * the other's), while the height goes from one to the other
     * on one spring, with no bounce. An answer that comes half-way turns the same spring.
     *
     * The content draws only from the state it is handed, and the one that goes wears [com.gpo.yoin.ui.component.leaving]:
     * whatever it reads from outside changes under it while it fades.
     *
     * [heightAtOnce]: only the fades (motion reduced, or the sheet itself still moving). [clip] false where the taller
     * one may reach past the height taken at once. [samePlates]: both are the same rows of plates (a skeleton and its
     * results), so the next one comes in over the other, which goes once it is covered: the plates never dim.
     */
    fun stateSwap(heightAtOnce: Boolean, clip: Boolean = true, samePlates: Boolean = false): ContentTransform {
        val half = STATE_SWAP_MS / 2
        val fades = outThenIn(STATE_SWAP_MS)
        return ContentTransform(
            targetContentEnter = if (samePlates) composeFadeIn(tween(half)) else fades.targetContentEnter,
            initialContentExit = if (samePlates) composeFadeOut(tween(half, delayMillis = half)) else fades.initialContentExit,
            sizeTransform = SizeTransform(clip = clip) { _, _ ->
                if (heightAtOnce) snap() else spatialSpecForScheme(standardMotionScheme, YoinMotionSpeed.Default)
            },
        )
    }

    /**
     * What stands on the plates of a [stateSwap] with samePlates (`animateEnterExit`): gone before the next one's
     * comes, so neither is read over the other. Its exit is also a whole row's that the next state has no plate for.
     */
    fun plateContentSwap(): ContentTransform = outThenIn(STATE_SWAP_MS)

    /** Two halves, one for each: over before the height is there. */
    private const val STATE_SWAP_MS = 180

    /** ~200–250 ms (owner 2026-12-16); iOS ShareTile.fillDuration and HarmonyOS MotionTokens mirror it. */
    const val FILL_IN_PLACE_MS = 220

    /** Material's standard easing curve. */
    private val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    // Inert NavDisplay specs — the shell's own NavDisplay holds the single
    // Shell route and never pushes/pops; detail pages are Activities or, on a
    // Wide window, the detail column's own NavDisplay (crossActivity* below).
    val navHostStableEnter: EnterTransition = EnterTransition.None
    val navHostStableExit: ExitTransition = ExitTransition.None

    /**
     * The AOSP cross-activity open/close ride as Compose transitions (the
     * detail column's pushes and pops, predictive-back skill Pattern D): a
     * horizontal slide of [offsetPx] on the platform's EMPHASIZED curve over
     * [BackMotionTokens.PostCommitDurationMs]. Platform mimicry beats house
     * springs here on purpose — the window pages run the same tween.
     */
    fun crossActivitySlideIn(offsetPx: Int): EnterTransition = composeSlideInHorizontally(
        animationSpec = crossActivityRide(),
        initialOffsetX = { offsetPx },
    )

    fun crossActivitySlideOut(offsetPx: Int): ExitTransition = composeSlideOutHorizontally(
        animationSpec = crossActivityRide(),
        targetOffsetX = { offsetPx },
    )

    private fun <T> crossActivityRide(): FiniteAnimationSpec<T> = tween(
        durationMillis = BackMotionTokens.PostCommitDurationMs,
        easing = BackMotionTokens.EmphasizedEasing,
    )

    private fun <T> pageSlideSpring(visibilityThreshold: T? = null) = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 420f,
        visibilityThreshold = visibilityThreshold,
    )

    // Over once 2 px are left: its last tenth of a second was a hairline of the page beneath at the edge.
    private val nav3SlideSpring = pageSlideSpring(androidx.compose.ui.unit.IntOffset(2, 2))

    /**
     * A detail window's page leaving by the right edge ([com.gpo.yoin.ui.detail.DetailBackCollapseState]): the
     * ride a Navigation 3 pop takes, so a page closes the same way with "Slide page transitions" on or off. It
     * slows into its end like the opening's EMPHASIZED ride and never overshoots. That curve itself fits the
     * opening's 96dp but not a whole width: two thirds of it would be gone in the first three frames.
     */
    fun pageSlideOutSpring(): FiniteAnimationSpec<Float> = pageSlideSpring()

    /**
     * The detail column's back: the page on top leaves whole by the right edge on [pageSlideOutSpring]'s ride (a
     * detail window's page closes the same way) while the one beneath comes home from [beneathOffsetPx], where the
     * push left it.
     */
    fun columnPopTransform(beneathOffsetPx: Int): androidx.compose.animation.ContentTransform =
        crossActivitySlideIn(beneathOffsetPx) togetherWith
            composeSlideOutHorizontally(animationSpec = nav3SlideSpring) { fullWidth -> fullWidth }

    /** [columnPopTransform] under a finger: the page follows it 1:1, so the slide is linear over the seek. */
    fun columnPredictivePopTransform(beneathOffsetPx: Int): androidx.compose.animation.ContentTransform =
        crossActivitySlideIn(beneathOffsetPx) togetherWith
            composeSlideOutHorizontally(
                animationSpec = tween(
                    durationMillis = BackMotionTokens.PostCommitDurationMs,
                    easing = androidx.compose.animation.core.LinearEasing,
                ),
            ) { fullWidth -> fullWidth }

    private val nav3DimFadeSpec = tween<Float>(durationMillis = 280)

    /**
     * Navigation 3 horizontal push: incoming detail page slides in full width from the
     * trailing edge while the covered page shifts [underlayParallaxFraction] toward the
     * leading edge and dims softly to [underlayDimAlpha].
     */
    fun nav3SlidePushTransform(
        targetStackSize: Int,
        underlayParallaxFraction: Float,
        underlayDimAlpha: Float,
    ): androidx.compose.animation.ContentTransform = androidx.compose.animation.ContentTransform(
        targetContentEnter = composeSlideInHorizontally(animationSpec = nav3SlideSpring) { fullWidth -> fullWidth },
        initialContentExit = composeSlideOutHorizontally(animationSpec = nav3SlideSpring) { fullWidth ->
            -(fullWidth * underlayParallaxFraction).toInt()
        } + composeFadeOut(animationSpec = nav3DimFadeSpec, targetAlpha = underlayDimAlpha),
        targetContentZIndex = targetStackSize.coerceAtLeast(1).toFloat(),
    )

    /**
     * Navigation 3 programmatic / button pop: leaving detail page slides out full width
     * to the trailing edge while the revealed underlay returns from -[underlayParallaxFraction]
     * and brightens back from [underlayDimAlpha] to 100%.
     */
    fun nav3SlidePopTransform(
        targetStackSize: Int,
        underlayParallaxFraction: Float,
        underlayDimAlpha: Float,
    ): androidx.compose.animation.ContentTransform = androidx.compose.animation.ContentTransform(
        targetContentEnter = composeSlideInHorizontally(animationSpec = nav3SlideSpring) { fullWidth ->
            -(fullWidth * underlayParallaxFraction).toInt()
        } + composeFadeIn(animationSpec = nav3DimFadeSpec, initialAlpha = underlayDimAlpha),
        initialContentExit = composeSlideOutHorizontally(animationSpec = nav3SlideSpring) { fullWidth -> fullWidth },
        targetContentZIndex = targetStackSize.coerceAtLeast(1).toFloat(),
    )

    /**
     * Navigation 3 predictive back: linear 1:1 seeked version of [nav3SlidePopTransform]
     * so `SeekableTransitionState` tracks the finger directly from 0 -> 1, springs back
     * cleanly on mid-drag cancel, and completes smoothly on commit.
     */
    fun nav3SlidePredictivePopTransform(
        targetStackSize: Int,
        underlayParallaxFraction: Float,
        underlayDimAlpha: Float,
        durationMillis: Int,
    ): androidx.compose.animation.ContentTransform {
        val linearSlide = tween<androidx.compose.ui.unit.IntOffset>(
            durationMillis = durationMillis,
            easing = androidx.compose.animation.core.LinearEasing,
        )
        val linearFade = tween<Float>(
            durationMillis = durationMillis,
            easing = androidx.compose.animation.core.LinearEasing,
        )
        return androidx.compose.animation.ContentTransform(
            targetContentEnter = composeSlideInHorizontally(animationSpec = linearSlide) { fullWidth ->
                -(fullWidth * underlayParallaxFraction).toInt()
            } + composeFadeIn(animationSpec = linearFade, initialAlpha = underlayDimAlpha),
            initialContentExit = composeSlideOutHorizontally(animationSpec = linearSlide) { fullWidth -> fullWidth },
            targetContentZIndex = targetStackSize.coerceAtLeast(1).toFloat(),
        )
    }
}
