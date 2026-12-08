package com.gpo.yoin.desktop.ported.component

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.explicit_badge_cd
import com.gpo.yoin.desktop.res.release_kind_album
import com.gpo.yoin.desktop.res.release_kind_compilation
import com.gpo.yoin.desktop.res.release_kind_ep
import com.gpo.yoin.desktop.res.release_kind_single
import com.gpo.yoin.shared.release.ReleaseType
import com.gpo.yoin.shared.release.YoinReleaseMarks
import org.jetbrains.compose.resources.stringResource

/**
 * The Explicit "E" (Android `ui/component/ExplicitBadge.kt`, geometry from :shared `YoinReleaseMarks`): a rounded square
 * as tall as [textStyle]'s capitals (at least 9 dp), the bold E knocked out of it so the surface shows through, sitting on
 * the text's baseline when set in a row with it. VoiceOver reads "Explicit".
 */
@Composable
fun ExplicitBadge(textStyle: TextStyle, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val density = LocalDensity.current
    val fontSize = with(density) { textStyle.fontSize.takeIf { it.isSp }?.toDp()?.value ?: 14f }
    val side = YoinReleaseMarks.badgeSide(fontSize, false, YoinReleaseMarks.minSideDp, YoinReleaseMarks.heroMaxSideDp).dp
    val measurer = rememberTextMeasurer()
    val label = stringResource(Res.string.explicit_badge_cd)
    Canvas(
        modifier.layout { m, c ->
            val px = side.roundToPx()
            val p = m.measure(c.copy(minWidth = px, maxWidth = px, minHeight = px, maxHeight = px))
            layout(px, px) { p.place(0, 0) }
        }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.semantics { contentDescription = label },
    ) {
        val s = size.minDimension
        drawRoundRect(color, cornerRadius = CornerRadius(s * YoinReleaseMarks.cornerShare))
        val letter = measurer.measure(
            "E",
            TextStyle(fontSize = (s * YoinReleaseMarks.letterShare / YoinReleaseMarks.capHeightEm).toSp(), fontWeight = FontWeight.Bold, lineHeight = (s).toSp()),
        )
        drawText(letter, color = Color.Black, topLeft = Offset((s - letter.size.width) / 2f, (s - letter.size.height) / 2f), blendMode = BlendMode.DstOut)
    }
}

/** A release kind's word (Android `releaseKindLabel`): Album, EP, Single, Compilation. */
@Composable
fun releaseKindLabel(type: ReleaseType): String = stringResource(
    when (type) {
        ReleaseType.Album -> Res.string.release_kind_album
        ReleaseType.EP -> Res.string.release_kind_ep
        ReleaseType.Single -> Res.string.release_kind_single
        ReleaseType.Compilation -> Res.string.release_kind_compilation
    },
)

/** The kind an EP or a single wears as plain text (Android `coverKindTag`); an album or an unknown kind wears none. */
@Composable
fun coverKindTag(type: ReleaseType?): String? = type?.takeIf(YoinReleaseMarks::showsKindTag)?.let { releaseKindLabel(it) }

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
