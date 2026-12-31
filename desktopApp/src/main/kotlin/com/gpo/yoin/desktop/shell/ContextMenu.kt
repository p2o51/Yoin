package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.app.latencyMark
import com.gpo.yoin.desktop.app.latencyTarget
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.KeyPress
import com.gpo.yoin.desktop.app.PlaylistTarget
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** [letterName]: a playlist's name, for its letter cover when it has no artwork (LetterCover.kt). */
data class MenuHeader(val coverUrl: String?, val title: String, val subtitle: String?, val round: Boolean = false, val letterName: String? = null)

/**
 * One menu item: an icon (or [leading] content, e.g. an avatar), the label, its chord right-aligned; [destructive]
 * items go alone in the last group in the error colour; [submenu] cascades the Add to playlist popover; [checked]
 * shows a check (the active account).
 */
data class MenuAction(
    val icon: ImageVector?,
    val label: String,
    val keys: String? = null,
    val destructive: Boolean = false,
    val checked: Boolean = false,
    val leading: (@Composable () -> Unit)? = null,
    val submenu: PlaylistTarget? = null,
    /** False: the row only says something ("In library"); it takes no highlight, no key and no click. */
    val enabled: Boolean = true,
    val onClick: () -> Unit = {},
)

/**
 * A menu (the popup spec's Menu): a head with the cover and title, then groups of actions, 248 wide with 32 rows. At
 * [windowPosition] (the pointer, window px) — or below the [anchor] control, end-aligned. [target] is what was
 * right-clicked (its key): that row or cover keeps a primary ring while the menu is open.
 */
data class MenuSpec(
    val windowPosition: Offset,
    val header: MenuHeader?,
    val groups: List<List<MenuAction>>,
    val target: String? = null,
    val anchor: String? = null,
    val width: Dp = 248.dp,
    /** Open with the first submenu already cascaded (dev screenshots, tests). */
    val openSubmenu: Boolean = false,
    /** [groups] as they are now, read while the menu is open: a row whose state is still being asked for comes in then. */
    val live: (() -> List<List<MenuAction>>)? = null,
)

object MenuTags {
    const val MENU = "menu"
    const val SUBMENU = "menu.submenu"
    fun row(label: String) = "menu.row.$label"
}

/**
 * Opens [build]'s menu on a secondary click (right-click, or a two-finger click) at the pointer.
 * [onOpen] receives the spec ([YoinApp.openMenu]).
 */
fun Modifier.contextMenu(onOpen: (MenuSpec) -> Unit, build: (Offset) -> MenuSpec?): Modifier {
    val holder = arrayOfNulls<LayoutCoordinates>(1)
    return this.onGloballyPositioned { holder[0] = it }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                    val local = e.changes.first().position
                    val origin = holder[0]?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
                    build(origin + local)?.let(onOpen)
                    e.changes.forEach { it.consume() }
                }
            }
        }
    }
}

/** The ring a right-clicked row or cover keeps while its menu is open (1.5 dp primary, a 10 % primary wash). */
@Composable
fun Modifier.menuTargetRing(app: YoinApp, key: String, shape: Shape): Modifier =
    if (app.menu?.target == key) {
        this.border(1.5.dp, MaterialTheme.colorScheme.primary, shape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), shape)
    } else {
        this
    }

/** Draws [YoinApp.menu]. */
@Composable
fun MenuHost(app: YoinApp) {
    Presence(app.menu) { spec, visible, onGone -> PopMenu(app, spec, visible, onGone) }
}

/**
 * The menu: one highlight (hover and keys move the same one), ↑ ↓ wrap, Home / End, ↩ chooses, → opens the
 * submenu, ← closes it, a letter jumps to the next item starting with it, Esc closes. The Add to playlist submenu
 * opens after 120 ms of hover (or →), 6 to the right of the menu, and stays open while the pointer travels toward it
 * (the safe triangle); a click outside commits it and closes both.
 */
