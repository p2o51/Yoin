package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.pages.CompactHome
import com.gpo.yoin.desktop.pages.LibraryPage
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import kotlin.math.roundToInt

/** Test tags of the two rooms. */
object RoomTags {
    const val LIBRARY = "rooms.library"
    const val PAGE = "rooms.page"
}

/** The Library's saved state (its scroll) in the shell's holder: one Library, kept across the swap and the pages opened from it. */
private const val LIBRARY_STATE = "library"

/**
 * The window's two rooms (YOI-93, the owner: "Home and Library side by side, one large and one small"). Library is the
 * left room, the page the right one; one edge between them moves:
 *
 *  - **collapsed** (the default): the Library is its rail ([LibraryRail], 76 dp) and the right room is the page —
 *    Home, or whatever is open — large;
 *  - **expanded** (⌘B, the top row's Library key, View › Expand Library, ⌘2): the Library — the whole Library page:
 *    Inbox, the filters, sort, grid / list — takes the large room, and Home shrinks into the compact room on the right
 *    ([CompactHome], [ShellLayout.Metrics.compactHomeWidth]); with too little room (the panel open on a narrow window)
 *    compact Home steps aside.
 *
 * Why the right for compact Home: the Library grows out of its own rail and Home keeps its side, so the swap is one
 * edge gliding across the window — each room keeps its place, nothing crosses or teleports. The swap ([progress]
 * 0 → 1) glides on [YoinMotion.swapSpec] when toggled where you are; a page change (Back to the expanded Library, an
 * album opened from it) snaps, as pages do on the desktop (YOI-61). Each room's contents keep their own width during
 * the glide (no reflow per frame): the Library is laid out at its final width and uncovered from the left edge, the
 * page / compact Home stay anchored to the right; the outgoing contents fade out early, the incoming ones in late, and
 * each room's tint follows (the large room's gradient, the small room's flat surface). Reduce motion: the rooms take
 * their sizes at once and only the contents cross-fade. Only one content per room is composed at rest, so focus and
 * Tab order are the visible ones: top row → Library (rail or page) → page or compact Home → panel → bar.
 */
@Composable
fun LibraryHomeRooms(
    app: YoinApp,
    m: ShellLayout.Metrics,
    pages: SaveableStateHolder,
    modifier: Modifier = Modifier,
    page: @Composable () -> Unit,
) {
    val target = if (m.libraryExpanded) 1f else 0f
    val progress = remember { Animatable(target) }
    LaunchedEffect(target) {
        if (progress.value == target) return@LaunchedEffect
        if (app.nav.libraryChangeAnimates) progress.animateTo(target, YoinMotion.swapSpec()) else progress.snapTo(target)
    }
    // A page change (Back to the expanded Library, a page opened from it) shows the new state in its first frame.
    val glide = app.nav.libraryChangeAnimates
    val fade = { if (glide) progress.value.coerceIn(0f, 1f) else target }
    // Reduce motion: the edge jumps, the contents still cross-fade.
    val edge = { if (YoinMotion.reduced) target else fade() }
    val collapsedDrawn by remember { derivedStateOf { progress.value < 1f } }
    val expandedDrawn by remember { derivedStateOf { progress.value > 0f } }
    val showCollapsed = if (glide) collapsedDrawn else target < 1f
    val showExpanded = if (glide) expandedDrawn else target > 0f
    // The rail's shelf is read here, so the rail comes back drawn after the Library was expanded.
    val (shelfLoad, _) = rememberLoad(app.libraryEpoch) { loadShelf(app) }
    val shelf = (shelfLoad as? Load.Ready)?.value.orEmpty()

    val scheme = MaterialTheme.colorScheme
    val small = scheme.surfaceContainerLow
    val large = Brush.linearGradient(listOf(lerpTo(scheme.surfaceContainerLowest, scheme.primaryContainer, 0.42f), scheme.surfaceContainerLowest))

    BoxWithConstraints(modifier) {
        val gap = ShellLayout.GAP
        val rail = ShellLayout.RAIL_COLLAPSED
        val home = m.compactHomeWidth
        val rooms = maxWidth.value
        val libraryW = if (home > 0) rooms - gap - home else rooms
        val pageW = rooms - gap - rail
        Layout(
            content = {
                // The Library's room: the rail, or the Library page uncovered from the left.
                Box(
                    Modifier.testTag(RoomTags.LIBRARY).clip(YoinShapeTokens.ExtraLarge).drawBehind {
                        drawRect(small)
                        drawRect(large, alpha = edge())
                    },
                ) {
                    if (showCollapsed) {
                        Box(Modifier.contentWidth(rail.dp, alignEnd = false).graphicsLayer { alpha = fadeOut(fade()) }) {
                            LibraryRail(app, m, shelf = shelf)
                        }
                    }
                    if (showExpanded) {
                        Box(Modifier.contentWidth(libraryW.dp, alignEnd = false).graphicsLayer { alpha = fadeIn(fade(), 0.3f) }) {
                            pages.SaveableStateProvider(LIBRARY_STATE) {
                                CompositionLocalProvider(LocalMainWidth provides libraryW) {
                                    LibraryPage(app, onCollapse = { app.nav.setLibraryExpanded(false) })
                                }
                            }
                        }
                    }
                }
                // The page's room: the page open (Home, an album …) large, or compact Home, both kept to the right edge.
                Box(
                    Modifier.testTag(RoomTags.PAGE).clip(YoinShapeTokens.ExtraLarge).drawBehind {
                        drawRect(small)
                        drawRect(large, alpha = 1f - edge())
                    },
                ) {
                    if (showCollapsed) {
                        Box(Modifier.contentWidth(pageW.dp, alignEnd = true).graphicsLayer { alpha = fadeOut(fade()) }) {
                            page()
                        }
                    }
                    if (showExpanded && home > 0) {
                        Box(Modifier.contentWidth(home.dp, alignEnd = true).graphicsLayer { alpha = fadeIn(fade(), 0.55f) }) {
                            CompactHome(app, home)
                        }
                    }
                }
            },
        ) { measurables, c ->
            val w = c.maxWidth
            val h = c.maxHeight
            val p = edge()
            val gapPx = gap.dp.roundToPx()
            val railPx = rail.dp.roundToPx()
            val homePx = home.dp.roundToPx()
            // The Library's width: the rail's, gliding to all but compact Home (and the gap before it).
            val libraryFull = if (homePx > 0) w - gapPx - homePx else w
            val a = (railPx + (libraryFull - railPx) * p).roundToInt().coerceIn(0, w)
            // Without compact Home the gap closes with the glide.
            val between = if (homePx > 0) gapPx else (gapPx * (1f - p)).roundToInt()
            val b = (w - a - between).coerceAtLeast(0)
            val pa = measurables[0].measure(Constraints.fixed(a, h))
            val pb = measurables[1].measure(Constraints.fixed(b, h))
            layout(w, h) {
                pa.place(0, 0)
                if (b > 0) pb.place(a + between, 0)
            }
        }
    }
}

/**
 * A room's content at its own [width] (at least the room's): during the glide it keeps its layout and the room's edge
 * uncovers or covers it — from the left edge, or kept to the right one ([alignEnd]); at rest it fills the room.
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
