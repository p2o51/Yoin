package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.app.latencyMark
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.KeyLayer
import com.gpo.yoin.desktop.app.KeyPress
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.theme.LocalYoinDark
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * The desktop popup system's primitives (spec: the mac-popups prototype, 2026-12-05): an anchored surface placed by
 * [placePopup] (flip / clamp), growing out of its anchor on the fast spatial spring and leaving with a quick fade;
 * no scrim (a click outside is caught and handed to the surface: menus close, popovers commit); the anchor stays lit;
 * the topmost surface takes the keys ([KeyLayer]) and focus goes back to the anchor when it closes.
 */

/** Registers this node's window bounds as anchor [id] (and its focus, for the way back). */
fun Modifier.popAnchor(app: YoinApp, id: String): Modifier = this
    .onGloballyPositioned { c ->
        if (!c.isAttached) return@onGloballyPositioned
        val p = c.positionInRoot()
        val r = Rect(p, androidx.compose.ui.geometry.Size(c.size.width.toFloat(), c.size.height.toFloat()))
        if (app.anchors[id] != r) app.anchors[id] = r
    }
    .focusRequester(app.anchorFocus.getOrPut(id) { FocusRequester() })

/** Gives focus back to anchor [id] (a closing surface), if it can take it. */
fun YoinApp.returnFocus(id: String?) {
    id ?: return
    anchorFocus[id]?.let { runCatching { it.requestFocus() } }
}

/** Popover / menu fill: surfaceContainer in light, surfaceContainerHigh in dark (dark's surfaceContainer is the chrome). */
@Composable
fun popColor(): Color = if (LocalYoinDark.current) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer

/**
 * The menu / popover surface: [popColor], a 1 px outlineVariant hairline inside (45 % light, 55 % dark) and
 * elevation 3 (light: a soft purple-grey shadow; dark: a deep black one).
 */
@Composable
fun Modifier.popSurface(shape: Shape, color: Color = popColor(), shadow: Boolean = true): Modifier {
    val dark = LocalYoinDark.current
    val hair = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark) 0.55f else 0.45f)
    return this
        .then(if (shadow) Modifier.boxShadow(shape, popShadows(dark)) else Modifier)
        .clip(shape)
        .background(color)
        .border(1.dp, hair, shape)
}

/** One CSS-style box shadow: offset y, blur, spread, colour. */
data class BoxShadow(val y: Dp, val blur: Dp, val spread: Dp, val color: Color)

/**
 * Elevation 3 of the spec, as the prototype's CSS: light 0 18 44 −8 at 26 % + 0 3 10 at 10 % (a purple-grey ink);
 * dark 0 18 48 −6 at 65 % + 0 4 12 at 40 %.
 */
fun popShadows(dark: Boolean): List<BoxShadow> = if (dark) {
    listOf(BoxShadow(18.dp, 48.dp, (-6).dp, Color.Black.copy(alpha = 0.65f)), BoxShadow(4.dp, 12.dp, 0.dp, Color.Black.copy(alpha = 0.40f)))
} else {
    val ink = Color(0xFF1E1432)
    listOf(BoxShadow(18.dp, 44.dp, (-8).dp, ink.copy(alpha = 0.26f)), BoxShadow(3.dp, 10.dp, 0.dp, ink.copy(alpha = 0.10f)))
}

/**
 * Draws [shadows] behind a rounded [shape] with a Skia blur (sigma = blur / 2, as CSS), so a surface gets exactly the
 * spec's box shadows (Compose's elevation shadow left a hard-edged light box under scaled layers on Skia).
 */
