package com.gpo.yoin.desktop.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.yoinTypography
import com.gpo.yoin.shared.theme.ExpressiveRoles

/** Yoin's violet: the seed before anything plays (Android DefaultColorScheme's fallback). */
const val YoinVioletSeed: Int = 0xFF6750A4.toInt()

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Whether the app is drawing dark, for pieces that pick their own tones (Focus aurora, cover tints). */
val LocalYoinDark = staticCompositionLocalOf { false }

/**
 * The same seed → ColorScheme path the apps use, through :shared's MCU port (ExpressiveRoles,
 * SchemeExpressive SPEC_2025). The seed is the playing cover's colour, so the whole window is tinted by
 * it ("tinted rooms", V1). On the desktop profile (YOI-61) a new seed snaps — one recomposition, in the frame the new
 * song shows, instead of ~240 ms of whole-window recompositions — and the window runs the desktop's input feel: the
 * [DesktopStateLayer] instead of Material's ripple, [DesktopMotionScheme], and Yoin's scrollbar. The phone profile
 * (`-Dyoin.dev.motion=phone`) keeps the old cross-fade, the expressive motion scheme and the ripple.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinDesktopTheme(seedArgb: Int, mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val target = remember(seedArgb, dark) { expressiveScheme(seedArgb, dark) }
    val scheme = if (YoinMotion.desktop) target else animatedScheme(target)
    CompositionLocalProvider(LocalYoinDark provides dark) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = if (YoinMotion.desktop) DesktopMotionScheme else MotionScheme.expressive(),
            typography = yoinTypography(),
        ) {
            if (YoinMotion.desktop) {
                CompositionLocalProvider(
                    LocalIndication provides DesktopStateLayer,
                    LocalRippleConfiguration provides null,
                    LocalScrollbarStyle provides yoinScrollbarStyle(),
                    content = content,
                )
            } else {
                CompositionLocalProvider(LocalScrollbarStyle provides yoinScrollbarStyle(), content = content)
            }
        }
    }
}

/** A scheme for one cover seed (cards tinted by their own cover, Activities, Focus). */
fun expressiveScheme(seedArgb: Int, dark: Boolean): ColorScheme {
    val r = ExpressiveRoles.argbRoles(seedArgb, dark)
    fun c(name: String) = Color(r.getValue(name))
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c("primary"), onPrimary = c("onPrimary"),
        primaryContainer = c("primaryContainer"), onPrimaryContainer = c("onPrimaryContainer"),
        inversePrimary = c("inversePrimary"),
        secondary = c("secondary"), onSecondary = c("onSecondary"),
        secondaryContainer = c("secondaryContainer"), onSecondaryContainer = c("onSecondaryContainer"),
        tertiary = c("tertiary"), onTertiary = c("onTertiary"),
        tertiaryContainer = c("tertiaryContainer"), onTertiaryContainer = c("onTertiaryContainer"),
        background = c("background"), onBackground = c("onBackground"),
        surface = c("surface"), onSurface = c("onSurface"),
        surfaceVariant = c("surfaceVariant"), onSurfaceVariant = c("onSurfaceVariant"),
        surfaceTint = c("surfaceTint"),
        inverseSurface = c("inverseSurface"), inverseOnSurface = c("inverseOnSurface"),
        error = c("error"), onError = c("onError"),
        errorContainer = c("errorContainer"), onErrorContainer = c("onErrorContainer"),
        outline = c("outline"), outlineVariant = c("outlineVariant"), scrim = c("scrim"),
        surfaceBright = c("surfaceBright"), surfaceDim = c("surfaceDim"),
        surfaceContainer = c("surfaceContainer"), surfaceContainerHigh = c("surfaceContainerHigh"),
        surfaceContainerHighest = c("surfaceContainerHighest"),
        surfaceContainerLow = c("surfaceContainerLow"), surfaceContainerLowest = c("surfaceContainerLowest"),
    )
}

@Composable
private fun animatedScheme(t: ColorScheme): ColorScheme {
    @Composable
    fun a(c: Color): Color {
        val v by animateColorAsState(c, YoinMotion.slowEffectsSpec())
        return v
    }
    return t.copy(
        primary = a(t.primary), onPrimary = a(t.onPrimary),
        primaryContainer = a(t.primaryContainer), onPrimaryContainer = a(t.onPrimaryContainer),
        secondary = a(t.secondary), onSecondary = a(t.onSecondary),
        secondaryContainer = a(t.secondaryContainer), onSecondaryContainer = a(t.onSecondaryContainer),
        tertiary = a(t.tertiary), onTertiary = a(t.onTertiary),
        tertiaryContainer = a(t.tertiaryContainer), onTertiaryContainer = a(t.onTertiaryContainer),
        background = a(t.background), onBackground = a(t.onBackground),
        surface = a(t.surface), onSurface = a(t.onSurface),
        surfaceVariant = a(t.surfaceVariant), onSurfaceVariant = a(t.onSurfaceVariant),
        outline = a(t.outline), outlineVariant = a(t.outlineVariant),
        surfaceContainer = a(t.surfaceContainer), surfaceContainerHigh = a(t.surfaceContainerHigh),
        surfaceContainerHighest = a(t.surfaceContainerHighest),
        surfaceContainerLow = a(t.surfaceContainerLow), surfaceContainerLowest = a(t.surfaceContainerLowest),
    )
}
