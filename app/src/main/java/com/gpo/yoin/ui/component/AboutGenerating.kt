package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.MotionDurationScale
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.AskMarkPolygons
import com.gpo.yoin.ui.nowplaying.loadingIndicatorShapeFraction
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * The AI About's own motion (owner 51, 2026-11-28: "while About is being generated there should be a motion
 * of its own; whether it is still generating or suddenly appears afterwards, both feel off"). One spec for
 * every surface that writes an About and shows it: the album scrapbook's About card and its sheet, Now
 * Playing's About page and the collapsed About in the pager.
 *
 *  - Generating: the text's own footprint is already there, as placeholder lines in the generated text's
 *    tertiary ink with a slow light passing over them, and the header's mark is the M3 Expressive loading
 *    indicator (the Ask bar's morph, AskMark). Nothing is a spinner in a void.
 *  - Arriving: one front runs down the block (the text above it, the lines below), the height follows on the default
 *    spatial spring, and the text comes in top to bottom under a soft edge while rising [AboutMotion.Rise].
 *  - Leaving or changing state (failed, nothing known): a crossfade with the height on the spatial spring.
 *  - Reduced motion (battery saver, low RAM, "remove animations"): the lines stand still, and every change is
 *    a plain crossfade with the height snapping.
 *
 * Only the draw and layout phases read the running values (the shimmer's phase, the reveal's progress, the
 * presence fraction), so a frame of any of them never recomposes the card.
 */
object AboutMotion {
    /** One pass of the light across the placeholder lines. */
    const val ShimmerSweepMs = 1400

    /** The rest after each pass, so it reads as breathing, not as a progress bar. */
    const val ShimmerRestMs = 450

    /** The light's band, as a fraction of the block's width. */
    const val ShimmerBand = 0.55f

    /** The light leans by this much of its band per unit of height, so lower lines follow a beat behind. */
    const val ShimmerLean = 0.6f

    /** The placeholder lines' resting ink, and the light's peak on top of it (alphas of the ink). */
    const val LineAlpha = 0.16f
    const val ShimmerAlpha = 0.22f

    /** A placeholder line's thickness, as a fraction of the text's line height. */
    const val LineThickness = 0.5f

    /** Line lengths in order (the last of a block is always [LastLine]); a paragraph's ragged edge. */
    val LineLengths = floatArrayOf(1f, 0.93f, 0.97f, 0.9f, 0.95f, 0.88f, 0.96f)
    const val LastLine = 0.58f

    /** How far the arriving text rises while it comes in. */
    val Rise = 6.dp

    /**
     * How far the text rises as it takes over from the generate button's indicator ([AboutHandOff]): further than
     * [Rise], because it comes in over one small mark rather than over its own footprint.
     */
    val HandOffRise = 16.dp

    /** The soft edge of the reveal: about two lines of body text. */
    val RevealEdge = 44.dp

    /**
     * The reveal's progress: critically damped, ω = 10 rad/s with a [RevealKick], so a third of the block is in
     * by ~90 ms and the last line settles by ~600 ms whatever the block's height. An effect (it drives alpha), slower than the
     * effects scheme because it is read as reading, not as a flash.
     */
    val RevealSpring: FiniteAnimationSpec<Float> = YoinMotion.aboutRevealSpring()

    /**
     * The reveal starts already moving (progress per second), so the first line is there while the
     * placeholder is still letting go: no blank beat between the two.
     */
    const val RevealKick = 3f
}

/** Battery saver, low RAM or "remove animations" (all folded into AdaptiveReduced), or a zero duration scale. */
@Composable
internal fun rememberAboutReducedMotion(): Boolean {
    val profile = LocalMotionProfile.current
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor
    return profile == MotionProfile.AdaptiveReduced || scale == 0f
}

/**
 * Two sides of one block in one place, as tall as the one coming in ([secondLeads]: the second), so the height goes
 * straight to where it ends and doesn't step again when the other side leaves. While [settling] the height follows
 * on the spatial spring; at rest it is exactly the content's own, so a child growing on its own spring is not
 * chased by a second one. [clip] false lets a side that fades as a whole do so uncut.
 */
@Composable
private fun AboutSides(
    height: AboutSidesHeight,
    settling: Boolean,
    secondLeads: Boolean,
    clip: Boolean,
    modifier: Modifier,
    alignment: Alignment,
    first: (@Composable () -> Unit)?,
    second: (@Composable () -> Unit)?,
) {
    Layout(
        contents = listOf({ first?.invoke() }, { second?.invoke() }),
        modifier = modifier.then(if (settling && clip) Modifier.clipToBounds() else Modifier),
    ) { (firstM, secondM), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val a = firstM.firstOrNull()?.measure(loose)
        val b = secondM.firstOrNull()?.measure(loose)
        // The leading side joins a frame after the switch: until then the other still sets the height.
        val lead = (if (secondLeads) b ?: a else a ?: b)?.height ?: 0
        val width = constraints.constrainWidth(maxOf(a?.width ?: 0, b?.width ?: 0))
        val tall = constraints.constrainHeight(if (isLookingAhead) lead else height.at(lead, settling))
        if (!isLookingAhead) height.shown = tall
        layout(width, tall) {
            listOf(a, b).forEach { side ->
                if (side == null) return@forEach
                val at = alignment.align(IntSize(side.width, 0), IntSize(width, 0), layoutDirection)
                side.place(at.x, 0)
            }
        }
    }
}

@Composable
private fun rememberAboutSidesHeight(): AboutSidesHeight {
    val scope = rememberCoroutineScope()
    val height = remember(scope) { AboutSidesHeight(scope) }
    height.spec = YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard)
    return height
}