fun Modifier.boxShadow(shape: Shape, shadows: List<BoxShadow>): Modifier = drawBehind {
    val r = (shape as? androidx.compose.foundation.shape.RoundedCornerShape)?.topStart?.toPx(size, this) ?: 0f
    shadows.forEach { sh ->
        drawIntoCanvas { canvas ->
            val blur = sh.blur.toPx() / 2f
            val paint = org.jetbrains.skia.Paint().apply {
                color = sh.color.toArgb()
                isAntiAlias = true
                if (blur > 0f) maskFilter = org.jetbrains.skia.MaskFilter.makeBlur(org.jetbrains.skia.FilterBlurMode.NORMAL, blur)
            }
            val spread = sh.spread.toPx()
            val y = sh.y.toPx()
            val rr = (r + spread).coerceAtLeast(0f)
            canvas.nativeCanvas.drawRRect(org.jetbrains.skia.RRect.makeLTRB(-spread, y - spread, size.width + spread, size.height + y + spread, rr), paint)
        }
    }
}

/**
 * Keeps the last non-null [target] on screen while it leaves: [content] gets it with visible = false and calls
 * onGone when its exit is done. A new target replaces the old one at once (one transient surface at a time).
 */
@Composable
fun <T : Any> Presence(target: T?, content: @Composable (value: T, visible: Boolean, onGone: () -> Unit) -> Unit) {
    var last by remember { mutableStateOf<T?>(null) }
    if (target != null && target != last) last = target
    val v = last ?: return
    val targetNow by rememberUpdatedState(target)
    key(v) {
        content(v, target == v, { if (targetNow == null) last = null })
    }
}

/** Registers [onKey] as the topmost surface's keyboard while [enabled]. */
@Composable
fun KeyLayerEffect(app: YoinApp, enabled: Boolean = true, onKey: (KeyPress) -> Boolean) {
    val current by rememberUpdatedState(onKey)
    DisposableEffect(app, enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val layer = KeyLayer { current(it) }
        app.keyLayers += layer
        onDispose { app.keyLayers -= layer }
    }
}

/** A transparent sheet over the window that takes a press outside the surface (no scrim) and hands it to [onOutside]. */
@Composable
fun OutsideCatcher(onOutside: () -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(onOutside)
    Box(
        modifier.fillMaxSize().testTag(PopupTags.OUTSIDE).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                down.consume()
                current()
                // Swallow the rest of this press (its release must not click what lay under the surface).
                do {
                    val e = awaitPointerEvent()
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
            }
        },
    )
}

object PopupTags {
    const val OUTSIDE = "popup.outside"
}

/** The space surfaces may use in a window [w] × [h] px: 8 from the sides, under the top row, above the bar. */
fun popBounds(w: Float, h: Float, density: Float, overBar: Boolean = false): PopBounds {
    val barTop = h - (ShellLayout.BAR_BAND - ShellLayout.BAR_FRAME) * density
    return PopBounds(
        width = w, height = h, margin = 8f * density,
        minTop = if (overBar) 4f * density else (ShellLayout.TOP_ROW + 8f) * density,
        maxBottom = if (overBar) h - 4f * density else barTop - 8f * density,
        barTop = barTop,
    )
}

/** How a surface opens and closes. */
enum class PopMotion {
    /**
     * Menus and popovers: scale 0.94 → 1 on the fast spatial spring, alpha on default effects; out at 0.97, fast effects.
     * Desktop profile (YOI-61): there at once, out with a ≈ 74 ms fade.
     */
    POPOVER,

    /** Tooltips: a short rise and fade. */
    TIP,
}

/**
 * An anchored transient surface: placed next to [anchor] (window px) by [placePopup] within [popBounds], [width]
 * wide (or its own width), at most [maxHeight]; it grows out of the anchor while [visible] and fades out after,
 * then calls [onGone]. [onOutside]: a press anywhere else (null: no catcher — a submenu shares its menu's).
 */
