package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.gpo.yoin.ui.component.LocalSkipStagedReveal
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.voteHighFrameRate
import com.gpo.yoin.ui.navigation.back.BackMotionTokens
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * The page's hero cover, as the zoom sees it: where it rests (so the zoom can carry
 * the card's cover onto it) and the card's cover model (so it shows the picture the
 * card already had while its own, larger one loads — no blank cover mid-zoom).
 *
 * A hero laid out where it shows takes [anchor]; one placed by its own layer
 * (AlbumFlyingCover) reports [reportCoordinates] + [reportRect] instead.
 */
@Stable
internal class DetailZoomHero(val seed: DetailZoomSeed?) {
    /** The card's cover: the hero shows it at once while its own loads. */
    val placeholderModel: String? get() = seed?.coverModel

    internal var coordinates: LayoutCoordinates? = null
        private set
    internal var localRect: Rect? = null
        private set
    internal var seedCoordinates: LayoutCoordinates? = null
        private set

    val anchor: Modifier = Modifier.onPlaced { placed ->
        coordinates = placed
        localRect = Rect(Offset.Zero, placed.size.toSize())
    }

    /** The loading page's stand-in cover (DetailZoomSeedHero); the real hero wins once it is up. */
    val seedAnchor: Modifier = Modifier.onPlaced { placed -> seedCoordinates = placed }

    fun reportCoordinates(placed: LayoutCoordinates) {
        coordinates = placed
    }

    fun reportRect(rect: Rect) {
        localRect = rect
    }
}

/** The zooming page's hero, for the detail screens' hero covers; null outside a zoom page. */
internal val LocalDetailZoomHero = staticCompositionLocalOf<DetailZoomHero?> { null }

/**
 * A full-screen detail entry that can zoom out of (and back into) the card it was
 * opened from — iOS `.navigationTransition(.zoom(sourceID:in:))` on Navigation 3.
 *
 * The motion is ONE value: the zoom progress, an animation on the entry's own
 * enter/exit transition (`LocalNavAnimatedContentScope`). NavDisplay owns the
 * transition, so the push (spring), the button / arrow back (the same spring) and
 * the system's predictive back (NavDisplay seeks the transition with the gesture;
 * linear, 1:1 with the finger; cancel seeks home, commit plays the rest) all move
 * the page through the same frames ([DetailZoomGeometry]). Everything is read in
 * layout / draw: a zoom frame recomposes nothing.
 *
 * Without [zoomKey] (a page opened without a card) this is just [content].
 */
@Composable
internal fun DetailZoomPage(zoomKey: String?, content: @Composable () -> Unit) {
    val controller = LocalDetailZoom.current
    if (zoomKey == null || controller == null) {
        content()
        return
    }
    val transition = LocalNavAnimatedContentScope.current.transition
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val density = LocalDensity.current
    val hero = remember(zoomKey, controller) { DetailZoomHero(controller.seed(zoomKey)) }
    val state = remember(zoomKey, controller) { DetailZoomPageState(zoomKey, controller, hero) }
    SideEffect {
        state.reduced = reduced
        state.density = density
    }
    // Whether THIS transition is this page's zoom (pushed from / popped to its card) —
    // decided once per direction, as the transition spec that drives it is.
    val zooms = remember(transition.targetState) { controller.transitionKey == zoomKey }
    val spring: FiniteAnimationSpec<Float> = YoinMotion.slowSpatialSpec(role = YoinMotionRole.Standard)
    val progress = transition.animateFloat(
        transitionSpec = {
            if (controller.predictiveBack) {
                tween(DetailZoomTokens.PredictiveDurationMs, easing = LinearEasing)
            } else {
                spring
            }
        },
        label = "detailZoom",
    ) { target -> if (target == EnterExitState.Visible || !zooms) 1f else 0f }
    val entering = transition.targetState == EnterExitState.Visible
    SideEffect { state.entering = entering }

    DisposableEffect(controller, zoomKey, reduced) {
        controller.attachPage(zoomKey)
        // The card hides while its page is up (the page draws the card's picture);
        // a crossfade (reduced motion) leaves it where it is.
        controller.setPresented(zoomKey, !reduced)
        onDispose { controller.detachPage(zoomKey) }
    }
    val moving by remember { derivedStateOf { progress.value < 1f } }

    CompositionLocalProvider(
        LocalDetailZoomHero provides hero,
        // The zoom is the page's entrance: the hero's staged grow-in would fight it.
        LocalSkipStagedReveal provides true,
    ) {
        Box(modifier = Modifier.fillMaxSize().voteHighFrameRate(moving)) {
            // The page beneath dims as this one grows over it.
            Spacer(
                modifier = Modifier.matchParentSize().drawBehind {
                    val alpha = state.frame(progress.value).scrimAlpha
                    if (alpha > 0f) drawRect(Color.Black, alpha = alpha)
                },
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onPlaced { state.outer = it }
                    .graphicsLayer { state.applyPage(this, progress.value) }
                    .onPlaced { state.inner = it },
            ) {
                content()
            }
            // The card's own picture, over the page while it is still (or again) card-sized.
            Spacer(
                modifier = Modifier.matchParentSize().drawBehind { state.drawSnapshot(this, progress.value) },
            )
        }
    }
}

