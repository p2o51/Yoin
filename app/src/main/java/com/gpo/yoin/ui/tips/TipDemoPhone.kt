package com.gpo.yoin.ui.tips

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.LocalSeamBarField
import com.gpo.yoin.ui.component.LocalSeamSideEdges
import com.gpo.yoin.ui.component.seamBoundary
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The tip page's demo phone. Its screen is laid out at a real phone's size
 * ([ScreenWidth] wide) out of the app's own components, then drawn scaled
 * down to the 168×300 frame — so every component is the one in the app, at
 * its true proportions. The scale is a layer on the screen, so a press lands
 * on whatever is drawn under it.
 */

/** Where the scene's named parts are, for the demo touch to go to. */
internal class DemoTargets {
    var root: LayoutCoordinates? = null
    private val parts = HashMap<String, LayoutCoordinates>()

    private val presses = HashMap<String, MutableInteractionSource>()

    /** Part [key]'s press, for the demo touch to dip it as a finger does ([DemoFinger.pressOn]). */
    fun pressSource(key: String): MutableInteractionSource = presses.getOrPut(key) { MutableInteractionSource() }

    fun report(key: String, coordinates: LayoutCoordinates) {
        parts[key] = coordinates
    }

    /**
     * The point ([fx], [fy]) of part [key] (0..1 across it), moved by
     * ([dx], [dy]) px of the screen, as fractions of the screen. Null until laid out.
     */
    fun fraction(key: String, fx: Float, fy: Float, dx: Float, dy: Float): Offset? {
        val screen = root?.takeIf { it.isAttached } ?: return null
        val part = parts[key]?.takeIf { it.isAttached } ?: return null
        val rect = screen.localBoundingBoxOf(part, clipBounds = false)
        val w = screen.size.width.toFloat().coerceAtLeast(1f)
        val h = screen.size.height.toFloat().coerceAtLeast(1f)
        return Offset(
            (rect.left + rect.width * fx + dx) / w,
            (rect.top + rect.height * fy + dy) / h,
        )
    }
}

internal val LocalDemoTargets = staticCompositionLocalOf<DemoTargets?> { null }

/**
 * Where a demo's one-off work beside its frames runs (composing the widgets): a background thread in the app.
 * The demo renders and goldens provide [kotlin.coroutines.EmptyCoroutineContext], so it runs on the composition's
 * own dispatcher, on the test clock. On a thread it lands on whatever frame the thread happens to finish by, and
 * the screen it changes shifted the frames after it.
 */
internal val LocalDemoWorkContext = staticCompositionLocalOf<CoroutineContext> { Dispatchers.Default }

/** Names this element [key] for the demo touch. */
internal fun Modifier.demoTarget(key: String): Modifier = composed {
    val targets = LocalDemoTargets.current
    if (targets == null) this else onGloballyPositioned { targets.report(key, it) }
}

/**
 * A long-press that watches without taking the press: [onLongPress] fires
 * at the system long-press timeout, and [interactionSource] (when given)
 * gets the press so the element dips as it does in the app. [within]: where on this element a press counts.
 */
internal fun Modifier.demoLongPress(
    interactionSource: MutableInteractionSource? = null,
    within: (Offset) -> Boolean = { true },
    onLongPress: () -> Unit,
): Modifier = composed {
    val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
    pointerInput(interactionSource, timeout) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!within(down.position)) return@awaitEachGesture
            val press = PressInteraction.Press(down.position)
            interactionSource?.tryEmit(press)
            val lifted = withTimeoutOrNull(timeout) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (lifted == null) {
                onLongPress()
                // Wait for the finger to come up.
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.none { it.pressed }) break
                }
            }
            interactionSource?.tryEmit(PressInteraction.Release(press))
        }
    }
}

