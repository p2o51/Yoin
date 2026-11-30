package com.gpo.yoin.wear.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.MotionScheme
import androidx.wear.compose.material3.Typography
import com.gpo.yoin.wear.R
import dynamiccolor.ColorSpec
import dynamiccolor.DynamicScheme
import dynamiccolor.MaterialDynamicColors
import hct.Hct
import scheme.SchemeExpressive

/** Yoin's violet: the scheme before any cover has a colour (the phone's YoinSeedArgb). */
const val YoinWearSeedArgb: Int = 0xFF7B3FE4.toInt()

/** The type on the watch: Google Sans Flex, as on the phone. */
val YoinWearFont = FontFamily(
    Font(R.font.google_sans_flex_400, FontWeight.Normal),
    Font(R.font.google_sans_flex_500, FontWeight.Medium),
    Font(R.font.google_sans_flex_600, FontWeight.SemiBold),
    Font(R.font.google_sans_flex_700, FontWeight.Bold),
)

/** A memory's written title, in the serif as on the phone's Memories (YoinSerifTitle). */
val YoinWearSerif: FontFamily = FontFamily.Serif

/**
 * The watch's colour scheme from the cover's seed — MCU's SchemeExpressive (SPEC_2025) for the WATCH
 * platform, dark (Wear is always dark). Cached per seed.
 */
object WearSchemes {
    private val cache = HashMap<Int, ColorScheme>()

    fun fromSeed(seedArgb: Int): ColorScheme = synchronized(cache) {
        cache.getOrPut(seedArgb) { build(seedArgb) }
    }

    private fun build(seedArgb: Int): ColorScheme {
        val scheme = SchemeExpressive(
            sourceColorHct = Hct.fromInt(seedArgb),
            isDark = true,
            contrastLevel = 0.0,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            platform = DynamicScheme.Platform.WATCH,
        )
        val roles = MaterialDynamicColors()
        fun dim(color: dynamiccolor.DynamicColor?, fallback: Int): Color =
            Color(color?.let(scheme::getArgb) ?: fallback)
        return ColorScheme(
            primary = Color(scheme.primary),
            primaryDim = dim(roles.primaryDim, scheme.primary),
            primaryContainer = Color(scheme.primaryContainer),
            onPrimary = Color(scheme.onPrimary),
            onPrimaryContainer = Color(scheme.onPrimaryContainer),
            secondary = Color(scheme.secondary),
            secondaryDim = dim(roles.secondaryDim, scheme.secondary),
            secondaryContainer = Color(scheme.secondaryContainer),
            onSecondary = Color(scheme.onSecondary),
            onSecondaryContainer = Color(scheme.onSecondaryContainer),
            tertiary = Color(scheme.tertiary),
            tertiaryDim = dim(roles.tertiaryDim, scheme.tertiary),
            tertiaryContainer = Color(scheme.tertiaryContainer),
            onTertiary = Color(scheme.onTertiary),
            onTertiaryContainer = Color(scheme.onTertiaryContainer),
            surfaceContainerLow = Color(scheme.surfaceContainerLow),
            surfaceContainer = Color(scheme.surfaceContainer),
            surfaceContainerHigh = Color(scheme.surfaceContainerHigh),
            onSurface = Color(scheme.onSurface),
            onSurfaceVariant = Color(scheme.onSurfaceVariant),
            outline = Color(scheme.outline),
            outlineVariant = Color(scheme.outlineVariant),
            background = Color.Black,
            onBackground = Color(scheme.onBackground),
            error = Color(scheme.error),
            errorDim = dim(roles.errorDim, scheme.error),
            errorContainer = Color(scheme.errorContainer),
            onError = Color(scheme.onError),
            onErrorContainer = Color(scheme.onErrorContainer),
        )
    }
}

/**
 * Yoin's Wear theme: the cover's colours (animated between covers with an effects spring, never a snap), Google
 * Sans Flex and the Expressive motion scheme.
 */
@Composable
fun YoinWearTheme(seedArgb: Int?, content: @Composable () -> Unit) {
    val target = WearSchemes.fromSeed(seedArgb ?: YoinWearSeedArgb)
    val typography = remember { Typography(defaultFontFamily = YoinWearFont) }
    MaterialTheme(
        colorScheme = target.animated(),
        typography = typography,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

@Composable
private fun ColorScheme.animated(): ColorScheme {
    @Composable
    fun Color.spring(): Color =
        animateColorAsState(this, spring(stiffness = Spring.StiffnessLow), label = "scheme").value
    return ColorScheme(
        primary = primary.spring(),
        primaryDim = primaryDim.spring(),
        primaryContainer = primaryContainer.spring(),
        onPrimary = onPrimary.spring(),
        onPrimaryContainer = onPrimaryContainer.spring(),
        secondary = secondary.spring(),
        secondaryDim = secondaryDim.spring(),
        secondaryContainer = secondaryContainer.spring(),
        onSecondary = onSecondary.spring(),
        onSecondaryContainer = onSecondaryContainer.spring(),
        tertiary = tertiary.spring(),
        tertiaryDim = tertiaryDim.spring(),
        tertiaryContainer = tertiaryContainer.spring(),
        onTertiary = onTertiary.spring(),
        onTertiaryContainer = onTertiaryContainer.spring(),
        surfaceContainerLow = surfaceContainerLow.spring(),
        surfaceContainer = surfaceContainer.spring(),
        surfaceContainerHigh = surfaceContainerHigh.spring(),
        onSurface = onSurface.spring(),
        onSurfaceVariant = onSurfaceVariant.spring(),
        outline = outline.spring(),
        outlineVariant = outlineVariant.spring(),
        background = background,
        onBackground = onBackground.spring(),
        error = error,
        errorDim = errorDim,
        errorContainer = errorContainer,
        onError = onError,
        onErrorContainer = onErrorContainer,
    )
}
