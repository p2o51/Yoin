/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/LyricsDisplay.kt (LyricLineItem and the
 * current-line seating), Android.
 * Changes: no Focus halftone dots, no held-last-line stretch, no track-handover crossfade; the list
 * seats the current line's centre at [anchor] of its height (measured, so the line sits there whatever the
 * padding or the line's height) with a spring scroll, both edges fade ([edgeFade], as Android's list); a
 * click seeks to a line. Translations (Mac 0.8 WP11) as Android's LyricsFullscreenPane.LyricRow: a second, smaller line
 * under each translated line (bodyLarge under headlineSmall ≈ 0.68 of the line's size; Medium on the current line,
 * Normal elsewhere; the line's colour at 82 % / 70 %; 4 dp above). They open and close in one movement around the line
 * being sung, which stands still ([com.gpo.yoin.desktop.shell.LyricsSeat], YOI-250: Android's wave from the current line
 * moved every row several times here and the sung line with them). Lines break as their widest cut does, so none re-wraps
 * when it becomes the current one.
 * Lyric tools (desktop parity with Android's LyricsSelection / lyricsAutoScroll): a scroll by hand lets go of the
 * playhead until [following] comes back ([recenterTick] seats the sung line again); [selection] picks lines — click,
 * shift-click, ⌘-click (Ctrl on Windows), a drag across lines — and a right-click asks for a line's menu.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.shell.LyricsSeat
import com.gpo.yoin.desktop.shell.LyricsSeatRule
import com.gpo.yoin.desktop.shell.LyricsWrap
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.ui.component.edgeFade
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Lyrics as a list: the current line in the rounded cut and [activeColor], neighbours dimming with
 * distance (1 → 55 %, 2 → 40 %, further 28 %), the current line's centre seated at [anchor] of the height
 * (0.5 = the middle). The top and bottom [fadeTop] / [fadeBottom] dissolve into the background. The list
 * pads itself so the first and the last line can reach the anchor too.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LyricsList(
    lines: List<LyricLine>,
    currentIndex: Int,
    onSeek: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
    lineStyle: TextStyle = MaterialTheme.typography.titleMedium,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    restColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    anchor: Float = 0.42f,
    linePadding: Dp = 6.dp,
    fadeTop: Dp = 40.dp,
    fadeBottom: Dp = 56.dp,
    horizontalPadding: Dp = 0.dp,
    /** Each line's translation by index into [lines] (absent: none). */
    translations: Map<Int, String> = emptyMap(),
    /** Show the translations (Android `showTranslation`). */
    showTranslation: Boolean = false,
    /** Keep the sung line seated (false once the list was scrolled by hand, or while lines are picked). */
    following: Boolean = true,
    /** Bumped to seat the sung line again (Back to current line). */
    recenterTick: Int = 0,
    /** The list was scrolled by hand (the wheel or the trackpad). */
    onUserScroll: () -> Unit = {},
    /** Picking lines; null: a click only seeks. */
    selection: LyricsListSelection? = null,
    /** The song the lines are of: another one starts at its first line; the same song's new lines stay where they are. */
    songKey: Any? = null,
) {
    val state = key(songKey) { rememberLazyListState() }
    val known = translations.filterValues { it.isNotBlank() }.keys
    val seat = remember(state) { LyricsSeat(state, showTranslation, known) }
    val latestSelection by rememberUpdatedState(selection)
    val latestSeek by rememberUpdatedState(onSeek)
    val latestLines by rememberUpdatedState(lines)
    val latestUserScroll by rememberUpdatedState(onUserScroll)
    val origin = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }

    /** The line under [y] (the list's own pixels), if one is. */
    fun lineAt(y: Float): Int? {
        val info = state.layoutInfo
        return info.visibleItemsInfo.firstOrNull { item ->
            val top = item.offset - info.viewportStartOffset
            y >= top && y < top + item.size
        }?.index?.takeIf { it in latestLines.indices }
    }
    BoxWithConstraints(
        modifier.edgeFade(fadeTop, fadeBottom, maxFraction = 0.5f)
            .onGloballyPositioned { origin[0] = it }
            .onPointerEvent(PointerEventType.Scroll) { latestUserScroll() }
            // A right-click (or a two-finger click) asks for the line's menu (as Modifier.contextMenu: a secondary
            // press doesn't start a gesture's first down).
            .onPointerEvent(PointerEventType.Press) { e ->
                val menu = latestSelection?.onMenu ?: return@onPointerEvent
                if (!e.buttons.isSecondaryPressed) return@onPointerEvent
                val pos = e.changes.first().position
                val line = lineAt(pos.y) ?: return@onPointerEvent
                val at = origin[0]?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
                menu(line, at + pos)
                e.changes.forEach { it.consume() }
            }
            .pointerInput(state) {
                // One handler for the whole list, so a press can become a drag across lines: a click seeks (or picks, in
                // select mode / with ⇧ or ⌘), a drag picks the lines it crosses.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val first = currentEvent
                    val line = lineAt(down.position.y) ?: return@awaitEachGesture
                    val pick = latestSelection
                    if (!first.buttons.isPrimaryPressed) return@awaitEachGesture
                    val mods = first.keyboardModifiers
                    val shift = mods.isShiftPressed
                    val toggle = if (com.gpo.yoin.desktop.DesktopOs.isMac) mods.isMetaPressed else mods.isCtrlPressed
                    var last = line
                    var dragged = false
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        val over = lineAt(c.position.y) ?: continue
                        if (over != last && pick != null) {
                            pick.onDrag(line, over, !dragged)
                            dragged = true
                            last = over
                            c.consume()
                        }
                    }
                    if (dragged) return@awaitEachGesture
                    when {
                        pick != null && (pick.selecting || shift || toggle) -> pick.onClick(line, shift, toggle)
                        else -> latestLines.getOrNull(line)?.takeIf { it.timeMs > 0 }?.let { l -> latestSeek?.invoke(l.timeMs) }
                    }
                }
            },
    ) {
        val h = maxHeight
        val rounded = GoogleSansFlexRounded
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val density = LocalDensity.current
        val textWidth = with(density) { (maxWidth - horizontalPadding * 2).roundToPx() }
        val translationStyle = lineStyle.scaled(TRANSLATION_SCALE)
        val wrap = remember(measurer, density, textWidth, lineStyle) {
            LyricsWrap(measurer, lineStyle.copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold), textWidth)
        }
        val translationWrap = remember(measurer, density, textWidth, lineStyle) {
            LyricsWrap(measurer, translationStyle.copy(fontWeight = FontWeight.Medium), textWidth)
        }
        // Without times nothing is sung: the list starts at its first line and stays where it is scrolled.
        val follows = following && lines.any { it.timeMs > 0 }
        // The held line: the sung one; before the first, the first.
        val held = currentIndex.coerceIn(0, lines.lastIndex.coerceAtLeast(0))
        val half = with(density) { linePadding.toPx() } + lines.getOrNull(held).let { wrap.of(it.shown).height } / 2f
        // New lines, another size or width, following again: the held line is on its seat in this very frame.
        val latestHeld by rememberUpdatedState(held to half)
        val frame = listOf(state, lines, h, textWidth)
        val seatedFor = remember { arrayOfNulls<Any>(1) }
        SideEffect {
            seat.following = follows
            if (seatedFor[0] != frame) {
                seatedFor[0] = frame
                if (follows) seat.seat(held, half)
                seat.hold()
            }
        }
        LaunchedEffect(seat, held, lines, follows, recenterTick) {
            if (!follows) return@LaunchedEffect
            val (line, middle) = latestHeld
            seat.seat(line, middle)
            seat.glide()
        }
        LaunchedEffect(seat, showTranslation) { seat.open(showTranslation) }
        val arriving = rememberCoroutineScope()
        LaunchedEffect(seat, known) { arriving.launch { seat.arrive(known) } }
        val open by remember(seat) { derivedStateOf { seat.room.value > 0f } }
        LazyColumn(
            state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = h * anchor, bottom = h * (1f - anchor)),
        ) {
            itemsIndexed(lines) { i, line ->
                val translation = translations[i]?.takeIf { it.isNotBlank() && (showTranslation || open) }
                LyricRow(
                    line, wrap, i, currentIndex, onSeek, lineStyle, rounded, activeColor, restColor, linePadding,
                    translation = translation, translationWrap = translationWrap, translationStyle = translationStyle, seat = seat,
                    pick = when {
                        selection == null || !selection.selecting -> null
                        i in selection.selected -> LinePick.PICKED
                        selection.selected.isEmpty() -> LinePick.IDLE
                        else -> LinePick.OPEN
                    },
                )
            }
        }
    }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    wrap: LyricsWrap,
    i: Int,
    currentIndex: Int,
    onSeek: ((Long) -> Unit)?,
    lineStyle: TextStyle,
    rounded: androidx.compose.ui.text.font.FontFamily,
    activeColor: Color,
    restColor: Color,
    linePadding: Dp,
    translation: String?,
    translationWrap: LyricsWrap,
    translationStyle: TextStyle,
    seat: LyricsSeat,
    /** In select mode, how the line stands in the pick; null outside it. */
    pick: LinePick? = null,
) {
    val active = i == currentIndex && pick == null
    val distance = if (currentIndex < 0) 3 else abs(i - currentIndex)
    val alpha by animateFloatAsState(
        when {
            // Select mode: every line is something to read and pick, so none fades like the far lines do (Focus's
            // bright aurora left half-faded lines unreadable); the ones left out of a pick step back only a little.
            pick == LinePick.PICKED -> 1f
            pick == LinePick.IDLE -> 0.92f
            pick == LinePick.OPEN -> 0.78f
            currentIndex < 0 -> 0.85f
            active -> 1f
            distance <= 1 -> 0.55f
            distance == 2 -> 0.40f
            else -> 0.28f
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val picked = pick == LinePick.PICKED
    val color by animateColorAsState(
        when {
            picked -> MaterialTheme.colorScheme.onSecondaryContainer
            active -> activeColor
            // Select mode reads the lines in the surface's full ink, not the resting variant.
            pick != null -> MaterialTheme.colorScheme.onSurface
            else -> restColor
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val scale by animateFloatAsState(if (active || currentIndex < 0 || pick != null) 1f else 0.94f, YoinMotion.ambientSpring())
    val style = if (active || picked) lineStyle.copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold) else lineStyle
    val fill by animateColorAsState(
        if (picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0f),
        YoinMotion.fastEffectsSpec(),
    )
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val hoverFill = if (pick != null && !picked && hovered) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f) else Color.Transparent
    Box(
        Modifier.fillMaxWidth().testTag(LyricsTags.line(i))
            .semantics { if (pick != null) selected = picked }
            .hoverable(hover)
            .then(if (pick != null || (onSeek != null && line.timeMs > 0)) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .drawBehind {
                val r = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())
                val inset = 8.dp.toPx()
                val box = androidx.compose.ui.geometry.Size(size.width + 2 * inset, size.height)
                val at = Offset(-inset, 0f)
                if (fill.alpha > 0f) drawRoundRect(fill, at, box, r)
                if (hoverFill.alpha > 0f) drawRoundRect(hoverFill, at, box, r)
            },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = linePadding).graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
        ) {
            WrappedText(line.shown, wrap, style, color)
            if (translation != null) {
                // The words stand in their place under the line; the row's room opens over them.
                Box(
                    Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                        val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                        layout(p.width, LyricsSeatRule.roomHeight(p.height, seat.room.value, seat.arrival(i))) { p.place(0, 0) }
                    }.graphicsLayer { this.alpha = LyricsSeatRule.ink(seat.room.value * seat.arrival(i)) * seat.fade.value },
                ) {
                    WrappedText(
                        translation, translationWrap, translationStyle.copy(fontWeight = if (active) FontWeight.Medium else FontWeight.Normal),
                        color.copy(alpha = if (active) 0.82f else 0.7f),
                        Modifier.padding(top = 4.dp).testTag(LyricsTags.TRANSLATION),
                    )
                }
            }
        }
    }
}

