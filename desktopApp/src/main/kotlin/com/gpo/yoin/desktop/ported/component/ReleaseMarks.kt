package com.gpo.yoin.desktop.ported.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.gpo.yoin.shared.release.YoinReleaseMarks

/**
 * Plain-text release labels (Android `releaseLabelStyle` + `RowEndBadges`): the kind (and anything else given) joined by
 * :shared's " · ", 10 sp Medium in the row's quiet ink at 78 %, never a chip.
 */
@Composable
fun ReleaseLabel(labels: List<String>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val text = YoinReleaseMarks.joinLabels(labels) ?: return
    Text(
        text, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = YoinReleaseMarks.labelTextSp.sp, lineHeight = YoinReleaseMarks.labelLineHeightSp.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        color = color.copy(alpha = YoinReleaseMarks.rowLabelAlpha),
    )
}
