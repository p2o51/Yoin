package com.gpo.yoin.ui.nowplaying

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.tokens.YoinTokens

/*
 * Content minimums for the height budgets (NowPlayingBudget.kt), read from
 * the real text styles at the current font scale — once per window / font
 * scale, never per frame. A larger font grows a slot instead
 * of clipping it.
 */

/** The single column, laid out [width] wide with controls of [controlSize]. */
@Composable
internal fun rememberStageColumnMetrics(
    width: Dp,
    controlSize: Dp,
): StageColumnMetrics {
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val transportWidth = (width - ColumnContentInset * 2).coerceAtLeast(0.dp)
    val fit = rememberPlaybackControlsFit(maxWidth = transportWidth, controlSize = controlSize)
    return remember(transportWidth, fit, typography, density) {
        StageColumnMetrics(
            tabText = typography.labelLarge.lineDp(density),
            // The single column: the time labels under the wave, at every width.
            transport = playbackControlsHeight(
                fit.controlSize,
                labelsBeside = false,
                labelLine = typography.labelLarge.lineDp(density),
            ),
            hero = maxOf(
                typography.titleMedium.lineDp(density) + HeroLineGap + typography.displaySmall.lineDp(density),
                typography.titleMedium.setDp(density, measurer) + HeroLineGap + typography.displaySmall.setDp(density, measurer) - HeroAirMin,
            ),
            heroForm = typography.titleMedium.lineDp(density) + HeroLineGap + typography.displaySmall.lineDp(density),
            heroOneLine = maxOf(typography.displaySmall.lineDp(density), typography.displaySmall.setDp(density, measurer) - HeroAirMin),
            pills = YoinTokens.NowPlaying.PILL_HEIGHT.dp,
            oneLineContent = typography.bodyLarge.lineDp(density) + LyricLinePads,
            lyric = lyricWindowMetrics(typography.bodyLarge, typography.bodyMedium, density),
            compactTransport = shortFocusControlsHeight(fit.controlSize),
        )
    }
}

/** The DualPane left stack, always measured at [DualPaneStackWidth]. */
@Composable
internal fun rememberDualPaneMetrics(
    navBottom: Dp,
): DualPaneMetrics {
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val fit = rememberPlaybackControlsFit(
        maxWidth = DualPaneStackWidth,
        controlSize = YoinTokens.NowPlaying.CONTROL_SIZE.dp,
    )
    return remember(fit, navBottom, typography, density) {
        val artist = typography.titleMedium.setDp(density, measurer) + WideTitleLineGap
        val titleLine = typography.headlineMedium.setDp(density, measurer)
        DualPaneMetrics(
            // Two columns: the time labels on the wave's two sides.
            transport = playbackControlsHeight(fit.controlSize, labelsBeside = true),
            titleOneLine = artist + titleLine,
            titleTwoLines = artist + titleLine * 2,
            navBottom = navBottom,
        )
    }
}

private fun TextStyle.lineDp(density: Density): Dp = with(density) {
    if (lineHeight.isSp) lineHeight.toDp() else fontSize.toDp() * LineHeightFallback
}

/**
 * The height a title's line really takes. A larger system type sets it taller than its line height converts to:
 * in a slot of that height a "g" was cut off at the foot.
 */
internal fun TextStyle.setDp(density: Density, measurer: TextMeasurer): Dp = with(density) {
    if (fontScale <= 1f) lineDp(this) else maxOf(lineDp(this), measurer.measure("Ag", this@setDp, maxLines = 1).size.height.toDp())
}

private fun lyricWindowMetrics(active: TextStyle, inactive: TextStyle, density: Density) = LyricWindowMetrics(
    activeLine = active.lineDp(density) + LyricLinePads,
    inactiveLine = inactive.lineDp(density) + LyricLinePads,
)

/** The column's side padding the transport and pills sit inside. */
private val ColumnContentInset = YoinTokens.NowPlaying.COLUMN_PADDING.dp
private val HeroLineGap = YoinTokens.NowPlaying.HERO_LINE_GAP.dp
private val WideTitleLineGap = YoinTokens.NowPlaying.WIDE_TITLE_LINE_GAP.dp

/** LyricsDisplay / OneLineLyricPreview lines carry 4dp above and below. */
private val LyricLinePads = YoinTokens.NowPlaying.LYRIC_LINE_PADS.dp
private val LineHeightFallback = YoinTokens.NowPlaying.LINE_HEIGHT_FALLBACK.toFloat()
