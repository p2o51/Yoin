package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.shared.release.LabelRunKind
import com.gpo.yoin.shared.release.YoinReleaseMarks
import kotlin.math.roundToInt

/** Between a release's marks: the kind, the version, the E. */
val BadgeGap = YoinReleaseMarks.bandGapDp.dp

/** The E's size beside the labels: about their cap height, a touch larger so it reads at a glance. */
val BandBadgeTextSize = YoinReleaseMarks.bandBadgeTextSp.sp

/**
 * A list row's kind ("EP", "Single"; coverKindTag) and version as one plain label ("EP · 全景声"), then the
 * "E", at the row's end, vertically centred, so the title stays clean and the row keeps its height. The label
 * is capped so it never squeezes the title.
 */
@Composable
fun RowEndBadges(version: String?, explicit: Boolean, modifier: Modifier = Modifier, kind: String? = null) {
    val label = YoinReleaseMarks.joinLabels(listOfNotNull(kind, version))
    if (label == null && !explicit) return
    val style = releaseLabelStyle()
    Layout(
        modifier = modifier,
        content = {
            if (label != null) {
                Text(
                    text = releaseLabelText(label),
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = YoinReleaseMarks.rowLabelAlpha),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = RowLabelMaxWidth),
                )
            }
            if (explicit) ExplicitBadge(textStyle = MaterialTheme.typography.labelSmall.copy(fontSize = BandBadgeTextSize))
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val text = if (label != null) measurables[0].measure(loose) else null
        val badge = if (explicit) measurables.last().measure(loose) else null
        val gap = if (text != null && badge != null) BadgeGap.roundToPx() else 0
        val height = maxOf(text?.height ?: 0, badge?.height ?: 0)
        val width = (text?.width ?: 0) + gap + (badge?.width ?: 0)
        // The label's capitals and the E share one middle (the row's), as on the band.
        val baseline = (height + labelCapHeight(style).toPx()) / 2f
        layout(width, height) {
            text?.placeRelative(0, (baseline - text[FirstBaseline]).roundToInt())
            badge?.placeRelative(width - badge.width, (height - badge.height) / 2)
        }
    }
}

/** A row's label never grows past this. */
private val RowLabelMaxWidth = 112.dp

/**
 * The release labels' type (owner 2026-11-29): a size under labelSmall, Medium, no letter-spacing — a quiet
 * word, not a tag.
 */
@Composable
fun releaseLabelStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(
    fontSize = YoinReleaseMarks.labelTextSp.sp,
    lineHeight = YoinReleaseMarks.labelLineHeightSp.sp,
    fontWeight = FontWeight.Medium,
    letterSpacing = 0.sp,
)

/**
 * [text] set as one line on one baseline (owner 2026-11-30): its CJK runs a size down so the ideographs stand
 * about as tall as the Latin capitals (GSF has no Han; the fallback's fill the em), and the "·" lifted to the
 * capitals' middle — :shared's runs and factors, as iOS and HarmonyOS set it.
 */
fun releaseLabelText(text: String): AnnotatedString = buildAnnotatedString {
    YoinReleaseMarks.labelRuns(text).forEach { run ->
        when (run.kind) {
            LabelRunKind.Latin -> append(run.text)
            LabelRunKind.Cjk -> withStyle(
                SpanStyle(
                    fontSize = (YoinReleaseMarks.labelTextSp * YoinReleaseMarks.labelCjkScale).sp,
                    baselineShift = BaselineShift(YoinReleaseMarks.labelCjkRiseEm),
                ),
            ) { append(run.text) }
            LabelRunKind.Dot -> withStyle(
                SpanStyle(baselineShift = BaselineShift(YoinReleaseMarks.labelDotRiseEm)),
            ) { append(run.text) }
        }
    }
}

/** The labels' Latin cap height (GSF), what a label is centred by. */
fun Density.labelCapHeight(style: TextStyle) = (style.fontSize.toPx() * YoinReleaseMarks.capHeightEm).toDp()
