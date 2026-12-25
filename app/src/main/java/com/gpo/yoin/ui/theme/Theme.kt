package com.gpo.yoin.ui.theme

import android.graphics.Bitmap
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.AndroidCoverColors
import com.gpo.yoin.ui.component.LocalYoinCoverColors
import com.gpo.yoin.ui.image.CoilImages
import com.gpo.yoin.ui.image.LocalYoinImages

/**
 * Composition local for the resolved color scheme (may be palette-driven).
 */
val LocalYoinColors = staticCompositionLocalOf { YoinDarkColorScheme }

/**
 * App-wide theme wrapper.
 *
 * @param colorSchemeOverride Hard override for previews / tests.
 * @param coverBitmap When non-null, album art resolves to a single seed color and
 *   the entire [MaterialTheme.colorScheme] switches to an expressive `SPEC_2025`
 *   scheme. When `null` (playback stopped), colors return to the default
 *   scheme: the wallpaper's hue, also built as an Expressive scheme.
 */
@Composable
fun YoinTheme(
    colorSchemeOverride: ColorScheme? = null,
    motionSchemeOverride: MotionScheme? = null,
    coverBitmap: Bitmap? = null,
    playbackThemeState: PlaybackThemeState? = null,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // Remembered so recompositions reuse ONE instance: dynamic*ColorScheme()
    // allocates a fresh (identity-unequal) scheme per call, and downstream
    // consumers key on the instance — see stableColorScheme's dedup.
    // The wallpaper's hue as an Expressive scheme (DefaultColorScheme.kt).
    val defaultScheme = colorSchemeOverride ?: remember(context, darkTheme) { defaultColorScheme(context, darkTheme) }

    // Edge-to-edge + system bar icon colors are set up in each Activity's
    // onCreate by enableYoinEdgeToEdge(), which also sets the icons again on a
    // light / dark switch the Activity handles itself. The theme composable
    // intentionally doesn't touch the window — doing it here (in a SideEffect)
    // was running post-composition and caused a first-frame status-bar height
    // jump on cold start.

    // Resolve a single seed from cover art, then build a SPEC_2025 expressive scheme.
    var extractedScheme by remember { mutableStateOf<ColorScheme?>(null) }
    LaunchedEffect(coverBitmap, darkTheme, playbackThemeState) {
        if (playbackThemeState != null) return@LaunchedEffect
        extractedScheme = CoverSeedExtractor.extractSeedArgb(coverBitmap)?.let { seedArgb ->
            ExpressiveColorSchemeFactory.fromSeed(
                seedArgb = seedArgb,
                isDark = darkTheme,
            )
        }
    }

    val targetScheme = colorSchemeOverride ?: playbackThemeState?.colorScheme(darkTheme)
        ?: extractedScheme ?: defaultScheme
    val motionScheme = motionSchemeOverride ?: MotionScheme.expressive()

    // A new palette lands in one cut — see stableColorScheme.
    val colorScheme = stableColorScheme(
        targetColorScheme = targetScheme,
        shared = playbackThemeState?.sharedScheme,
    )

    CompositionLocalProvider(
        LocalYoinColors provides colorScheme,
        LocalYoinImages provides CoilImages,
        LocalYoinCoverColors provides AndroidCoverColors,
        LocalYoinMotionSpecs provides AndroidMotionSpecs,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            shapes = YoinShapes,
            typography = YoinTypography,
            content = content,
        )
    }
}

/** What shared components move on: this app's [YoinMotion]. */
private object AndroidMotionSpecs : YoinMotionSpecs {
    @Composable
    override fun <T> effects(): FiniteAnimationSpec<T> = YoinMotion.defaultEffectsSpec()

    @Composable
    override fun <T> shapeMorph(): FiniteAnimationSpec<T> = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive)
}

// ── Preview ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun YoinThemeColorsPreview() {
    YoinTheme(colorSchemeOverride = YoinDarkColorScheme) {
        val cs = MaterialTheme.colorScheme
        val swatches = listOf(
            "Primary" to cs.primary,
            "OnPrimary" to cs.onPrimary,
            "PrimaryCont." to cs.primaryContainer,
            "Secondary" to cs.secondary,
            "Tertiary" to cs.tertiary,
            "Surface" to cs.surface,
            "SurfaceVar." to cs.surfaceVariant,
            "Error" to cs.error,
            "Outline" to cs.outline,
            "Background" to cs.background,
        )

        FlowRow(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            swatches.forEach { (label, color) ->
                ColorSwatch(label = label, color = color)
            }
        }
    }
}

@Composable
private fun ColorSwatch(label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(color, shape = YoinShapes.medium),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
