package com.gpo.yoin.wear.ui.theme

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

/** The screen the watch layouts are drawn for: a large round watch (the A′ mocks, 454 px at 2×). */
const val DESIGN_SCREEN_DP = 227

/**
 * Smaller watches (41 mm, 192 dp) get the same layout scaled down as a whole — every dp and sp by the same
 * factor — instead of crowding or clipping at the edge. Density and the configuration's screen size change
 * together, so the Wear components that measure the screen (EdgeButton, TimeText, the indicators) agree.
 * Larger screens keep 1:1. P4 (release) revisits the small size with its own layouts if it needs them.
 */
@Composable
fun ScaledToLargeRound(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val factor = (configuration.screenWidthDp / DESIGN_SCREEN_DP.toFloat()).coerceIn(MIN_FACTOR, 1f)
    if (factor >= 1f) {
        content()
        return
    }
    val scaled = remember(configuration, factor) {
        Configuration(configuration).apply {
            screenWidthDp = (configuration.screenWidthDp / factor).roundToInt()
            screenHeightDp = (configuration.screenHeightDp / factor).roundToInt()
            smallestScreenWidthDp = (configuration.smallestScreenWidthDp / factor).roundToInt()
            densityDpi = (configuration.densityDpi * factor).roundToInt()
        }
    }
    CompositionLocalProvider(
        LocalDensity provides Density(density.density * factor, density.fontScale),
        LocalConfiguration provides scaled,
        content = content,
    )
}

private const val MIN_FACTOR = 0.75f
