package com.gpo.yoin.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.gpo.yoin.ui.experience.LocalWindowCovered
import com.gpo.yoin.ui.navigation.zoom.DetailZoomTransitions
import com.gpo.yoin.ui.navigation.zoom.ZoomBackLog

/**
 * What the pages of a [PageStackScene] read from their host: whether the top page has arrived
 * (and no page is flying home over the one beneath), and how much of the page beneath's bar
 * draws over a page going back (DetailZoomController.shellChromeOverPages).
 */
internal class PageStackHost(
    val topSettled: () -> Boolean,
    val chromeOverPages: () -> Float,
    /** How far in the sliding page on top is (DetailZoomController.slideOverProgress). */
    val slideOver: () -> Float = { 0f },
    /** The top page flies home (a snapshot read): the page beneath takes touches already. */
    val topFlying: () -> Boolean = { false },
)

/**
 * The detail pages as one stack, every page composed under the one above it — as the shell is
 * under them all ([ShellUnderPages]). Going back to a page reveals it exactly as it was left:
 * its scroll, its decoded covers, its cards in place for a page to zoom back into, never
 * composed again under the gesture. Owner 2026-12-05: "the underlying page must stay alive like
 * Home".
 *
 * One scene per top page (its key), listing the kept pages as its entries: an entry in two scenes
 * at once (during a push or a pop) is composed in one of them and moved, not composed again
 * (Navigation 3 renders an entry once). The scene does not move: pages animate themselves
 * (DetailZoomTransitions.stillTransform). A page under the top takes no touch and no
 * accessibility focus, and skips drawing — and its per-frame work, through [LocalWindowCovered] —
 * once the top page has arrived. The deepest pages past [MaxKeptPages] are let go (their saved
 * state stays with the back stack) and composed again if they are returned to.
 */
internal class PageStackSceneStrategy<T : Any>(private val host: PageStackHost) : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        if (entries.isEmpty()) return null
        return PageStackScene(
            entries = entries.takeLast(MaxKeptPages),
            previousEntries = entries.dropLast(1),
            host = host,
        )
    }

    companion object {
        /** The top page and up to three beneath it (Home → album → artist → album). */
        const val MaxKeptPages = 4
    }
}

internal class PageStackScene<T : Any>(
    override val entries: List<NavEntry<T>>,
    override val previousEntries: List<NavEntry<T>>,
    private val host: PageStackHost,
) : Scene<T> {
    override val key: Any = entries.last().contentKey

    override val content: @Composable () -> Unit = { PageStack(entries, host) }

    override fun equals(other: Any?): Boolean =
        other is PageStackScene<*> && other.key == key && other.entries == entries &&
            other.previousEntries == previousEntries

    override fun hashCode(): Int = key.hashCode() * 31 + entries.hashCode()

    override fun toString(): String = "PageStackScene(key=$key, pages=${entries.size})"
}

@Composable
private fun <T : Any> PageStack(entries: List<NavEntry<T>>, host: PageStackHost) {
    val top = entries.lastIndex
    // The page beneath the top: its bar draws over the top page going back to it.
    val beneathIsPage = top >= 1 && DetailZoomTransitions.pageKeyOf(entries[top - 1]) != null
    val mirrors = HashMap<Any, ShellChromeMirror>()
    Box(modifier = Modifier.fillMaxSize()) {
        entries.forEachIndexed { index, entry ->
            key(entry.contentKey) {
                val layer = rememberGraphicsLayer()
                val mirror = remember(layer) { ShellChromeMirror(layer) }
                mirrors[entry.contentKey] = mirror
                StackedPage(
                    // Directly beneath the top: seen while the top page moves. Deeper: never.
                    depth = top - index,
                    // The shell's placeholder entry: the shell (outside NavDisplay) guards itself.
                    isPage = DetailZoomTransitions.pageKeyOf(entry) != null,
                    host = host,
                    mirror = mirror,
                ) { entry.Content() }
            }
        }
        if (beneathIsPage) {
            val beneath = mirrors[entries[top - 1].contentKey]
            val origin = remember { arrayOf(Offset.Zero) }
            if (beneath != null) {
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { origin[0] = it.positionInRoot() }
                        .drawBehind {
                            val alpha = host.chromeOverPages()
                            if (alpha <= 0f || !beneath.recorded) return@drawBehind
                            ZoomBackLog.tickSlot("pageBarOver") { "page bar over page alpha=%.2f".format(alpha) }
                            val fading = alpha < 1f
                            if (fading) {
                                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { this.alpha = alpha })
                            }
                            translate(beneath.topLeft.x - origin[0].x, beneath.topLeft.y - origin[0].y) {
                                drawLayer(beneath.layer)
                            }
                            if (fading) drawContext.canvas.restore()
                        },
                )
            }
        }
    }
}

@Composable
private fun StackedPage(
    depth: Int,
    isPage: Boolean,
    host: PageStackHost,
    mirror: ShellChromeMirror,
    content: @Composable () -> Unit,
) {
    val covered = depth > 0
    // Covered pages take no touch and no accessibility focus — except the one a page flies home to
    // (it answers at once). The shell's placeholder entry is guarded by the shell itself.
    val blocked = isPage && covered && !(depth == 1 && host.topFlying())
    val currentDepth by rememberUpdatedState(depth)
    val windowCovered = LocalWindowCovered.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Frozen (no per-frame work, as under a covering window) while hidden at rest.
    val pageCovered: State<Boolean> = remember(windowCovered) {
        derivedStateOf { windowCovered.value || (currentDepth > 0 && (currentDepth > 1 || host.topSettled())) }
    }
    if (ZoomBackLog.enabled()) {
        androidx.compose.runtime.DisposableEffect(Unit) {
            ZoomBackLog.d { "stack slot IN depth=$depth" }
            onDispose { ZoomBackLog.d { "stack slot OUT depth=$currentDepth (the page moves to the next scene, or is gone)" } }
        }
        androidx.compose.runtime.LaunchedEffect(pageCovered) {
            androidx.compose.runtime.snapshotFlow { pageCovered.value }.collect { held ->
                ZoomBackLog.d { "stack page depth=$currentDepth held=$held" }
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (blocked) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                // Directly beneath a page sliding over it: shifts toward the start edge with it.
                translationX = if (currentDepth == 1) {
                    -SlideParallax * size.width * host.slideOver() * if (rtl) -1f else 1f
                } else {
                    0f
                }
            }
            .drawWithContent {
                val d = currentDepth
                if (d == 0 || (d == 1 && !host.topSettled())) drawContent()
            },
    ) {
        CompositionLocalProvider(
            LocalWindowCovered provides pageCovered,
            LocalShellChromeMirror provides mirror,
        ) {
            content()
        }
        if (blocked) {
            // Under a page, an empty spot of the page is not this page's: nothing reaches it.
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
    }
}

