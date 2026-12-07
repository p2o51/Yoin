package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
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
import com.gpo.yoin.ui.component.ProvideSeamBarField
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

    val anchor: Modifier = Modifier.onPlaced { placed ->
        coordinates = placed
        localRect = Rect(Offset.Zero, placed.size.toSize())
    }

    fun reportCoordinates(placed: LayoutCoordinates) {
        coordinates = placed
    }

    fun reportRect(rect: Rect) {
        localRect = rect
    }
}

/**
 * The page's own bottom bar's opacity, read at draw time: under the back gesture the page's bar
 * bows out while the shell's bar (beneath the shrinking page) stays put — one bar, never two.
 * Null outside a zoom page.
 */
internal val LocalDetailZoomChromeAlpha = staticCompositionLocalOf<(() -> Float)?> { null }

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
internal fun DetailZoomPage(zoomKey: String?, pageKey: String? = null, content: @Composable () -> Unit) {
    val controller = LocalDetailZoom.current
    if (controller == null) {
        content()
        return
    }
    if (zoomKey == null) {
        // No card: the page slides in and out by itself (the stack under it holds still).
        if (pageKey == null) {
            content()
        } else {
            DetailSlidePage(controller, pageKey) {
                // The page's own bar feeds its own seam field: Home's (the window's) stays Home's bar's.
                ProvideSeamBarField {
                    CompositionLocalProvider(LocalDetailZoomPageScope provides pageKey, content = content)
                }
            }
        }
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
    // Per transition OBJECT too: a page beneath moves into the next scene (a push over it, a pop's
    // target) with a fresh transition whose target is Visible again — not its own open replayed.
    val zooms = remember(transition, transition.targetState) {
        controller.transitionKey == zoomKey && (pageKey == null || controller.movingPage == pageKey)
    }
    val spring: FiniteAnimationSpec<Float> = YoinMotion.slowSpatialSpec(role = YoinMotionRole.Standard)
    val progress = transition.animateFloat(
        transitionSpec = {
            when {
                // Landed in its card: the pop that follows has nothing left to show — at once, so
                // the page is gone (and Home takes touches) the moment it has landed.
                state.backPhase == BackPhase.Landed -> snap()
                controller.predictiveBack -> tween(DetailZoomTokens.PredictiveDurationMs, easing = LinearEasing)
                else -> spring
            }
        },
        label = "detailZoom",
    ) { target -> if (target == EnterExitState.Visible || !zooms) 1f else 0f }
    val entering = transition.targetState == EnterExitState.Visible
    SideEffect { state.enteringNow = { transition.targetState == EnterExitState.Visible } }
    SideEffect {
        state.entering = entering
        state.transitionValue = { progress.value }
    }

    // The back gesture (Material predictive back): while the finger is down the page only shrinks
    // in place; released, it flies into its card from that pose (or, the card gone, goes on down and
    // fades); cancelled, it springs back. The finger comes from the window's NavigationEvent
    // dispatcher (the one NavDisplay listens to), not from NavDisplay's seek. On a committed
    // release the page keeps its route until it has landed (DetailZoomController.takeOverPop): the
    // flight runs live, opaque, on the open's spring, then the page pops itself — it never depends
    // on how much of NavDisplay's transition is left (device QA 2026-12-05: a late release left
    // ~100 ms, and the flight read as a ghosted crossfade).
    val dispatcherOwner = LocalNavigationEventDispatcherOwner.current
    val settleSpec = YoinMotion.predictiveBackSettleSpring<Float>()
    val backScope = rememberCoroutineScope()
    DisposableEffect(state) {
        ZoomBackLog.d { "page composed key=$zoomKey state@${System.identityHashCode(state)}" }
        onDispose {
            ZoomBackLog.d { "page DISPOSED key=$zoomKey state@${System.identityHashCode(state)} phase=${state.backPhase}" }
            controller.endBackChrome(zoomKey)
        }
    }
    // A gesture begun while the last one's cancel still springs back: NavDisplay may hold its
    // transition where it is (its own settle running), so this page hears the finger itself.
    LaunchedEffect(state, dispatcherOwner) {
        dispatcherOwner?.navigationEventDispatcher?.transitionState?.collect { gesture ->
            if (gesture is NavigationEventTransitionState.InProgress && state.backPhase == BackPhase.Settle) {
                state.resumeRequests++
            }
        }
    }
    LaunchedEffect(state, transition.targetState, zooms, state.resumeRequests) {
        ZoomBackLog.d {
            "effect key=$zoomKey cur=${transition.currentState} target=${transition.targetState} zooms=$zooms " +
                "predictiveFlag=${controller.predictiveBack} transitionKey=${controller.transitionKey} " +
                "dispatcher=${dispatcherOwner != null} reduced=$reduced phase=${state.backPhase}"
        }
        // A flight, or a settle, runs on its own: NavDisplay moving this transition again (it
        // returns to this page when the pop is taken over) does not stop it.
        if (state.backPhase == BackPhase.Flight || state.backPhase == BackPhase.Landed) return@LaunchedEffect
        val resuming = state.backPhase == BackPhase.Settle &&
            dispatcherOwner?.navigationEventDispatcher?.transitionState?.value is NavigationEventTransitionState.InProgress
        val predictive = (zooms && !entering && controller.predictiveBack || resuming) && !reduced && dispatcherOwner != null
        if (!predictive) {
            if (state.backPhase == BackPhase.Gesture) {
                state.backPhase = BackPhase.None
                controller.endBackChrome(zoomKey)
            }
            return@LaunchedEffect
        }
        state.settleJob?.cancel()
        // A gesture that starts while the page is still zooming open: it goes on from the pose on
        // screen into the shrink, never jumps to full size first.
        if (state.beginGesture()) {
            backScope.launch { state.catchUp.animateTo(1f, tween(DetailZoomTokens.GestureCatchUpMs)) }
        }
        // Under a page that only shrinks in place the card stays where it is, in view.
        controller.setPresented(zoomKey, false)
        state.gestureProgress = 0f
        state.backPhase = BackPhase.Gesture
        controller.beginGesture(zoomKey)
        // From the first frame of the gesture the shell's bar draws over the page (under it, the
        // page shrunk to 0.9 still covers all but a strip as tall as the inset beneath the bar).
        controller.beginBackChrome(zoomKey, state.chromeAlpha)
        ZoomBackLog.d { "gesture START key=$zoomKey" }
        var loggedProgress = -1f
        try {
            dispatcherOwner!!.navigationEventDispatcher.transitionState.first { gesture ->
                if (gesture is NavigationEventTransitionState.InProgress) {
                    state.fromLeftEdge = gesture.latestEvent.swipeEdge == NavigationEvent.EDGE_LEFT
                    state.gestureProgress = gesture.latestEvent.progress
                    if (kotlin.math.abs(gesture.latestEvent.progress - loggedProgress) >= 0.05f) {
                        loggedProgress = gesture.latestEvent.progress
                        ZoomBackLog.d {
                            "gesture progress=%.3f edge=%d dir=%d".format(
                                gesture.latestEvent.progress, gesture.latestEvent.swipeEdge, gesture.direction,
                            )
                        }
                    }
                }
                gesture is NavigationEventTransitionState.Idle
            }
        } finally {
            ZoomBackLog.d { "gesture END (dispatcher Idle) key=$zoomKey lastProgress=${state.gestureProgress}" }
            controller.endGesture(zoomKey)
        }
        val committed = controller.consumeCommitted(zoomKey)
        ZoomBackLog.d { "gesture outcome key=$zoomKey committed(takenOver)=$committed" }
        if (committed) {
            // Committed. Where is the card NOW (the shell has been composed, scrolled back and
            // laid out all along)? Only a card on screen is flown to.
            val toCard = state.beginFlight()
            controller.setPresented(zoomKey, toCard)
            controller.flying = zoomKey
            state.flight.snapTo(0f)
            state.backPhase = BackPhase.Flight
            ZoomBackLog.d {
                "flight START key=$zoomKey toCard=$toCard start=${state.debugStart()} card=${ZoomBackLog.rect(state.debugCard())}"
            }
            // Landed (once): the card shows itself, the page has nothing left to draw or to touch,
            // and its route goes now.
            val land = {
                if (state.backPhase == BackPhase.Flight) {
                    state.backPhase = BackPhase.Landed
                    controller.setPresented(zoomKey, false)
                    controller.flying = null
                    controller.finishFlight = null
                    controller.landed(zoomKey)
                }
            }
            val flightJob = backScope.launch {
                val startedAt = android.os.SystemClock.uptimeMillis()
                try {
                    // The open's spring, from rest: it leaves the released pose gently (no jump frame).
                    state.flight.animateTo(1f, spring)
                    ZoomBackLog.d { "flight DONE key=$zoomKey after ${android.os.SystemClock.uptimeMillis() - startedAt}ms" }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    ZoomBackLog.d {
                        "flight CANCELLED key=$zoomKey after ${android.os.SystemClock.uptimeMillis() - startedAt}ms " +
                            "u=${state.flight.value} cause=$cancel"
                    }
                    throw cancel
                } finally {
                    land()
                }
            }
            // Another page opened while this one flies home (a card tapped mid-flight): it lands at
            // once, in this very call, so the new page opens over Home alone.
            controller.finishFlight = {
                ZoomBackLog.d { "flight FINISHED NOW key=$zoomKey u=%.3f (another page opens)".format(state.flight.value) }
                land()
                flightJob.cancel()
            }
        } else {
            ZoomBackLog.d { "settle (cancel) key=$zoomKey from=${state.lastPreviewEased}" }
            state.settle.snapTo(state.lastPreviewEased)
            state.backPhase = BackPhase.Settle
            state.settleJob = backScope.launch {
                state.settle.animateTo(0f, settleSpec)
                state.backPhase = BackPhase.None
                controller.endBackChrome(zoomKey)
                controller.setPresented(zoomKey, !reduced)
            }
        }
    }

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
        LocalDetailZoomChromeAlpha provides state.chromeAlpha,
        LocalDetailZoomPageScope provides pageKey,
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
                // Landed in its card after a committed gesture: NavDisplay still holds the entry
                // for the rest of its seek — nothing of the page may draw or take a touch.
                // Its own seam field: the page's bar never takes over Home's dots (device QA
                // 2026-12-05: the bottom row of dots vanished, then came back, around a back).
                if (state.backPhase != BackPhase.Landed) ProvideSeamBarField(content = content)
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

    var backPhase by mutableStateOf(BackPhase.None)
    var fromLeftEdge: Boolean = true

    /** The finger's progress (raw, 0..1) from the window's dispatcher: a snapshot value read in draw. */
    var gestureProgress by mutableFloatStateOf(0f)

    /** Gestures begun during a cancel's settle (they restart the page's back handling). */
    var resumeRequests by androidx.compose.runtime.mutableIntStateOf(0)
    var settleJob: Job? = null
    val flight = Animatable(0f)
    val settle = Animatable(0f)

    /** Whether the entry's transition heads in right now (read at draw time, not a composition's copy). */
    var enteringNow: () -> Boolean = { entering }

    /** A gesture begun mid-open: the open pose it started from, blended into the shrink over [catchUp]. */
    private var gestureFrom: DetailZoomFrame? = null
    val catchUp = Animatable(1f)
    private var lastRegularT = 1f
    private var lastRegularFrame = DetailZoomFrame.Rest
    private var lastBackFrame: DetailZoomFrame? = null

    /** Returns whether the gesture starts from a page still opening (then [catchUp] runs 0 → 1). */
    suspend fun beginGesture(): Boolean {
        val from = lastRegularFrame.takeIf { lastRegularT < 1f }
        gestureFrom = from
        lastBackFrame = null
        catchUp.snapTo(if (from != null) 0f else 1f)
        ZoomBackLog.d { "gesture from open t=%.3f blend=%s".format(lastRegularT, from != null) }
        return from != null
    }

    /** The gesture's last progress (raw) and its eased preview, as drawn. */
    var releasedProgress: Float = 0f
        private set
    var lastPreviewEased: Float = 0f
        private set

    /** The page's own bar: gone over the first stretch of the gesture, back if it is cancelled. */
    val chromeAlpha: () -> Float = {
        when (backPhase) {
            BackPhase.None -> 1f
            BackPhase.Gesture -> {
                val eased = YoinMotion.backGestureEasing.transform(gestureProgress.coerceIn(0f, 1f))
                1f - DetailZoomGeometry.smoothStep(0f, DetailZoomTokens.BarYieldEnd, eased)
            }
            BackPhase.Settle -> 1f - DetailZoomGeometry.smoothStep(0f, DetailZoomTokens.BarYieldEnd, settle.value)
            BackPhase.Flight, BackPhase.Landed -> 0f
        }
    }

    /** The entry transition's zoom value (a snapshot read), for draw-time reads outside the page layer. */
    var transitionValue: () -> Float = { 1f }

    private var flightStart: DetailZoomFrame = DetailZoomFrame.Rest
    private var flightSource: DetailZoomSourceRects? = null
    private var flightAnchor: Rect? = null

    private enum class Mode { Undecided, Source, Fallback }

    private var mode = Mode.Undecided
    private var lastSource: DetailZoomSourceRects? = null
    private var undecidedFrames = 0
    private var cachedT = Float.NaN
    private var cachedVersion = -1
    private var cachedFrame = DetailZoomFrame.Rest
    private val clipPath = Path()
    private val snapshotPaint = Paint()

    /** This frame's geometry (computed once per progress value; the three draws share it). */
    fun frame(t: Float): DetailZoomFrame {
        // A snapshot read: a card reporting in redraws a page that is waiting for it.
        val version = controller.sourceVersion
        val phase = backPhase
        if (phase != BackPhase.None) {
            cachedT = Float.NaN
            return backFrame(phase, t)
        }
        if (t == cachedT && version == cachedVersion) return cachedFrame
        cachedVersion = version
        val frame = computeFrame(t)
        // The open's own frames (a pop's seek is not an open): where a mid-open gesture starts from.
        if (enteringNow()) {
            lastRegularT = t
            lastRegularFrame = frame
        }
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
            // The hero where it is laid out now, every frame: it is the page's own (a loading
            // page draws the card's seed in its real layout), so this is where it will rest.
            val heroNow = heroRect(page)
            val anchor = DetailZoomGeometry.anchorFor(page, heroNow)
            controller.lastDrawnOnHero = heroNow != null && anchor == heroNow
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

    /** The back gesture's frames (see the LaunchedEffect in [DetailZoomPage]). */
    private fun backFrame(phase: BackPhase, t: Float): DetailZoomFrame {
        val page = pageRect() ?: return DetailZoomFrame.Rest
        val endCorner = density?.run { BackMotionTokens.PopPageCornerRadius.toPx() } ?: 0f
        val margin = density?.run { DetailZoomTokens.PreviewEdgeMargin.toPx() } ?: 0f
        controller.lastDrawnFromCard = false
        controller.lastDrawnOnHero = false
        controller.lastDrawnPhase = phase.name
        val frame = when (phase) {
            BackPhase.Gesture -> {
                // The finger, as the window's dispatcher reports it (not NavDisplay's seek).
                releasedProgress = gestureProgress.coerceIn(0f, 1f)
                lastPreviewEased = YoinMotion.backGestureEasing.transform(releasedProgress)
                controller.lastDrawnProgress = 1f - releasedProgress
                fromOpen(DetailZoomGeometry.previewFrame(lastPreviewEased, page, fromLeftEdge, endCorner, margin), page)
            }
            BackPhase.Settle -> fromOpen(DetailZoomGeometry.previewFrame(settle.value, page, fromLeftEdge, endCorner, margin), page)
            BackPhase.Flight -> {
                val u = flight.value
                controller.lastDrawnProgress = 1f - u
                // Follow the card if it moves under us (its list settling); keep its last place if it goes.
                val live = controller.source(key)?.rects()?.takeIf { DetailZoomGeometry.sourceUsable(it) }
                val source = flightSource?.let { live ?: it }
                if (source != null) flightSource = source
                val anchor = flightAnchor ?: DetailZoomGeometry.anchorFor(page, null)
                val target = if (source != null) {
                    DetailZoomGeometry.zoomFrame(0f, page, anchor, source, endCorner)
                } else {
                    DetailZoomGeometry.fallbackCommitTarget(flightStart, page)
                }
                controller.lastDrawnFromCard = source != null
                DetailZoomGeometry.commitFrame(u, flightStart, target, page, anchor, source)
            }
            BackPhase.Landed -> DetailZoomFrame.Rest.copy(alpha = 0f)
            BackPhase.None -> DetailZoomFrame.Rest
        }
        if (phase == BackPhase.Gesture || phase == BackPhase.Settle) lastBackFrame = frame
        controller.lastDrawnScale = frame.scale
        controller.lastDrawnAlpha = frame.alpha
        ZoomBackLog.tick {
            val clipOnScreen = Rect(
                offset = page.topLeft + frame.clip.topLeft * frame.scale + frame.translation,
                size = frame.clip.size * frame.scale,
            )
            "draw $phase u=%.3f p=%.3f alpha=%.2f scale=%.3f snapshot=%.2f clip=%s".format(
                flight.value, gestureProgress, frame.alpha, frame.scale, frame.snapshotAlpha, ZoomBackLog.rect(clipOnScreen),
            )
        }
        return frame
    }

    /**
     * Released and committed: the flight starts from exactly the pose on screen. The card is
     * measured NOW and flown to only if it is there and on screen enough; else the page goes on
     * down where it is. Returns whether it flies into the card.
     */
    fun debugStart(): String = "scale=%.3f t=(%.0f,%.0f)".format(
        flightStart.scale, flightStart.translation.x, flightStart.translation.y,
    )

    fun debugCard(): Rect? = flightSource?.container

    /** The shrink pose, still blending out of the open pose a mid-open gesture began from. */
    private fun fromOpen(preview: DetailZoomFrame, page: Rect): DetailZoomFrame {
        val from = gestureFrom ?: return preview
        val w = catchUp.value
        if (w >= 1f) {
            gestureFrom = null
            return preview
        }
        return DetailZoomGeometry.blend(from, preview, w, page)
    }

    fun beginFlight(): Boolean {
        val page = pageRect()
        val endCorner = density?.run { BackMotionTokens.PopPageCornerRadius.toPx() } ?: 0f
        val margin = density?.run { DetailZoomTokens.PreviewEdgeMargin.toPx() } ?: 0f
        // Exactly the pose on screen (a mid-open gesture's blend included).
        flightStart = lastBackFrame ?: if (page != null) {
            DetailZoomGeometry.previewFrame(lastPreviewEased, page, fromLeftEdge, endCorner, margin)
        } else {
            DetailZoomFrame.Rest
        }
        flightSource = controller.source(key)?.rects()?.takeIf { DetailZoomGeometry.sourceUsable(it) }
        flightAnchor = page?.let { DetailZoomGeometry.anchorFor(it, heroRect(it)) }
        return flightSource != null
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
        val coordinates = hero.coordinates?.takeIf { it.isAttached } ?: return null
        val rect = hero.localRect ?: return null
        val topLeft = pageInside.localPositionOf(coordinates, rect.topLeft)
        val bottomRight = pageInside.localPositionOf(coordinates, rect.bottomRight)
        return Rect(page.topLeft + topLeft, page.topLeft + bottomRight)
    }
}

/** Where a page is in the back gesture (Material predictive back, then the flight into its card). */
internal enum class BackPhase { None, Gesture, Settle, Flight, Landed }

/** The zoom's clip: a rounded rect in the page layer's own pixels. */
private class ZoomClipShape(private val rect: Rect, private val cornerPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(cornerPx)))
}