@Composable
private fun PopMenu(app: YoinApp, spec: MenuSpec, visible: Boolean, onGone: () -> Unit) {
    val groups = spec.live?.invoke() ?: spec.groups
    val actions = groups.flatten()
    var hl by remember { mutableIntStateOf(-1) }
    var sub by remember { mutableStateOf<Int?>(null) }
    // A row that came in or went moves the ones under it: the highlight and the submenu stay on theirs.
    val labels = actions.map { it.label }
    val shownLabels = remember { arrayOf(labels) }
    if (shownLabels[0].size != labels.size) {
        fun moved(i: Int) = labels.indexOf(shownLabels[0].getOrNull(i))
        hl = moved(hl)
        sub = sub?.let(::moved)?.takeIf { it >= 0 }
    }
    shownLabels[0] = labels
    var subState by remember { mutableStateOf<PlaylistPopoverState?>(null) }
    val rowRects = remember { HashMap<Int, Rect>() }
    val menuRect = remember { arrayOf(Rect.Zero) }
    val subRect = remember { arrayOf(Rect.Zero) }
    val pointer = remember { arrayOf(Offset.Unspecified, Offset.Unspecified) } // now, where it left the submenu's row
    val scope = rememberCoroutineScope()
    var timer by remember { mutableStateOf<Job?>(null) }
    val density = LocalDensity.current.density

    fun close() {
        if (app.menu == spec) app.menu = null
    }
    fun closeSub() {
        subState?.cancel()
        sub = null
        subState = null
    }
    fun openSub(i: Int) {
        timer?.cancel()
        val target = actions[i].submenu ?: return
        if (sub == i) return
        subState?.cancel()
        sub = i
        subState = PlaylistPopoverState(app, target)
    }
    fun choose(i: Int) {
        val a = actions.getOrNull(i)?.takeIf { it.enabled } ?: return
        if (a.submenu != null) {
            openSub(i)
        } else {
            close()
            a.onClick()
        }
    }
    /** Inside the triangle from where the pointer left the submenu's row to the submenu's near edge. */
    fun towardSub(): Boolean {
        val p = pointer[0]
        val apex = pointer[1]
        val r = subRect[0]
        if (!p.isSpecified || !apex.isSpecified || r == Rect.Zero) return false
        val edgeX = if (r.left >= apex.x) r.left else r.right
        return pointInTriangle(p, apex, Offset(edgeX, r.top), Offset(edgeX, r.bottom))
    }
    fun hover(i: Int) {
        val prev = hl
        if (prev == sub && i != sub) pointer[1] = pointer[0]
        hl = i
        timer?.cancel()
        val a = actions[i]
        timer = scope.launch {
            if (a.submenu != null) {
                delay(SUBMENU_DELAY_MS)
                openSub(i)
            } else if (sub != null && sub != i) {
                // Give the pointer a moment while it is on its way to the submenu.
                var waited = 0
                do {
                    delay(SUBMENU_DELAY_MS)
                    waited++
                } while (towardSub() && waited < 4)
                if (hl == i) closeSub()
            }
        }
    }

    LaunchedEffect(spec) {
        if (spec.openSubmenu) {
            val i = actions.indexOfFirst { it.submenu != null }
            if (i >= 0) {
                hl = i
                delay(SUBMENU_DELAY_MS + 60)
                openSub(i)
            }
        }
    }
    KeyLayerEffect(app, enabled = visible) { k ->
        val n = actions.size
        /** The first row from [from] on, [step] at a time, that can be chosen. */
        fun choosable(from: Int, step: Int): Int = (0 until n).map { (from + it * step).mod(n) }.firstOrNull { actions[it].enabled } ?: -1
        when (k.key) {
            PopKey.DOWN -> hl = choosable(if (hl < 0) 0 else hl + 1, 1)
            PopKey.UP -> hl = choosable(if (hl < 0) n - 1 else hl - 1, -1)
            PopKey.HOME -> hl = choosable(0, 1)
            PopKey.END -> hl = choosable(n - 1, -1)
            PopKey.ENTER, PopKey.SPACE -> if (hl >= 0) choose(hl)
            PopKey.RIGHT -> if (hl >= 0 && actions[hl].submenu != null) openSub(hl)
            PopKey.LEFT -> if (sub != null) closeSub()
            PopKey.ESCAPE -> close()
            PopKey.CHAR -> k.char?.lowercaseChar()?.let { ch ->
                val match = { j: Int -> actions[j].enabled && actions[j].label.firstOrNull()?.lowercaseChar() == ch }
                val next = (hl + 1 until n).firstOrNull(match) ?: (0 until n).firstOrNull(match)
                if (next != null) hl = next
            }
            PopKey.CMD_ENTER -> return@KeyLayerEffect false
            PopKey.TAB, PopKey.SHIFT_TAB -> Unit
        }
        true
    }

    val anchorRect = spec.anchor?.let { app.anchors[it] } ?: Rect(spec.windowPosition, Size.Zero)
    AnchoredSurface(
        anchor = anchorRect,
        side = if (spec.anchor != null) PopSide.BELOW else PopSide.POINT,
        align = PopAlign.END,
        gap = if (spec.anchor != null) 6.dp else 0.dp,
        visible = visible,
        onGone = { app.returnFocus(spec.anchor); onGone() },
        shape = YoinShapeTokens.Large,
        width = spec.width,
        minTop = if (spec.anchor != null) 8.dp else null,
        onOutside = {
            subState?.commit()
            close()
        },
        onPlaced = { menuRect[0] = it },
        modifier = Modifier.testTag(MenuTags.MENU),
    ) {
        val origin = remember { arrayOf(Offset.Zero) }
        Column(
            Modifier.padding(6.dp)
                .onGloballyPositioned { origin[0] = it.positionInRoot() }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            e.changes.firstOrNull()?.let { pointer[0] = origin[0] + it.position }
                        }
                    }
                },
        ) {
            spec.header?.let { h ->
                Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverImage(
                        h.coverUrl, Modifier.size(40.dp), if (h.round) CircleShape else YoinArtworkShapes.Thumb, requestSize = 80.dp,
                        fallbackIcon = if (h.letterName != null) YoinSymbols.Playlist else YoinSymbols.MusicNote, letterName = h.letterName,
                    )
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(h.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        h.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            var index = 0
            groups.forEachIndexed { gi, group ->
                if (gi > 0 || spec.header != null) MenuDivider()
                group.forEach { a ->
                    val i = index++
                    MenuRow(
                        a, highlighted = hl == i && a.enabled, subOpen = sub == i,
                        onHover = { hover(i) },
                        onClick = { choose(i) },
                        onPlaced = { rowRects[i] = it },
                    )
                }
            }
        }
    }
    val s = sub
    val st = subState
    if (s != null && st != null) {
        val row = rowRects[s] ?: Rect.Zero
        val m = menuRect[0]
        // The submenu's search field sits level with its row (the popover's top 58 above the row's top).
        val lift = 58f * density
        val subAnchor = Rect(m.left, row.top - lift, m.right, row.top - lift + row.height)
        KeyLayerEffect(app, enabled = visible) { k ->
            st.onKey(
                k, inSubmenu = true,
                close = { commit ->
                    if (commit) {
                        st.commit()
                        close()
                    } else {
                        closeSub()
                    }
                },
                back = { closeSub() },
            )
        }
        AnchoredSurface(
            anchor = subAnchor,
            side = PopSide.RIGHT,
            gap = 6.dp,
            visible = visible,
            onGone = {},
            shape = YoinShapeTokens.LargeIncreased,
            width = 360.dp,
            onPlaced = { subRect[0] = it },
            modifier = Modifier.testTag(MenuTags.SUBMENU).pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.type == PointerEventType.Enter || e.type == PointerEventType.Move) {
                            if (hl != s) {
                                timer?.cancel()
                                hl = s
                            }
                        }
                    }
                }
            },
        ) {
            PlaylistPopoverContent(app, st, maxList = 300.dp) { commit ->
                if (commit) {
                    st.commit()
                    close()
                } else {
                    closeSub()
                }
            }
        }
    }
}

