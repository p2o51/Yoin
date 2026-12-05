package com.gpo.yoin.ui.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.ui.experience.LocalWindowCovered
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.gpo.yoin.ui.navigation.zoom.ZoomBackLog
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.ui.LocalNavAnimatedContentScope

/**
 * The shell, composed once for the session, under the in-window pages ([pages]: the NavDisplay,
 * whose root entry only holds the shell's place). Going back to it — a button, or the predictive
 * gesture that previews it under a shrinking page — reveals it exactly as it was left: its scroll,
 * its decoded covers, its seams and cards at rest, nothing composing or entering again (device QA
 * 2026-12-05). While a page is on top ([covered]) the shell takes no touch and no accessibility
 * focus, and once that page has settled ([pageSettled]) it skips drawing altogether.
 */
@Composable
internal fun ShellUnderPages(
    covered: Boolean,
    pageSettled: () -> Boolean,
    chromeOverPages: () -> Float = { 0f },
    // How far in a page sliding directly over the shell is: the shell shifts toward the start edge.
    slideOver: () -> Float = { 0f },
    // Whether the shell takes touches: not under a page — except one flying home.
    takesInput: Boolean = !covered,
    shell: @Composable () -> Unit,
    pages: @Composable () -> Unit,
) {
    val chromeLayer = rememberGraphicsLayer()
    val chrome = remember(chromeLayer) { ShellChromeMirror(chromeLayer) }
    // Hidden at rest under a page: Home's per-frame work holds (the mini player's tick, the wave),
    // as under a covering window.
    val windowCovered = LocalWindowCovered.current
    val currentCovered = rememberUpdatedState(covered)
    val currentPageSettled = rememberUpdatedState(pageSettled)
    val shellCovered = remember(windowCovered) {
        derivedStateOf { windowCovered.value || (currentCovered.value && currentPageSettled.value()) }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    if (ZoomBackLog.enabled()) {
        androidx.compose.runtime.LaunchedEffect(shellCovered) {
            androidx.compose.runtime.snapshotFlow { shellCovered.value }.collect { held ->
                ZoomBackLog.d { "shell held=$held (no draw, per-frame work paused)" }
            }
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        val drawing = remember { booleanArrayOf(true) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!takesInput) Modifier.clearAndSetSemantics {} else Modifier)
                .graphicsLayer {
                    translationX = -SlideParallax * size.width * slideOver() * if (rtl) -1f else 1f
                }
                .drawWithContent {
                    val draw = !(covered && pageSettled())
                    if (draw != drawing[0]) {
                        drawing[0] = draw
                        ZoomBackLog.d { "shell drawing=$draw (covered=$covered)" }
                    }
                    if (draw) drawContent()
                },
        ) {
            CompositionLocalProvider(
                LocalShellChromeMirror provides chrome,
                LocalWindowCovered provides shellCovered,
            ) { shell() }
        }
        // Under a page, an empty spot of the page is not Home's: nothing reaches the shell.
        if (!takesInput) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    },
            )
        }
        pages()
        // The shell's bar, again, over the pages while one goes back (see DetailZoomController.
        // beginBackChrome): the picture the bar has just drawn beneath, at its own place.
        val origin = remember { arrayOf(Offset.Zero) }
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { origin[0] = it.positionInRoot() }
                .drawBehind {
                    val alpha = chromeOverPages()
                    if (covered && alpha > 0f && chrome.recorded) {
                        ZoomBackLog.tickSlot("barOver") {
                            "shell bar over pages alpha=%.2f at=%s size=%s".format(alpha, chrome.topLeft, chrome.layer.size)
                        }
                        // The layer is also the bar beneath: its own alpha stays as it is.
                        val fading = alpha < 1f
                        if (fading) {
                            drawContext.canvas.saveLayer(
                                Rect(Offset.Zero, size),
                                Paint().apply { this.alpha = alpha },
                            )
                        }
                        translate(chrome.topLeft.x - origin[0].x, chrome.topLeft.y - origin[0].y) {
                            drawLayer(chrome.layer)
                        }
                        if (fading) drawContext.canvas.restore()
                    }
                },
        )
    }
}

/** How far the page beneath a sliding page shifts toward the start edge (iOS ~30%). */
internal const val SlideParallax = DetailNav3Transitions.UnderlayParallaxFraction

/** The shell's bar as last drawn (its own pose: scroll-hide, Memories, column), for [ShellUnderPages]. */
internal class ShellChromeMirror(val layer: GraphicsLayer) {
    var topLeft: Offset = Offset.Zero
    var recorded: Boolean = false
}

internal val LocalShellChromeMirror = staticCompositionLocalOf<ShellChromeMirror?> { null }

/**
 * Draws the shell's bar through [LocalShellChromeMirror]'s layer, so the same picture can be drawn
 * again over the pages. Put it outside the bar's own pose (its graphicsLayer).
 */
@Composable
internal fun Modifier.mirroredShellChrome(): Modifier {
    val chrome = LocalShellChromeMirror.current ?: return this
    return this
        .onGloballyPositioned { chrome.topLeft = it.positionInRoot() }
        .drawWithContent {
            chrome.layer.record { this@drawWithContent.drawContent() }
            chrome.recorded = true
            drawLayer(chrome.layer)
        }
}

/**
 * Whether this page, on top, has finished arriving (its NavDisplay transition at rest): then it
 * covers the shell, which skips drawing beneath it. Reported in the apply phase, so the frame a
 * transition starts (a push, a back gesture) already draws the shell again.
 */
@Composable
internal fun ReportPageSettled(isTop: Boolean, onSettled: (Boolean) -> Unit) {
    val transition = LocalNavAnimatedContentScope.current.transition
    // Both states are snapshot state, so this recomposes the moment the transition lands
    // (current catches up with target). Transition.isRunning is not: reading it here left a
    // finished page reported unsettled until something else recomposed it (device QA 2026-12-05).
    val settled = isTop &&
        transition.currentState == EnterExitState.Visible &&
        transition.targetState == EnterExitState.Visible
    val report by rememberUpdatedState(onSettled)
    SideEffect { if (isTop) report(settled) }
}