/**
 * A page opened without a card (from inside a page, a link, Now Playing, a widget): it slides in
 * from the end edge over the stack and back out, on the entry's own transition — NavDisplay's
 * predictive back seeks it 1:1 with the finger. The page beneath shifts toward the start edge with
 * it (iOS parallax, [DetailZoomController.slideOverProgress]) and dims under it. Only the page the
 * transition moves ([DetailZoomController.movingPage]) slides; the pages beneath hold still.
 */
@Composable
private fun DetailSlidePage(controller: DetailZoomController, pageKey: String, content: @Composable () -> Unit) {
    val transition = LocalNavAnimatedContentScope.current.transition
    val moving = remember(transition, transition.targetState) { controller.movingPage == pageKey }
    val progress = transition.animateFloat(
        transitionSpec = {
            if (controller.predictiveBack) {
                tween(com.gpo.yoin.ui.navigation.DetailNav3Transitions.PredictivePopDurationMs, easing = LinearEasing)
            } else {
                YoinMotion.nav3SlideSpec()
            }
        },
        label = "detailSlide",
    ) { target -> if (target == EnterExitState.Visible || !moving) 1f else 0f }
    if (moving) {
        SideEffect { controller.noteSlide(pageKey) { progress.value } }
    }
    DisposableEffect(controller, pageKey) {
        ZoomBackLog.d { "page composed (slide) $pageKey" }
        onDispose {
            ZoomBackLog.d { "page DISPOSED (slide) $pageKey" }
            controller.endSlide(pageKey)
        }
    }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val sliding by remember { derivedStateOf { progress.value < 1f } }
    Box(modifier = Modifier.fillMaxSize().voteHighFrameRate(sliding)) {
        // The page beneath dims as this one comes over it.
        Spacer(
            modifier = Modifier.matchParentSize().drawBehind {
                val p = progress.value
                if (p > 0f && p < 1f) drawRect(Color.Black, alpha = SlideScrimAlpha * p)
            },
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value
                    translationX = (1f - p) * size.width * if (rtl) -1f else 1f
                },
        ) {
            content()
        }
    }
}

/** The page beneath a sliding page darkens to this much black (DetailNav3Transitions.UnderlayDimAlpha). */
private const val SlideScrimAlpha = 1f - com.gpo.yoin.ui.navigation.DetailNav3Transitions.UnderlayDimAlpha