/** [AboutSides]' height: the content's own at rest, on its way from there to the leading side's while settling. */
private class AboutSidesHeight(private val scope: CoroutineScope) {
    lateinit var spec: FiniteAnimationSpec<Int>

    /** The height laid out last, for the draw phase: where a taller side is cut ([aboutRevealMask]). */
    var shown by mutableIntStateOf(Int.MAX_VALUE)
    private var rested = -1
    private var target = -1
    private var moving: Animatable<Int, *>? = null

    /** The height to lay out this time, asked for while measuring. */
    fun at(lead: Int, settling: Boolean): Int {
        val running = moving
        if (rested < 0 || (!settling && running?.isRunning != true)) {
            rested = lead
            target = lead
            moving = null
            return lead
        }
        val now = running ?: Animatable(rested, Int.VectorConverter).also { moving = it }
        if (target != lead) {
            target = lead
            scope.launch { now.animateTo(lead, spec) }
        }
        return now.value.coerceAtLeast(0)
    }
}

/**
 * The shared generating → revealed switch. While [generating], [placeholder] holds the place (usually
 * [AboutPlaceholderLines] sized like the text to come); when it turns false [content] takes over from the
 * top down: one front runs down the block, the text drawing in above it (rising [AboutMotion.Rise]) and
 * the shimmering lines giving way below it, so there is never a blank beat between them. Going back to
 * writing (regenerate) runs the same front back up. The block's height follows on the spatial spring, to that of
 * the side coming in; a side taller than that ends in the same soft edge, never in a cut through its text.
 * Content that is already there the first time this composes (a cached About) just shows.
 * Reduced motion: a plain crossfade, the height snapping.
 */
@Composable
fun AboutReveal(
    generating: Boolean,
    placeholder: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit,
) {
    if (rememberAboutReducedMotion()) {
        AnimatedContent(
            targetState = generating,
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(YoinMotionRole.Standard) using SizeTransform(clip = false) { _, _ -> snap() }
            },
            contentAlignment = contentAlignment,
            modifier = modifier,
            label = "aboutRevealReduced",
        ) { busy -> if (busy) placeholder() else content() }
        return
    }
    // 1: the content all there and the placeholder gone; 0: the other way round.
    val front = remember { Animatable(if (generating) 0f else 1f) }
    // Each side stays composed while the front still shows part of it.
    var contentShown by remember { mutableStateOf(!generating) }
    var placeholderShown by remember { mutableStateOf(generating) }
    LaunchedEffect(generating) {
        if (generating) {
            placeholderShown = true
            front.animateTo(0f, AboutMotion.RevealSpring)
            contentShown = false
        } else {
            contentShown = true
            front.animateTo(1f, AboutMotion.RevealSpring, initialVelocity = AboutMotion.RevealKick)
            placeholderShown = false
        }
    }
    val height = rememberAboutSidesHeight()
    // Nothing laid out yet: the side's own height.
    val shown: (Float) -> Float = remember(height) {
        { own -> if (height.shown == Int.MAX_VALUE) own else height.shown.toFloat() }
    }
    AboutSides(
        height = height,
        settling = generating || placeholderShown,
        secondLeads = generating,
        clip = true,
        modifier = modifier,
        alignment = contentAlignment,
        first = if (contentShown) {
            { Box(modifier = Modifier.aboutRevealMask(front, content = true, shown = shown)) { content() } }
        } else {
            null
        },
        second = if (placeholderShown) {
            { Box(modifier = Modifier.aboutRevealMask(front, content = false, shown = shown)) { placeholder() } }
        } else {
            null
        },
    )
}