@Composable
fun AnchoredSurface(
    anchor: Rect,
    side: PopSide,
    visible: Boolean,
    onGone: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    align: PopAlign = PopAlign.CENTER,
    gap: Dp = 8.dp,
    width: Dp? = null,
    maxHeight: Dp? = null,
    onOutside: (() -> Unit)? = null,
    overBar: Boolean = false,
    /** A higher ceiling than the top row's (a menu that drops from a control in the top row). */
    minTop: Dp? = null,
    color: Color? = null,
    motion: PopMotion = PopMotion.POPOVER,
    onPlaced: (Rect) -> Unit = {},
    content: @Composable () -> Unit,
) {
    // Reduce motion: no growing in, only the fade. Desktop (YOI-61): fully drawn in its first frame — no grow, no fade
    // in — and a short fade out (no shrink).
    val scale = remember { Animatable(YoinMotion.scaleFrom(if (motion == PopMotion.TIP) 0.96f else 0.94f)) }
    val alpha = remember { Animatable(if (YoinMotion.surfacesOpenInstantly) 1f else 0f) }
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(visible) {
        if (visible) {
            coroutineScope {
                launch { scale.animateTo(1f, YoinMotion.fastSpatialSpring()) }
                launch { alpha.animateTo(1f, if (motion == PopMotion.TIP) YoinMotion.fastEffectsSpec() else YoinMotion.defaultEffectsSpec()) }
            }
        } else {
            coroutineScope {
                launch { scale.animateTo(YoinMotion.scaleFrom(0.97f), YoinMotion.surfaceExitSpec()) }
                launch { alpha.animateTo(0f, YoinMotion.surfaceExitSpec()) }
            }
            gone()
        }
    }
    val placed by rememberUpdatedState(onPlaced)
    val probeId = remember { System.identityHashCode(Any()) }
    Box(Modifier.fillMaxSize()) {
        if (onOutside != null && visible) OutsideCatcher(onOutside)
        val fill = color ?: popColor()
        Layout(
            content = {
                Box(
                    modifier.popSurface(shape, fill).latencyMark(
                        if (motion == PopMotion.TIP) "tip" else if (onOutside != null) "surface" else "surface.passive", probeId,
                        { alpha.value }, { alpha.value >= 0.99f && kotlin.math.abs(scale.value - 1f) < 0.01f },
                    ),
                ) { content() }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val b = popBounds(w, h, density, overBar).let { pb -> minTop?.let { pb.copy(minTop = it.toPx()) } ?: pb }
            val room = (b.maxBottom - b.minTop).coerceAtLeast(0f)
            val maxH = minOf(room, maxHeight?.toPx() ?: room).roundToInt()
            val wPx = width?.roundToPx()
            val child = measurables.first().measure(
                if (wPx != null) Constraints(minWidth = wPx, maxWidth = wPx, maxHeight = maxH) else Constraints(maxWidth = (w - 2 * b.margin).roundToInt().coerceAtLeast(0), maxHeight = maxH),
            )
            val p = placePopup(anchor, child.width.toFloat(), child.height.toFloat(), side, align, gap.toPx(), b)
            layout(constraints.maxWidth, constraints.maxHeight) {
                placed(Rect(Offset(p.x, p.y), androidx.compose.ui.geometry.Size(child.width.toFloat(), child.height.toFloat())))
                child.placeWithLayer(p.x.roundToInt(), p.y.roundToInt()) {
                    val s = scale.value
                    scaleX = s
                    scaleY = s
                    this.alpha = alpha.value.coerceIn(0f, 1f)
                    if (motion == PopMotion.TIP) translationY = (1f - alpha.value) * 4f * density
                    transformOrigin = TransformOrigin(
                        if (child.width > 0) p.originX / child.width else 0.5f,
                        if (child.height > 0) p.originY / child.height else 0.5f,
                    )
                }
            }
        }
    }
}

/**
 * The window's transient layer (drawn last, over the shell): the ? sheet and large dialogs, the popover, the menu,
 * the first-run tip, the toasts and, over everything, a confirm dialog.
 */
@Composable
fun PopupLayer(app: YoinApp) {
    Box(Modifier.fillMaxSize()) {
        Overlays(app)
        PopoverHost(app)
        com.gpo.yoin.desktop.notes.MentionPickerHost(app)
        RichTipHost(app)
        MenuHost(app)
        ToastHost(app)
        ConfirmDialogHost(app)
    }
}
