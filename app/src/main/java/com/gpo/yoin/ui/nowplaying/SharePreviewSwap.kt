package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.component.TakingTurns
import com.gpo.yoin.ui.component.takesTurns
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How long the share sheet's old card, thumbnails or words take to give way to the new ones. */
internal const val ShareSwapMillis = 200

/**
 * The share sheets' preview (the song's and the album's) in its fixed box: every tab, layout and format scales to
 * fit inside it, so the sheet never resizes (owner device check 2026-11-25). Another [target] reads as one card all
 * the way: a ground in the card's own colour takes the new size, corner and [ground] while the old words leave and
 * the new ones come on it. Each card fades with its own colour spread over the whole ground, so that where the ground
 * is larger than the card, the card's edge doesn't show in it. At rest there is no ground, only the image, drawn
 * through its export layer in [layers] and rounded only here (the PNG is a rectangle).
 */
@Composable
internal fun <K : Any> SharePreviewSwap(
    target: K,
    tone: ShareTone,
    ground: Color,
    format: (K) -> LyricsShareFormat,
    layers: MutableMap<K, GraphicsLayer>,
    maxHeight: Dp,
    maxScale: Float,
    label: String,
    image: @Composable (K, ShareTone, GraphicsLayer, Modifier) -> Unit,
) {
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val poseSpec = YoinMotion.defaultSpatialSpec<GroundPose>(role = YoinMotionRole.Standard)
    val colorSpec = YoinMotion.defaultEffectsSpec<Color>(role = YoinMotionRole.Standard)
    val corner = with(LocalDensity.current) {
        (if (format(target) == LyricsShareFormat.Story) YoinTokens.Shape.CARD.dp else YoinTokens.Shape.PANEL.dp).toPx()
    }
    val transition = updateTransition(target, label = label)
    val swap = remember { SwapGround(target, ground, corner) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(target, ground, corner, reduced) {
        if (reduced || (!swap.moving && swap.landed == target)) {
            swap.land(target, ground, corner)
            return@LaunchedEffect
        }
        val size = snapshotFlow { swap.sizes[target] }.filterNotNull().first()
        val to = GroundPose(size.width.toFloat(), size.height.toFloat(), corner)
        if (!swap.moving) {
            swap.pose.snapTo(swap.restPose() ?: to)
            swap.color.snapTo(swap.restColor)
            swap.moving = true
        }
        swap.from = swap.pose.value
        swap.to = to
        // In the preview's own scope: a pick half-way must find these still running, to take over their speed.
        scope.launch { swap.pose.animateTo(to, poseSpec) }
        val recolour = scope.launch { swap.color.animateTo(ground, colorSpec) }
        snapshotFlow { swap.pose.value.isAt(to) }.first { it }
        swap.pose.stop()
        recolour.join()
        snapshotFlow { transition.currentState == transition.targetState }.first { it }
        swap.land(target, ground, corner)
    }
    val path = remember { Path() }
    // Read in draw only.
    val swapping = { swap.moving || swap.landed != target || transition.currentState != transition.targetState }
    transition.AnimatedContent(
        transitionSpec = { TakingTurns },
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(maxHeight)
            .testTag(SharePreviewBoxTag)
            .drawWithContent {
                if (reduced || !swapping()) drawContent() else drawOnGround(swap, path)
            },
    ) { shown ->
        val layer = rememberGraphicsLayer()
        DisposableEffect(shown, layer) {
            layers[shown] = layer
            onDispose {
                if (layers[shown] === layer) layers.remove(shown)
                swap.sizes.remove(shown)
            }
        }
        // A tab picked without a tone of the listener's own brings its default: the card that leaves keeps the one it had.
        val held = remember { HeldLook(tone, ground) }
        if (shown == target) {
            held.tone = tone
            held.ground = ground
        }
        // Another tone on the way fades in the image (ShareImage); its colour around the image goes with it.
        val ownGround = animateColorAsState(held.ground, colorSpec, label = "shareCardGround")
        Box(
            modifier = takesTurns(ShareSwapMillis, reduced)
                .fillMaxSize()
                // Clipped to the ground by the box around it.
                .drawBehind { if (!reduced && swapping() && swap.shownPose() != null) drawRect(ownGround.value) },
            contentAlignment = Alignment.Center,
        ) {
            image(
                shown,
                held.tone,
                layer,
                Modifier
                    // A card wider than the ground is as narrow as it, and one that is still taller keeps its head on
                    // the ground's top edge: centred, it would lose it.
                    .graphicsLayer {
                        val pose = if (!reduced && swapping()) swap.shownPose() else null
                        val fit = if (pose == null || size.width <= 0f) 1f else (pose.width / size.width).coerceAtMost(1f)
                        scaleX = fit
                        scaleY = fit
                        translationY = if (pose == null) 0f else ((size.height * fit - pose.height) / 2f).coerceAtLeast(0f)
                    }
                    .clip(if (format(shown) == LyricsShareFormat.Story) YoinContainerShapes.Card else YoinContainerShapes.Panel)
                    .onSizeChanged { swap.sizes[shown] = it }
                    .scaleDownToFit(maxHeight = maxHeight, maxScale = maxScale)
                    .testTag(SharePreviewTag),
            )
        }
    }
}

private class HeldLook(var tone: ShareTone, var ground: Color)

/** The ground, and both cards clipped to it: a tall card that leaves never sticks out of a short one. */
private fun ContentDrawScope.drawOnGround(swap: SwapGround<*>, path: Path) {
    val pose = swap.shownPose()
    if (pose == null) {
        drawContent()
        return
    }
    val topLeft = Offset((size.width - pose.width) / 2f, (size.height - pose.height) / 2f)
    val radius = CornerRadius(pose.corner)
    drawRoundRect(
        color = if (swap.moving) swap.color.value else swap.restColor,
        topLeft = topLeft,
        size = Size(pose.width, pose.height),
        cornerRadius = radius,
    )
    // Circular corners, as every clip resized per frame.
    path.rewind()
    path.addRoundRect(RoundRect(Rect(topLeft, Size(pose.width, pose.height)), radius))
    clipPath(path) { this@drawOnGround.drawContent() }
}

/** The ground's size and corner (px); one spring moves all three, so they land together. */
internal data class GroundPose(val width: Float, val height: Float, val corner: Float) {
    fun isAt(to: GroundPose): Boolean =
        abs(width - to.width) < 0.5f && abs(height - to.height) < 0.5f && abs(corner - to.corner) < 0.5f

    /** This pose on its way [from] → [to], held at [to] where the spring would run past it. */
    fun stoppingAt(to: GroundPose, from: GroundPose): GroundPose = GroundPose(
        stop(width, from.width, to.width),
        stop(height, from.height, to.height),
        stop(corner, from.corner, to.corner),
    )

    private fun stop(value: Float, from: Float, to: Float): Float =
        if (to >= from) value.coerceAtMost(to) else value.coerceAtLeast(to)

    companion object {
        val Converter = TwoWayConverter<GroundPose, AnimationVector3D>(
            convertToVector = { AnimationVector3D(it.width, it.height, it.corner) },
            convertFromVector = { GroundPose(it.v1, it.v2, it.v3) },
        )
    }
}

/** What the ground knows between picks: the card it last [landed] on, and where it is while [moving]. */
@Stable
private class SwapGround<K : Any>(first: K, color: Color, corner: Float) {
    /** Each composed card's fitted size. */
    val sizes = mutableStateMapOf<K, IntSize>()
    var landed: K by mutableStateOf(first)
        private set
    var moving: Boolean by mutableStateOf(false)

    var restColor: Color = color
        private set
    private var restCorner: Float = corner

    val pose = Animatable(GroundPose(0f, 0f, corner), GroundPose.Converter)
    val color = Animatable(color)
    var from: GroundPose = pose.value
    var to: GroundPose = pose.value

    fun restPose(): GroundPose? = sizes[landed]?.let { GroundPose(it.width.toFloat(), it.height.toFloat(), restCorner) }

    /** Where the ground is drawn during a swap; null while no card has been measured. */
    fun shownPose(): GroundPose? = if (moving) pose.value.stoppingAt(to, from = from) else restPose()

    fun land(target: K, color: Color, corner: Float) {
        restColor = color
        restCorner = corner
        landed = target
        moving = false
    }
}
