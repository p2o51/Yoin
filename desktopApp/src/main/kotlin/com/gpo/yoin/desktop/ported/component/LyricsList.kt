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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.shared.data.model.LyricLine
import kotlin.math.abs

/**
 * Lyrics as a list: the current line in the rounded cut and [activeColor], neighbours dimming with
 * distance (1 → 55 %, 2 → 40 %, further 28 %), the current line's centre seated at [anchor] of the height
 * (0.5 = the middle). The top and bottom [fadeTop] / [fadeBottom] dissolve into the background. The list
 * pads itself so the first and the last line can reach the anchor too.
 */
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
) {
    val state = rememberLazyListState()
    BoxWithConstraints(modifier.edgeFade(fadeTop, fadeBottom)) {
        val h = maxHeight
        val seated = remember(lines) { mutableStateOf(false) }
        LaunchedEffect(currentIndex, lines) {
            if (currentIndex < 0) return@LaunchedEffect
            snapshotFlow { state.layoutInfo.viewportSize.height }.first { it > 0 }
            // Scroll on a frame, never inside the layout pass that reported the size.
            androidx.compose.runtime.withFrameNanos { }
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
                state.animateScrollBy(d, YoinMotion.spatialSpring())
            }
            seated.value = true
        }
        // Translations unrolling or folding change the rows' heights for a while: keep the current line seated
        // every frame until they settle (Android re-pins the focus line until the row sizes settle).
        LaunchedEffect(showTranslation) {
            if (!seated.value || currentIndex < 0) return@LaunchedEffect
            val until = System.nanoTime() + 1_600_000_000L
            while (System.nanoTime() < until) {
                androidx.compose.runtime.withFrameNanos { }
                val info = state.layoutInfo
                val row = info.visibleItemsInfo.firstOrNull { it.index == currentIndex } ?: continue
                val d = row.offset - info.viewportStartOffset + row.size / 2f - info.viewportSize.height * anchor
                if (abs(d) > 0.5f) state.scrollBy(d)
            }
        }
        val rounded = googleSansFlexRounded()
        // Where the wave starts: the current line, or the first one on screen.
        val origin = if (currentIndex >= 0) currentIndex else state.firstVisibleItemIndex
        LazyColumn(
            state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = h * anchor, bottom = h * (1f - anchor)),
        ) {
            itemsIndexed(lines) { i, line ->
                val translation = translations[i]?.takeIf { it.isNotBlank() }
                LyricRow(
                    line, i, currentIndex, onSeek, lineStyle, rounded, activeColor, restColor, linePadding,
                    translation = translation, showTranslation = showTranslation && translation != null,
                    waveDelayMs = minOf(abs(i - origin), 18) * 32L,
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
) {
    val active = i == currentIndex
    val distance = if (currentIndex < 0) 3 else abs(i - currentIndex)
    val alpha by animateFloatAsState(
        when {
            currentIndex < 0 -> 0.85f
            active -> 1f
            distance <= 1 -> 0.55f
            distance == 2 -> 0.40f
            else -> 0.28f
        },
        YoinMotion.defaultEffectsSpec(),
    )
    val color by animateColorAsState(if (active) activeColor else restColor, YoinMotion.defaultEffectsSpec())
    val scale by animateFloatAsState(if (active || currentIndex < 0) 1f else 0.94f, YoinMotion.spatialSpring())
    val style = if (active) lineStyle.copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold) else lineStyle
    Box(
        Modifier.fillMaxWidth()
            .then(
                if (onSeek != null && line.timeMs > 0) {
                    Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSeek(line.timeMs) }
                } else {
                    Modifier
                },
            ),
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
}