/** The demo's touch: where it is (fractions of the phone), whether it is down, its hold ring. */
internal class DemoFinger(
    private val spring: FiniteAnimationSpec<Float>,
    private val targets: DemoTargets,
) {
    val x = Animatable(0.5f)
    val y = Animatable(0.5f)
    val alpha = Animatable(0f)
    val press = Animatable(0f)
    val ring = Animatable(0f)
    val ripple = Animatable(1f)

    /** A second touch, for a pinch: where it is and whether it shows. Down with the first while it shows. */
    val x2 = Animatable(0.5f)
    val y2 = Animatable(0.5f)
    val alpha2 = Animatable(0f)

    /** Where part [key] is (see [DemoTargets.fraction]); the phone's middle until it is laid out. */
    fun at(key: String, fx: Float = 0.5f, fy: Float = 0.5f, dx: Float = 0f, dy: Float = 0f): Offset =
        targets.fraction(key, fx, fy, dx, dy) ?: Offset(0.5f, 0.5f)

    /** Presses and lets go part [key] as told, for [hold]: the part dips where it takes [DemoTargets.pressSource]. */
    fun pressOn(key: String): (Boolean) -> Unit {
        val source = targets.pressSource(key)
        var press: PressInteraction.Press? = null
        return { down ->
            press?.let { source.tryEmit(PressInteraction.Release(it)) }
            press = if (down) PressInteraction.Press(Offset.Zero).also(source::tryEmit) else null
        }
    }

    suspend fun moveTo(key: String, fx: Float = 0.5f, fy: Float = 0.5f, dx: Float = 0f, dy: Float = 0f) {
        val p = at(key, fx, fy, dx, dy)
        moveTo(p.x, p.y)
    }

    suspend fun moveTo(fx: Float, fy: Float) {
        if (alpha.value < 0.05f) {
            x.snapTo(fx)
            y.snapTo(fy)
            alpha.animateTo(1f, tween(180))
        } else {
            coroutineScope {
                launch { x.animateTo(fx, spring) }
                y.animateTo(fy, spring)
            }
        }
    }

    suspend fun tap(action: () -> Unit) {
        press.animateTo(1f, tween(70))
        action()
        ripple.snapTo(0f)
        coroutineScope {
            launch { ripple.animateTo(1f, tween(420)) }
            press.animateTo(0f, spring)
        }
    }

    /** Holds for the long-press timeout (the ring fills), then [action]; [pressed] is told down and up. [keepDown]: a drag follows. */
    suspend fun hold(pressed: (Boolean) -> Unit = {}, keepDown: Boolean = false, action: () -> Unit) {
        press.animateTo(1f, tween(90))
        pressed(true)
        ring.snapTo(0f)
        // The long-press timeout, shown as the ring filling: a clock, so linear.
        ring.animateTo(1f, tween(HoldMs, easing = LinearEasing))
        action()
        ring.snapTo(0f)
        pressed(false)
        if (!keepDown) press.animateTo(0f, spring)
    }

    /** Down where it is, slide to ([fx], [fy]) over [ms]; [onProgress] gets 0..1 every frame. */
    suspend fun drag(fx: Float, fy: Float, ms: Int, onProgress: (Float) -> Unit) {
        press.animateTo(1f, tween(80))
        val progress = Animatable(0f)
        coroutineScope {
            launch { x.animateTo(fx, tween(ms)) }
            launch { y.animateTo(fy, tween(ms)) }
            progress.animateTo(1f, tween(ms)) { onProgress(value) }
        }
        press.animateTo(0f, spring)
    }

    /**
     * Two fingers down around ([cx], [cy]), one above the other [fromGap] apart (a fraction of the
     * screen's height), closing or opening to [toGap] over [ms]; [onProgress] gets 0..1 every frame.
     * Both lift after; the first stays where it ends.
     */
    suspend fun pinch(cx: Float, cy: Float, fromGap: Float, toGap: Float, ms: Int, onProgress: (Float) -> Unit) {
        coroutineScope {
            launch { x.animateTo(cx, spring) }
            launch { x2.snapTo(cx) }
            launch { y2.snapTo(cy + fromGap / 2f) }
            y.animateTo(cy - fromGap / 2f, spring)
        }
        if (alpha.value < 0.05f) alpha.animateTo(1f, tween(180))
        coroutineScope {
            launch { alpha2.animateTo(1f, tween(140)) }
            press.animateTo(1f, tween(80))
        }
        val progress = Animatable(0f)
        coroutineScope {
            launch { y.animateTo(cy - toGap / 2f, tween(ms)) }
            launch { y2.animateTo(cy + toGap / 2f, tween(ms)) }
            progress.animateTo(1f, tween(ms)) { onProgress(value) }
        }
        coroutineScope {
            launch { alpha2.animateTo(0f, tween(180)) }
            press.animateTo(0f, spring)
        }
    }

    suspend fun lift() {
        coroutineScope {
            launch { alpha2.animateTo(0f, tween(220)) }
            alpha.animateTo(0f, tween(220))
        }
    }

    suspend fun hide() {
        alpha.snapTo(0f)
        alpha2.snapTo(0f)
        press.snapTo(0f)
        ring.snapTo(0f)
        ripple.snapTo(1f)
    }
}

/**
 * A 168×300dp phone (larger in a tall window) that plays [script] on a loop while [playing] and the
 * user isn't touching it. [script] puts the scene back at rest first. The
 * user's first touch takes the phone over; [TakeoverIdleMs] untouched and
 * the demo starts again.
 */
