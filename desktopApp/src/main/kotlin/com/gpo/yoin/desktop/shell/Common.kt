package com.gpo.yoin.desktop.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.border
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.error_unavailable_win
import com.gpo.yoin.desktop.res.error_load
import com.gpo.yoin.desktop.res.error_sign_in_again
import com.gpo.yoin.desktop.res.error_unavailable
import com.gpo.yoin.desktop.res.error_unreachable
import com.gpo.yoin.desktop.res.retry
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** "⌘" on the Mac for the chords the prototype wrote with Ctrl. Shown through [platformKeys]: Ctrl on Windows. */
const val CMD = "⌘"

/**
 * Key hints as this OS writes them. Chords are written the Mac's way (⌘ ⇧ ⌥, as in the menus); off the Mac (YOI-75)
 * ⌘ is Ctrl, ⌥ Alt and ⇧ Shift, a modifier glued to a key gets a "+" ("⌘←" → "Ctrl+←"), and modifiers come in
 * Windows' order, Ctrl, Alt, Shift ("⇧⌘ D" → "Ctrl+Shift D", "⇧ ⌘ D" → "Ctrl Shift D"). Spaces split key caps.
 */
fun platformKeys(keys: String, mac: Boolean = com.gpo.yoin.desktop.DesktopOs.isMac): String {
    if (mac) return keys
    val names = mapOf('⌘' to "Ctrl", '⌥' to "Alt", '⇧' to "Shift")
    val order = listOf("Ctrl", "Alt", "Shift")
    val tokens = keys.split(" ").map { token ->
        val mods = token.takeWhile { it in names }
        val rest = token.drop(mods.length)
        val modNames = mods.map { names.getValue(it) }.sortedBy(order::indexOf)
        (modNames + listOfNotNull(rest.ifEmpty { null })).joinToString("+")
    }
    // A run of caps that are only modifiers (⌘ ⇧ P) is put in Windows' order too.
    val out = tokens.toMutableList()
    var i = 0
    while (i < out.size) {
        if (out[i] in order) {
            var j = i
            while (j < out.size && out[j] in order) j++
            val run = out.subList(i, j).sortedBy(order::indexOf)
            for (k in run.indices) out[i + k] = run[k]
            i = j
        } else {
            i++
        }
    }
    return out.joinToString(" ")
}

/** [mac]'s words on the Mac, [win]'s elsewhere: strings that name the machine or its player ("this Mac", AirPlay). */
fun osRes(
    mac: org.jetbrains.compose.resources.StringResource,
    win: org.jetbrains.compose.resources.StringResource,
): org.jetbrains.compose.resources.StringResource = if (com.gpo.yoin.desktop.DesktopOs.isMac) mac else win

/** A sentence with chords in it ("press ⌘N"), each chord written as this OS does ([platformKeys]). */
fun platformText(text: String, mac: Boolean = com.gpo.yoin.desktop.DesktopOs.isMac): String =
    if (mac) text else Regex("[⌘⌥⇧]+[^\\s，。,.)）]*").replace(text) { platformKeys(it.value, mac) }

/** The return key: ↵ (alone in a text run, ↩ falls back to the colour emoji font on macOS). */
const val RETURN_KEY = "↵"

/** When the last tooltip went away: within [TIP_WARM_MS] the next one shows at once (moving along a row of keys). */
private object TipWarmth {
    @Volatile
    var hiddenAt = 0L
}

const val TIP_DELAY_MS = 450L
const val TIP_WARM_MS = 600L

/**
 * A hover tooltip naming the control and its chord (prototype data-tip "Label|Keys", the popup spec's Tooltip):
 * inverse surface, radius 8, the label and its keys as caps; after 450 ms of hover, at once within 600 ms of the last
 * one; it fades in with a short rise and goes on leave, a press or a scroll. Never an action in it.
 */
@Composable
fun Tip(label: String, keys: String? = null, above: Boolean = false, enabled: Boolean = true, content: @Composable () -> Unit) {
    // [enabled] = false keeps the same composition (a gesture under way on [content] isn't torn down) and shows nothing.
    var hovering by remember { mutableStateOf(false) }
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(hovering, enabled) {
        if (hovering && enabled) {
            val warm = System.currentTimeMillis() - TipWarmth.hiddenAt < TIP_WARM_MS
            if (!warm) kotlinx.coroutines.delay(TIP_DELAY_MS)
            show = true
        } else {
            if (show) TipWarmth.hiddenAt = System.currentTimeMillis()
            show = false
        }
    }
    Box(
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    when (e.type) {
                        androidx.compose.ui.input.pointer.PointerEventType.Enter -> hovering = true
                        androidx.compose.ui.input.pointer.PointerEventType.Exit -> hovering = false
                        androidx.compose.ui.input.pointer.PointerEventType.Press,
                        androidx.compose.ui.input.pointer.PointerEventType.Scroll,
                        -> { hovering = false; show = false }
                    }
                }
            }
        },
    ) {
        content()
        if (show && enabled) {
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
            androidx.compose.ui.window.Popup(
                popupPositionProvider = remember(above, gap) { TipPosition(above, gap) },
                properties = androidx.compose.ui.window.PopupProperties(focusable = false),
            ) { TipBubble(label, keys) }
        }
    }
}

