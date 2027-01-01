package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.pages.LibraryPage
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.library_collapse
import com.gpo.yoin.desktop.res.rail_expand
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Library panel, the gap and the page. */
object ShellTags {
    const val LIBRARY = "shell.library"
    const val GUTTER = "shell.gutter"
    const val PAGE = "shell.page"
}

/** The full-screen Library's saved state (its scroll) in the shell's holder: kept across full screen and the pages opened from it. */
private const val LIBRARY_STATE = "library"

/**
 * The Library panel beside the page (YOI-93; the owner: "Library is always there; the gap between it and Home can be
 * dragged, as on Spotify's site"). Left to right:
 *
 *  - **the Library panel**: the rail of covers (collapsed, [ShellLayout.RAIL_COLLAPSED]) or, open, [LibraryPanel] —
 *    title, Search / Full screen / Collapse, filters, the library as rows. Its width is the user's: drag the gap
 *    ([ShellLayout.dragWidth]: under the snap it folds to the rail; the most is [ShellLayout.Metrics.libraryMaxWidth]),
 *    click the gap (YOI-250) or ⌘B to fold / unfold. Width and state are kept (settings `libraryWidth`, `railExpanded`).
 *  - **the gap** ([ShellLayout.GAP]): the hand, the resize cursor while it is dragged, a hairline while hovered or dragged.
 *  - **the page** (Home or whatever is open) in the rest, laid out live as the gap moves: Home picks one or two
 *    columns by its width ([ShellLayout.homeTwoColumns]) — one column is the phone's Home, not a list.
 *
 * **Full screen** (the panel's key, ⌘2, View › Library) is a state of the place you're on
 * ([com.gpo.yoin.desktop.app.Navigator.libraryFullScreen]): the panel grows over the page into the whole Library
 * ([LibraryPage]); Back / Forward and opened pages treat it as YOI-93 round 1 treated the expanded Library. Fold / unfold
 * and full screen glide on [YoinMotion.swapSpec] (≈ 300 ms, critically damped); a drag follows the pointer; a page change
 * snaps (YOI-61). Reduce motion: sizes change at once, contents only cross-fade. Only what shows is composed, so Tab goes
 * top row → Library → page → panel → bar.
 */
