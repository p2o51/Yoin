package com.gpo.yoin.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.gpo.yoin.shared.theme.ExpressiveRoles

/**
 * The same seed → ColorScheme path the apps use, through :shared's MCU port
 * (ExpressiveRoles, SchemeExpressive SPEC_2025) running on the desktop JVM.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinDesktopTheme(seedArgb: Int, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = remember(seedArgb, dark) { expressiveScheme(seedArgb, dark) }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

private fun expressiveScheme(seedArgb: Int, dark: Boolean): ColorScheme {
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