const val SUBMENU_DELAY_MS = 120L

private val MenuRowShape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)

private val Offset.isSpecified: Boolean get() = this != Offset.Unspecified && !x.isNaN()

/** Whether [p] lies in the triangle [a] [b] [c] (the submenu's safe triangle). */
fun pointInTriangle(p: Offset, a: Offset, b: Offset, c: Offset): Boolean {
    fun sign(p1: Offset, p2: Offset, p3: Offset) = (p1.x - p3.x) * (p2.y - p3.y) - (p2.x - p3.x) * (p1.y - p3.y)
    val d1 = sign(p, a, b)
    val d2 = sign(p, b, c)
    val d3 = sign(p, c, a)
    val neg = d1 < 0 || d2 < 0 || d3 < 0
    val pos = d1 > 0 || d2 > 0 || d3 > 0
    return !(neg && pos)
}

@Composable
private fun MenuDivider() {
    Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)))
}

/** A 32-tall row, radius 10 (16 − the 6 inset): highlight = secondaryContainer; destructive = error, errorContainer lit. */
/** A row that only says something (Material's disabled content). */
private const val DISABLED_ALPHA = 0.38f

@Composable
private fun MenuRow(a: MenuAction, highlighted: Boolean, subOpen: Boolean, onHover: () -> Unit, onClick: () -> Unit, onPlaced: (Rect) -> Unit) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hover by androidx.compose.runtime.rememberUpdatedState(onHover)
    val isHighlighted by androidx.compose.runtime.rememberUpdatedState(highlighted)
    val lit = highlighted || subOpen
    val bg = when {
        lit && a.destructive -> c.errorContainer
        lit -> c.secondaryContainer
        else -> Color.Transparent
    }
    val ink = when {
        lit && a.destructive -> c.onErrorContainer
        a.destructive -> c.error
        lit -> c.onSecondaryContainer
        else -> c.onSurface
    }
    val quiet = when {
        lit && a.destructive -> c.onErrorContainer
        a.destructive -> c.error
        lit -> c.onSecondaryContainer
        else -> c.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().height(32.dp).testTag(MenuTags.row(a.label))
            .latencyTarget("menu:" + a.label).then(if (lit) Modifier.latencyMark("menu.hl", a.label) else Modifier)
            .onGloballyPositioned { if (it.isAttached) onPlaced(Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))) }
            .clip(MenuRowShape).background(bg)
            // YOI-61 phase 3: the highlight moves in the pointer handler itself, drawn in the next frame (it was set
            // from a LaunchedEffect on the hover state: one frame late). A move takes it back after the keys moved it away.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Enter ||
                            (e.type == androidx.compose.ui.input.pointer.PointerEventType.Move && !isHighlighted)
                        ) {
                            hover()
                        }
                    }
                }
            }
            .clickable(source, null, enabled = a.enabled, onClick = onClick)
            .alpha(if (a.enabled) 1f else DISABLED_ALPHA)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            a.leading != null -> a.leading.invoke()
            a.icon != null -> Icon(a.icon, null, Modifier.size(18.dp), tint = quiet)
            else -> Spacer(Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(a.label, color = ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        when {
            a.submenu != null -> Icon(YoinSymbols.ChevronRight, null, Modifier.size(16.dp), tint = quiet)
            a.checked -> Icon(YoinSymbols.Check, null, Modifier.size(18.dp), tint = quiet)
            a.keys != null -> Text(platformKeys(a.keys), style = MaterialTheme.typography.labelMedium, color = quiet)
        }
    }
}