@Composable
fun LibraryAndPage(
    app: YoinApp,
    m: ShellLayout.Metrics,
    pages: SaveableStateHolder,
    modifier: Modifier = Modifier,
    page: @Composable () -> Unit,
) {
    // The panel's width: a drag follows the pointer; folding / unfolding glides; a window resize follows at once.
    val dragging = app.libraryDragWidth
    val target = dragging ?: m.libraryWidth
    val width = remember { Animatable(target) }
    val lastOpen = remember { booleanArrayOf(m.libraryOpen) }
    LaunchedEffect(target, dragging != null) {
        val toggled = lastOpen[0] != m.libraryOpen
        lastOpen[0] = m.libraryOpen
        if (toggled && dragging == null && !YoinMotion.reduced) width.animateTo(target, YoinMotion.swapSpec()) else width.snapTo(target)
    }
    // Full screen: 0 → 1.
    val fullTarget = if (app.libraryFullScreen) 1f else 0f
    val full = remember { Animatable(fullTarget) }
    LaunchedEffect(fullTarget) {
        if (full.value == fullTarget) return@LaunchedEffect
        if (app.nav.libraryChangeAnimates) full.animateTo(fullTarget, YoinMotion.swapSpec()) else full.snapTo(fullTarget)
    }
    val glide = app.nav.libraryChangeAnimates
    val fade = if (glide) full.value.coerceIn(0f, 1f) else fullTarget
    val edge = if (YoinMotion.reduced) fullTarget else fade
    // The rail's shelf is read here, so the rail and the panel come back drawn.
    val (shelfLoad, _) = rememberLoad(app.libraryEpoch) { loadShelf(app) }
    val shelf = (shelfLoad as? Load.Ready)?.value.orEmpty()

    val scheme = MaterialTheme.colorScheme
    val small = scheme.surfaceContainerLow
    val large = Brush.linearGradient(listOf(lerpTo(scheme.surfaceContainerLowest, scheme.primaryContainer, 0.42f), scheme.surfaceContainerLowest))

    BoxWithConstraints(modifier) {
        val rooms = maxWidth.value
        val library = width.value.coerceIn(ShellLayout.RAIL_COLLAPSED, rooms)
        val libraryRoom = library + (rooms - library) * edge
        val gap = ShellLayout.GAP * (1f - edge)
        val pageRoom = (rooms - libraryRoom - gap).coerceAtLeast(0f)
        val pageW = rooms - ShellLayout.GAP - library
        val railAlpha = (1f - (library - ShellLayout.RAIL_COLLAPSED) / 70f).coerceIn(0f, 1f) * fadeOut(fade)
        val panelAlpha = ((library - 130f) / 90f).coerceIn(0f, 1f) * fadeOut(fade)
        // The gap moves away under the pointer: a double-click's second click would open whatever row has come there.
        val clicked = remember { longArrayOf(Long.MIN_VALUE) }
        Row(Modifier.fillMaxSize().ignoreClicksAfter(clicked)) {
            Box(
                Modifier.width(libraryRoom.dp).fillMaxHeight().testTag(ShellTags.LIBRARY).clip(YoinShapeTokens.ExtraLarge).drawBehind {
                    drawRect(small)
                    if (edge > 0f) drawRect(large, alpha = edge)
                },
            ) {
                if (railAlpha > 0f) {
                    Box(Modifier.contentWidth(ShellLayout.RAIL_COLLAPSED.dp, alignEnd = false).graphicsLayer { alpha = railAlpha }) { LibraryRail(app, shelf) }
                }
                if (panelAlpha > 0f) {
                    Box(Modifier.contentWidth(maxOf(library, ShellLayout.LIBRARY_MIN_OPEN).dp, alignEnd = false).graphicsLayer { alpha = panelAlpha }) {
                        LibraryPanel(app, shelf)
                    }
                }
                if (fade > 0f) {
                    Box(Modifier.contentWidth(rooms.dp, alignEnd = false).graphicsLayer { alpha = fadeIn(fade, 0.3f) }) {
                        pages.SaveableStateProvider(LIBRARY_STATE) {
                            CompositionLocalProvider(LocalMainWidth provides rooms) {
                                LibraryPage(app, onExitFullScreen = { app.nav.setLibraryFullScreen(false) })
                            }
                        }
                    }
                }
            }
            if (gap > 0.5f) Gutter(app, m, { width.value }, { clicked[0] = it }, Modifier.width(gap.dp).zIndex(1f))
            if (pageRoom > 0.5f) {
                Box(Modifier.width(pageRoom.dp).fillMaxHeight().testTag(ShellTags.PAGE).clip(YoinShapeTokens.ExtraLarge).background(large)) {
                    if (fade < 1f) {
                        Box(Modifier.contentWidth(pageW.dp, alignEnd = true).graphicsLayer { alpha = fadeOut(fade) }) {
                            CompositionLocalProvider(LocalMainWidth provides pageW) { page() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The gap between the Library and the page: a click folds / unfolds the Library (51, YOI-250; a double-click is one click
 * with a slip), a drag sizes it (it follows the pointer; under the snap it folds to the rail). The hand over it, the
 * resize cursor while it is dragged, a hairline while hovered or dragged. It can be hit [GutterReach] into the page too.
 */
@Composable
private fun Gutter(app: YoinApp, m: ShellLayout.Metrics, current: () -> Float, onClicked: (uptimeMs: Long) -> Unit, modifier: Modifier) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val max by rememberUpdatedState(m.libraryMaxWidth)
    val label = stringResource(if (m.libraryOpen) Res.string.library_collapse else Res.string.rail_expand)
    val line = when {
        dragging -> MaterialTheme.colorScheme.primary
        hovered -> MaterialTheme.colorScheme.outline
        else -> Color.Transparent
    }
    Box(modifier.fillMaxHeight().testTag(ShellTags.GUTTER)) {
        Box(Modifier.align(Alignment.Center).padding(vertical = 24.dp).width(2.dp).fillMaxHeight().clip(CircleShape).background(line))
        Box(
            Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).width(ShellLayout.GAP.dp + GutterReach)
                .hoverable(hover)
                .pointerHoverIcon(if (dragging) PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)) else PointerIcon.Hand)
                .pointerInput(Unit) {
                    var raw = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            raw = current()
                            dragging = true
                        },
                        onDragEnd = {
                            dragging = false
                            app.endLibraryDrag()
                        },
                        onDragCancel = {
                            dragging = false
                            app.endLibraryDrag()
                        },
                    ) { change, dx ->
                        change.consume()
                        raw += dx.toDp().value
                        app.dragLibrary(ShellLayout.dragWidth(raw, max))
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                        onClicked(up.uptimeMillis)
                        app.toggleLibrary()
                    }
                }
                .semantics {
                    contentDescription = label
                    role = Role.Button
                    onClick { app.toggleLibrary(); true }
                },
        )
    }
}

/** Takes every press that comes within a double-click of [at] (uptime, ms), before anything inside sees it. */
private fun Modifier.ignoreClicksAfter(at: LongArray): Modifier = pointerInput(at) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val now = e.changes.first().uptimeMillis
            if (at[0] != Long.MIN_VALUE && now > at[0] && now - at[0] <= viewConfiguration.doubleTapTimeoutMillis && e.type != PointerEventType.Scroll) {
                e.changes.forEach { if (it.pressed != it.previousPressed) it.consume() }
            }
        }
    }
}

/** How far into the page the gap still takes a press: 8 dp alone is a thin thing to hit. */
private val GutterReach = 6.dp

/**
 * A room's content at its own [width] (at least the room's): while the room grows or shrinks it keeps its layout and the
 * room's edge uncovers or covers it — from the left edge, or kept to the right one ([alignEnd]); at rest it fills the room.
 */
private fun Modifier.contentWidth(width: Dp, alignEnd: Boolean): Modifier = this.layout { measurable, c ->
    val w = maxOf(c.maxWidth, width.roundToPx())
    val placeable = measurable.measure(Constraints.fixed(w, c.maxHeight))
    layout(c.maxWidth, c.maxHeight) { placeable.place(if (alignEnd) c.maxWidth - w else 0, 0) }
}

/** The outgoing contents: gone by 30 % of the glide (either way), so the two never read on top of each other. */
private fun fadeOut(p: Float) = (1f - p / 0.3f).coerceIn(0f, 1f)

/** The incoming contents: from [from] of the glide to its end. */
private fun fadeIn(p: Float, from: Float) = ((p - from) / (1f - from)).coerceIn(0f, 1f)