/** The page's half of a zoom: its geometry, latched per transition. Read in layout / draw only. */
internal class DetailZoomPageState(
    private val key: String,
    private val controller: DetailZoomController,
    private val hero: DetailZoomHero,
) {
    var outer: LayoutCoordinates? = null
    var inner: LayoutCoordinates? = null
    var reduced: Boolean = false
    var entering: Boolean = true
    var density: Density? = null

    private enum class Mode { Undecided, Source, Fallback }

    private var mode = Mode.Undecided
    private var lastSource: DetailZoomSourceRects? = null
    private var undecidedFrames = 0

    // The hero the zoom flies to, held for the whole run: a loading page's stand-in cover
    // handing over to the real hero mid-zoom crossfades in place instead of moving the page.
    private var latchedAnchor: Rect? = null
    private var cachedT = Float.NaN
    private var cachedVersion = -1
    private var cachedFrame = DetailZoomFrame.Rest
    private val clipPath = Path()
    private val snapshotPaint = Paint()

    /** This frame's geometry (computed once per progress value; the three draws share it). */
    fun frame(t: Float): DetailZoomFrame {
        // A snapshot read: a card reporting in redraws a page that is waiting for it.
        val version = controller.sourceVersion
        if (t == cachedT && version == cachedVersion) return cachedFrame
        cachedVersion = version
        val frame = computeFrame(t)
        // A frame computed before the page box was placed is not kept: the draw in the
        // same frame computes it again with the page in place.
        cachedT = if (pageRect() != null) t else Float.NaN
        cachedFrame = frame
        return frame
    }

    private fun computeFrame(t: Float): DetailZoomFrame {
        controller.lastDrawnProgress = t.coerceAtMost(1f)
        controller.lastDrawnFromCard = false
        controller.lastDrawnOnHero = false
        if (t >= 1f) {
            // At rest: the next transition decides afresh.
            mode = Mode.Undecided
            undecidedFrames = 0
            lastSource = null
            latchedAnchor = null
            return DetailZoomFrame.Rest
        }
        if (reduced) return DetailZoomGeometry.reducedFrame(t)
        // Not placed yet (its very first frame): nothing to show it at.
        val page = pageRect() ?: return DetailZoomFrame.Rest.copy(alpha = 0f)
        val endCorner = density?.run { BackMotionTokens.PopPageCornerRadius.toPx() } ?: 0f
        val live = controller.source(key)?.rects()?.takeIf { DetailZoomGeometry.sourceUsable(it) }
        if (live != null) lastSource = live
        if (mode == Mode.Undecided) {
            undecidedFrames++
            // The card may still be measuring: the shell composes again as a pop starts, and a
            // list restores its scroll, so its card reports where it is a frame or two later.
            // Wait for it while a fade would barely have shown, then commit to the fade.
            val pastWindow = if (entering) {
                t > DetailZoomTokens.PushLatchProgress
            } else {
                t < DetailZoomTokens.PopLatchProgress
            }
            mode = when {
                live != null -> Mode.Source
                pastWindow && undecidedFrames > DetailZoomTokens.SourceGraceFrames -> Mode.Fallback
                else -> Mode.Undecided
            }
        }
        val source = if (mode == Mode.Source) live ?: lastSource else null
        controller.lastDrawnFromCard = source != null
        return if (source != null) {
            val anchor = latchedAnchor ?: heroRect(page)?.let { hero ->
                DetailZoomGeometry.anchorFor(page, hero).also { latchedAnchor = it }
            } ?: DetailZoomGeometry.anchorFor(page, null)
            controller.lastDrawnOnHero = latchedAnchor != null
            DetailZoomGeometry.zoomFrame(
                t = t,
                page = page,
                anchor = anchor,
                source = source,
                endCornerPx = endCorner,
            )
        } else {
            DetailZoomGeometry.fallbackFrame(t, page, endCorner)
        }
    }

    fun applyPage(scope: GraphicsLayerScope, t: Float) {
        val f = frame(t)
        scope.transformOrigin = TransformOrigin(0f, 0f)
        scope.scaleX = f.scale
        scope.scaleY = f.scale
        scope.translationX = f.translation.x
        scope.translationY = f.translation.y
        scope.alpha = f.alpha
        scope.clip = f.clips
        scope.shape = if (f.clips) ZoomClipShape(f.clip, f.clipCornerPx) else RectangleShape
    }

    fun drawSnapshot(scope: DrawScope, t: Float) {
        val f = frame(t)
        if (f.snapshotAlpha <= 0f) return
        val layer = controller.source(key)?.liveLayer() ?: return
        val clip = f.snapshotClip
        clipPath.reset()
        clipPath.addRoundRect(RoundRect(clip, CornerRadius(f.snapshotClipCornerPx)))
        snapshotPaint.alpha = f.snapshotAlpha
        with(scope) {
            clipPath(clipPath) {
                drawIntoCanvas { canvas -> canvas.saveLayer(clip, snapshotPaint) }
                translate(f.snapshotOffset.x, f.snapshotOffset.y) {
                    scale(f.snapshotScale, f.snapshotScale, pivot = Offset.Zero) {
                        drawLayer(layer)
                    }
                }
                drawIntoCanvas { canvas -> canvas.restore() }
            }
        }
    }

    /** The page box in window pixels (untransformed: measured outside the zoom layer). */
    private fun pageRect(): Rect? {
        val box = outer?.takeIf { it.isAttached } ?: return null
        return Rect(box.positionInWindow(), box.size.toSize())
    }

    /** The hero cover in window pixels, where it rests in the page (the zoom layer taken out). */
    private fun heroRect(page: Rect): Rect? {
        val pageInside = inner?.takeIf { it.isAttached } ?: return null
        val real = hero.coordinates?.takeIf { it.isAttached }
        val coordinates = real ?: hero.seedCoordinates?.takeIf { it.isAttached } ?: return null
        val rect = (if (real != null) hero.localRect else null)
            ?: Rect(Offset.Zero, coordinates.size.toSize())
        val topLeft = pageInside.localPositionOf(coordinates, rect.topLeft)
        val bottomRight = pageInside.localPositionOf(coordinates, rect.bottomRight)
        return Rect(page.topLeft + topLeft, page.topLeft + bottomRight)
    }
}

/** The zoom's clip: a rounded rect in the page layer's own pixels. */
private class ZoomClipShape(private val rect: Rect, private val cornerPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(cornerPx)))
}