/**
 * The front itself (read in the layer and draw phases only): above it [content] shows and the placeholder
 * doesn't, under a soft edge ([AboutMotion.RevealEdge]); the content rises [AboutMotion.Rise] as it comes.
 * The mask gets a layer of its own only while the front is moving.
 *
 * [shown]: the height the block shows right now, given this side's own (null: this side's own). The front runs down
 * that height, so for two sides of one block it is the same line: one goes out where the other comes in, however
 * much taller either is. What reaches past the block goes out in a soft edge there, which opens as soon as the block gets
 * shorter than this side.
 */
@Composable
internal fun Modifier.aboutRevealMask(
    front: Animatable<Float, *>,
    content: Boolean,
    shown: ((Float) -> Float)? = null,
): Modifier {
    val density = LocalDensity.current
    val edge = with(density) { AboutMotion.RevealEdge.toPx() }
    val rise = with(density) { AboutMotion.Rise.toPx() }
    return this
        .graphicsLayer { if (content) translationY = (1f - front.value.coerceIn(0f, 1f)) * rise }
        .drawWithContent {
            val p = front.value
            val landed = p >= 1f || p <= 0f
            val block = shown?.invoke(size.height) ?: size.height
            val below = (size.height - block).coerceAtLeast(0f)
            // At rest one side is all there and the other is about to leave composition.
            if (landed && (p >= 1f) != content) return@drawWithContent
            if (landed && below == 0f) {
                drawContent()
                return@drawWithContent
            }
            // The rising text is drawn that much lower than it stands.
            val lowered = if (content) (1f - p.coerceIn(0f, 1f)) * rise else 0f
            // Its own layer, so the mask touches nothing but this block (a parent's edge fade, the other side).
            drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
            drawContent()
            val y = p * (block + edge) - lowered
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (content) {
                        listOf(Color.Black, Color.Transparent)
                    } else {
                        listOf(Color.Transparent, Color.Black)
                    },
                    startY = y - edge,
                    endY = y,
                ),
                blendMode = BlendMode.DstIn,
            )
            if (below > 0f) {
                drawCutEdge(end = (block - lowered).coerceAtLeast(0f), below = below, edge = edge)
            }
            drawContext.canvas.restore()
        }
}

/** Fades what is in the current layer out towards [end], where the room for it stops; [below] is what doesn't fit. */
internal fun DrawScope.drawCutEdge(end: Float, below: Float, edge: Float) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.Black, Color.Transparent),
            startY = end - minOf(edge, below * CutEdgeGrowth),
            endY = end,
        ),
        blendMode = BlendMode.DstIn,
    )
}

/** The soft edge at the cut opens this much faster than the block closes, so it is there before the cut meets a line. */
private const val CutEdgeGrowth = 3f

/**
 * The generate button's hand-off (51, YOI-146: button → indicator → text as one sequence). While [written] is false
 * [offer] holds the place (the button, gathered into the indicator where it stood); once it turns true the indicator
 * lets go inside [offer] (it shrinks away) and the offer fades out on the effects spring, while [content] comes in
 * over it at the pace of reading (the reveal's [AboutMotion.RevealSpring]): fading in and settling up from
 * [AboutMotion.HandOffRise], the block's height following on the spatial spring. Going back runs the same the other way. Content already written the
 * first time this composes just shows. Reduced motion: a crossfade, the height snapping.
 */
