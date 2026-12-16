/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/theme/Type.kt (Android).
 * Changes: R.font → Compose Resources (Res.font), so the families are @Composable getters; the
 * Samsung CJK-weight wrapper (yoinFont) is not needed on the JVM. To be deduplicated into a shared UI
 * module later.
 */
package com.gpo.yoin.desktop.ported.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.google_sans_flex_400
import com.gpo.yoin.desktop.res.google_sans_flex_500
import com.gpo.yoin.desktop.res.google_sans_flex_600
import com.gpo.yoin.desktop.res.google_sans_flex_700
import com.gpo.yoin.desktop.res.google_sans_flex_variable
import com.gpo.yoin.shared.tokens.YoinTokens
import org.jetbrains.compose.resources.Font

/** Google Sans Flex, the app's one face (Android Type.kt GoogleSansFlex). */
@Composable
fun googleSansFlex(): FontFamily {
    val f400 = Font(Res.font.google_sans_flex_400, FontWeight.Normal)
    val f500 = Font(Res.font.google_sans_flex_500, FontWeight.Medium)
    val f600 = Font(Res.font.google_sans_flex_600, FontWeight.SemiBold)
    val f700 = Font(Res.font.google_sans_flex_700, FontWeight.Bold)
    return remember(f400, f500, f600, f700) { FontFamily(f400, f500, f600, f700) }
}

/**
 * Rounded cuts from the variable font (ROND 100), reserved for the lyric current line and Home titles
 * (Android GoogleSansFlexRounded).
 */
@Composable
fun googleSansFlexRounded(): FontFamily {
    val medium = roundedFont(YoinTokens.Typography.roundedMedium)
    val semi = roundedFont(YoinTokens.Typography.roundedSemiBold)
    return remember(medium, semi) { FontFamily(medium, semi) }
}

/**
 * [googleSansFlexRounded] at the display optical size (Android GoogleSansFlexRoundedDisplay): the rounded titles
 * 24sp and up (D2).
 */
@Composable
fun googleSansFlexRoundedDisplay(): FontFamily {
    val medium = roundedFont(YoinTokens.Typography.roundedMedium, DisplayOpticalSize)
    val semi = roundedFont(YoinTokens.Typography.roundedSemiBold, DisplayOpticalSize)
    return remember(medium, semi) { FontFamily(medium, semi) }
}

@Composable
private fun roundedFont(axes: YoinTokens.Typography.Axes, opticalSize: Float? = null) = Font(
    Res.font.google_sans_flex_variable,
    FontWeight(axes.weight),
    variationSettings = FontVariation.Settings(
        *listOfNotNull(
            FontVariation.weight(axes.weight),
            FontVariation.Setting("ROND", axes.round.toFloat()),
            opticalSize?.let { FontVariation.Setting("opsz", it) },
        ).toTypedArray(),
    ),
)

/**
 * D2 (owner, option C): titles 24sp and up are cut at the variable font's display optical size (opsz 72) instead
 * of the static files' text master: Latin ≈3–5 % narrower, finer joins; the CJK fallback draws as before
 * (Android Type.kt).
 */
private val DisplayOpticalSize = YoinTokens.Typography.DISPLAY_OPTICAL_SIZE.toFloat()

/** Text this size (sp) and larger is a display title and takes the display optical size. */
val DisplayTypeMinSp = YoinTokens.Typography.DISPLAY_MIN_SIZE.toFloat()

/** Google Sans Flex at the display optical size (Android GoogleSansFlexDisplay): the M3 display / headline roles. */
@Composable
fun googleSansFlexDisplay(): FontFamily {
    val f400 = displayFont(FontWeight.Normal)
    val f500 = displayFont(FontWeight.Medium)
    val f600 = displayFont(FontWeight.SemiBold)
    val f700 = displayFont(FontWeight.Bold)
    return remember(f400, f500, f600, f700) { FontFamily(f400, f500, f600, f700) }
}

@Composable
private fun displayFont(weight: FontWeight) = Font(
    Res.font.google_sans_flex_variable,
    weight,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight.weight),
        FontVariation.Setting("opsz", DisplayOpticalSize),
    ),
)

private val defaultTypography = Typography()

/**
 * MD3 type scale on Google Sans Flex, tracking 0 except a hair on the two smallest labels (Android
 * YoinTypography: half the content is CJK, where positive tracking scatters glyphs). Display and headline roles
 * (24sp and up) use [googleSansFlexDisplay]; title and smaller keep the static text cut.
 */
@Composable
fun yoinTypography(): Typography {
    val gsf = googleSansFlex()
    val display = googleSansFlexDisplay()
    return remember(gsf, display) {
        fun TextStyle.g(track: Float = 0f) = copy(fontFamily = gsf, letterSpacing = track.sp)
        fun TextStyle.d() = copy(fontFamily = display, letterSpacing = 0.sp)
        with(defaultTypography) {
            Typography(
                displayLarge = displayLarge.d(), displayMedium = displayMedium.d(), displaySmall = displaySmall.d(),
                headlineLarge = headlineLarge.d(), headlineMedium = headlineMedium.d(), headlineSmall = headlineSmall.d(),
                titleLarge = titleLarge.g(), titleMedium = titleMedium.g(), titleSmall = titleSmall.g(),
                bodyLarge = bodyLarge.g(), bodyMedium = bodyMedium.g(), bodySmall = bodySmall.g(),
                labelLarge = labelLarge.g(), labelMedium = labelMedium.g(0.1f), labelSmall = labelSmall.g(0.1f),
            )
        }
    }
}

/** Tabular figures for times and scores (Android TypographyExtensions.withTabularFigures). */
fun TextStyle.withTabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Centred variant, for numbers in round slots. */
fun TextStyle.centred(): TextStyle = copy(textAlign = TextAlign.Center)