/** What a line shows: its words, a note for an instrumental stretch. */
private val LyricLine?.shown: String get() = this?.text.orEmpty().ifBlank { "♪" }

/** [text] on the rows [wrap] gives it; read aloud as it was written. */
@Composable
private fun WrappedText(text: String, wrap: LyricsWrap, style: TextStyle, color: Color, modifier: Modifier = Modifier) = Text(
    wrap.of(text).text, style = style, color = color, softWrap = false, overflow = TextOverflow.Visible,
    modifier = modifier.fillMaxWidth().clearAndSetSemantics { this.text = AnnotatedString(text) },
)

private fun TextStyle.scaled(by: Float): TextStyle = copy(
    fontSize = fontSize.takeIf { it.isSpecified }?.times(by) ?: fontSize,
    lineHeight = lineHeight.takeIf { it.isSpecified }?.times(by) ?: lineHeight,
)

/** A translation's size against its line's (Android: bodyLarge 16 under headlineSmall 24 ≈ 0.67). */
private const val TRANSLATION_SCALE = 0.68f

object LyricsTags {
    const val TRANSLATION = "lyrics.translation"
    const val LIST = "lyrics.list"
    fun line(i: Int) = "lyrics.line.$i"
}

/** A line in select mode: picked, an even candidate (nothing picked yet), or one more that may join. */
enum class LinePick { PICKED, IDLE, OPEN }

/**
 * Picking lines in a [LyricsList] ([com.gpo.yoin.desktop.app.DesktopLyrics] behind it): [selecting] = select mode; a click
 * ([onClick]: the line, ⇧ held, ⌘ / Ctrl held) picks in select mode or with ⇧ / ⌘, else it seeks; a drag across lines
 * ([onDrag]: from, to, the drag's first step) picks the lines it crosses; [onMenu] a right-click (window px).
 */
class LyricsListSelection(
    val selecting: Boolean,
    val selected: Set<Int>,
    val onClick: (line: Int, shift: Boolean, toggle: Boolean) -> Unit,
    val onDrag: (from: Int, to: Int, starting: Boolean) -> Unit,
    val onMenu: ((line: Int, at: Offset) -> Unit)? = null,
)
