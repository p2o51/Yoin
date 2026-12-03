/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/LyricsDisplay.kt (LyricLineItem and the
 * current-line seating), Android.
 * Changes: no Focus halftone dots, no held-last-line stretch, no track-handover crossfade; the list
 * seats the current line at [anchor] of its height with a spring scroll; a click seeks to a line.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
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
 * distance (1 → 55 %, 2 → 40 %, further 28 %), the current line seated at [anchor] of the height.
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
    anchor: Float = 0.38f,
    linePadding: Dp = 6.dp,
    contentPadding: PaddingValues = PaddingValues(vertical = 120.dp),
) {
    val state = rememberLazyListState()
    LaunchedEffect(currentIndex, lines) {
        if (currentIndex < 0) return@LaunchedEffect
        val viewport = state.layoutInfo.viewportSize.height
        val offset = -(viewport * anchor).toInt() + 60
        if (abs(state.firstVisibleItemIndex - currentIndex) > 12) {
            state.scrollToItem(currentIndex, offset)
        } else {
            state.animateScrollToItem(currentIndex, offset)
        }
    }
    val rounded = googleSansFlexRounded()
    LazyColumn(state = state, modifier = modifier, contentPadding = contentPadding) {
        itemsIndexed(lines) { i, line ->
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
                Text(
                    line.text.ifBlank { "♪" },
                    style = style,
                    color = color,
                    modifier = Modifier.fillMaxWidth().padding(vertical = linePadding).graphicsLayer {
                        this.alpha = alpha
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    },
                )
            }
        }
    }
}