private class TipPosition(val above: Boolean, val gap: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(4, (windowSize.width - popupContentSize.width - 4).coerceAtLeast(4))
        val up = anchorBounds.top - gap - popupContentSize.height
        val down = anchorBounds.bottom + gap
        val y = if (above) (if (up >= 4) up else down) else (if (down + popupContentSize.height <= windowSize.height - 4) down else up)
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

/** The tooltip itself: label, then each key as a small cap. */
@Composable
fun TipBubble(label: String, keys: String?) {
    val c = MaterialTheme.colorScheme
    // Desktop (YOI-61): the tip is there in its first frame (the 450 ms hover delay is the only wait).
    val shown = remember { androidx.compose.animation.core.Animatable(if (YoinMotion.surfacesOpenInstantly) 1f else 0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, YoinMotion.fastSpatialSpring()) }
    Row(
        Modifier.graphicsLayer {
            alpha = shown.value.coerceIn(0f, 1f)
            translationY = (1f - shown.value) * YoinMotion.offsetFrom(4.dp.toPx())
            val s = 1f - (1f - YoinMotion.scaleFrom(0.96f)) * (1f - shown.value)
            scaleX = s
            scaleY = s
        }
            .widthIn(max = 280.dp)
            .shadow(2.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(c.inverseSurface)
            .padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.inverseOnSurface)
        if (!keys.isNullOrBlank()) {
            Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                platformKeys(keys).split(" ").filter { it.isNotBlank() }.forEach { k ->
                    Box(
                        Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(RoundedCornerShape(5.dp))
                            .background(c.inverseOnSurface.copy(alpha = 0.16f)).padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(k, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = c.inverseOnSurface)
                    }
                }
            }
        }
    }
}

/**
 * A round icon key (prototype .pr / .v1-r): transparent until hovered, [selected] fills it with the
 * secondary container. [size] is the hit target; the glyph is 22dp.
 */
@Composable
fun RoundKey(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keys: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tipAbove: Boolean = false,
    fire: ClickFire = ClickFire.Release,
) = RoundKey(rememberVectorPainter(icon), label, onClick, modifier, keys, selected, enabled, size, iconSize, tint, tipAbove, fire)

