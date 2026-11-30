package com.gpo.yoin.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Shared transition text rendered inside Library Search (and the `SearchByLink` tip demo) while a
 * submitted music link turns into its resolved search keywords ([progress] 0..1).
 */
@Composable
internal fun SearchLinkRewriteText(
    fromQuery: String,
    toQuery: String,
    progress: Float,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val outProgress = (clamped / 0.45f).coerceIn(0f, 1f)
    val inProgress = ((clamped - 0.25f) / 0.75f).coerceIn(0f, 1f)
    val sweepAlpha = sin(clamped * PI).toFloat() * 0.14f

    Box(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (sweepAlpha > 0.002f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(vertical = 8.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = sweepAlpha),
                        shape = RoundedCornerShape(10.dp),
                    ),
            )
        }
        if (outProgress < 1f) {
            Text(
                text = fromQuery,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = textStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 1f - outProgress),
                modifier = Modifier.graphicsLayer {
                    translationY = -10.dp.toPx() * outProgress
                    val s = 1f - 0.04f * outProgress
                    scaleX = s
                    scaleY = s
                },
            )
        }
        if (inProgress > 0f) {
            Text(
                text = toQuery,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = textStyle,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = inProgress),
                modifier = Modifier.graphicsLayer {
                    translationY = 10.dp.toPx() * (1f - inProgress)
                    val s = 0.96f + 0.04f * inProgress
                    scaleX = s
                    scaleY = s
                },
            )
        }
    }
}