@OptIn(androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun DemoPhone(
    playing: Boolean,
    script: suspend DemoFinger.() -> Unit,
    tall: Boolean = false,
    // A tablet on its side (Expanded width, two columns), for a scene only large screens have.
    wide: Boolean = false,
    // The screen as a view of its own ([DemoOwnRootScreen]), for a scene that works in root coordinates (Focus's ink).
    ownRoot: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // [tall]: a 20:9 phone as tall as the others (narrower), for a scene whose
    // layout differs on a 16:9 screen (Now Playing's focus).
    // It lays out as wide as a 20:9 phone is (412dp) so Now Playing's widths
    // (the cover, the inline time labels) come out as they do there.
    val phoneWidth = when {
        wide -> PhoneHeight
        tall -> PhoneHeight * TallAspect
        else -> PhoneWidth
    }
    val phoneHeight = if (wide) PhoneHeight * WideAspect else PhoneHeight
    val screenWidth = when {
        wide -> WideScreenWidth
        tall -> TallScreenWidth
        else -> ScreenWidth
    }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val density = LocalDensity.current
    // A tall window (a tablet held upright) gets a bigger phone: the demo is the page's subject, and at
    // 168×300 it sat small in a sea of empty page. Width keeps it to half the window.
    val window = currentWindowDpSize()
    val grow = minOf(window.height.value * PhoneHeightShare / PhoneHeight.value, window.width.value * 0.5f / phoneWidth.value)
        .coerceIn(1f, PhoneMaxGrow)
    val fingerSpring = YoinMotion.spatialSpring<Float>()
    val targets = remember { DemoTargets() }
    val finger = remember { DemoFinger(fingerSpring, targets) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    var userHas by remember { mutableStateOf(false) }
    LaunchedEffect(playing, userHas, reduced) {
        if (!playing || userHas || reduced) {
            finger.hide()
            return@LaunchedEffect
        }
        delay(StartDelayMs)
        while (true) {
            finger.script()
            finger.lift()
            delay(LoopGapMs)
        }
    }
    val shape = if (wide) WidePhoneShape else PhoneShape
    LaunchedEffect(lastTouch) {
        if (lastTouch == 0L) return@LaunchedEffect
        delay(TakeoverIdleMs)
        userHas = false
    }
    Box(
        modifier = Modifier
            .size(phoneWidth * grow, phoneHeight * grow)
            .clip(shape)
            .background(colors.surface)
            // Watch (never consume) the user's touches: the phone becomes theirs.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    userHas = true
                    lastTouch = System.nanoTime()
                }
            },
    ) {
        if (ownRoot) {
            DemoOwnRootScreen(targets = targets, screenWidth = screenWidth, content = content)
        } else {
            DemoScreen(targets = targets, phoneWidth = phoneWidth, phoneHeight = phoneHeight, screenWidth = screenWidth, content = content)
        }
        Box(modifier = Modifier.fillMaxSize().border(1.5.dp, colors.outlineVariant, shape))
        Canvas(modifier = Modifier.fillMaxSize()) {
            val a = finger.alpha.value
            if (a <= 0f) return@Canvas
            val c = Offset(size.width * finger.x.value, size.height * finger.y.value)
            val r = with(density) { 14.dp.toPx() } * grow
            val down = finger.press.value
            val primary = colors.primary
            // A light edge, so the touch reads on a cover of its own colour too.
            val edge = with(density) { 1.5.dp.toPx() }
            val halo = colors.surface
            drawCircle(halo.copy(alpha = 0.45f * a), r * (1f - 0.15f * down) + edge / 2f, c, style = Stroke(width = edge))
            drawCircle(primary.copy(alpha = 0.22f * a), r * (1f - 0.15f * down), c)
            drawCircle(halo.copy(alpha = 0.7f * a), r * 0.42f * (1f - 0.15f * down) + edge, c)
            drawCircle(primary.copy(alpha = 0.9f * a), r * 0.42f * (1f - 0.15f * down), c)
            val ripple = finger.ripple.value
            if (ripple < 1f) {
                drawCircle(
                    primary.copy(alpha = (1f - ripple) * 0.5f * a),
                    r * (1f + ripple * 1.4f),
                    c,
                    style = Stroke(width = with(density) { 2.dp.toPx() }),
                )
            }
            val a2 = finger.alpha2.value
            if (a2 > 0f) {
                val c2 = Offset(size.width * finger.x2.value, size.height * finger.y2.value)
                drawCircle(primary.copy(alpha = 0.22f * a2), r * (1f - 0.15f * down), c2)
                drawCircle(primary.copy(alpha = 0.9f * a2), r * 0.42f * (1f - 0.15f * down), c2)
            }
            val ring = finger.ring.value
            if (ring > 0f) {
                drawArc(
                    halo.copy(alpha = 0.7f * a),
                    startAngle = -90f,
                    sweepAngle = 360f * ring,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 1.3f, c.y - r * 1.3f),
                    size = Size(r * 2.6f, r * 2.6f),
                    style = Stroke(width = with(density) { 5.dp.toPx() }, cap = StrokeCap.Round),
                )
                drawArc(
                    primary.copy(alpha = a),
                    startAngle = -90f,
                    sweepAngle = 360f * ring,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 1.3f, c.y - r * 1.3f),
                    size = Size(r * 2.6f, r * 2.6f),
                    style = Stroke(width = with(density) { 2.5.dp.toPx() }, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/**
 * The phone's screen: [content] laid out [ScreenWidth] wide (and as tall as
 * the frame's aspect gives), as a phone window of that size reads it, then
 * scaled down to the frame.
 */
@Composable
private fun DemoScreen(
    targets: DemoTargets,
    phoneWidth: Dp,
    phoneHeight: Dp,
    screenWidth: Dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val heightDp = (screenWidth.value * phoneHeight.value / phoneWidth.value).roundToInt()
    Layout(
        content = {
            DemoWindow(targets = targets, widthDp = screenWidth.value.roundToInt(), heightDp = heightDp, content = content)
        },
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .then(KeepBringIntoViewInside)
            .seamBoundary(),
    ) { measurables, constraints ->
        val w = screenWidth.roundToPx()
        val h = (w.toFloat() * constraints.maxHeight / constraints.maxWidth).roundToInt()
        val scale = constraints.maxWidth / w.toFloat()
        val placeable = measurables.first().measure(Constraints.fixed(w, h))
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** [content] as a phone window [widthDp] × [heightDp] reads it, its named parts reported to [targets]. */
@Composable
internal fun DemoWindow(targets: DemoTargets, widthDp: Int, heightDp: Int, content: @Composable BoxScope.() -> Unit) {
    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalDemoTargets provides targets,
            LocalSeamBarField provides null,
            LocalSeamSideEdges provides null,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .onGloballyPositioned { targets.root = it },
                content = content,
            )
        }
    }
}

/**
 * The phone's screen answers its own "bring into view" asks: a part of a demo that reveals itself (Library's
 * selected tab chip, a note menu kept above the keyboard) scrolls what it sits in on the phone, and the ask
 * stops at the phone's edge. Past it, it reached the tips' pager, which scrolled to the page asking: a demo
 * composed beside the one on screen pulled the pager onto itself (Album About opened on the kind filter).
 */
internal val KeepBringIntoViewInside: Modifier = BringIntoViewBoundaryElement

internal data object BringIntoViewBoundaryElement : ModifierNodeElement<BringIntoViewBoundaryNode>() {
    override fun create() = BringIntoViewBoundaryNode()

    override fun update(node: BringIntoViewBoundaryNode) = Unit
}

internal class BringIntoViewBoundaryNode : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) = Unit
}

/**
 * More of a sheet's [color] below its foot, past the phone's edge: a sheet that comes up a little too far on its
 * spring shows no page under it. M3's own sheet stretches instead (verticalScaleUp).
 */
internal fun Modifier.demoSheetFoot(color: Color): Modifier = drawBehind {
    drawRect(color, topLeft = Offset(0f, size.height - 1f), size = Size(size.width, SheetFoot.toPx()))
}

private val SheetFoot = 72.dp

private val PhoneWidth = 168.dp
private val PhoneHeight = 300.dp

/** Width over height of a [DemoPhone] `tall` frame (20:9). */
private const val TallAspect = 9f / 20f

/** The layout width of a `tall` [DemoPhone]'s screen: a 20:9 phone's. */
private val TallScreenWidth: Dp = 412.dp

/** Height over width of a `wide` [DemoPhone] frame (a 16:10 tablet on its side), and its screen's layout width (Expanded). */
private const val WideAspect = 10f / 16f
private val WideScreenWidth: Dp = 960.dp

/** A tablet's corner is a smaller part of its screen: the desktop layout keeps its account and cover in the corners. */
private val WidePhoneShape = RoundedCornerShape(12.dp)

/** The demo phone's own corner, on the page (not scaled with its screen). */
internal val DemoPhoneCorner: Dp = 24.dp
private val PhoneShape = RoundedCornerShape(DemoPhoneCorner)

/** How much of the window's height the phone may take before it stops growing, and its largest size. */
private const val PhoneHeightShare = 0.36f
private const val PhoneMaxGrow = 1.7f

/** The demo screen's width: a common phone's. */
internal val ScreenWidth: Dp = 360.dp

internal const val HoldMs = 550
private const val StartDelayMs = 500L
private const val LoopGapMs = 700L
private const val TakeoverIdleMs = 5_000L
