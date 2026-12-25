/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/LyricsDisplay.kt (LyricLineItem and the
 * current-line seating), Android.
 * Changes: no Focus halftone dots, no held-last-line stretch, no track-handover crossfade; the list
 * seats the current line's centre at [anchor] of its height (measured, so the line sits there whatever the
 * padding or the line's height) with a spring scroll, both edges fade ([edgeFade], as Android's list); a
 * click seeks to a line. Translations (Mac 0.8 WP11) as Android's LyricsFullscreenPane.LyricRow: a second, smaller line
 * under each translated line (bodyLarge under headlineSmall ≈ 0.68 of the line's size; Medium on the current line,
 * Normal elsewhere; the line's colour at 82 % / 70 %; 4 dp above), unrolling in a wave from the current line
 * (32 ms a row, at most 18 rows) while the current line stays seated.
 * Lyric tools (desktop parity with Android's LyricsSelection / lyricsAutoScroll): a scroll by hand lets go of the
 * playhead until [following] comes back ([recenterTick] seats the sung line again); [selection] picks lines — click,
 * shift-click, ⌘-click (Ctrl on Windows), a drag across lines — and a right-click asks for a line's menu.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.isSpecified
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.ui.component.edgeFade
import kotlin.math.abs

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
        val seated = remember(lines, songKey) { mutableStateOf(false) }
        // These lines followed the playhead, so before the first one the list goes back up (a new song's first frame can
        // still hold the last song's position).
        val followed = remember(lines, songKey) { booleanArrayOf(false) }
        LaunchedEffect(currentIndex, lines, following, recenterTick, state) {
            if (!following) return@LaunchedEffect
            if (currentIndex < 0) {
                if (followed[0]) state.scrollToItem(0)
                return@LaunchedEffect
            }
            snapshotFlow { state.layoutInfo.viewportSize.height }.first { it > 0 }
            // Scroll on a frame, never inside the layout pass that reported the size.
            androidx.compose.runtime.withFrameNanos { }
            followed[0] = true
            fun miss(): Float? {
                val info = state.layoutInfo
                val it = info.visibleItemsInfo.firstOrNull { it.index == currentIndex } ?: return null
                val centre = it.offset - info.viewportStartOffset + it.size / 2f
                return centre - info.viewportSize.height * anchor
            }
            var d = miss()
            if (d == null) {
                state.scrollToItem(currentIndex)
                d = miss() ?: return@LaunchedEffect
                state.scrollBy(d)
            } else if (!seated.value) {
                state.scrollBy(d)
            } else {
                state.animateScrollBy(d, YoinMotion.ambientSpring())
            }
            seated.value = true
        }
        // Translations unrolling or folding change the rows' heights for a while: keep the current line seated
        // every frame until they settle (Android re-pins the focus line until the row sizes settle).
        LaunchedEffect(showTranslation) {
            if (!seated.value || currentIndex < 0 || !following) return@LaunchedEffect
            val until = System.nanoTime() + 1_600_000_000L
            while (System.nanoTime() < until) {
                androidx.compose.runtime.withFrameNanos { }
                val info = state.layoutInfo
                val row = info.visibleItemsInfo.firstOrNull { it.index == currentIndex } ?: continue
                val d = row.offset - info.viewportStartOffset + row.size / 2f - info.viewportSize.height * anchor
                if (abs(d) > 0.5f) state.scrollBy(d)
            }
        }
        val rounded = GoogleSansFlexRounded
        // Where the wave starts: the current line, or the first one on screen.
        val waveFrom = if (currentIndex >= 0) currentIndex else state.firstVisibleItemIndex
        LazyColumn(
            state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = h * anchor, bottom = h * (1f - anchor)),
        ) {
            itemsIndexed(lines) { i, line ->
                val translation = translations[i]?.takeIf { it.isNotBlank() }
                LyricRow(
                    line, i, currentIndex, onSeek, lineStyle, rounded, activeColor, restColor, linePadding,
                    translation = translation, showTranslation = showTranslation && translation != null,
                    waveDelayMs = minOf(abs(i - waveFrom), 18) * 32L,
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
    i: Int,
    currentIndex: Int,
    onSeek: ((Long) -> Unit)?,
    lineStyle: TextStyle,
    rounded: androidx.compose.ui.text.font.FontFamily,
    activeColor: Color,
    restColor: Color,
    linePadding: Dp,
    translation: String? = null,
    showTranslation: Boolean = false,
    waveDelayMs: Long = 0L,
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
            Text(line.text.ifBlank { "♪" }, style = style, color = color, modifier = Modifier.fillMaxWidth())
            // A row composed while translations show starts open; a toggle reaches it after its wave delay.
            var shown by remember { mutableStateOf(showTranslation) }
            LaunchedEffect(showTranslation) {
                if (shown != showTranslation) {
                    delay(waveDelayMs)
                    shown = showTranslation
                }
            }
            var lastText by remember { mutableStateOf(translation) }
            if (translation != null) lastText = translation
            AnimatedVisibility(shown && lastText != null, enter = YoinMotion.translationEnter(), exit = YoinMotion.translationExit()) {
                Text(
                    lastText.orEmpty(),
                    style = lineStyle.copy(
                        fontSize = lineStyle.fontSize.takeIf { it.isSpecified }?.times(TRANSLATION_SCALE) ?: lineStyle.fontSize,
                        lineHeight = lineStyle.lineHeight.takeIf { it.isSpecified }?.times(TRANSLATION_SCALE) ?: lineStyle.lineHeight,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = color.copy(alpha = if (active) 0.82f else 0.7f),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag(LyricsTags.TRANSLATION),
                )
            }
        }
    }
}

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