@Composable
fun AboutHandOff(
    written: Boolean,
    offer: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reduced = rememberAboutReducedMotion()
    // 1: the offer gone ([out]), the content all there ([fade]) and settled ([arrive]).
    val out = remember { Animatable(if (written) 1f else 0f) }
    val fade = remember { Animatable(if (written) 1f else 0f) }
    val arrive = remember { Animatable(if (written) 1f else 0f) }
    // Each side stays composed while it still shows.
    var contentShown by remember { mutableStateOf(written) }
    var offerShown by remember { mutableStateOf(!written) }
    val effects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
    LaunchedEffect(written, reduced) {
        val target = if (written) 1f else 0f
        if (written) contentShown = true else offerShown = true
        if (reduced) {
            arrive.snapTo(target)
            coroutineScope {
                launch { out.animateTo(target, effects) }
                fade.animateTo(target, effects)
            }
        } else {
            coroutineScope {
                launch { out.animateTo(target, effects) }
                launch { fade.animateTo(target, AboutMotion.RevealSpring) }
                arrive.animateTo(target, AboutMotion.RevealSpring)
            }
        }
        if (written) offerShown = false else contentShown = false
    }
    val density = LocalDensity.current
    val rise = with(density) { AboutMotion.HandOffRise.toPx() }
    AboutSides(
        height = rememberAboutSidesHeight(),
        settling = !reduced && (!written || offerShown),
        secondLeads = written,
        // The offer is as tall as the page with its mark in the middle: it fades where it stands, uncut.
        clip = false,
        modifier = modifier,
        alignment = Alignment.TopStart,
        first = if (offerShown) {
            { Box(modifier = Modifier.graphicsLayer { alpha = 1f - out.value.coerceIn(0f, 1f) }) { offer() } }
        } else {
            null
        },
        second = if (contentShown) {
            {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = fade.value.coerceIn(0f, 1f)
                        translationY = (1f - arrive.value) * rise
                    },
                ) { content() }
            }
        } else {
            null
        },
    )
}

/**
 * A piece arriving on or leaving a page (the scrapbook's About card when the AI starts on it, or when the
 * first try failed): its height grows from or folds to nothing on the spatial spring and it fades on the
 * effects spring, so whatever sits below moves instead of jumping. [visible] false folds it away and then
 * calls [onGone]. With [animateEnter] false a visible piece is simply there. Reduced motion: fades only.
 */
@Composable
internal fun Modifier.aboutPresence(
    visible: Boolean,
    animateEnter: Boolean,
    onGone: () -> Unit = {},
): Modifier {
    val reduced = rememberAboutReducedMotion()
    val fraction = remember { Animatable(if (animateEnter && visible) 0f else if (visible) 1f else 0f) }
    val alpha = remember { Animatable(fraction.value) }
    val spatial = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val effects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
    val target = if (visible) 1f else 0f
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(target, reduced) {
        if (reduced) {
            alpha.animateTo(target, effects)
            fraction.snapTo(target)
        } else {
            coroutineScope {
                launch { alpha.animateTo(target, effects) }
                fraction.animateTo(target, spatial)
            }
        }
        if (!visible) gone()
    }
    return this
        // The layer sits outside the layout below, so its bounds (and clip) are the growing height.
        .graphicsLayer {
            this.alpha = alpha.value.coerceIn(0f, 1f)
            // Cut to the growing height while it grows (what is under it must not show through); at rest
            // nothing is clipped, so the piece's tilt keeps its corners.
            clip = fraction.value < 1f
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val f = fraction.value.coerceIn(0f, 1f)
            val height = (placeable.height * f).roundToInt()
            layout(placeable.width, height) { placeable.placeRelative(0, 0) }
        }
}

/**
 * The text's footprint while the AI writes it: [lines] placeholder lines exactly as tall as [lines] lines of
 * [style] (an invisible text of that many lines sets the height), in [color] at [AboutMotion.LineAlpha],
 * with a slow light passing over them. [alignEnd] puts short lines against the end edge (a receipt's value).
 * TalkBack reads "<AI> is writing…".
 */