/** [RoundKey] with a painter glyph (Yoin Symbols' animated painters). */
@Composable
fun RoundKey(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keys: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tipAbove: Boolean = false,
    /** [ClickFire.Press] for keys that navigate or open a popover (YOI-61); commits act on release. */
    fire: ClickFire = ClickFire.Release,
) {
    // Hover and press: the theme's state layer (instant 8 % / 12 %), drawn over the selected fill.
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Tip(label, keys, above = tipAbove) {
        Box(
            modifier.size(size).clip(CircleShape).background(bg)
                .desktopClickable(enabled = enabled, fire = fire, focusShape = CircleShape, onClick = onClick)
                .semantics { if (selected) this.selected = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, contentDescription = label,
                tint = when {
                    !enabled -> tint.copy(alpha = 0.38f)
                    selected -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> tint
                },
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * The keyboard focus ring (Mac 0.8 WP9): a 2 dp primary outline on [shape] while the control after it in the chain has
 * focus (Tab / ⇧Tab move it). Clicks don't move focus to Yoin's keys, so it shows for keyboard use.
 */
@Composable
fun Modifier.focusRing(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    val ring = MaterialTheme.colorScheme.primary
    return this.then(if (focused) Modifier.border(2.dp, ring, shape) else Modifier).onFocusChanged { focused = it.isFocused }
}

/**
 * VoiceOver: a slider named [label] over [range] at [value]; VoiceOver's increment / decrement step it through [onStep]
 * (+1 / -1) and setting the value comes back through [onSet] (Mac 0.8 WP9: volume, the song's position, the score, Sing).
 *
 * What macOS gets from Compose desktop (1.13): the name, and the value as a whole number, so [range] should be in units
 * that read well as one (percent, seconds; 0..1 reads as 0 or 1). [state] ("45%", "1:23 of 3:45") is the semantics'
 * stateDescription, which Compose desktop doesn't pass on to the Mac. JBR's slider performs increment / decrement as
 * the node's first and second actions, which Compose desktop lists as click then long click, so that's where [onStep]
 * goes; the value's own setter isn't wired on the desktop, so [onSet] serves setProgress (tests, other platforms).
 * A value whose decimals matter (a score of 8.5 reads "8") uses `ratingSemantics` (ported/component/RatingBar.kt)
 * instead: its name carries the exact value and each change is spoken through [com.gpo.yoin.desktop.ScreenReader].
 */
fun Modifier.sliderSemantics(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    state: String? = null,
    steps: Int = 0,
    onStep: ((Int) -> Unit)? = null,
    onSet: (Float) -> Unit,
): Modifier = this.semantics {
    contentDescription = label
    progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(value.coerceIn(range.start, range.endInclusive), range, steps)
    state?.let { stateDescription = it }
    setProgress { v ->
        onSet(v.coerceIn(range.start, range.endInclusive))
        true
    }
    if (onStep != null) {
        onClick { onStep(+1); true }
        onLongClick { onStep(-1); true }
    }
}

/** A keyboard key cap (prototype kbd). */
@Composable
fun Kbd(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(platformKeys(text), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The design-language section heading (Android HomeSectionTitle): 18sp SemiBold. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** A clickable surface (Home cards, rows): the state layer on hover and press, acting on press (YOI-61). */
@Composable
fun Modifier.hoverCard(shape: Shape, base: Color, onClick: () -> Unit): Modifier =
    this.clip(shape).background(base).desktopClickable(focusShape = shape, onClick = onClick)

fun lerpTo(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** One page load: loading, the value, or the failure with a retry. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: Throwable) : Load<Nothing>
}

/** Runs [block] whenever [keys] change (or retry is pressed) and exposes it as a [Load]. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Pair<Load<T>, () -> Unit> = loadOf(false, keys, block)

/**
 * [rememberLoad], but the last value stays on screen while the next one loads (Search, YOI-61: results aren't blanked
 * to a spinner on every pause in typing) — only the first load shows [Load.Loading].
 */
@Composable
fun <T> rememberStaleLoad(vararg keys: Any?, block: suspend () -> T): Pair<Load<T>, () -> Unit> = loadOf(true, keys, block)

@Composable
private fun <T> loadOf(keepStale: Boolean, keys: Array<out Any?>, block: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember { mutableIntStateOf(0) }
    var state by if (keepStale) remember { mutableStateOf<Load<T>>(Load.Loading) } else remember(*keys) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(*keys, attempt) {
        if (state !is Load.Ready) state = Load.Loading
        state = try {
            Load.Ready(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Load.Failed(e)
        }
    }
    return state to { attempt++ }
}

/**
 * A page still loading. On the desktop profile (YOI-61 phase 2) nothing shows for the first [QUIET_LOADING_MS] — most
 * loads are done by then, and a spinner flashing for a frame reads as lag — then a small, quiet ring; the phone
 * profile keeps the Expressive indicator at once.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (YoinMotion.desktop) QuietLoading() else LoadingIndicator()
    }
}

/** How long a load may take before [QuietLoading] shows anything. */
const val QUIET_LOADING_MS = 400L

/** A small ring that appears only after [QUIET_LOADING_MS] (desktop: loads that are quick show nothing at all). */
@Composable
fun QuietLoading(modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(QUIET_LOADING_MS)
        shown = true
    }
    if (shown) {
        androidx.compose.material3.CircularProgressIndicator(
            modifier.size(22.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

@Composable
fun FailedState(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val reason = (error as? LibraryException)?.reason
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(
                when (reason) {
                    LibraryException.Reason.SIGN_IN_AGAIN -> Res.string.error_sign_in_again
                    LibraryException.Reason.UNREACHABLE -> Res.string.error_unreachable
                    LibraryException.Reason.NOT_AVAILABLE -> com.gpo.yoin.desktop.shell.osRes(Res.string.error_unavailable, Res.string.error_unavailable_win)
                    else -> Res.string.error_load
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        TextButton(onClick = onRetry, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.retry)) }
    }
}

/**
 * Yoin's scrollbar on a long page or list (YOI-61, the theme's [androidx.compose.foundation.LocalScrollbarStyle]):
 * on the container's end edge, inset a little from its rounded corners. It follows macOS's scroll bar style
 * ([com.gpo.yoin.desktop.theme.ScrollbarMode], phase 2): always shown with "Always" / a mouse; with overlay scrollers
 * (a trackpad, "When scrolling") it shows the moment the list scrolls or the pointer reaches it, and fades
 * [SCROLLBAR_HIDE_MS] after the last scroll — AppKit's overlay scroller.
 */
@Composable
fun BoxScope.PageScrollbar(state: ScrollState, modifier: Modifier = Modifier) =
    YoinScrollbar(rememberScrollbarAdapter(state), modifier.scrollbarPlace(this))

@Composable
fun BoxScope.PageScrollbar(state: LazyListState, modifier: Modifier = Modifier) =
    YoinScrollbar(rememberScrollbarAdapter(state), modifier.scrollbarPlace(this))

@Composable
fun BoxScope.PageScrollbar(state: LazyGridState, modifier: Modifier = Modifier) =
    YoinScrollbar(rememberScrollbarAdapter(state), modifier.scrollbarPlace(this))

/**
 * [PageScrollbar] for a list whose height comes from its rows (a popover's list, the Inbox): the bar spans the box the
 * list sits in, so it never makes that box taller.
 */
@Composable
fun BoxScope.FittedScrollbar(state: LazyListState) = FittedBar(rememberScrollbarAdapter(state))

@Composable
fun BoxScope.FittedScrollbar(state: LazyGridState) = FittedBar(rememberScrollbarAdapter(state))

@Composable
private fun BoxScope.FittedBar(adapter: androidx.compose.foundation.v2.ScrollbarAdapter) {
    Box(Modifier.matchParentSize().padding(top = 12.dp, bottom = 12.dp, end = 3.dp)) {
        YoinScrollbar(adapter, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** An overlay scroll bar stays this long after the last scroll (or after the pointer leaves it), then fades. */
const val SCROLLBAR_HIDE_MS = 900L

/** [PageScrollbar]'s bar, placed by the caller ([modifier]); the Queue's list places its own. */
@Composable
fun YoinScrollbar(adapter: androidx.compose.foundation.v2.ScrollbarAdapter, modifier: Modifier = Modifier) {
    if (!com.gpo.yoin.desktop.theme.ScrollbarMode.overlay) {
        VerticalScrollbar(adapter, modifier)
        return
    }
    val source = remember { MutableInteractionSource() }
    // Draw-only: the bar's opacity changes in the layer, nothing recomposes while it shows or fades.
    val alpha = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(adapter, source) {
        val activity = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        var held = 0 // hovered or dragged
        launch {
            // The first offset is the list as it opens: no flash of the bar on every page.
            androidx.compose.runtime.snapshotFlow { adapter.scrollOffset }.drop(1).collect { activity.trySend(Unit) }
        }
        launch {
            source.interactions.collect { i ->
                when (i) {
                    is androidx.compose.foundation.interaction.HoverInteraction.Enter, is androidx.compose.foundation.interaction.DragInteraction.Start -> held++
                    is androidx.compose.foundation.interaction.HoverInteraction.Exit, is androidx.compose.foundation.interaction.DragInteraction.Stop,
                    is androidx.compose.foundation.interaction.DragInteraction.Cancel,
                    -> held = (held - 1).coerceAtLeast(0)
                }
                activity.trySend(Unit)
            }
        }
        activity.receiveAsFlow().collectLatest {
            alpha.snapTo(1f)
            if (held > 0) return@collectLatest
            kotlinx.coroutines.delay(SCROLLBAR_HIDE_MS)
            alpha.animateTo(0f, YoinMotion.slowEffectsSpec())
        }
    }
    VerticalScrollbar(adapter, modifier.graphicsLayer { this.alpha = alpha.value }, interactionSource = source)
}

private fun Modifier.scrollbarPlace(box: BoxScope): Modifier = with(box) {
    this@scrollbarPlace.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 12.dp, bottom = 12.dp, end = 3.dp)
}

/**
 * A list row's placement animation (`animateItem`) on the phone profile only (YOI-61 phase 3): on the desktop a sort,
 * filter or view change lays the rows out at once, as Finder and Spotify do.
 */
fun androidx.compose.foundation.lazy.LazyItemScope.itemPlacement(): Modifier =
    if (YoinMotion.desktop) Modifier else Modifier.animateItem()

/** [itemPlacement] for a grid cell. */
fun androidx.compose.foundation.lazy.grid.LazyGridItemScope.itemPlacement(): Modifier =
    if (YoinMotion.desktop) Modifier else Modifier.animateItem()
