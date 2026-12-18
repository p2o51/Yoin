/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/nowplaying/AboutReceipt.kt (Android): the receipt
 * card, ReceiptLine, DashedRule, the credits' "N more" toggle and the notices at the foot.
 * Changes: no Gemini rows / paragraphs / shimmer (the desktop has no AI About yet); the rows are a
 * plain list built by the caller ([ReceiptRow]); markdown bold is not parsed.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.shared.data.model.LyricCredit

data class ReceiptRow(val label: String, val value: String)

private val ReceiptLabelWidth = 96.dp

@Composable
fun AboutReceipt(
    rows: List<ReceiptRow>,
    otherCredits: List<LyricCredit>,
    notices: List<String>,
    moreLabel: (Int) -> String,
    lessLabel: String,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty() && otherCredits.isEmpty() && notices.isEmpty()) return
    var expanded by remember(otherCredits) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).animateContentSize(YoinMotion.spatialSpring())) {
            rows.forEachIndexed { i, row ->
                if (i > 0) DashedRule()
                ReceiptLine(row.label, row.value)
            }
            if (otherCredits.isNotEmpty()) {
                if (rows.isNotEmpty()) DashedRule()
                if (expanded) {
                    otherCredits.forEach { c ->
                        if (c.role.isEmpty()) {
                            Text(c.names, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
                        } else {
                            ReceiptLine(c.role, c.names)
                        }
                        DashedRule()
                    }
                }
                Row(
                    Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clip(YoinContainerShapes.ListRow)
                        .clickable { expanded = !expanded }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (expanded) lessLabel else moreLabel(otherCredits.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (!expanded) {
                        Text(
                            otherCredits.take(3).joinToString(if (java.util.Locale.getDefault().language == "zh") "、" else ", ") { it.role } + "…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
            if (notices.isNotEmpty()) {
                DashedRule()
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                    notices.forEach {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(ReceiptLabelWidth).padding(top = 2.dp, end = 12.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The receipt's dashed rule between lines. */
@Composable
fun DashedRule(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.outlineVariant) {
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        val dash = 4.dp.toPx()
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.75f)),
        )
    }
}