@Composable
fun AboutPlaceholderLines(
    lines: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    lengths: FloatArray? = null,
    alignEnd: Boolean = false,
) {
    val description = aiString(R.string.ai_writing)
    val reduced = rememberAboutReducedMotion()
    val shared = LocalAboutShimmer.current
    val sweep = when {
        reduced -> null
        shared != null -> shared
        else -> rememberAboutShimmerPhase()
    }
    Box(
        modifier = modifier
            // Lengths are shares of the width it is given: it always takes all of it.
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .drawWithCache {
                val lineHeight = size.height / lines
                val thickness = lineHeight * AboutMotion.LineThickness
                val path = Path()
                for (i in 0 until lines) {
                    val share = when {
                        lengths != null -> lengths[i % lengths.size]
                        i == lines - 1 && lines > 1 -> AboutMotion.LastLine
                        else -> AboutMotion.LineLengths[i % AboutMotion.LineLengths.size]
                    }
                    val width = size.width * share
                    val left = if (alignEnd) size.width - width else 0f
                    val top = lineHeight * i + (lineHeight - thickness) / 2f
                    path.addRoundRect(
                        RoundRect(left, top, left + width, top + thickness, CornerRadius(thickness / 2f)),
                    )
                }
                val base = color.copy(alpha = color.alpha * AboutMotion.LineAlpha)
                val band = size.width * AboutMotion.ShimmerBand
                val light = color.copy(alpha = color.alpha * AboutMotion.ShimmerAlpha)
                // Drawn from 0; each frame only translates it.
                val brush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, light, Color.Transparent),
                    start = Offset(0f, 0f),
                    end = Offset(band, band * AboutMotion.ShimmerLean),
                )
                onDrawBehind {
                    drawPath(path, base)
                    val phase = sweep?.value ?: return@onDrawBehind
                    // From fully before the start edge to fully past the end edge, leaning lines included.
                    val travel = size.width + band * 2f + size.height / AboutMotion.ShimmerLean
                    val x = -band * 2f - size.height / AboutMotion.ShimmerLean + travel * phase
                    clipPath(path) {
                        translate(left = x) {
                            drawRect(brush = brush, topLeft = Offset(-x, 0f), size = Size(size.width, size.height))
                        }
                    }
                }
            },
    ) {
        // Sets the height: exactly [lines] lines of the real style.
        Text(
            text = "",
            style = style,
            color = Color.Transparent,
            minLines = lines,
            maxLines = lines,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** One light for a whole placeholder ([ProvideAboutShimmer]): its blocks pass it on in step, on one clock. */
private val LocalAboutShimmer = compositionLocalOf<State<Float>?> { null }

/** Placeholder blocks inside [content] share one shimmer clock instead of running one each. */
@Composable
fun ProvideAboutShimmer(content: @Composable () -> Unit) {
    val phase = if (rememberAboutReducedMotion()) null else rememberAboutShimmerPhase()
    CompositionLocalProvider(LocalAboutShimmer provides phase, content = content)
}

/** The light's position, 0 → 1 per pass, with [AboutMotion.ShimmerRestMs] of rest between passes. */
@Composable
private fun rememberAboutShimmerPhase(): State<Float> =
    rememberInfiniteTransition(label = "aboutShimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = AboutMotion.ShimmerSweepMs,
                delayMillis = AboutMotion.ShimmerRestMs,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "aboutShimmerPhase",
    )

/**
 * The header's mark while the AI writes: the Ask bar's M3 Expressive loading indicator (AskMark's morph,
 * Circle → Soft burst → Cookie → …) in [color], its shapes drawn at [size]; [idle] (the ✦) when it is done,
 * crossfading on the effects spring. Reduced motion keeps [idle] throughout.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AboutWorkingMark(
    working: Boolean,
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    idle: @Composable () -> Unit,
) {
    val reduced = rememberAboutReducedMotion()
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = working && !reduced,
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(YoinMotionRole.Standard) using null
            },
            contentAlignment = Alignment.Center,
            label = "aboutWorkingMark",
        ) { busy ->
            if (busy) {
                LoadingIndicator(
                    color = color,
                    polygons = AskMarkPolygons,
                    // Unbounded: the indicator's box is larger than the shapes it draws.
                    modifier = Modifier
                        .wrapContentSize(unbounded = true)
                        .size(size / loadingIndicatorShapeFraction(AskMarkPolygons)),
                )
            } else {
                idle()
            }
        }
    }
}

// ── Previews ────────────────────────────────────────────────────────────

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AboutRevealWritingPreview() {
    YoinTheme {
        AboutRevealPreviewCard(generating = true)
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AboutRevealWrittenPreview() {
    YoinTheme {
        AboutRevealPreviewCard(generating = false)
    }
}

@Composable
private fun AboutRevealPreviewCard(generating: Boolean) {
    val style = MaterialTheme.typography.bodyMedium
    val ink = MaterialTheme.colorScheme.onTertiaryContainer
    Column(
        modifier = Modifier
            .padding(16.dp)
            .background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.large)
            .padding(16.dp),
    ) {
        AboutWorkingMark(working = generating, color = ink, size = 16.dp) {
            Box(Modifier.size(12.dp).background(ink, CircleShape))
        }
        AboutReveal(
            generating = generating,
            placeholder = { AboutPlaceholderLines(lines = 4, style = style, color = ink) },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text(
                text = "A quiet record made in an old seaside inn, its rooms turned into a studio for two months.",
                style = style,
                color = ink,
            )
        }
    }
}
